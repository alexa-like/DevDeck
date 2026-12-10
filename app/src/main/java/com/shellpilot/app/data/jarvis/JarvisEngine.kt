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
import android.speech.tts.UtteranceProgressListener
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
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.ToolExecutor
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface JarvisVoiceOutput {
  fun speak(text: String, speechRate: Float)
  fun stop()
  fun release()
  fun isSpeaking(): Boolean = false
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
  @Volatile private var speakingNow = false

  private fun ensureInitialized(): TextToSpeech? {
    tts?.let { return it }
    return runCatching {
      TextToSpeech(appContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
          tts?.language = Locale.US
          tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
              override fun onStart(utteranceId: String?) {
                speakingNow = true
              }

              override fun onDone(utteranceId: String?) {
                speakingNow = false
              }

              @Deprecated("Deprecated in Java")
              override fun onError(utteranceId: String?) {
                speakingNow = false
              }

              override fun onError(utteranceId: String?, errorCode: Int) {
                speakingNow = false
              }
            }
          )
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
    speakingNow = true
    runCatching {
      engine.setSpeechRate(speechRate.coerceIn(0.5f, 2.0f))
      engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, UUID.randomUUID().toString())
    }.onFailure {
      speakingNow = false
    }
  }

  override fun stop() {
    pendingSpeech = null
    speakingNow = false
    runCatching { tts?.stop() }
  }

  override fun release() {
    pendingSpeech = null
    speakingNow = false
    isReady = false
    runCatching {
      tts?.stop()
      tts?.shutdown()
    }
    tts = null
  }

  override fun isSpeaking(): Boolean = speakingNow || (runCatching { tts?.isSpeaking == true }.getOrDefault(false))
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
        var settled = false
        instance.setRecognitionListener(
          object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
              if (settled) return
              settled = true
              val reason =
                when (error) {
                  SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                  SpeechRecognizer.ERROR_CLIENT -> "Speech client reset"
                  SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                  SpeechRecognizer.ERROR_NETWORK,
                  SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network error during speech recognition"
                  SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized"
                  SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy"
                  SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out"
                  else -> "Speech recognition error ($error)"
                }
              onError(reason)
            }

            override fun onResults(results: Bundle?) {
              if (settled) return
              settled = true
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
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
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

  private val _providerConfigs = MutableStateFlow<List<SavedProviderConfig>>(emptyList())

  private val _isContinuousWakeActive = MutableStateFlow(false)
  val isContinuousWakeActive: StateFlow<Boolean> = _isContinuousWakeActive.asStateFlow()

  private var wakeLoopScope: CoroutineScope? = null
  private var wakeLoopJob: Job? = null
  @Volatile private var awaitingFollowUpUntilMs: Long = 0L

  fun updateProviderConfigs(providers: List<SavedProviderConfig>) {
    _providerConfigs.value = providers
  }

  fun startVoiceInput(
    config: JarvisConfig,
    onTranscriptReady: (query: String, source: JarvisInputSource) -> Unit,
  ) {
    _config.value = config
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

  fun startContinuousWakeListening(
    config: JarvisConfig,
    onWakeCommand: (query: String, source: JarvisInputSource) -> Unit,
  ) {
    _config.value = config
    wakeLoopJob?.cancel()
    wakeLoopScope?.cancel()
    val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    wakeLoopScope = scope
    _isContinuousWakeActive.value = true
    _voiceError.value = null

    wakeLoopJob =
      scope.launch {
        try {
          while (isActive && _isContinuousWakeActive.value) {
            val activeConfig = _config.value
            if (!activeConfig.isEnabled || (!activeConfig.wakeWordEnabled && !activeConfig.backgroundListeningEnabled)) {
              delay(400L)
              continue
            }
            if (
              _state.value == JarvisState.THINKING ||
              _state.value == JarvisState.EXECUTING ||
              _state.value == JarvisState.SPEAKING ||
              voiceOut.isSpeaking()
            ) {
              delay(300L)
              continue
            }

            val captureResult = CompletableDeferred<Pair<String?, String?>>()
            _liveTranscript.value = ""
            _state.value = JarvisState.LISTENING
            speechIn.startListening(
              onPartial = { partial ->
                _liveTranscript.value = partial
              },
              onResult = { transcript ->
                captureResult.complete(transcript to null)
              },
              onError = { reason ->
                captureResult.complete(null to reason)
              },
            )

            val (transcript, errorReason) = captureResult.await()
            _liveTranscript.value = ""
            if (_state.value == JarvisState.LISTENING) {
              _state.value = JarvisState.IDLE
            }

            if (transcript != null) {
              val latestConfig = _config.value
              val (wakeMatched, command) =
                extractWakeWordCommand(transcript, latestConfig.wakeWordPhrase)
              val inFollowUpWindow = System.currentTimeMillis() <= awaitingFollowUpUntilMs

              when {
                wakeMatched && command.isNotBlank() -> {
                  awaitingFollowUpUntilMs = 0L
                  _voiceError.value = null
                  onWakeCommand(command, JarvisInputSource.WAKE_WORD)
                  delay(450L)
                }
                wakeMatched && command.isBlank() -> {
                  awaitingFollowUpUntilMs = System.currentTimeMillis() + FOLLOW_UP_WINDOW_MS
                  _voiceError.value = null
                  if (latestConfig.voiceOutputEnabled) {
                    _state.value = JarvisState.SPEAKING
                    voiceOut.speak("Yes?", latestConfig.speechRate)
                    delay(650L)
                    if (_state.value == JarvisState.SPEAKING) {
                      _state.value = JarvisState.IDLE
                    }
                  } else {
                    delay(200L)
                  }
                }
                !latestConfig.wakeWordEnabled || inFollowUpWindow -> {
                  awaitingFollowUpUntilMs = 0L
                  _voiceError.value = null
                  val source =
                    if (latestConfig.wakeWordEnabled) JarvisInputSource.WAKE_WORD
                    else JarvisInputSource.VOICE
                  val trimmed = transcript.trim()
                  if (trimmed.isNotBlank()) {
                    onWakeCommand(trimmed, source)
                    delay(450L)
                  }
                }
                else -> {
                  delay(200L)
                }
              }
            } else if (errorReason != null) {
              if (isFatalVoiceError(errorReason)) {
                _voiceError.value = errorReason
                _isContinuousWakeActive.value = false
                break
              } else if (isTransientVoiceError(errorReason)) {
                _voiceError.value = null
                val backoff =
                  if (errorReason.contains("busy", ignoreCase = true)) 900L else 350L
                delay(backoff)
              } else {
                _voiceError.value = errorReason
                delay(1_500L)
              }
            }
          }
        } catch (_: CancellationException) {
          // Stopped cleanly
        } finally {
          speechIn.stopListening()
          _liveTranscript.value = ""
          if (_state.value == JarvisState.LISTENING) {
            _state.value = JarvisState.IDLE
          }
          _isContinuousWakeActive.value = false
        }
      }
  }

  fun stopContinuousWakeListening() {
    _isContinuousWakeActive.value = false
    awaitingFollowUpUntilMs = 0L
    wakeLoopJob?.cancel()
    wakeLoopJob = null
    wakeLoopScope?.cancel()
    wakeLoopScope = null
    stopVoiceInput()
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
    _config.value = config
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

    val selectionOverride = config.resolveModelSelection(_providerConfigs.value)
    val responseResult = llmClient.planNextTurnWithSelection(
      project = projectContext,
      conversation = conversation,
      workspaceFiles = workspaceFiles,
      mode = AgentMode.BUILD,
      effort = AgentEffort.MEDIUM,
      selectionOverride = selectionOverride,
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
    if (!newConfig.isEnabled || !newConfig.wakeWordEnabled || !newConfig.backgroundListeningEnabled) {
      if (_isContinuousWakeActive.value) {
        stopContinuousWakeListening()
      }
    }
  }

  fun release() {
    stopContinuousWakeListening()
    speechIn.release()
    voiceOut.release()
  }

  companion object {
    private const val FOLLOW_UP_WINDOW_MS = 10_000L

    private val DEFAULT_WAKE_VARIANTS_REGEX =
      Regex("""\b(?:hey|hi|ok|okay|a)[,\s]+jarv(?:is|as|es)\b""", RegexOption.IGNORE_CASE)

    internal fun isTransientVoiceError(reason: String): Boolean =
      reason.equals("No speech recognized", ignoreCase = true) ||
        reason.equals("Listening timed out", ignoreCase = true) ||
        reason.equals("Speech recognizer busy", ignoreCase = true) ||
        reason.equals("Speech client reset", ignoreCase = true)

    internal fun isFatalVoiceError(reason: String): Boolean =
      reason.contains("permission", ignoreCase = true) ||
        reason.contains("unavailable", ignoreCase = true)

    fun extractWakeWordCommand(
      transcript: String,
      wakeWordPhrase: String = "hey jarvis",
    ): Pair<Boolean, String> {
      val trimmed = transcript.trim()
      val lower = trimmed.lowercase(Locale.US)
      val normalizedWake = wakeWordPhrase.trim().lowercase(Locale.US)
      if (normalizedWake.isEmpty()) return false to trimmed

      val exactIdx = lower.indexOf(normalizedWake)
      if (exactIdx >= 0) {
        val afterWake =
          trimmed
            .substring(exactIdx + normalizedWake.length)
            .trimStart(' ', ',', ':', ';', '-', '.', '!', '?')
            .trim()
        return true to afterWake
      }

      if (normalizedWake == "hey jarvis") {
        val variantMatch = DEFAULT_WAKE_VARIANTS_REGEX.find(trimmed)
        if (variantMatch != null) {
          val afterWake =
            trimmed
              .substring(variantMatch.range.last + 1)
              .trimStart(' ', ',', ':', ';', '-', '.', '!', '?')
              .trim()
          return true to afterWake
        }
      }

      return false to trimmed
    }
  }
}
