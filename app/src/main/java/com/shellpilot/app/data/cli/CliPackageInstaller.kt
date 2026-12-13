package com.shellpilot.app.data.cli

import android.os.Build
import android.os.StatFs
import android.system.Os
import com.shellpilot.app.data.sandbox.TarGzExtractor
import com.shellpilot.app.domain.model.CliErrorKind
import com.shellpilot.app.domain.model.CliPackageDownloadProgress
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

sealed interface CliPackageInstallOutcome {
  data class Installed(
    val version: String,
    val resolvedBinaryPath: String,
  ) : CliPackageInstallOutcome

  data class FallbackToNpm(
    val reason: String,
  ) : CliPackageInstallOutcome
}

data class CliPackageDownloadEstimate(
  val downloadBytes: Long,
  val isComplete: Boolean,
)

/**
 * Installs CLI npm packages (such as `opencode-ai` and `@kilocode/cli`) directly using Android's
 * native [OkHttpClient] and [TarGzExtractor] rather than executing `npm install -g` + nested
 * `postinstall.mjs` scripts through PRoot ptrace interception.
 *
 * Writing directly into `<rootfs>/root/.npm-global` avoids Node.js IPv6 DNS stalls and eliminates
 * 10x-30x ptrace/link2symlink extraction overhead on large (200-330+ MB) native binary packages.
 */
