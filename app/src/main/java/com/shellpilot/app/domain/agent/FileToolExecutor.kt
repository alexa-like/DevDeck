package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.repository.GitSyncPort
import com.shellpilot.app.domain.repository.MarketStreamSource
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.ToolExecutor
import com.shellpilot.app.domain.repository.WebSearchPort
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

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
  private val webSearchPort: WebSearchPort? = null,
  private val toolRegistry: AgentToolRegistry = AgentToolRegistry(),
  private val onBeforeFileMutate: (suspend (projectId: String, relativePath: String) -> Unit)? = null,
  private val onAfterFileMutated: (suspend (projectId: String, relativePath: String) -> List<String>)? = null,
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

      is AgentToolCall.SearchFiles -> searchWorkspaceFiles(projectId, toolCall)

      is AgentToolCall.WebSearch -> {
        val search = webSearchPort
        if (search == null) {
          return ToolExecutionResult(
            toolCallId = toolCall.id,
            toolName = toolCall.toolName,
            success = false,
            jsonPayload = """{"tool":"web_search","status":"unavailable"}""",
            summary = "Web search is not configured. Connect Brave Search in Settings > Connectors.",
          )
        }
        search.search(toolCall.query, toolCall.limit).fold(
          onSuccess = { results ->
            val payload =
              JSONObject()
                .put("tool", toolCall.toolName)
                .put("status", "ok")
                .put("query", toolCall.query)
                .put(
                  "results",
                  JSONArray().apply {
                    results.forEach { result ->
                      put(
                        JSONObject()
                          .put("title", result.title)
                          .put("url", result.url)
                          .put("description", result.description)
                      )
                    }
                  },
                )
                .toString()
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary = "Found ${results.size} web result(s) for “${toolCall.query}”.",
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

      is AgentToolCall.Extension -> toolRegistry.execute(projectId, toolCall)

      is AgentToolCall.WriteFile -> {
        runBeforeMutationHook(projectId, toolCall.path)
        val result = fileRepository.writeFile(projectId, toolCall.path, toolCall.proposedContent)
        result.fold(
          onSuccess = {
            val diagnostics = runAfterMutationHook(projectId, toolCall.path)
            val payload =
              JSONObject()
                .put("tool", "write_file")
                .put("status", "applied")
                .put("path", toolCall.path)
                .put("bytes_written", toolCall.proposedContent.length)
                .put("edited_by_user", toolCall.editedByUser)
                .apply {
                  if (diagnostics.isNotEmpty()) {
                    put("preview_diagnostics", JSONArray(diagnostics))
                  }
                }
                .toString()
            val baseSummary =
              if (toolCall.editedByUser) "Applied user-edited patch to ${toolCall.path}."
              else "Applied patch to ${toolCall.path} (${toolCall.proposedContent.length} bytes)."
            val summary =
              if (diagnostics.isEmpty()) baseSummary
              else "$baseSummary\nBuild/preview diagnostics:\n${diagnostics.joinToString("\n")}"
            ToolExecutionResult(
              toolCallId = toolCall.id,
              toolName = toolCall.toolName,
              success = true,
              jsonPayload = payload,
              summary = summary,
            )
          },
          onFailure = { error -> errorResult(toolCall, error) },
        )
      }

      is AgentToolCall.PatchFile -> executePatchFile(projectId, toolCall)

      is AgentToolCall.DeleteFile -> {
        runBeforeMutationHook(projectId, toolCall.path)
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

  private suspend fun searchWorkspaceFiles(
    projectId: String,
    toolCall: AgentToolCall.SearchFiles,
  ): ToolExecutionResult {
    val query = toolCall.query.trim()
    if (query.length !in 2..MAX_FILE_SEARCH_QUERY_LENGTH) {
      return errorResult(
        toolCall,
        IllegalArgumentException(
          "File search query must be between 2 and $MAX_FILE_SEARCH_QUERY_LENGTH characters."
        ),
      )
    }

    val listing =
      fileRepository.listDir(projectId, toolCall.path, depth = MAX_FILE_SEARCH_DEPTH)
        .getOrElse { return errorResult(toolCall, it) }
    val candidates =
      listing
        .asSequence()
        .filterNot { it.isDirectory }
        .filterNot { node ->
          node.path.replace('\\', '/').split('/').any { it.lowercase(Locale.ROOT) in IGNORED_SEARCH_DIRS }
        }
        .filterNot { node -> isSensitiveSearchFile(node.path) }
        .take(MAX_FILE_SEARCH_FILES)
        .toList()
    val matches = JSONArray()
    val maxResults = toolCall.limit.coerceIn(1, MAX_FILE_SEARCH_RESULTS)
    var unreadableFiles = 0
    var inspectedFiles = 0
    val needle = query.lowercase(Locale.ROOT)

    for (node in candidates) {
      if (matches.length() >= maxResults) break
      val content = fileRepository.readFilePrefix(projectId, node.path, MAX_FILE_SEARCH_CHARS).getOrNull()
      if (content == null) {
        unreadableFiles++
        continue
      }
      inspectedFiles++
      if (content.contains('\u0000')) continue
      val lines = content.lineSequence().iterator()
      var lineNumber = 0
      while (lines.hasNext() && matches.length() < maxResults) {
        val line = lines.next()
        lineNumber++
        if (line.lowercase(Locale.ROOT).contains(needle)) {
          matches.put(
            JSONObject()
              .put("path", node.path)
              .put("line", lineNumber)
              .put("snippet", line.trim().take(MAX_FILE_SEARCH_SNIPPET_CHARS))
          )
        }
      }
    }

    val payload =
      JSONObject()
        .put("tool", toolCall.toolName)
        .put("status", "ok")
        .put("query", query)
        .put("files_inspected", inspectedFiles)
        .put("unreadable_files", unreadableFiles)
        .put("truncated_file_set", candidates.size >= MAX_FILE_SEARCH_FILES)
        .put("matches", matches)
        .toString()
    return ToolExecutionResult(
      toolCallId = toolCall.id,
      toolName = toolCall.toolName,
      success = true,
      jsonPayload = payload,
      summary =
        "Found ${matches.length()} match(es) in $inspectedFiles workspace file(s) for “$query”.",
    )
  }

  private fun isSensitiveSearchFile(path: String): Boolean {
    val name = path.substringAfterLast('/').substringAfterLast('\\').lowercase(Locale.ROOT)
    return name.startsWith(".env") ||
      name in SENSITIVE_SEARCH_FILE_NAMES ||
      SENSITIVE_SEARCH_FILE_SUFFIXES.any { suffix -> name.endsWith(suffix) }
  }

  private suspend fun runBeforeMutationHook(projectId: String, relativePath: String) {
    try {
      onBeforeFileMutate?.invoke(projectId, relativePath)
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Throwable) {
      // Never block an approved edit if checkpoint callback fails unexpectedly.
    }
  }

  private suspend fun runAfterMutationHook(projectId: String, relativePath: String): List<String> =
    try {
      onAfterFileMutated?.invoke(projectId, relativePath).orEmpty()
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Throwable) {
      emptyList()
    }

  private suspend fun executePatchFile(
    projectId: String,
    toolCall: AgentToolCall.PatchFile,
  ): ToolExecutionResult {
    if (toolCall.searchBlock.isEmpty()) {
      return errorResult(
        toolCall,
        IllegalArgumentException("search_block must not be empty for patch_file."),
      )
    }

    val currentContent =
      fileRepository.readFile(projectId, toolCall.path).getOrElse { err ->
        return errorResult(toolCall, err)
      }

    if (toolCall.editedByUser && toolCall.proposedContent.isNotEmpty()) {
      runBeforeMutationHook(projectId, toolCall.path)
      return fileRepository.writeFile(projectId, toolCall.path, toolCall.proposedContent).fold(
        onSuccess = {
          val diagnostics = runAfterMutationHook(projectId, toolCall.path)
          val payload =
            JSONObject()
              .put("tool", "patch_file")
              .put("status", "applied")
              .put("path", toolCall.path)
              .put("bytes_written", toolCall.proposedContent.length)
              .put("edited_by_user", true)
              .apply {
                if (diagnostics.isNotEmpty()) {
                  put("preview_diagnostics", JSONArray(diagnostics))
                }
              }
              .toString()
          val baseSummary = "Applied user-edited patch to ${toolCall.path}."
          ToolExecutionResult(
            toolCallId = toolCall.id,
            toolName = toolCall.toolName,
            success = true,
            jsonPayload = payload,
            summary =
              if (diagnostics.isEmpty()) baseSummary
              else "$baseSummary\nBuild/preview diagnostics:\n${diagnostics.joinToString("\n")}",
          )
        },
        onFailure = { error -> errorResult(toolCall, error) },
      )
    }

    val matchOffsets = findExactOccurrences(currentContent, toolCall.searchBlock)
    if (matchOffsets.isEmpty()) {
      val contextHint = buildZeroMatchLineContext(currentContent, toolCall.searchBlock)
      val errMsg =
        "search_block was not found verbatim in ${toolCall.path}. Use read_file or inspect the excerpt below and supply an exact unique match.\n$contextHint"
      val payload =
        JSONObject()
          .put("tool", "patch_file")
          .put("status", "error")
          .put("path", toolCall.path)
          .put("match_count", 0)
          .put("error", errMsg)
          .toString()
      return ToolExecutionResult(
        toolCallId = toolCall.id,
        toolName = toolCall.toolName,
        success = false,
        jsonPayload = payload,
        summary = "patch_file failed: search_block matched 0 locations in ${toolCall.path}.",
      )
    }

    if (matchOffsets.size > 1) {
      val lineNumbers = matchOffsets.map { offsetToLineNumber(currentContent, it) }
      val errMsg =
        "search_block matched ${matchOffsets.size} locations in ${toolCall.path} (at line(s) ${lineNumbers.joinToString(", ")}). Include more surrounding lines so search_block matches uniquely."
      val payload =
        JSONObject()
          .put("tool", "patch_file")
          .put("status", "error")
          .put("path", toolCall.path)
          .put("match_count", matchOffsets.size)
          .put("match_lines", JSONArray(lineNumbers))
          .put("error", errMsg)
          .toString()
      return ToolExecutionResult(
        toolCallId = toolCall.id,
        toolName = toolCall.toolName,
        success = false,
        jsonPayload = payload,
        summary = "patch_file failed: search_block matched ${matchOffsets.size} locations (lines ${lineNumbers.joinToString(", ")}).",
      )
    }

    val matchStart = matchOffsets.single()
    val matchLine = offsetToLineNumber(currentContent, matchStart)
    val updatedContent =
      buildString(currentContent.length - toolCall.searchBlock.length + toolCall.replaceBlock.length) {
        append(currentContent, 0, matchStart)
        append(toolCall.replaceBlock)
        append(currentContent, matchStart + toolCall.searchBlock.length, currentContent.length)
      }

    runBeforeMutationHook(projectId, toolCall.path)
    return fileRepository.writeFile(projectId, toolCall.path, updatedContent).fold(
      onSuccess = {
        val diagnostics = runAfterMutationHook(projectId, toolCall.path)
        val payload =
          JSONObject()
            .put("tool", "patch_file")
            .put("status", "applied")
            .put("path", toolCall.path)
            .put("bytes_written", updatedContent.length)
            .put("replaced_at_line", matchLine)
            .apply {
              if (diagnostics.isNotEmpty()) {
                put("preview_diagnostics", JSONArray(diagnostics))
              }
            }
            .toString()
        val baseSummary = "Patched ${toolCall.path} at line $matchLine (${updatedContent.length} bytes)."
        ToolExecutionResult(
          toolCallId = toolCall.id,
          toolName = toolCall.toolName,
          success = true,
          jsonPayload = payload,
          summary =
            if (diagnostics.isEmpty()) baseSummary
            else "$baseSummary\nBuild/preview diagnostics:\n${diagnostics.joinToString("\n")}",
        )
      },
      onFailure = { error -> errorResult(toolCall, error) },
    )
  }

  private fun findExactOccurrences(haystack: String, needle: String): List<Int> {
    val indices = mutableListOf<Int>()
    var searchFrom = 0
    while (searchFrom <= haystack.length - needle.length) {
      val idx = haystack.indexOf(needle, startIndex = searchFrom)
      if (idx < 0) break
      indices.add(idx)
      searchFrom = idx + needle.length.coerceAtLeast(1)
    }
    return indices
  }

  private fun offsetToLineNumber(text: String, offset: Int): Int {
    var line = 1
    val limit = offset.coerceIn(0, text.length)
    for (i in 0 until limit) {
      if (text[i] == '\n') line++
    }
    return line
  }

  private fun buildZeroMatchLineContext(content: String, searchBlock: String): String {
    val lines = content.lines()
    if (lines.isEmpty()) return "(File is empty)"
    val hintToken =
      searchBlock.lines().firstOrNull { it.trim().length >= 4 }?.trim().orEmpty()
    val candidateLineIdx =
      if (hintToken.isNotEmpty()) {
        lines.indexOfFirst { it.contains(hintToken, ignoreCase = true) }
      } else {
        -1
      }
    val startIdx =
      if (candidateLineIdx >= 0) (candidateLineIdx - 6).coerceAtLeast(0)
      else 0
    val endIdx =
      if (candidateLineIdx >= 0) (candidateLineIdx + 12).coerceAtMost(lines.lastIndex)
      else (lines.lastIndex).coerceAtMost(35)
    return buildString {
      append("File lines ${startIdx + 1}..${endIdx + 1} of ${lines.size}:")
      for (i in startIdx..endIdx) {
        append("\n${i + 1}: ${lines[i].take(200)}")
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

  private companion object {
    const val MAX_FILE_SEARCH_DEPTH = 6
    const val MAX_FILE_SEARCH_FILES = 300
    const val MAX_FILE_SEARCH_RESULTS = 20
    const val MAX_FILE_SEARCH_QUERY_LENGTH = 200
    const val MAX_FILE_SEARCH_CHARS = 256_000
    const val MAX_FILE_SEARCH_SNIPPET_CHARS = 280
    val IGNORED_SEARCH_DIRS =
      setOf(".git", ".gradle", ".ssh", "build", "node_modules", "private", "secrets", "vendor")
    val SENSITIVE_SEARCH_FILE_NAMES =
      setOf("credentials", "credentials.json", "id_rsa", "id_ed25519", "secrets.json")
    val SENSITIVE_SEARCH_FILE_SUFFIXES =
      setOf(".key", ".pem", ".p12", ".pfx", ".jks", ".keystore")
  }
}
