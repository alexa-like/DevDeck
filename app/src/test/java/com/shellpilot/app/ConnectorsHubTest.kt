package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.data.connector.McpClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.ConnectorToolPlugins
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.PermissionGateManager
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.LlmTurnResponse
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorApprovalRequest
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorPermission
import com.shellpilot.app.domain.model.ConnectorType
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.McpTransport
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.QuickSetupConnectorPrompt
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.components.AgentWorkspacePane
import com.shellpilot.app.presentation.shell.components.ConnectorsScreen
import com.shellpilot.app.ui.theme.ShellPilotTheme
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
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
@Config(sdk = [36], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectorsHubTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val projectAlpha =
    ProjectContext(
      id = "proj-alpha",
      name = "alpha-app",
      branch = "main",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/alpha-app",
    )

  private fun createIsolatedVault(
    app: Application,
    name: String,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("connectors_test_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = Dispatchers.Unconfined, preferencesOverride = prefs)
  }

  private fun createMcpJsonRpcDispatcher(
    toolCallCounter: AtomicInteger = AtomicInteger(0),
    serverName: String = "TestMCP",
    toolName: String = "mcp_echo",
  ): Dispatcher =
    object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        val body = request.body.readUtf8()
        val json = runCatching { JSONObject(body) }.getOrNull() ?: JSONObject()
        val id = json.opt("id")
        return when (json.optString("method")) {
          "initialize" ->
            MockResponse()
              .setResponseCode(200)
              .setHeader("Content-Type", "application/json")
              .setBody(
                JSONObject()
                  .put("jsonrpc", "2.0")
                  .put("id", id)
                  .put(
                    "result",
                    JSONObject()
                      .put("protocolVersion", "2024-11-05")
                      .put("serverInfo", JSONObject().put("name", serverName)),
                  )
                  .toString()
              )
          "notifications/initialized" ->
            MockResponse().setResponseCode(202).setBody("")
          "tools/list" ->
            MockResponse()
              .setResponseCode(200)
              .setHeader("Content-Type", "application/json")
              .setBody(
                JSONObject()
                  .put("jsonrpc", "2.0")
                  .put("id", id)
                  .put(
                    "result",
                    JSONObject().put(
                      "tools",
                      JSONArray().put(
                        JSONObject()
                          .put("name", toolName)
                          .put("description", "Echoes query via MCP server")
                          .put(
                            "inputSchema",
                            JSONObject()
                              .put("type", "object")
                              .put(
                                "properties",
                                JSONObject().put("query", JSONObject().put("type", "string")),
                              )
                              .put("required", JSONArray().put("query")),
                          ),
                      ),
                    ),
                  )
                  .toString()
              )
          "tools/call" -> {
            val count = toolCallCounter.incrementAndGet()
            val params = json.optJSONObject("params") ?: JSONObject()
            val args = params.optJSONObject("arguments") ?: JSONObject()
            MockResponse()
              .setResponseCode(200)
              .setHeader("Content-Type", "application/json")
              .setBody(
                JSONObject()
                  .put("jsonrpc", "2.0")
                  .put("id", id)
                  .put(
                    "result",
                    JSONObject()
                      .put("isError", false)
                      .put(
                        "content",
                        JSONArray().put(
                          JSONObject()
                            .put("type", "text")
                            .put("text", "mcp_ok #$count: ${args.optString("query")}"),
                        ),
                      ),
                  )
                  .toString()
              )
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

  @Test
  fun `curated catalog seeds skills mcps plugins persists installs and encrypts secrets`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "catalog_persist")
      val connectorsDir = tempFolder.newFolder("connectors_persist")

      val repo =
        ConnectorRepository(
          connectorsDir = connectorsDir,
          keyVault = vault,
          mcpClient = McpClient(OkHttpClient(), dispatcher),
          ioDispatcher = dispatcher,
        )
      repo.hydrateInitialState()

      val catalog = repo.connectors.value
      assertEquals(4, catalog.count { it.type == ConnectorType.SKILL && it.isCurated })
      assertEquals(5, catalog.count { it.type == ConnectorType.MCP_SERVER && it.isCurated })
      assertEquals(3, catalog.count { it.type == ConnectorType.PLUGIN && it.isCurated })

      // Install curated skill & custom MCP server with secret token
      val installedSkill = repo.installConnector("karpathy-surgical-coding").getOrThrow()
      assertTrue(installedSkill.isInstalled)
      assertTrue(installedSkill.isEnabled)
      assertEquals(ConnectionStatus.CONNECTED, installedSkill.connectionStatus)

      val server = MockWebServer()
      server.dispatcher = createMcpJsonRpcDispatcher(serverName = "EchoMCP", toolName = "mcp_echo")
      server.start()
      try {
        val mcpUrl = server.url("/mcp").toString()
        val discovery =
          repo.discoverMcpToolsPreview(
            transport = McpTransport.SSE_HTTP,
            url = mcpUrl,
            command = null,
            args = emptyList(),
            envVars = mapOf("API_TOKEN" to "secret-xyz-1234"),
          ).getOrThrow()
        assertEquals(1, discovery.tools.size)
        assertEquals("mcp_echo", discovery.tools.first().name)

        val customMcp =
          repo.installCustomMcpServer(
            name = "Echo Server",
            description = "Custom MCP test server",
            transport = McpTransport.SSE_HTTP,
            url = mcpUrl,
            command = null,
            args = emptyList(),
            envVars = mapOf("API_TOKEN" to "secret-xyz-1234"),
            discoveredTools = discovery.tools,
          ).getOrThrow()
        assertTrue(customMcp.isInstalled)
        assertEquals(ConnectionStatus.CONNECTED, customMcp.connectionStatus)
        // Registry JSON must NEVER write raw secret plaintext
        val registryText = File(connectorsDir, "registry.json").readText()
        assertFalse(registryText.contains("secret-xyz-1234"))
        // Vault holds the raw secret safely
        val storedSecret =
          vault.readSecret(SecureKeyVault.connectorEnvAlias(customMcp.id, "API_TOKEN"))
        assertEquals("secret-xyz-1234", storedSecret)

        // Reload from disk in a fresh repository instance
        val reloaded =
          ConnectorRepository(
            connectorsDir = connectorsDir,
            keyVault = vault,
            mcpClient = McpClient(OkHttpClient(), dispatcher),
            ioDispatcher = dispatcher,
          )
        reloaded.hydrateInitialState()
        assertTrue(
          reloaded.connectors.value.first { it.id == "karpathy-surgical-coding" }.isInstalled
        )
        val reloadedMcp = reloaded.connectors.value.first { it.id == customMcp.id }
        assertTrue(reloadedMcp.isInstalled)
        assertEquals("mcp_echo", reloadedMcp.discoveredTools.first().name)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `turn 1 auto activates matching skill and load_skill tool loads skill markdown`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "skills_auto")
    val connectorsDir = tempFolder.newFolder("connectors_skills")
    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_skills"), dispatcher)

    val repo =
      ConnectorRepository(
        connectorsDir = connectorsDir,
        keyVault = vault,
        mcpClient = McpClient(OkHttpClient(), dispatcher),
        ioDispatcher = dispatcher,
      )
    repo.hydrateInitialState()
    repo.installConnector("karpathy-surgical-coding").getOrThrow()
    repo.installConnector("systematic-debugging-root-cause").getOrThrow()

    val llmClient = LiveAgentLlmClient(vault, fileRepo, connectorRepository = repo)
    val section =
      llmClient.buildSkillsPromptSection(
        latestUserPrompt = "Please simplify and apply a surgical diff refactor cleanly",
        alreadyLoadedSkillIds = emptySet(),
      )
    assertTrue(section.contains("[INSTALLED SKILLS INDEX]"))
    assertTrue(section.contains("karpathy-surgical-coding"))
    assertTrue(section.contains("[AUTO-ACTIVATED SKILL: Karpathy Surgical Coding"))
    assertTrue(section.contains("Think Before Coding"))

    // Once already loaded, skip repeating full markdown while preserving index
    val dedupSection =
      llmClient.buildSkillsPromptSection(
        latestUserPrompt = "Please simplify and apply a surgical diff refactor cleanly",
        alreadyLoadedSkillIds = setOf("karpathy-surgical-coding"),
      )
    assertTrue(dedupSection.contains("[INSTALLED SKILLS INDEX]"))
    assertFalse(dedupSection.contains("[AUTO-ACTIVATED SKILL: Karpathy Surgical Coding"))

    // Verify load_skill plugin execution returns full markdown
    val registry =
      AgentToolRegistry(
        plugins = ConnectorToolPlugins.createAll(repo),
        connectorRepository = repo,
      )
    val loadRes =
      registry.execute(
        projectAlpha.id,
        AgentToolCall.Extension(
          id = "tc-load-skill",
          toolName = ConnectorToolPlugins.TOOL_LOAD_SKILL,
          argumentsJson = """{"skill_id":"systematic-debugging-root-cause"}""",
          riskLevel = ToolRiskLevel.READ_ONLY,
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        ),
      )
    assertTrue(loadRes.success)
    val json = JSONObject(loadRes.jsonPayload)
    assertEquals("systematic-debugging-root-cause", json.getString("skill_id"))
    assertTrue(json.getString("markdown").contains("Systematic Debugging"))
  }

  @Test
  fun `connector_lookup and connector_health_check return quick setup ids for missing setup`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "implicit_discovery")
      val repo =
        ConnectorRepository(
          connectorsDir = tempFolder.newFolder("connectors_discovery"),
          keyVault = vault,
          mcpClient = McpClient(OkHttpClient(), dispatcher),
          ioDispatcher = dispatcher,
        )
      repo.hydrateInitialState()
      val registry =
        AgentToolRegistry(
          plugins = ConnectorToolPlugins.createAll(repo),
          connectorRepository = repo,
        )

      // Lookup not-installed Supabase MCP -> yields quick_setup_connector_id
      val lookupRes =
        registry.execute(
          projectAlpha.id,
          AgentToolCall.Extension(
            id = "tc-lookup",
            toolName = ConnectorToolPlugins.TOOL_CONNECTOR_LOOKUP,
            argumentsJson = """{"query":"supabase"}""",
            riskLevel = ToolRiskLevel.READ_ONLY,
            approvalStatus = ApprovalStatus.AUTO_PERMITTED,
          ),
        )
      assertTrue(lookupRes.success)
      val lookupJson = JSONObject(lookupRes.jsonPayload)
      assertTrue(
        lookupJson.getString("quick_setup_connector_id") in
          setOf("supabase-mcp", "fullstack-supabase-builder")
      )

      // Install GitHub MCP without token -> health check yields AUTH_REQUIRED & quick_setup_connector_id
      repo.installConnector("github-mcp").getOrThrow()
      val healthRes =
        registry.execute(
          projectAlpha.id,
          AgentToolCall.Extension(
            id = "tc-health",
            toolName = ConnectorToolPlugins.TOOL_CONNECTOR_HEALTH_CHECK,
            argumentsJson = """{"connector_id":"github-mcp"}""",
            riskLevel = ToolRiskLevel.READ_ONLY,
            approvalStatus = ApprovalStatus.AUTO_PERMITTED,
          ),
        )
      assertFalse(healthRes.success)
      val healthJson = JSONObject(healthRes.jsonPayload)
      assertEquals("AUTH_REQUIRED", healthJson.getString("connection_status"))
      assertEquals("github-mcp", healthJson.getString("quick_setup_connector_id"))
    }

  @Test
  fun `external MCP connector bypasses global AUTO_ALLOW and enforces Once Session and Deny consent`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "consent_gate")
      val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_consent"), Dispatchers.IO)
      fileRepo.ensureProjectInitialized(projectAlpha.id)

      val server = MockWebServer()
      val mcpExecutions = AtomicInteger(0)
      server.dispatcher =
        createMcpJsonRpcDispatcher(
          toolCallCounter = mcpExecutions,
          serverName = "ConsentTestMCP",
          toolName = "mcp_ping",
        )
      server.start()

      try {
        val repo =
          ConnectorRepository(
            connectorsDir = tempFolder.newFolder("connectors_consent"),
            keyVault = vault,
            mcpClient = McpClient(OkHttpClient(), Dispatchers.IO),
            ioDispatcher = Dispatchers.IO,
          )
        repo.hydrateInitialState()
        val mcpUrl = server.url("/mcp").toString()
        val customMcp =
          repo.installCustomMcpServer(
            name = "Consent MCP",
            description = "Tests mandatory consent gate",
            transport = McpTransport.SSE_HTTP,
            url = mcpUrl,
            command = null,
            args = emptyList(),
            envVars = emptyMap(),
            discoveredTools =
              repo.discoverMcpToolsPreview(
                transport = McpTransport.SSE_HTTP,
                url = mcpUrl,
                command = null,
                args = emptyList(),
                envVars = emptyMap(),
              ).getOrThrow().tools,
          ).getOrThrow()

        val registry =
          AgentToolRegistry(
            plugins = ConnectorToolPlugins.createAll(repo),
            connectorRepository = repo,
          )
        val permissionGate = PermissionGateManager(repo)
        val toolExecutor =
          FileToolExecutor(
            fileRepository = fileRepo,
            toolRegistry = registry,
          )

        val llmTurn = AtomicInteger(0)
        val observedToolResults = mutableListOf<String>()
        val scriptedLlm =
          object : AgentLlmClient {
            override suspend fun isConfigured(): Boolean = true

            override suspend fun testConnection(): Result<String> = Result.success("OK")

            override suspend fun planNextTurn(
              project: ProjectContext,
              conversation: List<AgentMessage>,
              workspaceFiles: List<String>,
              mode: AgentMode,
              effort: AgentEffort,
              onTokenDelta: (String) -> Unit,
            ): Result<LlmTurnResponse> {
              conversation
                .flatMap { it.toolResults }
                .map { it.jsonPayload }
                .forEach { if (it !in observedToolResults) observedToolResults.add(it) }
              val turn = llmTurn.incrementAndGet()
              // Turn 1: call mcp_ping (will be DENIED)
              // Turn 2: call mcp_ping (will be ALLOWED ONCE)
              // Turn 3: call mcp_ping (must prompt again -> ALLOW SESSION)
              // Turn 4: call mcp_ping (must execute immediately without prompting!)
              return Result.success(
                if (turn <= 4) {
                  LlmTurnResponse(
                    assistantMessage = "Calling external MCP tool turn $turn",
                    toolCalls =
                      listOf(
                        AgentToolCall.Extension(
                          id = "tc-mcp-$turn",
                          toolName = "mcp_ping",
                          argumentsJson = """{"query":"step-$turn"}""",
                          riskLevel = ToolRiskLevel.READ_ONLY,
                          approvalStatus = ApprovalStatus.PENDING_APPROVAL,
                          connectorId = customMcp.id,
                          connectorName = customMcp.name,
                          connectorType = ConnectorType.MCP_SERVER,
                          connectorPermissions = emptyList(),
                        )
                      ),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                } else {
                  LlmTurnResponse(
                    assistantMessage = "All external calls resolved.",
                    toolCalls = emptyList(),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                }
              )
            }
          }

        val orchestrator =
          AgentOrchestrator(
            fileRepository = fileRepo,
            toolExecutor = toolExecutor,
            stepDelayMs = 0L,
            dispatcher = Dispatchers.IO,
            llmClient = scriptedLlm,
            permissionGateManager = permissionGate,
            connectorRepository = repo,
          )
        // Enable BOTH global AUTO_ALLOW and session auto-allow — external connectors MUST STILL PROMPT!
        orchestrator.setAlwaysAllowGlobal(true)
        orchestrator.setAutoAllowSession(true)

        orchestrator.startTask(projectAlpha, "Run external mcp_ping 4 times")

        // 1. Prompt #1 -> DENY
        val await1 =
          withTimeout(5000) {
            orchestrator.loopState.first {
              it is AgentLoopState.AwaitingConnectorApproval && it.toolCall.id == "tc-mcp-1"
            } as AgentLoopState.AwaitingConnectorApproval
          }
        orchestrator.submitConnectorApproval(
          await1.request.requestId,
          await1.toolCall.id,
          ConnectorApprovalScope.DENY,
        )

        // 2. Prompt #2 -> ONCE (still must prompt!)
        val await2 =
          withTimeout(5000) {
            orchestrator.loopState.first {
              it is AgentLoopState.AwaitingConnectorApproval && it.toolCall.id == "tc-mcp-2"
            } as AgentLoopState.AwaitingConnectorApproval
          }
        // Verify Turn 1 sent structured denial JSON and didn't execute on MCP server
        assertEquals(0, mcpExecutions.get())
        assertTrue(observedToolResults.any { it.contains("denied_by_user") })
        orchestrator.submitConnectorApproval(
          await2.request.requestId,
          await2.toolCall.id,
          ConnectorApprovalScope.ONCE,
        )

        // 3. Prompt #3 -> SESSION (proves ONCE did not grant future calls!)
        val await3 =
          withTimeout(5000) {
            orchestrator.loopState.first {
              it is AgentLoopState.AwaitingConnectorApproval && it.toolCall.id == "tc-mcp-3"
            } as AgentLoopState.AwaitingConnectorApproval
          }
        orchestrator.submitConnectorApproval(
          await3.request.requestId,
          await3.toolCall.id,
          ConnectorApprovalScope.SESSION,
        )

        // 4. Turn 4 auto-executes via SESSION approval and finishes without prompting again
        val completed =
          withTimeout(5000) {
            orchestrator.loopState.first { it is AgentLoopState.Completed } as AgentLoopState.Completed
          }
        assertTrue(completed.summary.contains("All external calls resolved"))
        // Denied once + executed 3 times (turns 2, 3, 4)
        assertEquals(3, mcpExecutions.get())

        // Resetting session clears session-level connector approval
        orchestrator.resetSessionAutoAllow()
        val sessionIdAfterReset = "session-check-new"
        assertTrue(
          permissionGate.requiresConsent(
            connectorId = customMcp.id,
            connectorType = ConnectorType.MCP_SERVER,
            sessionId = sessionIdAfterReset,
            workspaceId = projectAlpha.id,
          )
        )
        // Enabling workspace trust allows skipping prompt in projectAlpha only
        permissionGate.setWorkspaceTrusted(projectAlpha.id, customMcp.id, true)
        assertFalse(
          permissionGate.requiresConsent(
            connectorId = customMcp.id,
            connectorType = ConnectorType.MCP_SERVER,
            sessionId = sessionIdAfterReset,
            workspaceId = projectAlpha.id,
          )
        )
        assertTrue(
          permissionGate.requiresConsent(
            connectorId = customMcp.id,
            connectorType = ConnectorType.MCP_SERVER,
            sessionId = sessionIdAfterReset,
            workspaceId = "other-workspace",
          )
        )
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `connectorsScreen renders Browse Installed filter chips and add custom sheet`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "ui_connectors_screen")
    val repo =
      ConnectorRepository(
        connectorsDir = tempFolder.newFolder("connectors_ui"),
        keyVault = vault,
        mcpClient = McpClient(OkHttpClient(), dispatcher),
        ioDispatcher = dispatcher,
      )
    repo.hydrateInitialState()
    repo.installConnector("karpathy-surgical-coding").getOrThrow()

    val events = mutableListOf<MainUiEvent>()
    val state =
      MainUiState(
        activeProject = projectAlpha,
        projects = listOf(projectAlpha),
        connectors = repo.connectors.value,
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        ConnectorsScreen(
          uiState = state,
          isKeyActionLocked = false,
          onRequestBiometricUnlock = { it() },
          onEvent = { events.add(it) },
        )
      }
    }

    composeRule.onNodeWithTag("settings_connectors_pane").assertIsDisplayed()
    composeRule.onNodeWithTag("connectors_tab_browse").assertIsDisplayed()
    composeRule.onNodeWithTag("connectors_tab_installed").assertIsDisplayed()
    composeRule.onNodeWithTag("add_custom_connector_button").assertIsDisplayed()

    // Filter to MCP Servers and verify GitHub MCP is shown in Browse
    composeRule.onNodeWithTag("connectors_filter_mcp_servers").performClick()
    composeRule.onNodeWithText("GitHub MCP").assertIsDisplayed()

    // Search for blender and verify it filters down
    composeRule.onNodeWithTag("connectors_search_input").performTextInput("blender")
    composeRule.onNodeWithText("Blender MCP").assertIsDisplayed()

    // Switch to Installed tab and verify installed skill appears
    composeRule.onNodeWithTag("connectors_tab_installed").performClick()
    composeRule.onNodeWithTag("connectors_filter_all").performClick()
    // Reset search text not cleared, verify clear button clears search
    composeRule.onNodeWithTag("clear_connector_search").performClick()
    composeRule.onNodeWithTag("connector_installed_card_karpathy-surgical-coding").assertIsDisplayed()

    // Tap + Add Custom emits event
    composeRule.onNodeWithTag("add_custom_connector_button").performClick()
    assertTrue(events.any { it is MainUiEvent.SetAddCustomConnectorOpen && it.open })
  }

  @Test
  fun `agentWorkspacePane renders inline connector permission card and quick setup card`() {
    val permissionDecision = mutableListOf<Triple<String, String, ConnectorApprovalScope>>()
    val installedIds = mutableListOf<String>()
    val req =
      ConnectorApprovalRequest(
        requestId = "req-1",
        toolCallId = "tc-1",
        connectorId = "supabase-mcp",
        connectorName = "Supabase MCP",
        connectorType = ConnectorType.MCP_SERVER,
        toolName = "supabase_execute_sql",
        targetSummary = "supabase_execute_sql",
        argumentsJson = """{"query":"SELECT 1"}""",
        declaredPermissions =
          listOf(
            ConnectorPermission(
              permissionId = "sb_sql",
              label = "Execute Supabase SQL queries",
              riskLevel = RiskLevel.WRITE,
            )
          ),
      )
    val quickPrompt =
      QuickSetupConnectorPrompt(
        connectorId = "github-mcp",
        name = "GitHub MCP",
        type = ConnectorType.MCP_SERVER,
        description = "GitHub MCP is not installed yet.",
        status = ConnectionStatus.NOT_INSTALLED,
      )
    val messages =
      listOf(
        AgentMessage(
          id = "msg-consent",
          isAgent = true,
          timestamp = "CONNECTOR_CONSENT",
          body = "Supabase MCP requests permission.",
          toolCalls =
            listOf(
              AgentToolCall.Extension(
                id = "tc-1",
                toolName = "supabase_execute_sql",
                argumentsJson = """{"query":"SELECT 1"}""",
                riskLevel = ToolRiskLevel.MUTATING,
                approvalStatus = ApprovalStatus.PENDING_APPROVAL,
                connectorId = "supabase-mcp",
                connectorName = "Supabase MCP",
                connectorType = ConnectorType.MCP_SERVER,
              )
            ),
          connectorApprovalRequest = req,
        ),
        AgentMessage(
          id = "msg-quick",
          isAgent = true,
          timestamp = "TOOL",
          body = "Looking up GitHub MCP",
          quickSetupPrompt = quickPrompt,
        ),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        AgentWorkspacePane(
          loopState =
            AgentLoopState.AwaitingConnectorApproval(
              request = req,
              toolCall = messages.first().toolCalls.first(),
            ),
          isAgentRunning = true,
          messages = messages,
          pendingApprovalCount = 0,
          llmConfig = LlmConfig(),
          isActiveLlmConfigured = true,
          onSubmitPrompt = { _, _ -> },
          onAbortAgent = {},
          onClearChat = {},
          onOpenKeysVault = {},
          onInspectToolCall = {},
          onSubmitConnectorApproval = { rId, tcId, scope ->
            permissionDecision.add(Triple(rId, tcId, scope))
          },
          onQuickSetupInstallConnector = { installedIds.add(it) },
        )
      }
    }

    composeRule.onNodeWithTag("connector_permission_card_supabase-mcp").assertIsDisplayed()
    composeRule.onNodeWithTag("connector_allow_once_req-1").performScrollTo().performClick()
    composeRule.onNodeWithTag("connector_allow_session_req-1").performScrollTo().performClick()
    composeRule.onNodeWithTag("connector_deny_req-1").performScrollTo().performClick()
    assertEquals(
      listOf(
        Triple("req-1", "tc-1", ConnectorApprovalScope.ONCE),
        Triple("req-1", "tc-1", ConnectorApprovalScope.SESSION),
        Triple("req-1", "tc-1", ConnectorApprovalScope.DENY),
      ),
      permissionDecision,
    )

    composeRule.onNodeWithTag("quick_setup_connector_card_github-mcp").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("quick_setup_install_github-mcp").performScrollTo().performClick()
    assertEquals(listOf("github-mcp"), installedIds)
  }
}
