package com.shellpilot.app.data.update

import android.content.Context
import android.content.pm.PackageManager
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
      val request =
        Request.Builder()
          .url(LATEST_RELEASE_MANIFEST_URL)
          .header("Accept", "application/json")
          .header("User-Agent", "ShellPilot-Android-Updater")
          .build()
      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
          val detail =
            when (response.code) {
              403 -> "GitHub denied the release manifest request."
              404 -> "No update manifest is available for the latest release yet."
              else -> "GitHub returned HTTP ${response.code}."
            }
          throw IllegalStateException("Update check failed. $detail")
        }
        val body = response.body?.string()
          ?: throw IllegalStateException("GitHub returned an empty update manifest.")
        parseReleaseManifest(body)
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
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageArchiveInfo(
          apkFile.absolutePath,
          PackageManager.PackageInfoFlags.of(0L),
        )
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
      } ?: throw IllegalStateException("The downloaded release file is not a valid Android APK.")

    if (packageInfo.packageName != context.packageName) {
      throw IllegalStateException("The downloaded APK belongs to a different application.")
    }
    if (packageInfo.versionName?.removePrefix("v") != release.versionName) {
      throw IllegalStateException("The downloaded APK version does not match its GitHub release tag.")
    }
    if (PackageInfoCompat.getLongVersionCode(packageInfo) != release.versionCode) {
      throw IllegalStateException("The downloaded APK version code does not match its GitHub release tag.")
    }
    val installedVersionCode = installedVersionCode()
    if (PackageInfoCompat.getLongVersionCode(packageInfo) <= installedVersionCode) {
      throw IllegalStateException("This release is not newer than the installed app build.")
    }
  }

  private fun installedVersionCode(): Long {
    val packageInfo =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(
          context.packageName,
          PackageManager.PackageInfoFlags.of(0L),
        )
      } else {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0)
      }
    return PackageInfoCompat.getLongVersionCode(packageInfo)
  }

  private fun ByteArray.toHexString(): String =
    joinToString(separator = "") { byte -> "%02x".format(byte) }

  companion object {
    const val OWNER = "alexa-like"
    const val REPOSITORY = "ShellPilot"
    const val APK_ASSET_NAME = "app-debug.apk"
    const val UPDATE_CACHE_DIRECTORY = "updates"
    const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    const val AUTO_CHECK_PREFERENCES = "app_update_check"
    const val AUTO_CHECK_LAST_TIME_KEY = "last_check_time"
    private const val MAX_APK_SIZE_BYTES = 250L * 1024L * 1024L
    private const val MAX_RELEASE_NOTES_CHARS = 4_000
    private const val SHA256_REGEX = "^[a-fA-F0-9]{64}$"
    private val VERSION_REGEX = Regex("^\\d+(?:\\.\\d+){1,2}$")
    const val LATEST_RELEASE_MANIFEST_URL =
      "https://github.com/$OWNER/$REPOSITORY/releases/latest/download/app-update.json"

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
        versionCodeFor(versionName)
          ?: throw IllegalStateException("The update version is outside the supported Android version range.")
      val apkUrl = manifest.optString("apk_url")
      require(isAllowedReleaseAssetUrl(apkUrl)) {
        "The update manifest does not point to a trusted ShellPilot release APK."
      }
      val expectedApkPath =
        "/$OWNER/$REPOSITORY/releases/download/v$versionName/$APK_ASSET_NAME"
      require(URI(apkUrl).path == expectedApkPath) {
        "The update manifest APK tag does not match its version."
      }
      val apkSha256 = manifest.optString("apk_sha256")
      require(Regex(SHA256_REGEX).matches(apkSha256)) {
        "The update manifest is missing a valid APK SHA-256 checksum."
      }
      return AppUpdateRelease(
        versionName = versionName,
        versionCode = versionCode,
        releaseNotes = manifest.optString("release_notes").take(MAX_RELEASE_NOTES_CHARS),
        releaseUrl = "https://github.com/$OWNER/$REPOSITORY/releases/tag/v$versionName",
        apkUrl = apkUrl,
        apkSha256 = apkSha256,
      )
    }

    private fun isValidVersion(version: String): Boolean =
      VERSION_REGEX.matches(version) &&
        version.split('.').all { it.toLongOrNull() != null }

    private fun isAllowedReleaseAssetUrl(url: String): Boolean =
      runCatching {
        val uri = URI(url)
        uri.scheme == "https" &&
          uri.host.equals("github.com", ignoreCase = true) &&
          uri.path.startsWith("/$OWNER/$REPOSITORY/releases/download/")
      }.getOrDefault(false)
  }
}
