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
      get() = buildString {
        append("{ \"tool\": \"read_file\", \"args\": { \"path\": \"$path\"")
        if (startLine != null) append(", \"start_line\": $startLine")
        if (endLine != null) append(", \"end_line\": $endLine")
        append(" } }")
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
        "{ \"tool\": \"write_file\", \"args\": { \"path\": \"$path\", \"bytes\": ${proposedContent.length}, \"diff_lines\": ${diffPreview.size} } }"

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
      get() = "{ \"tool\": \"delete_file\", \"args\": { \"path\": \"$path\", \"recursive\": false } }"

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
      get() = "{ \"tool\": \"create_dir\", \"args\": { \"path\": \"$path\" } }"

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
      get() = "{ \"tool\": \"list_dir\", \"args\": { \"path\": \"$path\", \"depth\": $depth } }"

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
        """{"tool":"search_files","args":{"query":"${escapeJsonString(query)}","path":"${escapeJsonString(path)}","limit":$limit}}"""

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
      get() = """{"tool":"web_search","args":{"query":"${escapeJsonString(query)}","limit":$limit}}"""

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
  ) : AgentToolCall {
    override val requiresHitlApproval: Boolean = riskLevel != ToolRiskLevel.READ_ONLY
    override val schemaPayloadJson: String
      get() =
        runCatching {
          JSONObject()
            .put("tool", toolName)
            .put("args", JSONObject(argumentsJson))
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
        "{ \"tool\": \"query_market_snapshot\", \"args\": { \"symbols\": [${symbols.joinToString { "\"$it\"" }}] } }"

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
        "{ \"tool\": \"run_command\", \"args\": { \"cmd\": \"$command\", \"cwd\": \"$workingDir\" } }"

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
        "{ \"tool\": \"git_sync\", \"args\": { \"action\": \"${action.name.lowercase()}\", \"repo\": \"$repoFullName\", \"branch\": \"$branch\", \"files\": ${changedFiles.size} } }"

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

private fun escapeJsonString(value: String): String =
  buildString(value.length + 8) {
    value.forEach { ch ->
      when (ch) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
      }
    }
  }

