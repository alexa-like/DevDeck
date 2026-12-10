package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.repository.AgentLlmClient
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

enum class ProviderCompatibilityErrorKind(val title: String) {
  UNCONFIGURED_CLAUDE_PROVIDER("No compatible Claude provider"),
  UNSUPPORTED_PROTOCOL("Unsupported API protocol"),
  MISSING_AUTHENTICATION("Missing authentication"),
  INVALID_ENDPOINT("Invalid endpoint"),
  UNSUPPORTED_MODEL("Unsupported model"),
  CONNECTION_FAILURE("Connection failure"),
}

enum class AgentSessionState {
  IDLE,
  STARTING,
  RUNNING,
  AWAITING_APPROVAL,
  COMPLETED,
  CANCELLED,
  ERROR,
}

data class AgentSessionConfig(
  val project: ProjectContext,
  val chatId: String? = null,
  val mode: AgentMode = AgentMode.BUILD,
  val effort: AgentEffort = AgentEffort.MEDIUM,
  val thinkingEnabled: Boolean = true,
  val routingPreference: RoutingPreference = RoutingPreference.BALANCED,
  val webSearchEnabled: Boolean = false,
)

data class AgentSessionStatus(
  val engineId: String,
  val sessionId: String? = null,
  val chatId: String? = null,
  val projectId: String? = null,
  val state: AgentSessionState = AgentSessionState.IDLE,
  val providerSummary: String? = null,
  val detail: String? = null,
)

sealed interface AgentEngineEvent {
  data class StatusChanged(val status: AgentSessionStatus) : AgentEngineEvent
  data class LoopStateChanged(val state: AgentLoopState) : AgentEngineEvent
  data class MessageAppended(val message: AgentMessage) : AgentEngineEvent
  data class TextDelta(val messageId: String, val delta: String) : AgentEngineEvent
  data class Error(
    val kind: ProviderCompatibilityErrorKind?,
    val message: String,
  ) : AgentEngineEvent

  data class Completed(val summary: String, val stepsExecuted: Int) : AgentEngineEvent
}

/**
 * Common agent execution engine contract allowing ShellPilot to run both the
 * Claude Agent SDK engine and the existing multi-provider HTTPS/CLI engine behind
 * a unified session & event lifecycle.
 */
interface AgentEngine {
  val engineId: String

  suspend fun startSession(config: AgentSessionConfig): Result<AgentSessionStatus>

  suspend fun sendMessage(prompt: String): Result<Unit>

  fun streamEvents(): Flow<AgentEngineEvent>

  suspend fun cancelSession()

  suspend fun resumeSession(sessionId: String, config: AgentSessionConfig): Result<AgentSessionStatus>

  fun getSessionStatus(): AgentSessionStatus
}

/**
 * Adapter implementing [AgentEngine] over ShellPilot's existing multi-provider
 * execution pipeline ([AgentLlmClient] / [com.shellpilot.app.data.llm.ProviderModelRouter]),
 * preserving free keyless providers, OpenAI-compatible/Gemini BYOK keys, and CLI providers.
 */
