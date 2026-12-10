package com.shellpilot.app.domain.model

import java.util.Locale
import java.util.UUID

enum class JarvisPermissionTier(
  val level: Int,
  val label: String,
  val description: String,
) {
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

enum class JarvisInputSource {
  TEXT,
  VOICE,
  WAKE_WORD,
}

data class JarvisRequest(
  val id: String = UUID.randomUUID().toString(),
  val query: String,
  val source: JarvisInputSource = JarvisInputSource.TEXT,
  val timestampMs: Long = System.currentTimeMillis(),
)

data class JarvisResponse(
  val requestId: String,
  val text: String,
  val permissionTier: JarvisPermissionTier,
  val executedAutomatically: Boolean,
  val requiresConfirmation: Boolean = false,
  val plannedToolCalls: List<AgentToolCall> = emptyList(),
  val activityLabel: String = "",
)

data class JarvisPermissionGateResult(
  val tier: JarvisPermissionTier,
  val isAutoApproved: Boolean,
  val reason: String,
)

data class JarvisMessage(
  val id: String,
  val isUser: Boolean,
  val text: String,
  val timestampLabel: String,
  val activityLabel: String? = null,
  val permissionTierRequired: JarvisPermissionTier? = null,
  val isExecuted: Boolean = false,
  val requiresApproval: Boolean = false,
  val approvalResolved: Boolean = false,
  val plannedToolCalls: List<AgentToolCall> = emptyList(),
  val inputSource: JarvisInputSource = JarvisInputSource.TEXT,
)

data class JarvisConfig(
  val isEnabled: Boolean = true,
  val wakeWordEnabled: Boolean = true,
  val wakeWordPhrase: String = "hey jarvis",
  val voiceOutputEnabled: Boolean = true,
  val voiceName: String = "en-US-default",
  val autoExecuteMid: Boolean = true,
  val autoExecuteCritical: Boolean = false,
  val speechRate: Float = 1.0f,
  val modelSelectionSerialized: String = "global_auto",
  val backgroundListeningEnabled: Boolean = false,
  val systemOverlayEnabled: Boolean = true,
  val backgroundAgentExecutionEnabled: Boolean = true,
  val hudXFraction: Float = 0.94f,
  val hudYFraction: Float = 0.16f,
) {
  fun resolveModelSelection(providers: List<SavedProviderConfig>): ChatModelSelection =
    ChatModelSelection.deserialize(modelSelectionSerialized, providers)
}

object JarvisPermissionGate {
  fun classifyQuery(query: String): JarvisPermissionTier {
    val q = query.lowercase(Locale.US)
    return when {
      q.contains("build") ||
        q.contains("deploy") ||
        q.contains("execute") ||
        q.contains("terminal") ||
        q.contains("delete") ||
        q.contains("push") ||
        q.contains("commit") ||
        q.contains("write file") ||
        q.contains("edit file") ||
        q.contains("run command") -> JarvisPermissionTier.CRITICAL
      q.contains("config") ||
        q.contains("search") ||
        q.contains("plan") ||
        q.contains("change") ||
        q.contains("save") ||
        q.contains("note") ||
        q.contains("navigate") ||
        q.contains("screenshot") -> JarvisPermissionTier.MID
      else -> JarvisPermissionTier.BASIC
    }
  }

  fun classifyToolCall(toolCall: AgentToolCall): JarvisPermissionTier =
    when (toolCall) {
      is AgentToolCall.ReadFile,
      is AgentToolCall.ListDir,
      is AgentToolCall.SearchFiles,
      is AgentToolCall.WebSearch,
      is AgentToolCall.QueryMarketSnapshot -> JarvisPermissionTier.BASIC

      is AgentToolCall.CreateDir -> JarvisPermissionTier.MID

      is AgentToolCall.WriteFile,
      is AgentToolCall.PatchFile,
      is AgentToolCall.DeleteFile,
      is AgentToolCall.RunCommand -> JarvisPermissionTier.CRITICAL

      is AgentToolCall.GitSync ->
        when (toolCall.action) {
          GitSyncAction.STATUS -> JarvisPermissionTier.BASIC
          GitSyncAction.PULL -> JarvisPermissionTier.MID
          GitSyncAction.COMMIT, GitSyncAction.PUSH -> JarvisPermissionTier.CRITICAL
        }

      is AgentToolCall.Extension ->
        when (toolCall.riskLevel) {
          ToolRiskLevel.READ_ONLY -> JarvisPermissionTier.BASIC
          ToolRiskLevel.MUTATING -> JarvisPermissionTier.MID
          ToolRiskLevel.DESTRUCTIVE -> JarvisPermissionTier.CRITICAL
        }
    }

  fun evaluate(
    tier: JarvisPermissionTier,
    config: JarvisConfig,
  ): JarvisPermissionGateResult =
    when (tier) {
      JarvisPermissionTier.BASIC ->
        JarvisPermissionGateResult(
          tier = tier,
          isAutoApproved = true,
          reason = "Basic tier is always pre-approved",
        )
      JarvisPermissionTier.MID ->
        JarvisPermissionGateResult(
          tier = tier,
          isAutoApproved = config.autoExecuteMid,
          reason =
            if (config.autoExecuteMid) "Mid tier pre-approved by operator"
            else "Mid tier requires operator confirmation",
        )
      JarvisPermissionTier.CRITICAL ->
        JarvisPermissionGateResult(
          tier = tier,
          isAutoApproved = config.autoExecuteCritical,
          reason =
            if (config.autoExecuteCritical) "Critical tier pre-approved by operator"
            else "Critical tier requires operator confirmation",
        )
    }

  fun evaluateTurn(
    query: String,
    toolCalls: List<AgentToolCall>,
    config: JarvisConfig,
  ): JarvisPermissionGateResult {
    val queryTier = classifyQuery(query)
    val highestToolTier = toolCalls.maxOfOrNull(::classifyToolCall)
    val effectiveTier =
      if (highestToolTier != null && highestToolTier.level > queryTier.level) {
        highestToolTier
      } else {
        queryTier
      }
    return evaluate(effectiveTier, config)
  }
}
