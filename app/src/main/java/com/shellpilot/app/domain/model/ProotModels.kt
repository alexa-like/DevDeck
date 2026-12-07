package com.shellpilot.app.domain.model

enum class ProotProvisionStage(val label: String) {
  IDLE("Idle"),
  CHECKING_BINARIES("Checking Native Binaries"),
  DOWNLOADING_ROOTFS("Downloading Ubuntu 24.04 ARM64 Rootfs"),
  EXTRACTING_ROOTFS("Extracting Ubuntu Rootfs"),
  INSTALLING_APT_TOOLS("Installing Dev Tools (apt-get)"),
  INSTALLING_AI_CLIS("Installing AI Coding CLIs (npm)"),
  READY("Ubuntu & AI CLIs Ready"),
  ERROR("Provisioning Error"),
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
  val isCliProvisioned: Boolean = false,
  val rootfsSizeMb: Long = 0L,
  val supportedAbis: String = "arm64-v8a",
) {
  val areNativeBinariesPresent: Boolean
    get() = hasProotBinary && hasProotLoaderBinary
}

data class ProotSetupProgress(
  val stage: ProotProvisionStage = ProotProvisionStage.IDLE,
  val progressFraction: Float = 0f,
  val statusMessage: String = "Tap Install to download Ubuntu 24.04 ARM64 rootfs and AI CLIs.",
  val logLines: List<String> = emptyList(),
  val errorMessage: String? = null,
  val isRunning: Boolean = false,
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
      "uname -a && node -v && python3 --version && claude --version"
  }
}
