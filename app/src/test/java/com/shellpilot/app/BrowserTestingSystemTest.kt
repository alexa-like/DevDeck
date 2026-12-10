package com.shellpilot.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.data.browser.BrowserPageDriver
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.BrowserToolPlugins
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.repository.KeyVaultRepository
import kotlinx.coroutines.flow.Flow
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
class BrowserTestingSystemTest {
  @get:Rule val tempFolder = TemporaryFolder()

  /**
   * Deterministic self-test driver backed by a live local MockWebServer HTTP endpoint
   * to exercise the full Observe -> Act -> Verify loop without launching an external browser.
   */
  private class LocalServerPageDriver : BrowserPageDriver {
    private val http = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()
    private val urlByTab = mutableMapOf<String, String>()
    private val titleByTab = mutableMapOf<String, String>()
    private val htmlByTab = mutableMapOf<String, String>()
    private var nameValue = ""
    private var clickedCount = 0
    private var scrollY = 0

    override val cdpEndpointHint: String = "localabstract:webview_devtools_remote_test"

    override suspend fun navigate(tabId: String, url: String): Result<Unit> = runCatching {
      val req = Request.Builder().url(url).get().build()
      http.newCall(req).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw IllegalStateException("HTTP ${resp.code}")
        }
        urlByTab[tabId] = url
        titleByTab[tabId] = Regex("<title>(.*?)</title>", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1) ?: url
        htmlByTab[tabId] = body
        scrollY = 0
      }
    }

    override suspend fun evaluateJavascript(tabId: String, script: String): Result<String> = runCatching {
      val url = urlByTab[tabId] ?: BrowserState.NEW_TAB_URL
      val title = titleByTab[tabId] ?: "New Tab"
      when {
        script.contains("window.__shellpilotRefs = {}") -> {
          val elements = JSONArray()
          elements.put(
            JSONObject()
              .put("ref_id", "e1")
              .put("role", "heading")
              .put("label", "ShellPilot Local Demo")
              .put("text", "ShellPilot Local Demo")
              .put("tag", "h1")
          )
          elements.put(
            JSONObject()
              .put("ref_id", "e2")
              .put("role", "textbox")
              .put("label", "Project Name")
              .put("text", "")
              .put("tag", "input")
              .put("value", nameValue)
          )
          elements.put(
            JSONObject()
              .put("ref_id", "e3")
              .put("role", "button")
              .put("label", "Submit Demo ($clickedCount)")
              .put("text", "Submit Demo ($clickedCount)")
              .put("tag", "button")
          )
          val tree =
            "[ref=e1] heading \"ShellPilot Local Demo\"\n" +
              "[ref=e2] textbox \"Project Name\" value=\"$nameValue\"\n" +
              "[ref=e3] button \"Submit Demo ($clickedCount)\""
          JSONObject()
            .put("url", url)
            .put("title", title)
            .put("elements", elements)
            .put("tree", tree)
            .toString()
        }
        script.contains("el.tagName") && script.contains("HTMLInputElement") -> {
          // Simulate browser_type setting input value
          nameValue = "ShellPilot"
          JSONObject().put("ok", true).put("ref", "e2").toString()
        }
        script.contains("MouseEvent('click'") -> {
          clickedCount += 1
          JSONObject().put("ok", true).put("ref", "e3").toString()
        }
        script.contains("window.scrollBy") -> {
          scrollY += 320
          JSONObject().put("ok", true).put("x", 0).put("y", scrollY).toString()
        }
        script.contains("document.title") -> {
          JSONObject().put("ok", true).put("result", title).toString()
        }
        else -> JSONObject().put("ok", true).toString()
      }
    }

    override suspend fun captureScreenshotBase64(tabId: String, fullPage: Boolean): Result<Pair<String, String>> =
      Result.success("ZmFrZS1qcGVnLXNjcmVlbnNob3Q=" to "image/jpeg")

    override suspend fun currentMeta(tabId: String): Pair<String, String> =
      (urlByTab[tabId] ?: BrowserState.NEW_TAB_URL) to (titleByTab[tabId] ?: "New Tab")
  }

  @Test
  fun `self test attaches to browser navigates local server clicks types captures screenshot and verifies clean`() =
    runBlocking {
      val server = MockWebServer()
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """
            <!doctype html>
            <html>
              <head><title>Local App Preview</title></head>
              <body>
                <h1>ShellPilot Local Demo</h1>
                <input aria-label="Project Name" />
                <button>Submit Demo</button>
              </body>
            </html>
            """.trimIndent()
          )
      )
      server.start()
      try {
        val driver = LocalServerPageDriver()
        val controller = BrowserControllerService(customDriver = driver, settleDelayMs = 0L)
        val plugins = BrowserToolPlugins.createAll(controller)
        val riskByName = plugins.associate { it.definition.name to it.definition.riskLevel }
        assertEquals(ToolRiskLevel.MUTATING, riskByName["browser_navigate"])
        assertEquals(ToolRiskLevel.MUTATING, riskByName["browser_click"])
        assertEquals(ToolRiskLevel.MUTATING, riskByName["browser_type"])
        assertEquals(ToolRiskLevel.READ_ONLY, riskByName["browser_observe"])
        assertEquals(ToolRiskLevel.READ_ONLY, riskByName["browser_scroll"])
        assertEquals(ToolRiskLevel.READ_ONLY, riskByName["browser_evaluate"])
        assertEquals(ToolRiskLevel.READ_ONLY, riskByName["browser_assert_clean"])
        val registry = AgentToolRegistry(plugins)

        val navResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-1",
              toolName = "browser_navigate",
              argumentsJson = JSONObject().put("url", server.url("/").toString()).toString(),
              riskLevel = ToolRiskLevel.MUTATING,
              approvalStatus = ApprovalStatus.APPROVED,
            ),
          )
        assertTrue(navResult.success)
        assertEquals("image/jpeg", navResult.imageMimeType)
        assertEquals("ZmFrZS1qcGVnLXNjcmVlbnNob3Q=", navResult.imageBase64)
        assertTrue(navResult.jsonPayload.contains("[ref=e3]"))
        assertTrue(navResult.jsonPayload.contains("Local App Preview"))

        val typeResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-2",
              toolName = "browser_type",
              argumentsJson = JSONObject().put("ref_id", "e2").put("text", "ShellPilot").put("submit", true).toString(),
              riskLevel = ToolRiskLevel.MUTATING,
              approvalStatus = ApprovalStatus.APPROVED,
            ),
          )
        assertTrue(typeResult.success)
        assertTrue(typeResult.jsonPayload.contains("value=\\\"ShellPilot\\\""))

        val clickResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-3",
              toolName = "browser_click",
              argumentsJson = JSONObject().put("ref_id", "[ref=e3]").toString(),
              riskLevel = ToolRiskLevel.MUTATING,
              approvalStatus = ApprovalStatus.APPROVED,
            ),
          )
        assertTrue(clickResult.success)
        assertTrue(clickResult.jsonPayload.contains("Submit Demo (1)"))

        val scrollResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-4",
              toolName = "browser_scroll",
              argumentsJson = JSONObject().put("direction", "down").put("amount", 320).toString(),
              riskLevel = ToolRiskLevel.READ_ONLY,
              approvalStatus = ApprovalStatus.AUTO_PERMITTED,
            ),
          )
        assertTrue(scrollResult.success)

        val evalResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-5",
              toolName = "browser_evaluate",
              argumentsJson = JSONObject().put("js_expression", "document.title").toString(),
              riskLevel = ToolRiskLevel.READ_ONLY,
              approvalStatus = ApprovalStatus.AUTO_PERMITTED,
            ),
          )
        assertTrue(evalResult.success)
        assertTrue(evalResult.jsonPayload.contains("Local App Preview"))

        val cleanResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-6",
              toolName = "browser_assert_clean",
              argumentsJson = "{}",
              riskLevel = ToolRiskLevel.READ_ONLY,
              approvalStatus = ApprovalStatus.AUTO_PERMITTED,
            ),
          )
        assertTrue(cleanResult.success)
        assertTrue(JSONObject(cleanResult.jsonPayload).getBoolean("clean"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `browser assert clean detects console page and 5xx network errors and observe tracks deltas`() =
    runBlocking {
      val controller = BrowserControllerService(customDriver = LocalServerPageDriver(), settleDelayMs = 0L)
      val registry = AgentToolRegistry(BrowserToolPlugins.createAll(controller))

      controller.recordConsoleEvent(level = "error", message = "Uncaught ReferenceError: foo is not defined")
      controller.recordPageError(message = "TypeError: Cannot read properties of null")
      controller.recordNetworkError(url = "http://127.0.0.1:8000/api/items", method = "GET", statusCode = 500, errorMessage = "Internal Server Error")

      val firstObs = controller.observe().getOrThrow()
      assertEquals(1, firstObs.recentConsoleErrors.size)
      assertEquals(1, firstObs.recentPageErrors.size)
      assertEquals(1, firstObs.recentNetworkErrors.size)

      // Subsequent observe with no new errors returns empty recent delta lists
      val secondObs = controller.observe().getOrThrow()
      assertTrue(secondObs.recentConsoleErrors.isEmpty())
      assertTrue(secondObs.recentPageErrors.isEmpty())
      assertTrue(secondObs.recentNetworkErrors.isEmpty())

      // assertClean still tracks cumulative errors in the test flow until cleared
      val assertToolResult =
        registry.execute(
          "proj-1",
          AgentToolCall.Extension(
            id = "tc-clean",
            toolName = "browser_assert_clean",
            argumentsJson = "{}",
            riskLevel = ToolRiskLevel.READ_ONLY,
            approvalStatus = ApprovalStatus.AUTO_PERMITTED,
          ),
        )
      assertFalse(assertToolResult.success)
      val payload = JSONObject(assertToolResult.jsonPayload)
      assertFalse(payload.getBoolean("clean"))
      assertEquals(1, payload.getInt("console_error_count"))
      assertEquals(1, payload.getInt("page_error_count"))
      assertEquals(1, payload.getInt("network_5xx_count"))

      // Unsafe JS evaluation blocked
      val blockedEval = controller.evaluate("document.cookie")
      assertTrue(blockedEval.isFailure)
    }

  @Test
  fun `browser controller ref normalization and js snippet builders generate valid scripts`() {
    assertEquals("e12", BrowserControllerService.normalizeRefId("[ref=e12]"))
    assertEquals("e7", BrowserControllerService.normalizeRefId("ref=e7"))
    assertEquals("e1", BrowserControllerService.normalizeRefId("e1"))
    assertNull(BrowserControllerService.normalizeRefId("invalid-id"))

    assertTrue(BrowserControllerService.buildClickJs("e4").contains("window.__shellpilotRefs"))
    assertTrue(BrowserControllerService.buildTypeJs("e5", "hello", submit = true).contains("requestSubmit"))
    assertTrue(BrowserControllerService.buildScrollJs("down", 400).contains("window.scrollBy(0, 400)"))
    assertTrue(BrowserControllerService.SNAPSHOT_JS.contains("data-shellpilot-ref"))
    assertTrue(BrowserControllerService.TELEMETRY_HOOK_JS.contains("unhandledrejection"))
  }

  @Test
  fun `llm client strips raw base64 attaches multimodal screenshots and includes observe act verify prompt`() =
    runBlocking {
      val fakeVault = FakeKeyVault(apiKey = "sk-test-123")
      val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("llm_ws"), Dispatchers.Unconfined)
      val controller = BrowserControllerService(customDriver = LocalServerPageDriver(), settleDelayMs = 0L)
      val registry = AgentToolRegistry(BrowserToolPlugins.createAll(controller))
      val server = MockWebServer()
      server.enqueue(
        MockResponse()
          .addHeader("Content-Type", "text/event-stream")
          .setBody(
            "data: {\"choices\":[{\"delta\":{\"content\":\"Verified layout clean.\"},\"finish_reason\":\"stop\"}]}\n\n" +
              "data: [DONE]\n\n"
          )
      )
      server.start()
      try {
        val client =
          LiveAgentLlmClient(
            keyVault = fakeVault,
            fileRepository = fileRepo,
            baseUrlOverride = server.url("/v1").toString(),
            toolRegistry = registry,
          )
        val project =
          ProjectContext(
            id = "proj-1",
            name = "web-demo",
            branch = "main",
            sandboxImage = "ubuntu:24.04",
            remotePath = "/root/projects/proj-1",
          )
        val messages =
          listOf(
            AgentMessage(id = "u1", isAgent = false, timestamp = "NOW", body = "Test my app in the browser."),
            AgentMessage(id = "a1", isAgent = true, timestamp = "NOW", body = "Opening and observing the page now."),
            AgentMessage(
              id = "obs1",
              isAgent = true,
              timestamp = "NOW",
              body = "Observed browser.",
              toolCalls =
                listOf(
                  AgentToolCall.Extension(
                    id = "tc-obs",
                    toolName = "browser_observe",
                    argumentsJson = "{}",
                    riskLevel = ToolRiskLevel.READ_ONLY,
                    approvalStatus = ApprovalStatus.AUTO_PERMITTED,
                  )
                ),
              toolResults =
                listOf(
                  ToolExecutionResult(
                    toolCallId = "tc-obs",
                    toolName = "browser_observe",
                    success = true,
                    jsonPayload = """{"url":"http://127.0.0.1:3000","screenshot_base64":"AAAA1234BBBB"}""",
                    summary = "Observed page",
                    imageBase64 = "AAAA1234BBBB",
                    imageMimeType = "image/jpeg",
                  )
                ),
            ),
          )

        val turns = client.buildNormalizedTurns(messages)
        assertEquals(3, turns.size)
        assertEquals(1, turns[2].images.size)
        assertEquals("AAAA1234BBBB", turns[2].images[0].base64)
        assertFalse(turns[2].text.contains("AAAA1234BBBB"))
        assertTrue(turns[2].text.contains("screenshot_attached"))

        val turnRes =
          client.planNextTurn(
            project = project,
            conversation = messages,
            workspaceFiles = listOf("index.html"),
            mode = AgentMode.BUILD,
          )
        assertTrue(turnRes.isSuccess)

        val recorded = server.takeRequest()
        val reqJson = JSONObject(recorded.body.readUtf8())
        val reqMessages = reqJson.getJSONArray("messages")
        val sysPrompt = reqMessages.getJSONObject(0).getString("content")
        assertTrue(sysPrompt.contains("Observe -> Act -> Verify -> Self-Heal"))
        assertTrue(sysPrompt.contains("browser_observe"))
        assertTrue(sysPrompt.contains("browser_assert_clean"))

        // Multimodal OpenAI image_url part must be attached on the tool observation user turn
        val obsMsg = reqMessages.getJSONObject(3)
        val parts = obsMsg.getJSONArray("content")
        assertEquals("image_url", parts.getJSONObject(1).getString("type"))
        assertEquals(
          "data:image/jpeg;base64,AAAA1234BBBB",
          parts.getJSONObject(1).getJSONObject("image_url").getString("url"),
        )

        // All 8 browser tool schemas included (including explicit browser_screenshot)
        val toolNames =
          (0 until reqJson.getJSONArray("tools").length()).map { idx ->
            reqJson.getJSONArray("tools").getJSONObject(idx).getJSONObject("function").getString("name")
          }.toSet()
        assertTrue(
          toolNames.containsAll(
            listOf(
              "browser_navigate",
              "browser_observe",
              "browser_screenshot",
              "browser_click",
              "browser_type",
              "browser_scroll",
              "browser_evaluate",
              "browser_assert_clean",
            )
          )
        )

        val screenshotResult =
          registry.execute(
            "proj-1",
            AgentToolCall.Extension(
              id = "tc-shot",
              toolName = "browser_screenshot",
              argumentsJson = JSONObject().put("full_page", true).toString(),
              riskLevel = ToolRiskLevel.READ_ONLY,
              approvalStatus = ApprovalStatus.AUTO_PERMITTED,
            ),
          )
        assertTrue(screenshotResult.success)
        assertEquals("image/jpeg", screenshotResult.imageMimeType)
        assertEquals("ZmFrZS1qcGVnLXNjcmVlbnNob3Q=", screenshotResult.imageBase64)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `llm client omits raw image parts when routed to a text-only fallback model`() =
    runBlocking {
      val kiloVault = FakeKeyVault(apiKey = "")
      kiloVault.setSingleProvider(
        SavedProviderConfig(
          providerId = "kilo-gateway-free",
          displayName = "Kilo Gateway (Free)",
          slug = "kilo-gateway-free",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://ai-gateway.kilo.ai/api/v1",
          keystoreAlias = "byok_kilo_gateway_free",
          defaultModel = "kilo-auto/free",
          enabledModelIds = listOf("kilo-auto/free"),
          requiresApiKey = false,
        ),
        ChatModelSelection.SpecificModel("kilo-gateway-free", "Kilo Gateway (Free)", "kilo-auto/free"),
      )
      val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("kilo_ws"), Dispatchers.Unconfined)
      val controller = BrowserControllerService(customDriver = LocalServerPageDriver(), settleDelayMs = 0L)
      val registry = AgentToolRegistry(BrowserToolPlugins.createAll(controller))
      val server = MockWebServer()
      server.enqueue(
        MockResponse()
          .addHeader("Content-Type", "text/event-stream")
          .setBody(
            "data: {\"choices\":[{\"delta\":{\"content\":\"Analyzed DOM fallback cleanly.\"},\"finish_reason\":\"stop\"}]}\n\n" +
              "data: [DONE]\n\n"
          )
      )
      server.start()
      try {
        val client =
          LiveAgentLlmClient(
            keyVault = kiloVault,
            fileRepository = fileRepo,
            baseUrlOverride = server.url("/v1").toString(),
            toolRegistry = registry,
          )
        val project = ProjectContext("p1", "demo", "main", "ubuntu:24.04", "/root/projects/p1")
        val messages =
          listOf(
            AgentMessage(id = "u1", isAgent = false, timestamp = "NOW", body = "Check page text"),
            AgentMessage(
              id = "obs1",
              isAgent = true,
              timestamp = "NOW",
              body = "Observed",
              toolResults =
                listOf(
                  ToolExecutionResult(
                    toolCallId = "tc-obs",
                    toolName = "browser_screenshot",
                    success = true,
                    jsonPayload = """{"url":"http://127.0.0.1:3000","captured":true}""",
                    summary = "Captured screenshot",
                    imageBase64 = "ZmFrZUltYWdl",
                    imageMimeType = "image/jpeg",
                  )
                ),
            ),
          )
        val turnRes = client.planNextTurn(project, messages, listOf("index.html"), AgentMode.BUILD)
        assertTrue(turnRes.isSuccess)
        val reqBody = server.takeRequest().body.readUtf8()
        assertFalse("image_url must not be sent to text-only kilo-auto/free", reqBody.contains("image_url"))
        val reqMsgs = JSONObject(reqBody).getJSONArray("messages")
        val userContent = reqMsgs.getJSONObject(1).getString("content")
        assertTrue(userContent.contains("Screenshot attachment omitted because kilo-auto/free is text-only"))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `browser starts with zero ready bookmarks and supports chrome style tab creation switching and closing`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)

    val initial = vm.uiState.value.browserState
    assertEquals(1, initial.tabs.size)
    assertTrue(initial.isNewTabPage)
    assertEquals(BrowserState.NEW_TAB_URL, initial.currentUrl)
    assertEquals("New Tab", initial.pageTitle)

    val firstTabId = initial.activeTabId

    // Create a second Chrome tab cleanly
    vm.onEvent(MainUiEvent.BrowserNewTab())
    val afterSecondTab = vm.uiState.value.browserState
    assertEquals(2, afterSecondTab.tabs.size)
    val secondTabId = afterSecondTab.activeTabId
    assertTrue(secondTabId != firstTabId)
    assertTrue(afterSecondTab.isNewTabPage)

    // Navigate second tab without altering first tab
    vm.onEvent(MainUiEvent.BrowserNavigate("localhost:3000"))
    val afterNav = vm.uiState.value.browserState
    assertEquals("http://localhost:3000", afterNav.currentUrl)
    assertFalse(afterNav.isNewTabPage)
    assertTrue(afterNav.tabs.first { it.id == firstTabId }.isNewTabPage)

    // Toggle tab switcher & select first tab
    vm.onEvent(MainUiEvent.BrowserSetTabSwitcherOpen(true))
    assertTrue(vm.uiState.value.browserState.isTabSwitcherOpen)
    vm.onEvent(MainUiEvent.BrowserSelectTab(firstTabId))
    assertFalse(vm.uiState.value.browserState.isTabSwitcherOpen)
    assertEquals(firstTabId, vm.uiState.value.browserState.activeTabId)
    assertTrue(vm.uiState.value.browserState.isNewTabPage)

    // Close second tab -> 1 tab left
    vm.onEvent(MainUiEvent.BrowserCloseTab(secondTabId))
    assertEquals(1, vm.uiState.value.browserState.tabs.size)
    assertEquals(firstTabId, vm.uiState.value.browserState.activeTabId)

    // Closing the last tab creates a fresh Chrome New Tab instead of empty list
    vm.onEvent(MainUiEvent.BrowserCloseTab(firstTabId))
    val afterLastClosed = vm.uiState.value.browserState
    assertEquals(1, afterLastClosed.tabs.size)
    assertTrue(afterLastClosed.activeTabId != firstTabId)
    assertTrue(afterLastClosed.isNewTabPage)

    // Close All Tabs resets cleanly
    vm.onEvent(MainUiEvent.BrowserNewTab(initialUrl = "https://example.com"))
    assertEquals(2, vm.uiState.value.browserState.tabs.size)
    vm.onEvent(MainUiEvent.BrowserCloseAllTabs)
    assertEquals(1, vm.uiState.value.browserState.tabs.size)
    assertTrue(vm.uiState.value.browserState.isNewTabPage)
  }

  private class FakeKeyVault(private val apiKey: String) : KeyVaultRepository {
    private val provider =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = "provider.openai.key1",
        defaultModel = "gpt-4o",
        isCustom = false,
        isKeyConfigured = true,
        apiKeys =
          listOf(
            ProviderApiKeyEntry(
              keyId = "k1",
              alias = "provider.openai.key1",
              label = "Primary",
              maskedPreview = "sk-t...123",
              isPrimary = true,
            )
          ),
        keyRoutingMode = ProviderKeyRoutingMode.ROUND_ROBIN,
        enabledModelIds = listOf("gpt-4o"),
      )

    private val providersFlow = MutableStateFlow(listOf(provider))
    private val selectionFlow =
      MutableStateFlow<ChatModelSelection>(
        ChatModelSelection.SpecificModel(
          providerId = "openai",
          providerName = "OpenAI",
          modelId = "gpt-4o",
        )
      )

    fun setSingleProvider(config: SavedProviderConfig, selection: ChatModelSelection) {
      providersFlow.value = listOf(config)
      selectionFlow.value = selection
    }
    private val llmConfigFlow =
      MutableStateFlow(LlmConfig(activeProvider = LlmProviderType.OPENAI_COMPATIBLE, modelId = "gpt-4o"))
    private val keySlotsFlow = MutableStateFlow<List<ProviderKeySlot>>(emptyList())
    private val biometricFlow = MutableStateFlow(false)
    private val vaultUnlockedFlow = MutableStateFlow(true)
    private val sandboxProvidersFlow = MutableStateFlow<List<SavedSandboxProviderConfig>>(emptyList())
    private val activeSandboxFlow = MutableStateFlow("docker_local")

    override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = keySlotsFlow
    override fun observeLlmConfig(): StateFlow<LlmConfig> = llmConfigFlow
    override fun observeBiometricLockEnabled(): StateFlow<Boolean> = biometricFlow
    override fun observeIsVaultUnlocked(): StateFlow<Boolean> = vaultUnlockedFlow
    override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> = providersFlow
    override fun observeChatModelSelection(): StateFlow<ChatModelSelection> = selectionFlow
    override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> = sandboxProvidersFlow
    override fun observeActiveSandboxProviderId(): StateFlow<String> = activeSandboxFlow
    override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> = Result.success(Unit)
    override suspend fun revokeKey(alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun readSecret(alias: String): String? = apiKey
    override suspend fun getMaskedPreview(alias: String): String? = "sk-t...123"
    override suspend fun addProviderApiKey(providerId: String, label: String, secretChars: CharArray): Result<ProviderApiKeyEntry> =
      Result.success(provider.apiKeys.first())
    override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun setProviderKeyRoutingMode(providerId: String, mode: ProviderKeyRoutingMode): Result<Unit> = Result.success(Unit)
    override suspend fun updateKeyTestStatus(providerId: String, alias: String, success: Boolean, message: String?): Result<Unit> = Result.success(Unit)
    override suspend fun updateLlmConfig(config: LlmConfig): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
      protocol: LlmProviderType,
      defaultModel: String,
    ): Result<SavedProviderConfig> = Result.success(provider)
    override suspend fun deleteCustomProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderFetchedModels(providerId: String, models: List<ProviderModelInfo>): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderEnabledModels(providerId: String, enabledModelIds: List<String>): Result<Unit> = Result.success(Unit)
    override suspend fun updateModelTestStatus(providerId: String, modelId: String, status: ModelTestStatus, message: String?): Result<Unit> = Result.success(Unit)
    override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomSandboxProvider(providerId: String?, displayName: String, baseUrl: String): Result<SavedSandboxProviderConfig> =
      Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
    override fun setVaultUnlocked(unlocked: Boolean) = Unit
  }
}
