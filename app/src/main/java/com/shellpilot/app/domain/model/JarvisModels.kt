package com.shellpilot.app.domain.model

enum class JarvisPermissionTier(val level: Int, val label: String, val description: String) {
  BASIC(1, "Basic", "Read workspace status, view logs, answer queries, plan tasks"),
  MID(2, "Mid", "Modify configuration, run searches, draft changes, organize notes"),
  CRITICAL(3, "Critical", "Execute terminal commands, edit source files, run builds & deployments"),
}

enum class JarvisState {
  IDLE,
  LISTENING,
  THINKING,
  SPEAKING,
  EXECUTING,
}

data class JarvisMessage(
  val id: String,
  val isUser: Boolean,
  val text: String,
  val timestampLabel: String,
  val activityLabel: String? = null,
  val permissionTierRequired: JarvisPermissionTier? = null,
  val isExecuted: Boolean = false,
)

data class JarvisConfig(
  val isEnabled: Boolean = true,
  val wakeWordEnabled: Boolean = true,
  val voiceName: String = "en-US-default",
  val autoExecuteMid: Boolean = true,
  val autoExecuteCritical: Boolean = false,
  val speechRate: Float = 1.0f,
)
