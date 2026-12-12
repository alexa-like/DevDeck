package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.llm.ModelAutoProbeCoordinator
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.llm.ProviderModelRouter
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.presentation.shell.components.AgentWorkspacePane
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class FreeLlmAndAutoProbeTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-free-llm",
      name = "free-llm-router",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/workspace/free-llm-router",
    )

  private fun createIsolatedVault(
    app: Application,
    name: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("free_llm_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `modelAutoProbeCoordinator sweeps ready keyless and BYOK models concurrently updates vault and keeps BYOK private`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "auto_probe_sweep", dispatcher)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_auto_probe"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)

      // Configuring Groq automatically seeds curated Always Free models without manual checkbox clicks.
      vault.storeKey("byok_groq_api_key", "gsk_local_only_secret".toCharArray()).getOrThrow()

      val telemetryEvents = mutableListOf<Triple<String, String, Boolean>>()
      val healthTracker = ProviderHealthTracker()
      val server = MockWebServer()
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            val body = request.body.readUtf8()
            return when {
              path.contains("/status/models") || path.startsWith("/api/v2/models") ->
                MockResponse().setResponseCode(200).setBody("""[{"name":"horde","count":1}]""")
              (path == "/chat/completions" || path.endsWith("/chat/completions")) &&
                body.replace("\\/", "/").contains("kilo-auto/free") ->
                MockResponse().setResponseCode(503).setBody("""{"error":"upstream overloaded"}""")
              path == "/chat/completions" || path.endsWith("/chat/completions") ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody("""{"choices":[{"message":{"content":"OK"}}]}""")
              else -> MockResponse().setResponseCode(404)
            }
          }
        }
      server.start()
      try {
        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/").toString(),
            healthTracker = healthTracker,
            onTelemetryEvent = { providerId, modelId, ok, _, _ ->
              telemetryEvents.add(Triple(providerId, modelId, ok))
            },
          )
        val coordinator = ModelAutoProbeCoordinator(keyVault = vault, llmClient = client)
        val sweepSummary =
          coordinator.runSweep(
            providers = vault.observeProviderConfigs().value,
            forceAll = true,
          )

        assertTrue(sweepSummary.probedCount >= 4)
        assertTrue(sweepSummary.passedCount >= 3)
        assertEquals(1, sweepSummary.failedCount)
        assertNotNull(sweepSummary.fastestModelId)
        assertNotNull(sweepSummary.fastestLatencyMs)

        // Verify zero BYOK telemetry was emitted while keyless probes emitted telemetry cleanly
        assertFalse(
          "BYOK provider groq must never emit telemetry",
          telemetryEvents.any { it.first == "groq" },
        )
        assertTrue(telemetryEvents.any { it.first == "pollinations" && it.third })
        assertTrue(telemetryEvents.any { it.first == "kilo-gateway-free" && !it.third })

        // Verify persisted status + latency in SecureKeyVault
        val updatedProviders = vault.observeProviderConfigs().value
        val groqInfo =
          updatedProviders.first { it.providerId == "groq" }.fetchedModels.first {
            it.id == "llama-3.3-70b-versatile"
          }
        assertEquals(ModelTestStatus.PASSED, groqInfo.testStatus)
        assertNotNull(groqInfo.lastLatencyMs)

        val kiloInfo =
          updatedProviders.first { it.providerId == "kilo-gateway-free" }.fetchedModels.first {
            it.id == "kilo-auto/free"
          }
        assertEquals(ModelTestStatus.FAILED, kiloInfo.testStatus)

        // Failed kilo-auto/free should be deprioritized below healthy passed providers in routing
        val routed =
          ProviderModelRouter.resolveCandidates(
            keyVault = vault,
            conversation = listOf(AgentMessage("u1", false, "NOW", "Reply briefly")),
            routingPreference = RoutingPreference.ALWAYS_FREE,
            healthTracker = healthTracker,
            baseUrlOverride = null,
          )
        val firstFailedIdx = routed.indexOfFirst { it.modelId == "kilo-auto/free" }
        val firstPassedIdx = routed.indexOfFirst { it.modelId == "llama-3.3-70b-versatile" }
        assertTrue(firstPassedIdx >= 0)
        assertTrue(firstFailedIdx == -1 || firstPassedIdx < firstFailedIdx)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `chatModelSelector displays Always Free toggle Ping Ready button and verified latency badges`() {
    val pollinationsVerified =
      SavedProviderConfig(
        providerId = "pollinations",
        displayName = "Pollinations AI",
        slug = "pollinations",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://gen.pollinations.ai/v1",
        keystoreAlias = "byok_pollinations_keyless",
        defaultModel = "openai",
        fetchedModels = listOf(
          ProviderModelInfo(
            id = "openai",
            displayName = "OpenAI GPT-4o-mini",
            tier = ModelTier.FREE,
            isAlwaysFree = true,
            testStatus = ModelTestStatus.PASSED,
            lastLatencyMs = 42L,
          )
        ),
        enabledModelIds = listOf("openai"),
        requiresApiKey = false,
      )

    var selectedPreference = RoutingPreference.BALANCED
    var pingTriggered = false

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        AgentWorkspacePane(
          loopState = AgentLoopState.Idle,
          isAgentRunning = false,
          messages = emptyList(),
          pendingApprovalCount = 0,
          llmConfig = LlmConfig(),
          providerConfigs = listOf(pollinationsVerified),
          chatModelSelection = ChatModelSelection.GlobalAuto,
          routingPreference = selectedPreference,
          isActiveLlmConfigured = true,
          onSubmitPrompt = { _, _ -> },
          onAbortAgent = {},
          onClearChat = {},
          onOpenKeysVault = {},
          onInspectToolCall = {},
          onSelectRoutingPreference = { selectedPreference = it },
          onPingAllReadyModels = { pingTriggered = true },
        )
      }
    }

    composeRule.onNodeWithTag("chat_model_selector_button").performClick()
    composeRule.onNodeWithTag("always_free_mode_toggle").assertIsDisplayed()
    composeRule.onNodeWithTag("chat_ping_ready_models_button").assertIsDisplayed()
    composeRule.onNodeWithText("FREE").assertIsDisplayed()
    composeRule.onNodeWithText("42ms").assertIsDisplayed()

    composeRule.onNodeWithTag("always_free_mode_toggle").performClick()
    assertEquals(RoutingPreference.ALWAYS_FREE, selectedPreference)

    composeRule.onNodeWithTag("chat_ping_ready_models_button").performClick()
    assertTrue(pingTriggered)
  }

  @Test
  fun `modelAutoProbeCoordinator skips CLI_BACKED in global sweeps unless targeted`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "cli_skip", dispatcher)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_cli_skip"), dispatcher)
    val client =
      LiveAgentLlmClient(
        keyVault = vault,
        fileRepository = repo,
        okHttpClient = OkHttpClient(),
        ioDispatcher = dispatcher,
      )
    val coordinator = ModelAutoProbeCoordinator(keyVault = vault, llmClient = client)
    val cliProvider =
      SavedProviderConfig(
        providerId = "cli-opencode",
        displayName = "OpenCode CLI",
        slug = "opencode-cli",
        protocol = LlmProviderType.CLI_BACKED,
        baseUrl = "cli://opencode",
        keystoreAlias = "cli_opencode_store",
        defaultModel = "opencode/gpt-5-nano",
        fetchedModels =
          listOf(
            ProviderModelInfo(
              id = "opencode/gpt-5-nano",
              displayName = "GPT-5 Nano",
              tier = ModelTier.FREE,
              isAlwaysFree = true,
            )
          ),
        enabledModelIds = listOf("opencode/gpt-5-nano"),
        requiresApiKey = false,
        isCliReady = true,
      )
    val globalTargets =
      coordinator.selectProbeTargets(
        providers = listOf(cliProvider),
        forceAll = true,
        providerFilterId = null,
      )
    assertTrue(globalTargets.isEmpty())

    val filteredTargets =
      coordinator.selectProbeTargets(
        providers = listOf(cliProvider),
        forceAll = true,
        providerFilterId = "cli-opencode",
      )
    assertEquals(listOf("cli-opencode" to "opencode/gpt-5-nano"), filteredTargets.map { it.provider.providerId to it.modelId })
  }
}
