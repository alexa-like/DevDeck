package com.shellpilot.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.jarvis.JarvisEngine
import com.shellpilot.app.data.jarvis.JarvisSpeechInput
import com.shellpilot.app.data.jarvis.JarvisVoiceOutput
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisInputSource
import com.shellpilot.app.domain.model.JarvisMessage
import com.shellpilot.app.domain.model.JarvisPermissionGate
import com.shellpilot.app.domain.model.JarvisPermissionTier
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.LlmTurnResponse
import com.shellpilot.app.domain.repository.ToolExecutor
import com.shellpilot.app.presentation.shell.components.JarvisChatOverlay
import com.shellpilot.app.presentation.shell.components.JarvisFloatingHud
import com.shellpilot.app.presentation.shell.components.JarvisSettingsPane
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
class JarvisAssistantTest {

  @get:Rule val composeRule = createComposeRule()

  private val testProject =
    ProjectContext(
      id = "jarvis-proj",
      name = "shellpilot-core",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/shellpilot-core",
    )

  private class FakeLlmClient(
    private val nextResponse: (List<AgentMessage>) -> LlmTurnResponse,
  ) : AgentLlmClient {
    var lastSelectionOverride: com.shellpilot.app.domain.model.ChatModelSelection? = null

    override suspend fun isConfigured(): Boolean = true

    override suspend fun testConnection(): Result<String> = Result.success("ok")

    override suspend fun planNextTurn(
      project: ProjectContext,
      conversation: List<AgentMessage>,
      workspaceFiles: List<String>,
      mode: AgentMode,
      effort: AgentEffort,
      onTokenDelta: (String) -> Unit,
    ): Result<LlmTurnResponse> = Result.success(nextResponse(conversation))

    override suspend fun planNextTurnWithSelection(
      project: ProjectContext,
      conversation: List<AgentMessage>,
      workspaceFiles: List<String>,
      mode: AgentMode,
      effort: AgentEffort,
      selectionOverride: com.shellpilot.app.domain.model.ChatModelSelection?,
      onTokenDelta: (String) -> Unit,
    ): Result<LlmTurnResponse> {
      lastSelectionOverride = selectionOverride
      return planNextTurn(project, conversation, workspaceFiles, mode, effort, onTokenDelta)
    }
  }

  private class RecordingToolExecutor : ToolExecutor {
    val executedCalls = mutableListOf<AgentToolCall>()

    override suspend fun dispatchToolCall(
      projectId: String,
      toolCall: AgentToolCall,
    ): ToolExecutionResult {
      executedCalls += toolCall
      return ToolExecutionResult(
        toolCallId = toolCall.id,
        toolName = toolCall.toolName,
        success = true,
        jsonPayload = """{"ok":true}""",
        summary = "Completed ${toolCall.toolName}",
      )
    }
  }

  private class RecordingVoiceOutput : JarvisVoiceOutput {
    val spokenEntries = mutableListOf<Pair<String, Float>>()
    var stopCount = 0

    override fun speak(text: String, speechRate: Float) {
      spokenEntries += text to speechRate
    }

    override fun stop() {
      stopCount++
    }

    override fun release() = Unit
  }

  private class FakeSpeechInput : JarvisSpeechInput {
    var onPartialCb: ((String) -> Unit)? = null
    var onResultCb: ((String) -> Unit)? = null
    var onErrorCb: ((String) -> Unit)? = null
    var stopCount = 0

    override fun isAvailable(): Boolean = true

    override fun startListening(
      onPartial: (String) -> Unit,
      onResult: (String) -> Unit,
      onError: (String) -> Unit,
    ) {
      onPartialCb = onPartial
      onResultCb = onResult
      onErrorCb = onError
    }

    override fun stopListening() {
      stopCount++
    }

    override fun release() = Unit
  }

