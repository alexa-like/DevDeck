package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.llm.ProviderModelRouter
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.presentation.shell.components.AgentWorkspacePane
import com.shellpilot.app.presentation.shell.components.ProviderConfigSection
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class MultiProviderAndModelSelectorTest {
  @Before
  fun setUp() {
    ProviderModelRouter.resetRoundRobinForTests()
  }

  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/edge-gateway-ts",
    )

  private fun createIsolatedVault(
    app: Application,
    name: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("multi_provider_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `catalog exposes 53 preconfigured HTTPS providers and vault persists custom providers`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "catalog_custom", dispatcher)

      assertEquals(53, PRECONFIGURED_PROVIDERS.size)
      assertTrue(PRECONFIGURED_PROVIDERS.all { it.defaultBaseUrl.startsWith("https://") })
      val expectedIds =
        setOf(
          "openai",
          "anthropic",
          "google",
          "groq",
          "openrouter",
          "mistral",
          "deepseek",
          "cohere",
          "nvidia-nim",
          "perplexity",
          "together",
          "requesty",
          "vercel-ai-gateway",
          "zai",
          "github-models",
          "cerebras",
          "huggingface",
          "scaleway",
          "siliconflow",
          "modelscope",
          "pollinations",
          "kilo-gateway-free",
          "ai-horde",
          "orcarouter",
          "sambanova",
          "zhipu-bigmodel",
          "ovhcloud",
          "opencode-zen",
          "voidai",
          "arcee",
          "iflow",
          "cloudflare",
          "electronhub",
          "glhf",
          "fireworks",
          "deepinfra",
          "nebius",
          "novita",
          "baseten",
          "friendli",
          "hyperbolic",
          "moonshot",
          "minimax",
          "xai",
          "dashscope",
          "volcengine-ark",
          "stepfun",
          "yi",
          "baichuan",
          "kluster",
          "chutes",
          "featherless",
          "gmi-cloud",
        )
      assertEquals(expectedIds, vault.observeProviderConfigs().value.map { it.providerId }.toSet())
      assertTrue(
        vault.observeProviderConfigs().value
          .filter { !it.requiresApiKey }
          .all { it.enabledModelIds.isNotEmpty() && !it.isKeyConfigured }
      )

      // Reject non-HTTPS remote custom URL
      val insecure =
        vault.saveCustomProvider(
          providerId = null,
          displayName = "Bad Proxy",
          baseUrl = "http://insecure-proxy.example.com/v1",
        )
      assertTrue(insecure.isFailure)

      // Save valid custom provider + key + enabled models
      val custom =
        vault.saveCustomProvider(
          providerId = null,
          displayName = "Corporate Gateway",
          baseUrl = "https://gateway.corp.example.com/v1/",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
        ).getOrThrow()
      assertEquals("https://gateway.corp.example.com/v1", custom.baseUrl)
      assertEquals("corporate-gateway", custom.slug)

      vault.storeKey(custom.keystoreAlias, "sk-corp-123456".toCharArray()).getOrThrow()
      vault.updateProviderEnabledModels(custom.providerId, listOf("corp-llama-70b", "corp-mini")).getOrThrow()

      val reloaded = vault.observeProviderConfigs().value.first { it.providerId == custom.providerId }
      assertTrue(reloaded.isKeyConfigured)
      assertTrue(reloaded.supportsProviderAuto)
      assertEquals("corporate-gateway/auto", reloaded.autoRouteLabel)

      // Delete custom provider cleans up key & config
      vault.deleteCustomProvider(custom.providerId).getOrThrow()
      assertFalse(vault.observeProviderConfigs().value.any { it.providerId == custom.providerId })
    }

  @Test
  fun `client tests unsaved keys fetches models across formats and pings single model`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "fetch_test", dispatcher)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_fetch"), dispatcher)

    val server = MockWebServer()
    server.start()
    try {
      val client =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient = OkHttpClient(),
          ioDispatcher = dispatcher,
          baseUrlOverride = server.url("/").toString(),
        )

      // 1. Pre-save key validation succeeds on /models 200 and fails on 401
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[{"id":"gpt-4o"}]}"""))
      val validRes =
        client.testProviderKey(
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://api.openai.com/v1",
          apiKey = "sk-unsaved-valid",
          fallbackModel = "gpt-4o-mini",
        )
      assertTrue(validRes.isSuccess)

      server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"bad key"}"""))
      val badRes =
        client.testProviderKey(
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://api.openai.com/v1",
          apiKey = "sk-unsaved-bad",
          fallbackModel = "gpt-4o-mini",
        )
      assertTrue(badRes.isFailure)

      // 2. Fetch models parses Gemini models & strips models/ prefix
      val googleProvider = vault.observeProviderConfigs().value.first { it.providerId == "google" }
      vault.storeKey(googleProvider.keystoreAlias, "AIzaGeminiKey123".toCharArray()).getOrThrow()
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """
            {
              "models": [
                {"name": "models/gemini-2.5-flash", "displayName": "Gemini 2.5 Flash", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/gemini-2.5-pro", "displayName": "Gemini 2.5 Pro", "supportedGenerationMethods": ["generateContent"]},
                {"name": "models/embedding-001", "supportedGenerationMethods": ["embedContent"]}
              ]
            }
            """.trimIndent()
          )
      )
      val geminiModels = client.fetchProviderModels(googleProvider).getOrThrow()
      assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), geminiModels.map { it.id })

      // 3. Fetch models parses Together root array & Perplexity 404 fallback
      val togetherProvider = vault.observeProviderConfigs().value.first { it.providerId == "together" }
      vault.storeKey(togetherProvider.keystoreAlias, "tok-together-123".toCharArray()).getOrThrow()
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("""[{"id":"meta-llama/Llama-3.3-70B-Instruct-Turbo","display_name":"Llama 3.3 70B"}]""")
      )
      val togetherModels = client.fetchProviderModels(togetherProvider).getOrThrow()
      assertEquals(listOf("meta-llama/Llama-3.3-70B-Instruct-Turbo"), togetherModels.map { it.id })

      val pplxProvider = vault.observeProviderConfigs().value.first { it.providerId == "perplexity" }
      vault.storeKey(pplxProvider.keystoreAlias, "pplx-key-123".toCharArray()).getOrThrow()
      server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
      val pplxResult = client.fetchProviderModels(pplxProvider)
      assertTrue(pplxResult.isFailure)
      assertTrue(pplxResult.exceptionOrNull()?.message?.contains("does not expose a /models list") == true)

      // 4. Single model ping check
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("""{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}""")
      )
      val pingOk = client.testSingleModel(googleProvider, "gemini-2.5-pro")
      assertTrue(pingOk.isSuccess)
      assertTrue(pingOk.getOrThrow().contains("gemini-2.5-pro"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `globalAuto fails over across providers and providerAuto stays exclusive to selected provider`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "auto_routing", dispatcher)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_routing"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)

      val server = MockWebServer()
      server.start()
      try {
        vault.storeKey("byok_openai_api_key", "sk-openai-123".toCharArray()).getOrThrow()
        vault.updateProviderEnabledModels("openai", listOf("gpt-4o-mini")).getOrThrow()

        vault.storeKey("byok_anthropic_api_key", "sk-ant-123".toCharArray()).getOrThrow()
        vault
          .updateProviderEnabledModels("anthropic", listOf("claude-haiku-3-5", "claude-sonnet-4"))
          .getOrThrow()

        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/").toString(),
          )

        // 1. GlobalAuto: OpenAI fails with 503 -> seamlessly fails over to Anthropic
        vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"overloaded"}"""))
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(
              """
              event: content_block_delta
              data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Handled by Anthropic failover."}}

              data: [DONE]
              """.trimIndent()
            )
        )
        val globalRes =
          client
            .planNextTurn(
              project = sampleProject,
              conversation =
                listOf(AgentMessage("u1", isAgent = false, timestamp = "10:00", body = "hi")),
              workspaceFiles = emptyList(),
            )
            .getOrThrow()
        assertEquals(LlmProviderType.ANTHROPIC, globalRes.providerUsed)
        assertEquals("Handled by Anthropic failover.", globalRes.assistantMessage)

        // 2. ProviderAuto(anthropic): first model fails 500 -> fails over ONLY within Anthropic models
        vault
          .setChatModelSelection(
            ChatModelSelection.ProviderAuto(
              providerId = "anthropic",
              providerSlug = "anthropic",
              providerName = "Anthropic",
            )
          )
          .getOrThrow()
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"temp"}"""))
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(
              """
              event: content_block_delta
              data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Anthropic auto backup model."}}

              data: [DONE]
              """.trimIndent()
            )
        )
        val providerAutoRes =
          client
            .planNextTurn(
              project = sampleProject,
              conversation =
                listOf(
                  AgentMessage(
                    "u2",
                    isAgent = false,
                    timestamp = "10:01",
                    body = "Audit security architecture and refactor auth module",
                  )
                ),
              workspaceFiles = emptyList(),
            )
            .getOrThrow()
        assertEquals(LlmProviderType.ANTHROPIC, providerAutoRes.providerUsed)
        assertTrue(providerAutoRes.modelUsed in setOf("claude-haiku-3-5", "claude-sonnet-4"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `global auto omits auth headers preserves POST across redirects and fails over on 405`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "global_keyless_auto", dispatcher)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_free_keyless"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)

    val server = MockWebServer()
    server.start()
    try {
      val client =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient = OkHttpClient(),
          ioDispatcher = dispatcher,
          baseUrlOverride = server.url("/").toString(),
        )
      vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
      assertTrue(client.isConfigured())
      server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":"rate limited"}"""))
      server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"unavailable"}"""))
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"horde-job-123"}"""))
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("""{"done":true,"faulted":false,"generations":[{"text":"Anonymous fallback response."}]}""")
      )

      val result =
        client.planNextTurn(
          project = sampleProject,
          conversation = listOf(AgentMessage("u-keyless", false, "NOW", "Say hello.")),
          workspaceFiles = emptyList(),
          mode = AgentMode.PLAN,
        ).getOrThrow()

      assertEquals("Anonymous fallback response.", result.assistantMessage)
      assertEquals("horde", result.modelUsed)
      val pollinations = server.takeRequest()
      assertEquals("/chat/completions", pollinations.path)
      assertEquals("openai", pollinations.body.readUtf8().let { org.json.JSONObject(it).optString("model") })
      assertEquals(null, pollinations.getHeader("Authorization"))
      val kilo = server.takeRequest()
      assertEquals("/chat/completions", kilo.path)
      assertEquals("kilo-auto/free", kilo.body.readUtf8().let { org.json.JSONObject(it).optString("model") })
      assertEquals(null, kilo.getHeader("Authorization"))
      val hordeSubmit = server.takeRequest()
      assertEquals("/api/v2/generate/text/async", hordeSubmit.path)
      assertEquals("0000000000", hordeSubmit.getHeader("apikey"))
      assertEquals(null, hordeSubmit.getHeader("Authorization"))
      val hordeStatus = server.takeRequest()
      assertEquals("/api/v2/generate/text/status/horde-job-123", hordeStatus.path)
      assertEquals("0000000000", hordeStatus.getHeader("apikey"))

      // Fresh client: verify 301 redirect preserves POST (prevents 405), and actual 405 fails over cleanly
      val freshClient =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient = OkHttpClient(),
          ioDispatcher = dispatcher,
          baseUrlOverride = server.url("/").toString(),
        )
      server.enqueue(MockResponse().setResponseCode(301).addHeader("Location", "/v2/chat/completions"))
      server.enqueue(MockResponse().setResponseCode(405).setBody(""))
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .addHeader("Content-Type", "text/event-stream")
          .setBody("""data: {"choices":[{"delta":{"content":"Recovered after 301 POST + 405 failover."}}]}""" + "\n\ndata: [DONE]\n\n")
      )
      val failover405 =
        freshClient
          .planNextTurn(
            project = sampleProject,
            conversation = listOf(AgentMessage("u-keyless-405", false, "NOW", "Say hello.")),
            workspaceFiles = emptyList(),
            mode = AgentMode.PLAN,
          )
          .getOrThrow()
      assertEquals("Recovered after 301 POST + 405 failover.", failover405.assistantMessage)
      assertEquals("kilo-auto/free", failover405.modelUsed)
      val firstReq = server.takeRequest()
      assertEquals("POST", firstReq.method)
      val redirectedReq = server.takeRequest()
      assertEquals("POST", redirectedReq.method)
      assertEquals("/v2/chat/completions", redirectedReq.path)
      val kiloReq = server.takeRequest()
      assertEquals("POST", kiloReq.method)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `global auto falls back after a provider read timeout`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "free_keyless_timeout", dispatcher)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_free_keyless_timeout"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)

    val server = MockWebServer()
    server.start()
    try {
      val client =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient =
            OkHttpClient.Builder()
              .readTimeout(100, java.util.concurrent.TimeUnit.MILLISECONDS)
              .build(),
          ioDispatcher = dispatcher,
          baseUrlOverride = server.url("/").toString(),
        )
      vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBodyDelay(300, java.util.concurrent.TimeUnit.MILLISECONDS)
          .setBody("""data: {"choices":[{"delta":{"content":"too late"}}]}""")
      )
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .addHeader("Content-Type", "text/event-stream")
          .setBody(
            """
            data: {"choices":[{"delta":{"content":"Kilo recovered."}}]}

            data: [DONE]
            """.trimIndent()
          )
      )

      val result =
        client.planNextTurn(
          project = sampleProject,
          conversation = listOf(AgentMessage("u-keyless-timeout", false, "NOW", "Say hello.")),
          workspaceFiles = emptyList(),
        ).getOrThrow()

      assertEquals("Kilo recovered.", result.assistantMessage)
      assertEquals("kilo-auto/free", result.modelUsed)
      assertEquals("/chat/completions", server.takeRequest().path)
      assertEquals("kilo-auto/free", org.json.JSONObject(server.takeRequest().body.readUtf8()).optString("model"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `global auto fails over on 401 403 404 and supports keyless model fetch and optional keys`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "keyless_fetch_failover", dispatcher)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_keyless_fetch_failover"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)

      val server = MockWebServer()
      server.start()
      try {
        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/").toString(),
          )

        // 1. Keyless fetchProviderModels & testSingleModel for AI Horde & Kilo with zero keys
        val aiHorde = vault.observeProviderConfigs().value.first { it.providerId == "ai-horde" }
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""[{"name":"aphrodite/llama-3.1-8b","count":3},{"name":"koboldcpp/mistral","count":1}]""")
        )
        val hordeModels = client.fetchProviderModels(aiHorde).getOrThrow()
        assertEquals(listOf("aphrodite/llama-3.1-8b", "koboldcpp/mistral"), hordeModels.map { it.id })
        assertTrue(hordeModels.all { it.tier == com.shellpilot.app.domain.model.ModelTier.FREE })
        val hordeListReq = server.takeRequest()
        assertEquals("/api/v2/status/models?type=text", hordeListReq.path)
        assertEquals(null, hordeListReq.getHeader("Authorization"))

        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""[{"name":"aphrodite/llama-3.1-8b","count":3}]""")
        )
        val hordePing = client.testSingleModel(aiHorde, "aphrodite/llama-3.1-8b").getOrThrow()
        assertTrue(hordePing.contains("aphrodite/llama-3.1-8b"))
        server.takeRequest()

        // 2. Failover across 401 (pollinations) -> 404 (kilo) -> 200 (ai-horde) in PLAN chat mode
        //    plus verifying BUILD mode excludes non-tool ai-horde fallback.
        vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"anon limit"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"model route changed"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"horde-401-404"}"""))
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""{"done":true,"faulted":false,"generations":[{"text":"Recovered after 401 and 404."}]}""")
        )
        val failoverRes =
          client.planNextTurn(
            project = sampleProject,
            conversation = listOf(AgentMessage("u-401", false, "NOW", "Say hello")),
            workspaceFiles = emptyList(),
            mode = AgentMode.PLAN,
          ).getOrThrow()
        assertEquals("Recovered after 401 and 404.", failoverRes.assistantMessage)
        assertEquals("horde", failoverRes.modelUsed)
        repeat(4) { server.takeRequest() }

        val buildFreshClient =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/").toString(),
          )
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"anon limit"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"model route changed"}"""))
        val buildFailoverRes =
          buildFreshClient.planNextTurn(
            project = sampleProject,
            conversation = listOf(AgentMessage("u-401-build", false, "NOW", "Refactor MainActivity.kt")),
            workspaceFiles = emptyList(),
            mode = AgentMode.BUILD,
          )
        assertTrue(buildFailoverRes.isFailure)
        assertEquals("openai", org.json.JSONObject(server.takeRequest().body.readUtf8()).optString("model"))
        assertEquals("kilo-auto/free", org.json.JSONObject(server.takeRequest().body.readUtf8()).optString("model"))

        // 3. Optional key stored on Pollinations is sent as Bearer token on requests
        vault.storeKey("byok_pollinations_keyless", "pk_user_tier_123".toCharArray()).getOrThrow()
        val freshClient =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/").toString(),
          )
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(
              """
              data: {"choices":[{"delta":{"content":"Pollinations optional key worked."}}]}

              data: [DONE]
              """.trimIndent()
            )
        )
        val optRes =
          freshClient.planNextTurn(
            project = sampleProject,
            conversation = listOf(AgentMessage("u-opt", false, "NOW", "Hello")),
            workspaceFiles = emptyList(),
          ).getOrThrow()
        assertEquals("Pollinations optional key worked.", optRes.assistantMessage)
        val authedPollinations = server.takeRequest()
        assertEquals("Bearer pk_user_tier_123", authedPollinations.getHeader("Authorization"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `providerConfigSection renders directory list grid and dedicated detail controls`() {
    var testedUnsavedKey: String? = null
    var savedModels: List<String>? = null
    var fetchedFor: String? = null
    var pingedModel: String? = null
    var batchTestedModels: List<String>? = null

    val providers =
      PRECONFIGURED_PROVIDERS.map { entry ->
        if (entry.id == "openai") {
          SavedProviderConfig(
            providerId = entry.id,
            displayName = entry.displayName,
            slug = entry.slug,
            protocol = entry.protocol,
            baseUrl = entry.defaultBaseUrl,
            keystoreAlias = entry.keystoreAlias,
            isKeyConfigured = true,
            maskedKeyPreview = "sk-••••9999",
            apiKeys =
              listOf(
                com.shellpilot.app.domain.model.ProviderApiKeyEntry(
                  keyId = "primary",
                  alias = entry.keystoreAlias,
                  label = "Key #1",
                  maskedPreview = "sk-••••9999",
                  isPrimary = true,
                )
              ),
            fetchedModels =
              listOf(
                ProviderModelInfo(
                  "gpt-4o-mini",
                  testStatus = ModelTestStatus.PASSED,
                  testMessage = "HTTP 200",
                  tier = com.shellpilot.app.domain.model.ModelTier.PAID,
                ),
                ProviderModelInfo(
                  "gpt-4o",
                  tier = com.shellpilot.app.domain.model.ModelTier.PAID,
                ),
              ),
            enabledModelIds = listOf("gpt-4o-mini"),
          )
        } else {
          SavedProviderConfig(
            providerId = entry.id,
            displayName = entry.displayName,
            slug = entry.slug,
            protocol = entry.protocol,
            baseUrl = entry.defaultBaseUrl,
            keystoreAlias = entry.keystoreAlias,
            fetchedModels = entry.defaultModels,
          )
        }
      }

    composeRule.setContent {
      val selectedState = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf("openai")
      }
      val detailOpenState = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
      }
      val viewModeState = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(
          com.shellpilot.app.presentation.shell.ProviderViewMode.LIST
        )
      }
      ShellPilotTheme(darkTheme = true) {
        androidx.compose.foundation.layout.Column(
          modifier =
            androidx.compose.ui.Modifier.verticalScroll(
              androidx.compose.foundation.rememberScrollState()
            )
        ) {
          ProviderConfigSection(
            providers = providers,
            selectedProviderId = selectedState.value,
            isDetailOpen = detailOpenState.value,
            viewMode = viewModeState.value,
            isTestingKey = false,
            keyValidationMessage = null,
            keyValidationSuccess = null,
            isFetchingModels = false,
            testingModelIds = emptySet(),
            onChangeViewMode = { viewModeState.value = it },
            onOpenProviderDetail = {
              selectedState.value = it
              detailOpenState.value = true
            },
            onSelectProvider = { selectedState.value = it },
            onTestProviderKey = { _, _, key, _, _ -> testedUnsavedKey = key },
            onSavePreconfiguredKey = { _, _ -> },
            onSaveCustomProvider = { _, _, _, _, _ -> },
            onRevokeProviderKey = {},
            onDeleteCustomProvider = {},
            onFetchModels = { fetchedFor = it },
            onTestSingleModel = { _, m -> pingedModel = m },
            onTestAllModels = { _, ids -> batchTestedModels = ids },
            onSaveEnabledModels = { _, ids -> savedModels = ids },
          )
        }
      }
    }

    // Directory displays List view and allows switching to Grid view
    composeRule.onNodeWithTag("provider_directory_list").assertIsDisplayed()
    composeRule.onNodeWithTag("provider_card_openai").assertIsDisplayed()
    composeRule.onNodeWithTag("provider_view_mode_grid").performClick()
    composeRule.onNodeWithTag("provider_directory_grid").assertIsDisplayed()

    // Open OpenAI detail view
    composeRule.onNodeWithTag("provider_card_openai").performClick()
    composeRule.onNodeWithTag("provider_locked_endpoint_card").assertIsDisplayed()

    // Enter unsaved key and click Test Key next to input
    composeRule.onNodeWithTag("provider_api_key_input").performScrollTo().performTextInput("sk-test-unsaved")
    composeRule.onNodeWithTag("provider_test_key_button").performScrollTo().performClick()
    assertEquals("sk-test-unsaved", testedUnsavedKey)

    // Switch to Models sub-navigation tab
    composeRule.onNodeWithTag("provider_tab_models").performScrollTo().performClick()

    // Fetch Models, Test All, Select Working, ping single model, check second model, and Save
    composeRule.onNodeWithTag("provider_fetch_models_button").performScrollTo().performClick()
    assertEquals("openai", fetchedFor)

    composeRule.onNodeWithTag("provider_test_all_models_button").performScrollTo().performClick()
    assertEquals(listOf("gpt-4o-mini", "gpt-4o"), batchTestedModels)

    composeRule.onNodeWithTag("fetched_models_list").performScrollTo()
    composeRule.onNodeWithTag("test_model_button_gpt-4o").performScrollTo().performClick()
    assertEquals("gpt-4o", pingedModel)

    composeRule.onNodeWithTag("model_checkbox_gpt-4o").performScrollTo().performClick()
    composeRule.onNodeWithTag("save_selected_models_button").performScrollTo().performClick()
    assertEquals(listOf("gpt-4o-mini", "gpt-4o"), savedModels)
  }

  @Test
  fun `chatModelSelector groups saved models by provider shows Auto and conditional provider auto`() {
    val googleTwoModels =
      SavedProviderConfig(
        providerId = "google",
        displayName = "Google Gemini",
        slug = "google",
        protocol = LlmProviderType.GEMINI,
        baseUrl = "https://generativelanguage.googleapis.com",
        keystoreAlias = "byok_gemini_api_key",
        isKeyConfigured = true,
        enabledModelIds = listOf("gemini-2.5-flash", "gemini-2.5-pro"),
      )
    val openAiOneModel =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = "byok_openai_api_key",
        isKeyConfigured = true,
        enabledModelIds = listOf("gpt-4o-mini"),
      )
    val pollinations =
      SavedProviderConfig(
        providerId = "pollinations",
        displayName = "Pollinations AI",
        slug = "pollinations",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://gen.pollinations.ai/v1",
        keystoreAlias = "byok_pollinations_keyless",
        enabledModelIds = listOf("openai"),
        requiresApiKey = false,
      )

    var selectedModel: ChatModelSelection = ChatModelSelection.GlobalAuto

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        AgentWorkspacePane(
          loopState = AgentLoopState.Idle,
          isAgentRunning = false,
          messages = emptyList(),
          pendingApprovalCount = 0,
          llmConfig = com.shellpilot.app.domain.model.LlmConfig(),
          providerConfigs = listOf(googleTwoModels, openAiOneModel, pollinations),
          chatModelSelection = selectedModel,
          isActiveLlmConfigured = true,
          onSubmitPrompt = { _, _ -> },
          onAbortAgent = {},
          onClearChat = {},
          onOpenKeysVault = {},
          onInspectToolCall = {},
          onSelectChatModel = { selectedModel = it },
        )
      }
    }

    composeRule.onNodeWithTag("chat_model_selector_button").performClick()
    composeRule.onNodeWithTag("chat_model_dropdown").assertIsDisplayed()
    composeRule.onNodeWithTag("model_option_global_auto").assertIsDisplayed()
    composeRule.onNodeWithTag("model_option_free_keyless_auto").assertDoesNotExist()
    composeRule.onNodeWithTag("model_option_pollinations_openai").assertIsDisplayed()

    // Google has 2 models -> google/auto must appear at top of Google Gemini group
    composeRule.onNodeWithTag("model_group_header_google").assertIsDisplayed()
    composeRule.onNodeWithTag("model_option_provider_auto_google").assertIsDisplayed()
    composeRule.onNodeWithText("google/auto").assertIsDisplayed()
    composeRule.onNodeWithTag("model_option_google_gemini-2.5-flash").assertIsDisplayed()
    composeRule.onNodeWithTag("model_option_google_gemini-2.5-pro").assertIsDisplayed()

    // OpenAI has only 1 model -> openai/auto must NOT appear
    composeRule.onNodeWithTag("model_group_header_openai").assertIsDisplayed()
    composeRule.onNodeWithTag("model_option_provider_auto_openai").assertDoesNotExist()
    composeRule.onNodeWithTag("model_option_openai_gpt-4o-mini").assertIsDisplayed()

    composeRule.onNodeWithTag("model_option_global_auto").performClick()
    assertEquals(ChatModelSelection.GlobalAuto, selectedModel)
    composeRule.onNodeWithTag("chat_model_selector_button").performClick()

    // Select google/auto
    composeRule.onNodeWithTag("model_option_provider_auto_google").performClick()
    assertEquals(
      ChatModelSelection.ProviderAuto("google", "google", "Google Gemini"),
      selectedModel,
    )
  }

  @Test
  fun `agent feed renders tool activity as compact single-line progress`() {
    val readTool = AgentToolCall.ReadFile(id = "read-1", path = "src/Main.kt")
    val message =
      AgentMessage(
        id = "tool-message",
        isAgent = true,
        timestamp = "TOOL",
        body = "Reading file...",
        toolCalls = listOf(readTool),
        toolResults =
          listOf(
            ToolExecutionResult(
              toolCallId = readTool.id,
              toolName = readTool.toolName,
              success = true,
              jsonPayload = "{}",
              summary = "Read 42 lines.",
              durationMs = 1200L,
            )
          ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        AgentWorkspacePane(
          loopState = AgentLoopState.Idle,
          isAgentRunning = false,
          messages = listOf(message),
          pendingApprovalCount = 0,
          llmConfig = com.shellpilot.app.domain.model.LlmConfig(),
          isActiveLlmConfigured = true,
          onSubmitPrompt = { _, _ -> },
          onAbortAgent = {},
          onClearChat = {},
          onOpenKeysVault = {},
          onInspectToolCall = {},
        )
      }
    }

    composeRule.onNodeWithTag("tool_progress_call_read-1").assertIsDisplayed()
    composeRule.onNodeWithText("Reading src/Main.kt").assertIsDisplayed()
    composeRule.onNodeWithText("1.2s").assertIsDisplayed()
    composeRule.onNodeWithTag("tool_call_card_read-1").assertDoesNotExist()
    composeRule.onNodeWithTag("tool_result_card_read-1").assertDoesNotExist()
  }

  @Test
  fun `providerConfigSection displays keyless providers and allows fetch and test without a key`() {
    var fetchedProviderId: String? = null
    var pingedModel: String? = null
    val providers =
      PRECONFIGURED_PROVIDERS.map { entry ->
        val models =
          if (entry.id == "pollinations") {
            listOf(ProviderModelInfo("openai", "OpenAI GPT-4o-mini", tier = com.shellpilot.app.domain.model.ModelTier.FREE))
          } else {
            emptyList()
          }
        SavedProviderConfig(
          providerId = entry.id,
          displayName = entry.displayName,
          slug = entry.slug,
          protocol = entry.protocol,
          baseUrl = entry.defaultBaseUrl,
          keystoreAlias = entry.keystoreAlias,
          defaultModel = entry.defaultModel,
          fetchedModels = models,
          enabledModelIds = models.map { it.id },
          requiresApiKey = entry.requiresApiKey,
        )
      }

    composeRule.setContent {
      val selectedState = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf("pollinations")
      }
      val detailOpenState = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(false)
      }
      ShellPilotTheme(darkTheme = true) {
        androidx.compose.foundation.layout.Column(
          modifier =
            androidx.compose.ui.Modifier.verticalScroll(
              androidx.compose.foundation.rememberScrollState()
            )
        ) {
          ProviderConfigSection(
            providers = providers,
            selectedProviderId = selectedState.value,
            isDetailOpen = detailOpenState.value,
            viewMode = com.shellpilot.app.presentation.shell.ProviderViewMode.LIST,
            isTestingKey = false,
            keyValidationMessage = null,
            keyValidationSuccess = null,
            isFetchingModels = false,
            testingModelIds = emptySet(),
            onChangeViewMode = {},
            onOpenProviderDetail = {
              selectedState.value = it
              detailOpenState.value = true
            },
            onSelectProvider = { selectedState.value = it },
            onTestProviderKey = { _, _, _, _, _ -> },
            onSavePreconfiguredKey = { _, _ -> },
            onSaveCustomProvider = { _, _, _, _, _ -> },
            onRevokeProviderKey = {},
            onDeleteCustomProvider = {},
            onFetchModels = { fetchedProviderId = it },
            onTestSingleModel = { _, m -> pingedModel = m },
            onTestAllModels = { _, _ -> },
            onSaveEnabledModels = { _, _ -> },
          )
        }
      }
    }

    composeRule.onNodeWithTag("provider_card_pollinations").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("provider_card_kilo-gateway-free").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("provider_card_ai-horde").performScrollTo().assertIsDisplayed()

    composeRule.onNodeWithTag("provider_card_pollinations").performScrollTo().performClick()
    composeRule.onNodeWithText("KEYLESS FREE").assertIsDisplayed()
    composeRule.onNodeWithTag("provider_tab_models").performScrollTo().performClick()
    composeRule.onNodeWithTag("provider_fetch_models_button").performScrollTo().performClick()
    assertEquals("pollinations", fetchedProviderId)
    composeRule.onNodeWithTag("test_model_button_openai").performScrollTo().performClick()
    assertEquals("openai", pingedModel)
  }
}
