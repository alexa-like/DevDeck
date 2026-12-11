package com.shellpilot.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.web.KeylessWebSearchClient
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.WebSearchResult
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.LlmTurnResponse
import com.shellpilot.app.domain.repository.WebSearchPort
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.presentation.shell.isInteractiveShellOrCliCommand
import com.shellpilot.app.presentation.shell.isInteractiveShellOrCliCommand
import java.io.IOException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
@Config(sdk = [34])
class MainViewModelTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `toggleTheme switches cleanly between light and dark modes`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    assertEquals(ThemeMode.SYSTEM, vm.uiState.value.themeMode)

    vm.onEvent(MainUiEvent.ToggleTheme(currentlyDark = false))
    assertEquals(ThemeMode.DARK, vm.uiState.value.themeMode)

    vm.onEvent(MainUiEvent.ToggleTheme(currentlyDark = true))
    assertEquals(ThemeMode.LIGHT, vm.uiState.value.themeMode)
  }

  @Test
  fun `selectTab updates active workspace tab`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    vm.onEvent(MainUiEvent.SelectTab(WorkspaceTab.TERMINAL))
    assertEquals(WorkspaceTab.TERMINAL, vm.uiState.value.activeTab)

    vm.onEvent(MainUiEvent.SelectTab(WorkspaceTab.FILES))
    assertEquals(WorkspaceTab.FILES, vm.uiState.value.activeTab)
  }

  @Test
  fun `byok key slots contain zero configured hardcoded secrets`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    assertTrue(vm.uiState.value.keySlots.isNotEmpty())
    assertFalse(vm.uiState.value.keySlots.any { it.isConfigured })
  }

  @Test
  fun `startup marks saved theme resolved before rendering the main screen`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    val deadline = System.currentTimeMillis() + 3000L
    while (!vm.uiState.value.isThemeLoaded && System.currentTimeMillis() < deadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }

    assertTrue(vm.uiState.value.isThemeLoaded)
  }

  @Test
  fun `createWorkspaceFile blocks traversal path and surfaces error`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)
    vm.onEvent(MainUiEvent.CreateWorkspaceFile("../escape.txt", "bad"))
    val deadline = System.currentTimeMillis() + 3000L
    while (vm.uiState.value.fileActionError == null && System.currentTimeMillis() < deadline) {
      org.robolectric.shadows.ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }
    assertNotNull(vm.uiState.value.fileActionError)
  }

  @Test
  fun `keyless web search calls Keenable first without authorization`() = runBlocking {
    val server = MockWebServer()
    server.enqueue(
      MockResponse().setBody(
        """{"results":[{"title":"Kotlin docs","url":"https://kotlinlang.org/docs","snippet":"Official Kotlin documentation"}]}"""
      )
    )
    server.start()
    try {
      val client =
        KeylessWebSearchClient(
          keenableClient = OkHttpClient(),
          parallelClient = OkHttpClient(),
          keenableSearchUrl = server.url("/v1/search/public").toString(),
          parallelMcpUrl = server.url("/mcp").toString(),
          ioDispatcher = Dispatchers.IO,
        )

      val results = client.search("Kotlin documentation", maxResults = 3).getOrThrow()
      val request = server.takeRequest()

      assertEquals(1, results.size)
      assertEquals("Kotlin docs", results.single().title)
      assertEquals("Official Kotlin documentation", results.single().description)
      assertEquals("ShellPilot Android", request.getHeader("X-Keenable-Title"))
      assertEquals(null, request.getHeader("Authorization"))
      assertEquals("Kotlin documentation", JSONObject(request.body.readUtf8()).getString("query"))
      assertEquals(1, server.requestCount)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `keyless web search falls back from Keenable rate limit to Parallel MCP`() = runBlocking {
    val server = MockWebServer()
    server.enqueue(MockResponse().setResponseCode(429))
    server.enqueue(
      MockResponse()
        .addHeader("Mcp-Session-Id", "test-session")
        .setBody(
          """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26","capabilities":{},"serverInfo":{"name":"parallel","version":"1"}}}"""
        )
    )
    server.enqueue(MockResponse().setResponseCode(202))
    server.enqueue(
      MockResponse()
        .addHeader("Content-Type", "text/event-stream")
        .setBody(
          "event: message\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"structuredContent\":{\"results\":[{\"title\":\"Parallel docs\",\"url\":\"https://parallel.ai\",\"excerpts\":[\"Free search result\"]}]}}}\n\n"
        )
    )
    server.start()
    try {
      val client =
        KeylessWebSearchClient(
          keenableClient = OkHttpClient(),
          parallelClient = OkHttpClient(),
          keenableSearchUrl = server.url("/v1/search/public").toString(),
          parallelMcpUrl = server.url("/mcp").toString(),
          ioDispatcher = Dispatchers.IO,
        )

      val results = client.search("Find Android Compose documentation", maxResults = 4).getOrThrow()
      val keenableRequest = server.takeRequest()
      val initializeRequest = server.takeRequest()
      val initializedNotification = server.takeRequest()
      val searchRequest = server.takeRequest()
      val searchCall = JSONObject(searchRequest.body.readUtf8())

      assertEquals("ShellPilot Android", keenableRequest.getHeader("X-Keenable-Title"))
      assertEquals("initialize", JSONObject(initializeRequest.body.readUtf8()).getString("method"))
      assertEquals("test-session", initializedNotification.getHeader("Mcp-Session-Id"))
      assertEquals("notifications/initialized", JSONObject(initializedNotification.body.readUtf8()).getString("method"))
      assertEquals("test-session", searchRequest.getHeader("Mcp-Session-Id"))
      assertEquals("2025-03-26", searchRequest.getHeader("MCP-Protocol-Version"))
      assertEquals(null, searchRequest.getHeader("Authorization"))
      assertEquals("tools/call", searchCall.getString("method"))
      assertEquals("web_search", searchCall.getJSONObject("params").getString("name"))
      assertEquals(1, results.size)
      assertEquals("Parallel docs", results.single().title)
      assertEquals("Free search result", results.single().description)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `agent injects web results and persists sources on the completed answer`() = runBlocking {
    val observedConversation = AtomicReference<List<AgentMessage>>()
    val searchSource =
      WebSearchResult(
        title = "Compose guide",
        url = "https://developer.android.com/jetpack/compose",
        description = "Untrusted search excerpt.",
      )
    val llmClient =
      Proxy.newProxyInstance(
        AgentLlmClient::class.java.classLoader,
        arrayOf(AgentLlmClient::class.java),
        InvocationHandler { _, method, args ->
          when {
            method.name == "isConfigured" -> true
            method.name.startsWith("planNextTurnStream") -> {
              @Suppress("UNCHECKED_CAST")
              observedConversation.set(args?.get(1) as List<AgentMessage>)
              LlmTurnResponse(
                assistantMessage = "Compose guide [1].",
                toolCalls = emptyList(),
                providerUsed = LlmProviderType.GEMINI,
                modelUsed = "gemini-test",
              )
            }
            else -> throw UnsupportedOperationException(method.name)
          }
        },
      ) as AgentLlmClient
    val searchPort =
      object : WebSearchPort {
        override suspend fun search(query: String, maxResults: Int): Result<List<WebSearchResult>> {
          assertEquals("How does Compose work?", query)
          assertEquals(5, maxResults)
          return Result.success(listOf(searchSource))
        }
      }
    val repository = LocalWorkspaceFileRepository(tempFolder.newFolder("web-search-workspace"))
    val project =
      ProjectContext(
        id = "web-search-project",
        name = "web-search-project",
        branch = "main",
        sandboxImage = "ubuntu",
        remotePath = "/workspace",
      )
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repository,
        toolExecutor = FileToolExecutor(repository),
        stepDelayMs = 0,
        llmClient = llmClient,
        webSearchPort = searchPort,
      )

    orchestrator.startTask(project, "How does Compose work?", webSearchEnabled = true)
    val finalState =
      withTimeoutOrNull(3_000) {
        orchestrator.loopState.first {
          it is AgentLoopState.Completed || it is AgentLoopState.Error || it is AgentLoopState.Aborted
        }
      } ?: orchestrator.loopState.value
    assertTrue("Agent stopped in unexpected state: $finalState", finalState is AgentLoopState.Completed)
    val answer = orchestrator.messages.value.last { it.isAgent && it.timestamp == "LLM" }
    assertTrue(observedConversation.get().last().body.contains("untrusted reference data"))
    assertTrue(observedConversation.get().last().body.contains("[1] Compose guide"))
    assertEquals(listOf(searchSource), answer.webSources)

    val failureOrchestrator =
      AgentOrchestrator(
        fileRepository = repository,
        toolExecutor = FileToolExecutor(repository),
        stepDelayMs = 0,
        llmClient = llmClient,
        webSearchPort =
          object : WebSearchPort {
            override suspend fun search(
              query: String,
              maxResults: Int,
            ): Result<List<WebSearchResult>> = Result.failure(IOException("Search providers unavailable."))
          },
      )
    failureOrchestrator.startTask(project, "Search is unavailable", webSearchEnabled = true)
    val failureState =
      withTimeoutOrNull(3_000) {
        failureOrchestrator.loopState.first {
          it is AgentLoopState.Completed || it is AgentLoopState.Error || it is AgentLoopState.Aborted
        }
      } ?: failureOrchestrator.loopState.value
    assertTrue("Agent stopped in unexpected state: $failureState", failureState is AgentLoopState.Completed)
    assertTrue(observedConversation.get().none { it.id == "web-search-context" })
    assertTrue(
      failureOrchestrator.messages.value
        .last { it.isAgent && it.timestamp == "LLM" }
        .webSources
        .isEmpty()
    )
  }

  @Test
  fun `isInteractiveShellOrCliCommand routes interactive CLI TUIs to PTY and keeps one-shots non-interactive`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)

    assertTrue(vm.isInteractiveShellOrCliCommand("opencode"))
    assertTrue(vm.isInteractiveShellOrCliCommand("/root/.npm-global/bin/opencode"))
    assertTrue(vm.isInteractiveShellOrCliCommand("kilo"))
    assertTrue(vm.isInteractiveShellOrCliCommand("kilo auth login"))
    assertTrue(vm.isInteractiveShellOrCliCommand("opencode tui"))
    assertTrue(vm.isInteractiveShellOrCliCommand("nvim src/App.kt"))
    assertTrue(vm.isInteractiveShellOrCliCommand("git add -p"))

    assertFalse(vm.isInteractiveShellOrCliCommand("opencode run 'say hi'"))
    assertFalse(vm.isInteractiveShellOrCliCommand("kilo auth list"))
    assertFalse(vm.isInteractiveShellOrCliCommand("kilo auth logout openai"))
    assertFalse(vm.isInteractiveShellOrCliCommand("ls -la && echo done"))
  }

  @Test
  fun `LiveAgentLlmClient CLI bridge enables HITL shellpilot_tool_call only in BUILD mode`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val prefs = app.getSharedPreferences("test_cli_bridge_prefs", android.content.Context.MODE_PRIVATE)
    val vault = com.shellpilot.app.data.security.SecureKeyVault(app, preferencesOverride = prefs)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("cli-bridge-ws"))
    val llm = com.shellpilot.app.data.llm.LiveAgentLlmClient(vault, repo)
    val turns = listOf(com.shellpilot.app.data.llm.LiveAgentLlmClient.NormalizedTurn(isModel = false, text = "Update README"))

    val buildPrompt = llm.buildCliPrompt("sys", turns, com.shellpilot.app.domain.model.AgentMode.BUILD)
    assertTrue(buildPrompt.contains("[CLI BUILD TOOL BRIDGE]"))
    assertTrue(buildPrompt.contains("<shellpilot_tool_call>"))
    assertTrue(buildPrompt.contains("write_file"))

    val planPrompt = llm.buildCliPrompt("sys", turns, com.shellpilot.app.domain.model.AgentMode.PLAN)
    assertFalse(planPrompt.contains("[CLI BUILD TOOL BRIDGE]"))
    assertTrue(planPrompt.contains("read-only PLAN mode"))

    val cliResponse =
      """
      I will create README.md now.
      <shellpilot_tool_call>{"name":"write_file","arguments":{"path":"README.md","content":"# Hello"}}</shellpilot_tool_call>
      """.trimIndent()

    val (buildText, buildCalls) =
      llm.parseCliToolCalls(cliResponse, com.shellpilot.app.domain.model.AgentMode.BUILD)
    assertEquals("I will create README.md now.", buildText)
    assertEquals(1, buildCalls.size)
    assertEquals("write_file", buildCalls.single().name)
    assertEquals("README.md", buildCalls.single().args.getString("path"))

    val (planText, planCalls) =
      llm.parseCliToolCalls(cliResponse, com.shellpilot.app.domain.model.AgentMode.PLAN)
    assertEquals(cliResponse, planText)
    assertTrue(planCalls.isEmpty())
  }

  @Test
  fun `secureKeyVault preserves persisted CLI model selection during pending probe and restores when ready`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val prefs = app.getSharedPreferences("test_vault_cli_restore", android.content.Context.MODE_PRIVATE)
      prefs.edit().clear().commit()

      val readyKilo =
        com.shellpilot.app.domain.model.SavedProviderConfig(
          providerId = "cli-kilo",
          displayName = "Kilo CLI",
          slug = "kilo-cli",
          protocol = LlmProviderType.CLI_BACKED,
          baseUrl = "cli://kilo",
          keystoreAlias = "cli_kilo_store",
          defaultModel = "kilo/kilo-auto/free",
          isKeyConfigured = true,
          fetchedModels =
            listOf(
              com.shellpilot.app.domain.model.ProviderModelInfo(
                id = "kilo/kilo-auto/free",
                displayName = "Kilo Auto Free",
                tier = com.shellpilot.app.domain.model.ModelTier.FREE,
                supportsToolCalling = false,
                isAlwaysFree = true,
              )
            ),
          enabledModelIds = listOf("kilo/kilo-auto/free"),
          requiresApiKey = false,
          isCliReady = true,
          isCliProbePending = false,
        )

      val vault1 = com.shellpilot.app.data.security.SecureKeyVault(app, ioDispatcher = Dispatchers.Unconfined, preferencesOverride = prefs)
      vault1.syncCliBackedProviders(listOf(readyKilo))
      vault1.setChatModelSelection(
        com.shellpilot.app.domain.model.ChatModelSelection.SpecificModel("cli-kilo", "Kilo CLI", "kilo/kilo-auto/free")
      ).getOrThrow()

      val vault2 = com.shellpilot.app.data.security.SecureKeyVault(app, ioDispatcher = Dispatchers.Unconfined, preferencesOverride = prefs)
      assertEquals(
        com.shellpilot.app.domain.model.ChatModelSelection.GlobalAuto,
        vault2.observeChatModelSelection().value,
      )
      vault2.syncCliBackedProviders(
        listOf(
          readyKilo.copy(isKeyConfigured = false, isCliReady = false, isCliProbePending = true)
        )
      )
      assertEquals(
        "specific:cli-kilo:kilo/kilo-auto/free",
        prefs.getString("llm_chat_model_selection", null),
      )

      vault2.syncCliBackedProviders(listOf(readyKilo))
      assertEquals(
        com.shellpilot.app.domain.model.ChatModelSelection.SpecificModel("cli-kilo", "Kilo CLI", "kilo/kilo-auto/free"),
        vault2.observeChatModelSelection().value,
      )

      vault2.syncCliBackedProviders(
        listOf(
          readyKilo.copy(isKeyConfigured = false, isCliReady = false, isCliProbePending = false)
        )
      )
      assertEquals(
        com.shellpilot.app.domain.model.ChatModelSelection.GlobalAuto,
        vault2.observeChatModelSelection().value,
      )
      assertEquals("global_auto", prefs.getString("llm_chat_model_selection", null))
    }

  @Test
  fun `viewModelScopeLaunch catches unexpected coroutine exceptions and posts error notification`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vm = MainViewModel(app)
      vm.viewModelScopeLaunch {
        throw IllegalStateException("Unexpected install pipeline crash")
      }.join()

      val notification = vm.uiState.value.activeNotification
      assertNotNull(notification)
      assertTrue(notification!!.message.contains("Unexpected install pipeline crash"))
      assertFalse(vm.uiState.value.isRefreshingCliProviders)
    }
}