  @Test
  fun `permission gate classifies queries and tool calls across all three tiers`() {
    assertEquals(JarvisPermissionTier.BASIC, JarvisPermissionGate.classifyQuery("Check workspace status"))
    assertEquals(JarvisPermissionTier.MID, JarvisPermissionGate.classifyQuery("Search configuration notes"))
    assertEquals(JarvisPermissionTier.CRITICAL, JarvisPermissionGate.classifyQuery("Run terminal build now"))

    assertEquals(
      JarvisPermissionTier.BASIC,
      JarvisPermissionGate.classifyToolCall(AgentToolCall.ReadFile(id = "1", path = "README.md")),
    )
    assertEquals(
      JarvisPermissionTier.MID,
      JarvisPermissionGate.classifyToolCall(
        AgentToolCall.CreateDir(id = "2", path = "docs", reason = "Organize docs")
      ),
    )
    assertEquals(
      JarvisPermissionTier.CRITICAL,
      JarvisPermissionGate.classifyToolCall(
        AgentToolCall.RunCommand(id = "3", command = "ls -la", workingDir = ".")
      ),
    )
    assertEquals(
      JarvisPermissionTier.MID,
      JarvisPermissionGate.classifyToolCall(
        AgentToolCall.GitSync(id = "4", action = GitSyncAction.PULL, repoFullName = "org/repo")
      ),
    )
    assertEquals(
      JarvisPermissionTier.CRITICAL,
      JarvisPermissionGate.classifyToolCall(
        AgentToolCall.Extension(
          id = "5",
          toolName = "deploy_service",
          argumentsJson = "{}",
          riskLevel = ToolRiskLevel.DESTRUCTIVE,
        )
      ),
    )

    val config = JarvisConfig(autoExecuteMid = true, autoExecuteCritical = false)
    val midGate =
      JarvisPermissionGate.evaluateTurn(
        query = "Check folder",
        toolCalls = listOf(AgentToolCall.CreateDir(id = "d1", path = "logs", reason = "Logs")),
        config = config,
      )
    assertEquals(JarvisPermissionTier.MID, midGate.tier)
    assertTrue(midGate.isAutoApproved)

    val criticalGate =
      JarvisPermissionGate.evaluateTurn(
        query = "Check folder",
        toolCalls = listOf(AgentToolCall.RunCommand(id = "c1", command = "gradle test", workingDir = ".")),
        config = config,
      )
    assertEquals(JarvisPermissionTier.CRITICAL, criticalGate.tier)
    assertFalse(criticalGate.isAutoApproved)
  }

  @Test
  fun `wake word command extraction strips configured wake phrase and phonetic variants cleanly`() {
    val (matched, command) =
      JarvisEngine.extractWakeWordCommand("Hey JARVIS, run diagnostics on workspace", "hey jarvis")
    assertTrue(matched)
    assertEquals("run diagnostics on workspace", command)

    val (variantMatched, variantCmd) =
      JarvisEngine.extractWakeWordCommand("Okay Jarvas! Check git status", "hey jarvis")
    assertTrue(variantMatched)
    assertEquals("Check git status", variantCmd)

    val (unmatched, raw) = JarvisEngine.extractWakeWordCommand("show recent notes", "hey jarvis")
    assertFalse(unmatched)
    assertEquals("show recent notes", raw)
  }

  @Test
  fun `jarvis defaults to global auto and honors independent model selection override`() = runBlocking {
    val defaultConfig = JarvisConfig()
    assertEquals("global_auto", defaultConfig.modelSelectionSerialized)
    assertFalse(defaultConfig.backgroundListeningEnabled)

    val app = ApplicationProvider.getApplicationContext<Application>()
    val llm = FakeLlmClient {
      LlmTurnResponse("Done", emptyList(), LlmProviderType.OPENAI_COMPATIBLE, "kilo-auto/free")
    }
    val engine = JarvisEngine(context = app, llmClient = llm, ioDispatcher = Dispatchers.Unconfined)
    val kiloProvider =
      com.shellpilot.app.domain.model.SavedProviderConfig(
        providerId = "kilo-gateway-free",
        displayName = "Kilo Gateway (Free)",
        slug = "kilo-gateway-free",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://ai-gateway.kilo.ai/api/v1",
        keystoreAlias = "byok_kilo_gateway_free",
        defaultModel = "kilo-auto/free",
        enabledModelIds = listOf("kilo-auto/free"),
        requiresApiKey = false,
      )
    engine.updateProviderConfigs(listOf(kiloProvider))

    engine.processQuery(
      query = "Hello JARVIS",
      projectContext = testProject,
      workspaceFiles = emptyList(),
      config = defaultConfig,
    )
    assertEquals(
      com.shellpilot.app.domain.model.ChatModelSelection.GlobalAuto,
      llm.lastSelectionOverride,
    )

    engine.processQuery(
      query = "Use Kilo",
      projectContext = testProject,
      workspaceFiles = emptyList(),
      config = defaultConfig.copy(modelSelectionSerialized = "specific:kilo-gateway-free:kilo-auto/free"),
    )
    assertEquals(
      com.shellpilot.app.domain.model.ChatModelSelection.SpecificModel(
        "kilo-gateway-free",
        "Kilo Gateway (Free)",
        "kilo-auto/free",
      ),
      llm.lastSelectionOverride,
    )
  }

