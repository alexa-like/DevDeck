package com.shellpilot.app.domain.model

enum class CliInstallStatus(val label: String) {
  UNKNOWN("Checking"),
  PROOT_NOT_READY("PRoot Required"),
  MISSING("Not Installed"),
  INSTALLED("Installed"),
  ERROR("Check Failed"),
}

enum class CliAuthStatus(val label: String) {
  UNKNOWN("Unknown"),
  SIGNED_OUT("Signed Out"),
  SIGNED_IN("Signed In"),
  ERROR("Auth Error"),
}

enum class CliErrorKind {
  NONE,
  PROOT_NOT_READY,
  MISSING_BINARY,
  NOT_AUTHENTICATED,
  RATE_LIMITED,
  TIMED_OUT,
  PROCESS_FAILED,
}

data class CliProviderDefinition(
  val cliId: String,
  val providerId: String,
  val slug: String,
  val displayName: String,
  val binaryName: String,
  val configEnvVar: String,
  val authStoreHint: String,
  val installHint: String,
  val npmPackageName: String = "",
  val defaultTimeoutSeconds: Int = 120,
)

object CliProviderCatalog {
  val OPENCODE =
    CliProviderDefinition(
      cliId = "opencode",
      providerId = "cli-opencode",
      slug = "opencode-cli",
      displayName = "OpenCode CLI",
      binaryName = "opencode",
      configEnvVar = "OPENCODE_CONFIG_CONTENT",
      authStoreHint = "~/.local/share/opencode/auth.json",
      installHint = "npm install -g opencode-ai",
      npmPackageName = "opencode-ai",
      defaultTimeoutSeconds = 120,
    )

  val KILO =
    CliProviderDefinition(
      cliId = "kilo",
      providerId = "cli-kilo",
      slug = "kilo-cli",
      displayName = "Kilo Code CLI",
      binaryName = "kilo",
      configEnvVar = "KILO_CONFIG_CONTENT",
      authStoreHint = "~/.local/share/kilo/auth.json",
      installHint = "npm install -g @kilocode/cli",
      npmPackageName = "@kilocode/cli",
      defaultTimeoutSeconds = 120,
    )

  val CLAUDE =
    CliProviderDefinition(
      cliId = "claude",
      providerId = "cli-claude",
      slug = "claude-code-cli",
      displayName = "Claude Code CLI",
      binaryName = "claude",
      configEnvVar = "CLAUDE_CONFIG_CONTENT",
      authStoreHint = "~/.claude/config.json",
      installHint = "npm install -g @anthropic-ai/claude-code",
      npmPackageName = "@anthropic-ai/claude-code",
      defaultTimeoutSeconds = 120,
    )

  val ANTIGRAVITY =
    CliProviderDefinition(
      cliId = "antigravity",
      providerId = "cli-antigravity",
      slug = "antigravity-cli",
      displayName = "Google Antigravity CLI",
      binaryName = "agy",
      configEnvVar = "ANTIGRAVITY_CONFIG_CONTENT",
      authStoreHint = "~/.config/antigravity/auth.json",
      installHint = "npm install -g @google/antigravity-cli",
      npmPackageName = "@google/antigravity-cli",
      defaultTimeoutSeconds = 120,
    )

  val CODEX =
    CliProviderDefinition(
      cliId = "codex",
      providerId = "cli-codex",
      slug = "codex-cli",
      displayName = "OpenAI Codex CLI",
      binaryName = "codex",
      configEnvVar = "CODEX_CONFIG_CONTENT",
      authStoreHint = "~/.codex/auth.json",
      installHint = "npm install -g @openai/codex",
      npmPackageName = "@openai/codex",
      defaultTimeoutSeconds = 120,
    )

  val DEEPSEEK =
    CliProviderDefinition(
      cliId = "deepseek",
      providerId = "cli-deepseek",
      slug = "deepseek-cli",
      displayName = "DeepSeek CLI",
      binaryName = "deepseek",
      configEnvVar = "DEEPSEEK_CONFIG_CONTENT",
      authStoreHint = "~/.deepseek/config.json",
      installHint = "npm install -g deepseek-cli",
      npmPackageName = "deepseek-cli",
      defaultTimeoutSeconds = 120,
    )

  val AIDER =
    CliProviderDefinition(
      cliId = "aider",
      providerId = "cli-aider",
      slug = "aider-cli",
      displayName = "Aider CLI",
      binaryName = "aider",
      configEnvVar = "AIDER_CONFIG_CONTENT",
      authStoreHint = "~/.aider.conf.yml",
      installHint = "pip install -U aider-chat",
      npmPackageName = "",
      defaultTimeoutSeconds = 180,
    )

  val DEFAULT_DEFINITIONS: List<CliProviderDefinition> =
    listOf(OPENCODE, KILO, CLAUDE, ANTIGRAVITY, CODEX, DEEPSEEK, AIDER)
}

data class CliProviderConfig(
  val cliId: String,
  val defaultModel: String = "",
  val binaryPathOverride: String = "",
  val extraArgs: String = "",
  val timeoutSeconds: Int = 120,
) {
  val sanitizedTimeoutSeconds: Int
    get() = timeoutSeconds.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)

  companion object {
    const val MIN_TIMEOUT_SECONDS = 15
    const val MAX_TIMEOUT_SECONDS = 600
  }
}

data class CliPackageDownloadProgress(
  val packageName: String,
  val downloadedBytes: Long,
  val totalBytes: Long?,
)

data class CliProviderRuntimeState(
  val definition: CliProviderDefinition,
  val config: CliProviderConfig =
    CliProviderConfig(
      cliId = definition.cliId,
      timeoutSeconds = definition.defaultTimeoutSeconds,
    ),
  val installStatus: CliInstallStatus = CliInstallStatus.UNKNOWN,
  val authStatus: CliAuthStatus = CliAuthStatus.UNKNOWN,
  val resolvedBinaryPath: String? = null,
  val version: String? = null,
  val authAccounts: List<String> = emptyList(),
  val authDetail: String? = null,
  val discoveredModels: List<ProviderModelInfo> = emptyList(),
  val isChecking: Boolean = false,
  val isInstalling: Boolean = false,
  val installLogLines: List<String> = emptyList(),
  val isCheckingInstallSize: Boolean = false,
  val installDownloadEstimateBytes: Long? = null,
  val installDownloadEstimateIsComplete: Boolean = false,
  val installDownloadEstimateError: String? = null,
  val installDownloadProgress: CliPackageDownloadProgress? = null,
  val isLoggingIn: Boolean = false,
  val isTestingPrompt: Boolean = false,
  val lastTestSummary: String? = null,
  val lastTestSuccess: Boolean? = null,
  val lastError: String? = null,
  val lastErrorKind: CliErrorKind = CliErrorKind.NONE,
  val lastCheckedAtMs: Long? = null,
) {
  val isReady: Boolean
    get() =
      installStatus == CliInstallStatus.INSTALLED &&
        !resolvedBinaryPath.isNullOrBlank()
}

data class CliAuthSessionState(
  val cliId: String,
  val displayName: String,
  val isActive: Boolean = false,
  val outputLines: List<String> = emptyList(),
  val detectedUrl: String? = null,
  val detectedCode: String? = null,
  val needsTextInput: Boolean = false,
  val statusMessage: String = "Starting interactive CLI sign-in...",
)
