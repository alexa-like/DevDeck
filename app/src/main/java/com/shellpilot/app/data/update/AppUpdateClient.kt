package com.shellpilot.app.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import com.shellpilot.app.domain.model.AppUpdateRelease
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class AppUpdateClient(
  private val context: Context,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(60, TimeUnit.SECONDS)
      .callTimeout(2, TimeUnit.MINUTES)
      .build(),
) {
  suspend fun fetchLatestRelease(): AppUpdateRelease =
    withContext(Dispatchers.IO) {
      val directManifestUrl =
        "https://github.com/$OWNER/$REPOSITORY/releases/latest/download/app-update.json"
      try {
        val body = fetchResponseBody(directManifestUrl, "application/json")
        return@withContext parseReleaseManifest(body)
      } catch (directError: Exception) {
        try {
          val releasesBody = fetchResponseBody(LATEST_RELEASES_API_URL, "application/vnd.github+json")
          val manifestUrl = latestReleaseManifestUrl(releasesBody)
          parseReleaseManifest(fetchResponseBody(manifestUrl, "application/json"))
        } catch (apiError: Exception) {
          throw IllegalStateException(
            directError.message ?: apiError.message ?: "Could not check for app updates."
          )
        }
      }
    }

  private fun fetchResponseBody(url: String, accept: String): String {
    val request =
      Request.Builder()
        .url(url)
        .header("Accept", accept)
        .header("User-Agent", "ShellPilot-Android-Updater")
        .build()
    return okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        val detail =
          when (response.code) {
            403 -> "GitHub denied the update request."
            404 -> "No update manifest is available for the latest release yet."
            else -> "GitHub returned HTTP ${response.code}."
          }
        throw IllegalStateException("Update check failed. $detail")
      }
      response.body?.string()
        ?: throw IllegalStateException("GitHub returned an empty update response.")
    }
  }

  suspend fun downloadReleaseApk(
    release: AppUpdateRelease,
    onProgress: (Float) -> Unit,
  ): File =
    withContext(Dispatchers.IO) {
      require(isAllowedReleaseAssetUrl(release.apkUrl)) {
        "The APK download URL is not a trusted ShellPilot release asset."
      }
      val updateDir = File(context.cacheDir, UPDATE_CACHE_DIRECTORY)
      if (!updateDir.exists() && !updateDir.mkdirs()) {
        throw IllegalStateException("Could not create the update download directory.")
      }
      val partialFile = File(updateDir, "$APK_ASSET_NAME.part")
      val apkFile = File(updateDir, "$APK_ASSET_NAME")
      val request = Request.Builder().url(release.apkUrl).build()

      try {
        okHttpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            throw IllegalStateException("APK download failed (HTTP ${response.code}).")
          }
          val body = response.body
            ?: throw IllegalStateException("GitHub returned an empty APK download.")
          val contentLength = body.contentLength()
          if (contentLength > MAX_APK_SIZE_BYTES) {
            throw IllegalStateException("The release APK exceeds the allowed download size.")
          }
          val digest = MessageDigest.getInstance("SHA-256")
          var received = 0L
          body.byteStream().use { input ->
            FileOutputStream(partialFile).use { output ->
              val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
              while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                received += count
                if (received > MAX_APK_SIZE_BYTES) {
                  throw IllegalStateException("The release APK exceeds the allowed download size.")
                }
                output.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                if (contentLength > 0) onProgress((received.toFloat() / contentLength).coerceIn(0f, 1f))
              }
              output.fd.sync()
            }
          }
          if (received == 0L) throw IllegalStateException("The downloaded APK is empty.")
          val actualSha256 = digest.digest().toHexString()
          if (release.apkSha256 != null && !actualSha256.equals(release.apkSha256, ignoreCase = true)) {
            throw IllegalStateException("The downloaded APK checksum does not match the GitHub release.")
          }
          validateApk(partialFile, release)
          if (apkFile.exists() && !apkFile.delete()) {
            throw IllegalStateException("Could not replace the previously downloaded APK.")
          }
          if (!partialFile.renameTo(apkFile)) {
            throw IllegalStateException("Could not finalize the downloaded APK.")
          }
          onProgress(1f)
          apkFile
        }
      } catch (error: Exception) {
        partialFile.delete()
        throw error
      }
    }

  private fun validateApk(apkFile: File, release: AppUpdateRelease) {
    val packageInfo =
      packageArchiveInfo(apkFile.absolutePath)
        ?: throw IllegalStateException("The downloaded release file is not a valid Android APK.")

    if (packageInfo.packageName != context.packageName) {
      throw IllegalStateException("The downloaded APK belongs to a different application.")
    }
    if (packageInfo.versionName?.removePrefix("v") != release.versionName) {
      throw IllegalStateException("The downloaded APK version does not match its update manifest.")
    }
    if (PackageInfoCompat.getLongVersionCode(packageInfo) != release.versionCode) {
      throw IllegalStateException("The downloaded APK build code does not match its update manifest.")
    }
    val installedInfo = installedPackageInfo()
    val installedVersionCode = PackageInfoCompat.getLongVersionCode(installedInfo)
    if (PackageInfoCompat.getLongVersionCode(packageInfo) <= installedVersionCode) {
      throw IllegalStateException("This release is not newer than the installed app build.")
    }
    val archiveSigners = signingCertificates(packageInfo)
    if (archiveSigners.size != 1) {
      throw IllegalStateException("The downloaded APK does not have the expected signing identity.")
    }
    val archiveCertificate = archiveSigners.single().toByteArray()
    val archiveCertificateSha256 = archiveCertificate.sha256Hex()
    if (release.signingCertSha256 != null &&
      !archiveCertificateSha256.equals(release.signingCertSha256, ignoreCase = true)
    ) {
      throw IllegalStateException("The downloaded APK signing certificate does not match its update manifest.")
    }
    if (!isSignedByInstalledCertificate(installedInfo, archiveCertificate)) {
      throw IllegalStateException("The downloaded APK was signed with a different key and cannot update this installation.")
    }
  }

  private fun installedPackageInfo(): PackageInfo {
    val flags = signingInfoFlags()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.PackageInfoFlags.of(flags.toLong()),
      )
    } else {
      @Suppress("DEPRECATION")
      context.packageManager.getPackageInfo(context.packageName, flags)
    }
  }

  private fun packageArchiveInfo(path: String): PackageInfo? {
    val flags = signingInfoFlags()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      context.packageManager.getPackageArchiveInfo(
        path,
        PackageManager.PackageInfoFlags.of(flags.toLong()),
      )
    } else {
      @Suppress("DEPRECATION")
      context.packageManager.getPackageArchiveInfo(path, flags)
    }
  }

  private fun signingInfoFlags(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      PackageManager.GET_SIGNING_CERTIFICATES
    } else {
      @Suppress("DEPRECATION")
      PackageManager.GET_SIGNATURES
    }

  private fun signingCertificates(packageInfo: PackageInfo): List<Signature> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      packageInfo.signingInfo?.apkContentsSigners?.toList().orEmpty()
    } else {
      @Suppress("DEPRECATION")
      packageInfo.signatures?.toList().orEmpty()
    }

  private fun isSignedByInstalledCertificate(
    installedInfo: PackageInfo,
    archiveCertificate: ByteArray,
  ): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      context.packageManager.hasSigningCertificate(
        installedInfo.packageName,
        archiveCertificate,
        PackageManager.CERT_INPUT_RAW_X509,
      )
    } else {
      @Suppress("DEPRECATION")
      installedInfo.signatures
        ?.any { MessageDigest.isEqual(it.toByteArray(), archiveCertificate) } == true
    }

  private fun ByteArray.toHexString(): String =
    joinToString(separator = "") { byte -> "%02x".format(byte) }

  private fun ByteArray.sha256Hex(): String =
    MessageDigest.getInstance("SHA-256").digest(this).toHexString()

  companion object {
    const val OWNER = "alexa-like"
    const val REPOSITORY = "ShellPilot-Download"
    const val APPLICATION_ID = "com.shellpilot.app"
    const val APK_ASSET_NAME = "app-release.apk"
    const val UPDATE_CACHE_DIRECTORY = "updates"
    const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    const val AUTO_CHECK_PREFERENCES = "app_update_check"
    const val AUTO_CHECK_LAST_TIME_KEY = "last_check_time"
    private const val MAX_APK_SIZE_BYTES = 250L * 1024L * 1024L
    private const val MAX_RELEASE_NOTES_CHARS = 4_000
    private const val SHA256_REGEX = "^[a-fA-F0-9]{64}$"
    private const val SOURCE_COMMIT_REGEX = "^[a-fA-F0-9]{40}(?:[a-fA-F0-9]{24})?$"
    private const val MAX_VERSION_CODE = 2_100_000_000L
    private val VERSION_REGEX = Regex("^\\d+(?:\\.\\d+){1,2}$")
    private val RELEASE_TAG_REGEX = Regex("^[A-Za-z0-9._-]{1,100}$")
    const val LATEST_RELEASES_API_URL =
      "https://api.github.com/repos/$OWNER/$REPOSITORY/releases?per_page=100"

    fun isNewerVersion(candidate: String, current: String): Boolean {
      if (!isValidVersion(candidate) || !isValidVersion(current)) return false
      val candidateParts = candidate.split('.').map(String::toLong)
      val currentParts = current.split('.').map(String::toLong)
      val width = maxOf(candidateParts.size, currentParts.size)
      for (index in 0 until width) {
        val candidatePart = candidateParts.getOrElse(index) { 0L }
        val currentPart = currentParts.getOrElse(index) { 0L }
        if (candidatePart != currentPart) return candidatePart > currentPart
      }
      return false
    }

    fun versionCodeFor(version: String): Long? {
      if (!isValidVersion(version)) return null
      val parts = version.split('.').map(String::toLong)
      val major = parts[0]
      val minor = parts[1]
      val patch = parts.getOrElse(2) { 0L }
      if (major > 2_000L || minor > 999L || patch > 999L) return null
      return major * 1_000_000L + minor * 1_000L + patch
    }

    internal fun parseReleaseManifest(body: String): AppUpdateRelease {
      val manifest = JSONObject(body)
      val versionName = manifest.optString("version_name")
      require(isValidVersion(versionName)) {
        "The update manifest contains an unsupported numeric version."
      }
      val versionCode =
        if (manifest.has("version_code")) {
          val explicitCode = manifest.optLong("version_code", -1L)
          require(explicitCode in 1..MAX_VERSION_CODE) {
            "The update manifest contains an invalid Android build code."
          }
          explicitCode
        } else {
          versionCodeFor(versionName)
            ?: throw IllegalStateException("The update version is outside the supported Android version range.")
        }
      val applicationId = manifest.optString("application_id")
      require(applicationId.isBlank() || applicationId == APPLICATION_ID) {
        "The update manifest belongs to a different Android application."
      }
      val releaseTag = manifest.optString("release_tag", "v$versionName")
      require(RELEASE_TAG_REGEX.matches(releaseTag)) {
        "The update manifest contains an invalid release channel."
      }
      val apkUrl = manifest.optString("apk_url")
      require(isAllowedReleaseAssetUrl(apkUrl)) {
        "The update manifest does not point to a trusted ShellPilot release APK."
      }
      val expectedApkPath =
        "/$OWNER/$REPOSITORY/releases/download/$releaseTag/$APK_ASSET_NAME"
      require(URI(apkUrl).path == expectedApkPath) {
        "The update manifest APK path does not match its release channel."
      }
      val apkSha256 = manifest.optString("apk_sha256")
      require(Regex(SHA256_REGEX).matches(apkSha256)) {
        "The update manifest is missing a valid APK SHA-256 checksum."
      }
      val signingCertSha256 = manifest.optString("signing_cert_sha256").takeIf { it.isNotBlank() }
      require(signingCertSha256 == null || Regex(SHA256_REGEX).matches(signingCertSha256)) {
        "The update manifest contains an invalid signing certificate fingerprint."
      }
      val sourceCommit = manifest.optString("source_commit").takeIf { it.isNotBlank() }
      require(sourceCommit == null || Regex(SOURCE_COMMIT_REGEX).matches(sourceCommit)) {
        "The update manifest contains an invalid source commit."
      }
      val buildNumber = manifest.optLong("build_number", 0L).takeIf { it > 0L }
      return AppUpdateRelease(
        versionName = versionName,
        versionCode = versionCode,
        releaseNotes = manifest.optString("release_notes").take(MAX_RELEASE_NOTES_CHARS),
        releaseUrl = "https://github.com/$OWNER/$REPOSITORY/releases/tag/$releaseTag",
        apkUrl = apkUrl,
        apkSha256 = apkSha256,
        buildNumber = buildNumber,
        sourceCommit = sourceCommit,
        signingCertSha256 = signingCertSha256,
      )
    }

    internal fun latestReleaseManifestUrl(releasesBody: String): String {
      val releases = JSONArray(releasesBody)
      var latestPublishedAt = ""
      var latestManifestUrl: String? = null
      for (releaseIndex in 0 until releases.length()) {
        val release = releases.optJSONObject(releaseIndex) ?: continue
        if (release.optBoolean("draft")) continue
        val tag = release.optString("tag_name")
        if (!RELEASE_TAG_REGEX.matches(tag)) continue
        val publishedAt = release.optString("published_at")
        if (publishedAt.isBlank() || publishedAt <= latestPublishedAt) continue

        val assets = release.optJSONArray("assets") ?: continue
        var hasApk = false
        var manifestUrl: String? = null
        for (assetIndex in 0 until assets.length()) {
          val asset = assets.optJSONObject(assetIndex) ?: continue
          when (asset.optString("name")) {
            APK_ASSET_NAME -> hasApk = true
            "app-update.json" -> manifestUrl = asset.optString("browser_download_url")
          }
        }
        if (!hasApk || manifestUrl.isNullOrBlank()) continue

        val expectedUrl =
          "https://github.com/$OWNER/$REPOSITORY/releases/download/$tag/app-update.json"
        require(manifestUrl == expectedUrl) {
          "The GitHub release list contains an untrusted update manifest URL."
        }
        latestPublishedAt = publishedAt
        latestManifestUrl = expectedUrl
      }
      return latestManifestUrl
        ?: throw IllegalStateException("No published APK update release was found.")
    }

    private fun isValidVersion(version: String): Boolean =
      VERSION_REGEX.matches(version) &&
        version.split('.').all { it.toLongOrNull() != null }

    private fun isAllowedReleaseAssetUrl(url: String): Boolean =
      runCatching {
        val uri = URI(url)
        uri.scheme == "https" &&
          uri.host.equals("github.com", ignoreCase = true) &&
          uri.userInfo == null &&
          uri.port == -1 &&
          uri.rawQuery == null &&
          uri.rawFragment == null &&
          (uri.path.startsWith("/$OWNER/$REPOSITORY/releases/download/") ||
            uri.path.startsWith("/$OWNER/$REPOSITORY/releases/latest/download/"))
      }.getOrDefault(false)
  }
}
