package com.shellpilot.app.data.local.db

import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ToolExecutionResult
import org.json.JSONArray
import org.json.JSONObject

internal object MessageSerialization {

  fun ProjectEntity.toDomain(): ProjectContext =
    ProjectContext(
      id = id,
      name = name,
      branch = branch,
      sandboxImage = sandboxImage,
      remotePath = remotePath,
      boundRepoFullName = boundRepoFullName,
    )

  fun toEntity(
    projectId: String,
    index: Int,
    message: AgentMessage,
  ): ChatMessageEntity =
    ChatMessageEntity(
      id = "${projectId}__${message.id}",
      projectId = projectId,
      sequenceOrder = index.toLong(),
      isAgent = message.isAgent,
      timestampLabel = message.timestamp,
      body = message.body,
      toolCallsJson = serializeToolCalls(message.toolCalls),
      toolResultsJson =
        serializeToolResults(
          results = message.toolResults,
          reasoning = message.reasoning,
          totalTokens = message.totalTokens,
          contextPercent = message.contextPercent,
          latencyMs = message.latencyMs,
        ),
    )

  fun ChatMessageEntity.toDomain(): AgentMessage {
    val meta = deserializeMessageMeta(toolResultsJson)
    return AgentMessage(
      id = id.removePrefix("${projectId}__"),
      isAgent = isAgent,
      timestamp = timestampLabel,
      body = body,
      toolCalls = deserializeToolCalls(toolCallsJson),
      toolResults = deserializeToolResults(toolResultsJson),
      reasoning = meta.reasoning,
      totalTokens = meta.totalTokens,
      contextPercent = meta.contextPercent,
      latencyMs = meta.latencyMs,
    )
  }

