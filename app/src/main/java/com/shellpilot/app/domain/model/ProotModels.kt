package com.shellpilot.app.domain.model

enum class ProotProvisionStage(val label: String) {
  IDLE("Idle"),
  CHECKING_BINARIES("Checking Native Binaries"),
  DOWNLOADING_ROOTFS("Downloading Ubuntu 24.04 ARM64 Rootfs"),
  EXTRACTING_ROOTFS("Extracting Ubuntu Rootfs"),
  UPDATING_PACKAGE_LISTS("Preparing Package List"),
  PLANNING_PACKAGE_DOWNLOAD("Calculating Download Size"),
  DOWNLOADING_PACKAGES("Downloading Packages"),
  CONFIGURING_PACKAGES("Setting Up Packages"),
  VERIFYING_PACKAGES("Verifying Packages"),
  CHECKING_PACKAGE_UPDATES("Checking Ubuntu Updates"),
  UPDATING_PACKAGES("Updating Ubuntu Packages"),
  PAUSED("Paused"),
  INSTALLING_APT_TOOLS("Installing Dev Tools (apt-get)"),
  READY("Ubuntu Ready"),
  ERROR("Provisioning Error"),
}

enum class ProotSetupTarget {
  NONE,
  UBUNTU,
  PACKAGES,
  UPDATES,
}

data class ProotEnvironmentSnapshot(
  val hasProotBinary: Boolean = false,
  val hasProotLoaderBinary: Boolean = false,
  val prootBinaryPath: String = "",
  val prootLoaderPath: String = "",
  val prootTmpDirPath: String = "",
  val rootfsDirPath: String = "",
  val projectsDirPath: String = "/root/projects",
  val isRootfsReady: Boolean = false,
  val areDevPackagesReady: Boolean = false,
  val hasGit: Boolean = false,
  val hasCurl: Boolean = false,
  val hasPython3: Boolean = false,
  val hasNode: Boolean = false,
  val hasNpm: Boolean = false,
  val hasBuildTools: Boolean = false,
  val rootfsSizeMb: Long = 0L,
  val supportedAbis: String = "arm64-v8a",
) {
  val areNativeBinariesPresent: Boolean
    get() = hasProotBinary && hasProotLoaderBinary
}

data class ProotSetupProgress(
  val stage: ProotProvisionStage = ProotProvisionStage.IDLE,
  val activeTarget: ProotSetupTarget = ProotSetupTarget.NONE,
  val progressFraction: Float = 0f,
  val statusMessage: String = "Tap Install to download Ubuntu 24.04 ARM64.",
  val logLines: List<String> = emptyList(),
  val errorMessage: String? = null,
  val isRunning: Boolean = false,
  val isPaused: Boolean = false,
  val pauseRequested: Boolean = false,
  val packageDownloadBytes: Long? = null,
  val packageDownloadedBytes: Long = 0L,
  val packageArchiveCount: Int? = null,
)

data class ProotPackageUpdateCheck(
  val packages: List<String> = emptyList(),
  val downloadBytes: Long? = null,
  val archiveCount: Int? = null,
)

data class ProotPackageUpdateState(
  val isChecking: Boolean = false,
  val isUpdating: Boolean = false,
  val packages: List<String> = emptyList(),
  val downloadBytes: Long? = null,
  val archiveCount: Int? = null,
  val checkedAtMs: Long? = null,
  val errorMessage: String? = null,
)

data class ProotDiagnosticReport(
  val isRunning: Boolean = false,
  val command: String = DEFAULT_DIAGNOSTIC_COMMAND,
  val exitCode: Int? = null,
  val stdout: String = "",
  val stderr: String = "",
  val durationMs: Long? = null,
  val checkedAtMs: Long? = null,
) {
  companion object {
    const val DEFAULT_DIAGNOSTIC_COMMAND =
      "uname -a && node -v && npm -v && python3 --version && git --version"
  }
}
