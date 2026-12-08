package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.ToolExecutor
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HitlDecision {
  data object Approve : HitlDecision
  data object AutoAllowSession : HitlDecision
  data object AlwaysAllow : HitlDecision
  data class EditAndApprove(val editedContent: String) : HitlDecision
  data class Reject(val feedback: String) : HitlDecision
}

/**
 * Autonomous multi-step agent loop state machine:
 * Idle -> Thinking -> (ExecutingTool | AwaitingApproval) -> Observing -> Completed / Error / Aborted.
 * Supports safe read-only market snapshot queries and automatic self-debugging on non-zero exit codes.
 */
class AgentOrchestrator(
  private val fileRepository: WorkspaceFileRepository,
  private val toolExecutor: ToolExecutor,
  initialMessages: List<AgentMessage> = emptyList(),
  private val stepDelayMs: Long = 220L,
  dispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val llmClient: AgentLlmClient? = null,
  private val sandboxTransport: SandboxTransport? = null,
  private val onWorkspaceFilesMutated: ((project: ProjectContext, paths: List<String>) -> Unit)? = null,
) {
  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val idCounter = AtomicInteger(100)

  private val _loopState = MutableStateFlow<AgentLoopState>(AgentLoopState.Idle)
  val loopState: StateFlow<AgentLoopState> = _loopState.asStateFlow()

  private val _messages = MutableStateFlow(initialMessages)
  val messages: StateFlow<List<AgentMessage>> = _messages.asStateFlow()

  private val _autoAllowSession = MutableStateFlow(false)
  val autoAllowSession: StateFlow<Boolean> = _autoAllowSession.asStateFlow()

  private val _alwaysAllowGlobal = MutableStateFlow(false)
  val alwaysAllowGlobal: StateFlow<Boolean> = _alwaysAllowGlobal.asStateFlow()

  private var activeJob: Job? = null
  private var pendingDeferred: CompletableDeferred<HitlDecision>? = null
  private var pendingToolId: String? = null
  @Volatile private var activeProjectForCallback: ProjectContext? = null

  fun setAutoAllowSession(enabled: Boolean) {
    _autoAllowSession.value = enabled
  }

  fun setAlwaysAllowGlobal(enabled: Boolean) {
    _alwaysAllowGlobal.value = enabled
  }

  fun resetSessionAutoAllow() {
    _autoAllowSession.value = false
  }

  fun replaceMessages(newMessages: List<AgentMessage>) {
    abortInternal(emitAbortedState = false)
    _loopState.value = AgentLoopState.Idle
    _messages.value = newMessages
  }

  fun startTask(
    project: ProjectContext,
    userPrompt: String,
    mode: com.shellpilot.app.domain.model.AgentMode = com.shellpilot.app.domain.model.AgentMode.BUILD,
    effort: com.shellpilot.app.domain.model.AgentEffort = com.shellpilot.app.domain.model.AgentEffort.MEDIUM,
    thinkingEnabled: Boolean = true,
  ) {
    val cleanPrompt = userPrompt.trim()
    if (cleanPrompt.isEmpty()) return

    abortInternal(emitAbortedState = false)
    activeProjectForCallback = project

    appendMessage(
      AgentMessage(
        id = nextId("user"),
        isAgent = false,
        timestamp = "NOW",
        body = cleanPrompt,
      )
    )

    activeJob =
      scope.launch {
        try {
          runAutonomousLoop(project, cleanPrompt, mode, effort, thinkingEnabled)
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          _loopState.value = AgentLoopState.Error(t.message ?: "Agent loop failure")
          appendMessage(
            AgentMessage(
              id = nextId("err"),
              isAgent = true,
              timestamp = "ERR",
              body = "Agent loop halted: ${t.message ?: t.javaClass.simpleName}",
            )
          )
        }
      }
  }

  fun submitApprovalDecision(
    toolCallId: String,
    decision: HitlDecision,
  ) {
    if (pendingToolId == toolCallId) {
      pendingDeferred?.complete(decision)
    }
  }

  fun requestHitlToolExecution(
    project: ProjectContext,
    toolCall: AgentToolCall,
  ) {
    abortInternal(emitAbortedState = false)
    activeProjectForCallback = project
    activeJob =
      scope.launch {
        try {
          val result = awaitAndRunHitlTool(project.id, toolCall)
          _loopState.value =
            if (result.success) {
              AgentLoopState.Completed(result.summary, 1)
            } else {
              AgentLoopState.Observing(toolCall.toolName, result.summary)
            }
        } catch (ce: CancellationException) {
          throw ce
        } catch (t: Throwable) {
          _loopState.value = AgentLoopState.Error(t.message ?: "HITL tool execution failed")
        }
      }
  }

  fun abort() {
    val wasRunning = activeJob?.isActive == true || pendingDeferred != null
    abortInternal(emitAbortedState = wasRunning)
  }

  private fun abortInternal(emitAbortedState: Boolean) {
    pendingDeferred?.cancel(CancellationException("Aborted by operator"))
    pendingDeferred = null
    pendingToolId = null
    activeJob?.cancel()
    activeJob = null
    if (emitAbortedState) {
      _loopState.value = AgentLoopState.Aborted("Execution cancelled by operator.")
      appendMessage(
        AgentMessage(
          id = nextId("abort"),
          isAgent = true,
          timestamp = "STOP",
          body = "Emergency stop triggered. Active agent coroutines cancelled immediately.",
        )
      )
    }
  }

  private suspend fun runAutonomousLoop(
    project: ProjectContext,
    prompt: String,
    mode: com.shellpilot.app.domain.model.AgentMode = com.shellpilot.app.domain.model.AgentMode.BUILD,
    effort: com.shellpilot.app.domain.model.AgentEffort = com.shellpilot.app.domain.model.AgentEffort.MEDIUM,
    thinkingEnabled: Boolean = true,
  ) {
    val turnStartMs = System.currentTimeMillis()
    if (llmClient != null) {
      if (llmClient.isConfigured()) {
        runLiveLlmLoop(project, mode, effort, turnStartMs, thinkingEnabled)
      } else {
        val msg =
          "No API key is bound for the active LLM provider. Open the Keys tab to bind a Gemini, Anthropic, or OpenAI key before running tasks."
        _loopState.value = AgentLoopState.Error("BYOK API key required for active LLM provider.")
        appendMessage(
          AgentMessage(
            id = nextId("err_key"),
            isAgent = true,
            timestamp = "SETUP",
            body = msg,
          )
        )
      }
      return
    }

    var step = 1
    var executedCount = 0

    // Step 1: Safe workspace inspection via list_dir
    _loopState.value = AgentLoopState.Thinking(step, "Scanning project tree for '${project.name}'...")
    pauseCheckpoint()

    val listTool =
      AgentToolCall.ListDir(
        id = nextId("tc"),
        path = ".",
        depth = 4,
        approvalStatus = ApprovalStatus.AUTO_PERMITTED,
      )
    val listResult = executeSafeTool(project.id, listTool, "Listing sanitized workspace files...")
    executedCount++
    _loopState.value = AgentLoopState.Observing(listTool.toolName, listResult.summary)
    pauseCheckpoint()

    // Optional safe market snapshot read when task references financial stream/ticks/latency
    val lowerPrompt = prompt.lowercase()
    if (lowerPrompt.contains("market") ||
      lowerPrompt.contains("tick") ||
      lowerPrompt.contains("price") ||
      lowerPrompt.contains("stream")
    ) {
      step++
      _loopState.value =
        AgentLoopState.Thinking(step, "Querying conflated market telemetry via query_market_snapshot...")
      pauseCheckpoint()
      val marketTool =
        AgentToolCall.QueryMarketSnapshot(
          id = nextId("tc"),
          symbols = listOf("BTC-USD", "ETH-USD", "SOL-USD", "SPY"),
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        )
      val marketResult =
        executeSafeTool(project.id, marketTool, "Reading low-latency market snapshot...")
      executedCount++
      _loopState.value = AgentLoopState.Observing(marketTool.toolName, marketResult.summary)
      pauseCheckpoint()
    }

    // Step 2: Select and read target file
    step++
    val targetFilePath = selectTargetFilePath(project.id, prompt)
    _loopState.value = AgentLoopState.Thinking(step, "Inspecting $targetFilePath via read_file...")
    pauseCheckpoint()

    val readTool =
      AgentToolCall.ReadFile(
        id = nextId("tc"),
        path = targetFilePath,
        approvalStatus = ApprovalStatus.AUTO_PERMITTED,
      )
    val readResult = executeSafeTool(project.id, readTool, "Reading $targetFilePath...")
    executedCount++

    val currentContent = fileRepository.readFile(project.id, targetFilePath).getOrElse { "" }
    _loopState.value = AgentLoopState.Observing(readTool.toolName, readResult.summary)
    pauseCheckpoint()

    if (mode == AgentMode.PLAN) {
      val planSummary =
        "Plan mode active (read-only): inspected ${project.name} and $targetFilePath. Switch to Build mode to apply code changes or run shell commands."
      val (tokens, ctxPct, latency) = estimateStats(_messages.value, planSummary, turnStartMs)
      val planReasoning =
        if (thinkingEnabled) {
          "Scanned workspace tree, inspected $targetFilePath (${effort.label} effort), and withheld mutating code/command execution in Plan mode."
        } else {
          null
        }
      _loopState.value = AgentLoopState.Completed(planSummary, executedCount)
      appendMessage(
        AgentMessage(
          id = nextId("done"),
          isAgent = true,
          timestamp = "DONE",
          body = planSummary,
          reasoning = planReasoning,
          totalTokens = tokens,
          contextPercent = ctxPct,
          latencyMs = latency,
        )
      )
      return
    }

    // Step 3: Plan mutating/command chain & handle self-debugging on non-zero exit codes
    step++
    val plannedActions = buildPlannedMutatingChain(project, prompt, targetFilePath, currentContent)
    for (planned in plannedActions) {
      currentCoroutineContext().ensureActive()
      _loopState.value =
        AgentLoopState.Thinking(step, "Preparing ${planned.toolName} schema for HITL review...")
      pauseCheckpoint()

      val resolvedResult = awaitAndRunHitlTool(project.id, planned)
      executedCount++
      _loopState.value = AgentLoopState.Observing(planned.toolName, resolvedResult.summary)
      pauseCheckpoint()

      // Self-debug failed run_command (non-zero exit code)
      if (planned is AgentToolCall.RunCommand &&
        resolvedResult.exitCode != null &&
        resolvedResult.exitCode != 0
      ) {
        step++
        val debugTargetPath =
          extractFailingFileFromOutput(project.id, resolvedResult.jsonPayload) ?: targetFilePath
        _loopState.value =
          AgentLoopState.Thinking(
            step,
            "Diagnosing exit code ${resolvedResult.exitCode} in $debugTargetPath; preparing auto-fix patch...",
          )
        pauseCheckpoint()

        val latestFileContent = fileRepository.readFile(project.id, debugTargetPath).getOrElse { "" }
        val fixContent =
          synthesizePatchedContent(
            debugTargetPath,
            latestFileContent,
            "Fix failing test: ${planned.command}",
          )
        val fixWrite =
          AgentToolCall.WriteFile(
            id = nextId("tc"),
            path = debugTargetPath,
            originalContent = latestFileContent,
            proposedContent = fixContent,
            diffPreview = emptyList(),
            summary = "Self-debug patch for exit code ${resolvedResult.exitCode} on '${planned.command}'.",
          )
        val fixResult = awaitAndRunHitlTool(project.id, fixWrite)
        executedCount++
        _loopState.value = AgentLoopState.Observing(fixWrite.toolName, fixResult.summary)
        pauseCheckpoint()

        if (fixResult.success) {
          step++
          val retryCmd =
            AgentToolCall.RunCommand(
              id = nextId("tc"),
              command = planned.command,
              workingDir = planned.workingDir,
            )
          val retryResult = awaitAndRunHitlTool(project.id, retryCmd)
          executedCount++
          _loopState.value = AgentLoopState.Observing(retryCmd.toolName, retryResult.summary)
          pauseCheckpoint()
        }
      } else if (!resolvedResult.success && planned is AgentToolCall.WriteFile) {
        val feedback = extractFeedback(resolvedResult.jsonPayload)
        if (feedback.isNotBlank()) {
          step++
          _loopState.value =
            AgentLoopState.Thinking(step, "Revising patch from operator feedback...")
          pauseCheckpoint()
          val revised = buildRevisedWrite(planned, feedback)
          val revisedResult = awaitAndRunHitlTool(project.id, revised)
          executedCount++
          _loopState.value = AgentLoopState.Observing(revised.toolName, revisedResult.summary)
          pauseCheckpoint()
        }
      }
      step++
    }

    val completionSummary =
      if (mode == com.shellpilot.app.domain.model.AgentMode.PLAN) {
        "Prepared execution plan on ${project.name} ($executedCount inspection/verification steps)."
      } else {
        "Completed autonomous pass on ${project.name} ($executedCount tool steps observed)."
      }
    val (tokens, ctxPct, latency) = estimateStats(_messages.value, completionSummary, turnStartMs)
    val fallbackReasoning =
      if (thinkingEnabled) {
        "Reviewed ${project.name} workspace (${mode.label} · ${effort.label} effort), ran $executedCount step(s), and verified results."
      } else {
        null
      }
    _loopState.value = AgentLoopState.Completed(completionSummary, executedCount)
    appendMessage(
      AgentMessage(
        id = nextId("done"),
        isAgent = true,
        timestamp = "DONE",
        body = completionSummary,
        reasoning = fallbackReasoning,
        totalTokens = tokens,
        contextPercent = ctxPct,
        latencyMs = latency,
      )
    )
  }

  private suspend fun runLiveLlmLoop(
    project: ProjectContext,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
    turnStartMs: Long = System.currentTimeMillis(),
    thinkingEnabled: Boolean = true,
  ) {
    val client = llmClient ?: return
    var step = 1
    var executedCount = 0

    while (step <= 10) {
      currentCoroutineContext().ensureActive()
      _loopState.value =
        AgentLoopState.Thinking(step, "Streaming plan from active BYOK LLM provider...")

      val workspaceFiles =
        fileRepository
          .listDir(project.id, ".", depth = 5)
          .getOrNull()
          .orEmpty()
          .filter { !it.isDirectory }
          .map { it.path }

      val streamingMsgId = nextId("llm_stream")
      val streamBuffer = StringBuilder()
      val streamLock = Any()
      var hasCreatedBubble = false
      var lastFlushMs = 0L

      val turnResult =
        try {
          client.planNextTurn(
            project = project,
            conversation = _messages.value,
            workspaceFiles = workspaceFiles,
            mode = mode,
            effort = effort,
            onTokenDelta = { delta ->
              if (delta.isEmpty()) return@planNextTurn
              var snapshotToEmit: String? = null
              var shouldCreate = false
              synchronized(streamLock) {
                streamBuffer.append(delta)
                val now = System.currentTimeMillis()
                if (!hasCreatedBubble) {
                  hasCreatedBubble = true
                  lastFlushMs = now
                  shouldCreate = true
                  snapshotToEmit = streamBuffer.toString()
                } else if (now - lastFlushMs >= 50L) {
                  lastFlushMs = now
                  snapshotToEmit = streamBuffer.toString()
                }
              }
              val text = snapshotToEmit ?: return@planNextTurn
              if (shouldCreate) {
                appendMessage(
                  AgentMessage(
                    id = streamingMsgId,
                    isAgent = true,
                    timestamp = "STREAMING",
                    body = text,
                  )
                )
              } else {
                upsertStreamingMessage(streamingMsgId, "STREAMING", text)
              }
            },
          )
        } catch (ce: CancellationException) {
          if (hasCreatedBubble) {
            val partial = synchronized(streamLock) { streamBuffer.toString().trim() }
            if (partial.isBlank()) {
              removeMessageById(streamingMsgId)
            } else {
              upsertStreamingMessage(streamingMsgId, "STOP", "$partial\n\n[Stream interrupted]")
            }
          }
          throw ce
        }

      val turn =
        turnResult.getOrElse { error ->
          if (hasCreatedBubble) {
            removeMessageById(streamingMsgId)
          }
          _loopState.value =
            AgentLoopState.Error(error.message ?: "Live LLM request failed.")
          appendMessage(
            AgentMessage(
              id = nextId("llm_err"),
              isAgent = true,
              timestamp = "ERR",
              body = "Live LLM error (${error.message ?: "unknown"}).",
            )
          )
          return
        }

      if (turn.toolCalls.isEmpty()) {
        val rawBody =
          turn.assistantMessage.ifBlank {
            "Completed live LLM session (${turn.providerUsed.displayName} · ${turn.modelUsed})."
          }
        val (reasoning, finalBody) = extractReasoningAndBody(rawBody, thinkingEnabled)
        val (tokens, ctxPct, latency) = estimateStats(_messages.value, finalBody, turnStartMs)
        if (hasCreatedBubble) {
          upsertStreamingMessage(
            messageId = streamingMsgId,
            timestamp = "LLM",
            body = finalBody,
            reasoning = reasoning,
            totalTokens = tokens,
            contextPercent = ctxPct,
            latencyMs = latency,
          )
        } else {
          appendMessage(
            AgentMessage(
              id = streamingMsgId,
              isAgent = true,
              timestamp = "LLM",
              body = finalBody,
              reasoning = reasoning,
              totalTokens = tokens,
              contextPercent = ctxPct,
              latencyMs = latency,
            )
          )
        }
        _loopState.value = AgentLoopState.Completed(finalBody, executedCount)
        return
      }

      if (turn.assistantMessage.isNotBlank()) {
        if (hasCreatedBubble) {
          upsertStreamingMessage(streamingMsgId, turn.providerUsed.name, turn.assistantMessage)
        } else {
          appendMessage(
            AgentMessage(
              id = streamingMsgId,
              isAgent = true,
              timestamp = turn.providerUsed.name,
              body = turn.assistantMessage,
            )
          )
        }
      } else if (hasCreatedBubble) {
        removeMessageById(streamingMsgId)
      }

      for (rawCall in turn.toolCalls) {
        currentCoroutineContext().ensureActive()
        val toolCall =
          if (rawCall is AgentToolCall.RunCommand) {
            val target = sandboxTransport?.currentEndpointUrl() ?: "local://ubuntu-proot"
            rawCall.copy(sandboxTarget = target)
          } else {
            rawCall
          }
        val result =
          if (mode == AgentMode.PLAN && !isToolAllowedInPlanMode(toolCall)) {
            recordBlockedPlanModeTool(toolCall)
          } else if (toolCall.requiresHitlApproval) {
            awaitAndRunHitlTool(project.id, toolCall)
          } else {
            executeSafeTool(project.id, toolCall, "Running ${toolCall.toolName}...")
          }
        executedCount++
        _loopState.value = AgentLoopState.Observing(toolCall.toolName, result.summary)
        pauseCheckpoint()
      }
      step++
    }

    val capSummary = "Reached max autonomous live-LLM turn limit ($executedCount tool executions)."
    val (tokens, ctxPct, latency) = estimateStats(_messages.value, capSummary, turnStartMs)
    _loopState.value = AgentLoopState.Completed(capSummary, executedCount)
    appendMessage(
      AgentMessage(
        id = nextId("done"),
        isAgent = true,
        timestamp = "DONE",
        body = capSummary,
        totalTokens = tokens,
        contextPercent = ctxPct,
        latencyMs = latency,
      )
    )
  }

  private fun isToolAllowedInPlanMode(toolCall: AgentToolCall): Boolean =
    when (toolCall) {
      is AgentToolCall.ReadFile,
      is AgentToolCall.ListDir,
      is AgentToolCall.QueryMarketSnapshot -> true
      is AgentToolCall.GitSync -> toolCall.action == GitSyncAction.STATUS
      is AgentToolCall.WriteFile -> {
        val fileName = toolCall.path.substringAfterLast('/')
        fileName.endsWith(".md", ignoreCase = true) ||
          fileName.equals("README", ignoreCase = true)
      }
      is AgentToolCall.DeleteFile,
      is AgentToolCall.CreateDir,
      is AgentToolCall.RunCommand -> false
    }

  private fun recordBlockedPlanModeTool(toolCall: AgentToolCall): ToolExecutionResult {
    val blockedCall = toolCall.withApprovalStatus(ApprovalStatus.REJECTED)
    val result =
      ToolExecutionResult(
        toolCallId = blockedCall.id,
        toolName = blockedCall.toolName,
        success = false,
        jsonPayload =
          """{"tool":"${JsonUtils.escape(blockedCall.toolName)}","status":"blocked_in_plan_mode","error":"Plan mode is read-only. Only inspection or Markdown documentation edits are permitted; switch to Build mode to modify code or run commands."}""",
        summary = "Blocked in Plan Mode (${blockedCall.toolName}): switch to Build Mode to modify code or run commands.",
      )
    appendMessage(
      AgentMessage(
        id = nextId("plan_block"),
        isAgent = true,
        timestamp = "PLAN",
        body = result.summary,
        toolCalls = listOf(blockedCall),
        toolResults = listOf(result),
      )
    )
    return result
  }

  private suspend fun executeSafeTool(
    projectId: String,
    toolCall: AgentToolCall,
    statusMessage: String,
  ): ToolExecutionResult {
    _loopState.value = AgentLoopState.ExecutingTool(toolCall.toolName, toolCall.schemaPayloadJson)
    val msgId = nextId("msg")
    appendMessage(
      AgentMessage(
        id = msgId,
        isAgent = true,
        timestamp = "TOOL",
        body = statusMessage,
        toolCalls = listOf(toolCall),
      )
    )
    pauseCheckpoint()
    val result = toolExecutor.dispatchToolCall(projectId, toolCall)
    attachToolResult(msgId, toolCall, result)
    return result
  }

  private suspend fun awaitAndRunHitlTool(
    projectId: String,
    initialToolCall: AgentToolCall,
  ): ToolExecutionResult {
    val msgId = nextId("hitl")

    if (_alwaysAllowGlobal.value || _autoAllowSession.value) {
      val autoReason = if (_alwaysAllowGlobal.value) "Always allow" else "Session auto-allow"
      val approvedCall = initialToolCall.withApprovalStatus(ApprovalStatus.APPROVED)
      appendMessage(
        AgentMessage(
          id = msgId,
          isAgent = true,
          timestamp = "AUTO",
          body = "Auto-approved '${approvedCall.toolName}' ($autoReason).",
          toolCalls = listOf(approvedCall),
        )
      )
      _loopState.value =
        AgentLoopState.ExecutingTool(approvedCall.toolName, approvedCall.schemaPayloadJson)
      pauseCheckpoint()
      val result = toolExecutor.dispatchToolCall(projectId, approvedCall)
      attachToolResult(msgId, approvedCall, result)
      return result
    }

    appendMessage(
      AgentMessage(
        id = msgId,
        isAgent = true,
        timestamp = "HITL",
        body = "Action '${initialToolCall.toolName}' requires Human-in-the-Loop approval before execution.",
        toolCalls = listOf(initialToolCall),
      )
    )

    val deferred = CompletableDeferred<HitlDecision>()
    pendingDeferred = deferred
    pendingToolId = initialToolCall.id
    _loopState.value =
      AgentLoopState.AwaitingApproval(
        toolCall = initialToolCall,
        detail = "Review summary for ${initialToolCall.toolName}",
      )

    val decision =
      try {
        deferred.await()
      } finally {
        pendingDeferred = null
        pendingToolId = null
      }

    currentCoroutineContext().ensureActive()

    return when (decision) {
      is HitlDecision.Approve,
      is HitlDecision.AutoAllowSession,
      is HitlDecision.AlwaysAllow -> {
        if (decision is HitlDecision.AutoAllowSession) {
          _autoAllowSession.value = true
        } else if (decision is HitlDecision.AlwaysAllow) {
          _alwaysAllowGlobal.value = true
        }
        val approvedCall = initialToolCall.withApprovalStatus(ApprovalStatus.APPROVED)
        updateToolCallInMessages(approvedCall)
        _loopState.value =
          AgentLoopState.ExecutingTool(approvedCall.toolName, approvedCall.schemaPayloadJson)
        pauseCheckpoint()
        val result = toolExecutor.dispatchToolCall(projectId, approvedCall)
        attachToolResult(msgId, approvedCall, result)
        result
      }

      is HitlDecision.EditAndApprove -> {
        val editedCall =
          if (initialToolCall is AgentToolCall.WriteFile) {
            initialToolCall.copy(
              proposedContent = decision.editedContent,
              diffPreview = emptyList(),
              editedByUser = true,
              approvalStatus = ApprovalStatus.APPROVED,
            )
          } else {
            initialToolCall.withApprovalStatus(ApprovalStatus.APPROVED)
          }
        updateToolCallInMessages(editedCall)
        _loopState.value =
          AgentLoopState.ExecutingTool(editedCall.toolName, editedCall.schemaPayloadJson)
        pauseCheckpoint()
        val result = toolExecutor.dispatchToolCall(projectId, editedCall)
        attachToolResult(msgId, editedCall, result)
        result
      }

      is HitlDecision.Reject -> {
        val rejectedCall =
          when (initialToolCall) {
            is AgentToolCall.WriteFile ->
              initialToolCall.copy(
                rejectionFeedback = decision.feedback,
                approvalStatus = ApprovalStatus.REJECTED,
              )
            is AgentToolCall.DeleteFile ->
              initialToolCall.copy(
                rejectionFeedback = decision.feedback,
                approvalStatus = ApprovalStatus.REJECTED,
              )
            is AgentToolCall.CreateDir ->
              initialToolCall.copy(
                rejectionFeedback = decision.feedback,
                approvalStatus = ApprovalStatus.REJECTED,
              )
            is AgentToolCall.RunCommand ->
              initialToolCall.copy(
                rejectionFeedback = decision.feedback,
                approvalStatus = ApprovalStatus.REJECTED,
              )
            is AgentToolCall.GitSync ->
              initialToolCall.copy(
                rejectionFeedback = decision.feedback,
                approvalStatus = ApprovalStatus.REJECTED,
              )
            else -> initialToolCall.withApprovalStatus(ApprovalStatus.REJECTED)
          }
        updateToolCallInMessages(rejectedCall)
        val rejectionJson =
          """{"tool":"${JsonUtils.escape(rejectedCall.toolName)}","status":"rejected_by_operator","feedback":"${JsonUtils.escape(decision.feedback)}"}"""
        val result =
          ToolExecutionResult(
            toolCallId = rejectedCall.id,
            toolName = rejectedCall.toolName,
            success = false,
            jsonPayload = rejectionJson,
            summary =
              if (decision.feedback.isBlank()) "Operator rejected ${rejectedCall.toolName}."
              else "Rejected ${rejectedCall.toolName} with feedback: \"${decision.feedback}\"",
          )
        attachToolResult(msgId, rejectedCall, result)
        result
      }
    }
  }

  private suspend fun selectTargetFilePath(projectId: String, prompt: String): String {
    val entries = fileRepository.listDir(projectId, ".", 6).getOrNull().orEmpty()
    val files = entries.filter { !it.isDirectory }.map { it.path }
    if (files.isEmpty()) return "README.md"

    val lower = prompt.lowercase()
    return files.firstOrNull { path -> lower.contains(path.substringAfterLast('/').lowercase()) }
      ?: files.firstOrNull {
        !it.contains(".test.", ignoreCase = true) &&
          (it.endsWith(".ts") || it.endsWith(".rs") || it.endsWith(".py") || it.endsWith(".kt"))
      }
      ?: files.firstOrNull { lower.contains("health") && it.contains("health", ignoreCase = true) }
      ?: files.first()
  }

  private suspend fun extractFailingFileFromOutput(
    projectId: String,
    jsonPayload: String,
  ): String? {
    val files =
      fileRepository.listDir(projectId, ".", 6).getOrNull().orEmpty().filter { !it.isDirectory }
    return files
      .filter { !it.path.contains(".test.", ignoreCase = true) }
      .firstOrNull { jsonPayload.contains(it.path) }
      ?.path
  }

  private suspend fun buildPlannedMutatingChain(
    project: ProjectContext,
    prompt: String,
    targetFilePath: String,
    currentContent: String,
  ): List<AgentToolCall> {
    val lower = prompt.lowercase()
    val actions = mutableListOf<AgentToolCall>()

    if (lower.contains("delete") || lower.contains("remove")) {
      actions.add(
        AgentToolCall.DeleteFile(
          id = nextId("tc"),
          path = targetFilePath,
          reason = "Operator requested removal of $targetFilePath",
          diffPreview = emptyList(),
          originalContent = currentContent,
        )
      )
      return actions
    }

    // Direct test/debug flow: run command first so non-zero exit triggers autonomous self-debugging
    if ((lower.contains("debug") || lower.contains("run test") || lower.startsWith("run ")) &&
      !lower.contains("harden")
    ) {
      actions.add(
        AgentToolCall.RunCommand(
          id = nextId("tc"),
          command =
            when (project.id) {
              "proj-cli" -> "cargo test --locked"
              "proj-k8s" -> "python3 audit/policy_check.py"
              else -> "npm test -- jwt_guard.test.ts"
            },
          workingDir = project.remotePath,
        )
      )
      return actions
    }

    if (lower.contains("script") || lower.contains("directory") || lower.contains("folder")) {
      val dirPath = "scripts"
      val dirExists =
        fileRepository.listDir(project.id, ".", 2).getOrNull()?.any { it.path == dirPath } == true
      if (!dirExists) {
        actions.add(
          AgentToolCall.CreateDir(
            id = nextId("tc"),
            path = dirPath,
            reason = "Create isolated scripts directory for verification helpers.",
          )
        )
      }
      val scriptPath = "$dirPath/verify_workspace.sh"
      val existingScript = fileRepository.readFile(project.id, scriptPath).getOrElse { "" }
      val proposedScript =
        """
        #!/usr/bin/env bash
        set -euo pipefail
        echo "[${project.name}] running sanitized verification check..."
        """.trimIndent() + "\n"
      actions.add(
        AgentToolCall.WriteFile(
          id = nextId("tc"),
          path = scriptPath,
          originalContent = existingScript,
          proposedContent = proposedScript,
          diffPreview = emptyList(),
          summary = "Create bash verification script in $scriptPath.",
        )
      )
      return actions
    }

    val proposedContent = synthesizePatchedContent(targetFilePath, currentContent, prompt)
    actions.add(
      AgentToolCall.WriteFile(
        id = nextId("tc"),
        path = targetFilePath,
        originalContent = currentContent,
        proposedContent = proposedContent,
        diffPreview = emptyList(),
        summary = "Update $targetFilePath based on task: \"$prompt\".",
      )
    )

    if (lower.contains("test") || lower.contains("run")) {
      actions.add(
        AgentToolCall.RunCommand(
          id = nextId("tc"),
          command =
            when (project.id) {
              "proj-cli" -> "cargo test --locked"
              "proj-k8s" -> "python3 audit/policy_check.py"
              else -> "npm test -- jwt_guard.test.ts"
            },
          workingDir = project.remotePath,
        )
      )
    }

    return actions
  }

  private fun buildRevisedWrite(
    rejected: AgentToolCall.WriteFile,
    feedback: String,
  ): AgentToolCall.WriteFile {
    val noteLine =
      when {
        rejected.path.endsWith(".py") || rejected.path.endsWith(".sh") ->
          "# Revised per operator feedback: $feedback"
        else -> "// Revised per operator feedback: $feedback"
      }
    val revisedContent = "$noteLine\n${rejected.proposedContent}"
    return AgentToolCall.WriteFile(
      id = nextId("tc"),
      path = rejected.path,
      originalContent = rejected.originalContent,
      proposedContent = revisedContent,
      diffPreview = emptyList(),
      summary = "Revised patch incorporating feedback: \"$feedback\".",
    )
  }

  private fun synthesizePatchedContent(
    path: String,
    currentContent: String,
    prompt: String,
  ): String {
    if (path.endsWith("jwt_guard.ts") && currentContent.contains("TODO: reject missing kid")) {
      return currentContent.replace(
        "// TODO: reject missing kid before cache lookup\n  const signingKey = jwksCache.getOrDefault(keyId);",
        "if (!keyId) {\n    throw new Error(\"MISSING_KID\");\n  }\n  const signingKey = await jwksCache.getStrict(keyId);",
      )
    }
    if (currentContent.isBlank()) {
      return "// Generated by ShellPilot for: $prompt\nexport const initialized = true;\n"
    }
    val commentPrefix = if (path.endsWith(".py") || path.endsWith(".sh")) "#" else "//"
    val annotation = "$commentPrefix [ShellPilot] Applied task: ${prompt.take(72)}"
    return if (currentContent.contains(annotation)) {
      currentContent
    } else {
      "$annotation\n$currentContent"
    }
  }

  private fun extractFeedback(jsonPayload: String): String {
    val match = Regex("\"feedback\":\"((?:\\\\.|[^\"])*)\"").find(jsonPayload)
    return match?.groupValues?.getOrNull(1)
      ?.replace("\\\"", "\"")
      ?.replace("\\n", "\n")
      ?.replace("\\\\", "\\")
      .orEmpty()
  }

  private suspend fun pauseCheckpoint() {
    currentCoroutineContext().ensureActive()
    if (stepDelayMs > 0) {
      delay(stepDelayMs)
    }
    currentCoroutineContext().ensureActive()
  }

  private fun appendMessage(message: AgentMessage) {
    _messages.update { it + message }
  }

  private fun upsertStreamingMessage(
    messageId: String,
    timestamp: String,
    body: String,
    reasoning: String? = null,
    totalTokens: Int? = null,
    contextPercent: Int? = null,
    latencyMs: Long? = null,
  ) {
    _messages.update { current ->
      val idx = current.indexOfFirst { it.id == messageId }
      if (idx >= 0) {
        current.toMutableList().apply {
          this[idx] =
            this[idx].copy(
              timestamp = timestamp,
              body = body,
              reasoning = reasoning ?: this[idx].reasoning,
              totalTokens = totalTokens ?: this[idx].totalTokens,
              contextPercent = contextPercent ?: this[idx].contextPercent,
              latencyMs = latencyMs ?: this[idx].latencyMs,
            )
        }
      } else {
        current +
          AgentMessage(
            id = messageId,
            isAgent = true,
            timestamp = timestamp,
            body = body,
            reasoning = reasoning,
            totalTokens = totalTokens,
            contextPercent = contextPercent,
            latencyMs = latencyMs,
          )
      }
    }
  }

  private fun extractReasoningAndBody(
    raw: String,
    thinkingEnabled: Boolean,
  ): Pair<String?, String> {
    val thinkRegex = Regex("<(?:think|thinking)>([\\s\\S]*?)</(?:think|thinking)>", RegexOption.IGNORE_CASE)
    val match = thinkRegex.find(raw)
    if (match != null) {
      val extracted = match.groupValues.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
      val cleaned = raw.replace(thinkRegex, "").trim().ifBlank { raw.trim() }
      return (if (thinkingEnabled) extracted else null) to cleaned
    }
    return null to raw
  }

  private fun estimateStats(
    conversation: List<AgentMessage>,
    replyBody: String,
    turnStartMs: Long,
  ): Triple<Int, Int, Long> {
    val totalChars = conversation.sumOf { it.body.length } + replyBody.length
    val tokens = (totalChars / 4).coerceAtLeast(16)
    val contextPct = ((tokens * 100) / 128000).coerceIn(1, 100)
    val latency = (System.currentTimeMillis() - turnStartMs).coerceAtLeast(12L)
    return Triple(tokens, contextPct, latency)
  }

  private fun removeMessageById(messageId: String) {
    _messages.update { current -> current.filterNot { it.id == messageId } }
  }

  private fun updateToolCallInMessages(updated: AgentToolCall) {
    _messages.update { current ->
      current.map { msg ->
        msg.copy(
          toolCalls = msg.toolCalls.map { tc -> if (tc.id == updated.id) updated else tc }
        )
      }
    }
  }

  private fun attachToolResult(
    messageId: String,
    updatedCall: AgentToolCall,
    result: ToolExecutionResult,
  ) {
    _messages.update { current ->
      current.map { msg ->
        if (msg.id == messageId) {
          msg.copy(
            toolCalls = listOf(updatedCall),
            toolResults = msg.toolResults + result,
          )
        } else {
          msg
        }
      }
    }
    if (result.success) {
      val mutatedPaths =
        when (updatedCall) {
          is AgentToolCall.WriteFile -> listOf(updatedCall.path)
          is AgentToolCall.DeleteFile -> listOf(updatedCall.path)
          is AgentToolCall.CreateDir -> listOf(updatedCall.path)
          is AgentToolCall.GitSync ->
            if (updatedCall.action == GitSyncAction.PULL) listOf(updatedCall.repoFullName) else emptyList()
          is AgentToolCall.RunCommand -> {
            val lowerCmd = updatedCall.command.lowercase()
            if (lowerCmd.contains("dev") ||
              lowerCmd.contains("start") ||
              lowerCmd.contains("serve") ||
              lowerCmd.contains("uvicorn") ||
              lowerCmd.contains("flask") ||
              lowerCmd.contains("streamlit") ||
              lowerCmd.contains("http.server") ||
              lowerCmd.contains("python")
            ) {
              listOf(updatedCall.command)
            } else {
              emptyList()
            }
          }
          else -> emptyList()
        }
      if (mutatedPaths.isNotEmpty()) {
        activeProjectForCallback?.let { proj ->
          onWorkspaceFilesMutated?.invoke(proj, mutatedPaths)
        }
      }
    }
  }

  private fun nextId(prefix: String): String = "$prefix-${idCounter.incrementAndGet()}"
}
