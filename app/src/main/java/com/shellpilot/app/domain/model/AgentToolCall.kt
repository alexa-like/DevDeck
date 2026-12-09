package com.shellpilot.app.domain.model

import org.json.JSONObject

enum class ApprovalStatus {
  AUTO_PERMITTED,
  PENDING_APPROVAL,
  APPROVED,
  REJECTED,
}

enum class ToolRiskLevel {
  READ_ONLY,
  MUTATING,
  DESTRUCTIVE,
}

data class ToolExecutionResult(
  val toolCallId: String,
  val toolName: String,
  val success: Boolean,
  val jsonPayload: String,
  val summary: String,
  val exitCode: Int? = null,
  val durationMs: Long? = null,
  val imageBase64: String? = null,
  val imageMimeType: String? = null,
)

data class ApprovalRequest(
  val id: String,
  val toolCallId: String,
  val toolName: String,
  val riskLevel: ToolRiskLevel,
  val target: String,
  val summary: String,
  val diffPreview: String? = null,
  val createdAtMs: Long = System.currentTimeMillis(),
)

/**
 * Strict JSON-schema function call contracts enforced for all agent actions.
 * Mutating and destructive actions require mandatory Human-in-the-Loop (HITL) approval.
 */
sealed interface AgentToolCall {
  val id: String
  val toolName: String
  val riskLevel: ToolRiskLevel
  val requiresHitlApproval: Boolean
  val approvalStatus: ApprovalStatus
  val schemaPayloadJson: String

  fun withApprovalStatus(status: ApprovalStatus): AgentToolCall

