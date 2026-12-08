package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.repository.GitSyncPort
import com.shellpilot.app.domain.repository.MarketStreamSource
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.ToolExecutor
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.util.Locale

internal object JsonUtils {
  fun escape(value: String): String =
    buildString(value.length + 8) {
      for (ch in value) {
        when {
          ch == '\\' -> append("\\\\")
          ch == '"' -> append("\\\"")
          ch == '\n' -> append("\\n")
          ch == '\r' -> append("\\r")
          ch == '\t' -> append("\\t")
          ch == '\b' -> append("\\b")
          ch == '\u000C' -> append("\\f")
          ch < ' ' -> append(String.format(Locale.US, "\\u%04x", ch.code))
          else -> append(ch)
        }
      }
    }
}

/**
 * Permission-gated tool execution engine.
 * - Safe/Read-Only tools (`read_file`, `list_dir`, `query_market_snapshot`) auto-execute.
 * - Mutating/Destructive tools (`write_file`, `delete_file`, `create_dir`, `run_command`)
 *   refuse execution unless [ApprovalStatus.APPROVED] is set by HITL confirmation.
 */
class FileToolExecutor(
  private val fileRepository: WorkspaceFileRepository,
  private val sandboxTransport: SandboxTransport? = null,
  private val marketStreamSource: MarketStreamSource? = null,
  private val gitSyncPort: GitSyncPort? = null,
) : ToolExecutor {

  override suspend fun dispatchToolCall(
    projectId: String,
    toolCall: AgentToolCall,
  ): ToolExecutionResult {
    if (toolCall.requiresHitlApproval && toolCall.approvalStatus != ApprovalStatus.APPROVED) {
      val json =
        """{"tool":"${JsonUtils.escape(toolCall.toolName)}","status":"blocked","error":"HITL_APPROVAL_REQUIRED"}"""
      return ToolExecutionResult(
        toolCallId = toolCall.id,
        toolName = toolCall.toolName,
        success = false,
        jsonPayload = json,
        summary = "Blocked ${toolCall.toolName}: mandatory HITL approval required.",
      )
    }

    return when (toolCall) {
      is AgentToolCall.ListDir -> {
        val result = fileRepository.listDir(projectId, toolCall.path, toolCall.depth)
        result.fold(
          onSuccess = { nodes ->
            val entries =
              nodes.joinToString(prefix = "[", postfix = "]") {
                """{"path":"${JsonUtils.escape(it.path)}","is_dir":${it.isDirectory}}"""
              }
            val payload =
              """{"tool":"list_dir","status":"ok","count":${nodes.size},"entries":$entries}"""
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary = "Listed ${nodes.size} workspace entries under '${toolCall.path}'.",
            )
          },
          onFailure = { error -> errorResult(toolCall, error) },
        )
      }

      is AgentToolCall.ReadFile -> {
        val result = fileRepository.readFile(projectId, toolCall.path)
        result.fold(
          onSuccess = { content ->
            val lines = content.lines()
            val start = (toolCall.startLine ?: 1).coerceAtLeast(1)
            val end = (toolCall.endLine ?: lines.size).coerceAtMost(lines.size)
            val slice =
              if (lines.isEmpty() || start > end) ""
              else lines.subList(start - 1, end).joinToString("\n")
            val payload =
              """{"tool":"read_file","status":"ok","path":"${JsonUtils.escape(toolCall.path)}","total_lines":${lines.size},"bytes":${content.length},"preview":"${JsonUtils.escape(slice.take(4000))}"}"""
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary = "Read ${lines.size} lines (${content.length} bytes) from ${toolCall.path}.",
            )
          },
          onFailure = { error -> errorResult(toolCall, error) },
        )
      }

      is AgentToolCall.QueryMarketSnapshot -> {
        val snapshot = marketStreamSource?.telemetry?.value
        if (snapshot == null) {
          return ToolExecutionResult(
            toolCallId = toolCall.id,
            toolName = toolCall.toolName,
            success = false,
            jsonPayload = """{"tool":"query_market_snapshot","status":"unavailable"}""",
            summary = "Market stream telemetry engine is not attached.",
          )
        }
        val filtered =
          if (toolCall.symbols.isEmpty()) snapshot.latestBySymbol.values.toList()
          else toolCall.symbols.mapNotNull { snapshot.latestBySymbol[it] }
        val ticksJson =
          filtered.joinToString(prefix = "[", postfix = "]") { tick ->
            val spreadFormatted = String.format(Locale.US, "%.2f", tick.spreadBps)
            """{"symbol":"${JsonUtils.escape(tick.symbol)}","price":${tick.price},"bid":${tick.bid},"ask":${tick.ask},"spread_bps":$spreadFormatted,"seq":${tick.sequence}}"""
          }
        val payload =
          """{"tool":"query_market_snapshot","mode":"${snapshot.mode.name}","ingested":${snapshot.totalIngested},"conflated_dropped":${snapshot.droppedOrConflated},"ticks_per_sec":${snapshot.ticksPerSecond},"ticks":$ticksJson}"""
        ToolExecutionResult(
          toolCallId = toolCall.id,
          toolName = toolCall.toolName,
          success = true,
          jsonPayload = payload,
          summary =
            "Queried ${filtered.size} symbols (${snapshot.totalIngested} ingested, ${snapshot.droppedOrConflated} conflated/dropped).",
        )
      }

      is AgentToolCall.WriteFile -> {
        val result = fileRepository.writeFile(projectId, toolCall.path, toolCall.proposedContent)
        result.fold(
          onSuccess = {
            val payload =
              """{"tool":"write_file","status":"applied","path":"${JsonUtils.escape(toolCall.path)}","bytes_written":${toolCall.proposedContent.length},"edited_by_user":${toolCall.editedByUser}}"""
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary =
                if (toolCall.editedByUser) "Applied user-edited patch to ${toolCall.path}."
                else "Applied patch to ${toolCall.path} (${toolCall.proposedContent.length} bytes).",
            )
          },
          onFailure = { error -> errorResult(toolCall, error) },
        )
      }

      is AgentToolCall.DeleteFile -> {
        val result = fileRepository.deleteFile(projectId, toolCall.path)
        result.fold(
          onSuccess = {
            val payload =
              """{"tool":"delete_file","status":"deleted","path":"${JsonUtils.escape(toolCall.path)}"}"""
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary = "Deleted ${toolCall.path} from scoped workspace.",
            )
          },
          onFailure = { error -> errorResult(toolCall, error) },
        )
      }

      is AgentToolCall.CreateDir -> {
        val result = fileRepository.createDir(projectId, toolCall.path)
        result.fold(
          onSuccess = {
            val payload =
              """{"tool":"create_dir","status":"created","path":"${JsonUtils.escape(toolCall.path)}"}"""
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary = "Created directory ${toolCall.path}.",
            )
          },
          onFailure = { error -> errorResult(toolCall, error) },
        )
      }

      is AgentToolCall.RunCommand -> {
        val transport = sandboxTransport
        if (transport == null) {
          val payload =
            """{"tool":"run_command","status":"error","error":"NO_SANDBOX_TRANSPORT"}"""
          return ToolExecutionResult(
            toolCallId = toolCall.id,
            toolName = toolCall.toolName,
            success = false,
            jsonPayload = payload,
            summary = "SandboxTransport unavailable.",
            exitCode = 1,
          )
        }
        val execRes = transport.executeCommand(projectId, toolCall.command, toolCall.workingDir)
        execRes.fold(
          onSuccess = { cmdRes ->
            val ok = cmdRes.exitCode == 0
            val payload =
              """{"tool":"run_command","status":"${if (ok) "ok" else "non_zero_exit"}","exit_code":${cmdRes.exitCode},"mode":"${cmdRes.sandboxMode.name}","stdout":"${JsonUtils.escape(cmdRes.stdout.take(4000))}","stderr":"${JsonUtils.escape(cmdRes.stderr.take(4000))}"}"""
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = ok,
              jsonPayload = payload,
              summary =
                if (ok) "Command '${toolCall.command}' exited 0 (${cmdRes.durationMs}ms, ${cmdRes.sandboxMode.name})."
                else "Command '${toolCall.command}' failed with exit code ${cmdRes.exitCode}: ${cmdRes.stderr.lines().firstOrNull().orEmpty()}",
              exitCode = cmdRes.exitCode,
            )
          },
          onFailure = { error -> errorResult(toolCall, error, exitCode = 130) },
        )
      }

      is AgentToolCall.GitSync -> {
        val git = gitSyncPort
        if (git == null) {
          return ToolExecutionResult(
            toolCallId = toolCall.id,
            toolName = toolCall.toolName,
            success = false,
            jsonPayload = """{"tool":"git_sync","status":"error","error":"GIT_SYNC_UNAVAILABLE"}""",
            summary = "GitSyncPort unavailable.",
          )
        }
        when (toolCall.action) {
          GitSyncAction.STATUS ->
            git.inspectWorkspaceStatus(projectId).fold(
              onSuccess = { status ->
                val payload =
                  """{"tool":"git_sync","action":"status","repo":"${JsonUtils.escape(status.boundRepoFullName ?: toolCall.repoFullName)}","branch":"${JsonUtils.escape(status.branch)}","modified":${status.modifiedFiles.size},"added":${status.addedFiles.size}}"""
                ToolExecutionResult(
                  toolCallId = toolCall.id,
                  toolName = toolCall.toolName,
                  success = true,
                  jsonPayload = payload,
                  summary =
                    "Git status: ${status.modifiedFiles.size} modified, ${status.addedFiles.size} added.",
                )
              },
              onFailure = { error -> errorResult(toolCall, error) },
            )

          GitSyncAction.PULL ->
            git.pullRepositoryIntoWorkspace(projectId, toolCall.repoFullName, toolCall.branch).fold(
              onSuccess = { count ->
                val payload =
                  """{"tool":"git_sync","action":"pull","repo":"${JsonUtils.escape(toolCall.repoFullName)}","files_pulled":$count}"""
                ToolExecutionResult(
                  toolCallId = toolCall.id,
                  toolName = toolCall.toolName,
                  success = true,
                  jsonPayload = payload,
                  summary = "Pulled $count files from ${toolCall.repoFullName}@${toolCall.branch}.",
                )
              },
              onFailure = { error -> errorResult(toolCall, error) },
            )

          GitSyncAction.COMMIT, GitSyncAction.PUSH ->
            git.commitAndPushWorkspace(
              projectId = projectId,
              repoFullName = toolCall.repoFullName,
              branch = toolCall.branch,
              commitMessage =
                toolCall.commitMessage.ifBlank { "ShellPilot automated workspace sync" },
            ).fold(
              onSuccess = { commitMsg ->
                val payload =
                  """{"tool":"git_sync","action":"${toolCall.action.name.lowercase()}","repo":"${JsonUtils.escape(toolCall.repoFullName)}","result":"${JsonUtils.escape(commitMsg)}"}"""
                ToolExecutionResult(
                  toolCallId = toolCall.id,
                  toolName = toolCall.toolName,
                  success = true,
                  jsonPayload = payload,
                  summary = commitMsg,
                )
              },
              onFailure = { error -> errorResult(toolCall, error) },
            )
        }
      }
    }
  }

  private fun errorResult(
    toolCall: AgentToolCall,
    error: Throwable,
    exitCode: Int? = null,
  ): ToolExecutionResult {
    val msg = error.message ?: error.javaClass.simpleName
    val payload =
      """{"tool":"${JsonUtils.escape(toolCall.toolName)}","status":"error","error":"${JsonUtils.escape(msg)}"}"""
    return ToolExecutionResult(
      toolCallId = toolCall.id,
      toolName = toolCall.toolName,
      success = false,
      jsonPayload = payload,
      summary = "${toolCall.toolName} failed: $msg",
      exitCode = exitCode,
    )
  }
}
