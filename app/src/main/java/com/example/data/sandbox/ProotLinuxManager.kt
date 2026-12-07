package com.example.data.sandbox

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.domain.model.CommandExecutionResult
import com.example.domain.model.ProotDiagnosticReport
import com.example.domain.model.ProotEnvironmentSnapshot
import com.example.domain.model.ProotSetupProgress
import com.example.domain.model.SandboxConnectionState
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Manages the on-device Proot and Linux process execution environment.
 * Locates libproot.so and libproot-loader.so in nativeLibraryDir, configures
 * PROOT_LOADER and PROOT_TMP_DIR, provisions Ubuntu 24.04 ARM64 + AI CLIs,
 * and executes shell commands inside the isolated Linux rootfs.
 */
class ProotLinuxManager(
  private val context: Context,
  private val cliProvisioner: CliProvisioner = CliProvisioner(),
) {

  private val TAG = "ProotLinuxManager"
  private val filesDir: File? = runCatching { context.filesDir }.getOrNull()
  private val cacheDir: File? = runCatching { context.cacheDir }.getOrNull()
  private val nativeLibDir: File? =
    runCatching { context.applicationInfo?.nativeLibraryDir }
      .getOrNull()
      ?.takeIf { it.isNotBlank() }
      ?.let { File(it) }
  private val rootfsDir: File? = filesDir?.let { File(it, "ubuntu-rootfs") }
  private val prootLibDir: File? = filesDir?.let { File(it, "proot-lib") }
  private val prootBin: File? = nativeLibDir?.let { File(it, "libproot.so") }
  private val prootLoaderBin: File? = nativeLibDir?.let { File(it, "libproot-loader.so") }
  private val prootLoader32Bin: File? = nativeLibDir?.let { File(it, "libproot-loader32.so") }

  private val _environmentSnapshot = MutableStateFlow(ProotEnvironmentSnapshot())
  val environmentSnapshot: StateFlow<ProotEnvironmentSnapshot> = _environmentSnapshot.asStateFlow()

  val setupProgress: StateFlow<ProotSetupProgress>
    get() = cliProvisioner.progress

  init {
    ensureEnvironmentInitialized()
    refreshEnvironmentSnapshot()
  }

  private fun ensureEnvironmentInitialized() {
    try {
      cacheDir?.mkdirs()
      val rootfs = rootfsDir ?: return
      if (!rootfs.exists()) {
        rootfs.mkdirs()
        File(rootfs, "bin").mkdirs()
        File(rootfs, "usr/bin").mkdirs()
        File(rootfs, "lib").mkdirs()
        File(rootfs, "proc").mkdirs()
        File(rootfs, "sys").mkdirs()
        File(rootfs, "dev").mkdirs()
        File(rootfs, "tmp").mkdirs()
        File(rootfs, "root/projects").mkdirs()
      } else {
        File(rootfs, "root/projects").mkdirs()
      }
      ensureProotRuntimeLibs()
    } catch (e: Exception) {
      Log.e(TAG, "Failed to initialize rootfs structure", e)
    }
  }

  private fun ensureProotRuntimeLibs() {
    val libDir = nativeLibDir ?: return
    val bridgeDir = prootLibDir ?: return
    if (!bridgeDir.exists()) bridgeDir.mkdirs()
    val tallocSrc = File(libDir, "libtalloc.so")
    if (tallocSrc.exists()) {
      val tallocSo2 = File(bridgeDir, "libtalloc.so.2")
      if (!tallocSo2.exists()) {
        runCatching { android.system.Os.symlink(tallocSrc.absolutePath, tallocSo2.absolutePath) }
          .onFailure { tallocSrc.copyTo(tallocSo2, overwrite = true) }
      }
    }
  }

  fun isProotAvailable(): Boolean {
    val bin = prootBin ?: return false
    return bin.exists()
  }

  fun isLoaderAvailable(): Boolean {
    val loader = prootLoaderBin ?: return false
    return loader.exists()
  }

  fun isRootfsReady(): Boolean {
    val rootfs = rootfsDir ?: return false
    return File(rootfs, CliProvisioner.MARKER_ROOTFS_READY).exists() ||
      (File(rootfs, "bin/sh").exists() && File(rootfs, "usr/bin/apt-get").exists())
  }

  fun isReadyForExecution(): Boolean = isProotAvailable() && isRootfsReady()

  fun resolvedProotLoaderPath(): String =
    prootLoaderBin?.absolutePath ?: "${nativeLibDir?.absolutePath.orEmpty()}/libproot-loader.so"

  fun resolvedProotTmpDirPath(): String =
    cacheDir?.absolutePath ?: "${filesDir?.absolutePath ?: "/tmp"}/proot-tmp"

  fun refreshEnvironmentSnapshot(): ProotEnvironmentSnapshot {
    val rootfs = rootfsDir
    val isRootfsExtracted = isRootfsReady()
    val isCliDone = rootfs != null && File(rootfs, CliProvisioner.MARKER_CLI_READY).exists()
    val abis =
      runCatching { Build.SUPPORTED_ABIS?.joinToString(", ").orEmpty() }
        .getOrDefault("arm64-v8a")
        .ifBlank { "arm64-v8a" }

    val snapshot =
      ProotEnvironmentSnapshot(
        hasProotBinary = isProotAvailable(),
        hasProotLoaderBinary = isLoaderAvailable(),
        prootBinaryPath = prootBin?.absolutePath ?: "nativeLibraryDir/libproot.so",
        prootLoaderPath = resolvedProotLoaderPath(),
        prootTmpDirPath = resolvedProotTmpDirPath(),
        rootfsDirPath = rootfs?.absolutePath ?: "filesDir/ubuntu-rootfs",
        projectsDirPath = "/root/projects",
        isRootfsReady = isRootfsExtracted,
        isCliProvisioned = isCliDone,
        rootfsSizeMb = if (isRootfsExtracted && rootfs != null) computeDirectoryMb(rootfs) else 0L,
        supportedAbis = abis,
      )
    _environmentSnapshot.value = snapshot
    return snapshot
  }

  /**
   * Downloads/extracts Ubuntu 24.04 ARM64 rootfs, installs dev tools via apt-get,
   * and installs AI coding CLIs (@anthropic-ai/claude-code, @openai/codex) inside PRoot.
   */
  suspend fun setupDevToolsAndAiClis(forceReinstall: Boolean = false): Result<Unit> {
    val rootfs =
      rootfsDir
        ?: return Result.failure(IllegalStateException("App files directory unavailable."))
    val tmpCache =
      cacheDir
        ?: File(filesDir ?: File("/tmp"), "cache").also { it.mkdirs() }

    val result =
      cliProvisioner.provisionEnvironment(
        rootfsDir = rootfs,
        cacheDir = tmpCache,
        hasProotBinaries = isProotAvailable() && isLoaderAvailable(),
        forceReinstall = forceReinstall,
        resolveRootfsUrls = { client, onLog ->
          resolveUbuntuArm64RootfsUrls(okHttpClient = client, onLog = onLog)
        },
      ) { cmd, cwd, timeoutMs, onLine ->
        executeCommand(
          command = cmd,
          workingDir = cwd,
          timeoutMs = timeoutMs,
          onOutputLine = onLine,
        )
      }
    refreshEnvironmentSnapshot()
    return result
  }

  suspend fun runDiagnosticCheck(
    command: String = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): Result<CommandExecutionResult> {
    if (!isProotAvailable()) {
      return Result.failure(
        IllegalStateException(
          "Missing ARM64 libproot.so in ${nativeLibDir?.absolutePath ?: "nativeLibraryDir"}. Place compiled ARM64 libproot.so and libproot-loader.so in app/src/main/jniLibs/arm64-v8a/."
        )
      )
    }
    if (!isLoaderAvailable()) {
      return Result.failure(
        IllegalStateException(
          "Missing ARM64 libproot-loader.so at ${resolvedProotLoaderPath()} (required for PROOT_LOADER)."
        )
      )
    }
    val res =
      executeCommand(
        command = command,
        workingDir = "/root/projects",
        timeoutMs = 30_000L,
        onOutputLine = onOutputLine,
      )
    return Result.success(res)
  }

  internal fun buildProcessBuilder(
    command: String,
    workingDir: String,
  ): ProcessBuilder {
    val actualProot = prootBin
    val rootfs = rootfsDir
    val filesBase = filesDir?.absolutePath ?: "/tmp"
    val tmpDirHost = File(resolvedProotTmpDirPath()).also { it.mkdirs() }
    val containerCwd =
      when {
        workingDir.startsWith("/root") -> workingDir
        workingDir.startsWith("/mnt/") -> workingDir
        else -> "/root/projects"
      }

    val pb =
      if (actualProot != null && actualProot.exists() && rootfs != null) {
        val shellBin =
          if (File(rootfs, "bin/bash").exists()) "/bin/bash" else "/bin/sh"
        ProcessBuilder(
          actualProot.absolutePath,
          "--link2symlink",
          "-0",
          "-r",
          rootfs.absolutePath,
          "-b",
          "/dev",
          "-b",
          "/proc",
          "-b",
          "/sys",
          "-b",
          "$filesBase:/mnt/app_files",
          "-w",
          containerCwd,
          "/usr/bin/env",
          "-i",
          "HOME=/root",
          "TMPDIR=/tmp",
          "TERM=xterm-256color",
          "LANG=C.UTF-8",
          "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
          shellBin,
          "-c",
          command,
        )
      } else {
        val fallbackCwd =
          if (workingDir.isNotBlank() && File(workingDir).exists()) workingDir else filesBase
        ProcessBuilder("/system/bin/sh", "-c", command).apply { directory(File(fallbackCwd)) }
      }

    ensureProotRuntimeLibs()
    pb.environment()["PROOT_LOADER"] = resolvedProotLoaderPath()
    prootLoader32Bin?.takeIf { it.exists() }?.let {
      pb.environment()["PROOT_LOADER_32"] = it.absolutePath
    }
    val ldPaths = listOfNotNull(prootLibDir?.absolutePath, nativeLibDir?.absolutePath)
    if (ldPaths.isNotEmpty()) {
      pb.environment()["LD_LIBRARY_PATH"] = ldPaths.joinToString(":")
    }
    pb.environment()["PROOT_TMP_DIR"] = tmpDirHost.absolutePath
    pb.environment()["HOME"] = "/root"
    pb.environment()["TMPDIR"] = "/tmp"
    pb.environment()["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    return pb
  }

  suspend fun executeCommand(
    command: String,
    workingDir: String,
    timeoutMs: Long = 30_000L,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): CommandExecutionResult =
    withContext(Dispatchers.IO) {
      val startMs = System.currentTimeMillis()
      val stdout = StringBuilder()
      val stderr = StringBuilder()
      var exitCode = 1

      try {
        rootfsDir?.let { cliProvisioner.ensureRootfsBaselineConfig(it) }
        val processBuilder = buildProcessBuilder(command, workingDir)
        val process = processBuilder.start()

        val stdoutThread =
          Thread {
            try {
              process.inputStream.bufferedReader().use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                  val captured = line ?: continue
                  synchronized(stdout) { stdout.appendLine(captured) }
                  onOutputLine?.invoke(false, captured)
                }
              }
            } catch (_: Exception) {}
          }

        val stderrThread =
          Thread {
            try {
              process.errorStream.bufferedReader().use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                  val captured = line ?: continue
                  synchronized(stderr) { stderr.appendLine(captured) }
                  onOutputLine?.invoke(true, captured)
                }
              }
            } catch (_: Exception) {}
          }

        stdoutThread.start()
        stderrThread.start()

        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
          process.destroyForcibly()
          val timeoutMsg = "Command timed out after ${timeoutMs}ms"
          stderr.appendLine(timeoutMsg)
          onOutputLine?.invoke(true, timeoutMsg)
          exitCode = 124
        } else {
          stdoutThread.join(1000L)
          stderrThread.join(1000L)
          exitCode = process.exitValue()
        }
      } catch (e: Exception) {
        Log.e(TAG, "Error executing proot command", e)
        val errMsg = "Proot execution error: ${e.message ?: e.javaClass.simpleName}"
        stderr.appendLine(errMsg)
        onOutputLine?.invoke(true, errMsg)
        exitCode = 1
      }

      val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
      CommandExecutionResult(
        command = command,
        exitCode = exitCode,
        stdout = stdout.toString().trimEnd(),
        stderr = stderr.toString().trimEnd(),
        durationMs = duration,
        sandboxMode = SandboxConnectionState.CONNECTED,
      )
    }

  private fun computeDirectoryMb(dir: File): Long {
    if (!dir.exists()) return 0L
    var totalBytes = 0L
    val stack = ArrayDeque<File>()
    stack.add(dir)
    var visited = 0
    while (stack.isNotEmpty() && visited < 4000) {
      val current = stack.removeLast()
      visited++
      if (current.isFile) {
        totalBytes += current.length()
      } else if (current.isDirectory) {
        current.listFiles()?.forEach { child -> stack.add(child) }
      }
    }
    return totalBytes / (1024L * 1024L)
  }

  companion object {
    private const val TAG_COMPANION = "ProotLinuxManager"
    const val NOBLE_RELEASE_INDEX_URL =
      "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/"
    const val FALLBACK_UBUNTU_ARM64_URL =
      "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz"
    private val UBUNTU_ARM64_ROOTFS_REGEX =
      Regex("""ubuntu-base-24\.04(?:\.(\d+))?-base-arm64\.tar\.gz""")

    internal fun parseUbuntuArm64Filenames(html: String): List<String> =
      UBUNTU_ARM64_ROOTFS_REGEX
        .findAll(html)
        .map { match ->
          val patch = match.groupValues[1].toIntOrNull() ?: 0
          match.value to patch
        }
        .distinctBy { it.first }
        .sortedByDescending { it.second }
        .map { it.first }
        .toList()

    fun resolveUbuntuArm64RootfsUrls(
      okHttpClient: OkHttpClient,
      releaseIndexUrl: String = NOBLE_RELEASE_INDEX_URL,
      fallbackUrl: String = FALLBACK_UBUNTU_ARM64_URL,
      onLog: ((String) -> Unit)? = null,
    ): List<String> {
      val baseUrl = if (releaseIndexUrl.endsWith("/")) releaseIndexUrl else "$releaseIndexUrl/"
      onLog?.invoke("[download] checking release index $baseUrl")
      val matchedUrls =
        runCatching {
          val request = Request.Builder().url(baseUrl).get().build()
          okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
              throw IllegalStateException("HTTP ${response.code} from $baseUrl")
            }
            val html = response.body?.string().orEmpty()
            val filenames = parseUbuntuArm64Filenames(html)
            if (filenames.isEmpty()) {
              onLog?.invoke("[download] no Ubuntu 24.04 ARM64 tarballs found in index; using fallback")
            } else {
              onLog?.invoke("[download] matched latest rootfs: ${filenames.first()}")
            }
            filenames.map { "$baseUrl$it" }
          }
        }.onFailure { err ->
          runCatching { Log.w(TAG_COMPANION, "Failed to query Ubuntu release index", err) }
          onLog?.invoke("[download] index lookup failed (${err.message}); using fallback")
        }.getOrDefault(emptyList())

      return (matchedUrls + fallbackUrl).distinct()
    }
  }
}