  @Test
  fun `engine auto-executes pre-approved mid tier and gates critical tier until approved`() = runBlocking {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val executor = RecordingToolExecutor()
    val voiceOut = RecordingVoiceOutput()
    val midTool = AgentToolCall.CreateDir(id = "mid-1", path = "notes", reason = "Create notes folder")
    val criticalTool =
      AgentToolCall.RunCommand(id = "crit-1", command = "npm run build", workingDir = ".")

    var nextTools: List<AgentToolCall> = listOf(midTool)
    val llm = FakeLlmClient {
      LlmTurnResponse(
        assistantMessage = "Ready to run plan.",
        toolCalls = nextTools,
        providerUsed = LlmProviderType.GEMINI,
        modelUsed = "gemini-2.5-flash",
      )
    }

    val engine =
      JarvisEngine(
        context = app,
        llmClient = llm,
        toolExecutor = executor,
        ioDispatcher = Dispatchers.Unconfined,
        voiceOutput = voiceOut,
        speechInput = FakeSpeechInput(),
      )

    val config = JarvisConfig(autoExecuteMid = true, autoExecuteCritical = false, speechRate = 1.25f)
    val autoResponse =
      engine.processQuery(
        query = "Create a notes directory",
        projectContext = testProject,
        workspaceFiles = listOf("README.md"),
        config = config,
      )
    assertTrue(autoResponse.executedAutomatically)
    assertFalse(autoResponse.requiresConfirmation)
    assertEquals(1, executor.executedCalls.size)
    assertEquals(ApprovalStatus.APPROVED, executor.executedCalls.first().approvalStatus)
    assertEquals(1, voiceOut.spokenEntries.size)
    assertEquals(1.25f, voiceOut.spokenEntries.first().second, 0.001f)

    // Critical tier should gate instead of executing immediately
    nextTools = listOf(criticalTool)
    val gatedResponse =
      engine.processQuery(
        query = "Run production build",
        projectContext = testProject,
        workspaceFiles = listOf("README.md"),
        config = config,
      )
    assertFalse(gatedResponse.executedAutomatically)
    assertTrue(gatedResponse.requiresConfirmation)
    assertEquals(1, executor.executedCalls.size)

    val pendingMessage = engine.messages.value.last()
    assertTrue(pendingMessage.requiresApproval)

    val resolved =
      engine.resolvePendingApproval(
        messageId = pendingMessage.id,
        projectId = testProject.id,
        approve = true,
        config = config.copy(voiceOutputEnabled = false),
      )
    assertTrue(resolved?.isExecuted == true)
    assertTrue(resolved?.approvalResolved == true)
    assertEquals(2, executor.executedCalls.size)
  }

  @Test
  fun `voice input transitions HUD state, captures wake-word query, and handles errors`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val speechIn = FakeSpeechInput()
    val voiceOut = RecordingVoiceOutput()
    val llm = FakeLlmClient {
      LlmTurnResponse(
        assistantMessage = "Ok",
        toolCalls = emptyList(),
        providerUsed = LlmProviderType.GEMINI,
        modelUsed = "gemini-2.5-flash",
      )
    }
    val engine =
      JarvisEngine(
        context = app,
        llmClient = llm,
        ioDispatcher = Dispatchers.Unconfined,
        voiceOutput = voiceOut,
        speechInput = speechIn,
      )

