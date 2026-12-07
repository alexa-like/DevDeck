package com.shellpilot.app.data.sandbox

import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Provisions the Ubuntu 24.04 ARM64 rootfs and installs developer tools + AI coding CLIs
 * (@anthropic-ai/claude-code and @openai/codex) inside the PRoot container.
 */
class CliProvisioner(
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(120, TimeUnit.SECONDS)
      .build(),
  private val rootfsUrls: List<String> = emptyList(),
) {

  private val _progress = MutableStateFlow(ProotSetupProgress())
  val progress: StateFlow<ProotSetupProgress> = _progress.asStateFlow()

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
      if (_progress.value.isRunning) {
        return@withContext Result.failure(
          IllegalStateException("Ubuntu & CLI setup is already running.")
        )
      }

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

      return@withContext try {
        val rootfsMarker = File(rootfsDir, MARKER_ROOTFS_READY)
        val cliMarker = File(rootfsDir, MARKER_CLI_READY)

        if (forceReinstall || !rootfsMarker.exists()) {
          downloadAndExtractRootfs(rootfsDir, cacheDir, resolveRootfsUrls)
        } else {
          appendLog("[rootfs] Ubuntu 24.04 ARM64 rootfs already extracted at ${rootfsDir.absolutePath}")
        }

        ensureRootfsBaselineConfig(rootfsDir)

        val brokenCliDetected = hasBrokenCliStub(rootfsDir)
        if (!forceReinstall && cliMarker.exists() && brokenCliDetected) {
          appendLog("[cli] Detected incomplete AI CLI native binary (stub); repairing installation...")
          cliMarker.delete()
        }

        if (forceReinstall || !cliMarker.exists()) {
          val aptReady = !forceReinstall && hasAptToolsReady(rootfsDir)
          if (aptReady) {
            appendLog("[apt] Dev tools (curl, git, python3, nodejs, npm) already installed; skipping apt-get.")
          } else {
            updateProgress(
              stage = ProotProvisionStage.INSTALLING_APT_TOOLS,
              fraction = 0.45f,
              status = "Installing curl, git, build-essential, python3, nodejs, npm...",
            )
            appendLog("[apt] running: $APT_INSTALL_COMMAND")

            val aptResult =
              runInProot(APT_INSTALL_COMMAND, "/root", 900_000L) { isErr, line ->
                appendLog(if (isErr) "[apt:err] $line" else "[apt] $line")
                val clean = line.trim()
                when {
                  clean.startsWith("Get:") -> {
                    val pkg = clean.substringAfter("Get:").take(45)
                    updateProgress(
                      stage = ProotProvisionStage.INSTALLING_APT_TOOLS,
                      fraction = 0.48f,
                      status = "Downloading packages ($pkg)...",
                    )
                  }
                  clean.startsWith("Unpacking") -> {
                    val pkg = clean.removePrefix("Unpacking").trim().take(40)
                    updateProgress(
                      stage = ProotProvisionStage.INSTALLING_APT_TOOLS,
                      fraction = 0.58f,
                      status = "Unpacking $pkg...",
                    )
                  }
                  clean.startsWith("Setting up") -> {
                    val pkg = clean.removePrefix("Setting up").trim().take(40)
                    updateProgress(
                      stage = ProotProvisionStage.INSTALLING_APT_TOOLS,
                      fraction = 0.68f,
                      status = "Configuring $pkg...",
                    )
                  }
                  clean.startsWith("Processing triggers") -> {
                    updateProgress(
                      stage = ProotProvisionStage.INSTALLING_APT_TOOLS,
                      fraction = 0.74f,
                      status = "Processing package triggers...",
                    )
                  }
                }
              }
            if (aptResult.exitCode != 0) {
              val hasEssential =
                File(rootfsDir, "usr/bin/git").exists() &&
                  (File(rootfsDir, "usr/bin/node").exists() || File(rootfsDir, "usr/bin/nodejs").exists()) &&
                  File(rootfsDir, "usr/bin/curl").exists()
              if (hasEssential) {
                appendLog("[apt:warn] apt finished with exit code ${aptResult.exitCode}, but essential tools (git, node, curl) are verified. Continuing...")
              } else {
                val errDetail =
                  aptResult.stderr.ifBlank { aptResult.stdout.takeLast(300) }.ifBlank {
                    "exit code ${aptResult.exitCode}"
                  }
                val msg = "apt-get installation failed: $errDetail"
                failProgress(msg)
                return@withContext Result.failure(IllegalStateException(msg))
              }
            }
          }

          updateProgress(
            stage = ProotProvisionStage.INSTALLING_AI_CLIS,
            fraction = 0.78f,
            status = "Installing @anthropic-ai/claude-code and @openai/codex native binaries...",
          )
          appendLog("[npm] running: $NPM_AI_CLI_INSTALL_COMMAND")

          val npmResult =
            runInProot(NPM_AI_CLI_INSTALL_COMMAND, "/root/projects", 900_000L) { isErr, line ->
              appendLog(if (isErr) "[npm:err] $line" else "[npm] $line")
              val clean = line.trim()
              when {
                clean.contains("[verify-cli]") -> {
                  val detail = clean.substringAfter("[verify-cli]").trim().ifBlank {
                    "Verifying AI CLI native binaries..."
                  }
                  updateProgress(
                    stage = ProotProvisionStage.INSTALLING_AI_CLIS,
                    fraction = 0.94f,
                    status = detail.take(70),
                  )
                }
                clean.contains("added") || clean.contains("packages") -> {
                  updateProgress(
                    stage = ProotProvisionStage.INSTALLING_AI_CLIS,
                    fraction = 0.88f,
                    status = "Finalizing and verifying AI CLI native binaries...",
                  )
                }
              }
            }
          if (npmResult.exitCode != 0) {
            val verifiedOnDisk = !hasBrokenCliStub(rootfsDir) && hasNativeCliBinariesOnDisk(rootfsDir)
            if (verifiedOnDisk) {
              appendLog("[npm:warn] npm exited with code ${npmResult.exitCode}, but AI CLI native binaries were verified. Continuing...")
            } else {
              val errDetail =
                npmResult.stderr.ifBlank { npmResult.stdout.takeLast(300) }.ifBlank {
                  "exit code ${npmResult.exitCode}"
                }
              val msg = "AI CLI installation failed: $errDetail"
              failProgress(msg)
              return@withContext Result.failure(IllegalStateException(msg))
            }
          } else if (hasBrokenCliStub(rootfsDir)) {
            val msg = "AI CLI installation failed: claude native binary stub was not replaced."
            failProgress(msg)
            return@withContext Result.failure(IllegalStateException(msg))
          }

          linkGuestCliBinaries(rootfsDir)
          cliMarker.writeText("provisioned_at=${System.currentTimeMillis()}\n")
        } else {
          appendLog("[cli] AI coding CLIs already provisioned.")
        }

        updateProgress(
          stage = ProotProvisionStage.READY,
          fraction = 1.0f,
          status = "Ubuntu 24.04 ARM64, dev tools, and AI CLIs ready in /root/projects.",
          isRunning = false,
        )
        appendLog("[done] environment ready! Run diagnostic check to verify.")
        Result.success(Unit)
      } catch (t: Throwable) {
        val msg = t.message ?: t.javaClass.simpleName
        failProgress(msg)
        Result.failure(t)
      }
    }

  private fun downloadAndExtractRootfs(
    rootfsDir: File,
    cacheDir: File,
    resolveRootfsUrls: ((OkHttpClient, (String) -> Unit) -> List<String>)? = null,
  ) {
    if (!cacheDir.exists()) cacheDir.mkdirs()
    val archiveFile = File(cacheDir, "ubuntu-base-24.04-arm64.tar.gz")

    updateProgress(
      stage = ProotProvisionStage.DOWNLOADING_ROOTFS,
      fraction = 0.08f,
      status = "Downloading Ubuntu 24.04 ARM64 base rootfs...",
    )

    val candidateUrls =
      when {
        rootfsUrls.isNotEmpty() -> rootfsUrls
        resolveRootfsUrls != null -> resolveRootfsUrls(okHttpClient) { appendLog(it) }
        else ->
          ProotLinuxManager.resolveUbuntuArm64RootfsUrls(okHttpClient = okHttpClient) {
            appendLog(it)
          }
      }

    var lastError: Throwable? = null
    var downloaded = false
    for (url in candidateUrls) {
      appendLog("[download] fetching $url")
      val attempt = runCatching {
        val request = Request.Builder().url(url).get().build()
        okHttpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            throw IllegalStateException("HTTP ${response.code} from $url")
          }
          val body = response.body ?: throw IllegalStateException("Empty response body from $url")
          val totalBytes = body.contentLength()
          var readTotal = 0L
          var lastReportedPct = -1

          body.byteStream().use { input ->
            FileOutputStream(archiveFile).use { output ->
              val buffer = ByteArray(32 * 1024)
              while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                output.write(buffer, 0, read)
                readTotal += read
                if (totalBytes > 0L) {
                  val pct = ((readTotal * 100) / totalBytes).toInt()
                  if (pct >= lastReportedPct + 5 || pct == 100) {
                    lastReportedPct = pct
                    val mbDone = readTotal / (1024.0 * 1024.0)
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
        }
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
    if (!rootfsDir.exists()) rootfsDir.mkdirs()

    val stats =
      archiveFile.inputStream().use { fis ->
        TarGzExtractor.extract(fis, rootfsDir) { entries, bytes ->
          val mb = bytes / (1024.0 * 1024.0)
          updateProgress(
            stage = ProotProvisionStage.EXTRACTING_ROOTFS,
            fraction = (0.30f + (entries.coerceAtMost(4000) / 4000f) * 0.14f).coerceAtMost(0.44f),
            status = "Extracting rootfs ($entries entries, ${"%.1f".format(mb)} MB)...",
          )
        }
      }
    archiveFile.delete()

    appendLog(
      "[extract] completed: ${stats.filesExtracted} files, ${stats.directoriesCreated} dirs, ${stats.symlinksCreated} symlinks"
    )
    File(rootfsDir, MARKER_ROOTFS_READY).writeText("extracted_at=${System.currentTimeMillis()}\n")
  }

  fun ensureRootfsBaselineConfig(rootfsDir: File) {
    val etcDir = File(rootfsDir, "etc").apply { mkdirs() }
    val resolv = File(etcDir, "resolv.conf")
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

    // 5. Environment variables for non-interactive debconf and libuv PRoot compatibility
    val envFile = File(etcDir, "environment")
    if (!envFile.exists() || !envFile.readText().contains("UV_USE_IO_URING")) {
      envFile.writeText(
        "UV_USE_IO_URING=0\n" +
          "DEBIAN_FRONTEND=noninteractive\n" +
          "DEBCONF_NONINTERACTIVE_SEEN=true\n" +
          "NEEDRESTART_MODE=a\n" +
          "NEEDRESTART_SUSPEND=1\n" +
          "APT_LISTCHANGES_FRONTEND=none\n" +
          "UCF_FORCE_CONFFOLD=1\n"
      )
    }
    val profileDir = File(etcDir, "profile.d").apply { mkdirs() }
    File(profileDir, "proot-node.sh").writeText(
      "export UV_USE_IO_URING=0\n"
    )

    // 6. Pre-create npm directories and set full permissions so npm never fails trying to mkdir /usr
    val baselineDirs =
      listOf(
        "tmp",
        "proc",
        "sys",
        "dev",
        "usr/local",
        "usr/local/bin",
        "usr/local/lib",
        "usr/local/lib/node_modules",
        "usr/local/share",
        "root",
        "root/projects",
        "root/.npm",
        "root/.npm/_logs",
        "root/.npm-global",
        "root/.npm-global/bin",
        "root/.npm-global/lib",
        "root/.npm-global/lib/node_modules",
        "root/.cache",
        "root/.config",
      )
    baselineDirs.forEach { path ->
      File(rootfsDir, path).apply {
        mkdirs()
        setReadable(true, false)
        setWritable(true, false)
        setExecutable(true, false)
      }
    }

    // 7. Global npm configuration: force foreground postinstall scripts & optional platform packages
    val npmrcContent =
      """
      prefix=/usr/local
      cache=/root/.npm
      fund=false
      audit=false
      update-notifier=false
      foreground-scripts=true
      ignore-scripts=false
      include=optional
      loglevel=warn
      """.trimIndent() + "\n"

    File(etcDir, "npmrc").writeText(npmrcContent)
    File(rootfsDir, "root/.npmrc").writeText(npmrcContent)

    // 8. In-PRoot verification & native binary repair helper for Claude Code & Codex
    val verifyScript = File(rootfsDir, VERIFY_CLIS_SCRIPT_GUEST_PATH.removePrefix("/"))
    verifyScript.parentFile?.mkdirs()
    verifyScript.writeText(VERIFY_CLIS_SCRIPT_CONTENT)
    verifyScript.setReadable(true, false)
    verifyScript.setExecutable(true, false)

    // 9. In-PRoot interactive PTY bridge helper for persistent live shell sessions
    val ptyScript = File(rootfsDir, PTY_BRIDGE_SCRIPT_GUEST_PATH.removePrefix("/"))
    ptyScript.parentFile?.mkdirs()
    ptyScript.writeText(PTY_BRIDGE_SCRIPT_CONTENT)
    ptyScript.setReadable(true, false)
    ptyScript.setExecutable(true, false)

    // 10. Clean up any broken host-path symlinks left by previous provisioning runs
    cleanBrokenHostSymlinks(rootfsDir)
  }

  internal fun hasAptToolsReady(rootfsDir: File): Boolean =
    File(rootfsDir, "usr/bin/git").exists() &&
      File(rootfsDir, "usr/bin/curl").exists() &&
      File(rootfsDir, "usr/bin/python3").exists() &&
      (File(rootfsDir, "usr/bin/node").exists() || File(rootfsDir, "usr/bin/nodejs").exists()) &&
      File(rootfsDir, "usr/bin/npm").exists()

  internal fun hasBrokenCliStub(rootfsDir: File): Boolean {
    val claudeExeCandidates =
      listOf(
        File(rootfsDir, "usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),
        File(rootfsDir, "root/.npm-global/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),
        File(rootfsDir, "root/projects/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),
      )
    val existingClaudeExe = claudeExeCandidates.filter { it.exists() || Files.isSymbolicLink(it.toPath()) }
    for (candidate in existingClaudeExe) {
      val resolved = resolveWithinRootfs(rootfsDir, candidate) ?: continue
      if (resolved.isFile && isClaudeStubFile(resolved)) {
        return true
      }
    }

    val codexPkgCandidates =
      listOf(
        File(rootfsDir, "usr/local/lib/node_modules/@openai/codex"),
        File(rootfsDir, "root/.npm-global/lib/node_modules/@openai/codex"),
        File(rootfsDir, "root/projects/node_modules/@openai/codex"),
      )
    for (codexDir in codexPkgCandidates) {
      if (codexDir.exists()) {
        val hasArm64Vendor =
          File(codexDir.parentFile, "codex-linux-arm64/vendor").exists() ||
            File(codexDir, "node_modules/@openai/codex-linux-arm64/vendor").exists()
        if (!hasArm64Vendor) return true
      }
    }
    return false
  }

  internal fun hasNativeCliBinariesOnDisk(rootfsDir: File): Boolean {
    val claudeExeCandidates =
      listOf(
        File(rootfsDir, "usr/local/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),
        File(rootfsDir, "root/.npm-global/lib/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),
        File(rootfsDir, "root/projects/node_modules/@anthropic-ai/claude-code/bin/claude.exe"),
      )
    val hasClaude =
      claudeExeCandidates.any { candidate ->
        val resolved = resolveWithinRootfs(rootfsDir, candidate)
        resolved != null && resolved.isFile && resolved.length() > MIN_NATIVE_BINARY_BYTES && !isClaudeStubFile(resolved)
      }

    val codexVendorCandidates =
      listOf(
        File(rootfsDir, "usr/local/lib/node_modules/@openai/codex-linux-arm64/vendor"),
        File(rootfsDir, "usr/local/lib/node_modules/@openai/codex/node_modules/@openai/codex-linux-arm64/vendor"),
        File(rootfsDir, "root/.npm-global/lib/node_modules/@openai/codex-linux-arm64/vendor"),
        File(rootfsDir, "root/.npm-global/lib/node_modules/@openai/codex/node_modules/@openai/codex-linux-arm64/vendor"),
        File(rootfsDir, "root/projects/node_modules/@openai/codex-linux-arm64/vendor"),
        File(rootfsDir, "root/projects/node_modules/@openai/codex/node_modules/@openai/codex-linux-arm64/vendor"),
      )
    val hasCodex = codexVendorCandidates.any { it.exists() }
    return hasClaude && hasCodex
  }

  private fun isClaudeStubFile(file: File): Boolean {
    if (!file.exists() || !file.isFile) return false
    if (file.length() < MIN_NATIVE_BINARY_BYTES) {
      val preview = runCatching { file.inputStream().use { it.readNBytes(512).toString(Charsets.UTF_8) } }.getOrDefault("")
      if (preview.contains("claude native binary not installed") || !preview.startsWith("\u007fELF")) {
        return true
      }
    }
    return false
  }

  private fun resolveWithinRootfs(rootfsDir: File, file: File): File? {
    var current = file
    repeat(8) {
      val path = current.toPath()
      if (!Files.isSymbolicLink(path)) {
        return current
      }
      val rawTarget = runCatching { Files.readSymbolicLink(path).toString() }.getOrNull() ?: return null
      current =
        if (rawTarget.startsWith("/")) {
          if (rawTarget.startsWith(rootfsDir.absolutePath)) {
            File(rawTarget)
          } else {
            File(rootfsDir, rawTarget.removePrefix("/"))
          }
        } else {
          File(current.parentFile ?: rootfsDir, rawTarget).canonicalFile
        }
    }
    return current
  }

  private fun cleanBrokenHostSymlinks(rootfsDir: File) {
    val hostRootPrefix = rootfsDir.absolutePath
    val dirs =
      listOf(
        File(rootfsDir, "usr/local/bin"),
        File(rootfsDir, "usr/bin"),
      )
    for (dir in dirs) {
      if (!dir.exists()) continue
      dir.listFiles()?.forEach { entry ->
        val path = entry.toPath()
        if (Files.isSymbolicLink(path)) {
          val target = runCatching { Files.readSymbolicLink(path).toString() }.getOrNull().orEmpty()
          if (target.startsWith(hostRootPrefix) || target.startsWith("/data/user/") || target.startsWith("/data/data/")) {
            val guestRelative =
              if (target.startsWith(hostRootPrefix)) {
                "/" + target.removePrefix(hostRootPrefix).removePrefix("/")
              } else {
                null
              }
            runCatching { Files.deleteIfExists(path) }
            if (!guestRelative.isNullOrBlank()) {
              runCatching { android.system.Os.symlink(guestRelative, entry.absolutePath) }
            }
          }
        }
      }
    }
  }

  internal fun linkGuestCliBinaries(rootfsDir: File) {
    cleanBrokenHostSymlinks(rootfsDir)
    val candidateBinDirs =
      listOf(
        File(rootfsDir, "root/projects/node_modules/.bin"),
        File(rootfsDir, "root/.npm-global/bin"),
      )
    val targetBinDirs =
      listOf(
        File(rootfsDir, "usr/local/bin").apply { mkdirs() },
        File(rootfsDir, "usr/bin").apply { mkdirs() },
      )
    for (sourceDir in candidateBinDirs) {
      if (sourceDir.exists()) {
        sourceDir.listFiles()?.forEach { bin ->
          val guestTarget = "/" + bin.relativeTo(rootfsDir).invariantSeparatorsPath
          for (targetDir in targetBinDirs) {
            val dest = File(targetDir, bin.name)
            val destPath = dest.toPath()
            if (!dest.exists() && !Files.isSymbolicLink(destPath)) {
              runCatching {
                android.system.Os.symlink(guestTarget, dest.absolutePath)
              }.onFailure {
                runCatching {
                  dest.writeText("#!/bin/sh\nexec \"$guestTarget\" \"$@\"\n")
                }
              }
              dest.setExecutable(true, false)
            }
          }
        }
      }
    }
  }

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
      )
    }
  }

  companion object {
    const val MARKER_ROOTFS_READY = ".shellpilot_rootfs_ready"
    const val MARKER_CLI_READY = ".shellpilot_cli_ready"
    const val VERIFY_CLIS_SCRIPT_GUEST_PATH = "/usr/local/share/shellpilot-verify-clis.cjs"
    const val PTY_BRIDGE_SCRIPT_GUEST_PATH = "/usr/local/share/shellpilot-pty.py"
    private const val MIN_NATIVE_BINARY_BYTES = 65_536L
    private const val MAX_LOG_LINES = 250

    const val APT_INSTALL_COMMAND =
      "DEBIAN_FRONTEND=noninteractive DEBCONF_NONINTERACTIVE_SEEN=true NEEDRESTART_MODE=a NEEDRESTART_SUSPEND=1 apt-get update && " +
        "DEBIAN_FRONTEND=noninteractive DEBCONF_NONINTERACTIVE_SEEN=true NEEDRESTART_MODE=a NEEDRESTART_SUSPEND=1 apt-get install -y " +
        "curl git ca-certificates build-essential python3 python3-pip nodejs npm"

    const val NPM_AI_CLI_INSTALL_COMMAND =
      "export UV_USE_IO_URING=0 && unset npm_config_omit npm_config_ignore_scripts && " +
        "mkdir -p /usr/local/bin /usr/local/lib/node_modules /root/.npm/_logs /root/.npm-global/bin /root/.npm-global/lib/node_modules /root/projects /usr/bin && " +
        "(command -v node >/dev/null 2>&1 || ln -sf /usr/bin/nodejs /usr/bin/node 2>/dev/null || true) && " +
        "(UV_USE_IO_URING=0 npm install -g @anthropic-ai/claude-code @openai/codex --prefix /usr/local --include=optional --foreground-scripts --no-audit --no-fund || " +
        "(UV_USE_IO_URING=0 npm install -g @anthropic-ai/claude-code --prefix /usr/local --include=optional --foreground-scripts --no-audit --no-fund && " +
        "UV_USE_IO_URING=0 npm install -g @openai/codex --prefix /usr/local --include=optional --foreground-scripts --no-audit --no-fund) || " +
        "UV_USE_IO_URING=0 npm install -g @anthropic-ai/claude-code @openai/codex --prefix /root/.npm-global --include=optional --foreground-scripts --no-audit --no-fund || " +
        "(cd /root/projects && UV_USE_IO_URING=0 npm install --include=optional --foreground-scripts --no-audit --no-fund @anthropic-ai/claude-code @openai/codex)) && " +
        "UV_USE_IO_URING=0 node $VERIFY_CLIS_SCRIPT_GUEST_PATH && " +
        "mkdir -p /root/projects"

    val VERIFY_CLIS_SCRIPT_CONTENT: String =
      """
      #!/usr/bin/env node
      'use strict';

      const fs = require('fs');
      const path = require('path');
      const { spawnSync } = require('child_process');

      const PREFIXES = [
        { name: 'global (/usr/local)', nodeModules: '/usr/local/lib/node_modules', binDir: '/usr/local/bin', npmArgs: ['-g', '--prefix', '/usr/local'], cwd: '/root' },
        { name: 'user (~/.npm-global)', nodeModules: '/root/.npm-global/lib/node_modules', binDir: '/root/.npm-global/bin', npmArgs: ['-g', '--prefix', '/root/.npm-global'], cwd: '/root' },
        { name: 'local (/root/projects)', nodeModules: '/root/projects/node_modules', binDir: '/root/projects/node_modules/.bin', npmArgs: [], cwd: '/root/projects' },
      ];

      function log(msg) {
        console.log('[verify-cli] ' + msg);
      }

      function isElfBinary(filePath) {
        try {
          const st = fs.statSync(filePath);
          if (!st.isFile() || st.size < 65536) return false;
          const fd = fs.openSync(filePath, 'r');
          try {
            const hdr = Buffer.alloc(4);
            const n = fs.readSync(fd, hdr, 0, 4, 0);
            return n === 4 && hdr[0] === 0x7f && hdr[1] === 0x45 && hdr[2] === 0x4c && hdr[3] === 0x46;
          } finally {
            fs.closeSync(fd);
          }
        } catch {
          return false;
        }
      }

      function readJson(filePath) {
        return JSON.parse(fs.readFileSync(filePath, 'utf8'));
      }

      function findInstalledPackage(pkgName) {
        for (const p of PREFIXES) {
          const dir = path.join(p.nodeModules, pkgName);
          const pkgJson = path.join(dir, 'package.json');
          if (fs.existsSync(pkgJson)) {
            return { prefix: p, dir, pkg: readJson(pkgJson) };
          }
        }
        return null;
      }

      function runNpm(args, cwd) {
        const env = { ...process.env, UV_USE_IO_URING: '0' };
        delete env.npm_config_omit;
        delete env.npm_config_ignore_scripts;
        log('Running: npm ' + args.join(' '));
        const res = spawnSync('npm', args, { cwd, env, stdio: 'inherit' });
        if (res.error) throw res.error;
        return res.status ?? 1;
      }

      function ensureSymlink(targetGuestPath, linkPath) {
        fs.mkdirSync(path.dirname(linkPath), { recursive: true });
        try {
          fs.lstatSync(linkPath);
          fs.unlinkSync(linkPath);
        } catch {
          // Not present
        }
        try {
          fs.symlinkSync(targetGuestPath, linkPath);
        } catch {
          fs.writeFileSync(linkPath, '#!/bin/sh\nexec "' + targetGuestPath + '" "${'$'}@"\n', { mode: 0o755 });
        }
        try { fs.chmodSync(targetGuestPath, 0o755); } catch {}
        try { fs.chmodSync(linkPath, 0o755); } catch {}
      }

      function resolveArchSuffix() {
        const a = process.arch;
        if (a === 'arm64') return 'linux-arm64';
        if (a === 'x64') return 'linux-x64';
        return 'linux-' + a;
      }

      function detectIsMusl() {
        try {
          const report = typeof process.report?.getReport === 'function' ? process.report.getReport() : null;
          return report != null && report.header?.glibcVersionRuntime === undefined;
        } catch {
          return false;
        }
      }

      function verifyAndFixClaude() {
        const found = findInstalledPackage('@anthropic-ai/claude-code');
        if (!found) {
          throw new Error('@anthropic-ai/claude-code is not installed in any node_modules prefix.');
        }
        const { prefix, dir, pkg } = found;
        const binExe = path.join(dir, 'bin', 'claude.exe');
        const suffix = resolveArchSuffix() + (detectIsMusl() ? '-musl' : '');
        const nativePkgName = '@anthropic-ai/claude-code-' + suffix;
        const nativeCandidates = [
          path.join(prefix.nodeModules, nativePkgName, 'claude'),
          path.join(dir, 'node_modules', nativePkgName, 'claude'),
        ];

        if (!isElfBinary(binExe)) {
          log('claude bin/claude.exe is missing or still placeholder stub; checking ' + nativePkgName + '...');
          let nativeBin = nativeCandidates.find((c) => isElfBinary(c));
          if (!nativeBin) {
            for (const candBin of nativeCandidates) {
              const candDir = path.dirname(candBin);
              if (fs.existsSync(candDir)) {
                try { fs.rmSync(candDir, { recursive: true, force: true }); } catch {}
              }
            }
            const optVersion = (pkg.optionalDependencies && pkg.optionalDependencies[nativePkgName]) || 'latest';
            const spec = nativePkgName + '@' + optVersion;
            log('Installing missing native binary package: ' + spec);
            const status = runNpm(
              ['install', ...prefix.npmArgs, spec, '--force', '--no-save', '--no-audit', '--no-fund', '--foreground-scripts'],
              prefix.cwd,
            );
            if (status !== 0) {
              throw new Error('Failed to install ' + spec + ' (npm exit ' + status + ')');
            }
            nativeBin = nativeCandidates.find((c) => isElfBinary(c));
          }

          const installScript = path.join(dir, 'install.cjs');
          if (fs.existsSync(installScript)) {
            log('Running postinstall: node ' + installScript);
            const env = { ...process.env, UV_USE_IO_URING: '0' };
            delete env.npm_config_omit;
            delete env.npm_config_ignore_scripts;
            const post = spawnSync(process.execPath, [installScript], { cwd: dir, env, stdio: 'inherit' });
            if (post.status !== 0) {
              log('install.cjs exited with code ' + post.status + '; attempting direct binary copy fallback...');
            }
          }

          if (!isElfBinary(binExe) && nativeBin && isElfBinary(nativeBin)) {
            log('Copying native binary directly into ' + binExe);
            fs.mkdirSync(path.dirname(binExe), { recursive: true });
            try { fs.unlinkSync(binExe); } catch {}
            fs.copyFileSync(nativeBin, binExe);
            fs.chmodSync(binExe, 0o755);
          }
        }

        if (!isElfBinary(binExe)) {
          throw new Error('Claude native binary could not be placed at ' + binExe);
        }

        ensureSymlink(binExe, '/usr/local/bin/claude');
        ensureSymlink(binExe, '/usr/bin/claude');

        const check = spawnSync('/usr/local/bin/claude', ['--version'], {
          encoding: 'utf8',
          env: { ...process.env, UV_USE_IO_URING: '0', HOME: '/root', TMPDIR: '/tmp' },
        });
        if (check.error || check.status !== 0) {
          const details = [check.error && check.error.message, check.stderr, check.stdout].filter(Boolean).join(' | ');
          throw new Error('claude --version failed (exit ' + check.status + '): ' + details);
        }
        log('Verified claude: ' + (check.stdout || '').trim());
      }

      function verifyAndFixCodex() {
        const found = findInstalledPackage('@openai/codex');
        if (!found) {
          throw new Error('@openai/codex is not installed in any node_modules prefix.');
        }
        const { prefix, dir, pkg } = found;
        const codexJs = path.join(dir, 'bin', 'codex.js');
        const platformPkg = process.arch === 'arm64' ? '@openai/codex-linux-arm64' : '@openai/codex-linux-x64';
        const triple = process.arch === 'arm64' ? 'aarch64-unknown-linux-musl' : 'x86_64-unknown-linux-musl';
        const vendorBins = [
          path.join(prefix.nodeModules, platformPkg, 'vendor', triple, 'bin', 'codex'),
          path.join(dir, 'node_modules', platformPkg, 'vendor', triple, 'bin', 'codex'),
        ];

        let vendorBin = vendorBins.find((c) => fs.existsSync(c));
        if (!vendorBin) {
          const optSpec = (pkg.optionalDependencies && pkg.optionalDependencies[platformPkg]) || ('npm:@openai/codex@' + pkg.version + '-linux-' + process.arch);
          const installArg = platformPkg + '@' + optSpec;
          log('Installing missing codex native package: ' + installArg);
          const status = runNpm(
            ['install', ...prefix.npmArgs, installArg, '--force', '--no-save', '--no-audit', '--no-fund'],
            prefix.cwd,
          );
          if (status !== 0) {
            throw new Error('Failed to install ' + installArg + ' (npm exit ' + status + ')');
          }
          vendorBin = vendorBins.find((c) => fs.existsSync(c));
        }

        if (!vendorBin || !fs.existsSync(vendorBin)) {
          throw new Error('Codex native binary missing after install for ' + platformPkg);
        }
        try { fs.chmodSync(vendorBin, 0o755); } catch {}

        ensureSymlink(codexJs, '/usr/local/bin/codex');
        ensureSymlink(codexJs, '/usr/bin/codex');

        const check = spawnSync('/usr/local/bin/codex', ['--version'], {
          encoding: 'utf8',
          env: { ...process.env, UV_USE_IO_URING: '0', HOME: '/root', TMPDIR: '/tmp' },
        });
        if (check.error || check.status !== 0) {
          const details = [check.error && check.error.message, check.stderr, check.stdout].filter(Boolean).join(' | ');
          throw new Error('codex --version failed (exit ' + check.status + '): ' + details);
        }
        log('Verified codex: ' + (check.stdout || '').trim());
      }

      try {
        verifyAndFixClaude();
        verifyAndFixCodex();
        log('All AI CLIs verified successfully.');
      } catch (err) {
        console.error('[verify-cli:error] ' + (err && err.stack ? err.stack : String(err)));
        process.exit(1);
      }
      """.trimIndent() + "\n"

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
