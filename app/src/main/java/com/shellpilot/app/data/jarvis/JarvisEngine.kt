package com.shellpilot.app.data.jarvis

import android.content.Context
import android.speech.tts.TextToSpeech
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisMessage
import com.shellpilot.app.domain.model.JarvisPermissionTier
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.repository.AgentLlmClient
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

class JarvisEngine(
  private val context: Context,
  private val llmClient: AgentLlmClient,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val appContext = context.applicationContext
  private var tts: TextToSpeech? = null
  private var isTtsInitialized = false

  private val _state = MutableStateFlow(JarvisState.IDLE)
  val state: StateFlow<JarvisState> = _state.asStateFlow()

  private val _messages = MutableStateFlow<List<JarvisMessage>>(
    listOf(
      JarvisMessage(
        id = UUID.randomUUID().toString(),
        isUser = false,
        text = "JARVIS online, Operator. I am ready to assist with planning, configuration, and workspace automation.",
        timestampLabel = "Just now",
        activityLabel = "Standing by",
      )
    )
  )
  val messages: StateFlow<List<JarvisMessage>> = _messages.asStateFlow()

  private val _config = MutableStateFlow(JarvisConfig())
  val config: StateFlow<JarvisConfig> = _config.asStateFlow()

  init {
    initTts()
  }

  private fun initTts() {
    tts = TextToSpeech(appContext) { status ->
      if (status == TextToSpeech.SUCCESS) {
        tts?.language = Locale.US
        isTtsInitialized = true
      }
    }
  }

  suspend fun processQuery(
    query: String,
    projectContext: ProjectContext,
    workspaceFiles: List<String>,
    config: JarvisConfig,
  ): JarvisMessage = withContext(ioDispatcher) {
    val userMsg = JarvisMessage(
      id = UUID.randomUUID().toString(),
      isUser = true,
      text = query,
      timestampLabel = "Now",
    )
    _messages.value = _messages.value + userMsg
    _state.value = JarvisState.THINKING

    val tier = classifyPermissionTier(query)
    val canAutoExecute = when (tier) {
      JarvisPermissionTier.BASIC -> true
      JarvisPermissionTier.MID -> config.autoExecuteMid
      JarvisPermissionTier.CRITICAL -> config.autoExecuteCritical
    }

    _state.value = JarvisState.EXECUTING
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

    val responseText = responseResult.getOrElse { err ->
      "I encountered an error connecting to the AI brain: ${err.localizedMessage ?: "Unknown error"}"
    }.assistantMessage

    val jarvisMsg = JarvisMessage(
      id = UUID.randomUUID().toString(),
      isUser = false,
      text = responseText,
      timestampLabel = "Now",
      activityLabel = "Completed request (${tier.label} tier)",
      permissionTierRequired = tier,
      isExecuted = canAutoExecute,
    )

    _messages.value = _messages.value + jarvisMsg
    _state.value = JarvisState.SPEAKING
    speak(responseText, config.speechRate)
    _state.value = JarvisState.IDLE

    jarvisMsg
  }

  private fun classifyPermissionTier(query: String): JarvisPermissionTier {
    val q = query.lowercase(Locale.US)
    return when {
      q.contains("build") || q.contains("deploy") || q.contains("execute") || q.contains("terminal") || q.contains("delete") -> JarvisPermissionTier.CRITICAL
      q.contains("config") || q.contains("search") || q.contains("plan") || q.contains("change") || q.contains("save") -> JarvisPermissionTier.MID
      else -> JarvisPermissionTier.BASIC
    }
  }

  fun speak(text: String, speechRate: Float = 1.0f) {
    if (isTtsInitialized) {
      tts?.setSpeechRate(speechRate)
      tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }
  }

  fun updateConfig(newConfig: JarvisConfig) {
    _config.value = newConfig
  }

  fun release() {
    tts?.stop()
    tts?.shutdown()
    tts = null
  }
}