class CliPackageInstaller(
  private val rootfsDirProvider: () -> File?,
  private val cacheDirProvider: () -> File?,
  private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
  private val registryBaseUrl: String = DEFAULT_NPM_REGISTRY_URL,
  private val supportedAbisProvider: () -> Array<String> = { defaultSupportedAbis() },
) {

  suspend fun installPackage(
    packageName: String,
    binaryName: String,
    onDownloadProgress: suspend (CliPackageDownloadProgress) -> Unit = {},
    onLog: suspend (String) -> Unit,
  ): CliPackageInstallOutcome =
    withContext(Dispatchers.IO) {
      val rootfsDir =
        rootfsDirProvider()
          ?: throw CliInvocationException(
            kind = CliErrorKind.PROOT_NOT_READY,
            message = "Ubuntu PRoot rootfs directory is unavailable.",
          )
      if (!rootfsDir.isDirectory) {
        throw CliInvocationException(
          kind = CliErrorKind.PROOT_NOT_READY,
          message = "Ubuntu PRoot rootfs is not installed yet.",
        )
      }

      val normalizedPkg = packageName.trim()
      if (!isValidNpmPackageName(normalizedPkg)) {
        return@withContext CliPackageInstallOutcome.FallbackToNpm("Unsupported package name format.")
      }

      val npmGlobalDir = File(rootfsDir, "root/.npm-global").apply { mkdirs() }
      val npmBinDir = File(npmGlobalDir, "bin").apply { mkdirs() }
      val nodeModulesDir = File(npmGlobalDir, "lib/node_modules").apply { mkdirs() }
      val cacheRoot = (cacheDirProvider() ?: File(rootfsDir, "tmp")).let { File(it, "cli-install-cache") }.apply {
        mkdirs()
      }

      cleanStaleStagingDirs(nodeModulesDir)

      onLog("Querying npm registry for $normalizedPkg...")
      val mainMeta = fetchPackageVersionMetadata(normalizedPkg, "latest")
      val version = mainMeta.version
      onLog("Resolved $normalizedPkg@$version")

      if (mainMeta.hasRuntimeDependencies) {
        return@withContext CliPackageInstallOutcome.FallbackToNpm(
          "$normalizedPkg@$version has transitive npm dependencies; using npm in PRoot."
        )
      }

      val isMusl = File(rootfsDir, "etc/alpine-release").exists()
      val guestArch = resolveGuestArch(supportedAbisProvider())
      val platformCandidate = selectPlatformOptionalDependency(mainMeta.optionalDependencies, guestArch, isMusl)

      if (mainMeta.hasPostinstall && platformCandidate == null && mainMeta.optionalDependencies.isNotEmpty()) {
        return@withContext CliPackageInstallOutcome.FallbackToNpm(
          "No prebuilt linux-$guestArch subpackage listed in optionalDependencies for $normalizedPkg@$version."
        )
      }

      val platformMeta =
        if (platformCandidate != null) {
          val (optName, optVerRange) = platformCandidate
          val optTag = normalizeExactVersionOrTag(optVerRange)
          onLog("Resolving platform binary package $optName@$optTag...")
          fetchPackageVersionMetadata(optName, optTag)
        } else {
          null
        }

      val totalUnpackedEstimate =
        (mainMeta.unpackedSizeBytes.coerceAtLeast(0L)) +
          (platformMeta?.unpackedSizeBytes?.coerceAtLeast(0L) ?: 0L)
      ensureEnoughDiskSpace(
        rootfsDir = rootfsDir,
        cacheDir = cacheRoot,
        requiredBytes = totalUnpackedEstimate + 64L * 1024L * 1024L,
      )

      val mainArchive = File(cacheRoot, "${sanitizeFileName(normalizedPkg)}-$version.tgz")
      val platformArchive =
        platformMeta?.let { File(cacheRoot, "${sanitizeFileName(it.name)}-${it.version}.tgz") }

      try {
        val totalDownloadBytes =
          mainMeta.downloadSizeBytes?.let { mainSize ->
            platformMeta?.downloadSizeBytes?.let { platformSize -> mainSize + platformSize }
              ?: if (platformMeta == null) mainSize else null
          }
        var completedDownloadBytes = 0L

        suspend fun downloadArchive(meta: NpmVersionMetadata, archive: File) {
          var archiveDownloadedBytes = 0L
          downloadAndVerifyTarball(
            meta = meta,
            destination = archive,
            onLog = onLog,
            onProgress = { progress ->
              archiveDownloadedBytes = progress.downloadedBytes
              onDownloadProgress(
                CliPackageDownloadProgress(
                  packageName = normalizedPkg,
                  downloadedBytes = completedDownloadBytes + progress.downloadedBytes,
                  totalBytes = totalDownloadBytes,
                )
              )
            },
          )
          completedDownloadBytes += archiveDownloadedBytes
        }

        downloadArchive(mainMeta, mainArchive)
        if (platformMeta != null && platformArchive != null) {
          downloadArchive(platformMeta, platformArchive)
        }

        coroutineContext.ensureActive()
        onLog("Extracting $normalizedPkg@$version into Ubuntu rootfs...")
        val installedMainDir = extractNpmTarballAtomically(mainArchive, normalizedPkg, nodeModulesDir)

        var installedPlatformDir: File? = null
        if (platformMeta != null && platformArchive != null) {
          coroutineContext.ensureActive()
          onLog("Extracting ${platformMeta.name}@${platformMeta.version} (native binary)...")
          installedPlatformDir = extractNpmTarballAtomically(platformArchive, platformMeta.name, nodeModulesDir)
        }

        coroutineContext.ensureActive()
        onLog("Linking '$binaryName' command into /root/.npm-global/bin...")
        wireInstalledBinary(
          pkgName = normalizedPkg,
          binaryName = binaryName,
          mainMeta = mainMeta,
          mainPkgDir = installedMainDir,
          platformPkgDir = installedPlatformDir,
          npmBinDir = npmBinDir,
        )

        val expectedGuestBin = "/root/.npm-global/bin/$binaryName"
        CliPackageInstallOutcome.Installed(
          version = version,
          resolvedBinaryPath = expectedGuestBin,
        )
      } finally {
        runCatching { mainArchive.delete() }
        runCatching { platformArchive?.delete() }
        cleanStaleStagingDirs(nodeModulesDir)
      }
    }

  suspend fun estimatePackageDownload(packageName: String): Result<CliPackageDownloadEstimate> =
    withContext(Dispatchers.IO) {
      try {
        val normalizedPkg = packageName.trim()
        if (!isValidNpmPackageName(normalizedPkg)) {
          throw IllegalArgumentException("Unsupported package name format.")
        }

        val mainMeta = fetchPackageVersionMetadata(normalizedPkg, "latest")
        val isMusl = rootfsDirProvider()?.let { File(it, "etc/alpine-release").exists() } ?: false
        val guestArch = resolveGuestArch(supportedAbisProvider())
        val platformCandidate = selectPlatformOptionalDependency(mainMeta.optionalDependencies, guestArch, isMusl)
        val platformMeta =
          platformCandidate?.let { (name, versionRange) ->
            fetchPackageVersionMetadata(name, normalizeExactVersionOrTag(versionRange))
          }
        val mainSize =
          mainMeta.downloadSizeBytes
            ?: throw CliInvocationException(
              kind = CliErrorKind.PROCESS_FAILED,
              message = "npm registry did not provide a download size for $normalizedPkg@${mainMeta.version}.",
            )
        val platformSize =
          platformMeta?.downloadSizeBytes
            ?: if (platformMeta == null) 0L
            else {
              throw CliInvocationException(
                kind = CliErrorKind.PROCESS_FAILED,
                message = "npm registry did not provide a download size for ${platformMeta.name}@${platformMeta.version}.",
              )
            }
        Result.success(
          CliPackageDownloadEstimate(
            downloadBytes = mainSize + platformSize,
            isComplete =
              !mainMeta.hasRuntimeDependencies &&
                !(mainMeta.hasPostinstall && platformCandidate == null && mainMeta.optionalDependencies.isNotEmpty()),
          )
        )
      } catch (ce: CancellationException) {
        throw ce
      } catch (error: Exception) {
        Result.failure(error)
      }
    }

  private fun fetchPackageVersionMetadata(
    packageName: String,
    versionOrTag: String,
  ): NpmVersionMetadata {
    val cleanBase = registryBaseUrl.trimEnd('/')
    val encodedPkg = encodePackageForRegistryUrl(packageName)
    val encodedVersion = URLEncoder.encode(versionOrTag, StandardCharsets.UTF_8.name()).replace("+", "%20")
    val url = "$cleanBase/$encodedPkg/$encodedVersion"
    val request =
      Request.Builder()
        .url(url)
        .header("Accept", "application/vnd.npm.install-v1+json, application/json")
        .header("User-Agent", "ShellPilot-Android-CLI-Installer/1.0")
        .get()
        .build()

    val bodyText =
      try {
        okHttpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            throw CliInvocationException(
              kind = CliErrorKind.PROCESS_FAILED,
              message = "npm registry returned HTTP ${response.code} for $packageName@$versionOrTag.",
              httpStatus = response.code,
            )
          }
          response.body?.string()
            ?: throw CliInvocationException(
              kind = CliErrorKind.PROCESS_FAILED,
              message = "Empty response from npm registry for $packageName.",
            )
        }
      } catch (e: CliInvocationException) {
        throw e
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: IOException) {
        throw CliInvocationException(
          kind = CliErrorKind.PROCESS_FAILED,
          message = "Network error querying npm for $packageName: ${e.message ?: e.javaClass.simpleName}",
          cause = e,
        )
      }

    val json =
      runCatching { JSONObject(bodyText) }.getOrElse { err ->
        throw CliInvocationException(
          kind = CliErrorKind.PROCESS_FAILED,
          message = "Invalid JSON metadata from npm registry for $packageName.",
          cause = err,
        )
      }

    val resolvedName = json.optString("name").trim().ifBlank { packageName }
    val version = json.optString("version").trim()
    val dist = json.optJSONObject("dist")
    val tarballUrl = dist?.optString("tarball")?.trim().orEmpty()
    if (version.isBlank() || tarballUrl.isBlank()) {
      throw CliInvocationException(
        kind = CliErrorKind.PROCESS_FAILED,
        message = "npm metadata for $packageName is missing version or tarball URL.",
      )
    }

    val binMap = mutableMapOf<String, String>()
    when (val rawBin = json.opt("bin")) {
      is String -> {
        val defaultCmd = resolvedName.substringAfterLast('/')
        if (rawBin.isNotBlank()) binMap[defaultCmd] = rawBin.trim()
      }
      is JSONObject -> {
        val keys = rawBin.keys()
        while (keys.hasNext()) {
          val key = keys.next()
          val rel = rawBin.optString(key).trim()
          if (key.isNotBlank() && rel.isNotBlank()) {
            binMap[key] = rel
          }
        }
      }
    }

    val depsObj = json.optJSONObject("dependencies")
    val hasRuntimeDeps = depsObj != null && depsObj.length() > 0

    val optDeps = linkedMapOf<String, String>()
    json.optJSONObject("optionalDependencies")?.let { obj ->
      val keys = obj.keys()
      while (keys.hasNext()) {
        val key = keys.next()
        val ver = obj.optString(key).trim()
        if (key.isNotBlank() && ver.isNotBlank()) {
          optDeps[key] = ver
        }
      }
    }

    val scriptsObj = json.optJSONObject("scripts")
    val hasPostinstall =
      scriptsObj != null &&
        (scriptsObj.has("postinstall") || scriptsObj.has("install") || scriptsObj.has("preinstall"))

    return NpmVersionMetadata(
      name = resolvedName,
      version = version,
      tarballUrl = tarballUrl,
      shasum = dist?.optString("shasum")?.trim()?.takeIf { it.isNotBlank() },
      integrity = dist?.optString("integrity")?.trim()?.takeIf { it.isNotBlank() },
      downloadSizeBytes = dist?.optLong("size", -1L)?.takeIf { it > 0L },
      unpackedSizeBytes = dist?.optLong("unpackedSize", -1L)?.takeIf { it >= 0L } ?: 0L,
      binEntries = binMap,
      hasRuntimeDependencies = hasRuntimeDeps,
      optionalDependencies = optDeps,
      hasPostinstall = hasPostinstall,
    )
  }

  private suspend fun downloadAndVerifyTarball(
    meta: NpmVersionMetadata,
    destination: File,
    onLog: suspend (String) -> Unit,
    onProgress: suspend (CliPackageDownloadProgress) -> Unit,
  ) {
    val partFile = File(destination.parentFile, "${destination.name}.part")
    runCatching { partFile.delete() }
    runCatching { destination.delete() }

    val request =
      Request.Builder()
        .url(meta.tarballUrl)
        .header("User-Agent", "ShellPilot-Android-CLI-Installer/1.0")
        .get()
        .build()

    try {
      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
          throw CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = "Failed downloading ${meta.name}@${meta.version} (HTTP ${response.code}).",
            httpStatus = response.code,
          )
        }
        val body =
          response.body
            ?: throw CliInvocationException(
              kind = CliErrorKind.PROCESS_FAILED,
              message = "Empty tarball body for ${meta.name}@${meta.version}.",
            )
        val totalBytes = body.contentLength()
        var receivedBytes = 0L
        var lastProgressPct = -1
        var lastProgressMs = 0L

        onProgress(CliPackageDownloadProgress(meta.name, 0L, totalBytes.takeIf { it > 0L }))
        onLog("Downloading ${meta.name}@${meta.version}...")

        body.byteStream().use { input ->
          FileOutputStream(partFile).use { output ->
            val buf = ByteArray(32 * 1024)
            while (true) {
              coroutineContext.ensureActive()
              val n = input.read(buf)
              if (n < 0) break
              if (n == 0) continue
              output.write(buf, 0, n)
              receivedBytes += n

              val nowMs = System.currentTimeMillis()
              if (totalBytes > 0L) {
                val pct = ((receivedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                if (pct != lastProgressPct || nowMs - lastProgressMs >= 200L || pct == 100) {
                  lastProgressPct = pct
                  lastProgressMs = nowMs
                  onProgress(CliPackageDownloadProgress(meta.name, receivedBytes, totalBytes))
                }
              } else if (nowMs - lastProgressMs >= 200L) {
                lastProgressMs = nowMs
                onProgress(CliPackageDownloadProgress(meta.name, receivedBytes, null))
              }
            }
          }
        }
        onProgress(CliPackageDownloadProgress(meta.name, receivedBytes, totalBytes.takeIf { it > 0L }))

        if (totalBytes > 0L && receivedBytes != totalBytes) {
          throw CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = "Incomplete download for ${meta.name}@${meta.version} ($receivedBytes / $totalBytes bytes).",
          )
        }
      }

      verifyTarballDigest(partFile, meta)
      if (!partFile.renameTo(destination)) {
        partFile.copyTo(destination, overwrite = true)
        partFile.delete()
      }
    } catch (ce: CancellationException) {
      runCatching { partFile.delete() }
      runCatching { destination.delete() }
      throw ce
    } catch (e: CliInvocationException) {
      runCatching { partFile.delete() }
      runCatching { destination.delete() }
      throw e
    } catch (e: IOException) {
      runCatching { partFile.delete() }
      runCatching { destination.delete() }
      throw CliInvocationException(
        kind = CliErrorKind.PROCESS_FAILED,
        message = "Download failed for ${meta.name}@${meta.version}: ${e.message ?: e.javaClass.simpleName}",
        cause = e,
      )
    }
  }

  private fun verifyTarballDigest(file: File, meta: NpmVersionMetadata) {
    val integrity = meta.integrity
    if (integrity != null && integrity.startsWith("sha512-", ignoreCase = true)) {
      val expectedBytes =
        decodeBase64(integrity.substringAfter('-').trim())
          ?: throw CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = "Invalid sha512 integrity header for ${meta.name}@${meta.version}.",
          )
      val actualBytes = digestFile(file, "SHA-512")
      if (!actualBytes.contentEquals(expectedBytes)) {
        throw CliInvocationException(
          kind = CliErrorKind.PROCESS_FAILED,
          message = "Integrity verification failed (SHA-512 mismatch) for ${meta.name}@${meta.version}.",
        )
      }
      return
    }

    val shasum = meta.shasum
    if (shasum != null) {
      val actualHex = digestFile(file, "SHA-1").joinToString("") { "%02x".format(it) }
      if (!actualHex.equals(shasum, ignoreCase = true)) {
        throw CliInvocationException(
          kind = CliErrorKind.PROCESS_FAILED,
          message = "Checksum verification failed (SHA-1 mismatch) for ${meta.name}@${meta.version}.",
        )
      }
    }
  }

  private fun extractNpmTarballAtomically(
    tarballFile: File,
    packageName: String,
    nodeModulesDir: File,
  ): File {
    val stagingDir =
      File(nodeModulesDir, ".staging-${sanitizeFileName(packageName)}-${System.nanoTime()}")
    if (stagingDir.exists()) {
      deleteRecursivelySafely(stagingDir)
    }
    stagingDir.mkdirs()

    try {
      tarballFile.inputStream().use { fis ->
        TarGzExtractor.extract(fis, stagingDir)
      }
      val unpackedRoot =
        File(stagingDir, "package").takeIf { it.isDirectory }
          ?: stagingDir.listFiles()?.singleOrNull { it.isDirectory }
          ?: throw CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = "Unexpected archive layout inside $packageName tarball.",
          )

      val targetDir = resolvePackageTargetDir(nodeModulesDir, packageName)
      targetDir.parentFile?.mkdirs()
      if (targetDir.exists()) {
        deleteRecursivelySafely(targetDir)
      }
      if (!unpackedRoot.renameTo(targetDir)) {
        copyTreePreservingExecutables(unpackedRoot, targetDir)
      }
      return targetDir
    } finally {
      deleteRecursivelySafely(stagingDir)
    }
  }

  private fun wireInstalledBinary(
    pkgName: String,
    binaryName: String,
    mainMeta: NpmVersionMetadata,
    mainPkgDir: File,
    platformPkgDir: File?,
    npmBinDir: File,
  ) {
    val mainBinDir = File(mainPkgDir, "bin").apply { mkdirs() }
    val sourceElf = platformPkgDir?.let { findExecutableBinaryInPackage(it, binaryName) }
    val declaredRel = mainMeta.binEntries[binaryName] ?: mainMeta.binEntries.values.firstOrNull()

    if (sourceElf != null) {
      sourceElf.setReadable(true, false)
      sourceElf.setExecutable(true, false)

      // Copy platform support resources (e.g. @kilocode/cli tree-sitter, console, bwrap, licenses, worker)
      copySiblingResources(sourceElf.parentFile, mainBinDir, sourceElf.name)

      val declaredTarget = declaredRel?.let { resolveSafeRelative(mainPkgDir, it) }
      if (pkgName == "opencode-ai" || declaredRel?.endsWith(".exe") == true) {
        val finalTarget = declaredTarget ?: File(mainBinDir, "$binaryName.exe")
        finalTarget.parentFile?.mkdirs()
        copyFileExecutable(sourceElf, finalTarget)

        val linkFile = File(npmBinDir, binaryName)
        createRelativeSymlinkOrWrapper(
          linkFile = linkFile,
          relativeTarget = "../lib/node_modules/$pkgName/${finalTarget.relativeTo(mainPkgDir).path.replace(File.separatorChar, '/')}",
          directTarget = finalTarget,
        )
      } else {
        // Store hidden native ELF (matching @kilocode/cli's `.kilo` convention) AND install fast
        // POSIX sh launcher(s) so invocation does not even depend on Node.js startup latency.
        val cachedElf = File(mainBinDir, ".$binaryName")
        copyFileExecutable(sourceElf, cachedElf)

        val guestBinDir = "/root/.npm-global/lib/node_modules/$pkgName/bin"
        val wrapperNames = (mainMeta.binEntries.keys + binaryName).distinct()
        for (cmdName in wrapperNames) {
          if (!isSafeSingleFilename(cmdName)) continue
          val launcher = File(npmBinDir, cmdName)
          writeNativeLauncherScript(
            launcherFile = launcher,
            guestBinDir = guestBinDir,
            elfFilename = cachedElf.name,
            pkgName = pkgName,
          )
        }
      }
      return
    }

    // Fallback for packages whose binary lives directly inside mainPkgDir without a platform subpkg.
    val relPath =
      declaredRel
        ?: throw CliInvocationException(
          kind = CliErrorKind.MISSING_BINARY,
          message = "Package $pkgName did not declare a binary for '$binaryName'.",
        )
    val mainBinFile =
      resolveSafeRelative(mainPkgDir, relPath)
        ?: throw CliInvocationException(
          kind = CliErrorKind.MISSING_BINARY,
          message = "Unsafe bin path '$relPath' in $pkgName.",
        )
    if (!mainBinFile.exists()) {
      throw CliInvocationException(
        kind = CliErrorKind.MISSING_BINARY,
        message = "Expected binary '${mainBinFile.name}' missing after extracting $pkgName.",
      )
    }
    mainBinFile.setReadable(true, false)
    mainBinFile.setExecutable(true, false)

    val linkTarget = "../lib/node_modules/$pkgName/${relPath.removePrefix("./")}"
    val commandNames = (mainMeta.binEntries.keys + binaryName).distinct()
    for (cmdName in commandNames) {
      if (!isSafeSingleFilename(cmdName)) continue
      createRelativeSymlinkOrWrapper(
        linkFile = File(npmBinDir, cmdName),
        relativeTarget = linkTarget,
        directTarget = mainBinFile,
      )
    }
  }

  private fun findExecutableBinaryInPackage(pkgDir: File, binaryName: String): File? {
    val binDir = File(pkgDir, "bin")
    val candidates =
      listOfNotNull(
        File(binDir, binaryName).takeIf { it.isFile },
        File(binDir, "$binaryName.exe").takeIf { it.isFile },
        binDir.listFiles()?.firstOrNull { it.isFile && !it.name.endsWith(".js") && !it.name.endsWith(".cjs") && !it.name.endsWith(".mjs") },
        File(pkgDir, binaryName).takeIf { it.isFile },
      )
    return candidates.firstOrNull { file -> isElfBinary(file) || file.length() > 1024L * 1024L }
      ?: candidates.firstOrNull()
  }

  private fun copySiblingResources(sourceBinDir: File?, destBinDir: File, elfFileName: String) {
    if (sourceBinDir == null || !sourceBinDir.isDirectory) return
    val children = sourceBinDir.listFiles() ?: return
    for (entry in children) {
      if (entry.name == elfFileName || entry.name == "$elfFileName.exe") continue
      val dest = File(destBinDir, entry.name)
      if (entry.isDirectory) {
        if (dest.exists()) deleteRecursivelySafely(dest)
        copyTreePreservingExecutables(entry, dest)
      } else if (entry.isFile) {
        entry.copyTo(dest, overwrite = true)
        dest.setReadable(true, false)
        if (entry.canExecute() || entry.name == "bwrap") {
          dest.setExecutable(true, false)
        }
      }
    }
  }

  private fun copyFileExecutable(source: File, target: File) {
    deleteFileOrSymlink(target)
    source.copyTo(target, overwrite = true)
    target.setReadable(true, false)
    target.setExecutable(true, false)
  }

  private fun createRelativeSymlinkOrWrapper(
    linkFile: File,
    relativeTarget: String,
    directTarget: File,
  ) {
    deleteFileOrSymlink(linkFile)
    linkFile.parentFile?.mkdirs()
    val symlinked =
      runCatching {
        Files.createSymbolicLink(linkFile.toPath(), java.nio.file.Paths.get(relativeTarget))
        true
      }.getOrElse {
        runCatching {
          Os.symlink(relativeTarget, linkFile.absolutePath)
          true
        }.getOrDefault(false)
      }
    if (!symlinked) {
      // Fallback wrapper pointing at guest path inside /root/.npm-global
      val guestTarget =
        if (relativeTarget.startsWith("../")) {
          "/root/.npm-global/${relativeTarget.removePrefix("../")}"
        } else {
          "/root/.npm-global/bin/$relativeTarget"
        }
      linkFile.writeText("#!/bin/sh\nexec \"$guestTarget\" \"\$@\"\n")
      linkFile.setReadable(true, false)
      linkFile.setExecutable(true, false)
    }
    directTarget.setReadable(true, false)
    directTarget.setExecutable(true, false)
  }

  private fun writeNativeLauncherScript(
    launcherFile: File,
    guestBinDir: String,
    elfFilename: String,
    pkgName: String,
  ) {
    deleteFileOrSymlink(launcherFile)
    launcherFile.parentFile?.mkdirs()
    val treeSitterLine =
      if (pkgName.contains("kilo", ignoreCase = true)) {
        """
        if [ -z "${'$'}KILO_TREE_SITTER_WASM_DIR" ] && [ -f "$guestBinDir/tree-sitter/tree-sitter.wasm" ]; then
          export KILO_TREE_SITTER_WASM_DIR="$guestBinDir/tree-sitter"
        fi
        """.trimIndent() + "\n"
      } else {
        ""
      }
    launcherFile.writeText(
      "#!/bin/sh\n$treeSitterLine" +
        "exec \"$guestBinDir/$elfFilename\" \"\$@\"\n"
    )
    launcherFile.setReadable(true, false)
    launcherFile.setExecutable(true, false)
  }

  private fun ensureEnoughDiskSpace(
    rootfsDir: File,
    cacheDir: File,
    requiredBytes: Long,
  ) {
    if (requiredBytes <= 0L) return
    val rootfsAvail = availableBytesFor(rootfsDir) ?: return
    val cacheAvail = availableBytesFor(cacheDir) ?: rootfsAvail
    val minAvail = minOf(rootfsAvail, cacheAvail)
    if (minAvail in 1 until requiredBytes) {
      throw CliInvocationException(
        kind = CliErrorKind.PROCESS_FAILED,
        message =
          "Insufficient storage space: need about ${formatMb(requiredBytes)} MB free, " +
            "only ${formatMb(minAvail)} MB available.",
      )
    }
  }

  private fun availableBytesFor(dir: File): Long? =
    runCatching {
      var probe: File? = dir
      while (probe != null && !probe.exists()) {
        probe = probe.parentFile
      }
      val target = probe ?: return@runCatching null
      val stat = StatFs(target.absolutePath)
      stat.availableBytes
    }.getOrNull() ?: runCatching { dir.usableSpace.takeIf { it > 0L } }.getOrNull()

  private data class NpmVersionMetadata(
    val name: String,
    val version: String,
    val tarballUrl: String,
    val shasum: String?,
    val integrity: String?,
    val downloadSizeBytes: Long?,
    val unpackedSizeBytes: Long,
    val binEntries: Map<String, String>,
    val hasRuntimeDependencies: Boolean,
    val optionalDependencies: Map<String, String>,
    val hasPostinstall: Boolean,
  )

  companion object {
    const val DEFAULT_NPM_REGISTRY_URL = "https://registry.npmjs.org"
    private val PACKAGE_NAME_REGEX =
      Regex("""^(?:@[a-z0-9][a-z0-9._-]*/)?[a-z0-9][a-z0-9._-]*$""")
    private val EXACT_VERSION_REGEX = Regex("""^[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.-]+)?$""")

    fun defaultOkHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    internal fun defaultSupportedAbis(): Array<String> {
      val androidAbis =
        runCatching { Build.SUPPORTED_ABIS?.filterNotNull()?.toTypedArray() }
          .getOrNull()
          ?.takeIf { it.isNotEmpty() }
      if (androidAbis != null) return androidAbis
      val jvmArch = System.getProperty("os.arch").orEmpty().lowercase(Locale.US)
      return when {
        jvmArch.contains("aarch64") || jvmArch.contains("arm64") -> arrayOf("arm64-v8a")
        jvmArch.contains("x86_64") || jvmArch.contains("amd64") -> arrayOf("x86_64")
        jvmArch.contains("arm") -> arrayOf("armeabi-v7a")
        else -> arrayOf("arm64-v8a")
      }
    }

    internal fun resolveGuestArch(abis: Array<String>): String {
      for (raw in abis) {
        val abi = raw.lowercase(Locale.US)
        when {
          abi.contains("arm64") || abi.contains("aarch64") -> return "arm64"
          abi.contains("x86_64") || abi.contains("amd64") -> return "x64"
          abi.contains("armeabi") -> return "arm"
        }
      }
      return "arm64"
    }

    internal fun selectPlatformOptionalDependency(
      optionalDeps: Map<String, String>,
      guestArch: String,
      isMusl: Boolean,
    ): Pair<String, String>? {
      if (optionalDeps.isEmpty()) return null
      val suffix = "-linux-$guestArch"
      val muslSuffix = "-linux-$guestArch-musl"
      val baselineSuffix = "-linux-$guestArch-baseline"
      val entries = optionalDeps.entries.toList()
      val match =
        if (isMusl) {
          entries.firstOrNull { it.key.endsWith(muslSuffix) }
            ?: entries.firstOrNull { it.key.endsWith(suffix) }
        } else {
          entries.firstOrNull { it.key.endsWith(suffix) }
            ?: entries.firstOrNull { it.key.endsWith(baselineSuffix) }
            ?: entries.firstOrNull { it.key.endsWith(muslSuffix) }
        }
      return match?.let { it.key to it.value }
    }

    internal fun encodePackageForRegistryUrl(packageName: String): String =
      if (packageName.startsWith("@") && packageName.contains('/')) {
        val scope = packageName.substringBefore('/')
        val name = packageName.substringAfter('/')
        "${URLEncoder.encode(scope, StandardCharsets.UTF_8.name())}%2F${URLEncoder.encode(name, StandardCharsets.UTF_8.name())}"
      } else {
        URLEncoder.encode(packageName, StandardCharsets.UTF_8.name())
      }

    internal fun isValidNpmPackageName(name: String): Boolean =
      name.length <= 214 && !name.contains("..") && PACKAGE_NAME_REGEX.matches(name)

    private fun normalizeExactVersionOrTag(raw: String): String {
      val trimmed = raw.trim()
      return if (EXACT_VERSION_REGEX.matches(trimmed)) trimmed else "latest"
    }

    private fun resolvePackageTargetDir(nodeModulesDir: File, packageName: String): File {
      val target =
        if (packageName.startsWith("@")) {
          val scope = packageName.substringBefore('/')
          val pkg = packageName.substringAfter('/')
          File(File(nodeModulesDir, scope), pkg)
        } else {
          File(nodeModulesDir, packageName)
        }
      val baseCanonical = nodeModulesDir.canonicalPath
      val targetCanonical = target.canonicalPath
      if (!targetCanonical.startsWith("$baseCanonical${File.separator}")) {
        throw SecurityException("Invalid package path outside node_modules: $packageName")
      }
      return target
    }

    private fun resolveSafeRelative(baseDir: File, relativePath: String): File? {
      val cleanRel = relativePath.trim().removePrefix("./").trimStart('/')
      if (cleanRel.isEmpty()) return null
      val candidate = File(baseDir, cleanRel)
      val baseCanonical = baseDir.canonicalPath
      val candidateCanonical = candidate.canonicalPath
      return if (candidateCanonical.startsWith("$baseCanonical${File.separator}")) candidate else null
    }

    private fun isSafeSingleFilename(name: String): Boolean =
      name.isNotBlank() && !name.contains('/') && !name.contains('\\') && name != "." && name != ".."

    private fun sanitizeFileName(raw: String): String =
      raw.replace(Regex("[^A-Za-z0-9._-]"), "_")

    private fun cleanStaleStagingDirs(nodeModulesDir: File) {
      nodeModulesDir.listFiles()
        ?.filter { it.name.startsWith(".staging-") }
        ?.forEach { deleteRecursivelySafely(it) }
    }

    private fun deleteFileOrSymlink(file: File) {
      runCatching { Files.deleteIfExists(file.toPath()) }
      runCatching { Os.remove(file.absolutePath) }
      runCatching { file.delete() }
    }

    private fun deleteRecursivelySafely(file: File) {
      if (Files.isSymbolicLink(file.toPath())) {
        deleteFileOrSymlink(file)
        return
      }
      if (file.isDirectory) {
        file.listFiles()?.forEach { child -> deleteRecursivelySafely(child) }
      }
      deleteFileOrSymlink(file)
    }

    private fun copyTreePreservingExecutables(src: File, dst: File) {
      if (Files.isSymbolicLink(src.toPath())) {
        val target = Files.readSymbolicLink(src.toPath())
        dst.parentFile?.mkdirs()
        deleteFileOrSymlink(dst)
        runCatching { Files.createSymbolicLink(dst.toPath(), target) }
        return
      }
      if (src.isDirectory) {
        dst.mkdirs()
        src.listFiles()?.forEach { child ->
          copyTreePreservingExecutables(child, File(dst, child.name))
        }
        return
      }
      dst.parentFile?.mkdirs()
      src.copyTo(dst, overwrite = true)
      dst.setReadable(true, false)
      if (src.canExecute() || isElfBinary(dst)) {
        dst.setExecutable(true, false)
      }
    }

    private fun isElfBinary(file: File): Boolean {
      if (!file.isFile || file.length() < 4L) return false
      return runCatching {
        file.inputStream().use { input ->
          val magic = ByteArray(4)
          val n = input.read(magic)
          n == 4 &&
            magic[0] == 0x7F.toByte() &&
            magic[1] == 'E'.code.toByte() &&
            magic[2] == 'L'.code.toByte() &&
            magic[3] == 'F'.code.toByte()
        }
      }.getOrDefault(false)
    }

    private fun digestFile(file: File, algorithm: String): ByteArray {
      val digest = MessageDigest.getInstance(algorithm)
      file.inputStream().use { input ->
        val buf = ByteArray(32 * 1024)
        while (true) {
          val n = input.read(buf)
          if (n < 0) break
          if (n > 0) digest.update(buf, 0, n)
        }
      }
      return digest.digest()
    }

    private fun decodeBase64(input: String): ByteArray? {
      val clean = input.replace(Regex("\\s+"), "")
      if (clean.length % 4 != 0 || clean.isEmpty()) return null
      val out = ArrayList<Byte>((clean.length * 3) / 4)
      fun valOf(ch: Char): Int =
        when (ch) {
          in 'A'..'Z' -> ch.code - 'A'.code
          in 'a'..'z' -> ch.code - 'a'.code + 26
          in '0'..'9' -> ch.code - '0'.code + 52
          '+' -> 62
          '/' -> 63
          '=' -> -1
          else -> -2
        }
      var i = 0
      while (i < clean.length) {
        val c0 = valOf(clean[i])
        val c1 = valOf(clean[i + 1])
        val c2 = valOf(clean[i + 2])
        val c3 = valOf(clean[i + 3])
        if (c0 < 0 || c1 < 0 || c2 == -2 || c3 == -2) return null
        out.add(((c0 shl 2) or (c1 shr 4)).toByte())
        if (c2 >= 0) {
          out.add((((c1 and 0xF) shl 4) or (c2 shr 2)).toByte())
          if (c3 >= 0) {
            out.add((((c2 and 0x3) shl 6) or c3).toByte())
          }
        } else if (c3 != -1) {
          return null
        }
        i += 4
      }
      return out.toByteArray()
    }

    private fun formatMb(bytes: Long): String =
      String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))
  }
}
