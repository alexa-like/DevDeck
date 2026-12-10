package com.shellpilot.app

import android.net.Uri
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.VercelOAuthPkce
import com.shellpilot.app.data.backend.BackendCapabilities
import com.shellpilot.app.data.backend.BackendHealthPingResult
import com.shellpilot.app.data.backend.ManagedAiProxyClient
import com.shellpilot.app.data.backend.ShellPilotBackendClient
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.presentation.shell.components.LlmProvidersAndUsagePane
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.llm.ProviderHttpException
import com.shellpilot.app.data.llm.RoutedCandidate
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.agent.VercelToolPlugins
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderCatalogEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.LlmTurnResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VercelAndBackendIntegrationTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  @Test
  fun `backend client validates HTTPS URLs, syncs capabilities catalog health, and sends anonymous telemetry`() =
    runBlocking {
      val server = MockWebServer()
      var capturedTelemetryBody = ""
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return when (request.path) {
              "/api/capabilities" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "oauthEnabled": false,
                      "vercelConnectModes": ["token"],
                      "keylessRoutingMode": "direct_device",
                      "requiresDeveloperAiKeys": false,
                      "supportsSharedTelemetry": true
                    }
                    """.trimIndent()
                  )
              "/api/catalog" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "version": "2026-12-10",
                      "providers": [
                        {
                          "id": "pollinations",
                          "slug": "pollinations",
                          "displayName": "Pollinations AI",
                          "protocol": "OPENAI_COMPATIBLE",
                          "baseUrl": "https://gen.pollinations.ai/v1",
                          "defaultModel": "openai",
                          "requiresApiKey": false,
                          "models": [
                            { "id": "openai", "displayName": "OpenAI (Pollinations)", "tier": "FREE", "supportsVision": true }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              "/api/health" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "models": [
                        {
                          "providerId": "kilo-gateway-free",
                          "modelId": "kilo-auto/free",
                          "successCount": 18,
                          "failureCount": 1,
                          "rateLimitCount": 0,
                          "successRate": 0.947,
                          "medianLatencyMs": 420,
                          "trustAdjustment": -4,
                          "lastHttpStatus": 200
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              "/api/telemetry" -> {
                capturedTelemetryBody = request.body.readUtf8()
                MockResponse().setResponseCode(200).setBody("""{"accepted":true}""")
              }
              else -> MockResponse().setResponseCode(404)
            }
          }
        }
      server.start()
      try {
        val client = ShellPilotBackendClient()
        assertNull(client.normalizeValidBaseUrl("http://example.com"))
        assertEquals(
          "https://backend.example.com",
          client.normalizeValidBaseUrl("https://backend.example.com/"),
        )

        val baseUrl = server.url("/").toString().trimEnd('/')
        val syncResult = client.syncAll(baseUrl).getOrThrow()
        assertFalse(syncResult.capabilities.oauthEnabled)
        assertEquals("direct_device", syncResult.capabilities.keylessRoutingMode)
        assertFalse(syncResult.capabilities.requiresDeveloperAiKeys)
        assertTrue(syncResult.capabilities.supportsSharedTelemetry)
        assertEquals(1, syncResult.keylessProviders.size)
        assertEquals("pollinations", syncResult.keylessProviders.first().id)
        assertEquals(1, syncResult.healthModels.size)
        assertEquals(-4, syncResult.healthModels.first().trustAdjustment)

        client
          .submitAnonymousTelemetry(
            rawBaseUrl = baseUrl,
            providerId = "kilo-gateway-free",
            modelId = "kilo-auto/free",
            ok = true,
            httpStatus = 200,
            latencyMs = 510L,
          )
          .getOrThrow()

        val sent = JSONObject(capturedTelemetryBody)
        assertEquals("kilo-gateway-free", sent.getString("providerId"))
        assertEquals("kilo-auto/free", sent.getString("modelId"))
        assertTrue(sent.getBoolean("ok"))
        assertEquals(200, sent.getInt("httpStatus"))
        assertEquals(510L, sent.getLong("latencyMs"))
        assertFalse(sent.has("prompt"))
        assertFalse(sent.has("apiKey"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `vercel connector supports non-team hobby accounts, team scope, and direct v13 deployments`() =
    runBlocking {
      val server = MockWebServer()
      var lastDeployTeamQuery: String? = null
      var lastDeployBody: JSONObject? = null
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            return when {
              path == "/v2/user" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody("""{"user":{"username":"hobbydev","email":"dev@example.com"}}""")
              path.startsWith("/v2/teams") ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody("""{"teams":[]}""")
              path.startsWith("/v9/projects") ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "projects": [
                        {
                          "id": "prj_1",
                          "name": "portfolio-site",
                          "framework": "vite",
                          "latestDeployments": [{"url": "portfolio-site.vercel.app"}]
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              path.startsWith("/v13/deployments") && request.method == "POST" -> {
                lastDeployTeamQuery = request.requestUrl?.queryParameter("teamId")
                lastDeployBody = JSONObject(request.body.readUtf8())
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "id": "dpl_hobby_1",
                      "url": "portfolio-site-abc.vercel.app",
                      "inspectorUrl": "https://vercel.com/hobbydev/portfolio-site/abc",
                      "readyState": "BUILDING"
                    }
                    """.trimIndent()
                  )
              }
              path == "/v13/deployments/dpl_hobby_1" && request.method == "GET" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "id": "dpl_hobby_1",
                      "url": "portfolio-site-abc.vercel.app",
                      "inspectorUrl": "https://vercel.com/hobbydev/portfolio-site/abc",
                      "readyState": "READY"
                    }
                    """.trimIndent()
                  )
              else -> MockResponse().setResponseCode(404)
            }
          }
        }
      server.start()
      try {
        val vault = FakeKeyVaultRepository(mapOf(ExternalConnectorType.VERCEL.keystoreAlias to "vcp_hobby_secret"))
        val client =
          ExternalConnectorClient(
            keyVault = vault,
            baseUrlOverrides = mapOf(ExternalConnectorType.VERCEL to server.url("/").toString().trimEnd('/')),
          )

        val state = client.connectAndVerify(ExternalConnectorType.VERCEL).getOrThrow()
        assertTrue(state.isConfigured)
        assertEquals("hobbydev", state.connectedHandle)
        assertTrue(state.availableTeams.isEmpty())
        assertNull(state.selectedTeamId)
        assertTrue(state.statusMessage.orEmpty().contains("Personal (Hobby)"))

        val projects = client.listVercelProjects(teamId = state.selectedTeamId).getOrThrow()
        assertEquals(1, projects.size)
        assertEquals("portfolio-site", projects.first().name)
        assertEquals("https://portfolio-site.vercel.app", projects.first().latestUrl)

        val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_deploy"))
        repo.ensureProjectInitialized("demo")
        repo.writeFile("demo", "index.html", "<h1>Hello Vercel Hobby</h1>").getOrThrow()
        repo.writeFile("demo", ".env", "SECRET=should_never_upload").getOrThrow()
        repo.writeFile("demo", ".git/config", "[core]").getOrThrow()

        var reportedUrl: String? = null
        val plugins =
          VercelToolPlugins.createAll(
            externalConnectorClient = client,
            fileRepository = repo,
            connectorStateProvider = { state },
            onDeployCompleted = { outcome -> reportedUrl = outcome.url },
          )
        val deployPlugin = plugins.first { it.definition.name == VercelToolPlugins.TOOL_VERCEL_DEPLOY_WORKSPACE }
        val result =
          deployPlugin.execute(
            projectId = "demo",
            arguments = JSONObject().put("project_name", "Portfolio Site").put("target", "production"),
          )

        assertTrue(result.success)
        assertEquals("https://portfolio-site-abc.vercel.app", reportedUrl)
        assertNull(lastDeployTeamQuery)
        val uploadedFiles = lastDeployBody!!.getJSONArray("files")
        assertEquals(1, uploadedFiles.length())
        assertEquals("index.html", uploadedFiles.getJSONObject(0).getString("file"))
        val decoded =
          String(
            Base64.decode(uploadedFiles.getJSONObject(0).getString("data"), Base64.DEFAULT),
            Charsets.UTF_8,
          )
        assertEquals("<h1>Hello Vercel Hobby</h1>", decoded)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `vercel OAuth PKCE exchanges callback code cleanly via backend relay`() =
    runBlocking {
      val server = MockWebServer()
      var capturedExchange: JSONObject? = null
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return if (request.path == "/api/auth/vercel/exchange") {
              capturedExchange = JSONObject(request.body.readUtf8())
              MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"vcp_oauth_tok","user_id":"usr_123"}""")
            } else {
              MockResponse().setResponseCode(404)
            }
          }
        }
      server.start()
      try {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val pkce = VercelOAuthPkce()
        val authUrl = Uri.parse(pkce.beginAuthorization(baseUrl))
        assertEquals("S256", authUrl.getQueryParameter("code_challenge_method"))
        val state = authUrl.getQueryParameter("state")!!
        val callback =
          Uri.parse("shellpilot://oauth/vercel?code=auth_code_99&state=$state")
        val response = pkce.exchangeCallback(callback)
        assertEquals("vcp_oauth_tok", response.accessToken)
        assertEquals("usr_123", response.userId)
        assertEquals("auth_code_99", capturedExchange?.getString("code"))
        assertTrue(capturedExchange?.getString("code_verifier").orEmpty().isNotBlank())
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `vercel deploy NEVER auto-approves even when alwaysAllowGlobal and autoAllowSession are enabled`() =
    runBlocking {
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_hitl"))
      repo.ensureProjectInitialized("proj1")
      repo.writeFile("proj1", "index.html", "<p>Hi</p>").getOrThrow()

      val vault = FakeKeyVaultRepository(mapOf(ExternalConnectorType.VERCEL.keystoreAlias to "tok"))
      val mockVercel = MockWebServer()
      mockVercel.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return when {
              request.path?.startsWith("/v13/deployments") == true && request.method == "POST" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody("""{"id":"dpl_1","url":"site-1.vercel.app","readyState":"READY"}""")
              else -> MockResponse().setResponseCode(404)
            }
          }
        }
      mockVercel.start()
      try {
        val extClient =
          ExternalConnectorClient(
            keyVault = vault,
            baseUrlOverrides =
              mapOf(ExternalConnectorType.VERCEL to mockVercel.url("/").toString().trimEnd('/')),
          )
        val vercelState =
          ExternalConnectorState(
            type = ExternalConnectorType.VERCEL,
            isConfigured = true,
            connectedHandle = "@hobbydev",
          )
        val registry =
          AgentToolRegistry(
            plugins =
              VercelToolPlugins.createAll(
                externalConnectorClient = extClient,
                fileRepository = repo,
                connectorStateProvider = { vercelState },
              )
          )

        var turnCount = 0
        val fakeLlm =
          object : AgentLlmClient {
            override suspend fun isConfigured() = true
            override suspend fun testConnection() = Result.success("ok")
            override suspend fun planNextTurn(
              project: ProjectContext,
              conversation: List<AgentMessage>,
              workspaceFiles: List<String>,
              mode: AgentMode,
              effort: AgentEffort,
              onTokenDelta: (String) -> Unit,
            ): Result<LlmTurnResponse> {
              turnCount++
              return if (turnCount == 1) {
                Result.success(
                  LlmTurnResponse(
                    assistantMessage = "Ready to deploy your workspace to Vercel.",
                    toolCalls =
                      listOf(
                        AgentToolCall.Extension(
                          id = "call_deploy_1",
                          toolName = VercelToolPlugins.TOOL_VERCEL_DEPLOY_WORKSPACE,
                          argumentsJson = """{"project_name":"my-app","target":"preview"}""",
                          riskLevel = ToolRiskLevel.DESTRUCTIVE,
                        )
                      ),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "test-model",
                  )
                )
              } else {
                Result.success(
                  LlmTurnResponse(
                    assistantMessage = "Deployment finished.",
                    toolCalls = emptyList(),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "test-model",
                  )
                )
              }
            }
          }

        val orchestrator =
          AgentOrchestrator(
            fileRepository = repo,
            toolExecutor = FileToolExecutor(fileRepository = repo, toolRegistry = registry),
            stepDelayMs = 0L,
            dispatcher = Dispatchers.Default,
            llmClient = fakeLlm,
          )
        orchestrator.setAlwaysAllowGlobal(true)
        orchestrator.setAutoAllowSession(true)

        val project = ProjectContext("proj1", "Demo", "main", "ubuntu", "/root/proj1")
        orchestrator.startTask(project, "Deploy my site to Vercel")

        val awaiting =
          withTimeout(5_000L) {
            orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
          } as AgentLoopState.AwaitingApproval

        assertEquals(VercelToolPlugins.TOOL_VERCEL_DEPLOY_WORKSPACE, awaiting.toolCall.toolName)

        orchestrator.submitApprovalDecision(awaiting.toolCall.id, HitlDecision.Approve)
        val completed =
          withTimeout(5_000L) {
            orchestrator.loopState.first { it is AgentLoopState.Completed || it is AgentLoopState.Error }
          }
        assertTrue("Expected Completed, got $completed", completed is AgentLoopState.Completed)
      } finally {
        mockVercel.shutdown()
      }
    }

  @Test
  fun `provider health tracker tracks real per-device usage and blends remote trust scores`() {
    val tracker = ProviderHealthTracker()
    val kilo =
      PRECONFIGURED_PROVIDERS.first { it.id == "kilo-gateway-free" }.let { entry ->
        SavedProviderConfig(
          providerId = entry.id,
          displayName = entry.displayName,
          slug = entry.slug,
          protocol = entry.protocol,
          baseUrl = entry.defaultBaseUrl,
          keystoreAlias = entry.keystoreAlias,
          defaultModel = entry.defaultModel,
          requiresApiKey = false,
        )
      }
    val candidate = RoutedCandidate(kilo, "kilo-auto/free", "", kilo.baseUrl)
    tracker.recordSuccess(candidate, latencyMs = 380L)
    tracker.recordTokenUsage("kilo-gateway-free", inputTokens = 1200, outputTokens = 350)
    tracker.recordFailure(candidate, ProviderHttpException(429, null, "rate limit"))

    val snap = tracker.usageSnapshots.value["kilo-gateway-free"]
    assertNotNull(snap)
    assertEquals(1, snap?.requestsSucceeded)
    assertEquals(1, snap?.requestsRateLimited)
    assertEquals(1200, snap?.estimatedInputTokens)
    assertEquals(350, snap?.estimatedOutputTokens)

    val beforeRemote = tracker.trustScoreAdjustment("kilo-gateway-free", "kilo-auto/free")
    tracker.applyRemoteHealthSnapshots(
      listOf(
        com.shellpilot.app.data.backend.RemoteModelHealth(
          providerId = "kilo-gateway-free",
          modelId = "kilo-auto/free",
          successCount = 30,
          failureCount = 0,
          rateLimitCount = 0,
          successRate = 1.0,
          medianLatencyMs = 300L,
          trustAdjustment = -8,
          lastHttpStatus = 200,
        )
      )
    )
    val afterRemote = tracker.trustScoreAdjustment("kilo-gateway-free", "kilo-auto/free")
    assertTrue("Remote positive trust hint must improve score ($afterRemote < $beforeRemote)", afterRemote < beforeRemote)
    assertEquals(beforeRemote - 2, afterRemote)
  }

  @Test
  fun `managedAiProxyClient syncs dynamic keyless catalog into SecureKeyVault with TTL caching`() =
    runBlocking {
      val backendServer = MockWebServer()
      var catalogCalls = 0
      backendServer.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return when (request.path) {
              "/api/capabilities" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "oauthEnabled": false,
                      "vercelConnectModes": ["token"],
                      "keylessRoutingMode": "direct_device",
                      "requiresDeveloperAiKeys": false,
                      "supportsSharedTelemetry": true
                    }
                    """.trimIndent()
                  )
              "/api/catalog" -> {
                catalogCalls++
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "version": "2026.12.2",
                      "providers": [
                        {
                          "id": "pollinations",
                          "slug": "pollinations",
                          "displayName": "Pollinations AI",
                          "protocol": "OPENAI_COMPATIBLE",
                          "baseUrl": "https://gen.pollinations.ai/v1",
                          "defaultModel": "openai",
                          "requiresApiKey": false,
                          "models": [
                            { "id": "openai", "displayName": "OpenAI", "tier": "FREE", "supportsToolCalling": true, "supportsVision": true },
                            { "id": "openai-fast", "displayName": "OpenAI Fast", "tier": "FREE", "supportsToolCalling": true, "supportsVision": true },
                            { "id": "qwen-coder", "displayName": "Qwen Coder", "tier": "FREE", "supportsToolCalling": true, "supportsVision": false }
                          ]
                        },
                        {
                          "id": "open-free-mesh",
                          "slug": "open-free-mesh",
                          "displayName": "Open Free Mesh",
                          "protocol": "OPENAI_COMPATIBLE",
                          "baseUrl": "https://mesh.example.com/v1",
                          "defaultModel": "mesh-coder-free",
                          "requiresApiKey": false,
                          "models": [
                            { "id": "mesh-coder-free", "displayName": "Mesh Coder", "tier": "FREE", "supportsToolCalling": true, "supportsVision": false }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              }
              "/api/health" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "models": [
                        {
                          "providerId": "open-free-mesh",
                          "modelId": "mesh-coder-free",
                          "successCount": 25,
                          "failureCount": 0,
                          "rateLimitCount": 0,
                          "successRate": 1.0,
                          "medianLatencyMs": 400,
                          "trustAdjustment": -6,
                          "lastHttpStatus": 200
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              else -> MockResponse().setResponseCode(404)
            }
          }
        }
      backendServer.start()
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val prefs =
        context.getSharedPreferences(
          "vault_test_${System.nanoTime()}",
          android.content.Context.MODE_PRIVATE,
        )
      val vault = SecureKeyVault(context, preferencesOverride = prefs)
      val tracker = ProviderHealthTracker()
      val backendUrl = backendServer.url("/").toString().trimEnd('/')
      var clock = 1_000_000L
      val proxyClient =
        ManagedAiProxyClient(
          backendClient = ShellPilotBackendClient(),
          keyVault = vault,
          healthTracker = tracker,
          backendUrlProvider = { backendUrl },
          nowMs = { clock },
        )
      try {
        proxyClient.ensureSynced(force = false).getOrThrow()
        assertEquals(1, catalogCalls)

        val providers = vault.observeProviderConfigs().value
        val pollinations = providers.first { it.providerId == "pollinations" }
        assertTrue(pollinations.enabledModelIds.containsAll(listOf("openai", "openai-fast", "qwen-coder")))

        val discovered = providers.firstOrNull { it.providerId == "open-free-mesh" }
        assertNotNull("Remote-only keyless catalog provider must be registered automatically", discovered)
        assertFalse(discovered!!.requiresApiKey)
        assertEquals("https://mesh.example.com/v1", discovered.baseUrl)
        assertTrue(discovered.enabledModelIds.contains("mesh-coder-free"))
        assertEquals(-3, tracker.trustScoreAdjustment("open-free-mesh", "mesh-coder-free"))

        // Second sync within TTL must hit cache without re-fetching /api/catalog
        clock += 5_000L
        proxyClient.ensureSynced(force = false).getOrThrow()
        assertEquals(1, catalogCalls)
      } finally {
        proxyClient.close()
        backendServer.shutdown()
      }
    }

  @Test
  fun `liveAgentLlmClient with managedAiProxyClient routes direct keyless providers, fails over, and reports anonymous telemetry`() =
    runBlocking {
      val backendServer = MockWebServer()
      val providerServer = MockWebServer()
      val telemetryEvents = java.util.Collections.synchronizedList(mutableListOf<JSONObject>())
      val sseDoneChunk =
        "data: {\"id\":\"cmpl_1\",\"choices\":[{\"delta\":{\"content\":\"Hello from Kilo\"}}]}\n\n" +
          "data: {\"id\":\"cmpl_1\",\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n" +
          "data: [DONE]\n\n"

      backendServer.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return when (request.path) {
              "/api/capabilities" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "oauthEnabled": false,
                      "vercelConnectModes": ["token"],
                      "keylessRoutingMode": "direct_device",
                      "requiresDeveloperAiKeys": false,
                      "supportsSharedTelemetry": true
                    }
                    """.trimIndent()
                  )
              "/api/catalog" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "version": "2026.12.2",
                      "providers": [
                        {
                          "id": "pollinations",
                          "slug": "pollinations",
                          "displayName": "Pollinations AI",
                          "protocol": "OPENAI_COMPATIBLE",
                          "baseUrl": "${providerServer.url("/pollinations/v1")}",
                          "defaultModel": "openai",
                          "requiresApiKey": false,
                          "models": [
                            { "id": "openai", "displayName": "OpenAI", "tier": "FREE", "supportsToolCalling": true, "supportsVision": true }
                          ]
                        },
                        {
                          "id": "kilo-gateway-free",
                          "slug": "kilo-free",
                          "displayName": "Kilo Gateway",
                          "protocol": "OPENAI_COMPATIBLE",
                          "baseUrl": "${providerServer.url("/kilo/v1")}",
                          "defaultModel": "kilo-auto/free",
                          "requiresApiKey": false,
                          "models": [
                            { "id": "kilo-auto/free", "displayName": "Kilo Auto", "tier": "FREE", "supportsToolCalling": true, "supportsVision": false }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              "/api/health" ->
                MockResponse().setResponseCode(200).setBody("""{"models":[]}""")
              "/api/telemetry" -> {
                telemetryEvents.add(JSONObject(request.body.readUtf8()))
                MockResponse().setResponseCode(202).setBody("""{"ok":true}""")
              }
              else -> MockResponse().setResponseCode(404)
            }
          }
        }

      providerServer.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.path.orEmpty()
            return when {
              path.startsWith("/pollinations/") ->
                MockResponse().setResponseCode(503).setBody("""{"error":"upstream busy"}""")
              path.startsWith("/kilo/") ->
                MockResponse()
                  .setResponseCode(200)
                  .setHeader("Content-Type", "text/event-stream")
                  .setBody(sseDoneChunk)
              else -> MockResponse().setResponseCode(404)
            }
          }
        }

      backendServer.start()
      providerServer.start()
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val prefs =
        context.getSharedPreferences(
          "vault_routing_${System.nanoTime()}",
          android.content.Context.MODE_PRIVATE,
        )
      val vault = SecureKeyVault(context, preferencesOverride = prefs)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_keyless_route"))
      repo.ensureProjectInitialized("demo")
      val tracker = ProviderHealthTracker()
      val backendUrl = backendServer.url("/").toString().trimEnd('/')
      val proxyClient =
        ManagedAiProxyClient(
          backendClient = ShellPilotBackendClient(),
          keyVault = vault,
          healthTracker = tracker,
          backendUrlProvider = { backendUrl },
        )
      val llmClient =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          healthTracker = tracker,
          managedAiProxyClient = proxyClient,
        )

      try {
        val project = ProjectContext("demo", "Demo", "main", "ubuntu", "/root/demo")
        val response =
          llmClient.planNextTurn(
            project = project,
            conversation = listOf(AgentMessage("u1", false, "NOW", "Say hello and check files")),
            workspaceFiles = listOf("README.md"),
            mode = AgentMode.BUILD,
            effort = AgentEffort.MEDIUM,
          ) {}.getOrThrow()

        assertEquals("Hello from Kilo", response.assistantMessage)
        assertEquals("kilo-auto/free", response.modelUsed)

        // Allow async anonymous telemetry coroutines to land on MockWebServer.
        withTimeout(3_000L) {
          while (telemetryEvents.size < 2) {
            kotlinx.coroutines.delay(25L)
          }
        }
        val polEvent = telemetryEvents.first { it.getString("providerId") == "pollinations" }
        assertFalse(polEvent.getBoolean("ok"))
        assertEquals(503, polEvent.getInt("httpStatus"))
        assertFalse(polEvent.has("prompt"))
        assertFalse(polEvent.has("apiKey"))

        val kiloEvent = telemetryEvents.first { it.getString("providerId") == "kilo-gateway-free" }
        assertTrue(kiloEvent.getBoolean("ok"))
        assertEquals(200, kiloEvent.getInt("httpStatus"))
      } finally {
        proxyClient.close()
        backendServer.shutdown()
        providerServer.shutdown()
      }
    }

  @Test
  fun `managedAiProxyClient routes via managed_proxy when advertised, fails over to direct_device, and never proxies BYOK keys`() =
    runBlocking {
      val backendServer = MockWebServer()
      val directServer = MockWebServer()
      var proxyHeaderSeen: String? = null
      var proxyCallCount = 0
      var directCallCount = 0
      val sseDirect =
        "data: {\"id\":\"cmpl_d\",\"choices\":[{\"delta\":{\"content\":\"Direct fallback reply\"}}]}\n\n" +
          "data: {\"id\":\"cmpl_d\",\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n" +
          "data: [DONE]\n\n"

      backendServer.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return when (request.path) {
              "/api/capabilities" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "oauthEnabled": false,
                      "vercelConnectModes": ["token"],
                      "keylessRoutingMode": "managed_proxy",
                      "managedProxyPath": "/api/ai/chat/completions",
                      "requiresDeveloperAiKeys": false,
                      "supportsSharedTelemetry": true
                    }
                    """.trimIndent()
                  )
              "/api/catalog" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "version": "2026.12.2",
                      "providers": [
                        {
                          "id": "pollinations",
                          "slug": "pollinations",
                          "displayName": "Pollinations AI",
                          "protocol": "OPENAI_COMPATIBLE",
                          "baseUrl": "${directServer.url("/direct/v1")}",
                          "defaultModel": "openai",
                          "requiresApiKey": false,
                          "models": [
                            { "id": "openai", "displayName": "OpenAI", "tier": "FREE", "supportsToolCalling": true }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                  )
              "/api/health" -> MockResponse().setResponseCode(200).setBody("""{"models":[]}""")
              "/api/ai/chat/completions" -> {
                proxyCallCount++
                proxyHeaderSeen = request.getHeader("X-ShellPilot-Provider")
                MockResponse().setResponseCode(502).setBody("""{"error":"proxy cold timeout"}""")
              }
              "/api/telemetry" -> MockResponse().setResponseCode(202).setBody("""{"ok":true}""")
              else -> MockResponse().setResponseCode(404)
            }
          }
        }

      directServer.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            directCallCount++
            return MockResponse()
              .setResponseCode(200)
              .setHeader("Content-Type", "text/event-stream")
              .setBody(sseDirect)
          }
        }

      backendServer.start()
      directServer.start()
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val prefs =
        context.getSharedPreferences(
          "vault_proxy_${System.nanoTime()}",
          android.content.Context.MODE_PRIVATE,
        )
      val vault = SecureKeyVault(context, preferencesOverride = prefs)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_proxy_fallback"))
      repo.ensureProjectInitialized("demo")
      val tracker = ProviderHealthTracker()
      val backendUrl = backendServer.url("/").toString().trimEnd('/')
      val proxyClient =
        ManagedAiProxyClient(
          backendClient = ShellPilotBackendClient(),
          keyVault = vault,
          healthTracker = tracker,
          backendUrlProvider = { backendUrl },
        )
      val llmClient =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          healthTracker = tracker,
          managedAiProxyClient = proxyClient,
        )

      try {
        // Verify BYOK candidates NEVER get routed through the managed proxy
        val byokProvider =
          SavedProviderConfig(
            providerId = "openai",
            displayName = "OpenAI",
            slug = "openai",
            protocol = LlmProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://api.openai.com/v1",
            keystoreAlias = "byok_openai_api_key",
            requiresApiKey = true,
          )
        proxyClient.ensureSynced(force = true).getOrThrow()
        val byokTargets =
          proxyClient.resolveExecutionTargets(
            RoutedCandidate(byokProvider, "gpt-4o", "sk-user-secret", byokProvider.baseUrl)
          )
        assertEquals(1, byokTargets.size)
        assertFalse(byokTargets.first().viaManagedProxy)

        // Verify keyless candidate attempts managed_proxy first, then transparently falls back direct_device
        vault.setChatModelSelection(
          ChatModelSelection.SpecificModel("pollinations", "Pollinations AI", "openai")
        )
        val project = ProjectContext("demo", "Demo", "main", "ubuntu", "/root/demo")
        val response =
          llmClient.planNextTurn(
            project = project,
            conversation = listOf(AgentMessage("u1", false, "NOW", "Reply directly")),
            workspaceFiles = emptyList(),
            mode = AgentMode.PLAN,
            effort = AgentEffort.LOW,
          ) {}.getOrThrow()

        assertEquals(1, proxyCallCount)
        assertEquals("pollinations", proxyHeaderSeen)
        assertEquals(1, directCallCount)
        assertEquals("Direct fallback reply", response.assistantMessage)
        // After proxy 502, proxy circuit breaker must be in cooldown so next target goes direct
        assertTrue(proxyClient.state.value.proxyCooldownUntilMs > System.currentTimeMillis())
      } finally {
        proxyClient.close()
        backendServer.shutdown()
        directServer.shutdown()
      }
    }

  @Test
  fun `pingHealth measures live latency, parses health status, and updates ManagedAiProxyClient reachability`() =
    runBlocking {
      val server = MockWebServer()
      var failHealth = false
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse {
            return if (request.path == "/api/health") {
              if (failHealth) {
                MockResponse().setResponseCode(503).setBody("""{"ok":false}""")
              } else {
                MockResponse()
                  .setResponseCode(200)
                  .setBody("""{"ok":true,"modelCount":4,"models":[]}""")
              }
            } else {
              MockResponse().setResponseCode(404)
            }
          }
        }
      server.start()
      val context = ApplicationProvider.getApplicationContext<android.content.Context>()
      val prefs =
        context.getSharedPreferences(
          "vault_ping_${System.nanoTime()}",
          android.content.Context.MODE_PRIVATE,
        )
      val vault = SecureKeyVault(context, preferencesOverride = prefs)
      val tracker = ProviderHealthTracker()
      val baseUrl = server.url("/").toString().trimEnd('/')
      val backendClient = ShellPilotBackendClient()
      val proxyClient =
        ManagedAiProxyClient(
          backendClient = backendClient,
          keyVault = vault,
          healthTracker = tracker,
          backendUrlProvider = { baseUrl },
        )
      try {
        val okPing = proxyClient.pingHealth(baseUrl).getOrThrow()
        assertTrue(okPing.ok)
        assertEquals(200, okPing.httpStatus)
        assertEquals(4, okPing.trackedModels)
        assertTrue(okPing.latencyMs >= 1L)
        assertTrue(okPing.statusLabel.contains("200"))
        assertTrue(proxyClient.state.value.isReachable)

        failHealth = true
        val errPing = proxyClient.pingHealth(baseUrl).getOrThrow()
        assertFalse(errPing.ok)
        assertEquals(503, errPing.httpStatus)
        assertTrue(errPing.statusLabel.contains("503"))
        assertFalse(proxyClient.state.value.isReachable)

        val invalidUrlResult = backendClient.pingHealth("http://not-https.example.com")
        assertTrue(invalidUrlResult.isFailure)
      } finally {
        proxyClient.close()
        server.shutdown()
      }
    }

  @Test
  fun `llmProvidersAndUsagePane shows Test Connection and Sync Now buttons with no manual URL input field`() {
    var testedUrl: String? = null
    var syncClicked = false
    composeRule.setContent {
      ShellPilotTheme {
        LlmProvidersAndUsagePane(
          providerConfigs = emptyList(),
          isTestingKey = false,
          keyValidationMessage = null,
          keyValidationSuccess = null,
          revealedKeySecretsByAlias = emptyMap(),
          onTestProviderKey = { _, _, _, _, _ -> },
          onSavePreconfiguredKey = { _, _ -> },
          onRevokeApiKey = {},
          onSetKeyRoutingMode = { _, _ -> },
          onRequestSecretRevealAuth = {},
          onRevealProviderKey = {},
          onHideProviderKey = {},
          onStatusMessage = {},
          sharedBackendUrl = "",
          effectiveBackendUrl = "https://shellpilot.vercel.app",
          backendCapabilities =
            BackendCapabilities(
              backendVersion = "2026.12.2",
              features = listOf("live_keyless_catalog", "shared_model_health"),
            ),
          backendHealthPing =
            BackendHealthPingResult(
              baseUrl = "https://shellpilot.vercel.app",
              ok = true,
              httpStatus = 200,
              latencyMs = 84L,
              trackedModels = 3,
              statusLabel = "Online · HTTP 200",
            ),
          onTestSharedBackendConnection = { testedUrl = it },
          onSyncSharedBackend = { syncClicked = true },
        )
      }
    }

    // Manual URL text input and Save URL button must not exist
    composeRule.onNodeWithTag("shared_backend_url_input").assertDoesNotExist()
    composeRule.onNodeWithTag("shared_backend_save_button").assertDoesNotExist()

    // Info surface, Test Connection, and Sync Now must be displayed
    composeRule.onNodeWithTag("shared_backend_info_surface").assertIsDisplayed()
    composeRule.onNodeWithTag("shared_backend_test_button").assertIsDisplayed()
    composeRule.onNodeWithTag("shared_backend_sync_button").assertIsDisplayed()
    composeRule.onNodeWithTag("shared_backend_ping_status").assertIsDisplayed()
    composeRule.onNodeWithText("Online · HTTP 200").assertIsDisplayed()
    composeRule.onNodeWithText("84 ms · 3 models").assertIsDisplayed()
    composeRule.onNodeWithText("v2026.12.2").assertIsDisplayed()

    composeRule.onNodeWithTag("shared_backend_test_button").performClick()
    assertEquals("https://shellpilot.vercel.app", testedUrl)

    composeRule.onNodeWithTag("shared_backend_sync_button").performClick()
    assertTrue(syncClicked)
  }

  @Test
  fun `normalizeBackendRootUrl strips full endpoint paths, handles bare hosts and quotes, and preserves loopback`() {
    val client = ShellPilotBackendClient()

    // Strips endpoint suffixes accidentally entered by user or environment
    assertEquals("https://my-backend.vercel.app", client.normalizeBackendRootUrl("https://my-backend.vercel.app/api/health"))
    assertEquals("https://my-backend.vercel.app", client.normalizeBackendRootUrl("https://my-backend.vercel.app/api/capabilities"))
    assertEquals("https://my-backend.vercel.app", client.normalizeBackendRootUrl("https://my-backend.vercel.app/api/catalog"))
    assertEquals("https://my-backend.vercel.app", client.normalizeBackendRootUrl("https://my-backend.vercel.app/api/telemetry"))
    assertEquals("https://my-backend.vercel.app", client.normalizeBackendRootUrl("https://my-backend.vercel.app/api"))
    assertEquals("https://my-backend.vercel.app", client.normalizeBackendRootUrl("https://my-backend.vercel.app/"))

    // Strips surrounding quotes
    assertEquals("https://quoted-backend.vercel.app", client.normalizeBackendRootUrl("\"https://quoted-backend.vercel.app\""))
    assertEquals("https://quoted-backend.vercel.app", client.normalizeBackendRootUrl("'https://quoted-backend.vercel.app'"))

    // Auto-prepends https:// to bare hosts
    assertEquals("https://bare-host.vercel.app", client.normalizeBackendRootUrl("bare-host.vercel.app"))
    assertEquals("https://bare-host.vercel.app", client.normalizeBackendRootUrl("bare-host.vercel.app/api/health"))

    // Preserves local loopback http
    assertEquals("http://localhost:3000", client.normalizeBackendRootUrl("http://localhost:3000"))
    assertEquals("http://127.0.0.1:8080", client.normalizeBackendRootUrl("http://127.0.0.1:8080/api/health"))

    // Rejects remote insecure http
    assertNull(client.normalizeBackendRootUrl("http://insecure-backend.com"))
  }

  @Test
  fun `remote catalog update merges new models into existing fetchedModels and activates effectiveEnabled without app edits`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<android.app.Application>()
      val vault = SecureKeyVault(app, ioDispatcher = Dispatchers.Unconfined)

      // Initial state has standard default models
      val initialPollinations = vault.observeProviderConfigs().value.first { it.providerId == "pollinations" }
      val initialModelIds = initialPollinations.fetchedModels.map { it.id }
      assertTrue(initialModelIds.contains("openai"))

      // Simulate a new model added to Vercel's /api/catalog without updating the app
      val newRemoteModel =
        ProviderModelInfo(
          id = "deepseek-r1-free",
          displayName = "DeepSeek R1 (Free)",
          tier = ModelTier.FREE,
          isAlwaysFree = true,
          supportsToolCalling = true,
        )
      val updatedCatalogEntry =
        ProviderCatalogEntry(
          id = "pollinations",
          slug = "pollinations",
          displayName = "Pollinations AI",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          defaultBaseUrl = "https://gen.pollinations.ai/v1",
          defaultModel = "openai",
          keystoreAlias = "byok_pollinations_keyless",
          requiresApiKey = false,
          defaultModels = initialPollinations.fetchedModels + listOf(newRemoteModel),
        )

      vault.applyKeylessCatalogOverrides(listOf(updatedCatalogEntry))

      val updatedPollinations = vault.observeProviderConfigs().value.first { it.providerId == "pollinations" }
      val updatedModelIds = updatedPollinations.fetchedModels.map { it.id }
      assertTrue(updatedModelIds.contains("deepseek-r1-free"))
      assertTrue(updatedPollinations.enabledModelIds.contains("deepseek-r1-free"))
    }

  @Test
  fun `freeLlmManagerCard renders mode toggles ping button fastest free action and quick switcher`() {
    val providers =
      listOf(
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
      )

    var chosenPreference: RoutingPreference? = null
    var pingAllClicked = false
    var fastestFreeClicked = false
    var selectedChatModel: ChatModelSelection? = null

    composeRule.setContent {
      ShellPilotTheme {
        LlmProvidersAndUsagePane(
          providerConfigs = providers,
          isTestingKey = false,
          keyValidationMessage = null,
          keyValidationSuccess = null,
          revealedKeySecretsByAlias = emptyMap(),
          onTestProviderKey = { _, _, _, _, _ -> },
          onSavePreconfiguredKey = { _, _ -> },
          onRevokeApiKey = {},
          onSetKeyRoutingMode = { _, _ -> },
          onRequestSecretRevealAuth = {},
          onRevealProviderKey = {},
          onHideProviderKey = {},
          onStatusMessage = {},
          routingPreference = RoutingPreference.BALANCED,
          chatModelSelection = ChatModelSelection.GlobalAuto,
          isAutoPingingModels = false,
          lastAutoPingSummary = "Pinged 1 model(s): 1 ready, 0 unavailable · Fastest: openai (42ms)",
          onSelectRoutingPreference = { chosenPreference = it },
          onSelectChatModel = { selectedChatModel = it },
          onPingAllReadyModels = { pingAllClicked = true },
          onSwitchToFastestFreeModel = { fastestFreeClicked = true },
        )
      }
    }

    composeRule.onNodeWithTag("free_llm_manager_card").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("free_manager_mode_always_free").performScrollTo().performClick()
    assertEquals(RoutingPreference.ALWAYS_FREE, chosenPreference)

    composeRule.onNodeWithTag("ping_all_ready_models_button").performScrollTo().performClick()
    assertTrue(pingAllClicked)

    composeRule.onNodeWithTag("switch_fastest_free_button").performScrollTo().performClick()
    assertTrue(fastestFreeClicked)

    composeRule.onNodeWithTag("auto_ping_summary_banner").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("42ms").performScrollTo().assertIsDisplayed()

    composeRule
      .onNodeWithTag("quick_switch_model_pollinations_openai")
      .performScrollTo()
      .performClick()
    assertEquals(
      ChatModelSelection.SpecificModel("pollinations", "Pollinations AI", "openai"),
      selectedChatModel,
    )
  }

  private class FakeKeyVaultRepository(
    private val secrets: Map<String, String> = emptyMap(),
  ) : KeyVaultRepository {
    override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = MutableStateFlow(emptyList())
    override fun observeLlmConfig(): StateFlow<LlmConfig> = MutableStateFlow(LlmConfig())
    override fun observeBiometricLockEnabled(): StateFlow<Boolean> = MutableStateFlow(false)
    override fun observeIsVaultUnlocked(): StateFlow<Boolean> = MutableStateFlow(true)
    override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> =
      MutableStateFlow(emptyList())
    override fun observeChatModelSelection(): StateFlow<ChatModelSelection> =
      MutableStateFlow(ChatModelSelection.GlobalAuto)
    override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> =
      MutableStateFlow(emptyList())
    override fun observeActiveSandboxProviderId(): StateFlow<String> = MutableStateFlow("docker_local")
    override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> =
      Result.success(Unit)
    override suspend fun revokeKey(alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun readSecret(alias: String): String? = secrets[alias]
    override suspend fun getMaskedPreview(alias: String): String? = secrets[alias]
    override suspend fun addProviderApiKey(
      providerId: String,
      label: String,
      secretChars: CharArray,
    ): Result<ProviderApiKeyEntry> = Result.failure(UnsupportedOperationException())
    override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> =
      Result.success(Unit)
    override suspend fun setProviderKeyRoutingMode(
      providerId: String,
      mode: ProviderKeyRoutingMode,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateKeyTestStatus(
      providerId: String,
      alias: String,
      success: Boolean,
      message: String?,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateLlmConfig(config: LlmConfig): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
      protocol: LlmProviderType,
      defaultModel: String,
    ): Result<SavedProviderConfig> = Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderFetchedModels(
      providerId: String,
      models: List<ProviderModelInfo>,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderEnabledModels(
      providerId: String,
      enabledModelIds: List<String>,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateModelTestStatus(
      providerId: String,
      modelId: String,
      status: ModelTestStatus,
      message: String?,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> =
      Result.success(Unit)
    override suspend fun saveCustomSandboxProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
    ): Result<SavedSandboxProviderConfig> = Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> =
      Result.success(Unit)
    override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> =
      Result.success(Unit)
    override suspend fun setBiometricLockEnabled(enabled: Boolean) {}
    override fun setVaultUnlocked(unlocked: Boolean) {}
  }
}
