package com.shellpilot.app.data.local.db

import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ExecutionPlan
import com.shellpilot.app.domain.model.ExecutionPlanStatus
import com.shellpilot.app.domain.model.ExecutionPlanStep
import com.shellpilot.app.domain.model.ExecutionPlanStepStatus
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.WebSearchResult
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

  private const val MAX_MESSAGE_BODY_CHARS = 120_000
  private const val MAX_FILE_SNAPSHOT_CHARS = 48_000
  private const val MAX_TOOL_ARGS_CHARS = 24_000
  private const val MAX_TOOL_RESULT_JSON_CHARS = 32_000

  private fun clampForDb(value: String, maxChars: Int): String =
    if (value.length <= maxChars) value
    else value.take(maxChars) + "\n... [truncated for persistence]"

  fun toEntity(
    projectId: String,
    chatId: String,
    index: Int,
    message: AgentMessage,
  ): ChatMessageEntity =
    ChatMessageEntity(
      id = "${chatId}__${message.id}",
      projectId = projectId,
      chatId = chatId,
      sequenceOrder = index.toLong(),
      isAgent = message.isAgent,
      timestampLabel = message.timestamp,
      body = clampForDb(message.body, MAX_MESSAGE_BODY_CHARS),
      toolCallsJson = serializeToolCalls(message.toolCalls),
      toolResultsJson =
        serializeToolResults(
          results = message.toolResults,
          reasoning = message.reasoning?.let { clampForDb(it, MAX_TOOL_RESULT_JSON_CHARS) },
          totalTokens = message.totalTokens,
          contextPercent = message.contextPercent,
          latencyMs = message.latencyMs,
          executionPlan = message.executionPlan,
          webSources = message.webSources,
          connectorApprovalRequest = message.connectorApprovalRequest,
          quickSetupPrompt = message.quickSetupPrompt,
        ),
    )

  fun ChatMessageEntity.toDomain(): AgentMessage {
    val meta = deserializeMessageMeta(toolResultsJson)
    return AgentMessage(
      id = id.removePrefix("${chatId}__").removePrefix("${projectId}__"),
      isAgent = isAgent,
      timestamp = timestampLabel,
      body = body,
      toolCalls = deserializeToolCalls(toolCallsJson),
      toolResults = deserializeToolResults(toolResultsJson),
      reasoning = meta.reasoning,
      totalTokens = meta.totalTokens,
      contextPercent = meta.contextPercent,
      latencyMs = meta.latencyMs,
      executionPlan = meta.executionPlan,
      webSources = meta.webSources,
      connectorApprovalRequest = meta.connectorApprovalRequest,
      quickSetupPrompt = meta.quickSetupPrompt,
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
              put("originalContent", clampForDb(call.originalContent, MAX_FILE_SNAPSHOT_CHARS))
              put("proposedContent", clampForDb(call.proposedContent, MAX_FILE_SNAPSHOT_CHARS))
              put("summary", call.summary)
              put("editedByUser", call.editedByUser)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
            is AgentToolCall.PatchFile -> {
              put("path", call.path)
              put("searchBlock", clampForDb(call.searchBlock, MAX_FILE_SNAPSHOT_CHARS))
              put("replaceBlock", clampForDb(call.replaceBlock, MAX_FILE_SNAPSHOT_CHARS))
              put("originalContent", clampForDb(call.originalContent, MAX_FILE_SNAPSHOT_CHARS))
              put("proposedContent", clampForDb(call.proposedContent, MAX_FILE_SNAPSHOT_CHARS))
              put("summary", call.summary)
              put("editedByUser", call.editedByUser)
              if (call.rejectionFeedback != null) put("rejectionFeedback", call.rejectionFeedback)
            }
            is AgentToolCall.DeleteFile -> {
              put("path", call.path)
              put("reason", call.reason)
              if (call.originalContent.isNotEmpty()) {
                put("originalContent", clampForDb(call.originalContent, MAX_FILE_SNAPSHOT_CHARS))
              }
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
            is AgentToolCall.SearchFiles -> {
              put("query", call.query)
              put("path", call.path)
              put("limit", call.limit)
            }
            is AgentToolCall.WebSearch -> {
              put("query", call.query)
              put("limit", call.limit)
            }
            is AgentToolCall.Extension -> {
              put("argumentsJson", clampForDb(call.argumentsJson, MAX_TOOL_ARGS_CHARS))
              put("riskLevel", call.riskLevel.name)
              if (call.connectorId != null) put("connectorId", call.connectorId)
              if (call.connectorName != null) put("connectorName", call.connectorName)
              if (call.connectorType != null) put("connectorType", call.connectorType.name)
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

            "patch_file" -> {
              add(
                AgentToolCall.PatchFile(
                  id = id,
                  path = obj.optString("path"),
                  searchBlock = obj.optString("searchBlock"),
                  replaceBlock = obj.optString("replaceBlock"),
                  originalContent = obj.optString("originalContent"),
                  proposedContent = obj.optString("proposedContent"),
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

            "search_files" ->
              add(
                AgentToolCall.SearchFiles(
                  id = id,
                  query = obj.optString("query"),
                  path = obj.optString("path", "."),
                  limit = obj.optInt("limit", 10).coerceIn(1, 20),
                  approvalStatus = status,
                )
              )

            "web_search" ->
              add(
                AgentToolCall.WebSearch(
                  id = id,
                  query = obj.optString("query"),
                  limit = obj.optInt("limit", 5).coerceIn(1, 10),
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

            else -> {
              val risk =
                ToolRiskLevel.entries.firstOrNull { it.name == obj.optString("riskLevel") }
                  ?: ToolRiskLevel.DESTRUCTIVE
              val connId = obj.optString("connectorId", "").ifBlank { null }
              val connName = obj.optString("connectorName", "").ifBlank { null }
              val connType =
                obj.optString("connectorType", "").takeIf { it.isNotBlank() }?.let { rawType ->
                  com.shellpilot.app.domain.model.ConnectorType.entries.firstOrNull { it.name == rawType }
                }
              add(
                AgentToolCall.Extension(
                  id = id,
                  toolName = obj.optString("toolName"),
                  argumentsJson = obj.optString("argumentsJson", "{}"),
                  riskLevel = risk,
                  approvalStatus = status,
                  connectorId = connId,
                  connectorName = connName,
                  connectorType = connType,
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
    val executionPlan: ExecutionPlan? = null,
    val webSources: List<WebSearchResult> = emptyList(),
    val connectorApprovalRequest: com.shellpilot.app.domain.model.ConnectorApprovalRequest? = null,
    val quickSetupPrompt: com.shellpilot.app.domain.model.QuickSetupConnectorPrompt? = null,
  )

  private const val META_SENTINEL_ID = "__agent_meta__"

  fun serializeToolResults(
    results: List<ToolExecutionResult>,
    reasoning: String? = null,
    totalTokens: Int? = null,
    contextPercent: Int? = null,
    latencyMs: Long? = null,
    executionPlan: ExecutionPlan? = null,
    webSources: List<WebSearchResult> = emptyList(),
    connectorApprovalRequest: com.shellpilot.app.domain.model.ConnectorApprovalRequest? = null,
    quickSetupPrompt: com.shellpilot.app.domain.model.QuickSetupConnectorPrompt? = null,
  ): String {
    val hasMeta =
      !reasoning.isNullOrBlank() ||
        totalTokens != null ||
        contextPercent != null ||
        latencyMs != null ||
        executionPlan != null ||
        webSources.isNotEmpty() ||
        connectorApprovalRequest != null ||
        quickSetupPrompt != null
    if (results.isEmpty() && !hasMeta) return "[]"
    val array = JSONArray()
    for (res in results) {
      val obj =
        JSONObject().apply {
          put("toolCallId", res.toolCallId)
          put("toolName", res.toolName)
          put("success", res.success)
          put("jsonPayload", clampForDb(res.jsonPayload, MAX_TOOL_RESULT_JSON_CHARS))
          put("summary", res.summary)
          if (res.exitCode != null) put("exitCode", res.exitCode)
          if (res.durationMs != null) put("durationMs", res.durationMs)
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
          executionPlan?.let { put("executionPlan", serializeExecutionPlan(it)) }
            if (webSources.isNotEmpty()) {
            put(
              "webSources",
              JSONArray().apply {
                webSources.forEach { source ->
                  put(
                    JSONObject()
                      .put("title", source.title)
                      .put("url", source.url)
                      .put("description", source.description),
                  )
                }
              },
            )
          }
          connectorApprovalRequest?.let { req ->
            put(
              "connectorApprovalRequest",
              JSONObject()
                .put("requestId", req.requestId)
                .put("toolCallId", req.toolCallId)
                .put("connectorId", req.connectorId)
                .put("connectorName", req.connectorName)
                .put("connectorType", req.connectorType.name)
                .put("toolName", req.toolName)
                .put("targetSummary", req.targetSummary)
                .put("argumentsJson", clampForDb(req.argumentsJson, MAX_TOOL_ARGS_CHARS))
                .apply {
                  req.decision?.let { put("decision", it.name) }
                  if (req.declaredPermissions.isNotEmpty()) {
                    put(
                      "declaredPermissions",
                      JSONArray().apply {
                        req.declaredPermissions.forEach { perm ->
                          put(
                            JSONObject()
                              .put("permissionId", perm.permissionId)
                              .put("label", perm.label)
                              .put("riskLevel", perm.riskLevel.name)
                              .put("granted", perm.granted)
                          )
                        }
                      },
                    )
                  }
                },
            )
          }
          quickSetupPrompt?.let { prompt ->
            put(
              "quickSetupPrompt",
              JSONObject()
                .put("connectorId", prompt.connectorId)
                .put("name", prompt.name)
                .put("type", prompt.type.name)
                .put("description", prompt.description)
                .put("status", prompt.status.name)
                .put(
                  "requiredEnvKeys",
                  JSONArray().apply {
                    prompt.requiredEnvKeys.forEach { env ->
                      put(
                        JSONObject()
                          .put("key", env.key)
                          .put("label", env.label)
                          .put("isSecret", env.isSecret)
                          .put("required", env.required)
                          .put("placeholder", env.placeholder)
                      )
                    }
                  },
                ),
            )
          }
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
            executionPlan =
              obj.optJSONObject("executionPlan")?.let(::deserializeExecutionPlan),
            webSources =
              obj.optJSONArray("webSources")?.let { sources ->
                (0 until sources.length()).mapNotNull { index ->
                  sources.optJSONObject(index)?.let { source ->
                    WebSearchResult(
                      title = source.optString("title"),
                      url = source.optString("url"),
                      description = source.optString("description"),
                    )
                  }
                }
              }.orEmpty(),
            connectorApprovalRequest =
              obj.optJSONObject("connectorApprovalRequest")?.let(::deserializeConnectorApprovalRequest),
            quickSetupPrompt =
              obj.optJSONObject("quickSetupPrompt")?.let(::deserializeQuickSetupPrompt),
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
              durationMs = if (obj.has("durationMs")) obj.optLong("durationMs") else null,
            )
          )
        }
      }
    }.getOrDefault(emptyList())
  }

  private fun serializeExecutionPlan(plan: ExecutionPlan): JSONObject =
    JSONObject().apply {
      put("id", plan.id)
      put("goal", plan.goal)
      put("status", plan.status.name)
      put("updatedAtMs", plan.updatedAtMs)
      put(
        "steps",
        JSONArray().apply {
          plan.steps.forEach { step ->
            put(
              JSONObject().apply {
                put("toolCallId", step.toolCallId)
                put("title", step.title)
                put("detail", step.detail)
                put("status", step.status.name)
              }
            )
          }
        },
      )
    }

  private fun deserializeExecutionPlan(obj: JSONObject): ExecutionPlan {
    val steps = obj.optJSONArray("steps") ?: JSONArray()
    return ExecutionPlan(
      id = obj.optString("id"),
      goal = obj.optString("goal"),
      steps =
        (0 until steps.length()).mapNotNull { index ->
          steps.optJSONObject(index)?.let { step ->
            ExecutionPlanStep(
              toolCallId = step.optString("toolCallId"),
              title = step.optString("title"),
              detail = step.optString("detail"),
              status =
                ExecutionPlanStepStatus.entries.firstOrNull {
                  it.name == step.optString("status")
                } ?: ExecutionPlanStepStatus.PENDING,
            )
          }
        },
      status =
        ExecutionPlanStatus.entries.firstOrNull { it.name == obj.optString("status") }
          ?: ExecutionPlanStatus.ACTIVE,
      updatedAtMs = obj.optLong("updatedAtMs", System.currentTimeMillis()),
    )
  }

  private fun deserializeConnectorApprovalRequest(
    obj: JSONObject,
  ): com.shellpilot.app.domain.model.ConnectorApprovalRequest? {
    val requestId = obj.optString("requestId").takeIf { it.isNotBlank() } ?: return null
    val connType =
      com.shellpilot.app.domain.model.ConnectorType.entries.firstOrNull {
        it.name == obj.optString("connectorType")
      } ?: com.shellpilot.app.domain.model.ConnectorType.MCP_SERVER
    val decision =
      obj.optString("decision").takeIf { it.isNotBlank() }?.let { raw ->
        com.shellpilot.app.domain.model.ConnectorApprovalScope.entries.firstOrNull { it.name == raw }
      }
    val permsArray = obj.optJSONArray("declaredPermissions") ?: JSONArray()
    val perms =
      (0 until permsArray.length()).mapNotNull { idx ->
        permsArray.optJSONObject(idx)?.let { p ->
          com.shellpilot.app.domain.model.ConnectorPermission(
            permissionId = p.optString("permissionId"),
            label = p.optString("label"),
            riskLevel =
              com.shellpilot.app.domain.model.RiskLevel.entries.firstOrNull {
                it.name == p.optString("riskLevel")
              } ?: com.shellpilot.app.domain.model.RiskLevel.WRITE,
            granted = p.optBoolean("granted", false),
          )
        }
      }
    return com.shellpilot.app.domain.model.ConnectorApprovalRequest(
      requestId = requestId,
      toolCallId = obj.optString("toolCallId"),
      connectorId = obj.optString("connectorId"),
      connectorName = obj.optString("connectorName"),
      connectorType = connType,
      toolName = obj.optString("toolName"),
      targetSummary = obj.optString("targetSummary"),
      argumentsJson = obj.optString("argumentsJson", "{}"),
      declaredPermissions = perms,
      decision = decision,
    )
  }

  private fun deserializeQuickSetupPrompt(
    obj: JSONObject,
  ): com.shellpilot.app.domain.model.QuickSetupConnectorPrompt? {
    val connectorId = obj.optString("connectorId").takeIf { it.isNotBlank() } ?: return null
    val type =
      com.shellpilot.app.domain.model.ConnectorType.entries.firstOrNull {
        it.name == obj.optString("type")
      } ?: com.shellpilot.app.domain.model.ConnectorType.MCP_SERVER
    val status =
      com.shellpilot.app.domain.model.ConnectionStatus.entries.firstOrNull {
        it.name == obj.optString("status")
      } ?: com.shellpilot.app.domain.model.ConnectionStatus.NOT_INSTALLED
    val envArr = obj.optJSONArray("requiredEnvKeys") ?: JSONArray()
    val envKeys =
      (0 until envArr.length()).mapNotNull { idx ->
        envArr.optJSONObject(idx)?.let { env ->
          com.shellpilot.app.domain.model.ConnectorEnvRequirement(
            key = env.optString("key"),
            label = env.optString("label"),
            isSecret = env.optBoolean("isSecret", true),
            required = env.optBoolean("required", true),
            placeholder = env.optString("placeholder"),
          )
        }
      }
    return com.shellpilot.app.domain.model.QuickSetupConnectorPrompt(
      connectorId = connectorId,
      name = obj.optString("name"),
      type = type,
      description = obj.optString("description"),
      status = status,
      requiredEnvKeys = envKeys,
    )
  }
}
