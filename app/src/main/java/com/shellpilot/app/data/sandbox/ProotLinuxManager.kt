package com.shellpilot.app.data.sandbox

import android.content.Context
import android.os.Build
import android.system.Os
import android.util.Log
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateCheck
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.ProotSetupTarget
import com.shellpilot.app.domain.model.SandboxConnectionState
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Manages the on-device Proot and Linux process execution environment.
 * Locates libproot.so and libproot-loader.so in nativeLibraryDir, configures
 * PROOT_LOADER and PROOT_TMP_DIR, provisions Ubuntu 24.04 ARM64 + developer tools,
 * and executes shell commands inside the isolated Linux rootfs.
 */
class ProotLinuxManager(
  private val context: Context,
  private val ubuntuProvisioner: UbuntuProvisioner = UbuntuProvisioner(),
  eagerInit: Boolean = true,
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

  private val downloadNotifier: RuntimeDownloadNotifier? =
    runCatching { RuntimeDownloadNotifier(context) }.getOrNull()

  val setupProgress: StateFlow<ProotSetupProgress>
    get() = ubuntuProvisioner.progress

  init {
    if (eagerInit) {
      ensureEnvironmentInitialized()
      refreshEnvironmentSnapshot()
    }
  }

  fun initializeIfNeeded() {
    ensureEnvironmentInitialized()
    refreshEnvironmentSnapshot()
  }

  fun resolvedRootfsDir(): File? = rootfsDir

  private fun ensureEnvironmentInitialized() {
    try {
      cacheDir?.mkdirs()
      val rootfs = rootfsDir ?: return
      ubuntuProvisioner.recoverInterruptedRootfsSwap(rootfs)
      if (!rootfs.exists()) {
        rootfs.mkdirs()
        File(rootfs, "bin").mkdirs()
        File(rootfs, "usr/bin").mkdirs()
        File(rootfs, "lib").mkdirs()
        File(rootfs, "proc").mkdirs()
        File(rootfs, "sys").mkdirs()
        File(rootfs, "dev/shm").mkdirs()
        File(rootfs, "tmp").mkdirs()
        File(rootfs, "root/projects").mkdirs()
      } else {
        File(rootfs, "dev/shm").mkdirs()
        File(rootfs, "root/projects").mkdirs()
      }
      ensureProotRuntimeLibs()
      ubuntuProvisioner.ensureRootfsBaselineConfig(rootfs, repairNpmPermissions = true)
    } catch (e: Exception) {
      Log.e(TAG, "Failed to initialize rootfs structure", e)
    }
  }

  internal fun deleteFileOrSymlink(file: File) {
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Files.deleteIfExists(file.toPath())
      }
    }
    runCatching {
      Os.remove(file.absolutePath)
    }
    runCatching {
      file.delete()
    }
  }

  internal fun extractLibFromApk(libName: String, destinationFile: File): Boolean {
    val apkPath = runCatching { context.applicationInfo?.sourceDir }.getOrNull() ?: return false
    val apkFile = File(apkPath)
    if (!apkFile.exists()) return false
    return runCatching {
      ZipFile(apkFile).use { zip ->
        val abis =
          (runCatching { Build.SUPPORTED_ABIS?.toList() }.getOrNull().orEmpty() +
            listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
          ).distinct()
        for (abi in abis) {
          val entry = zip.getEntry("lib/$abi/$libName") ?: continue
          deleteFileOrSymlink(destinationFile)
          destinationFile.parentFile?.mkdirs()
          zip.getInputStream(entry).use { input ->
            destinationFile.outputStream().use { output ->
              input.copyTo(output)
            }
          }
          destinationFile.setReadable(true, false)
          destinationFile.setExecutable(true, false)
          return@use true
        }
        false
      }
    }.getOrDefault(false)
  }

  internal fun ensureProotRuntimeLibs(): Boolean {
    val bridgeDir = prootLibDir ?: return false
    if (!bridgeDir.exists()) bridgeDir.mkdirs()

    return runCatching {
      // 1. Prepare libtalloc.so and libtalloc.so.2
      val tallocSrc = nativeLibDir?.let { File(it, "libtalloc.so") }
      val tallocSo2 = File(bridgeDir, "libtalloc.so.2")
      val tallocSo = File(bridgeDir, "libtalloc.so")

      // Clean up broken symlinks or zero-byte corrupted files
      if (tallocSo2.exists() && tallocSo2.length() == 0L) {
        deleteFileOrSymlink(tallocSo2)
      }
      if (tallocSo.exists() && tallocSo.length() == 0L) {
        deleteFileOrSymlink(tallocSo)
      }

      // If tallocSo2 is missing, broken symlink, or empty:
      val needTallocSo2 = !tallocSo2.exists() || tallocSo2.length() == 0L
      val needTallocSo = !tallocSo.exists() || tallocSo.length() == 0L

      if (needTallocSo2 || needTallocSo) {
        var copiedFromNative = false
        if (tallocSrc != null && tallocSrc.exists() && tallocSrc.length() > 0L) {
          if (needTallocSo2) {
            deleteFileOrSymlink(tallocSo2)
            tallocSrc.inputStream().use { input ->
              tallocSo2.outputStream().use { output -> input.copyTo(output) }
            }
            tallocSo2.setReadable(true, false)
            tallocSo2.setExecutable(true, false)
          }
          if (needTallocSo) {
            deleteFileOrSymlink(tallocSo)
            tallocSrc.inputStream().use { input ->
              tallocSo.outputStream().use { output -> input.copyTo(output) }
            }
            tallocSo.setReadable(true, false)
            tallocSo.setExecutable(true, false)
          }
          copiedFromNative = true
        }

        if (!copiedFromNative || !tallocSo2.exists() || tallocSo2.length() == 0L) {
          if (!tallocSo2.exists() || tallocSo2.length() == 0L) {
            extractLibFromApk("libtalloc.so", tallocSo2)
          }
          if (!tallocSo.exists() || tallocSo.length() == 0L) {
            extractLibFromApk("libtalloc.so", tallocSo)
          }
        }
      }

      // 2. Prepare libandroid-shmem.so
      val shmemDest = File(bridgeDir, "libandroid-shmem.so")
      if (!shmemDest.exists() || shmemDest.length() == 0L) {
        val shmemSrc = nativeLibDir?.let { File(it, "libandroid-shmem.so") }
        if (shmemSrc != null && shmemSrc.exists() && shmemSrc.length() > 0L) {
          deleteFileOrSymlink(shmemDest)
          shmemSrc.inputStream().use { input ->
            shmemDest.outputStream().use { output -> input.copyTo(output) }
          }
          shmemDest.setReadable(true, false)
          shmemDest.setExecutable(true, false)
        } else {
          extractLibFromApk("libandroid-shmem.so", shmemDest)
        }
      }

      // 3. Fallback for libproot.so and libproot-loader.so if missing in nativeLibraryDir
      val primaryProot = prootBin
      if (primaryProot == null || !primaryProot.exists() || primaryProot.length() == 0L) {
        val prootBridge = File(bridgeDir, "libproot.so")
        if (!prootBridge.exists() || prootBridge.length() == 0L) {
          extractLibFromApk("libproot.so", prootBridge)
        }
      }

      val primaryLoader = prootLoaderBin
      if (primaryLoader == null || !primaryLoader.exists() || primaryLoader.length() == 0L) {
        val loaderBridge = File(bridgeDir, "libproot-loader.so")
        if (!loaderBridge.exists() || loaderBridge.length() == 0L) {
          extractLibFromApk("libproot-loader.so", loaderBridge)
        }
      }

      // Ensure proper permissions
      tallocSo2.takeIf { it.exists() }?.let {
        it.setReadable(true, false)
        it.setExecutable(true, false)
      }
      tallocSo.takeIf { it.exists() }?.let {
        it.setReadable(true, false)
        it.setExecutable(true, false)
      }

      true
    }.onFailure { err ->
      Log.e(TAG, "Failed to ensure PRoot runtime libs in proot-lib", err)
    }.getOrDefault(false)
  }

  fun resolvedProotBin(): File? {
    val bin = prootBin?.takeIf { it.exists() && it.length() > 0L }
    if (bin != null) return bin
    val bridge = prootLibDir?.let { File(it, "libproot.so") }?.takeIf { it.exists() && it.length() > 0L }
    if (bridge != null) return bridge
    ensureProotRuntimeLibs()
    return prootBin?.takeIf { it.exists() && it.length() > 0L }
      ?: prootLibDir?.let { File(it, "libproot.so") }?.takeIf { it.exists() && it.length() > 0L }
  }

  fun isProotAvailable(): Boolean = resolvedProotBin() != null

  fun resolvedProotLoaderPath(): String {
    val loaderInNative = prootLoaderBin?.takeIf { it.exists() && it.length() > 0L }
    if (loaderInNative != null) return loaderInNative.absolutePath
    val loaderInBridge = prootLibDir?.let { File(it, "libproot-loader.so") }?.takeIf { it.exists() && it.length() > 0L }
    if (loaderInBridge != null) return loaderInBridge.absolutePath
    ensureProotRuntimeLibs()
    return prootLoaderBin?.takeIf { it.exists() && it.length() > 0L }?.absolutePath
      ?: prootLibDir?.let { File(it, "libproot-loader.so") }?.takeIf { it.exists() && it.length() > 0L }?.absolutePath
      ?: "${nativeLibDir?.absolutePath.orEmpty()}/libproot-loader.so"
  }

  fun isLoaderAvailable(): Boolean {
    val loaderPath = resolvedProotLoaderPath()
    return File(loaderPath).exists() && File(loaderPath).length() > 0L
  }

  fun isRootfsReady(): Boolean {
    val rootfs = rootfsDir ?: return false
    return ubuntuProvisioner.hasUsableRootfs(rootfs)
  }

  fun isReadyForExecution(): Boolean = isProotAvailable() && isRootfsReady()

  fun resolvedProotTmpDirPath(): String =
    cacheDir?.absolutePath ?: "${filesDir?.absolutePath ?: "/tmp"}/proot-tmp"

  fun refreshEnvironmentSnapshot(): ProotEnvironmentSnapshot {
    val rootfs = rootfsDir
    val isRootfsExtracted = isRootfsReady()
    val hasGit = isRootfsExtracted && rootfs != null && File(rootfs, "usr/bin/git").exists()
    val hasCurl = isRootfsExtracted && rootfs != null && File(rootfs, "usr/bin/curl").exists()
    val hasPython3 = isRootfsExtracted && rootfs != null && File(rootfs, "usr/bin/python3").exists()
    val hasNode =
      isRootfsExtracted &&
        rootfs != null &&
        (File(rootfs, "usr/bin/node").exists() || File(rootfs, "usr/bin/nodejs").exists())
    val hasNpm = isRootfsExtracted && rootfs != null && File(rootfs, "usr/bin/npm").exists()
    val hasBuildTools =
      isRootfsExtracted &&
        rootfs != null &&
        (File(rootfs, "usr/bin/gcc").exists() || File(rootfs, "usr/bin/make").exists())
    val arePackagesReady =
      isRootfsExtracted && rootfs != null && ubuntuProvisioner.hasAptToolsReady(rootfs)
    val abis =
      runCatching { Build.SUPPORTED_ABIS?.joinToString(", ").orEmpty() }
        .getOrDefault("arm64-v8a")
        .ifBlank { "arm64-v8a" }

    val snapshot =
      ProotEnvironmentSnapshot(
        hasProotBinary = isProotAvailable(),
        hasProotLoaderBinary = isLoaderAvailable(),
        prootBinaryPath = resolvedProotBin()?.absolutePath ?: (prootBin?.absolutePath ?: "nativeLibraryDir/libproot.so"),
        prootLoaderPath = resolvedProotLoaderPath(),
        prootTmpDirPath = resolvedProotTmpDirPath(),
        rootfsDirPath = rootfs?.absolutePath ?: "filesDir/ubuntu-rootfs",
        projectsDirPath = "/root/projects",
        isRootfsReady = isRootfsExtracted,
        areDevPackagesReady = arePackagesReady,
        hasGit = hasGit,
        hasCurl = hasCurl,
        hasPython3 = hasPython3,
        hasNode = hasNode,
        hasNpm = hasNpm,
        hasBuildTools = hasBuildTools,
        rootfsSizeMb = if (isRootfsExtracted && rootfs != null) computeDirectoryMb(rootfs) else 0L,
        supportedAbis = abis,
      )
    _environmentSnapshot.value = snapshot
    return snapshot
  }

  /**
   * Downloads/extracts only the Ubuntu 24.04 ARM64 base container.
   */
  suspend fun setupUbuntuBase(forceReinstall: Boolean = false): Result<Unit> {
    ensureProotRuntimeLibs()
    val rootfs =
      rootfsDir
        ?: return Result.failure(IllegalStateException("App files directory unavailable."))
    val tmpCache =
      cacheDir
        ?: File(filesDir ?: File("/tmp"), "cache").also { it.mkdirs() }

    val result =
      withObservedProgress(ProotSetupTarget.UBUNTU) {
        ubuntuProvisioner.installUbuntuBase(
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
      }
    refreshEnvironmentSnapshot()
    return result
  }

  /**
   * Downloads, installs, and verifies developer packages inside the installed Ubuntu container.
   */
  suspend fun setupDeveloperPackages(forceReinstall: Boolean = false): Result<Unit> {
    ensureProotRuntimeLibs()
    val rootfs =
      rootfsDir
        ?: return Result.failure(IllegalStateException("App files directory unavailable."))

    val result =
      withObservedProgress(ProotSetupTarget.PACKAGES) {
        ubuntuProvisioner.installDeveloperPackages(
          rootfsDir = rootfs,
          hasProotBinaries = isProotAvailable() && isLoaderAvailable(),
          forceReinstall = forceReinstall,
        ) { cmd, cwd, timeoutMs, onLine ->
          executeCommand(
            command = cmd,
            workingDir = cwd,
            timeoutMs = timeoutMs,
            onOutputLine = onLine,
          )
        }
      }
    refreshEnvironmentSnapshot()
    return result
  }

  /**
   * Downloads/extracts Ubuntu 24.04 ARM64 rootfs and installs standard dev tools via apt-get.
   */
  suspend fun setupUbuntuAndDevTools(forceReinstall: Boolean = false): Result<Unit> {
    ensureProotRuntimeLibs()
    val rootfs =
      rootfsDir
        ?: return Result.failure(IllegalStateException("App files directory unavailable."))
    val tmpCache =
      cacheDir
        ?: File(filesDir ?: File("/tmp"), "cache").also { it.mkdirs() }

    val result =
      withObservedProgress(ProotSetupTarget.PACKAGES) {
        ubuntuProvisioner.provisionEnvironment(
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
      }
    refreshEnvironmentSnapshot()
    return result
  }

  suspend fun checkUbuntuPackageUpdates(): Result<ProotPackageUpdateCheck> {
    val rootfs =
      rootfsDir
        ?: return Result.failure(IllegalStateException("App files directory unavailable."))
    return ubuntuProvisioner.checkPackageUpdates(
      rootfsDir = rootfs,
      hasProotBinaries = isProotAvailable() && isLoaderAvailable(),
    ) { cmd, cwd, timeoutMs, onLine ->
      executeCommand(
        command = cmd,
        workingDir = cwd,
        timeoutMs = timeoutMs,
        onOutputLine = onLine,
      )
    }
  }

  suspend fun updateUbuntuPackages(): Result<Unit> {
    val rootfs =
      rootfsDir
        ?: return Result.failure(IllegalStateException("App files directory unavailable."))
    return withObservedProgress(ProotSetupTarget.UPDATES) {
      ubuntuProvisioner.updatePackages(
        rootfsDir = rootfs,
        hasProotBinaries = isProotAvailable() && isLoaderAvailable(),
      ) { cmd, cwd, timeoutMs, onLine ->
        executeCommand(
          command = cmd,
          workingDir = cwd,
          timeoutMs = timeoutMs,
          onOutputLine = onLine,
        )
      }
    }.also {
      refreshEnvironmentSnapshot()
    }
  }

  private suspend fun <T> withObservedProgress(
    completionTarget: ProotSetupTarget,
    block: suspend () -> Result<T>,
  ): Result<T> = coroutineScope {
    val observerJob =
      launch {
        ubuntuProvisioner.progress.collect { progress ->
          downloadNotifier?.onProgressUpdate(progress)
        }
      }
    try {
      val result = block()
      result.fold(
        onSuccess = {
          downloadNotifier?.onOperationFinished(
            target = completionTarget,
            success = true,
          )
        },
        onFailure = { error ->
          downloadNotifier?.onOperationFinished(
            target = completionTarget,
            success = false,
            detailMessage = error.message,
          )
        },
      )
      result
    } finally {
      observerJob.cancel()
    }
  }

  fun pauseUbuntuSetup() = ubuntuProvisioner.pauseSetup()

  fun resumeUbuntuSetup() = ubuntuProvisioner.resumeSetup()

  suspend fun runDiagnosticCheck(
    command: String = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): Result<CommandExecutionResult> {
    ensureProotRuntimeLibs()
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

  internal fun resolveGuestWorkingDir(
    workingDir: String,
    projectId: String? = null,
  ): String {
    val cleanId = projectId?.trim()?.takeIf { PROJECT_ID_REGEX.matches(it) }
    val resolved =
      when {
        workingDir.startsWith("/root/projects/") -> workingDir
        workingDir == "/root" || workingDir.startsWith("/root/") -> workingDir
        workingDir.startsWith("/mnt/") -> workingDir
        cleanId != null -> "/root/projects/$cleanId"
        else -> "/root/projects"
      }
    rootfsDir?.let { rootfs ->
      if (resolved.startsWith("/root/projects")) {
        File(rootfs, resolved.removePrefix("/")).mkdirs()
      }
    }
    return resolved
  }

  private fun buildGuestPathEnv(projectId: String?): String {
    val cleanId = projectId?.trim()?.takeIf { PROJECT_ID_REGEX.matches(it) }
    val projectBin = cleanId?.let { "/root/projects/$it/node_modules/.bin:" }.orEmpty()
    return "${projectBin}/root/projects/node_modules/.bin:/root/.npm-global/bin:/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
  }

  private fun buildGuestNodePathEnv(projectId: String?): String {
    val cleanId = projectId?.trim()?.takeIf { PROJECT_ID_REGEX.matches(it) }
    val projectModules = cleanId?.let { "/root/projects/$it/node_modules:" }.orEmpty()
    return "${projectModules}/root/projects/node_modules:/usr/local/lib/node_modules:/root/.npm-global/lib/node_modules"
  }

  private fun applyProotHostEnv(
    pb: ProcessBuilder,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
  ) {
    val tmpDirHost = File(resolvedProotTmpDirPath()).also { it.mkdirs() }
    val rootfs = rootfsDir?.canonicalFile ?: rootfsDir
    val l2sDir = rootfs?.let { File(it, ".l2s") }?.also { it.mkdirs() }
    val guestPath = buildGuestPathEnv(projectId)
    val guestNodePath = buildGuestNodePathEnv(projectId)
    pb.environment()["PROOT_LOADER"] = resolvedProotLoaderPath()
    prootLoader32Bin?.takeIf { it.exists() }?.let {
      pb.environment()["PROOT_LOADER_32"] = it.absolutePath
    }
    l2sDir?.let {
      pb.environment()["PROOT_L2S_DIR"] = it.absolutePath
    }
    pb.environment()["PROOT_NO_SECCOMP"] = "1"
    pb.environment()["UV_USE_IO_URING"] = "0"
    val ldPaths =
      listOfNotNull(
        prootLibDir?.absolutePath,
        nativeLibDir?.absolutePath,
        "/system/lib64",
        "/system/lib",
      ).filter { File(it).exists() }
    if (ldPaths.isNotEmpty()) {
      pb.environment()["LD_LIBRARY_PATH"] = ldPaths.joinToString(":")
    }
    pb.environment()["PROOT_TMP_DIR"] = tmpDirHost.absolutePath
    pb.environment()["HOME"] = "/root"
    pb.environment()["TMPDIR"] = "/tmp"
    pb.environment()["TERM"] = "xterm-256color"
    pb.environment()["COLORTERM"] = "truecolor"
    pb.environment()["PATH"] = guestPath
    pb.environment()["NODE_PATH"] = guestNodePath
    pb.environment()["npm_config_prefix"] = "/root/.npm-global"
    pb.environment()["npm_config_cache"] = "/root/.npm"
    pb.environment()["NPM_CONFIG_PREFIX"] = "/root/.npm-global"
    pb.environment()["NPM_CONFIG_CACHE"] = "/root/.npm"
    pb.environment()["npm_config_userconfig"] = "/root/.npmrc"
    pb.environment()["NPM_CONFIG_USERCONFIG"] = "/root/.npmrc"
    pb.environment()["DEBIAN_FRONTEND"] = "noninteractive"
    pb.environment()["DEBCONF_NONINTERACTIVE_SEEN"] = "true"
    pb.environment()["NEEDRESTART_MODE"] = "a"
    pb.environment()["NEEDRESTART_SUSPEND"] = "1"
    pb.environment()["APT_LISTCHANGES_FRONTEND"] = "none"
    pb.environment()["UCF_FORCE_CONFFOLD"] = "1"
    if (!extraEnv.containsKey("NODE_OPTIONS")) {
      pb.environment()["NODE_OPTIONS"] = "--dns-result-order=ipv4first"
    }
    extraEnv.forEach { (k, v) -> pb.environment()[k] = v }
  }

  internal fun buildProcessBuilder(
    command: String,
    workingDir: String,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
  ): ProcessBuilder {
    ensureProotRuntimeLibs()
    rootfsDir?.let { ubuntuProvisioner.ensureRootfsBaselineConfig(it) }
    val actualProot = resolvedProotBin()
    val rootfs = rootfsDir?.canonicalFile ?: rootfsDir
    val l2sDir = rootfs?.let { File(it, ".l2s") }?.also { it.mkdirs() }
    val filesBase = filesDir?.canonicalFile?.absolutePath ?: (filesDir?.absolutePath ?: "/tmp")
    val containerCwd = resolveGuestWorkingDir(workingDir, projectId)
    val guestPath = buildGuestPathEnv(projectId)
    val guestNodePath = buildGuestNodePathEnv(projectId)

    val pb =
      if (actualProot != null && actualProot.exists() &&
        rootfs != null && ubuntuProvisioner.hasUsableRootfs(rootfs)
      ) {
        val shellBin =
          if (File(rootfs, "bin/bash").exists()) "/bin/bash" else "/bin/sh"
        val envArgs =
          buildList {
            add("/usr/bin/env")
            add("-i")
            add("HOME=/root")
            add("TMPDIR=/tmp")
            add("TERM=xterm-256color")
            add("COLORTERM=truecolor")
            add("LANG=C.UTF-8")
            add("UV_USE_IO_URING=0")
            add("PATH=$guestPath")
            add("NODE_PATH=$guestNodePath")
            add("npm_config_prefix=/root/.npm-global")
            add("npm_config_cache=/root/.npm")
            add("NPM_CONFIG_PREFIX=/root/.npm-global")
            add("NPM_CONFIG_CACHE=/root/.npm")
            add("npm_config_userconfig=/root/.npmrc")
            add("NPM_CONFIG_USERCONFIG=/root/.npmrc")
            add("DEBIAN_FRONTEND=noninteractive")
            add("DEBCONF_NONINTERACTIVE_SEEN=true")
            add("NEEDRESTART_MODE=a")
            add("NEEDRESTART_SUSPEND=1")
            add("APT_LISTCHANGES_FRONTEND=none")
            add("UCF_FORCE_CONFFOLD=1")
            if (!extraEnv.containsKey("NODE_OPTIONS")) {
              add("NODE_OPTIONS=--dns-result-order=ipv4first")
            }
            extraEnv.forEach { (k, v) -> add("$k=$v") }
          }
        ProcessBuilder(
          buildList {
            add(actualProot.absolutePath)
            add("--link2symlink")
            add("-0")
            add("-r")
            add(rootfs.absolutePath)
            add("-b")
            add("/dev")
            add("-b")
            add("/proc")
            add("-b")
            add("/sys")
            val shmFile = File("/dev/shm")
            if (shmFile.exists() || runCatching { shmFile.mkdirs() }.getOrDefault(false)) {
              add("-b")
              add("/dev/shm")
            }
            add("-b")
            add("$filesBase:/mnt/app_files")
            add("-w")
            add(containerCwd)
            l2sDir?.let {
              add("-b")
              add("${it.absolutePath}:/root/.l2s")
            }
            addAll(envArgs)
            add(shellBin)
            add("-c")
            add(command)
          }
        )
      } else {
        throw IllegalStateException(
          "Ubuntu / PRoot is not ready. Install or repair the Linux runtime before running commands."
        )
      }

    applyProotHostEnv(pb, projectId = projectId, extraEnv = extraEnv)
    return pb
  }

  internal fun buildInteractiveShellProcessBuilder(
    workingDir: String,
    projectId: String? = null,
    cols: Int = 80,
    rows: Int = 28,
    commandArgs: List<String>? = null,
    extraEnv: Map<String, String> = emptyMap(),
  ): ProcessBuilder {
    ensureProotRuntimeLibs()
    rootfsDir?.let { ubuntuProvisioner.ensureRootfsBaselineConfig(it) }
    val actualProot = resolvedProotBin()
    val rootfs = rootfsDir?.canonicalFile ?: rootfsDir
    val l2sDir = rootfs?.let { File(it, ".l2s") }?.also { it.mkdirs() }
    val filesBase = filesDir?.canonicalFile?.absolutePath ?: (filesDir?.absolutePath ?: "/tmp")
    val containerCwd = resolveGuestWorkingDir(workingDir, projectId)
    val guestPath = buildGuestPathEnv(projectId)
    val guestNodePath = buildGuestNodePathEnv(projectId)

    val pb =
      if (actualProot != null && actualProot.exists() &&
        rootfs != null && ubuntuProvisioner.hasUsableRootfs(rootfs)
      ) {
        val hasPython =
          File(rootfs, "usr/bin/python3").exists() || File(rootfs, "bin/python3").exists()
        val hasScript = File(rootfs, "usr/bin/script").exists()
        val ptyHelperExists =
          File(rootfs, UbuntuProvisioner.PTY_BRIDGE_SCRIPT_GUEST_PATH.removePrefix("/")).exists()
        val shellBin =
          if (File(rootfs, "bin/bash").exists()) "/bin/bash" else "/bin/sh"

        val shellArgs =
          if (!commandArgs.isNullOrEmpty()) {
            commandArgs
          } else if (shellBin == "/bin/bash") {
            listOf(shellBin, "--noprofile", "--norc", "-i")
          } else {
            listOf(shellBin, "-i")
          }

        val guestLaunchArgs =
          when {
            hasPython && ptyHelperExists ->
              listOf(
                if (File(rootfs, "usr/bin/python3").exists()) "/usr/bin/python3" else "/bin/python3",
                "-u",
                UbuntuProvisioner.PTY_BRIDGE_SCRIPT_GUEST_PATH,
              ) + shellArgs
            hasScript ->
              listOf(
                "/usr/bin/script",
                "-qfc",
                shellArgs.joinToString(" ") { arg -> "'" + arg.replace("'", "'\"'\"'") + "'" },
                "/dev/null",
              )
            else -> shellArgs
          }

        ProcessBuilder(
          buildList {
            add(actualProot.absolutePath)
            add("--link2symlink")
            add("-0")
            add("-r")
            add(rootfs.absolutePath)
            add("-b")
            add("/dev")
            add("-b")
            add("/proc")
            add("-b")
            add("/sys")
            val shmFile = File("/dev/shm")
            if (shmFile.exists() || runCatching { shmFile.mkdirs() }.getOrDefault(false)) {
              add("-b")
              add("/dev/shm")
            }
            add("-b")
            add("$filesBase:/mnt/app_files")
            add("-w")
            add(containerCwd)
            l2sDir?.let {
              add("-b")
              add("${it.absolutePath}:/root/.l2s")
            }
            add("/usr/bin/env")
            add("-i")
            add("HOME=/root")
            add("TMPDIR=/tmp")
            add("TERM=xterm-256color")
            add("COLORTERM=truecolor")
            add("LANG=C.UTF-8")
            add("UV_USE_IO_URING=0")
            add("COLUMNS=${cols.coerceIn(20, 300)}")
            add("LINES=${rows.coerceIn(8, 120)}")
            add("PS1=\u001B[1;36m\\W\u001B[0m> ")
            add("PATH=$guestPath")
            add("NODE_PATH=$guestNodePath")
            add("npm_config_prefix=/root/.npm-global")
            add("npm_config_cache=/root/.npm")
            add("NPM_CONFIG_PREFIX=/root/.npm-global")
            add("NPM_CONFIG_CACHE=/root/.npm")
            add("npm_config_userconfig=/root/.npmrc")
            add("NPM_CONFIG_USERCONFIG=/root/.npmrc")
            if (!extraEnv.containsKey("NODE_OPTIONS")) {
              add("NODE_OPTIONS=--dns-result-order=ipv4first")
            }
            extraEnv.forEach { (k, v) -> add("$k=$v") }
            addAll(guestLaunchArgs)
          }
        )
      } else {
        throw IllegalStateException(
          "Ubuntu / PRoot is not ready. Install or repair the Linux runtime before opening a shell."
        )
      }

    pb.redirectErrorStream(true)
    applyProotHostEnv(
      pb,
      projectId = projectId,
      extraEnv = mapOf("COLUMNS" to cols.toString(), "LINES" to rows.toString()) + extraEnv,
    )
    return pb
  }

  fun startInteractiveSession(
    workingDir: String,
    projectId: String? = null,
    cols: Int = 80,
    rows: Int = 28,
    commandArgs: List<String>? = null,
    extraEnv: Map<String, String> = emptyMap(),
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ProotInteractiveSession> = runCatching {
    val pb =
      buildInteractiveShellProcessBuilder(
        workingDir = workingDir,
        projectId = projectId,
        cols = cols,
        rows = rows,
        commandArgs = commandArgs,
        extraEnv = extraEnv,
      )
    val process = pb.start()
    ProotInteractiveSession(
      process = process,
      onOutputChunk = onOutputChunk,
      onExit = onExit,
    )
  }

  fun startBackgroundCommand(
    command: String,
    workingDir: String,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
    stdinText: String? = null,
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ProotBackgroundProcess> = runCatching {
    val pb =
      buildProcessBuilder(
        command = command,
        workingDir = workingDir,
        projectId = projectId,
        extraEnv = extraEnv,
      )
    val process = pb.start()
    if (stdinText != null) {
      Thread {
        runCatching {
          process.outputStream.write(stdinText.toByteArray(StandardCharsets.UTF_8))
          process.outputStream.flush()
          process.outputStream.close()
        }
      }.apply {
        name = "ProotStdinWriter"
        isDaemon = true
        start()
      }
    } else {
      runCatching { process.outputStream.close() }
    }
    ProotBackgroundProcess(
      process = process,
      onOutputLine = onOutputLine,
      onExit = onExit,
    )
  }

  fun startBidirectionalCommand(
    command: String,
    workingDir: String,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ProotBidirectionalProcess> = runCatching {
    val pb =
      buildProcessBuilder(
        command = command,
        workingDir = workingDir,
        projectId = projectId,
        extraEnv = extraEnv,
      )
    val process = pb.start()
    ProotBidirectionalProcess(
      process = process,
      onOutputLine = onOutputLine,
      onExit = onExit,
    )
  }

  suspend fun executeCommand(
    command: String,
    workingDir: String,
    timeoutMs: Long = 30_000L,
    projectId: String? = null,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): CommandExecutionResult =
    withContext(Dispatchers.IO) {
      val startMs = System.currentTimeMillis()
      val stdout = StringBuilder()
      val stderr = StringBuilder()
      var exitCode = 1

      try {
        val processBuilder = buildProcessBuilder(command, workingDir, projectId = projectId)
        val process = processBuilder.start()
        runCatching { process.outputStream.close() }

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
          runCatching { stdoutThread.join(250L) }
          runCatching { stderrThread.join(250L) }
          val timeoutMsg = "Command timed out after ${timeoutMs}ms"
          synchronized(stderr) { stderr.appendLine(timeoutMsg) }
          onOutputLine?.let { cb -> runCatching { cb(true, timeoutMsg) } }
          exitCode = 124
        } else {
          stdoutThread.join(1000L)
          stderrThread.join(1000L)
          exitCode = process.exitValue()
        }
      } catch (e: Exception) {
        Log.e(TAG, "Error executing proot command", e)
        val errMsg = "Proot execution error: ${e.message ?: e.javaClass.simpleName}"
        synchronized(stderr) { stderr.appendLine(errMsg) }
        onOutputLine?.let { cb -> runCatching { cb(true, errMsg) } }
        exitCode = 1
      }

      val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
      val capturedStdout = synchronized(stdout) { stdout.toString().trimEnd() }
      val capturedStderr = synchronized(stderr) { stderr.toString().trimEnd() }
      CommandExecutionResult(
        command = command,
        exitCode = exitCode,
        stdout = capturedStdout,
        stderr = capturedStderr,
        durationMs = duration,
        sandboxMode = SandboxConnectionState.LOCAL_PROOT,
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
    private val PROJECT_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,64}$")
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

class ProotInteractiveSession(
  private val process: Process,
  private val onOutputChunk: (String) -> Unit,
  private val onExit: (Int) -> Unit,
) {
  private val closed = AtomicBoolean(false)
  private val writeLock = Any()
  private val stdin: OutputStream = process.outputStream

  val isAlive: Boolean
    get() = !closed.get() && process.isAlive

  private val readerThread =
    Thread {
      try {
        val stream = process.inputStream
        val buf = ByteArray(4096)
        while (!closed.get()) {
          val n = stream.read(buf)
          if (n <= 0) break
          val text = String(buf, 0, n, StandardCharsets.UTF_8)
          if (text.isNotEmpty()) {
            onOutputChunk(text)
          }
        }
      } catch (_: Exception) {
      } finally {
        val code =
          runCatching {
            if (process.waitFor(1500, TimeUnit.MILLISECONDS)) process.exitValue()
            else -1
          }.getOrDefault(-1)
        if (closed.compareAndSet(false, true)) {
          runCatching { stdin.close() }
        }
        onExit(code)
      }
    }.apply {
      name = "ProotPtyReader"
      isDaemon = true
      start()
    }

  fun writeInput(text: String): Boolean {
    if (closed.get() || !process.isAlive) return false
    return runCatching {
      synchronized(writeLock) {
        stdin.write(text.toByteArray(StandardCharsets.UTF_8))
        stdin.flush()
      }
      true
    }.getOrDefault(false)
  }

  fun sendInterrupt(): Boolean = writeInput("\u0003")

  fun sendEof(): Boolean = writeInput("\u0004")

  fun resize(cols: Int, rows: Int): Boolean =
    writeInput("\u001B]999;resize;${rows.coerceIn(8, 120)};${cols.coerceIn(20, 300)}\u0007")

  fun close() {
    if (closed.compareAndSet(false, true)) {
      runCatching { writeInput("\u0004") }
      runCatching { stdin.close() }
      runCatching { process.destroy() }
      runCatching {
        if (!process.waitFor(300, TimeUnit.MILLISECONDS)) {
          process.destroyForcibly()
        }
      }
      runCatching { readerThread.interrupt() }
    }
  }
}

class ProotBackgroundProcess(
  private val process: Process,
  private val onOutputLine: (isStderr: Boolean, line: String) -> Unit,
  private val onExit: (Int) -> Unit,
) {
  private val stopped = AtomicBoolean(false)

  val isAlive: Boolean
    get() = !stopped.get() && process.isAlive

  init {
    val stdoutThread =
      Thread {
        try {
          process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
              if (!stopped.get()) onOutputLine(false, line)
            }
          }
        } catch (_: Exception) {}
      }.apply {
        isDaemon = true
        start()
      }

    val stderrThread =
      Thread {
        try {
          process.errorStream.bufferedReader().useLines { lines ->
            lines.forEach { line ->
              if (!stopped.get()) onOutputLine(true, line)
            }
          }
        } catch (_: Exception) {}
      }.apply {
        isDaemon = true
        start()
      }

    Thread {
      val code = runCatching { process.waitFor() }.getOrDefault(-1)
      runCatching { stdoutThread.join(2000L) }
      runCatching { stderrThread.join(2000L) }
      if (!stopped.get()) {
        runCatching { onExit(code) }
      }
    }.apply {
      isDaemon = true
      start()
    }
  }

  fun stop() {
    if (stopped.compareAndSet(false, true)) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching {
          val descendantsMethod = Process::class.java.getMethod("descendants")
          val stream = descendantsMethod.invoke(process)
          val forEachMethod = stream.javaClass.getMethod("forEach", java.util.function.Consumer::class.java)
          forEachMethod.invoke(
            stream,
            java.util.function.Consumer<Any> { handle ->
              runCatching { handle.javaClass.getMethod("destroyForcibly").invoke(handle) }
            },
          )
        }
      }
      runCatching { process.outputStream.close() }
      runCatching { process.destroy() }
      runCatching {
        if (!process.waitFor(400, TimeUnit.MILLISECONDS)) {
          process.destroyForcibly()
        }
      }
      runCatching { process.inputStream.close() }
      runCatching { process.errorStream.close() }
    }
  }
}

class ProotBidirectionalProcess(
  private val process: Process,
  private val onOutputLine: (isStderr: Boolean, line: String) -> Unit,
  private val onExit: (Int) -> Unit,
) {
  private val stopped = AtomicBoolean(false)
  private val writeLock = Any()
  private val stdinWriter = BufferedWriter(OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8))

  val isAlive: Boolean
    get() = !stopped.get() && process.isAlive

  init {
    val stdoutThread =
      Thread {
        try {
          process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            var line: String? = null
            while (!stopped.get() && reader.readLine().also { line = it } != null) {
              val captured = line ?: continue
              runCatching { onOutputLine(false, captured) }
            }
          }
        } catch (_: Exception) {}
      }.apply {
        name = "ProotBridgeStdout"
        isDaemon = true
        start()
      }

    val stderrThread =
      Thread {
        try {
          process.errorStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
            var line: String? = null
            while (!stopped.get() && reader.readLine().also { line = it } != null) {
              val captured = line ?: continue
              runCatching { onOutputLine(true, captured) }
            }
          }
        } catch (_: Exception) {}
      }.apply {
        name = "ProotBridgeStderr"
        isDaemon = true
        start()
      }

    Thread {
      val code = runCatching { process.waitFor() }.getOrDefault(-1)
      runCatching { stdoutThread.join(2000L) }
      runCatching { stderrThread.join(2000L) }
      if (!stopped.get()) {
        runCatching { onExit(code) }
      }
    }.apply {
      name = "ProotBridgeWaiter"
      isDaemon = true
      start()
    }
  }

  fun writeLine(line: String): Boolean {
    if (stopped.get() || !process.isAlive) return false
    return runCatching {
      synchronized(writeLock) {
        stdinWriter.write(line)
        stdinWriter.newLine()
        stdinWriter.flush()
      }
      true
    }.getOrDefault(false)
  }

  fun closeStdin() {
    runCatching {
      synchronized(writeLock) {
        stdinWriter.close()
      }
    }
  }

  fun stop() {
    if (stopped.compareAndSet(false, true)) {
      closeStdin()
      runCatching { process.destroy() }
      runCatching {
        if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
          process.destroyForcibly()
        }
      }
    }
  }
}