  fun serializeToolCalls(calls: List<AgentToolCall>): String {
    if (calls.isEmpty()) return "[]"
    val array = JSONArray()
    for (call in calls) {
      val obj =
        JSONObject().apply {
          put("id", call.id)
          put("toolName", call.toolName)
          put("approvalStatus", call.approvalStatus.name)
          when (call) {
            is AgentToolCall.ReadFile -> {
              put("path", call.path)
              if (call.startLine != null) put("startLine", call.startLine)
              if (call.endLine != null) put("endLine", call.endLine)
            }
            is AgentToolCall.WriteFile -> {
              put("path", call.path)
              put("originalContent", call.originalContent)
              put("proposedContent", call.proposedContent)
              put("summary", call.summary)
              put("editedByUser", call.editedByUser)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
            is AgentToolCall.DeleteFile -> {
              put("path", call.path)
              put("reason", call.reason)
              if (call.originalContent.isNotEmpty()) put("originalContent", call.originalContent)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
            is AgentToolCall.CreateDir -> {
              put("path", call.path)
              put("reason", call.reason)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
            is AgentToolCall.ListDir -> {
              put("path", call.path)
              put("depth", call.depth)
            }
            is AgentToolCall.QueryMarketSnapshot -> {
              put("symbols", JSONArray(call.symbols))
            }
            is AgentToolCall.RunCommand -> {
              put("command", call.command)
              put("workingDir", call.workingDir)
              put("sandboxTarget", call.sandboxTarget)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
            is AgentToolCall.GitSync -> {
              put("action", call.action.name)
              put("repoFullName", call.repoFullName)
              put("branch", call.branch)
              put("commitMessage", call.commitMessage)
              put("changedFiles", JSONArray(call.changedFiles))
              put("diffSummary", call.diffSummary)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
          }
        }
      array.put(obj)
    }
    return array.toString()
  }

  fun deserializeToolCalls(rawJson: String): List<AgentToolCall> {
    if (rawJson.isBlank() || rawJson == "[]") return emptyList()
    return runCatching {
      val array = JSONArray(rawJson)
      buildList(array.length()) {
        for (i in 0 until array.length()) {
          val obj = array.getJSONObject(i)
          val id = obj.optString("id", "tc-restored-$i")
          val status =
            ApprovalStatus.entries.firstOrNull {
              it.name == obj.optString("approvalStatus")
            } ?: ApprovalStatus.PENDING_APPROVAL

          when (obj.optString("toolName")) {
            "read_file" ->
              add(
                AgentToolCall.ReadFile(
                  id = id,
                  path = obj.optString("path"),
                  startLine = if (obj.has("startLine")) obj.optInt("startLine") else null,
                  endLine = if (obj.has("endLine")) obj.optInt("endLine") else null,
                  approvalStatus = status,
                )
              )

            "write_file" -> {
              val path = obj.optString("path")
              val original = obj.optString("originalContent")
              val proposed = obj.optString("proposedContent")
              add(
                AgentToolCall.WriteFile(
                  id = id,
                  path = path,
                  originalContent = original,
                  proposedContent = proposed,
                  diffPreview = emptyList(),
                  summary = obj.optString("summary"),
                  editedByUser = obj.optBoolean("editedByUser", false),
                  rejectionFeedback = obj.optString("rejectionFeedback", "").ifEmpty { null },
                  approvalStatus = status,
                )
              )
            }

            "delete_file" ->
              add(
                AgentToolCall.DeleteFile(
                  id = id,
                  path = obj.optString("path"),
                  reason = obj.optString("reason"),
                  originalContent = obj.optString("originalContent", ""),
                  rejectionFeedback = obj.optString("rejectionFeedback", "").ifEmpty { null },
                  approvalStatus = status,
                )
              )

            "create_dir" ->
              add(
                AgentToolCall.CreateDir(
                  id = id,
                  path = obj.optString("path"),
                  reason = obj.optString("reason"),
                  rejectionFeedback = obj.optString("rejectionFeedback", "").ifEmpty { null },
                  approvalStatus = status,
                )
              )

            "list_dir" ->
              add(
                AgentToolCall.ListDir(
                  id = id,
                  path = obj.optString("path", "."),
                  depth = obj.optInt("depth", 2),
                  approvalStatus = status,
                )
              )

            "query_market_snapshot" -> {
              val symsArr = obj.optJSONArray("symbols") ?: JSONArray()
              val syms = (0 until symsArr.length()).map { symsArr.optString(it) }
              add(AgentToolCall.QueryMarketSnapshot(id = id, symbols = syms, approvalStatus = status))
            }

            "run_command" ->
              add(
                AgentToolCall.RunCommand(
                  id = id,
                  command = obj.optString("command"),
                  workingDir = obj.optString("workingDir"),
                  sandboxTarget =
                    obj.optString("sandboxTarget", "wss://sandbox.shellpilot.internal/v1/exec"),
                  rejectionFeedback = obj.optString("rejectionFeedback", "").ifEmpty { null },
                  approvalStatus = status,
                )
              )

            "git_sync" -> {
              val action =
                GitSyncAction.entries.firstOrNull { it.name == obj.optString("action") }
                  ?: GitSyncAction.STATUS
              val filesArr = obj.optJSONArray("changedFiles") ?: JSONArray()
              val files = (0 until filesArr.length()).map { filesArr.optString(it) }
              add(
                AgentToolCall.GitSync(
                  id = id,
                  action = action,
                  repoFullName = obj.optString("repoFullName"),
                  branch = obj.optString("branch", "main"),
                  commitMessage = obj.optString("commitMessage"),
                  changedFiles = files,
                  diffSummary = obj.optString("diffSummary"),
                  rejectionFeedback = obj.optString("rejectionFeedback", "").ifEmpty { null },
                  approvalStatus = status,
                )
              )
            }
          }
        }
      }
    }.getOrDefault(emptyList())
  }

  private data class SerializedMessageMeta(
    val reasoning: String? = null,
    val totalTokens: Int? = null,
    val contextPercent: Int? = null,
    val latencyMs: Long? = null,
  )

  private const val META_SENTINEL_ID = "__agent_meta__"

  fun serializeToolResults(
    results: List<ToolExecutionResult>,
    reasoning: String? = null,
    totalTokens: Int? = null,
    contextPercent: Int? = null,
    latencyMs: Long? = null,
  ): String {
    val hasMeta =
      !reasoning.isNullOrBlank() ||
        totalTokens != null ||
        contextPercent != null ||
        latencyMs != null
    if (results.isEmpty() && !hasMeta) return "[]"
    val array = JSONArray()
    for (res in results) {
      val obj =
        JSONObject().apply {
          put("toolCallId", res.toolCallId)
          put("toolName", res.toolName)
          put("success", res.success)
          put("jsonPayload", res.jsonPayload)
          put("summary", res.summary)
          if (res.exitCode != null) put("exitCode", res.exitCode)
        }
      array.put(obj)
    }
    if (hasMeta) {
      array.put(
        JSONObject().apply {
          put("toolCallId", META_SENTINEL_ID)
          if (!reasoning.isNullOrBlank()) put("reasoning", reasoning)
          if (totalTokens != null) put("totalTokens", totalTokens)
          if (contextPercent != null) put("contextPercent", contextPercent)
          if (latencyMs != null) put("latencyMs", latencyMs)
        }
      )
    }
    return array.toString()
  }

  private fun deserializeMessageMeta(rawJson: String): SerializedMessageMeta {
    if (rawJson.isBlank() || rawJson == "[]") return SerializedMessageMeta()
    return runCatching {
      val array = JSONArray(rawJson)
      for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        if (obj.optString("toolCallId") == META_SENTINEL_ID) {
          return@runCatching SerializedMessageMeta(
            reasoning = obj.optString("reasoning").takeIf { it.isNotBlank() },
            totalTokens = if (obj.has("totalTokens")) obj.optInt("totalTokens") else null,
            contextPercent = if (obj.has("contextPercent")) obj.optInt("contextPercent") else null,
            latencyMs = if (obj.has("latencyMs")) obj.optLong("latencyMs") else null,
          )
        }
      }
      SerializedMessageMeta()
    }.getOrDefault(SerializedMessageMeta())
  }

  fun deserializeToolResults(rawJson: String): List<ToolExecutionResult> {
    if (rawJson.isBlank() || rawJson == "[]") return emptyList()
    return runCatching {
      val array = JSONArray(rawJson)
      buildList(array.length()) {
        for (i in 0 until array.length()) {
          val obj = array.getJSONObject(i)
          if (obj.optString("toolCallId") == META_SENTINEL_ID) continue
          add(
            ToolExecutionResult(
              toolCallId = obj.optString("toolCallId"),
              toolName = obj.optString("toolName"),
              success = obj.optBoolean("success", false),
              jsonPayload = obj.optString("jsonPayload"),
              summary = obj.optString("summary"),
              exitCode = if (obj.has("exitCode")) obj.optInt("exitCode") else null,
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }
}