    var capturedQuery = ""
    var capturedSource: JarvisInputSource? = null
    engine.startVoiceInput(JarvisConfig(wakeWordEnabled = true, wakeWordPhrase = "hey jarvis")) { q, src ->
      capturedQuery = q
      capturedSource = src
    }
    assertEquals(JarvisState.LISTENING, engine.state.value)

    speechIn.onPartialCb?.invoke("hey jarvis list")
    assertEquals("hey jarvis list", engine.liveTranscript.value)

    speechIn.onResultCb?.invoke("Hey JARVIS, list open tasks")
    assertEquals("list open tasks", capturedQuery)
    assertEquals(JarvisInputSource.WAKE_WORD, capturedSource)
    assertEquals(JarvisState.IDLE, engine.state.value)

    engine.startVoiceInput(JarvisConfig()) { _, _ -> }
    speechIn.onErrorCb?.invoke("No speech recognized")
    assertEquals("No speech recognized", engine.voiceError.value)
    assertEquals(JarvisState.IDLE, engine.state.value)
  }

  @Test
  fun `floating HUD renders circular icon and reflects all Jarvis states and alert badge`() {
    var activeState by androidx.compose.runtime.mutableStateOf(JarvisState.IDLE)
    var hasAlert by androidx.compose.runtime.mutableStateOf(false)
    composeRule.setContent {
      ShellPilotTheme {
        JarvisFloatingHud(
          jarvisState = activeState,
          hasAlertBadge = hasAlert,
          onClick = {},
        )
      }
    }

    composeRule.onNodeWithTag("jarvis_floating_hud")
      .assertIsDisplayed()
      .assertContentDescriptionEquals("JARVIS")
    composeRule.onNodeWithTag("jarvis_hud_status_dot").assertDoesNotExist()

    composeRule.runOnIdle { activeState = JarvisState.LISTENING }
    composeRule.onNodeWithTag("jarvis_floating_hud")
      .assertContentDescriptionEquals("Listening...")
    composeRule.onNodeWithTag("jarvis_hud_status_dot").assertIsDisplayed()

    composeRule.runOnIdle { activeState = JarvisState.THINKING }
    composeRule.onNodeWithTag("jarvis_floating_hud")
      .assertContentDescriptionEquals("Reasoning...")

    composeRule.runOnIdle { activeState = JarvisState.SPEAKING }
    composeRule.onNodeWithTag("jarvis_floating_hud")
      .assertContentDescriptionEquals("Speaking...")

    composeRule.runOnIdle {
      activeState = JarvisState.EXECUTING
      hasAlert = true
    }
    composeRule.onNodeWithTag("jarvis_floating_hud")
      .assertContentDescriptionEquals("Executing plan...")
    composeRule.onNodeWithTag("jarvis_hud_status_dot").assertIsDisplayed()
  }

  @Test
  fun `chat overlay renders Gemini-style bubbles, audio replay, and inline approvals`() {
    var sentQuery = ""
    var replayedId = ""
    var approvedPair: Pair<String, Boolean>? = null
    val pendingMsg =
      JarvisMessage(
        id = "msg-pending",
        isUser = false,
        text = "Ready to run build command.",
        timestampLabel = "Now",
        activityLabel = "Awaiting Critical approval",
        permissionTierRequired = JarvisPermissionTier.CRITICAL,
        requiresApproval = true,
      )

    composeRule.setContent {
      ShellPilotTheme {
        JarvisChatOverlay(
          isOpen = true,
          jarvisState = JarvisState.IDLE,
          messages = listOf(pendingMsg),
          voiceOutputEnabled = true,
          liveTranscript = "",
          voiceError = null,
          onClose = {},
          onSendQuery = { sentQuery = it },
          onToggleVoiceInput = {},
          onToggleVoiceOutput = {},
          onReplayAudio = { replayedId = it },
          onResolveApproval = { id, approve -> approvedPair = id to approve },
          onPermissionDenied = {},
        )
      }
    }

    composeRule.onNodeWithTag("jarvis_chat_overlay").assertIsDisplayed()
    composeRule.onNodeWithText("Ready to run build command.").assertIsDisplayed()
    composeRule.onNodeWithTag("jarvis_replay_audio_msg-pending").performClick()
    assertEquals("msg-pending", replayedId)

    composeRule.onNodeWithTag("jarvis_approve_msg-pending").performClick()
    assertEquals("msg-pending" to true, approvedPair)

    composeRule.onNodeWithTag("jarvis_input_field").performTextInput("Check git status")
    composeRule.onNodeWithTag("jarvis_send_btn").performClick()
    assertEquals("Check git status", sentQuery)
  }

  @Test
  fun `settings pane updates wake word, speech output, and permission tier toggles`() {
    var latestConfig = JarvisConfig()
    composeRule.setContent {
      ShellPilotTheme {
        JarvisSettingsPane(
          config = latestConfig,
          onUpdateConfig = { latestConfig = it },
        )
      }
    }

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_voice_output_switch"))
    composeRule.onNodeWithTag("jarvis_voice_output_switch").performClick()
    assertFalse(latestConfig.voiceOutputEnabled)

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_auto_critical_switch"))
    composeRule.onNodeWithTag("jarvis_auto_critical_switch").performClick()
    assertTrue(latestConfig.autoExecuteCritical)

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_model_selector_button"))
    composeRule.onNodeWithTag("jarvis_model_selector_button").assertIsDisplayed()

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_background_listening_switch"))
    composeRule.onNodeWithTag("jarvis_background_listening_switch").assertIsDisplayed()

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_background_agent_switch"))
    composeRule.onNodeWithTag("jarvis_background_agent_switch").performClick()
    assertFalse(latestConfig.backgroundAgentExecutionEnabled)

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_system_overlay_switch"))
    composeRule.onNodeWithTag("jarvis_system_overlay_switch").performClick()
    assertFalse(latestConfig.systemOverlayEnabled)

    composeRule.onNodeWithTag("jarvis_settings_pane").performScrollToNode(hasTestTag("jarvis_default_assistant_button"))
    composeRule.onNodeWithTag("jarvis_default_assistant_button").assertIsDisplayed()
  }

  @Test
  fun `continuous wake loop restarts after transient silence and dispatches bare follow-up commands`() = runBlocking {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val speechIn = FakeSpeechInput()
    val voiceOut = RecordingVoiceOutput()
    val llm = FakeLlmClient { LlmTurnResponse("Ok", emptyList(), LlmProviderType.GEMINI, "gemini-2.5-flash") }
    val engine =
      JarvisEngine(
        context = app,
        llmClient = llm,
        ioDispatcher = Dispatchers.Unconfined,
        voiceOutput = voiceOut,
        speechInput = speechIn,
      )
    val captured = mutableListOf<Pair<String, JarvisInputSource>>()
    val config = JarvisConfig(wakeWordEnabled = true, backgroundListeningEnabled = true)

    engine.startContinuousWakeListening(config) { q, src ->
      captured += q to src
    }
    kotlinx.coroutines.delay(50)
    assertTrue(engine.isContinuousWakeActive.value)

    // Transient silence must NOT surface a voice error
    speechIn.onErrorCb?.invoke("No speech recognized")
    kotlinx.coroutines.delay(500)
    assertEquals(null, engine.voiceError.value)
    assertTrue(engine.isContinuousWakeActive.value)

    // Bare wake phrase prompts "Yes?" and opens follow-up window
    speechIn.onResultCb?.invoke("Hey Jarvis")
    kotlinx.coroutines.delay(800)
    assertTrue(voiceOut.spokenEntries.any { it.first == "Yes?" })

    // Next phrase runs as WAKE_WORD without needing wake phrase again
    speechIn.onResultCb?.invoke("run diagnostics")
    kotlinx.coroutines.delay(150)
    assertEquals(listOf("run diagnostics" to JarvisInputSource.WAKE_WORD), captured)

    engine.stopContinuousWakeListening()
    assertFalse(engine.isContinuousWakeActive.value)
  }
}
