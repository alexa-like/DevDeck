package com.shellpilot.app.data.jarvis

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisInputSource
import com.shellpilot.app.domain.model.JarvisMessage
import com.shellpilot.app.domain.model.JarvisPermissionGate
import com.shellpilot.app.domain.model.JarvisRequest
import com.shellpilot.app.domain.model.JarvisResponse
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.ToolExecutor
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

interface JarvisVoiceOutput {
  fun speak(text: String, speechRate: Float)
  fun stop()
  fun release()
}

interface JarvisSpeechInput {
  fun isAvailable(): Boolean
  fun startListening(
    onPartial: (String) -> Unit,
    onResult: (String) -> Unit,
    onError: (String) -> Unit,
  )
  fun stopListening()
  fun release()
}

class AndroidTtsVoiceOutput(context: Context) : JarvisVoiceOutput {
  private val appContext = context.applicationContext
  private var tts: TextToSpeech? = null
  @Volatile private var isReady = false
  @Volatile private var pendingSpeech: Pair<String, Float>? = null

  private fun ensureInitialized(): TextToSpeech? {
    tts?.let { return it }
    return runCatching {
      TextToSpeech(appContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
          tts?.language = Locale.US
          isReady = true
          pendingSpeech?.let { (text, rate) ->
            pendingSpeech = null
            speak(text, rate)
          }
        }
      }.also { tts = it }
    }.getOrNull()
  }

  override fun speak(text: String, speechRate: Float) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    val engine = ensureInitialized() ?: return
    if (!isReady) {
      pendingSpeech = clean to speechRate.coerceIn(0.5f, 2.0f)
      return
    }
    runCatching {
      engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
      engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }
  }

  override fun stop() {
    pendingSpeech = null
    runCatching { tts?.stop() }
  }

  override fun release() {
    pendingSpeech = null
    isReady = false
    runCatching {
      tts?.stop()
      tts?.shutdown()
    }
    tts = null
  }
}

class AndroidSpeechRecognizerInput(context: Context) : JarvisSpeechInput {
  private val appContext = context.applicationContext
  private val mainHandler = Handler(Looper.getMainLooper())
  private var recognizer: SpeechRecognizer? = null

  override fun isAvailable(): Boolean =
    runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

  override fun startListening(
    onPartial: (String) -> Unit,
    onResult: (String) -> Unit,
    onError: (String) -> Unit,
  ) {
    mainHandler.post {
      if (!isAvailable()) {
        onError("Speech recognition service is unavailable on this device.")
        return@post
      }
      runCatching {
        recognizer?.destroy()
        val instance = SpeechRecognizer.createSpeechRecognizer(appContext)
        recognizer = instance
        instance.setRecognitionListener(
          object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
              val reason =
                when (error) {
                  SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                  SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                  SpeechRecognizer.ERROR_NETWORK,
                  SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during speech recognition"
                  SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized"
                  SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                  else -> "Speech recognition error ($error)"
                }
              onError(reason)
            }

            override fun onResults(results: Bundle?) {
              val transcript =
                results
                  ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                  ?.firstOrNull()
                  .orEmpty()
                  .trim()
              if (transcript.isNotEmpty()) {
                onResult(transcript)
              } else {
                onError("No speech recognized")
              }
            }

            override fun onPartialResults(partialResults: Bundle?) {
              val partial =
                partialResults
                  ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                  ?.firstOrNull()
                  .orEmpty()
                  .trim()
              if (partial.isNotEmpty()) {
                onPartial(partial)
              }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
          }
        )
        val intent =
          Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
              RecognizerIntent.EXTRA_LANGUAGE_MODEL,
              RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
          }
        instance.startListening(intent)
      }.onFailure { err ->
        onError(err.localizedMessage ?: "Failed to start voice input")
      }
    }
  }

  override fun stopListening() {
    mainHandler.post {
      runCatching { recognizer?.stopListening() }
    }
  }

  override fun release() {
    mainHandler.post {
      runCatching { recognizer?.destroy() }
      recognizer = null
    }
  }
}

