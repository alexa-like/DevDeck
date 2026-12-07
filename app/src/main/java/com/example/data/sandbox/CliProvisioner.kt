package com.example.data.sandbox

import com.example.domain.model.CommandExecutionResult
import com.example.domain.model.ProotProvisionStage
import com.example.domain.model.ProotSetupProgress
import java.io.File
import java.io.FileOutputStream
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

        if (forceReinstall || !cliMarker.exists()) {
          updateProgress(
            stage = ProotProvisionStage.INSTALLING_APT_TOOLS,
            fraction = 0.45f,
            status = "Installing curl, git, build-essential, python3, nodejs, npm...",
          )
          appendLog("[apt] running: $APT_INSTALL_COMMAND")

          val aptResult =
            runInProot(APT_INSTALL_COMMAND, "/root", 600_000L) { isErr, line ->
              appendLog(if (isErr) "[apt:err] $line" else "[apt] $line")
            }
          if (aptResult.exitCode != 0) {
            val errDetail =
              aptResult.stderr.ifBlank { aptResult.stdout.takeLast(300) }.ifBlank {
                "exit code ${aptResult.exitCode}"
              }
            val msg = "apt-get installation failed: $errDetail"
            failProgress(msg)
            return@withContext Result.failure(IllegalStateException(msg))
          }

          updateProgress(
            stage = ProotProvisionStage.INSTALLING_AI_CLIS,
            fraction = 0.78f,
            status = "Installing @anthropic-ai/claude-code and @openai/codex...",
          )
          appendLog("[npm] running: $NPM_AI_CLI_INSTALL_COMMAND")

          val npmResult =
            runInProot(NPM_AI_CLI_INSTALL_COMMAND, "/root/projects", 300_000L) { isErr, line ->
              appendLog(if (isErr) "[npm:err] $line" else "[npm] $line")
            }
          if (npmResult.exitCode != 0) {
            val errDetail =
              npmResult.stderr.ifBlank { npmResult.stdout.takeLast(300) }.ifBlank {
                "exit code ${npmResult.exitCode}"
              }
            val msg = "AI CLI installation failed: $errDetail"
            failProgress(msg)
            return@withContext Result.failure(IllegalStateException(msg))
          }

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
    File(rootfsDir, "tmp").mkdirs()
    File(rootfsDir, "root/projects").mkdirs()
    File(rootfsDir, "proc").mkdirs()
    File(rootfsDir, "sys").mkdirs()
    File(rootfsDir, "dev").mkdirs()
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
    private const val MAX_LOG_LINES = 250

    const val APT_INSTALL_COMMAND =
      "DEBIAN_FRONTEND=noninteractive apt-get update && " +
        "DEBIAN_FRONTEND=noninteractive apt-get install -y " +
        "curl git ca-certificates build-essential python3 python3-pip nodejs npm"

    const val NPM_AI_CLI_INSTALL_COMMAND =
      "npm install -g @anthropic-ai/claude-code @openai/codex && mkdir -p /root/projects"

    val DEFAULT_UBUNTU_ARM64_URLS: List<String> =
      listOf(ProotLinuxManager.FALLBACK_UBUNTU_ARM64_URL)
  }
}
