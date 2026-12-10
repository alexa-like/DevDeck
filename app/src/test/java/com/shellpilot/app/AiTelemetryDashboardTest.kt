package com.shellpilot.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.shellpilot.app.data.llm.ModelHealthSnapshot
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.llm.ProviderHttpException
import com.shellpilot.app.data.llm.ProviderUsageSnapshot
import com.shellpilot.app.data.llm.RoutedCandidate
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.components.AgentMetricsDashboardScreen
import com.shellpilot.app.presentation.shell.components.AiTelemetryAnalyzer
import com.shellpilot.app.presentation.shell.components.LatencySeriesSource
import com.shellpilot.app.ui.theme.ShellPilotTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
class AiTelemetryDashboardTest {

  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-ai-graph",
      name = "telemetry-workspace",
      branch = "main",
      sandboxImage = "ubuntu-proot",
      remotePath = "/workspace/telemetry",
    )

  private fun buildProvider(
    id: String,
    name: String,
    requiresApiKey: Boolean = true,
    isKeyConfigured: Boolean = true,
    models: List<ProviderModelInfo>,
  ) =
    SavedProviderConfig(
      providerId = id,
      displayName = name,
      slug = id,
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      baseUrl = "https://api.$id.example/v1",
      keystoreAlias = "byok_${id}_key",
      defaultModel = models.firstOrNull()?.id ?: "default-model",
      isKeyConfigured = isKeyConfigured,
      requiresApiKey = requiresApiKey,
      fetchedModels = models,
      enabledModelIds = models.map { it.id },
    )

  @Test
  fun `providerHealthTracker tracks per-model failures cooldowns redactions and recovery`() {
    var now = 1_000L
    val tracker = ProviderHealthTracker { now }
    val provider =
      buildProvider(
        id = "openrouter",
        name = "OpenRouter",
        models = listOf(ProviderModelInfo(id = "qwen/qwen3-coder:free")),
      )
    val candidate =
      RoutedCandidate(
        provider = provider,
        modelId = "qwen/qwen3-coder:free",
        apiKey = "sk-secret-token-1234567890",
        baseUrl = provider.baseUrl,
        keyAlias = provider.keystoreAlias,
      )

    tracker.recordFailure(
      candidate,
      ProviderHttpException(429, 15_000L, "Rate limited with Bearer sk-secret-token-1234567890"),
    )
    val failedSnap =
      tracker.modelHealthSnapshots.value[
        ModelHealthSnapshot.modelHealthKey("openrouter", "qwen/qwen3-coder:free")
      ]
    assertTrue(failedSnap != null)
    assertEquals(1, failedSnap!!.failureCount)
    assertEquals(1, failedSnap.consecutiveFailures)
    assertEquals(429, failedSnap.lastHttpStatus)
    assertTrue(failedSnap.isInCooldown)
    assertFalse(failedSnap.lastErrorMessage.orEmpty().contains("sk-secret-token"))

    now += 20_000L
    assertTrue(tracker.isAvailable(candidate))
    val expiredSnap =
      tracker.modelHealthSnapshots.value[
        ModelHealthSnapshot.modelHealthKey("openrouter", "qwen/qwen3-coder:free")
      ]
    assertFalse(expiredSnap!!.isInCooldown)

    tracker.recordSuccess(candidate, latencyMs = 240L)
    val recoveredSnap =
      tracker.modelHealthSnapshots.value[
        ModelHealthSnapshot.modelHealthKey("openrouter", "qwen/qwen3-coder:free")
      ]
    assertEquals(1, recoveredSnap!!.successCount)
    assertEquals(0, recoveredSnap.consecutiveFailures)
    assertEquals(240L, recoveredSnap.ewmaLatencyMs)
    assertNull(recoveredSnap.lastErrorMessage)
  }

  @Test
  fun `aiTelemetryAnalyzer ranks best providers aggregates usage and lists unresponsive models`() {
    val groq =
      buildProvider(
        id = "groq",
        name = "Groq",
        models =
          listOf(
            ProviderModelInfo(
              id = "llama-3.3-70b-versatile",
              tier = ModelTier.FREE,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.PASSED,
              lastLatencyMs = 185L,
            ),
          ),
      )
    val kilo =
      buildProvider(
        id = "kilo-gateway-free",
        name = "Kilo Gateway",
        requiresApiKey = false,
        isKeyConfigured = false,
        models =
          listOf(
            ProviderModelInfo(
              id = "kilo-auto/free",
              tier = ModelTier.FREE,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.FAILED,
              testMessage = "HTTP 503 upstream unavailable",
            ),
            ProviderModelInfo(
              id = "stepfun/step-3.5-flash:free",
              tier = ModelTier.FREE,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.PASSED,
              lastLatencyMs = 610L,
            ),
          ),
      )

    val uiState =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        providerConfigs = listOf(kilo, groq),
        providerUsageSnapshots =
          mapOf(
            "groq" to
              ProviderUsageSnapshot(
                providerId = "groq",
                requestsSucceeded = 14,
                requestsFailed = 1,
                requestsRateLimited = 1,
                estimatedInputTokens = 4_200,
                estimatedOutputTokens = 1_800,
                lastHttpStatus = 200,
                lastLatencyMs = 190L,
              ),
            "kilo-gateway-free" to
              ProviderUsageSnapshot(
                providerId = "kilo-gateway-free",
                requestsSucceeded = 3,
                requestsFailed = 4,
                requestsRateLimited = 0,
                estimatedInputTokens = 900,
                estimatedOutputTokens = 300,
                lastHttpStatus = 503,
                lastLatencyMs = 620L,
              ),
          ),
        modelHealthSnapshots =
          mapOf(
            ModelHealthSnapshot.modelHealthKey("kilo-gateway-free", "kilo-auto/free") to
              ModelHealthSnapshot(
                providerId = "kilo-gateway-free",
                modelId = "kilo-auto/free",
                failureCount = 3,
                consecutiveFailures = 3,
                lastHttpStatus = 503,
                lastErrorMessage = "HTTP 503 upstream overloaded",
                isInCooldown = true,
              ),
          ),
        messages =
          listOf(
            AgentMessage("u1", false, "NOW", "Check code"),
            AgentMessage("a1", true, "DONE", "Done", latencyMs = 310L, totalTokens = 450),
          ),
      )

    val summary = AiTelemetryAnalyzer.build(uiState)
    assertEquals("groq", summary.bestProvider?.providerId)
    assertEquals("groq", summary.rankedProviders.first().providerId)
    assertEquals(22, summary.totalRequests)
    assertEquals(17, summary.succeededRequests)
    assertEquals(1, summary.rateLimitedRequests)
    assertEquals(7_200, summary.totalTokens)
    assertEquals(LatencySeriesSource.CHAT_TURNS, summary.latencySeriesSource)
    assertEquals(1, summary.unresponsiveModels.size)
    assertEquals("kilo-auto/free", summary.unresponsiveModels.first().modelId)
    assertEquals("HTTP 503 upstream overloaded", summary.unresponsiveModels.first().reasonMessage)
  }

  @Test
  fun `top bar AI analytics button opens graph dashboard showing best providers usage and unresponsive models`() {
    val groq =
      buildProvider(
        id = "groq",
        name = "Groq",
        models =
          listOf(
            ProviderModelInfo(
              id = "llama-3.3-70b-versatile",
              tier = ModelTier.FREE,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.PASSED,
              lastLatencyMs = 140L,
            ),
          ),
      )
    val openRouter =
      buildProvider(
        id = "openrouter",
        name = "OpenRouter",
        models =
          listOf(
            ProviderModelInfo(
              id = "qwen/qwen3-coder:free",
              tier = ModelTier.FREE,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.FAILED,
              testMessage = "Timed out after 10s",
            ),
          ),
      )

    val captured = mutableListOf<MainUiEvent>()
    var uiState by
      mutableStateOf(
        MainUiState(
          activeProject = sampleProject,
          projects = listOf(sampleProject),
          providerConfigs = listOf(groq, openRouter),
          providerUsageSnapshots =
            mapOf(
              "groq" to
                ProviderUsageSnapshot(
                  providerId = "groq",
                  requestsSucceeded = 8,
                  estimatedInputTokens = 1_500,
                  estimatedOutputTokens = 700,
                  lastLatencyMs = 140L,
                ),
            ),
          modelHealthSnapshots =
            mapOf(
              ModelHealthSnapshot.modelHealthKey("openrouter", "qwen/qwen3-coder:free") to
                ModelHealthSnapshot(
                  providerId = "openrouter",
                  modelId = "qwen/qwen3-coder:free",
                  failureCount = 2,
                  consecutiveFailures = 2,
                  lastHttpStatus = 429,
                  lastErrorMessage = "HTTP 429 rate limited",
                  isInCooldown = true,
                ),
            ),
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = uiState,
          onEvent = { ev ->
            captured.add(ev)
            if (ev is MainUiEvent.SetAgentMetricsDashboardOpen) {
              uiState = uiState.copy(isAgentMetricsDashboardOpen = ev.open)
            }
          },
        )
      }
    }

    composeRule.onNodeWithTag("open_agent_dashboard_button").assertIsDisplayed()
    composeRule
      .onNodeWithTag("ai_dashboard_alert_dot", useUnmergedTree = true)
      .assertIsDisplayed()
    composeRule.onNodeWithTag("open_agent_dashboard_button").performClick()

    assertTrue(uiState.isAgentMetricsDashboardOpen)
    composeRule.onNodeWithTag("ai_telemetry_dashboard_screen").assertIsDisplayed()
    composeRule.onNodeWithTag("kpi_best_provider_card").assertIsDisplayed()
    composeRule.onNodeWithTag("best_providers_chart").assertIsDisplayed()
    composeRule.onNodeWithTag("use_ranked_provider_groq").performScrollTo().performClick()
    assertTrue(captured.any { it is MainUiEvent.SelectChatModel })

    composeRule
      .onNodeWithTag("ai_telemetry_dashboard_screen")
      .performScrollToNode(hasTestTag("usage_breakdown_chart"))
    composeRule.onNodeWithTag("usage_breakdown_chart").assertIsDisplayed()
    composeRule.onNodeWithTag("provider_usage_row_groq").assertIsDisplayed()

    composeRule
      .onNodeWithTag("ai_telemetry_dashboard_screen")
      .performScrollToNode(hasTestTag("unresponsive_model_row_openrouter_qwen/qwen3-coder:free"))
    composeRule
      .onNodeWithTag("unresponsive_model_row_openrouter_qwen/qwen3-coder:free")
      .assertIsDisplayed()
    composeRule.onNodeWithText("HTTP 429 rate limited").performScrollTo().assertIsDisplayed()

    composeRule
      .onNodeWithTag("retest_model_btn_openrouter_qwen/qwen3-coder:free")
      .performScrollTo()
      .performClick()
    assertTrue(
      captured.any {
        it is MainUiEvent.TestSingleModel &&
          it.providerId == "openrouter" &&
          it.modelId == "qwen/qwen3-coder:free"
      }
    )

    composeRule.onNodeWithTag("retest_unresponsive_button").performScrollTo().performClick()
    assertTrue(captured.any { it is MainUiEvent.RetestUnresponsiveModels })
  }

  @Test
  fun `dashboard shows empty placeholders with probe action when no usage or latencies exist`() {
    val captured = mutableListOf<MainUiEvent>()
    val emptyState =
      MainUiState(
        activeProject = sampleProject,
        projects = listOf(sampleProject),
        providerConfigs = emptyList(),
        chatModelSelection = ChatModelSelection.GlobalAuto,
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        AgentMetricsDashboardScreen(
          uiState = emptyState,
          onEvent = { captured.add(it) },
          onBack = {},
        )
      }
    }

    composeRule.onNodeWithTag("best_providers_empty_state").assertIsDisplayed()
    composeRule
      .onNodeWithTag("ai_telemetry_dashboard_screen")
      .performScrollToNode(hasTestTag("usage_breakdown_empty_state"))
    composeRule.onNodeWithTag("usage_breakdown_empty_state").assertIsDisplayed()

    composeRule
      .onNodeWithTag("ai_telemetry_dashboard_screen")
      .performScrollToNode(hasTestTag("latency_chart_empty_state"))
    composeRule.onNodeWithTag("latency_chart_empty_state").assertIsDisplayed()

    composeRule
      .onNodeWithTag("ai_telemetry_dashboard_screen")
      .performScrollToNode(hasTestTag("unresponsive_models_empty_state"))
    composeRule.onNodeWithTag("unresponsive_models_empty_state").assertIsDisplayed()
  }
}