class JarvisEngine(
  context: Context,
  private val llmClient: AgentLlmClient,
  private val toolExecutor: ToolExecutor? = null,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  voiceOutput: JarvisVoiceOutput? = null,
  speechInput: JarvisSpeechInput? = null,
) {
  private val appContext = context.applicationContext
  private val voiceOut: JarvisVoiceOutput = voiceOutput ?: AndroidTtsVoiceOutput(appContext)
  private val speechIn: JarvisSpeechInput = speechInput ?: AndroidSpeechRecognizerInput(appContext)

  private val _state = MutableStateFlow(JarvisState.IDLE)
  val state: StateFlow<JarvisState> = _state.asStateFlow()

  private val _liveTranscript = MutableStateFlow("")
  val liveTranscript: StateFlow<String> = _liveTranscript.asStateFlow()

  private val _voiceError = MutableStateFlow<String?>(null)
  val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

  private val _messages = MutableStateFlow(
    listOf(
      JarvisMessage(
        id = UUID.randomUUID().toString(),
        isUser = false,
        text = "JARVIS online. Ready for workspace planning, diagnostics, and voice commands.",
        timestampLabel = "Ready",
        activityLabel = "Standing by",
      )
    )
  )
  val messages: StateFlow<List<JarvisMessage>> = _messages.asStateFlow()

  private val _config = MutableStateFlow(JarvisConfig())
  val config: StateFlow<JarvisConfig> = _config.asStateFlow()

  fun startVoiceInput(
    config: JarvisConfig,
    onTranscriptReady: (query: String, source: JarvisInputSource) -> Unit,
  ) {
    _voiceError.value = null
    _liveTranscript.value = ""
    _state.value = JarvisState.LISTENING
    speechIn.startListening(
      onPartial = { partial ->
        _liveTranscript.value = partial
      },
      onResult = { rawTranscript ->
        _liveTranscript.value = ""
        _state.value = JarvisState.IDLE
        val (wakeMatched, command) = extractWakeWordCommand(rawTranscript, config.wakeWordPhrase)
        val effectiveSource =
          if (config.wakeWordEnabled && wakeMatched) JarvisInputSource.WAKE_WORD
          else JarvisInputSource.VOICE
        val finalQuery = if (config.wakeWordEnabled && wakeMatched) command else rawTranscript.trim()
        if (finalQuery.isNotBlank()) {
          onTranscriptReady(finalQuery, effectiveSource)
        } else {
          _voiceError.value = "Wake word detected. Please speak your command."
        }
      },
      onError = { reason ->
        _liveTranscript.value = ""
        _voiceError.value = reason
        _state.value = JarvisState.IDLE
      },
    )
  }

  fun stopVoiceInput() {
    speechIn.stopListening()
    _liveTranscript.value = ""
    if (_state.value == JarvisState.LISTENING) {
      _state.value = JarvisState.IDLE
    }
  }

  fun clearVoiceError() {
    _voiceError.value = null
  }

  suspend fun processQuery(
    query: String,
    projectContext: ProjectContext,
    workspaceFiles: List<String>,
    config: JarvisConfig,
    source: JarvisInputSource = JarvisInputSource.TEXT,
  ): JarvisResponse = withContext(ioDispatcher) {
    val request = JarvisRequest(query = query.trim(), source = source)
    val userMsg = JarvisMessage(
      id = UUID.randomUUID().toString(),
      isUser = true,
      text = request.query,
      timestampLabel = "Now",
      inputSource = source,
    )
    _messages.value = _messages.value + userMsg
    _state.value = JarvisState.THINKING

    val conversation = _messages.value.map { m ->
      AgentMessage(
        id = m.id,
        isAgent = !m.isUser,
        body = m.text,
        timestamp = m.timestampLabel,
      )
    }

    val responseResult = llmClient.planNextTurn(
      project = projectContext,
      conversation = conversation,
      workspaceFiles = workspaceFiles,
      mode = AgentMode.BUILD,
      effort = AgentEffort.MEDIUM,
    )

    val turnResponse = responseResult.getOrNull()
    val plannedTools = turnResponse?.toolCalls.orEmpty()
    val baseText = responseResult.fold(
      onSuccess = { it.assistantMessage.ifBlank { "Plan prepared." } },
      onFailure = { err ->
        "Unable to reach the configured LLM provider: ${err.localizedMessage ?: "Unknown error"}"
      },
    )

    val gateResult = JarvisPermissionGate.evaluateTurn(request.query, plannedTools, config)

    var executedAutomatically = false
    var requiresConfirmation = false
    var finalText = baseText
    var activityLabel = "${gateResult.tier.label} tier"

    if (plannedTools.isNotEmpty()) {
      if (gateResult.isAutoApproved && toolExecutor != null) {
        _state.value = JarvisState.EXECUTING
        val executionSummaries = executePlannedTools(projectContext.id, plannedTools)
        executedAutomatically = true
        activityLabel = "Executed ${plannedTools.size} action(s) (${gateResult.tier.label} tier)"
        if (executionSummaries.isNotEmpty()) {
          finalText = "$baseText\n\nExecuted:\n${executionSummaries.joinToString("\n") { "• $it" }}"
        }
      } else if (!gateResult.isAutoApproved) {
        requiresConfirmation = true
        activityLabel = "Awaiting ${gateResult.tier.label} approval (${plannedTools.size} action(s))"
      } else {
        executedAutomatically = true
        activityLabel = "Planned (${gateResult.tier.label} tier)"
      }
    } else {
      executedAutomatically = gateResult.isAutoApproved
      activityLabel =
        if (gateResult.isAutoApproved) "Completed (${gateResult.tier.label} tier)"
        else "Confirmation required (${gateResult.tier.label} tier)"
    }

    val jarvisMsg = JarvisMessage(
      id = UUID.randomUUID().toString(),
      isUser = false,
      text = finalText,
      timestampLabel = "Now",
      activityLabel = activityLabel,
      permissionTierRequired = gateResult.tier,
      isExecuted = executedAutomatically,
      requiresApproval = requiresConfirmation,
      plannedToolCalls = plannedTools,
    )

    _messages.value = _messages.value + jarvisMsg
    if (config.voiceOutputEnabled) {
      _state.value = JarvisState.SPEAKING
      voiceOut.speak(finalText, config.speechRate)
    }
    _state.value = JarvisState.IDLE

    JarvisResponse(
      requestId = request.id,
      text = finalText,
      permissionTier = gateResult.tier,
      executedAutomatically = executedAutomatically,
      requiresConfirmation = requiresConfirmation,
      plannedToolCalls = plannedTools,
      activityLabel = activityLabel,
    )
  }

  suspend fun resolvePendingApproval(
    messageId: String,
    projectId: String,
    approve: Boolean,
    config: JarvisConfig,
  ): JarvisMessage? = withContext(ioDispatcher) {
    val target = _messages.value.firstOrNull { it.id == messageId } ?: return@withContext null
    if (!target.requiresApproval || target.approvalResolved) return@withContext target

    val updated =
      if (!approve) {
        target.copy(
          requiresApproval = false,
          approvalResolved = true,
          isExecuted = false,
          activityLabel = "Declined by operator",
        )
      } else {
        _state.value = JarvisState.EXECUTING
        val summaries =
          if (toolExecutor != null && target.plannedToolCalls.isNotEmpty()) {
            executePlannedTools(projectId, target.plannedToolCalls)
          } else {
            emptyList()
          }
        val nextText =
          if (summaries.isNotEmpty()) {
            "${target.text}\n\nExecuted:\n${summaries.joinToString("\n") { "• $it" }}"
          } else {
            target.text
          }
        _state.value = JarvisState.IDLE
        target.copy(
          text = nextText,
          requiresApproval = false,
          approvalResolved = true,
          isExecuted = true,
          activityLabel = "Approved and executed",
        )
      }

    _messages.value = _messages.value.map { if (it.id == messageId) updated else it }
    if (approve && config.voiceOutputEnabled) {
      _state.value = JarvisState.SPEAKING
      voiceOut.speak("Action approved and executed.", config.speechRate)
      _state.value = JarvisState.IDLE
    }
    updated
  }

  private suspend fun executePlannedTools(
    projectId: String,
    toolCalls: List<AgentToolCall>,
  ): List<String> {
    val executor = toolExecutor ?: return emptyList()
    return toolCalls.map { call ->
      val approvedCall = call.withApprovalStatus(ApprovalStatus.APPROVED)
      val result = executor.dispatchToolCall(projectId, approvedCall)
      if (result.success) {
        "${call.toolName}: ${result.summary}"
      } else {
        "${call.toolName} failed: ${result.summary}"
      }
    }
  }

  fun replayMessageAudio(messageId: String, config: JarvisConfig) {
    val msg = _messages.value.firstOrNull { it.id == messageId } ?: return
    _state.value = JarvisState.SPEAKING
    voiceOut.speak(msg.text, config.speechRate)
    _state.value = JarvisState.IDLE
  }

  fun speak(text: String, speechRate: Float = 1.0f) {
    voiceOut.speak(text, speechRate)
  }

  fun stopSpeaking() {
    voiceOut.stop()
    if (_state.value == JarvisState.SPEAKING) {
      _state.value = JarvisState.IDLE
    }
  }

  fun updateConfig(newConfig: JarvisConfig) {
    _config.value = newConfig
    if (!newConfig.voiceOutputEnabled) {
      voiceOut.stop()
    }
  }

  fun release() {
    speechIn.release()
    voiceOut.release()
  }

  companion object {
    fun extractWakeWordCommand(
      transcript: String,
      wakeWordPhrase: String = "hey jarvis",
    ): Pair<Boolean, String> {
      val trimmed = transcript.trim()
      val lower = trimmed.lowercase(Locale.US)
      val normalizedWake = wakeWordPhrase.trim().lowercase(Locale.US)
      if (normalizedWake.isEmpty()) return false to trimmed
      val idx = lower.indexOf(normalizedWake)
      if (idx < 0) return false to trimmed
      val afterWake = trimmed.substring(idx + normalizedWake.length)
        .trimStart(' ', ',', ':', ';', '-', '.')
        .trim()
      return true to afterWake
    }
  }
}
