package com.shellpilot.app.domain.model

data class AppUpdateRelease(
  val versionName: String,
  val versionCode: Long,
  val releaseNotes: String,
  val releaseUrl: String,
  val apkUrl: String,
  val apkSha256: String?,
  val buildNumber: Long? = null,
  val sourceCommit: String? = null,
  val signingCertSha256: String? = null,
)

data class AppUpdateState(
  val currentVersionName: String = "1.0",
  val currentVersionCode: Long = 1L,
  val latestRelease: AppUpdateRelease? = null,
  val isUpdateAvailable: Boolean = false,
  val isChecking: Boolean = false,
  val isDownloading: Boolean = false,
  val downloadProgress: Float = 0f,
  val downloadedApkPath: String? = null,
  val message: String? = null,
)
