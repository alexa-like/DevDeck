package com.shellpilot.app.domain.model

enum class ProjectRuntimeKind(
  val displayName: String,
  val badgeLabel: String,
) {
  REACT_VITE("React / Vite", "REACT · VITE"),
  NEXT_JS("Next.js App", "NEXT.JS"),
  STATIC_WEB("Static Web", "HTML · CSS · JS"),
  NODE_API("Node.js API", "NODE · API"),
  PYTHON_WEB("Python Web Server", "PYTHON · WEB"),
  PYTHON_SCRIPT("Python Script", "PYTHON · CLI"),
  RUST_CLI("Rust Service / CLI", "RUST · CARGO"),
  GO_SERVICE("Go Service", "GO · SERVER"),
  UNKNOWN("Workspace Project", "PROJECT"),
}

enum class PreviewOutputMode {
  WEB_URL,
  CLI_STREAM,
}

enum class PreviewViewportMode(val label: String) {
  MOBILE("Mobile"),
  DESKTOP("Desktop"),
}

enum class LivePreviewStatus {
  IDLE,
  DETECTING,
  INSTALLING,
  STARTING,
  RUNNING,
  PAUSED_IDLE,
  ERROR,
}

enum class PreviewLogLevel {
  INFO,
  STDOUT,
  STDERR,
  HOT_RELOAD,
}

data class DetectedProjectSpec(
  val runtimeKind: ProjectRuntimeKind,
  val outputMode: PreviewOutputMode,
  val installCommand: String? = null,
  val startCommand: String,
  val defaultPort: Int,
  val entryFile: String,
  val detectedRoutes: List<String> = listOf("/"),
  val frameworkSummary: String = runtimeKind.displayName,
)

data class PreviewLogEntry(
  val id: String,
  val timestampLabel: String,
  val level: PreviewLogLevel,
  val message: String,
)

data class LivePreviewState(
  val status: LivePreviewStatus = LivePreviewStatus.IDLE,
  val projectId: String? = null,
  val projectName: String = "",
  val detectedSpec: DetectedProjectSpec? = null,
  val basePreviewUrl: String = "",
  val currentRoute: String = "/",
  val port: Int = 0,
  val sandboxProviderId: String = "docker_local",
  val sandboxProviderName: String = "Ubuntu on device (PRoot)",
  val isRemoteForwarded: Boolean = false,
  val viewportMode: PreviewViewportMode = PreviewViewportMode.MOBILE,
  val reloadToken: Long = 0L,
  val consoleLogs: List<PreviewLogEntry> = emptyList(),
  val cliOutputLines: List<String> = emptyList(),
  val lastError: String? = null,
  val statusDetail: String = "",
  val lastActivityMs: Long = 0L,
) {
  val isReadyOrRunning: Boolean
    get() = status == LivePreviewStatus.RUNNING

  val isTriggerVisible: Boolean
    get() =
      status == LivePreviewStatus.DETECTING ||
        status == LivePreviewStatus.INSTALLING ||
        status == LivePreviewStatus.STARTING ||
        status == LivePreviewStatus.RUNNING ||
        status == LivePreviewStatus.PAUSED_IDLE ||
        status == LivePreviewStatus.ERROR

  val fullPreviewUrl: String
    get() {
      val base = basePreviewUrl.trim().trimEnd('/')
      if (base.isEmpty()) return ""
      val normalizedRoute =
        when {
          currentRoute.isBlank() -> "/"
          currentRoute.startsWith("/") -> currentRoute
          else -> "/$currentRoute"
        }
      return "$base$normalizedRoute"
    }

  val errorCount: Int
    get() = consoleLogs.count { it.level == PreviewLogLevel.STDERR }
}
