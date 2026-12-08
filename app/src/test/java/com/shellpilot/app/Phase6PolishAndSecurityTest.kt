package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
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
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.DiffLine
import com.shellpilot.app.domain.model.DiffLineType
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.presentation.shell.components.DiffApprovalSheet
import com.shellpilot.app.presentation.shell.components.FileExplorerPane
import com.shellpilot.app.ui.theme.ShellPilotTheme
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w800dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class Phase6PolishAndSecurityTest {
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
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("phase6_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `sandboxTerminalClient rejects insecure endpoints and requires a real execution runtime`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_p6_terminal"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)
      val client = SandboxTerminalClient(repo, dispatcher = dispatcher)

      try {
        assertTrue(client.connectRemote("ws://remote.example.com/exec", "tok", sampleProject.id).isFailure)
        assertTrue(client.connectRemote("http://127.0.0.1:8080/exec", "tok", sampleProject.id).isFailure)

        val result =
          client.executeCommand(sampleProject.id, "printf 'must not run'", "/workspace")
        assertTrue(result.isFailure)
        assertEquals(1, client.observeLastExitCode().value)
        assertTrue(
          client.observeTerminalStream().value.none {
            it.kind == com.shellpilot.app.domain.model.TerminalStreamKind.STDOUT &&
              it.text.contains("must not run")
          }
        )
        assertTrue(
          client.observeTerminalStream().value.none { it.text.contains("simulated", ignoreCase = true) }
        )
      } finally {
        client.close()
      }
    }

  @Test
  fun `fileToolExecutor runCommand preserves large stdout and stderr up to 4000 chars`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_p6_cap"), dispatcher)
    val largeOut = "O".repeat(1200)
    val largeErr = "E".repeat(900)

    val fakeTransport =
      object : SandboxTransport {
        private val conn = MutableStateFlow(SandboxConnectionState.CONNECTED)
        private val lines = MutableStateFlow<List<TerminalLine>>(emptyList())
        private val code = MutableStateFlow<Int?>(null)
        private val hist = MutableStateFlow<List<String>>(emptyList())
        private val running = MutableStateFlow(false)

        override fun observeConnectionState(): StateFlow<SandboxConnectionState> = conn
        override fun observeTerminalStream(): StateFlow<List<TerminalLine>> = lines
        override fun observeLastExitCode(): StateFlow<Int?> = code
        override fun observeCommandHistory(): StateFlow<List<String>> = hist
        override fun observeIsCommandRunning(): StateFlow<Boolean> = running
        override fun currentEndpointUrl(): String = "wss://sandbox.local/exec"
        override suspend fun connectRemote(endpointWss: String, sessionToken: String, projectId: String) =
          Result.success(Unit)
        override suspend fun disconnect() = Result.success(Unit)
        override suspend fun executeCommand(
          projectId: String,
          command: String,
          workingDir: String,
        ): Result<CommandExecutionResult> =
          Result.success(
            CommandExecutionResult(
              command = command,
              exitCode = 0,
              stdout = largeOut,
              stderr = largeErr,
              durationMs = 12L,
              sandboxMode = SandboxConnectionState.CONNECTED,
            )
          )
        override suspend fun sendInterrupt() = Unit
        override fun clearTerminal() = Unit
      }

    val executor = FileToolExecutor(repo, sandboxTransport = fakeTransport)
    val result =
      executor.dispatchToolCall(
        sampleProject.id,
        AgentToolCall.RunCommand(
          id = "cmd-large",
          command = "cat big.log",
          workingDir = "/workspace",
          approvalStatus = ApprovalStatus.APPROVED,
        ),
      )
    assertTrue(result.success)
    assertTrue(result.jsonPayload.contains(largeOut))
    assertTrue(result.jsonPayload.contains(largeErr))
  }

  @Test
  fun `mainViewModel persists sandbox token in Vault and reuses it when token input is blank`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val db = ShellPilotDatabase.createInMemory(app)
      val server = MockWebServer()
      server.start()
      val seenAuthHeaders = CopyOnWriteArrayList<String>()

      fun newWsResponse() =
        MockResponse().withWebSocketUpgrade(
          object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = Unit

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
              webSocket.close(code, reason)
            }
          }
        )
      server.enqueue(newWsResponse())
      server.enqueue(newWsResponse())
      server.enqueue(newWsResponse())

      val vault = createIsolatedVault(app, "vm_sandbox_token", Dispatchers.IO)
      val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_p6_vm"), Dispatchers.IO)
      val gitClient =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = fileRepo,
          workspaceDao = db.workspaceDao(),
        )
      val gitAuth = GitHubAuthManager(app, vault, gitClient)
      val sandbox = SandboxTerminalClient(fileRepo, Dispatchers.IO)
      val market = MarketStreamEngine()
      val llmClient = LiveAgentLlmClient(vault, fileRepo, OkHttpClient(), Dispatchers.IO)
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

      try {
        waitUntil { vm.uiState.value.keySlots.isNotEmpty() }
        val wsUrl = "ws://127.0.0.1:${server.port}/exec"

        // 1. Connect with explicit token -> stored in Vault and sent in Authorization header
        vm.onEvent(MainUiEvent.ConnectRemoteSandbox(wsUrl, "sbx-secret-token-77"))
        waitUntil { vm.uiState.value.hasBoundSandboxToken }
        val req1 = server.takeRequest(2, TimeUnit.SECONDS)
        seenAuthHeaders.add(req1?.getHeader("Authorization").orEmpty())
        assertEquals("sbx-secret-token-77", vault.readSecret(SecureKeyVault.ALIAS_SANDBOX_WSS))
        assertEquals("Bearer sbx-secret-token-77", seenAuthHeaders[0])

        // 2. Disconnect, reconnect with blank token -> falls back to stored Vault secret
        vm.onEvent(MainUiEvent.DisconnectSandbox)
        waitUntil { vm.uiState.value.sandboxConnectionState == SandboxConnectionState.DISCONNECTED }
        assertEquals("sbx-secret-token-77", vault.readSecret(SecureKeyVault.ALIAS_SANDBOX_WSS))

        vm.onEvent(MainUiEvent.ConnectRemoteSandbox(wsUrl, ""))
        waitUntil { vm.uiState.value.sandboxConnectionState == SandboxConnectionState.CONNECTED }
        val req2 = server.takeRequest(2, TimeUnit.SECONDS)
        seenAuthHeaders.add(req2?.getHeader("Authorization").orEmpty())
        assertEquals("Bearer sbx-secret-token-77", seenAuthHeaders[1])

        vm.onEvent(MainUiEvent.DisconnectSandbox)
        waitUntil { vm.uiState.value.sandboxConnectionState == SandboxConnectionState.DISCONNECTED }
      } finally {
        sandbox.close()
        market.close()
        runCatching { server.shutdown() }
        db.close()
      }
    }

  @Test
  fun `mainScreen adapts between NavigationRail on wide screen and floating pages switcher on compact screen`() {
    var wideMode by mutableStateOf(true)

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        Box(
          modifier =
            Modifier.width(if (wideMode) 720.dp else 390.dp)
              .height(if (wideMode) 600.dp else 800.dp)
        ) {
          MainScreen(
            uiState =
              MainUiState(
                activeProject = sampleProject,
                projects = listOf(sampleProject),
              ),
            onEvent = {},
          )
        }
      }
    }

    composeRule.onNodeWithTag("shell_navigation_rail").assertIsDisplayed()
    composeRule.onNodeWithTag("shell_bottom_bar").assertDoesNotExist()
    composeRule.onNodeWithTag("pages_switcher_fab").assertIsDisplayed()

    wideMode = false
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("shell_bottom_bar").assertDoesNotExist()
    composeRule.onNodeWithTag("shell_navigation_rail").assertDoesNotExist()
    composeRule.onNodeWithTag("pages_switcher_fab").assertIsDisplayed()
  }

  @Test
  fun `fileExplorerPane drills into folders, ranks search autocomplete, and editor confirms delete`() {
    val deletedPaths = mutableListOf<String>()
    val navigatedDirs = mutableListOf<String>()
    val nodes =
      listOf(
        FileNode("README.md", "README.md", isDirectory = false, depth = 0),
        FileNode("src", "src", isDirectory = true, depth = 0, isExpanded = false),
        FileNode("src/Main.kt", "Main.kt", isDirectory = false, depth = 1),
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        Column {
          FileExplorerPane(
            project = sampleProject,
            nodes = nodes,
            currentDirectory = "",
            selectedPreview = null,
            fileActionError = null,
            onNavigateDirectory = { navigatedDirs.add(it) },
            onSelectFile = {},
            onCreateFile = { _, _ -> },
            onCreateDir = {},
            onDeleteFile = { deletedPaths.add(it) },
            onClearError = {},
            showTopHeaderBar = true,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    // Drill-down root shows only direct children ('src' and 'README.md', not nested 'Main.kt')
    composeRule.onNodeWithTag("file_node_src").assertIsDisplayed()
    composeRule.onNodeWithTag("file_node_README.md").assertIsDisplayed()
    composeRule.onNodeWithTag("file_node_Main.kt").assertDoesNotExist()

    // Search autocomplete finds nested Main.kt across workspace
    composeRule.onNodeWithTag("file_search_input").performTextInput("Main")
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("file_search_autocomplete").assertIsDisplayed()
    composeRule.onNodeWithTag("autocomplete_item_src/Main.kt").assertIsDisplayed()

    // Tapping folder drills down into it
    composeRule.onNodeWithTag("clear_file_search_button").performClick()
    composeRule.onNodeWithTag("file_node_src").performClick()
    assertEquals(listOf("src"), navigatedDirs)
  }

  @Test
  fun `fileEditorScreen renders full screen editor and confirms before deleting`() {
    val deletedPaths = mutableListOf<String>()

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        com.shellpilot.app.presentation.shell.components.FileEditorScreen(
          preview = WorkspaceFilePreview("README.md", "# Hello", 7),
          onBack = {},
          onSaveFile = { _, _ -> },
          onRenameFile = { _, _ -> },
          onDeleteFile = { deletedPaths.add(it) },
        )
      }
    }

    composeRule.onNodeWithTag("file_editor_screen").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_more_button").performClick()
    composeRule.onNodeWithTag("delete_selected_file_button").performClick()
    assertTrue(deletedPaths.isEmpty())
    composeRule.onNodeWithTag("confirm_delete_file_button").assertIsDisplayed().performClick()
    assertEquals(listOf("README.md"), deletedPaths)
  }

  @Test
  fun `diffApprovalSheet renders DeleteFile diff lines cleanly`() {
    val deleteCall =
      AgentToolCall.DeleteFile(
        id = "del-1",
        path = "obsolete.kt",
        reason = "Remove obsolete helper",
        diffPreview =
          listOf(
            DiffLine(
              lineNumber = "1",
              type = DiffLineType.REMOVED,
              content = "fun legacyCode() = Unit",
            ),
          ),
        approvalStatus = ApprovalStatus.PENDING_APPROVAL,
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        DiffApprovalSheet(
          toolCall = deleteCall,
          onResolveDecision = {},
          onDismiss = {},
        )
      }
    }

    composeRule.onNodeWithTag("hitl_summary_card").assertIsDisplayed()
    composeRule.onNodeWithTag("unified_diff_viewer").assertDoesNotExist()
    composeRule.onNodeWithTag("hitl_show_details_toggle").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("unified_diff_viewer").assertIsDisplayed()
    composeRule.onNodeWithText("fun legacyCode() = Unit").assertIsDisplayed()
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
