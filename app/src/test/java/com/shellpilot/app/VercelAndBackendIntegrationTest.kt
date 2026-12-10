package com.shellpilot.app

import android.net.Uri
import android.util.Base64
import com.shellpilot.app.data.auth.VercelOAuthPkce
import com.shellpilot.app.data.backend.ShellPilotBackendClient
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.llm.ProviderHttpException
import com.shellpilot.app.data.llm.RoutedCandidate
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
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
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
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
