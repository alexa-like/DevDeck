package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.preview.LocalLoopbackPreviewServer
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.DetectedProjectSpec
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.PreviewLogEntry
import com.shellpilot.app.domain.model.PreviewLogLevel
import com.shellpilot.app.domain.model.PreviewOutputMode
import com.shellpilot.app.domain.model.PreviewViewportMode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProjectRuntimeKind
import com.shellpilot.app.domain.preview.LivePreviewManager
import com.shellpilot.app.domain.preview.ProjectDetector
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class LivePreviewSystemTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-web",
      name = "demo-react-app",
      branch = "main",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/demo-react-app",
    )

  private fun createIsolatedVault(
    app: Application,
    name: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("live_preview_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `project detector identifies react vite nextjs static python fastapi and cli scripts`() =
    runTest {
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("detector_ws"))
      val detector = ProjectDetector(repo)

      // 1. React + Vite
      repo.writeFile(
        "p-vite",
        "package.json",
        """{"name":"app","scripts":{"dev":"vite"},"dependencies":{"react":"18.3.1"},"devDependencies":{"vite":"5.4.0"}}""",
      ).getOrThrow()
      repo.writeFile("p-vite", "src/App.tsx", """const routes = [{ path: "/login" }, { path: "/dashboard" }];""").getOrThrow()
      val viteSpec = detector.detect("p-vite")!!
      assertEquals(ProjectRuntimeKind.REACT_VITE, viteSpec.runtimeKind)
      assertEquals(PreviewOutputMode.WEB_URL, viteSpec.outputMode)
      assertEquals("npm install", viteSpec.installCommand)
      assertEquals(5173, viteSpec.defaultPort)
      assertTrue(viteSpec.detectedRoutes.contains("/login"))
      assertTrue(viteSpec.detectedRoutes.contains("/dashboard"))

      // 2. Next.js
      repo.writeFile(
        "p-next",
        "package.json",
        """{"name":"next-app","scripts":{"dev":"next dev -p 3001"},"dependencies":{"next":"15.0.0","react":"19.0.0"}}""",
      ).getOrThrow()
      val nextSpec = detector.detect("p-next")!!
      assertEquals(ProjectRuntimeKind.NEXT_JS, nextSpec.runtimeKind)
      assertEquals(3001, nextSpec.defaultPort)

      // 3. Static HTML
      repo.writeFile("p-html", "index.html", "<html><body><h1>Hello</h1></body></html>").getOrThrow()
      val htmlSpec = detector.detect("p-html")!!
      assertEquals(ProjectRuntimeKind.STATIC_WEB, htmlSpec.runtimeKind)
      assertEquals(8080, htmlSpec.defaultPort)

      // 4. Python FastAPI
      repo.writeFile("p-fastapi", "requirements.txt", "fastapi==0.115.0\nuvicorn==0.30.0").getOrThrow()
      repo.writeFile("p-fastapi", "main.py", "from fastapi import FastAPI\napp = FastAPI()").getOrThrow()
      val fastApiSpec = detector.detect("p-fastapi")!!
      assertEquals(ProjectRuntimeKind.PYTHON_WEB, fastApiSpec.runtimeKind)
      assertEquals(PreviewOutputMode.WEB_URL, fastApiSpec.outputMode)
      assertEquals(8000, fastApiSpec.defaultPort)
      assertTrue(fastApiSpec.detectedRoutes.contains("/docs"))

      // 5. Python CLI Script
      repo.writeFile("p-pycli", "audit.py", "print('Policy check ok')").getOrThrow()
      val pyCliSpec = detector.detect("p-pycli")!!
      assertEquals(ProjectRuntimeKind.PYTHON_SCRIPT, pyCliSpec.runtimeKind)
      assertEquals(PreviewOutputMode.CLI_STREAM, pyCliSpec.outputMode)
    }

  @Test
  fun `local loopback preview server serves static html api json and reflects hot reload edits`() =
    runTest {
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("loopback_ws"))
      repo.writeFile("proj-static", "index.html", "<html><body><h1>Version 1</h1></body></html>").getOrThrow()
      val detector = ProjectDetector(repo)
      val spec = detector.detect("proj-static")!!
      val server = LocalLoopbackPreviewServer(repo)
      val http = OkHttpClient()

      try {
        val baseUrl = server.start("proj-static", spec).getOrThrow()
        assertTrue(baseUrl.startsWith("http://127.0.0.1:"))

        http.newCall(Request.Builder().url("$baseUrl/").build()).execute().use { resp ->
          assertEquals(200, resp.code)
          val body = resp.body?.string().orEmpty()
          assertTrue(body.contains("Version 1"))
          assertTrue(body.contains("__shellpilot_reload_token"))
        }

        // Health endpoint
        http.newCall(Request.Builder().url("$baseUrl/health").build()).execute().use { resp ->
          assertEquals(200, resp.code)
          assertTrue(resp.body?.string().orEmpty().contains("\"status\":\"ok\""))
        }

        // Update file and trigger hot reload
        repo.writeFile("proj-static", "index.html", "<html><body><h1>Version 2 Hot</h1></body></html>").getOrThrow()
        val tok = server.notifyHotReload("proj-static", spec)
        assertTrue(tok >= 2L)

        http.newCall(Request.Builder().url("$baseUrl/").build()).execute().use { resp ->
          assertEquals(200, resp.code)
          assertTrue(resp.body?.string().orEmpty().contains("Version 2 Hot"))
        }
      } finally {
        server.stop()
      }
    }

  @Test
  fun `cloud sandbox port forwarding parses explicit url and derives fallback preview url`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "cloud_preview", dispatcher)
      val e2b = vault.observeSandboxProviders().value.first { it.providerId == "e2b" }
      vault.storeKey(e2b.keystoreAlias, "e2b_live_key_123".toCharArray()).getOrThrow()

      val mockServer = MockWebServer()
      mockServer.start()
      try {
        mockServer.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""{"sandbox_id":"sbx99","preview_url":"https://5173-sbx99.e2b.app","stdout":"Vite ready in 210ms"}""")
        )
        mockServer.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody("""{"sandbox_id":"sbx77","stdout":"Server started"}""")
        )
        mockServer.enqueue(MockResponse().setResponseCode(200).setBody("""{"stopped":true}"""))

        val client =
          SandboxProviderClient(
            keyVault = vault,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = mockServer.url("").toString().trimEnd('/'),
          )

        val explicit =
          client.startDevServerAndExposePort(
            provider = e2b,
            projectId = "proj-1",
            startCommand = "npm run dev",
            port = 5173,
            workingDir = "/workspace/proj-1",
          ).getOrThrow()
        assertEquals("https://5173-sbx99.e2b.app", explicit.previewUrl)
        assertFalse(explicit.isDerivedUrl)
        assertEquals("sbx99", explicit.sandboxId)

        val derived =
          client.startDevServerAndExposePort(
            provider = e2b,
            projectId = "proj-2",
            startCommand = "npm run dev",
            port = 5173,
            workingDir = "/workspace/proj-2",
          ).getOrThrow()
        assertEquals("https://5173-sbx77.e2b.app", derived.previewUrl)
        assertTrue(derived.isDerivedUrl)

        assertTrue(client.stopCloudPreview(e2b, "proj-2", "sbx77").isSuccess)
      } finally {
        mockServer.shutdown()
      }
    }

  @Test
  fun `live preview manager handles start hot reload inactivity auto-pause and cleanup`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("mgr_ws"), ioDispatcher = Dispatchers.Unconfined)
      repo.writeFile("proj-web", "index.html", "<html><body>Hello</body></html>").getOrThrow()
      val sandbox = SandboxTerminalClient(repo, dispatcher = dispatcher, simulatedChunkDelayMs = 0L)
      val manager =
        LivePreviewManager(
          fileRepository = repo,
          sandboxTransport = sandbox,
          inactivityTimeoutMs = 120_000L,
          dispatcher = dispatcher,
        )

      try {
        manager.onWorkspaceFilesChanged(sampleProject, null, listOf("index.html"))
        val runningState = manager.previewState.value
        assertEquals(LivePreviewStatus.RUNNING, runningState.status)
        assertTrue(runningState.basePreviewUrl.startsWith("http://127.0.0.1:"))
        val initialToken = runningState.reloadToken

        // Editing another file hot-reloads without restarting server
        repo.writeFile("proj-web", "styles.css", "body { color: white; }").getOrThrow()
        manager.onWorkspaceFilesChanged(sampleProject, null, listOf("styles.css"))
        val reloaded = manager.previewState.value
        assertEquals(LivePreviewStatus.RUNNING, reloaded.status)
        assertTrue(reloaded.reloadToken > initialToken)
        assertTrue(reloaded.consoleLogs.any { it.level == PreviewLogLevel.HOT_RELOAD })

        // Advance virtual time past inactivity timeout -> auto-paused to save credits
        testScheduler.advanceTimeBy(125_000L)
        testScheduler.runCurrent()
        assertEquals(LivePreviewStatus.PAUSED_IDLE, manager.previewState.value.status)

        // Resume brings preview back to RUNNING
        manager.restartPreview(sampleProject, null)
        assertEquals(LivePreviewStatus.RUNNING, manager.previewState.value.status)

        // Stop preview cleans up back to IDLE
        manager.stopPreview("Test cleanup")
        assertEquals(LivePreviewStatus.IDLE, manager.previewState.value.status)
      } finally {
        manager.close()
        sandbox.close()
      }
    }

  @Test
  fun `chat displays live preview trigger card header pill and opens modal viewer with controls`() {
    val previewState =
      LivePreviewState(
        status = LivePreviewStatus.RUNNING,
        projectId = sampleProject.id,
        projectName = sampleProject.name,
        detectedSpec =
          DetectedProjectSpec(
            runtimeKind = ProjectRuntimeKind.REACT_VITE,
            outputMode = PreviewOutputMode.WEB_URL,
            installCommand = "npm install",
            startCommand = "npm run dev",
            defaultPort = 5173,
            entryFile = "package.json",
            detectedRoutes = listOf("/", "/login", "/dashboard"),
            frameworkSummary = "React + Vite App",
          ),
        basePreviewUrl = "https://5173-demo.e2b.app",
        currentRoute = "/",
        port = 5173,
        sandboxProviderId = "e2b",
        sandboxProviderName = "E2B Sandboxes",
        isRemoteForwarded = true,
        viewportMode = PreviewViewportMode.MOBILE,
        reloadToken = 2L,
        consoleLogs =
          listOf(
            PreviewLogEntry("l1", "12:00:01", PreviewLogLevel.INFO, "Vite dev server listening on :5173"),
            PreviewLogEntry("l2", "12:00:02", PreviewLogLevel.STDERR, "Warning: mock build notice"),
          ),
        statusDetail = "Live on E2B Sandboxes (:5173)",
      )

    var uiState by
      mutableStateOf(
        MainUiState(
          activeProject = sampleProject,
          projects = listOf(sampleProject),
          livePreviewState = previewState,
        )
      )
    val capturedEvents = mutableListOf<MainUiEvent>()

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = uiState,
          onEvent = { ev ->
            capturedEvents.add(ev)
            when (ev) {
              is MainUiEvent.OpenLivePreview -> uiState = uiState.copy(isPreviewViewerOpen = true)
              is MainUiEvent.CloseLivePreview -> uiState = uiState.copy(isPreviewViewerOpen = false)
              is MainUiEvent.SwitchPreviewViewport ->
                uiState = uiState.copy(livePreviewState = uiState.livePreviewState.copy(viewportMode = ev.mode))
              is MainUiEvent.NavigatePreviewRoute ->
                uiState = uiState.copy(livePreviewState = uiState.livePreviewState.copy(currentRoute = ev.routeOrUrl))
              else -> Unit
            }
          },
        )
      }
    }

    // Chat header button and in-chat Live Preview card are displayed
    composeRule.onNodeWithTag("header_live_preview_button").assertIsDisplayed()
    composeRule.onNodeWithTag("chat_live_preview_card").assertIsDisplayed()
    composeRule.onNodeWithTag("open_live_preview_button").assertIsDisplayed()

    // Tap Live Preview card CTA -> opens viewer modal
    composeRule.onNodeWithTag("open_live_preview_button").performClick()
    composeRule.onNodeWithTag("live_preview_modal").assertIsDisplayed()
    composeRule.onNodeWithTag("preview_refresh_button").assertIsDisplayed()
    composeRule.onNodeWithTag("preview_url_input").assertIsDisplayed()
    composeRule.onNodeWithTag("preview_external_browser_button").assertIsDisplayed()
    composeRule.onNodeWithTag("preview_mobile_frame").assertIsDisplayed()

    // Switch viewport to Desktop
    composeRule.onNodeWithTag("preview_viewport_desktop").performClick()
    composeRule.onNodeWithTag("preview_desktop_frame").assertIsDisplayed()
    assertTrue(capturedEvents.contains(MainUiEvent.SwitchPreviewViewport(PreviewViewportMode.DESKTOP)))

    // Navigate route via quick chip & URL bar
    composeRule.onNodeWithTag("preview_route_chip_login").performClick()
    assertTrue(capturedEvents.any { it is MainUiEvent.NavigatePreviewRoute && it.routeOrUrl == "/login" })
    composeRule.onNodeWithTag("preview_url_input").performTextClearance()
    composeRule.onNodeWithTag("preview_url_input").performTextInput("/dashboard")
    composeRule.onNodeWithTag("preview_go_button").performClick()
    assertTrue(capturedEvents.any { it is MainUiEvent.NavigatePreviewRoute && it.routeOrUrl == "/dashboard" })

    // Refresh
    composeRule.onNodeWithTag("preview_refresh_button").performClick()
    assertTrue(capturedEvents.contains(MainUiEvent.RefreshLivePreview))

    // Expand Console / Logs Drawer and trigger Ask Agent to Fix
    composeRule.onNodeWithTag("preview_console_toggle").performClick()
    composeRule.onNodeWithTag("preview_console_drawer").assertIsDisplayed()
    composeRule.onNodeWithText("Vite dev server listening on :5173").assertIsDisplayed()
    composeRule.onNodeWithTag("preview_ask_agent_fix_button").performClick()
    assertTrue(capturedEvents.any { it is MainUiEvent.AskAgentToFixPreviewError })

    // Close preview modal
    composeRule.onNodeWithTag("preview_close_button").performClick()
    composeRule.onNodeWithTag("live_preview_modal").assertDoesNotExist()
  }

  @Test
  fun `viewmodel creates preview on workspace edit and cleans up on start new chat`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "vm_lifecycle")
    val db = ShellPilotDatabase.createInMemory(app)
    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("vm_ws"))
    val gitClient =
      GitHubRepositoryClient(
        keyVault = vault,
        fileRepository = fileRepo,
        workspaceDao = db.workspaceDao(),
      )
    val gitAuth = GitHubAuthManager(app, vault, gitClient)
    val sbxClient = SandboxProviderClient(vault)
    val extClient = ExternalConnectorClient(vault)
    val sandbox = SandboxTerminalClient(fileRepo, sandboxProviderClient = sbxClient, simulatedChunkDelayMs = 0L)
    val market = MarketStreamEngine()
    val llm = LiveAgentLlmClient(vault, fileRepo)
    val wsRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo)
    val prefsRepo = UserPreferencesRepository.create(app)
    val livePreviewManager = LivePreviewManager(fileRepo, sandbox, sbxClient)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = fileRepo,
        toolExecutor = FileToolExecutor(fileRepo, sandbox, market, gitClient),
        initialMessages = wsRepo.getInitialMessages(),
        llmClient = llm,
        sandboxTransport = sandbox,
        onWorkspaceFilesMutated = { proj, paths ->
          livePreviewManager.onWorkspaceFilesChangedAsync(proj, paths)
        },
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
        workspaceRepository = wsRepo,
        userPreferencesRepository = prefsRepo,
        llmClient = llm,
        sandboxProviderClient = sbxClient,
        externalConnectorClient = extClient,
        livePreviewManager = livePreviewManager,
      )

    try {
      // Wait for startup
      Thread.sleep(150)
      ShadowLooper.idleMainLooper()

      // Create an index.html file in active workspace -> auto-starts live preview
      vm.onEvent(
        MainUiEvent.CreateWorkspaceFile("index.html", "<html><body><h1>Live App</h1></body></html>")
      )
      val deadline = System.currentTimeMillis() + 4000L
      while (
        vm.uiState.value.livePreviewState.status != LivePreviewStatus.RUNNING &&
        System.currentTimeMillis() < deadline
      ) {
        ShadowLooper.idleMainLooper()
        Thread.sleep(30)
      }
      assertEquals(LivePreviewStatus.RUNNING, vm.uiState.value.livePreviewState.status)
      assertNotNull(vm.uiState.value.livePreviewState.detectedSpec)

      // Start new chat -> cleans up and resets live preview to IDLE
      vm.onEvent(MainUiEvent.StartNewChat)
      val stopDeadline = System.currentTimeMillis() + 3000L
      while (
        vm.uiState.value.livePreviewState.status != LivePreviewStatus.IDLE &&
        System.currentTimeMillis() < stopDeadline
      ) {
        ShadowLooper.idleMainLooper()
        Thread.sleep(30)
      }
      assertEquals(LivePreviewStatus.IDLE, vm.uiState.value.livePreviewState.status)
    } finally {
      livePreviewManager.close()
      sandbox.close()
    }
  }

  @Test
  fun `live preview rewrites framework commands to loopback 127_0_0_1 and manages local PRoot dev server lifecycle`() =
    runTest {
      val viteCmd =
        LivePreviewManager.rewriteCommandForLoopbackPort(
          DetectedProjectSpec(
            runtimeKind = ProjectRuntimeKind.REACT_VITE,
            outputMode = PreviewOutputMode.WEB_URL,
            installCommand = "npm install",
            startCommand = "npm run dev -- --host 0.0.0.0 --port 5173",
            defaultPort = 5173,
            entryFile = "package.json",
            frameworkSummary = "React + Vite",
          ),
          49123,
        )
      assertEquals("npm run dev -- --host 127.0.0.1 --port 49123", viteCmd)

      val nextCmd =
        LivePreviewManager.rewriteCommandForLoopbackPort(
          DetectedProjectSpec(
            runtimeKind = ProjectRuntimeKind.NEXT_JS,
            outputMode = PreviewOutputMode.WEB_URL,
            installCommand = "npm install",
            startCommand = "npx next dev -H 0.0.0.0 -p 3000",
            defaultPort = 3000,
            entryFile = "package.json",
            frameworkSummary = "Next.js",
          ),
          49124,
        )
      assertEquals("npx next dev -H 127.0.0.1 -p 49124", nextCmd)

      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("proot_preview_ws"), ioDispatcher = Dispatchers.Unconfined)
      repo.writeFile("proj-web", "index.html", "<html><body><h1>PRoot Served</h1></body></html>").getOrThrow()

      var realServerSocket: java.net.ServerSocket? = null
      var stopCalled = false
      var capturedWorkingDir = ""
      val fakeTransport =
        object : com.shellpilot.app.domain.repository.SandboxTransport {
          private val conn = kotlinx.coroutines.flow.MutableStateFlow(com.shellpilot.app.domain.model.SandboxConnectionState.SIMULATED)
          private val lines = kotlinx.coroutines.flow.MutableStateFlow<List<com.shellpilot.app.domain.model.TerminalLine>>(emptyList())
          private val code = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
          private val hist = kotlinx.coroutines.flow.MutableStateFlow<List<String>>(emptyList())
          private val running = kotlinx.coroutines.flow.MutableStateFlow(false)
          override fun observeConnectionState() = conn
          override fun observeTerminalStream() = lines
          override fun observeLastExitCode() = code
          override fun observeCommandHistory() = hist
          override fun observeIsCommandRunning() = running
          override suspend fun connectRemote(endpointWss: String, sessionToken: String, projectId: String) = Result.success(Unit)
          override suspend fun enableSimulatedMode(projectId: String) {}
          override suspend fun disconnect() = Result.success(Unit)
          override suspend fun executeCommand(projectId: String, command: String, workingDir: String) =
            Result.success(
              com.shellpilot.app.domain.model.CommandExecutionResult(
                command = command,
                exitCode = 0,
                stdout = "ok",
                stderr = "",
                durationMs = 1L,
                sandboxMode = com.shellpilot.app.domain.model.SandboxConnectionState.CONNECTED,
              )
            )
          override suspend fun sendInterrupt() {}
          override fun clearTerminal() {}
          override fun isLocalProotReady(): Boolean = true
          override fun startLocalDevServer(
            projectId: String,
            command: String,
            workingDir: String,
            extraEnv: Map<String, String>,
            onOutputLine: (Boolean, String) -> Unit,
            onExit: (Int) -> Unit,
          ): Result<() -> Unit> {
            capturedWorkingDir = workingDir
            val requestedPort = extraEnv["PORT"]!!.toInt()
            realServerSocket = java.net.ServerSocket(requestedPort, 1, java.net.InetAddress.getByName("127.0.0.1"))
            onOutputLine(false, "Serving HTTP on 127.0.0.1 port $requestedPort")
            return Result.success {
              stopCalled = true
              runCatching { realServerSocket?.close() }
            }
          }
        }

      val manager =
        LivePreviewManager(
          fileRepository = repo,
          sandboxTransport = fakeTransport,
          inactivityTimeoutMs = 120_000L,
          dispatcher = dispatcher,
        )

      try {
        manager.restartPreview(sampleProject, null)
        val runningState = manager.previewState.value
        assertEquals(LivePreviewStatus.RUNNING, runningState.status)
        assertEquals("/root/projects/proj-web", capturedWorkingDir)
        assertTrue(runningState.statusDetail.contains("Ubuntu PRoot"))
        assertTrue(runningState.basePreviewUrl.startsWith("http://127.0.0.1:"))
        assertTrue(runningState.consoleLogs.any { it.message.contains("Serving HTTP on 127.0.0.1") })

        manager.stopPreview("Unit test stop")
        assertTrue(stopCalled)
        assertEquals(LivePreviewStatus.IDLE, manager.previewState.value.status)
      } finally {
        runCatching { realServerSocket?.close() }
        manager.close()
      }
    }

  @Test
  fun `live preview falls back to static loopback server if PRoot dev server exits early`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("proot_fallback_ws"), ioDispatcher = Dispatchers.Unconfined)
      repo.writeFile("proj-web", "index.html", "<html><body>Fallback OK</body></html>").getOrThrow()

      val failingTransport =
        object : com.shellpilot.app.domain.repository.SandboxTransport {
          private val conn = kotlinx.coroutines.flow.MutableStateFlow(com.shellpilot.app.domain.model.SandboxConnectionState.SIMULATED)
          private val lines = kotlinx.coroutines.flow.MutableStateFlow<List<com.shellpilot.app.domain.model.TerminalLine>>(emptyList())
          private val code = kotlinx.coroutines.flow.MutableStateFlow<Int?>(null)
          private val hist = kotlinx.coroutines.flow.MutableStateFlow<List<String>>(emptyList())
          private val running = kotlinx.coroutines.flow.MutableStateFlow(false)
          override fun observeConnectionState() = conn
          override fun observeTerminalStream() = lines
          override fun observeLastExitCode() = code
          override fun observeCommandHistory() = hist
          override fun observeIsCommandRunning() = running
          override suspend fun connectRemote(endpointWss: String, sessionToken: String, projectId: String) = Result.success(Unit)
          override suspend fun enableSimulatedMode(projectId: String) {}
          override suspend fun disconnect() = Result.success(Unit)
          override suspend fun executeCommand(projectId: String, command: String, workingDir: String) =
            Result.failure<com.shellpilot.app.domain.model.CommandExecutionResult>(IllegalStateException("unused"))
          override suspend fun sendInterrupt() {}
          override fun clearTerminal() {}
          override fun isLocalProotReady(): Boolean = true
          override fun startLocalDevServer(
            projectId: String,
            command: String,
            workingDir: String,
            extraEnv: Map<String, String>,
            onOutputLine: (Boolean, String) -> Unit,
            onExit: (Int) -> Unit,
          ): Result<() -> Unit> {
            onOutputLine(true, "python3: crashed immediately")
            onExit(1)
            return Result.success {}
          }
        }

      val manager =
        LivePreviewManager(
          fileRepository = repo,
          sandboxTransport = failingTransport,
          inactivityTimeoutMs = 120_000L,
          dispatcher = dispatcher,
        )

      try {
        manager.restartPreview(sampleProject, null)
        val state = manager.previewState.value
        assertEquals(LivePreviewStatus.RUNNING, state.status)
        assertTrue(state.basePreviewUrl.startsWith("http://127.0.0.1:"))
        assertTrue(state.consoleLogs.any { it.message.contains("using loopback preview fallback") })
      } finally {
        manager.close()
      }
    }
}
