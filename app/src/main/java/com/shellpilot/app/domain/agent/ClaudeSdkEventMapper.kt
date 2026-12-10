package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ConnectorType
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ToolRiskLevel
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Translates official Claude Agent SDK NDJSON tool schemas (`Read`, `Edit`, `MultiEdit`,
 * `Write`, `Bash`, `Glob`, `Grep`, `WebSearch`, `mcp__shellpilot__*`) into ShellPilot's
 * strongly typed internal [AgentToolCall] contracts without exposing raw SDK types to UI.
 */
internal object ClaudeSdkEventMapper {

  private const val MCP_PREFIX = "mcp__shellpilot__"

  fun stripMcpPrefix(sdkToolName: String): String =
    if (sdkToolName.startsWith(MCP_PREFIX)) sdkToolName.removePrefix(MCP_PREFIX) else sdkToolName

  fun buildBridgeToolSpecs(
    registry: AgentToolRegistry?,
    mode: com.shellpilot.app.domain.model.AgentMode,
  ): JSONArray {
    val array = JSONArray()
    if (registry == null) return array

    // Claude Agent SDK natively executes file/grep/glob/bash tools inside the PRoot workspace.
    // Expose ShellPilot-native host tools (Browser, Vercel, Connectors, Skills, Git, Market, Brave Search)
    // via our in-process SDK MCP server so every existing capability works inside Claude Code's loop.
    val sdkHandledBuiltins =
      setOf(
        "list_dir",
        "read_file",
        "search_files",
        "write_file",
        "patch_file",
        "delete_file",
        "create_dir",
        "run_command",
      )

    registry.definitionsFor(mode)
      .filterNot { it.name in sdkHandledBuiltins }
      .forEach { def ->
        array.put(
          JSONObject().apply {
            put("name", def.name)
            put("description", def.description)
            put("parameters", def.toJsonSchemaObject(uppercaseTypes = false))
          }
        )
      }
    return array
  }

