package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class StreamingAndConnectionTest {
  @get:Rule val tempFolder = TemporaryFolder()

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
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("stream_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  private suspend fun configurePinnedOpenAiWithBackupKey(vault: SecureKeyVault) {
    vault.storeKey(SecureKeyVault.ALIAS_OPENAI, "sk-test-primary".toCharArray())
    vault.addProviderApiKey("openai", "Backup", "sk-test-backup".toCharArray()).getOrThrow()
    vault
      .setChatModelSelection(
        ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o-mini")
      )
      .getOrThrow()
  }

  @Test
  fun `buildNormalizedTurns filters banners converts observations merges adjacent roles and enforces leading user`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "normalize_turns", dispatcher)
      vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-test-key-1234".toCharArray())
      vault
        .updateLlmConfig(
          LlmConfig(
            activeProvider = LlmProviderType.ANTHROPIC,
            modelId = "claude-sonnet-4-20250514",
          )
        )
        .getOrThrow()

      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_norm"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)

      val server = MockWebServer()
      server.start()
      try {
        val sseBody =
          """
          event: content_block_delta
          data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"All normalized."}}

          data: [DONE]

          """.trimIndent()
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(sseBody)
        )

        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/").toString(),
          )

        val readCall =
          AgentToolCall.ReadFile(
            id = "tc-1",
            path = "README.md",
            approvalStatus = ApprovalStatus.AUTO_PERMITTED,
          )
        val conversation =
          listOf(
            AgentMessage(id = "welcome-proj-api", isAgent = true, timestamp = "READY", body = "Welcome"),
            AgentMessage(id = "llm_stream-1", isAgent = true, timestamp = "LLM", body = "Orphan leading assistant"),
            AgentMessage(id = "err-1", isAgent = true, timestamp = "ERR", body = "Ignore error banner"),
            AgentMessage(id = "err_key-1", isAgent = true, timestamp = "SETUP", body = "Missing key banner"),
            AgentMessage(id = "plan_msg-1", isAgent = true, timestamp = "PLAN", body = "Approved plan"),
            AgentMessage(id = "abort-2", isAgent = true, timestamp = "STOP", body = "Ignore abort banner"),
            AgentMessage(id = "u-1", isAgent = false, timestamp = "10:00", body = "Audit repo"),
            AgentMessage(id = "m-1", isAgent = true, timestamp = "ANTHROPIC", body = "Checking files\n[Stream interrupted]"),
            AgentMessage(
              id = "tool-1",
              isAgent = true,
              timestamp = "TOOL",
              body = "Read README.md",
              toolCalls = listOf(readCall),
              toolResults =
                listOf(
                  ToolExecutionResult(
                    toolCallId = "tc-1",
                    toolName = "read_file",
                    success = true,
                    jsonPayload = """{"content":"ok"}""",
                    summary = "Read README.md",
                  )
                ),
            ),
            AgentMessage(id = "u-2", isAgent = false, timestamp = "10:01", body = "Proceed"),
          )

        val normalized = client.buildNormalizedTurns(conversation)
        assertTrue(normalized.isNotEmpty())
        assertFalse("First turn must always be user", normalized.first().isModel)
        // Expected sequence: u-1 (user) -> m-1 (model) -> merged(tool-1 observation + u-2) (user)
        assertEquals(3, normalized.size)
        assertFalse(normalized[0].isModel)
        assertTrue(normalized[1].isModel)
        assertEquals("Checking files", normalized[1].text)
        assertFalse(normalized[2].isModel)
        assertTrue(normalized[2].text.contains("[Tool Observations]"))
        assertTrue(normalized[2].text.contains("Proceed"))
        assertFalse(normalized.any { it.text.contains("Welcome") || it.text.contains("Ignore") || it.text.contains("Approved plan") || it.text.contains("Missing key") })

        val result =
          client.planNextTurn(sampleProject, conversation, listOf("README.md")).getOrThrow()
        assertEquals("All normalized.", result.assistantMessage)

        val recorded = server.takeRequest()
        val bodyJson = JSONObject(recorded.body.readUtf8())
        val messages = bodyJson.getJSONArray("messages")
        assertEquals(3, messages.length())
        assertEquals("user", messages.getJSONObject(0).getString("role"))
        assertEquals("assistant", messages.getJSONObject(1).getString("role"))
        assertEquals("user", messages.getJSONObject(2).getString("role"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `testConnection verifies Gemini Anthropic OpenAI keys and reports HTTP errors`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "test_conn", dispatcher)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_conn"), dispatcher)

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

      // Missing key returns failure immediately without HTTP traffic
      val missingRes = client.testConnection()
      assertTrue(missingRes.isFailure)
      assertTrue(missingRes.exceptionOrNull()?.message?.contains("No BYOK key bound") == true)

      // Gemini HTTP 200
      vault.storeKey(SecureKeyVault.ALIAS_GEMINI, "AIzaTestKey123456".toCharArray())
      vault.updateLlmConfig(LlmConfig(LlmProviderType.GEMINI, "gemini-2.5-flash")).getOrThrow()
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"candidates":[]}"""))
      val geminiOk = client.testConnection().getOrThrow()
      assertTrue(geminiOk.contains("Verified Google Gemini (gemini-2.5-flash)"))

      // Anthropic HTTP 401
      vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-bad-key".toCharArray())
      vault
        .updateLlmConfig(LlmConfig(LlmProviderType.ANTHROPIC, "claude-sonnet-4-20250514"))
        .getOrThrow()
      server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid x-api-key"}"""))
      val anthropicFail = client.testConnection()
      assertTrue(anthropicFail.isFailure)
      assertTrue(anthropicFail.exceptionOrNull()?.message?.contains("HTTP 401") == true)

      // OpenAI HTTP 200
      vault.storeKey(SecureKeyVault.ALIAS_OPENAI, "sk-openai-valid-key".toCharArray())
      vault
        .updateLlmConfig(LlmConfig(LlmProviderType.OPENAI_COMPATIBLE, "gpt-4o-mini"))
        .getOrThrow()
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[]}"""))
      val openAiOk = client.testConnection().getOrThrow()
      assertTrue(openAiOk.contains("Verified OpenAI / Custom (gpt-4o-mini)"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `orchestrator gates missing BYOK key cleanly without mutating files`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "missing_key_gate", dispatcher)
    vault
      .setChatModelSelection(ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o-mini"))
      .getOrThrow()
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_gate"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    val beforeFiles = repo.listDir(sampleProject.id, ".", 5).getOrThrow().map { it.path }

    val llmClient =
      LiveAgentLlmClient(
        keyVault = vault,
        fileRepository = repo,
        okHttpClient = OkHttpClient(),
        ioDispatcher = dispatcher,
      )
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = FileToolExecutor(repo),
        stepDelayMs = 0L,
        dispatcher = dispatcher,
        llmClient = llmClient,
      )

    orchestrator.startTask(sampleProject, "Harden JWT auth")

    val errState =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Error } as AgentLoopState.Error
      }
    assertTrue(errState.message.contains("BYOK API key required"))
    val lastMsg = orchestrator.messages.value.last()
    assertEquals("SETUP", lastMsg.timestamp)
    assertTrue(lastMsg.body.contains("Keys tab"))

    val afterFiles = repo.listDir(sampleProject.id, ".", 5).getOrThrow().map { it.path }
    assertEquals(beforeFiles, afterFiles)
  }

  @Test
  fun `orchestrator streams live SSE tokens then finalizes message and cancels cleanly on abort`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "stream_and_abort", Dispatchers.IO)
      vault.storeKey(SecureKeyVault.ALIAS_OPENAI, "sk-test-stream-key".toCharArray())
      vault
        .updateLlmConfig(LlmConfig(LlmProviderType.OPENAI_COMPATIBLE, "gpt-4o-mini"))
        .getOrThrow()

      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_stream"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)

      val server = MockWebServer()
      server.start()
      try {
        // 1. Streaming completion response with throttled SSE chunks so STREAMING bubble is observed
        val sseChunks =
          buildString {
            append("""data: {"choices":[{"delta":{"content":"First token "}}]}""" + "\n\n")
            append("""data: {"choices":[{"delta":{"content":"and second token."}}]}""" + "\n\n")
            append("data: [DONE]\n\n")
          }
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(sseChunks)
        )

        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = Dispatchers.IO,
            baseUrlOverride = server.url("/v1").toString(),
          )
        val orchestrator =
          AgentOrchestrator(
            fileRepository = repo,
            toolExecutor = FileToolExecutor(repo),
            stepDelayMs = 0L,
            dispatcher = Dispatchers.Default,
            llmClient = client,
          )

        val seenStreaming = java.util.concurrent.atomic.AtomicBoolean(false)
        val collectorJob =
          kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined).launch {
            orchestrator.messages.collect { msgs ->
              if (msgs.any { it.timestamp == "STREAMING" && it.body.isNotEmpty() }) {
                seenStreaming.set(true)
              }
            }
          }

        try {
          orchestrator.startTask(sampleProject, "Summarize gateway")

          val terminal =
            withTimeout(3000) {
              orchestrator.loopState.first {
                it is AgentLoopState.Completed || it is AgentLoopState.Error
              }
            }
          assertTrue(
            "Expected Completed but got $terminal; messages=${orchestrator.messages.value}",
            terminal is AgentLoopState.Completed,
          )
          val completed = terminal as AgentLoopState.Completed
          assertTrue("Expected live STREAMING message before completion", seenStreaming.get())
          assertEquals("First token and second token.", completed.summary)
          val finalizedMsg = orchestrator.messages.value.last()
          assertEquals("LLM", finalizedMsg.timestamp)
          assertEquals("First token and second token.", finalizedMsg.body)
          // Consume Part 1 recorded request
          server.takeRequest(2, TimeUnit.SECONDS)

          // 2. Abort mid-HTTP-call cancels in-flight OkHttp request immediately
          server.enqueue(
            MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
          )

          orchestrator.startTask(sampleProject, "Long running generation")
          val inFlightRequest = server.takeRequest(3, TimeUnit.SECONDS)
          assertTrue(inFlightRequest != null)
          orchestrator.abort()

          val aborted =
            withTimeout(2000) {
              orchestrator.loopState.first { it is AgentLoopState.Aborted }
            }
          assertTrue(aborted is AgentLoopState.Aborted)
          assertTrue(
            orchestrator.messages.value.any {
              it.timestamp == "STOP" && it.body.contains("cancelled", ignoreCase = true)
            }
          )
        } finally {
          collectorJob.cancel()
        }
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `live client falls back after first-event deadline without losing the text stream`() = runBlocking {
          val app = ApplicationProvider.getApplicationContext<Application>()
          val vault = createIsolatedVault(app, "ttft_fallback", Dispatchers.IO)
          configurePinnedOpenAiWithBackupKey(vault)
          val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_ttft_fallback"), Dispatchers.IO)
          repo.ensureProjectInitialized(sampleProject.id)
          val server = MockWebServer()
          server.start()
          try {
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.enqueue(
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(
                  """data: {"choices":[{"delta":{"content":"Recovered"}}]}""" +
                    "\n\ndata: [DONE]\n\n"
                )
            )
            val client =
              LiveAgentLlmClient(
                keyVault = vault,
                fileRepository = repo,
                okHttpClient = OkHttpClient(),
                ioDispatcher = Dispatchers.IO,
                baseUrlOverride = server.url("/v1").toString(),
                firstTokenTimeoutMs = 100L,
              )
            val streamed = StringBuilder()
            val response =
              client.planNextTurn(
                project = sampleProject,
                conversation = listOf(AgentMessage("u", false, "NOW", "Summarize gateway")),
                workspaceFiles = emptyList(),
                onTokenDelta = streamed::append,
              ).getOrThrow()

            assertEquals("Recovered", response.assistantMessage)
            assertEquals("Recovered", streamed.toString())
            assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
            assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
          } finally {
            server.shutdown()
          }
  }

  @Test
  fun `orchestrator continues one interrupted text stream on a healthy key`() = runBlocking {
          val app = ApplicationProvider.getApplicationContext<Application>()
          val vault = createIsolatedVault(app, "stream_continue", Dispatchers.IO)
          configurePinnedOpenAiWithBackupKey(vault)
          val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_stream_continue"), Dispatchers.IO)
          repo.ensureProjectInitialized(sampleProject.id)
          val server = MockWebServer()
          server.start()
          try {
            server.enqueue(
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody("""data: {"choices":[{"delta":{"content":"Partial "}}]}""" + "\n\n")
            )
            server.enqueue(
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(
                  """data: {"choices":[{"delta":{"content":"continued."}}]}""" +
                    "\n\ndata: [DONE]\n\n"
                )
            )
            val client =
              LiveAgentLlmClient(
                keyVault = vault,
                fileRepository = repo,
                okHttpClient = OkHttpClient(),
                ioDispatcher = Dispatchers.IO,
                baseUrlOverride = server.url("/v1").toString(),
                firstTokenTimeoutMs = 1_000L,
              )
            val orchestrator =
              AgentOrchestrator(
                fileRepository = repo,
                toolExecutor = FileToolExecutor(repo),
                stepDelayMs = 0L,
                dispatcher = Dispatchers.IO,
                llmClient = client,
              )

            orchestrator.startTask(sampleProject, "Summarize gateway")
            val terminal =
              withTimeout(5_000L) {
                orchestrator.loopState.first {
                  it is AgentLoopState.Completed || it is AgentLoopState.Error
                }
              }

            assertTrue("Expected recovery, got $terminal", terminal is AgentLoopState.Completed)
            assertEquals("Partial continued.", orchestrator.messages.value.last().body)
            assertEquals("LLM", orchestrator.messages.value.last().timestamp)
            assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
            assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
            assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
          } finally {
            server.shutdown()
          }
  }

  @Test
  fun `orchestrator does not retry an interrupted tool call`() = runBlocking {
          val app = ApplicationProvider.getApplicationContext<Application>()
          val vault = createIsolatedVault(app, "tool_stream_interrupt", Dispatchers.IO)
          configurePinnedOpenAiWithBackupKey(vault)
          val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_tool_stream_interrupt"), Dispatchers.IO)
          repo.ensureProjectInitialized(sampleProject.id)
          val server = MockWebServer()
          server.start()
          try {
            server.enqueue(
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(
                  """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"read_file","arguments":"{\"path\":"}}]}}]}""" +
                    "\n\n"
                )
            )
            server.enqueue(
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody("""data: {"choices":[{"delta":{"content":"must not run"}}]}""" + "\n\ndata: [DONE]\n\n")
            )
            val client =
              LiveAgentLlmClient(
                keyVault = vault,
                fileRepository = repo,
                okHttpClient = OkHttpClient(),
                ioDispatcher = Dispatchers.IO,
                baseUrlOverride = server.url("/v1").toString(),
                firstTokenTimeoutMs = 1_000L,
              )
            val orchestrator =
              AgentOrchestrator(
                fileRepository = repo,
                toolExecutor = FileToolExecutor(repo),
                stepDelayMs = 0L,
                dispatcher = Dispatchers.IO,
                llmClient = client,
              )

            orchestrator.startTask(sampleProject, "Implement the requested change")
            val terminal =
              withTimeout(5_000L) {
                orchestrator.loopState.first {
                  it is AgentLoopState.Completed || it is AgentLoopState.Error
                }
              }

            assertTrue("Expected safe finalization, got $terminal", terminal is AgentLoopState.Completed)
            assertEquals("PARTIAL_TOOL", orchestrator.messages.value.last().timestamp)
            assertTrue(orchestrator.messages.value.last().body.isBlank())
            assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
            assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
          } finally {
            server.shutdown()
          }
  }

  @Test
  fun `sandboxTerminalClient sends valid JSONObject exec payload and clears endpoint on disconnect`() =
    runBlocking {
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_wss"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)
      val server = MockWebServer()
      server.start()

      val receivedPayloads = mutableListOf<JSONObject>()
      server.enqueue(
        MockResponse().withWebSocketUpgrade(
          object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
              val json = JSONObject(text)
              receivedPayloads.add(json)
              if (json.optString("type") == "exec") {
                webSocket.send(
                  JSONObject().put("type", "stdout").put("chunk", "line1\nline2").toString()
                )
                webSocket.send(
                  JSONObject().put("type", "stderr").put("chunk", "warn-msg").toString()
                )
                webSocket.send(
                  JSONObject().put("type", "exit").put("exit_code", 0).toString()
                )
              }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
              webSocket.close(code, reason)
            }
          }
        )
      )

      val client = SandboxTerminalClient(repo, dispatcher = Dispatchers.IO)
      try {
        val wsUrl = "ws://127.0.0.1:${server.port}/sandbox"
        client.connectRemote(wsUrl, "tok-secret-1", sampleProject.id).getOrThrow()

        withTimeout(4000) {
          client.observeConnectionState().first { it == SandboxConnectionState.CONNECTED }
        }
        assertEquals(wsUrl, client.currentEndpointUrl())

        val cmd = "printf \"a\\nb\" && ls"
        val res = client.executeCommand(sampleProject.id, cmd, "/workspace/edge-gateway-ts").getOrThrow()
        assertEquals(0, res.exitCode)
        assertEquals(SandboxConnectionState.CONNECTED, res.sandboxMode)
        assertTrue(res.stdout.contains("line1"))
        assertTrue(res.stderr.contains("warn-msg"))
        assertEquals(1, receivedPayloads.size)
        assertEquals(cmd, receivedPayloads.first().getString("cmd"))

        client.disconnect()
        assertNull(client.currentEndpointUrl())
      } finally {
        client.close()
        runCatching { server.shutdown() }
      }
    }

  @Test
  fun `mainViewModel tests LLM connection against MockWebServer and tracks isActiveLlmConfigured`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val db = ShellPilotDatabase.createInMemory(app)
      val server = MockWebServer()
      server.start()
      try {
        val vault = createIsolatedVault(app, "vm_llm_test", Dispatchers.IO)
        val fileRepo =
          LocalWorkspaceFileRepository(tempFolder.newFolder("ws_vm_stream"), Dispatchers.IO)
        val gitClient =
          GitHubRepositoryClient(
            keyVault = vault,
            fileRepository = fileRepo,
            workspaceDao = db.workspaceDao(),
          )
        val gitAuth = GitHubAuthManager(vault, gitClient)
        val sandbox = SandboxTerminalClient(fileRepo, Dispatchers.IO)
        val market = MarketStreamEngine()
        val llmClient =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = fileRepo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = Dispatchers.IO,
            baseUrlOverride = server.url("/").toString(),
          )
        val workspaceRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo)
        val prefsRepo = UserPreferencesRepository.create(app)
        val orchestrator =
          AgentOrchestrator(
            fileRepository = fileRepo,
            toolExecutor = FileToolExecutor(fileRepo, sandbox, market, gitClient),
            initialMessages = workspaceRepo.getInitialMessages(),
            stepDelayMs = 0L,
            llmClient = llmClient,
            sandboxTransport = sandbox,
          )

        val vm =
          MainViewModel(
            application = app,
            keyVaultRepository = vault,
            sandboxTransport = sandbox,
            marketStreamSource = market,
            fileRepository = fileRepo,
            orchestrator = orchestrator,
            gitHubAuthPort = gitAuth,
            gitSyncPort = gitClient,
            workspaceRepository = workspaceRepo,
            userPreferencesRepository = prefsRepo,
            llmClient = llmClient,
          )

        waitUntil { vm.uiState.value.keySlots.isNotEmpty() }
        // Unified Auto includes keyless providers, so Auto is ready out-of-the-box without a BYOK key.
        assertTrue(vm.uiState.value.isActiveLlmConfigured)

        // When pinned to a keyed provider model, isActiveLlmConfigured tracks key storage/revocation.
        vm.onEvent(
          MainUiEvent.SelectChatModel(
            ChatModelSelection.SpecificModel("google", "Google Gemini", "gemini-2.5-flash")
          )
        )
        waitUntil { !vm.uiState.value.isActiveLlmConfigured }

        vm.onEvent(MainUiEvent.StoreByokKey(SecureKeyVault.ALIAS_GEMINI, "AIzaValidTestKey9876"))
        waitUntil { vm.uiState.value.isActiveLlmConfigured }
        assertTrue(vm.uiState.value.isActiveLlmConfigured)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"candidates":[]}"""))
        vm.onEvent(MainUiEvent.TestLlmConnection)

        waitUntil {
          !vm.uiState.value.isTestingLlmConnection &&
            vm.uiState.value.vaultStatusMessage?.contains("Verified Google Gemini") == true
        }
        assertTrue(vm.uiState.value.vaultStatusMessage?.contains("HTTP 200") == true)

        vm.onEvent(MainUiEvent.RevokeByokKey(SecureKeyVault.ALIAS_GEMINI))
        waitUntil {
          vm.uiState.value.keySlots.firstOrNull { it.alias == SecureKeyVault.ALIAS_GEMINI }?.isConfigured == false &&
            vm.uiState.value.chatModelSelection == ChatModelSelection.GlobalAuto
        }
        assertTrue(vm.uiState.value.isActiveLlmConfigured)

        vm.onEvent(
          MainUiEvent.SelectChatModel(
            ChatModelSelection.SpecificModel("google", "Google Gemini", "gemini-2.5-flash")
          )
        )
        waitUntil { !vm.uiState.value.isActiveLlmConfigured }
        assertFalse(vm.uiState.value.isActiveLlmConfigured)
      } finally {
        server.shutdown()
        db.close()
      }
    }

  @Test
  fun `orchestrator generates collision-free IDs across stop and restored sessions and cancellation preserves health`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "resume_ids_cancel_health", Dispatchers.IO)
      vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_resume_ids"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)

      val server = MockWebServer()
      server.start()
      try {
        val healthTracker = com.shellpilot.app.data.llm.ProviderHealthTracker()
        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = Dispatchers.IO,
            baseUrlOverride = server.url("/").toString(),
            healthTracker = healthTracker,
          )
        val orchestrator =
          AgentOrchestrator(
            fileRepository = repo,
            toolExecutor = FileToolExecutor(repo),
            stepDelayMs = 0L,
            dispatcher = Dispatchers.Default,
            llmClient = client,
          )

        // Simulate restored chat history containing legacy-style IDs and stopped turn banners
        val restored =
          listOf(
            AgentMessage(id = "user-101", isAgent = false, timestamp = "10:00", body = "First question"),
            AgentMessage(id = "llm_stream-102", isAgent = true, timestamp = "LLM", body = "Partial reply"),
            AgentMessage(id = "abort-103", isAgent = true, timestamp = "STOP", body = "Agent run cancelled by operator."),
          )
        orchestrator.replaceMessages(restored)

        // 1. Mid-request abort must NOT mark Pollinations unhealthy
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        orchestrator.startTask(sampleProject, "Second turn before abort")
        assertTrue(server.takeRequest(3, TimeUnit.SECONDS) != null)
        orchestrator.abort()
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Aborted }
        }

        // 2. Resuming conversation immediately hits Pollinations (not blacklisted) and produces unique IDs
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody("""data: {"choices":[{"delta":{"content":"Resumed cleanly."}}]}""" + "\n\ndata: [DONE]\n\n")
        )
        orchestrator.startTask(sampleProject, "Continue now")
        val completed =
          withTimeout(3000) {
            orchestrator.loopState.first {
              it is AgentLoopState.Completed || it is AgentLoopState.Error
            }
          }
        assertTrue("Expected Completed after resume, got $completed", completed is AgentLoopState.Completed)
        val allIds = orchestrator.messages.value.map { it.id }
        assertEquals("Message IDs must be strictly unique across restored + resumed turns", allIds.size, allIds.toSet().size)
        val resumedReq = server.takeRequest(2, TimeUnit.SECONDS)
        assertTrue(resumedReq != null)
        assertEquals("openai", JSONObject(resumedReq!!.body.readUtf8()).optString("model"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `anthropic compatible gateway sends flexible auth headers streams thinking_delta and respects supportsTools`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "anthropic_gateway_sse", dispatcher)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_ant_gw"), dispatcher)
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

        // 1. Verify header behavior for official Anthropic vs Anthropic-compatible gateways
        val officialReq = okhttp3.Request.Builder().url("https://api.anthropic.com/v1/messages")
        client.applyAnthropicAuthHeaders(officialReq, "https://api.anthropic.com", "sk-ant-123")
        val builtOfficial = officialReq.build()
        assertEquals("sk-ant-123", builtOfficial.header("x-api-key"))
        assertNull(builtOfficial.header("Authorization"))

        val gatewayRawReq = okhttp3.Request.Builder().url("https://openrouter.ai/api/v1/messages")
        client.applyAnthropicAuthHeaders(gatewayRawReq, "https://openrouter.ai/api", "sk-or-123")
        val builtGatewayRaw = gatewayRawReq.build()
        assertEquals("sk-or-123", builtGatewayRaw.header("x-api-key"))
        assertEquals("Bearer sk-or-123", builtGatewayRaw.header("Authorization"))

        val bearerPrefixedReq = okhttp3.Request.Builder().url("https://gateway.example.com/v1/messages")
        client.applyAnthropicAuthHeaders(bearerPrefixedReq, "https://gateway.example.com", "Bearer gw-tok")
        val builtBearer = bearerPrefixedReq.build()
        assertNull(builtBearer.header("x-api-key"))
        assertEquals("Bearer gw-tok", builtBearer.header("Authorization"))

        // 2. Stream Anthropic gateway turn with thinking_delta + input_tokens + supportsTools=false
        val customGw =
          vault.saveCustomProvider(
            providerId = "custom-anthropic-gw",
            displayName = "Custom Anthropic Gateway",
            baseUrl = server.url("/").toString().trimEnd('/'),
            protocol = LlmProviderType.ANTHROPIC,
            defaultModel = "claude-3-7-sonnet",
          ).getOrThrow()

        vault.storeKey(customGw.keystoreAlias, "auth_token:sk-ant-free-tok".toCharArray()).getOrThrow()
        vault.updateProviderFetchedModels(
          "custom-anthropic-gw",
          listOf(
            com.shellpilot.app.domain.model.ProviderModelInfo(
              id = "claude-3-7-sonnet",
              displayName = "Claude 3.7 Sonnet",
              tier = com.shellpilot.app.domain.model.ModelTier.FREE,
              supportsToolCalling = false,
              supportsVision = false,
              isAlwaysFree = true,
            )
          ),
        ).getOrThrow()
        vault.updateProviderEnabledModels("custom-anthropic-gw", listOf("claude-3-7-sonnet")).getOrThrow()
        vault.setChatModelSelection(
          ChatModelSelection.SpecificModel(
            "custom-anthropic-gw",
            "Custom Anthropic Gateway",
            "claude-3-7-sonnet",
          )
        ).getOrThrow()

        val ssePayload =
          """
          event: message_start
          data: {"type":"message_start","message":{"id":"msg_1","usage":{"input_tokens":42}}}

          event: content_block_delta
          data: {"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"Planning steps..."}}

          event: content_block_delta
          data: {"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"Gateway reply."}}

          event: message_delta
          data: {"type":"message_delta","usage":{"output_tokens":15}}

          event: message_stop
          data: {"type":"message_stop"}

          """.trimIndent()
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(ssePayload)
        )

        val events = mutableListOf<com.shellpilot.app.domain.repository.LlmStreamEvent>()
        val result =
          client.planNextTurnStream(
            project = sampleProject,
            conversation = listOf(AgentMessage("u-ant", false, "NOW", "Summarize architecture")),
            workspaceFiles = emptyList(),
            mode = com.shellpilot.app.domain.model.AgentMode.PLAN,
            effort = com.shellpilot.app.domain.model.AgentEffort.MEDIUM,
            routingPreference = com.shellpilot.app.domain.model.RoutingPreference.BALANCED,
            pinnedCandidateKey = null,
            excludedCandidateKeys = emptySet(),
            allowCrossProviderEscalation = false,
            onEvent = { events += it },
          ).getOrThrow()

        assertEquals(LlmProviderType.ANTHROPIC, result.providerUsed)
        assertEquals("Gateway reply.", result.assistantMessage)
        assertTrue(events.any { it is com.shellpilot.app.domain.repository.LlmStreamEvent.ReasoningDelta && it.text == "Planning steps..." })
        assertTrue(events.any { it is com.shellpilot.app.domain.repository.LlmStreamEvent.Usage && it.inputTokens == 42 })
        assertTrue(events.any { it is com.shellpilot.app.domain.repository.LlmStreamEvent.Usage && it.outputTokens == 15 })

        val recorded = server.takeRequest()
        assertEquals("/v1/messages", recorded.path)
        assertNull(recorded.getHeader("x-api-key"))
        assertEquals("Bearer sk-ant-free-tok", recorded.getHeader("Authorization"))
        val reqBody = JSONObject(recorded.body.readUtf8())
        assertEquals("claude-3-7-sonnet", reqBody.getString("model"))
        assertFalse("tools must be omitted when supportsTools=false", reqBody.has("tools"))
      } finally {
        server.shutdown()
      }
    }

  private fun waitUntil(timeoutMs: Long = 4000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < deadline) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }
    assertTrue("Timed out waiting for condition", condition())
  }
}
