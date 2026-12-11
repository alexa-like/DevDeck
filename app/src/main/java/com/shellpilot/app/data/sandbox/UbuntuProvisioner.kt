package com.shellpilot.app.data.sandbox

import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotPackageUpdateCheck
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.Properties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Provisions the Ubuntu 24.04 ARM64 rootfs and standard developer tools inside PRoot.
 */
class UbuntuProvisioner(
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(120, TimeUnit.SECONDS)
      .build(),
  private val rootfsUrls: List<String> = emptyList(),
) {

  private val _progress = MutableStateFlow(ProotSetupProgress())
  val progress: StateFlow<ProotSetupProgress> = _progress.asStateFlow()
  private val setupMutex = Mutex()
  private val pauseRequested = MutableStateFlow(false)

  fun pauseSetup() {
    if (_progress.value.isRunning) {
      pauseRequested.value = true
      _progress.update {
        it.copy(
          pauseRequested = true,
          statusMessage = "Pause requested. The current safe step will finish before setup pauses.",
        )
      }
    }
  }

  fun resumeSetup() {
    pauseRequested.value = false
    _progress.update {
      it.copy(
        isPaused = false,
        pauseRequested = false,
        statusMessage = if (it.isRunning) "Resuming Ubuntu setup..." else it.statusMessage,
      )
    }
  }

  suspend fun provisionEnvironment(
    rootfsDir: File,
    cacheDir: File,
    hasProotBinaries: Boolean,
    forceReinstall: Boolean = false,
    resolveRootfsUrls: ((OkHttpClient, (String) -> Unit) -> List<String>)? = null,
    runInProot: suspend (
      command: String,
      workingDir: String,
      timeoutMs: Long,
      onLine: (isStderr: Boolean, line: String) -> Unit,
    ) -> CommandExecutionResult,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      if (!setupMutex.tryLock()) {
        return@withContext Result.failure(
          IllegalStateException("Ubuntu setup is already running.")
        )
      }
      pauseRequested.value = false
      try {
        _progress.value =
          ProotSetupProgress(
            stage = ProotProvisionStage.CHECKING_BINARIES,
            progressFraction = 0.04f,
            statusMessage = "Checking native PRoot binaries & environment...",
            logLines = listOf("[init] inspecting nativeLibraryDir & cacheDir..."),
            isRunning = true,
          )

        if (!hasProotBinaries) {
          val msg =
            "Missing ARM64 native binaries: libproot.so and/or libproot-loader.so not found in nativeLibraryDir. Place compiled ARM64 binaries under app/src/main/jniLibs/arm64-v8a/."
          failProgress(msg)
          return@withContext Result.failure(IllegalStateException(msg))
        }

        if (forceReinstall || !hasUsableRootfs(rootfsDir)) {
          downloadAndExtractRootfs(rootfsDir, cacheDir, resolveRootfsUrls)
        } else {
          appendLog("[rootfs] Ubuntu 24.04 ARM64 rootfs already extracted at ${rootfsDir.absolutePath}")
        }

        ensureRootfsBaselineConfig(rootfsDir)
        awaitPauseBoundary()

        if (!forceReinstall && hasAptToolsReady(rootfsDir)) {
          appendLog("[apt] Developer tools already installed; skipping apt-get.")
        } else {
          updateProgress(
            stage = ProotProvisionStage.UPDATING_PACKAGE_LISTS,
            fraction = 0.45f,
            status = "Preparing Ubuntu's package list. This uses network data not included in the package estimate.",
          )
          appendLog("[apt] refreshing package lists with a 3-minute package-manager lock wait")
          val updateResult =
            runInProot(APT_UPDATE_COMMAND, "/root", 900_000L) { isErr, line ->
              appendLog(if (isErr) "[apt:err] $line" else "[apt] $line")
            }
          if (updateResult.exitCode != 0) {
            return@withContext failApt("Package list update", updateResult)
          }
          awaitPauseBoundary()

          updateProgress(
            stage = ProotProvisionStage.PLANNING_PACKAGE_DOWNLOAD,
            fraction = 0.50f,
            status = "Calculating the package downloads before using mobile data...",
          )
          val planResult =
            runInProot(APT_PRINT_URIS_COMMAND, "/root", 120_000L) { isErr, line ->
              appendLog(if (isErr) "[apt:err] $line" else "[apt:plan] $line")
            }
          if (planResult.exitCode != 0) {
            return@withContext failApt("Package download estimate", planResult)
          }
          val planText = planResult.stdout + "\n" + planResult.stderr
          val plan = parseAptDownloadPlan(planText)
          _progress.update {
            it.copy(
              packageDownloadBytes = plan?.first,
              packageArchiveCount = plan?.second,
              statusMessage =
                plan?.let { (bytes, count) ->
                  "8 requested tools; apt needs ${formatMegabytes(bytes)} MB across $count package archives. Package-list data is additional."
                } ?: "8 requested tools; apt could not estimate the archive size. Package-list data is additional.",
            )
          }
          appendLog(
            plan?.let { "[apt:plan] ${it.second} archives, ${it.first} bytes" }
              ?: "[apt:plan] archive size unavailable from apt output"
          )
          awaitPauseBoundary()

          updateProgress(
            stage = ProotProvisionStage.DOWNLOADING_PACKAGES,
            fraction = 0.55f,
            status =
              plan?.let { "Downloading package archives: 0 / ${formatMegabytes(it.first)} MB..." }
                ?: "Downloading the required package archives...",
          )
          var downloadedBytes = 0L
          val downloadResult =
            runInProot(APT_DOWNLOAD_COMMAND, "/root", 900_000L) { isErr, line ->
              appendLog(if (isErr) "[apt:err] $line" else "[apt:download] $line")
              val clean = line.trim()
              if (clean.startsWith("Get:")) {
                downloadedBytes += parseAptGetSizeBytes(clean) ?: 0L
                val totalBytes = plan?.first
                val stepFraction =
                  if (totalBytes != null && totalBytes > 0) {
                    (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                  } else {
                    0f
                  }
                _progress.update {
                  it.copy(
                    progressFraction = 0.55f + stepFraction * 0.22f,
                    packageDownloadedBytes = downloadedBytes,
                    statusMessage =
                      if (totalBytes != null) {
                        "Downloading package archives: ${formatMegabytes(downloadedBytes)} / ${formatMegabytes(totalBytes)} MB..."
                      } else {
                        "Downloading package archives (${clean.substringAfter("Get:").take(50)})..."
                      },
                  )
                }
              }
            }
          if (downloadResult.exitCode != 0) {
            return@withContext failApt("Package download", downloadResult)
          }
          _progress.update {
            it.copy(
              packageDownloadedBytes = downloadedBytes,
              progressFraction = 0.77f,
              statusMessage =
                "Package archives are ready in apt's cache; about ${formatMegabytes(downloadedBytes)} MB fetched this run.",
            )
          }
          awaitPauseBoundary()

          updateProgress(
            stage = ProotProvisionStage.CONFIGURING_PACKAGES,
            fraction = 0.80f,
            status = "Setting up packages. Existing package-manager activity will be waited on safely.",
          )
          val configureResult =
            runInProot(APT_CONFIGURE_COMMAND, "/root", 900_000L) { isErr, line ->
              appendLog(if (isErr) "[apt:err] $line" else "[apt] $line")
              when {
                line.trim().startsWith("Unpacking") ->
                  updateProgress(
                    ProotProvisionStage.CONFIGURING_PACKAGES,
                    0.84f,
                    "Unpacking ${line.trim().removePrefix("Unpacking").trim().take(48)}...",
                  )
                line.trim().startsWith("Setting up") ->
                  updateProgress(
                    ProotProvisionStage.CONFIGURING_PACKAGES,
                    0.89f,
                    "Setting up ${line.trim().removePrefix("Setting up").trim().take(48)}...",
                  )
                line.trim().startsWith("Processing triggers") ->
                  updateProgress(
                    ProotProvisionStage.CONFIGURING_PACKAGES,
                    0.92f,
                    "Finishing package setup...",
                  )
              }
            }
          if (configureResult.exitCode != 0) {
            return@withContext failApt("Package setup", configureResult)
          }
          awaitPauseBoundary()

          updateProgress(
            stage = ProotProvisionStage.VERIFYING_PACKAGES,
            fraction = 0.95f,
            status = "Verifying that every requested package is installed...",
          )
          val verifyResult =
            runInProot(APT_VERIFY_COMMAND, "/root", 120_000L) { isErr, line ->
              appendLog(if (isErr) "[verify:err] $line" else "[verify] $line")
            }
          val installedPackages = parseVerifiedPackages(verifyResult.stdout + "\n" + verifyResult.stderr)
          val missingPackages = REQUIRED_APT_PACKAGES - installedPackages
          if (verifyResult.exitCode != 0 || missingPackages.isNotEmpty()) {
            val detail =
              if (missingPackages.isNotEmpty()) {
                "Package verification could not confirm: ${missingPackages.joinToString()}."
              } else {
                verifyResult.stderr.ifBlank { "Verification exited with code ${verifyResult.exitCode}." }
              }
            val message = "Ubuntu package verification failed: $detail"
            failProgress(message)
            return@withContext Result.failure(IllegalStateException(message))
          }
        }

        updateProgress(
          stage = ProotProvisionStage.READY,
          fraction = 1.0f,
          status = "Ubuntu 24.04 ARM64 and developer tools ready in /root/projects.",
          isRunning = false,
        )
        appendLog("[done] environment ready! Run diagnostic check to verify.")
        Result.success(Unit)
      } catch (cancelled: CancellationException) {
        _progress.update {
          it.copy(
            stage = ProotProvisionStage.IDLE,
            statusMessage = "Setup stopped safely. Downloaded package archives remain cached.",
            errorMessage = null,
            isRunning = false,
            isPaused = false,
            pauseRequested = false,
          )
        }
        throw cancelled
      } catch (t: Throwable) {
        val msg = t.message ?: t.javaClass.simpleName
        failProgress(msg)
        Result.failure(t)
      } finally {
        pauseRequested.value = false
        setupMutex.unlock()
      }
    }

  suspend fun checkPackageUpdates(
    rootfsDir: File,
    hasProotBinaries: Boolean,
    runInProot: suspend (
      command: String,
      workingDir: String,
      timeoutMs: Long,
      onLine: (isStderr: Boolean, line: String) -> Unit,
    ) -> CommandExecutionResult,
  ): Result<ProotPackageUpdateCheck> =
    withContext(Dispatchers.IO) {
      if (!setupMutex.tryLock()) {
        return@withContext Result.failure(
          IllegalStateException("Another Ubuntu package operation is already running.")
        )
      }
      pauseRequested.value = false
      try {
        if (!hasProotBinaries) {
          val error = failOperation("Missing PRoot binaries; Ubuntu package updates cannot run.")
          return@withContext Result.failure(error)
        }
        if (!hasUsableRootfs(rootfsDir)) {
          val error = failOperation("Ubuntu is not installed yet. Install Ubuntu before checking for updates.")
          return@withContext Result.failure(error)
        }

        _progress.value =
          ProotSetupProgress(
            stage = ProotProvisionStage.CHECKING_PACKAGE_UPDATES,
            progressFraction = 0.05f,
            statusMessage = "Refreshing Ubuntu's package list to check for updates...",
            logLines = listOf("[updates] checking installed Ubuntu packages"),
            isRunning = true,
          )
        ensureRootfsBaselineConfig(rootfsDir)
        val refreshResult =
          runInProot(APT_UPDATE_COMMAND, "/root", 900_000L) { isErr, line ->
            appendLog(if (isErr) "[apt:err] $line" else "[apt] $line")
          }
        if (refreshResult.exitCode != 0) {
          return@withContext Result.failure(aptFailure("Ubuntu update check", refreshResult))
        }
        awaitPauseBoundary()
        updateProgress(
          stage = ProotProvisionStage.CHECKING_PACKAGE_UPDATES,
          fraction = 0.65f,
          status = "Checking which installed packages have newer versions...",
        )
        val listResult =
          runInProot(APT_LIST_UPGRADABLE_COMMAND, "/root", 120_000L) { isErr, line ->
            appendLog(if (isErr) "[apt:err] $line" else "[updates] $line")
          }
        if (listResult.exitCode != 0) {
          return@withContext Result.failure(aptFailure("Ubuntu update check", listResult))
        }

        val packages = parseUpgradablePackages(listResult.stdout + "\n" + listResult.stderr)
        val plan =
          if (packages.isEmpty()) {
            null
          } else {
            updateProgress(
              stage = ProotProvisionStage.CHECKING_PACKAGE_UPDATES,
              fraction = 0.82f,
              status = "Estimating package downloads before you choose to update...",
            )
            val planResult =
              runInProot(APT_PRINT_UPGRADES_COMMAND, "/root", 120_000L) { isErr, line ->
                appendLog(if (isErr) "[apt:err] $line" else "[apt:plan] $line")
              }
            if (planResult.exitCode != 0) {
              return@withContext Result.failure(aptFailure("Ubuntu update size estimate", planResult))
            }
            parseAptDownloadPlan(planResult.stdout + "\n" + planResult.stderr)
          }

        val result =
          ProotPackageUpdateCheck(
            packages = packages,
            downloadBytes = plan?.first,
            archiveCount = plan?.second,
          )
        val summary =
          if (packages.isEmpty()) "Ubuntu is up to date."
          else "${packages.size} package update${if (packages.size == 1) "" else "s"} available."
        updateProgress(
          stage = ProotProvisionStage.READY,
          fraction = 1f,
          status = summary,
          isRunning = false,
        )
        appendLog("[updates] $summary")
        Result.success(result)
      } catch (cancelled: CancellationException) {
        _progress.update {
          it.copy(
            stage = ProotProvisionStage.IDLE,
            statusMessage = "Ubuntu update check stopped safely.",
            errorMessage = null,
            isRunning = false,
            isPaused = false,
            pauseRequested = false,
          )
        }
        throw cancelled
      } catch (t: Throwable) {
        val message = t.message ?: t.javaClass.simpleName
        val error = failOperation(message)
        Result.failure(error)
      } finally {
        pauseRequested.value = false
        setupMutex.unlock()
      }
    }

  suspend fun updatePackages(
    rootfsDir: File,
    hasProotBinaries: Boolean,
    runInProot: suspend (
      command: String,
      workingDir: String,
      timeoutMs: Long,
      onLine: (isStderr: Boolean, line: String) -> Unit,
    ) -> CommandExecutionResult,
  ): Result<Unit> =
    withContext(Dispatchers.IO) {
      if (!setupMutex.tryLock()) {
        return@withContext Result.failure(
          IllegalStateException("Another Ubuntu package operation is already running.")
        )
      }
      pauseRequested.value = false
      try {
        if (!hasProotBinaries) {
          val error = failOperation("Missing PRoot binaries; Ubuntu package updates cannot run.")
          return@withContext Result.failure(error)
        }
        if (!hasUsableRootfs(rootfsDir)) {
          val error = failOperation("Ubuntu is not installed yet. Install Ubuntu before updating packages.")
          return@withContext Result.failure(error)
        }

        _progress.value =
          ProotSetupProgress(
            stage = ProotProvisionStage.UPDATING_PACKAGES,
            progressFraction = 0.05f,
            statusMessage = "Downloading Ubuntu package updates. Package lists are not refreshed again.",
            logLines = listOf("[updates] downloading available package upgrades"),
            isRunning = true,
          )
        val downloadResult =
          runInProot(APT_DOWNLOAD_UPGRADES_COMMAND, "/root", 900_000L) { isErr, line ->
            appendLog(if (isErr) "[apt:err] $line" else "[apt:download] $line")
            val clean = line.trim()
            if (clean.startsWith("Get:")) {
              val bytes = parseAptGetSizeBytes(clean) ?: 0L
              _progress.update {
                it.copy(
                  packageDownloadedBytes = it.packageDownloadedBytes + bytes,
                  progressFraction = (it.progressFraction + 0.01f).coerceAtMost(0.7f),
                  statusMessage =
                    "Downloading Ubuntu package updates (${formatMegabytes(it.packageDownloadedBytes + bytes)} MB fetched)...",
                )
              }
            }
          }
        if (downloadResult.exitCode != 0) {
          return@withContext Result.failure(aptFailure("Ubuntu package download", downloadResult))
        }
        awaitPauseBoundary()

        updateProgress(
          stage = ProotProvisionStage.UPDATING_PACKAGES,
          fraction = 0.72f,
          status = "Installing downloaded updates without removing packages...",
        )
        val installResult =
          runInProot(APT_INSTALL_UPGRADES_COMMAND, "/root", 900_000L) { isErr, line ->
            appendLog(if (isErr) "[apt:err] $line" else "[apt] $line")
            val clean = line.trim()
            when {
              clean.startsWith("Unpacking") ->
                updateProgress(
                  ProotProvisionStage.UPDATING_PACKAGES,
                  0.82f,
                  "Installing ${clean.removePrefix("Unpacking").trim().take(48)}...",
                )
              clean.startsWith("Setting up") ->
                updateProgress(
                  ProotProvisionStage.UPDATING_PACKAGES,
                  0.9f,
                  "Setting up ${clean.removePrefix("Setting up").trim().take(48)}...",
                )
            }
          }
        if (installResult.exitCode != 0) {
          return@withContext Result.failure(aptFailure("Ubuntu package installation", installResult))
        }
        awaitPauseBoundary()
        updateProgress(
          stage = ProotProvisionStage.UPDATING_PACKAGES,
          fraction = 0.96f,
          status = "Verifying Ubuntu package dependencies...",
        )
        val verifyResult =
          runInProot(APT_VERIFY_UPGRADES_COMMAND, "/root", 120_000L) { isErr, line ->
            appendLog(if (isErr) "[verify:err] $line" else "[verify] $line")
          }
        if (verifyResult.exitCode != 0) {
          val detail =
            verifyResult.stderr.ifBlank {
              verifyResult.stdout.ifBlank { "apt-get check exited with code ${verifyResult.exitCode}." }
            }
          val error = failOperation("Ubuntu package verification failed: $detail")
          return@withContext Result.failure(error)
        }
        updateProgress(
          stage = ProotProvisionStage.READY,
          fraction = 1f,
          status = "Ubuntu packages are up to date.",
          isRunning = false,
        )
        appendLog("[updates] package upgrades installed and verified")
        Result.success(Unit)
      } catch (cancelled: CancellationException) {
        _progress.update {
          it.copy(
            stage = ProotProvisionStage.IDLE,
            statusMessage = "Ubuntu package update stopped safely. Downloaded archives remain cached.",
            errorMessage = null,
            isRunning = false,
            isPaused = false,
            pauseRequested = false,
          )
        }
        throw cancelled
      } catch (t: Throwable) {
        val message = t.message ?: t.javaClass.simpleName
        val error = failOperation(message)
        Result.failure(error)
      } finally {
        pauseRequested.value = false
        setupMutex.unlock()
      }
    }

  private suspend fun awaitPauseBoundary() {
    if (!pauseRequested.value) return
    _progress.update {
      it.copy(
        stage = ProotProvisionStage.PAUSED,
        statusMessage = "Paused safely between setup steps. Resume to continue.",
        isPaused = true,
        pauseRequested = true,
      )
    }
    pauseRequested.first { !it }
    _progress.update { it.copy(isPaused = false, pauseRequested = false) }
  }

  private fun failApt(phase: String, result: CommandExecutionResult): Result<Unit> {
    return Result.failure(aptFailure(phase, result))
  }

  private fun aptFailure(phase: String, result: CommandExecutionResult): IllegalStateException {
    val detail = result.stderr.ifBlank { result.stdout.takeLast(500) }
      .ifBlank { "exit code ${result.exitCode}" }
    val message =
      if (detail.contains("lock", ignoreCase = true) ||
        detail.contains("Unable to acquire", ignoreCase = true)
      ) {
        "$phase could not acquire Ubuntu's package-manager lock after waiting up to 3 minutes. " +
          "Another package operation may still be running. Do not delete lock files; let it finish, then retry. " +
          "Downloaded archives are kept for the retry. Details: $detail"
      } else {
        "$phase failed: $detail"
      }
    return failOperation(message)
  }

  private fun failOperation(message: String): IllegalStateException {
    failProgress(message)
    return IllegalStateException(message)
  }

  internal fun hasUsableRootfs(rootfsDir: File): Boolean =
    File(rootfsDir, "bin/sh").exists() && File(rootfsDir, "usr/bin/apt-get").exists()

  private fun downloadAndExtractRootfs(
    rootfsDir: File,
    cacheDir: File,
    resolveRootfsUrls: ((OkHttpClient, (String) -> Unit) -> List<String>)? = null,
  ) {
    if (!cacheDir.exists()) cacheDir.mkdirs()
    val archiveFile = File(cacheDir, "ubuntu-base-24.04-arm64.tar.gz")
    val partialArchiveFile = File(cacheDir, "${archiveFile.name}.part")
    val partialMetadataFile = File(cacheDir, "${archiveFile.name}.part.properties")
    val stagingDir = File(rootfsDir.parentFile, "${rootfsDir.name}.provisioning")
    val backupDir = File(rootfsDir.parentFile, "${rootfsDir.name}.previous")
    recoverInterruptedRootfsSwap(rootfsDir)
    if (stagingDir.exists() && !stagingDir.deleteRecursively()) {
      throw IllegalStateException("Could not remove incomplete rootfs staging directory.")
    }
    if (backupDir.exists()) {
      throw IllegalStateException("A previous rootfs backup still exists; refusing to overwrite it.")
    }

    updateProgress(
      stage = ProotProvisionStage.DOWNLOADING_ROOTFS,
      fraction = 0.08f,
      status = "Downloading Ubuntu 24.04 ARM64 base rootfs...",
    )

    try {
      val resolvedCandidateUrls =
        when {
          rootfsUrls.isNotEmpty() -> rootfsUrls
          resolveRootfsUrls != null -> resolveRootfsUrls(okHttpClient) { appendLog(it) }
          else ->
            ProotLinuxManager.resolveUbuntuArm64RootfsUrls(okHttpClient = okHttpClient) {
              appendLog(it)
            }
        }
      val resumableUrl =
        if (partialArchiveFile.isFile && partialMetadataFile.isFile) {
          runCatching {
            Properties().apply {
              partialMetadataFile.inputStream().use { load(it) }
            }.getProperty("url")
          }.getOrNull()
        } else {
          null
        }
      val candidateUrls =
          if (resumableUrl != null && resumableUrl in resolvedCandidateUrls) {
            (listOf(resumableUrl) + resolvedCandidateUrls).distinct()
          } else {
            resolvedCandidateUrls
          }

      var lastError: Throwable? = null
      var downloaded = false
      for (url in candidateUrls) {
        appendLog("[download] fetching $url")
        val attempt = runCatching {
          val expectedSha256 = fetchExpectedSha256(url)
          downloadVerifiedArchive(
            url = url,
            expectedSha256 = expectedSha256,
            rootfsDir = rootfsDir,
            cacheDir = cacheDir,
            archiveFile = archiveFile,
            partialArchiveFile = partialArchiveFile,
            partialMetadataFile = partialMetadataFile,
          )
        }
        if (attempt.isSuccess) {
          downloaded = true
          appendLog("[download] saved ${archiveFile.length() / 1024} KB to ${archiveFile.name}")
          break
        } else {
          lastError = attempt.exceptionOrNull()
          appendLog("[download] mirror failed (${lastError?.message}); trying fallback...")
        }
      }

      if (!downloaded) {
        throw IllegalStateException(
          "Failed to download Ubuntu ARM64 rootfs: ${lastError?.message ?: "network error"}"
        )
      }

      updateProgress(
        stage = ProotProvisionStage.EXTRACTING_ROOTFS,
        fraction = 0.30f,
        status = "Extracting Ubuntu 24.04 ARM64 rootfs into app storage...",
      )
      if (!stagingDir.mkdirs() && !stagingDir.isDirectory) {
        throw IllegalStateException("Could not create rootfs staging directory.")
      }

      val stats =
        archiveFile.inputStream().use { fis ->
          TarGzExtractor.extract(fis, stagingDir) { entries, bytes ->
            val mb = bytes / (1024.0 * 1024.0)
            updateProgress(
              stage = ProotProvisionStage.EXTRACTING_ROOTFS,
              fraction = (0.30f + (entries.coerceAtMost(4000) / 4000f) * 0.14f).coerceAtMost(0.44f),
              status = "Extracting rootfs ($entries entries, ${"%.1f".format(mb)} MB)...",
            )
          }
        }

      if (!File(stagingDir, "bin/sh").exists() ||
        !File(stagingDir, "usr/bin/apt-get").exists()
      ) {
        throw IllegalStateException("Downloaded Ubuntu rootfs is missing required shell or apt files.")
      }

      val stagedProjects = File(stagingDir, "root/projects")
      if ((!stagedProjects.mkdirs() && !stagedProjects.isDirectory) ||
        Files.isSymbolicLink(stagedProjects.toPath())
      ) {
        throw IllegalStateException("Downloaded Ubuntu rootfs has an invalid projects directory.")
      }
      val existingProjects = File(rootfsDir, "root/projects")
      if (Files.isSymbolicLink(existingProjects.toPath())) {
        throw IllegalStateException("Existing projects directory is a symlink; refusing to follow it.")
      }
      if (existingProjects.exists() && !existingProjects.isDirectory) {
        throw IllegalStateException("Existing projects path is not a directory.")
      }
      if (existingProjects.isDirectory) {
        val projects =
          existingProjects.listFiles()
            ?: throw IllegalStateException("Could not read the existing projects directory.")
        projects.forEach { project ->
          copyProjectEntry(project, File(stagedProjects, project.name))
        }
      }

      ensureRootfsBaselineConfig(stagingDir)
      File(stagingDir, MARKER_ROOTFS_READY)
        .writeText("extracted_at=${System.currentTimeMillis()}\n")

      replaceRootfsDirectory(rootfsDir, stagingDir, backupDir)
      appendLog(
        "[extract] completed: ${stats.filesExtracted} files, ${stats.directoriesCreated} dirs, ${stats.symlinksCreated} symlinks; existing projects preserved"
      )
    } catch (error: Throwable) {
      if (stagingDir.exists() && !stagingDir.deleteRecursively()) {
        appendLog("[cleanup:warn] could not remove incomplete rootfs staging directory")
      }
      throw error
    } finally {
      if (archiveFile.exists() && !archiveFile.delete()) {
        appendLog("[cleanup:warn] could not remove downloaded rootfs archive")
      }
    }
  }

  private fun downloadVerifiedArchive(
    url: String,
    expectedSha256: String,
    rootfsDir: File,
    cacheDir: File,
    archiveFile: File,
    partialArchiveFile: File,
    partialMetadataFile: File,
  ) {
    val metadata = Properties()
    if (partialMetadataFile.exists()) {
      partialMetadataFile.inputStream().use { metadata.load(it) }
    }
    val canResume =
      partialArchiveFile.isFile &&
        partialArchiveFile.length() > 0L &&
        metadata.getProperty("url") == url &&
        metadata.getProperty("sha256")?.equals(expectedSha256, ignoreCase = true) == true
    if (!canResume) {
      requirePartialDownloadRemoved(partialArchiveFile, partialMetadataFile)
    }

    if (canResume && sha256Of(partialArchiveFile).equals(expectedSha256, ignoreCase = true)) {
      finalizeVerifiedArchive(partialArchiveFile, archiveFile, partialMetadataFile)
      return
    }

    val offset = if (canResume) partialArchiveFile.length() else 0L
    val requestBuilder = Request.Builder().url(url).get()
    if (offset > 0L) {
      requestBuilder.header("Range", "bytes=$offset-")
      metadata.getProperty("etag")?.takeIf { it.isNotBlank() }?.let {
        requestBuilder.header("If-Range", it)
      }
    }

    okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
      if (response.code == 416 && offset > 0L) {
        response.close()
        requirePartialDownloadRemoved(partialArchiveFile, partialMetadataFile)
        downloadVerifiedArchive(
          url,
          expectedSha256,
          rootfsDir,
          cacheDir,
          archiveFile,
          partialArchiveFile,
          partialMetadataFile,
        )
        return
      }
      val isPartialResponse = response.code == 206
      if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code} from $url")
      if (isPartialResponse && offset == 0L) {
        throw IllegalStateException("Server returned a partial rootfs without a resume request.")
      }
      val contentRange =
        if (isPartialResponse) {
          CONTENT_RANGE_REGEX.matchEntire(response.header("Content-Range").orEmpty())
            ?: throw IllegalStateException("Rootfs resume response did not include a valid byte range.")
        } else {
          null
        }
      if (contentRange != null && contentRange.groupValues[1].toLongOrNull() != offset) {
        throw IllegalStateException("Rootfs resume response started at an unexpected byte offset.")
      }

      val body = response.body ?: throw IllegalStateException("Empty response body from $url")
      val responseBytes = body.contentLength()
      val totalBytes =
        contentRange?.groupValues?.get(3)?.toLongOrNull()
          ?: responseBytes
      if (contentRange != null) {
        val rangeEnd = contentRange.groupValues[2].toLongOrNull()
        if (rangeEnd == null ||
          totalBytes <= rangeEnd ||
          (responseBytes >= 0L && rangeEnd - offset + 1L != responseBytes)
        ) {
          throw IllegalStateException("Rootfs resume response included inconsistent byte counts.")
        }
      }
      checkAvailableStorage(
        rootfsDir = rootfsDir,
        cacheDir = cacheDir,
        archiveBytes = totalBytes,
        alreadyDownloadedBytes = if (isPartialResponse) offset else 0L,
      )
      Properties().apply {
        setProperty("url", url)
        setProperty("sha256", expectedSha256)
        setProperty("etag", response.header("ETag").orEmpty())
      }.store(partialMetadataFile.outputStream(), null)

      var receivedBytes = 0L
      var lastReportedPct = -1
      body.byteStream().use { input ->
        FileOutputStream(partialArchiveFile, isPartialResponse).use { output ->
          val buffer = ByteArray(32 * 1024)
          while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            output.write(buffer, 0, read)
            receivedBytes += read
            val downloadedBytes = (if (isPartialResponse) offset else 0L) + receivedBytes
            if (totalBytes > 0L) {
              val pct = ((downloadedBytes * 100) / totalBytes).toInt().coerceAtMost(100)
              if (pct >= lastReportedPct + 5 || pct == 100) {
                lastReportedPct = pct
                val mbDone = downloadedBytes / (1024.0 * 1024.0)
                val mbTotal = totalBytes / (1024.0 * 1024.0)
                updateProgress(
                  stage = ProotProvisionStage.DOWNLOADING_ROOTFS,
                  fraction = 0.08f + (0.20f * (pct / 100f)),
                  status =
                    "Downloading rootfs: ${"%.1f".format(mbDone)} / ${"%.1f".format(mbTotal)} MB ($pct%)",
                )
              }
            }
          }
        }
      }
      if (responseBytes >= 0L && receivedBytes != responseBytes) {
        throw IllegalStateException(
          "Incomplete rootfs download: received $receivedBytes of $responseBytes response bytes."
        )
      }
      if (totalBytes >= 0L && partialArchiveFile.length() != totalBytes) {
        throw IllegalStateException(
          "Incomplete rootfs download: received ${partialArchiveFile.length()} of $totalBytes total bytes."
        )
      }
    }

    val actualSha256 = sha256Of(partialArchiveFile)
    if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
      val cleanupSucceeded = deletePartialDownload(partialArchiveFile, partialMetadataFile)
      val cleanupMessage =
        if (cleanupSucceeded) "" else " Could not remove the invalid partial download."
      throw IllegalStateException("Rootfs SHA-256 verification failed.$cleanupMessage")
    }
    finalizeVerifiedArchive(partialArchiveFile, archiveFile, partialMetadataFile)
  }

  private fun finalizeVerifiedArchive(
    partialArchiveFile: File,
    archiveFile: File,
    partialMetadataFile: File,
  ) {
    if (archiveFile.exists() && !archiveFile.delete()) {
      throw IllegalStateException("Could not replace the previous rootfs archive.")
    }
    if (!partialArchiveFile.renameTo(archiveFile)) {
      throw IllegalStateException("Could not finalize the verified rootfs download.")
    }
    if (partialMetadataFile.exists() && !partialMetadataFile.delete()) {
      appendLog("[cleanup:warn] could not remove rootfs download metadata")
    }
  }

  private fun requirePartialDownloadRemoved(
    partialArchiveFile: File,
    partialMetadataFile: File,
  ) {
    if (!deletePartialDownload(partialArchiveFile, partialMetadataFile)) {
      throw IllegalStateException("Could not remove a stale partial rootfs download.")
    }
  }

  private fun deletePartialDownload(
    partialArchiveFile: File,
    partialMetadataFile: File,
  ): Boolean {
    val archiveRemoved = !partialArchiveFile.exists() || partialArchiveFile.delete()
    val metadataRemoved = !partialMetadataFile.exists() || partialMetadataFile.delete()
    return archiveRemoved && metadataRemoved
  }

  private fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buffer = ByteArray(32 * 1024)
      while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        if (read > 0) digest.update(buffer, 0, read)
      }
    }
    return digest.digest().toHexString()
  }

  private fun fetchExpectedSha256(archiveUrl: String): String {
    val cleanUrl = archiveUrl.substringBefore('?')
    val archiveName = cleanUrl.substringAfterLast('/')
    if (archiveName.isBlank()) throw IllegalArgumentException("Invalid rootfs archive URL.")
    val checksumsUrl = cleanUrl.substringBeforeLast('/') + "/SHA256SUMS"
    val request = Request.Builder().url(checksumsUrl).get().build()
    val checksumText =
      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
          throw IllegalStateException("HTTP ${response.code} while fetching rootfs checksums.")
        }
        response.body?.string()
          ?: throw IllegalStateException("Empty response from the rootfs checksum index.")
      }
    val matchingLine =
      checksumText.lineSequence().firstOrNull { line ->
        val fields = line.trim().split(Regex("\\s+"), limit = 2)
        fields.size == 2 && fields[1].trimStart('*').removePrefix("./") == archiveName
      } ?: throw IllegalStateException("No SHA-256 checksum found for $archiveName.")
    val checksum = matchingLine.trim().split(Regex("\\s+"), limit = 2).first()
    if (!SHA256_REGEX.matches(checksum)) {
      throw IllegalStateException("Invalid SHA-256 checksum for $archiveName.")
    }
    return checksum
  }

  private fun checkAvailableStorage(
    rootfsDir: File,
    cacheDir: File,
    archiveBytes: Long,
    alreadyDownloadedBytes: Long = 0L,
  ) {
    val projectsBytes = directorySizeBytes(File(rootfsDir, "root/projects"))
    val archiveSize = archiveBytes.coerceAtLeast(0L)
    val expandedRootfsBytes =
      maxOf(
        checkedMultiply(archiveSize, ROOTFS_EXPANSION_FACTOR),
        MIN_EXPANDED_ROOTFS_SPACE_BYTES,
      )
    val remainingArchiveBytes = (archiveSize - alreadyDownloadedBytes).coerceAtLeast(0L)
    val requiredBytes =
      checkedAdd(
        checkedAdd(remainingArchiveBytes, expandedRootfsBytes),
        projectsBytes,
      )
    val rootfsStorageDir = rootfsDir.absoluteFile.parentFile ?: rootfsDir.absoluteFile
    val availableBytes = minOf(rootfsStorageDir.usableSpace, cacheDir.usableSpace)
    if (availableBytes < requiredBytes) {
      throw IllegalStateException(
        "Not enough free storage for Ubuntu setup: need approximately ${requiredBytes / BYTES_PER_MEGABYTE} MB, " +
          "have ${availableBytes / BYTES_PER_MEGABYTE} MB."
      )
    }
  }

  private fun checkedMultiply(value: Long, multiplier: Long): Long {
    if (value > Long.MAX_VALUE / multiplier) {
      throw IllegalStateException("Rootfs archive is too large to estimate storage safely.")
    }
    return value * multiplier
  }

  private fun checkedAdd(left: Long, right: Long): Long {
    if (right > Long.MAX_VALUE - left) {
      throw IllegalStateException("Rootfs storage requirements exceed the supported size.")
    }
    return left + right
  }

  private fun directorySizeBytes(directory: File): Long {
    if (!directory.exists()) return 0L
    var total = 0L
    val pending = ArrayDeque<File>()
    pending.add(directory)
    while (pending.isNotEmpty()) {
      val file = pending.removeLast()
      if (Files.isSymbolicLink(file.toPath())) continue
      if (file.isDirectory) {
        val children =
          file.listFiles()
            ?: throw IllegalStateException("Could not inspect projects for storage requirements.")
        children.forEach(pending::add)
      } else if (file.isFile) {
        total = checkedAdd(total, file.length())
      }
    }
    return total
  }

  private fun ByteArray.toHexString(): String =
    joinToString(separator = "") { byte -> "%02x".format(byte) }

  private fun copyProjectEntry(source: File, destination: File) {
    val sourcePath = source.toPath()
    if (Files.isSymbolicLink(sourcePath)) {
      destination.parentFile?.mkdirs()
      val linkTarget = Files.readSymbolicLink(sourcePath)
      Files.createSymbolicLink(destination.toPath(), linkTarget)
    } else if (source.isDirectory) {
      if (!destination.mkdirs() && !destination.isDirectory) {
        throw IllegalStateException("Could not preserve project directory ${source.name}.")
      }
      val children =
        source.listFiles()
          ?: throw IllegalStateException("Could not read project directory ${source.absolutePath}.")
      children.forEach { child ->
        copyProjectEntry(child, File(destination, child.name))
      }
      destination.setExecutable(source.canExecute(), false)
      destination.setReadable(source.canRead(), false)
      destination.setWritable(source.canWrite(), false)
    } else if (source.isFile) {
      destination.parentFile?.mkdirs()
      source.copyTo(destination, overwrite = true)
      destination.setExecutable(source.canExecute(), false)
      destination.setReadable(source.canRead(), false)
      destination.setWritable(source.canWrite(), false)
    } else {
      throw IllegalStateException("Unsupported workspace entry ${source.absolutePath}.")
    }
  }

  private fun replaceRootfsDirectory(rootfsDir: File, stagingDir: File, backupDir: File) {
    val movedOldRootfs = rootfsDir.exists()
    if (movedOldRootfs && !rootfsDir.renameTo(backupDir)) {
      throw IllegalStateException("Could not move the existing Ubuntu rootfs to a backup.")
    }
    if (!stagingDir.renameTo(rootfsDir)) {
      if (movedOldRootfs && !backupDir.renameTo(rootfsDir)) {
        throw IllegalStateException(
          "Could not install the new Ubuntu rootfs or restore the previous rootfs at ${backupDir.absolutePath}."
        )
      }
      throw IllegalStateException("Could not activate the newly provisioned Ubuntu rootfs.")
    }
    if (backupDir.exists() && !backupDir.deleteRecursively()) {
      appendLog("[cleanup:warn] new rootfs is active, but the previous rootfs backup could not be removed")
    }
  }

  internal fun recoverInterruptedRootfsSwap(rootfsDir: File) {
    val stagingDir = File(rootfsDir.parentFile, "${rootfsDir.name}.provisioning")
    val backupDir = File(rootfsDir.parentFile, "${rootfsDir.name}.previous")
    if (backupDir.exists()) {
      if (rootfsDir.exists() && isUsableRootfs(rootfsDir)) {
        if (!backupDir.deleteRecursively()) {
          throw IllegalStateException("Could not clean up the previous Ubuntu rootfs backup.")
        }
      } else {
        if (rootfsDir.exists()) {
          preserveProjectsFromIncompleteRootfs(rootfsDir, backupDir)
          if (!rootfsDir.deleteRecursively()) {
            throw IllegalStateException("Could not remove the incomplete Ubuntu rootfs directory.")
          }
        }
        if (!backupDir.renameTo(rootfsDir)) {
          throw IllegalStateException("Could not restore the previous Ubuntu rootfs backup.")
        }
      }
    }
    if (stagingDir.exists() && !stagingDir.deleteRecursively()) {
      throw IllegalStateException("Could not clean up the interrupted rootfs staging directory.")
    }
  }

  private fun isUsableRootfs(rootfsDir: File): Boolean = hasUsableRootfs(rootfsDir)

  private fun preserveProjectsFromIncompleteRootfs(incompleteRootfs: File, backupRootfs: File) {
    val sourceProjects = File(incompleteRootfs, "root/projects")
    if (!sourceProjects.exists()) return
    if (Files.isSymbolicLink(sourceProjects.toPath()) || !sourceProjects.isDirectory) {
      throw IllegalStateException("Incomplete rootfs projects path is not a safe directory.")
    }

    val destinationProjects = File(backupRootfs, "root/projects")
    if (!destinationProjects.mkdirs() && !destinationProjects.isDirectory) {
      throw IllegalStateException("Could not prepare the previous rootfs projects directory.")
    }
    val projects =
      sourceProjects.listFiles()
        ?: throw IllegalStateException("Could not read projects from the incomplete rootfs.")
    projects.forEach { project ->
      mergeProjectEntryIfMissing(project, File(destinationProjects, project.name))
    }
  }

  private fun mergeProjectEntryIfMissing(source: File, destination: File) {
    val destinationPath = destination.toPath()
    val sourcePath = source.toPath()
    when {
      Files.isSymbolicLink(sourcePath) -> {
        if (destination.exists() || Files.isSymbolicLink(destinationPath)) return
        destination.parentFile?.mkdirs()
        Files.createSymbolicLink(destinationPath, Files.readSymbolicLink(sourcePath))
      }
      source.isDirectory -> {
        if (Files.isSymbolicLink(destinationPath)) return
        if (destination.exists() && !destination.isDirectory) return
        if (!destination.exists() && !destination.mkdirs() && !destination.isDirectory) {
          throw IllegalStateException("Could not preserve project directory ${source.name}.")
        }
        val children =
          source.listFiles()
            ?: throw IllegalStateException("Could not read project directory ${source.absolutePath}.")
        children.forEach { child ->
          mergeProjectEntryIfMissing(child, File(destination, child.name))
        }
      }
      source.isFile -> {
        if (destination.exists() || Files.isSymbolicLink(destinationPath)) return
        copyProjectEntry(source, destination)
      }
      else -> throw IllegalStateException("Unsupported workspace entry ${source.absolutePath}.")
    }
  }

  fun resetRuntimeKeepingProjects(rootfsDir: File): Result<Unit> {
    return runCatching {
      val projectsDir = File(rootfsDir, "root/projects")
      val backupProjects = File(rootfsDir.parentFile, "projects_preserve_backup")
      if (projectsDir.exists() && projectsDir.isDirectory) {
        if (backupProjects.exists()) backupProjects.deleteRecursively()
        backupProjects.mkdirs()
        projectsDir.listFiles()?.forEach { project ->
          copyProjectEntry(project, File(backupProjects, project.name))
        }
      }
      File(rootfsDir, "tmp").deleteRecursively()
      File(rootfsDir, "var/cache").deleteRecursively()
      if (backupProjects.exists()) {
        projectsDir.mkdirs()
        backupProjects.listFiles()?.forEach { project ->
          mergeProjectEntryIfMissing(project, File(projectsDir, project.name))
        }
        backupProjects.deleteRecursively()
      }
    }
  }

  fun ensureRootfsBaselineConfig(rootfsDir: File) {
    val etcDir = File(rootfsDir, "etc").apply { mkdirs() }
    val resolv = File(etcDir, "resolv.conf")
    if (Files.isSymbolicLink(resolv.toPath())) {
      Files.delete(resolv.toPath())
    }
    if (!resolv.exists() || resolv.readText().isBlank()) {
      resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
    }

    // 1. Force apt non-interactive defaults and skip heavy documentation/recommends
    val aptConfDir = File(etcDir, "apt/apt.conf.d").apply { mkdirs() }
    File(aptConfDir, "99proot").writeText(
      """
      APT::Install-Recommends "0";
      APT::Install-Suggests "0";
      APT::Get::Assume-Yes "true";
      APT::Get::Fix-Broken "true";
      Dpkg::Options {
         "--force-confdef";
         "--force-confold";
      };
      """.trimIndent() + "\n"
    )

    // 2. Prevent dpkg from unpacking doc/man files to save flash I/O on mobile devices
    val dpkgCfgDir = File(etcDir, "dpkg/dpkg.cfg.d").apply { mkdirs() }
    File(dpkgCfgDir, "01_nodoc").writeText(
      """
      path-exclude /usr/share/doc/*
      path-exclude /usr/share/man/*
      path-exclude /usr/share/groff/*
      path-exclude /usr/share/info/*
      path-exclude /usr/share/lintian/*
      path-exclude /usr/share/linda/*
      """.trimIndent() + "\n"
    )

    // 3. Stub policy-rc.d so invoke-rc.d never attempts to manage systemd/init services in PRoot
    val usrSbin = File(rootfsDir, "usr/sbin").apply { mkdirs() }
    val policyRcd = File(usrSbin, "policy-rc.d")
    policyRcd.writeText("#!/bin/sh\nexit 101\n")
    policyRcd.setExecutable(true, false)

    // 4. Stub mandb so man-db post-install triggers don't spend 10+ minutes indexing
    val usrBin = File(rootfsDir, "usr/bin").apply { mkdirs() }
    val mandbStub = File(usrBin, "mandb")
    if (!mandbStub.exists() || mandbStub.length() < 50L) {
      mandbStub.writeText("#!/bin/sh\nexit 0\n")
      mandbStub.setExecutable(true, false)
    }

    // 5. Environment variables for non-interactive package configuration
    val envFile = File(etcDir, "environment")
    if (!envFile.exists()) {
      envFile.writeText(
        "DEBIAN_FRONTEND=noninteractive\n" +
          "DEBCONF_NONINTERACTIVE_SEEN=true\n" +
          "NEEDRESTART_MODE=a\n" +
          "NEEDRESTART_SUSPEND=1\n" +
          "APT_LISTCHANGES_FRONTEND=none\n" +
          "UCF_FORCE_CONFFOLD=1\n"
      )
    }
    File(rootfsDir, "root/projects").mkdirs()

    // 6. In-PRoot interactive PTY bridge helper for persistent live shell sessions
    val ptyScript = File(rootfsDir, PTY_BRIDGE_SCRIPT_GUEST_PATH.removePrefix("/"))
    ptyScript.parentFile?.mkdirs()
    ptyScript.writeText(PTY_BRIDGE_SCRIPT_CONTENT)
    ptyScript.setReadable(true, false)
    ptyScript.setExecutable(true, false)
  }

  internal fun hasAptToolsReady(rootfsDir: File): Boolean =
    File(rootfsDir, "usr/bin/git").exists() &&
      File(rootfsDir, "usr/bin/curl").exists() &&
      File(rootfsDir, "usr/bin/python3").exists() &&
      (File(rootfsDir, "usr/bin/node").exists() || File(rootfsDir, "usr/bin/nodejs").exists()) &&
      File(rootfsDir, "usr/bin/npm").exists()

  private fun updateProgress(
    stage: ProotProvisionStage,
    fraction: Float,
    status: String,
    isRunning: Boolean = true,
  ) {
    _progress.update {
      it.copy(
        stage = stage,
        progressFraction = fraction.coerceIn(0f, 1f),
        statusMessage = status,
        errorMessage = null,
        isRunning = isRunning,
        isPaused = false,
      )
    }
  }

  private fun appendLog(line: String) {
    _progress.update { current ->
      current.copy(logLines = (current.logLines + line).takeLast(MAX_LOG_LINES))
    }
  }

  private fun failProgress(message: String) {
    _progress.update { current ->
      current.copy(
        stage = ProotProvisionStage.ERROR,
        statusMessage = "Setup failed",
        errorMessage = message,
        logLines = (current.logLines + "[error] $message").takeLast(MAX_LOG_LINES),
        isRunning = false,
        isPaused = false,
        pauseRequested = false,
      )
    }
  }

  internal fun parseAptDownloadPlan(output: String): Pair<Long, Int>? {
    val sizes =
      output.lineSequence()
        .mapNotNull { line ->
          val fields = line.trim().split(Regex("\\s+"))
          if (fields.size >= 3 && fields[0].startsWith("'http")) {
            fields[2].toLongOrNull()
          } else {
            null
          }
        }
        .toList()
    return sizes.takeIf { it.isNotEmpty() }?.let { it.sum() to it.size }
  }

  internal fun parseAptGetSizeBytes(line: String): Long? {
    val match = APT_SIZE_REGEX.find(line) ?: return null
    val value = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
    val multiplier =
      when (match.groupValues[2].lowercase()) {
        "b" -> 1.0
        "kb" -> 1024.0
        "mb" -> 1024.0 * 1024.0
        "gb" -> 1024.0 * 1024.0 * 1024.0
        else -> return null
      }
    return (value * multiplier).toLong()
  }

  internal fun parseVerifiedPackages(output: String): Set<String> =
    output.lineSequence()
      .mapNotNull { line ->
        val fields = line.trim().split(Regex("\\s+"))
        if (fields.size >= 2 && fields[0] == "installed") {
          fields[1].substringBefore(':')
        } else {
          null
        }
      }
      .toSet()

  internal fun parseUpgradablePackages(output: String): List<String> =
    output.lineSequence()
      .map(String::trim)
      .mapNotNull { line ->
        val packageName = line.substringBefore('/').trim()
        packageName.takeIf {
          '/' in line &&
            it.matches(Regex("^[a-zA-Z0-9][a-zA-Z0-9+.-]*(?::[a-zA-Z0-9-]+)?$")) &&
            !it.equals("Listing", ignoreCase = true)
        }?.substringBefore(':')
      }
      .distinct()
      .sorted()
      .toList()

  private fun formatMegabytes(bytes: Long): String =
    "%.1f".format(bytes.toDouble() / BYTES_PER_MEGABYTE)

  companion object {
    const val MARKER_ROOTFS_READY = ".shellpilot_rootfs_ready"
    private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")
    private const val ROOTFS_EXPANSION_FACTOR = 4L
    private const val MIN_EXPANDED_ROOTFS_SPACE_BYTES = 2L * 1024L * 1024L * 1024L
    private const val BYTES_PER_MEGABYTE = 1024L * 1024L
    private val CONTENT_RANGE_REGEX = Regex("^bytes (\\d+)-(\\d+)/(\\d+)$")
    private val APT_SIZE_REGEX = Regex("\\[(\\d+(?:[,.]\\d+)?)\\s*(B|kB|KB|MB|GB)\\]", RegexOption.IGNORE_CASE)
    const val PTY_BRIDGE_SCRIPT_GUEST_PATH = "/usr/local/share/shellpilot-pty.py"
    private const val MAX_LOG_LINES = 250

    private val REQUIRED_APT_PACKAGES =
      setOf("curl", "git", "ca-certificates", "build-essential", "python3", "python3-pip", "nodejs", "npm")
    private const val APT_ENV =
      "DEBIAN_FRONTEND=noninteractive DEBCONF_NONINTERACTIVE_SEEN=true NEEDRESTART_MODE=a NEEDRESTART_SUSPEND=1 "
    private const val APT_LOCK_OPTIONS = "-o DPkg::Lock::Timeout=180"
    private const val APT_PACKAGE_LIST = "curl git ca-certificates build-essential python3 python3-pip nodejs npm"
    const val APT_UPDATE_COMMAND = "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} update"
    const val APT_LIST_UPGRADABLE_COMMAND = "apt list --upgradable"
    const val APT_PRINT_UPGRADES_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} --print-uris --yes upgrade"
    const val APT_DOWNLOAD_UPGRADES_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} --download-only --yes upgrade"
    const val APT_INSTALL_UPGRADES_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} --no-download --yes upgrade"
    const val APT_VERIFY_UPGRADES_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} check"
    const val APT_PRINT_URIS_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} --print-uris --yes --no-install-recommends --no-upgrade install $APT_PACKAGE_LIST"
    const val APT_DOWNLOAD_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} --download-only --yes --no-install-recommends --no-upgrade install $APT_PACKAGE_LIST"
    const val APT_CONFIGURE_COMMAND =
      "${APT_ENV}apt-get ${APT_LOCK_OPTIONS} --no-download --yes --no-install-recommends --no-upgrade install $APT_PACKAGE_LIST"
    val APT_VERIFY_COMMAND =
      "dpkg-query -W -f='\${db:Status-Status} \${binary:Package}\\n' $APT_PACKAGE_LIST"

    val PTY_BRIDGE_SCRIPT_CONTENT: String =
      """
      #!/usr/bin/env python3
      import fcntl
      import os
      import pty
      import select
      import signal
      import struct
      import sys
      import termios


      def set_winsize(fd, rows, cols):
          try:
              fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack("HHHH", rows, cols, 0, 0))
          except Exception:
              pass


      def main():
          cmd = sys.argv[1:] if len(sys.argv) > 1 else ["/bin/bash", "--login", "-i"]
          rows = int(os.environ.get("LINES", "28"))
          cols = int(os.environ.get("COLUMNS", "80"))
          master_fd, slave_fd = pty.openpty()
          set_winsize(slave_fd, rows, cols)

          pid = os.fork()
          if pid == 0:
              os.close(master_fd)
              os.setsid()
              try:
                  fcntl.ioctl(slave_fd, termios.TIOCSCTTY, 0)
              except Exception:
                  pass
              os.dup2(slave_fd, 0)
              os.dup2(slave_fd, 1)
              os.dup2(slave_fd, 2)
              if slave_fd > 2:
                  os.close(slave_fd)
              os.execvp(cmd[0], cmd)
              os._exit(127)

          os.close(slave_fd)

          def on_sigwinch(_signum, _frame):
              try:
                  r = int(os.environ.get("LINES", str(rows)))
                  c = int(os.environ.get("COLUMNS", str(cols)))
                  set_winsize(master_fd, r, c)
              except Exception:
                  pass

          try:
              signal.signal(signal.SIGWINCH, on_sigwinch)
          except Exception:
              pass

          stdin_fd = sys.stdin.fileno()
          stdout_fd = sys.stdout.fileno()
          stdin_open = True

          try:
              while True:
                  watch = [master_fd] + ([stdin_fd] if stdin_open else [])
                  rlist, _, _ = select.select(watch, [], [], 0.25)
                  if master_fd in rlist:
                      try:
                          data = os.read(master_fd, 8192)
                      except OSError:
                          data = b""
                      if not data:
                          break
                      os.write(stdout_fd, data)
                  if stdin_fd in rlist:
                      try:
                          inp = os.read(stdin_fd, 4096)
                      except OSError:
                          inp = b""
                      if not inp:
                          stdin_open = False
                      else:
                          while b"\x1b]999;resize;" in inp:
                              idx = inp.find(b"\x1b]999;resize;")
                              end = inp.find(b"\x07", idx)
                              if end == -1:
                                  break
                              prefix = inp[:idx]
                              if prefix:
                                  os.write(master_fd, prefix)
                              ctrl = inp[idx + 13:end].decode("ascii", errors="ignore")
                              parts = ctrl.split(";")
                              if len(parts) == 2:
                                  try:
                                      set_winsize(master_fd, max(8, int(parts[0])), max(20, int(parts[1])))
                                  except Exception:
                                      pass
                              inp = inp[end + 1:]
                          if inp:
                              os.write(master_fd, inp)
          finally:
              try:
                  os.close(master_fd)
              except Exception:
                  pass

          try:
              _, status = os.waitpid(pid, 0)
              if os.WIFEXITED(status):
                  sys.exit(os.WEXITSTATUS(status))
              elif os.WIFSIGNALED(status):
                  sys.exit(128 + os.WTERMSIG(status))
          except Exception:
              pass


      if __name__ == "__main__":
          main()
      """.trimIndent() + "\n"

    val DEFAULT_UBUNTU_ARM64_URLS: List<String> =
      listOf(ProotLinuxManager.FALLBACK_UBUNTU_ARM64_URL)
  }
}