  fun toAgentToolCall(
    id: String,
    rawSdkToolName: String,
    input: JSONObject,
    relativePath: String?,
    originalContent: String,
    workingDir: String,
    toolRegistry: AgentToolRegistry?,
    approvalStatus: ApprovalStatus,
  ): AgentToolCall {
    val cleanName = stripMcpPrefix(rawSdkToolName)
    val relPath = relativePath?.takeIf { it.isNotBlank() }
      ?: extractPath(input)?.trim()?.trimStart('/')?.ifEmpty { "." }
      ?: "."

    return when (cleanName) {
      "Read" ->
        AgentToolCall.ReadFile(
          id = id,
          path = relPath,
          startLine = input.optInt("offset").takeIf { input.has("offset") && it > 0 },
          endLine =
            if (input.has("offset") && input.has("limit")) {
              input.optInt("offset") + input.optInt("limit")
            } else null,
          approvalStatus = approvalStatus,
        )

      "Glob" ->
        AgentToolCall.ListDir(
          id = id,
          path = relPath,
          depth = 4,
          approvalStatus = approvalStatus,
        )

      "Grep" ->
        AgentToolCall.SearchFiles(
          id = id,
          query = input.optString("pattern", ""),
          path = relPath,
          approvalStatus = approvalStatus,
        )

      "Write" -> {
        val proposed = input.optString("content", "")
        val diff = UnifiedDiffGenerator.computeDiff(originalContent, proposed, relPath).lines
        val summary =
          if (originalContent.isEmpty()) "Create $relPath (${proposed.length} chars)"
          else "Update $relPath (${proposed.length} chars)"
        AgentToolCall.WriteFile(
          id = id,
          path = relPath,
          originalContent = originalContent,
          proposedContent = proposed,
          diffPreview = diff,
          summary = summary,
          approvalStatus = approvalStatus,
        )
      }

      "Edit" -> {
        val oldStr = input.optString("old_string", "")
        val newStr = input.optString("new_string", "")
        val replaceAll = input.optBoolean("replace_all", false)
        val proposed =
          if (oldStr.isNotEmpty() && originalContent.contains(oldStr)) {
            if (replaceAll) originalContent.replace(oldStr, newStr)
            else originalContent.replaceFirst(oldStr, newStr)
          } else {
            newStr
          }
        val diff = UnifiedDiffGenerator.computeDiff(originalContent, proposed, relPath).lines
        AgentToolCall.PatchFile(
          id = id,
          path = relPath,
          searchBlock = oldStr,
          replaceBlock = newStr,
          originalContent = originalContent,
          proposedContent = proposed,
          diffPreview = diff,
          summary = "Edit $relPath",
          approvalStatus = approvalStatus,
        )
      }

      "MultiEdit" -> {
        val edits = input.optJSONArray("edits") ?: JSONArray()
        var current = originalContent
        for (i in 0 until edits.length()) {
          val editObj = edits.optJSONObject(i) ?: continue
          val oldStr = editObj.optString("old_string", "")
          val newStr = editObj.optString("new_string", "")
          val replaceAll = editObj.optBoolean("replace_all", false)
          if (oldStr.isNotEmpty() && current.contains(oldStr)) {
            current =
              if (replaceAll) current.replace(oldStr, newStr)
              else current.replaceFirst(oldStr, newStr)
          }
        }
        val diff = UnifiedDiffGenerator.computeDiff(originalContent, current, relPath).lines
        AgentToolCall.WriteFile(
          id = id,
          path = relPath,
          originalContent = originalContent,
          proposedContent = current,
          diffPreview = diff,
          summary = "Apply ${edits.length()} edit(s) to $relPath",
          approvalStatus = approvalStatus,
        )
      }

      "NotebookEdit" -> {
        val source = input.optString("new_source", "")
        val diff = UnifiedDiffGenerator.computeDiff(originalContent, source, relPath).lines
        AgentToolCall.WriteFile(
          id = id,
          path = relPath,
          originalContent = originalContent,
          proposedContent = source,
          diffPreview = diff,
          summary = "Update notebook $relPath",
          approvalStatus = approvalStatus,
        )
      }

      "Bash" ->
        AgentToolCall.RunCommand(
          id = id,
          command = input.optString("command", ""),
          workingDir = workingDir,
          sandboxTarget = "local://proot/ubuntu",
          approvalStatus = approvalStatus,
        )

      "WebSearch", "web_search" ->
        AgentToolCall.WebSearch(
          id = id,
          query = input.optString("query", ""),
          limit = input.optInt("limit", 5).coerceIn(1, 10),
          approvalStatus = approvalStatus,
        )

      "query_market_snapshot" -> {
        val csv = input.optString("symbols_csv", "BTC-USD,ETH-USD,SOL-USD")
        val symbols = csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        AgentToolCall.QueryMarketSnapshot(
          id = id,
          symbols = symbols.ifEmpty { listOf("BTC-USD", "ETH-USD", "SOL-USD") },
          approvalStatus = approvalStatus,
        )
      }

      "git_sync" -> {
        val actionRaw = input.optString("action", "status").trim().lowercase(Locale.US)
        val action =
          when (actionRaw) {
            "pull" -> GitSyncAction.PULL
            "commit" -> GitSyncAction.COMMIT
            "push" -> GitSyncAction.PUSH
            else -> GitSyncAction.STATUS
          }
        AgentToolCall.GitSync(
          id = id,
          action = action,
          repoFullName = input.optString("repo", ""),
          branch = input.optString("branch", "main").ifBlank { "main" },
          commitMessage = input.optString("commit_message", ""),
          approvalStatus =
            if (action == GitSyncAction.STATUS) ApprovalStatus.AUTO_PERMITTED else approvalStatus,
        )
      }

      else -> {
        val definition = toolRegistry?.definition(cleanName)
        val connectorBinding = toolRegistry?.findConnectorToolBinding(cleanName)
        val riskLevel = definition?.riskLevel ?: ToolRiskLevel.MUTATING
        AgentToolCall.Extension(
          id = id,
          toolName = cleanName,
          argumentsJson = input.toString(),
          riskLevel = riskLevel,
          approvalStatus = approvalStatus,
          connectorId = connectorBinding?.first?.id,
          connectorName = connectorBinding?.first?.name,
          connectorType = connectorBinding?.first?.type,
          connectorPermissions = connectorBinding?.first?.permissions.orEmpty(),
        )
      }
    }
  }

  fun stepTitleForTool(toolName: String, relativePath: String?): String {
    val clean = stripMcpPrefix(toolName)
    return when (clean) {
      "Read" -> "Inspect ${relativePath ?: "file"}"
      "Glob" -> "Browse workspace files"
      "Grep" -> "Search codebase"
      "Write" -> "Write ${relativePath ?: "file"}"
      "Edit", "MultiEdit" -> "Edit ${relativePath ?: "file"}"
      "Bash" -> "Run sandbox command"
      "WebSearch", "web_search" -> "Search web references"
      "git_sync" -> "Git repository sync"
      else -> "Run $clean"
    }
  }

  fun applyEditedInput(
    sdkToolName: String,
    originalInput: JSONObject,
    editedContent: String,
  ): JSONObject {
    val updated = JSONObject(originalInput.toString())
    when (stripMcpPrefix(sdkToolName)) {
      "Write" -> updated.put("content", editedContent)
      "Edit" -> updated.put("new_string", editedContent)
      "NotebookEdit" -> updated.put("new_source", editedContent)
      "MultiEdit" -> {
        updated.put(
          "edits",
          JSONArray().put(
            JSONObject()
              .put("old_string", "")
              .put("new_string", editedContent)
          )
        )
      }
    }
    return updated
  }

  fun isFileMutatingSdkTool(rawSdkToolName: String): Boolean =
    stripMcpPrefix(rawSdkToolName) in setOf("Write", "Edit", "MultiEdit", "NotebookEdit")

  private fun extractPath(input: JSONObject): String? =
    input.optString("file_path", "").takeIf { it.isNotBlank() }
      ?: input.optString("path", "").takeIf { it.isNotBlank() }
      ?: input.optString("notebook_path", "").takeIf { it.isNotBlank() }
}