class ExistingAgentEngine(
  private val llmClient: AgentLlmClient?,
  private val runner: suspend (config: AgentSessionConfig, prompt: String) -> Unit,
  private val onCancel: () -> Unit = {},
  dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AgentEngine {
  override val engineId: String = ENGINE_ID

  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val activeConfig = AtomicReference<AgentSessionConfig?>(null)
  private val activeJob = AtomicReference<Job?>(null)
  private val _status =
    MutableStateFlow(AgentSessionStatus(engineId = ENGINE_ID, state = AgentSessionState.IDLE))
  private val _events =
    MutableSharedFlow<AgentEngineEvent>(
      replay = 0,
      extraBufferCapacity = 64,
      onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

  override suspend fun startSession(config: AgentSessionConfig): Result<AgentSessionStatus> {
    if (llmClient != null && !llmClient.isConfigured()) {
      val msg =
        "Missing authentication: no API key or keyless route is ready for the selected provider."
      val errStatus =
        AgentSessionStatus(
          engineId = ENGINE_ID,
          chatId = config.chatId,
          projectId = config.project.id,
          state = AgentSessionState.ERROR,
          detail = msg,
        )
      _status.value = errStatus
      _events.tryEmit(AgentEngineEvent.StatusChanged(errStatus))
      _events.tryEmit(
        AgentEngineEvent.Error(ProviderCompatibilityErrorKind.MISSING_AUTHENTICATION, msg)
      )
      return Result.failure(IllegalStateException(msg))
    }
    val sessionId = config.chatId?.takeIf { it.isNotBlank() } ?: "existing-${UUID.randomUUID()}"
    activeConfig.set(config)
    val started =
      AgentSessionStatus(
        engineId = ENGINE_ID,
        sessionId = sessionId,
        chatId = config.chatId,
        projectId = config.project.id,
        state = AgentSessionState.IDLE,
        providerSummary = "Existing Multi-Provider Engine",
      )
    _status.value = started
    _events.tryEmit(AgentEngineEvent.StatusChanged(started))
    return Result.success(started)
  }

  override suspend fun sendMessage(prompt: String): Result<Unit> {
    val clean = prompt.trim()
    if (clean.isEmpty()) {
      return Result.failure(IllegalArgumentException("Prompt cannot be empty."))
    }
    val cfg =
      activeConfig.get()
        ?: return Result.failure(IllegalStateException("No active session. Call startSession() first."))

    activeJob.getAndSet(null)?.cancel()
    val running =
      _status.value.copy(
        state = AgentSessionState.RUNNING,
        detail = "Running via existing provider pipeline",
      )
    _status.value = running
    _events.tryEmit(AgentEngineEvent.StatusChanged(running))

    val job =
      scope.launch {
        try {
          runner(cfg, clean)
          val done = _status.value.copy(state = AgentSessionState.COMPLETED, detail = null)
          _status.value = done
          _events.tryEmit(AgentEngineEvent.StatusChanged(done))
          _events.tryEmit(AgentEngineEvent.Completed("Completed task via existing engine", 1))
        } catch (ce: CancellationException) {
          val cancelled =
            _status.value.copy(state = AgentSessionState.CANCELLED, detail = "Session cancelled.")
          _status.value = cancelled
          _events.tryEmit(AgentEngineEvent.StatusChanged(cancelled))
          throw ce
        } catch (t: Throwable) {
          val msg = t.message ?: "Existing agent execution failed."
          val errored = _status.value.copy(state = AgentSessionState.ERROR, detail = msg)
          _status.value = errored
          _events.tryEmit(AgentEngineEvent.StatusChanged(errored))
          _events.tryEmit(AgentEngineEvent.Error(null, msg))
        }
      }
    activeJob.set(job)
    job.join()
    return Result.success(Unit)
  }

  override fun streamEvents(): Flow<AgentEngineEvent> = _events.asSharedFlow()

  override suspend fun cancelSession() {
    onCancel()
    activeJob.getAndSet(null)?.cancel()
    val cancelled =
      _status.value.copy(state = AgentSessionState.CANCELLED, detail = "Session cancelled.")
    _status.value = cancelled
    _events.tryEmit(AgentEngineEvent.StatusChanged(cancelled))
  }

  override suspend fun resumeSession(
    sessionId: String,
    config: AgentSessionConfig,
  ): Result<AgentSessionStatus> {
    activeConfig.set(config)
    val resumed =
      AgentSessionStatus(
        engineId = ENGINE_ID,
        sessionId = sessionId.ifBlank { config.chatId ?: "existing-${UUID.randomUUID()}" },
        chatId = config.chatId,
        projectId = config.project.id,
        state = AgentSessionState.IDLE,
        providerSummary = "Existing Multi-Provider Engine",
      )
    _status.value = resumed
    _events.tryEmit(AgentEngineEvent.StatusChanged(resumed))
    return Result.success(resumed)
  }

  override fun getSessionStatus(): AgentSessionStatus = _status.value

  internal fun notifyExternalLoopState(state: AgentLoopState) {
    val sessionState =
      when (state) {
        is AgentLoopState.Idle -> AgentSessionState.IDLE
        is AgentLoopState.Thinking,
        is AgentLoopState.ExecutingTool,
        is AgentLoopState.Observing -> AgentSessionState.RUNNING
        is AgentLoopState.AwaitingApproval,
        is AgentLoopState.AwaitingConnectorApproval -> AgentSessionState.AWAITING_APPROVAL
        is AgentLoopState.Completed -> AgentSessionState.COMPLETED
        is AgentLoopState.Aborted -> AgentSessionState.CANCELLED
        is AgentLoopState.Error -> AgentSessionState.ERROR
      }
    val updated = _status.value.copy(state = sessionState)
    _status.value = updated
    _events.tryEmit(AgentEngineEvent.StatusChanged(updated))
    _events.tryEmit(AgentEngineEvent.LoopStateChanged(state))
  }

  companion object {
    const val ENGINE_ID = "existing-agent-engine"
  }
}