  data class ReadFile(
    override val id: String,
    val path: String,
    val startLine: Int? = null,
    val endLine: Int? = null,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.AUTO_PERMITTED,
  ) : AgentToolCall {
    override val toolName: String = "read_file"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.READ_ONLY
    override val requiresHitlApproval: Boolean = false
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("read_file") {
          put("path", path)
          if (startLine != null) put("start_line", startLine)
          if (endLine != null) put("end_line", endLine)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class WriteFile(
    override val id: String,
    val path: String,
    val originalContent: String,
    val proposedContent: String,
    val diffPreview: List<DiffLine>,
    val summary: String,
    val editedByUser: Boolean = false,
    val rejectionFeedback: String? = null,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.PENDING_APPROVAL,
  ) : AgentToolCall {
    override val toolName: String = "write_file"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.MUTATING
    override val requiresHitlApproval: Boolean = true
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("write_file") {
          put("path", path)
          put("bytes", proposedContent.length)
          put("diff_lines", diffPreview.size)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class PatchFile(
    override val id: String,
    val path: String,
    val searchBlock: String,
    val replaceBlock: String,
    val originalContent: String = "",
    val proposedContent: String = "",
    val diffPreview: List<DiffLine> = emptyList(),
    val summary: String = "",
    val editedByUser: Boolean = false,
    val rejectionFeedback: String? = null,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.PENDING_APPROVAL,
  ) : AgentToolCall {
    override val toolName: String = "patch_file"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.MUTATING
    override val requiresHitlApproval: Boolean = true
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("patch_file") {
          put("path", path)
          put("search_bytes", searchBlock.length)
          put("replace_bytes", replaceBlock.length)
          if (summary.isNotBlank()) put("summary", summary)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class DeleteFile(
    override val id: String,
    val path: String,
    val reason: String,
    val diffPreview: List<DiffLine> = emptyList(),
    val originalContent: String = "",
    val rejectionFeedback: String? = null,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.PENDING_APPROVAL,
  ) : AgentToolCall {
    override val toolName: String = "delete_file"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.DESTRUCTIVE
    override val requiresHitlApproval: Boolean = true
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("delete_file") {
          put("path", path)
          put("recursive", false)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class CreateDir(
    override val id: String,
    val path: String,
    val reason: String,
    val rejectionFeedback: String? = null,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.PENDING_APPROVAL,
  ) : AgentToolCall {
    override val toolName: String = "create_dir"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.MUTATING
    override val requiresHitlApproval: Boolean = true
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("create_dir") {
          put("path", path)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class ListDir(
    override val id: String,
    val path: String,
    val depth: Int = 2,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.AUTO_PERMITTED,
  ) : AgentToolCall {
    override val toolName: String = "list_dir"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.READ_ONLY
    override val requiresHitlApproval: Boolean = false
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("list_dir") {
          put("path", path)
          put("depth", depth)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class SearchFiles(
    override val id: String,
    val query: String,
    val path: String = ".",
    val limit: Int = 10,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.AUTO_PERMITTED,
  ) : AgentToolCall {
    override val toolName: String = "search_files"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.READ_ONLY
    override val requiresHitlApproval: Boolean = false
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("search_files") {
          put("query", query)
          put("path", path)
          put("limit", limit)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class WebSearch(
    override val id: String,
    val query: String,
    val limit: Int = 5,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.AUTO_PERMITTED,
  ) : AgentToolCall {
    override val toolName: String = "web_search"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.READ_ONLY
    override val requiresHitlApproval: Boolean = false
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("web_search") {
          put("query", query)
          put("limit", limit)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class Extension(
    override val id: String,
    override val toolName: String,
    val argumentsJson: String,
    override val riskLevel: ToolRiskLevel,
    override val approvalStatus: ApprovalStatus =
      if (riskLevel == ToolRiskLevel.READ_ONLY) ApprovalStatus.AUTO_PERMITTED
      else ApprovalStatus.PENDING_APPROVAL,
    val connectorId: String? = null,
    val connectorName: String? = null,
    val connectorType: ConnectorType? = null,
    val connectorPermissions: List<ConnectorPermission> = emptyList(),
  ) : AgentToolCall {
    override val requiresHitlApproval: Boolean =
      riskLevel != ToolRiskLevel.READ_ONLY ||
        (connectorId != null &&
          connectorType in setOf(ConnectorType.MCP_SERVER, ConnectorType.PLUGIN))
    override val schemaPayloadJson: String
      get() =
        runCatching {
          JSONObject()
            .put("tool", toolName)
            .put("args", JSONObject(argumentsJson))
            .apply {
              if (!connectorId.isNullOrBlank()) put("connectorId", connectorId)
            }
            .toString()
        }.getOrElse {
          JSONObject().put("tool", toolName).put("args", JSONObject()).toString()
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class QueryMarketSnapshot(
    override val id: String,
    val symbols: List<String> = listOf("BTC-USD", "ETH-USD", "SOL-USD"),
    override val approvalStatus: ApprovalStatus = ApprovalStatus.AUTO_PERMITTED,
  ) : AgentToolCall {
    override val toolName: String = "query_market_snapshot"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.READ_ONLY
    override val requiresHitlApproval: Boolean = false
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("query_market_snapshot") {
          put("symbols_csv", symbols.joinToString(","))
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class RunCommand(
    override val id: String,
    val command: String,
    val workingDir: String,
    val sandboxTarget: String = "wss://sandbox.shellpilot.internal/v1/exec",
    val rejectionFeedback: String? = null,
    override val approvalStatus: ApprovalStatus = ApprovalStatus.PENDING_APPROVAL,
  ) : AgentToolCall {
    override val toolName: String = "run_command"
    override val riskLevel: ToolRiskLevel = ToolRiskLevel.DESTRUCTIVE
    override val requiresHitlApproval: Boolean = true
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("run_command") {
          put("command", command)
          put("working_dir", workingDir)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }

  data class GitSync(
    override val id: String,
    val action: GitSyncAction,
    val repoFullName: String,
    val branch: String = "main",
    val commitMessage: String = "",
    val changedFiles: List<String> = emptyList(),
    val diffSummary: String = "",
    val rejectionFeedback: String? = null,
    override val approvalStatus: ApprovalStatus =
      if (action == GitSyncAction.STATUS) ApprovalStatus.AUTO_PERMITTED
      else ApprovalStatus.PENDING_APPROVAL,
  ) : AgentToolCall {
    override val toolName: String = "git_sync"
    override val riskLevel: ToolRiskLevel =
      when (action) {
        GitSyncAction.STATUS -> ToolRiskLevel.READ_ONLY
        GitSyncAction.PULL -> ToolRiskLevel.MUTATING
        GitSyncAction.COMMIT, GitSyncAction.PUSH -> ToolRiskLevel.DESTRUCTIVE
      }
    override val requiresHitlApproval: Boolean = action != GitSyncAction.STATUS
    override val schemaPayloadJson: String
      get() =
        toolSchemaPayload("git_sync") {
          put("action", action.name.lowercase())
          put("repo", repoFullName)
          put("branch", branch)
          put("files", changedFiles.size)
        }

    override fun withApprovalStatus(status: ApprovalStatus): AgentToolCall =
      copy(approvalStatus = status)
  }
}

enum class GitSyncAction {
  STATUS,
  PULL,
  COMMIT,
  PUSH,
}

enum class DiffLineType {
  CONTEXT,
  ADDED,
  REMOVED,
}

data class DiffLine(
  val lineNumber: String,
  val type: DiffLineType,
  val content: String,
)

private inline fun toolSchemaPayload(
  toolName: String,
  argsBuilder: JSONObject.() -> Unit,
): String =
  JSONObject()
    .put("tool", toolName)
    .put("args", JSONObject().apply(argsBuilder))
    .toString()

