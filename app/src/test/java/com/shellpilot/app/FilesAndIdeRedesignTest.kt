package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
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
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class FilesAndIdeRedesignTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private fun createHarness(name: String): Pair<MainViewModel, LocalWorkspaceFileRepository> {
    val app = ApplicationProvider.getApplicationContext<Application>()
    app.getSharedPreferences(com.shellpilot.app.data.update.AppUpdateClient.AUTO_CHECK_PREFERENCES, Context.MODE_PRIVATE)
      .edit()
      .putLong(com.shellpilot.app.data.update.AppUpdateClient.AUTO_CHECK_LAST_TIME_KEY, System.currentTimeMillis())
      .commit()
    val prefs = app.getSharedPreferences("files_redesign_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    val vault = SecureKeyVault(app, ioDispatcher = Dispatchers.Unconfined, preferencesOverride = prefs)
    val db = ShellPilotDatabase.createInMemory(app)
    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_$name"), Dispatchers.Unconfined)
    val gitClient = GitHubRepositoryClient(vault, fileRepo, workspaceDao = db.workspaceDao())
    val gitAuth = GitHubAuthManager(app, vault, gitClient)
    val sbxClient = SandboxProviderClient(vault)
    val extClient = ExternalConnectorClient(vault)
    val sandbox = SandboxTerminalClient(fileRepo, sandboxProviderClient = sbxClient)
    val market = MarketStreamEngine()
    val llm = LiveAgentLlmClient(vault, fileRepo)
    val wsRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, Dispatchers.Unconfined)
    val prefsRepo = UserPreferencesRepository.create(app)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = fileRepo,
        toolExecutor = FileToolExecutor(fileRepo, sandbox, market, gitClient),
        initialMessages = wsRepo.getInitialMessages(),
        llmClient = llm,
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
        workspaceRepository = wsRepo,
        userPreferencesRepository = prefsRepo,
        llmClient = llm,
        sandboxProviderClient = sbxClient,
        externalConnectorClient = extClient,
      )
    return vm to fileRepo
  }

  private fun waitUntil(timeoutMs: Long = 4000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < deadline) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(25)
    }
    assertTrue("Timed out waiting for condition", condition())
  }

  @Test
  fun `createNodeDialog opens from FileExplorerPane and submits`() {
    var createdDir = ""
    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        com.shellpilot.app.presentation.shell.components.FileExplorerPane(
          project =
            com.shellpilot.app.domain.model.ProjectContext(
              id = "p1",
              name = "edge-gateway-ts",
              branch = "main",
              sandboxImage = "ubuntu:24.04",
              remotePath = "/root/projects/p1",
            ),
          nodes = emptyList(),
          onSelectFile = {},
          onCreateFile = { _, _ -> },
          onCreateDir = { createdDir = it },
          showTopHeaderBar = true,
        )
      }
    }
    composeRule.onNodeWithTag("empty_state_new_dir_button").performClick()
    composeRule.onNodeWithTag("create_node_path_input").assertIsDisplayed()
    composeRule.onNodeWithTag("create_node_path_input").performTextInput("server")
    composeRule.onNodeWithTag("create_node_confirm_button").performClick()
    assertEquals("server", createdDir)
  }

  @Test
  fun `files screen top header, drill down, autocomplete, and full screen IDE workflow`() {
    val (vm, fileRepo) = createHarness("e2e_files")
    runBlocking {
      fileRepo.ensureProjectInitialized(vm.uiState.value.activeProject.id)
      assertTrue(fileRepo.listDir(vm.uiState.value.activeProject.id, ".").getOrThrow().isEmpty())
    }
    assertTrue(vm.uiState.value.fileNodes.isEmpty())

    var uiState by androidx.compose.runtime.mutableStateOf(
      vm.uiState.value.copy(activeTab = WorkspaceTab.FILES)
    )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = uiState,
          onEvent = { ev ->
            when (ev) {
              is MainUiEvent.SelectTab -> uiState = uiState.copy(activeTab = ev.tab)
              is MainUiEvent.SetCurrentDirectory ->
                uiState = uiState.copy(currentDirectory = ev.path.trim('/'))
              is MainUiEvent.NavigateDirectoryUp -> {
                val parent =
                  if ('/' in uiState.currentDirectory) uiState.currentDirectory.substringBeforeLast('/')
                  else ""
                uiState = uiState.copy(currentDirectory = parent)
              }
              is MainUiEvent.CreateWorkspaceDir -> {
                runBlocking { fileRepo.createDir(uiState.activeProject.id, ev.relativePath) }
                val nodes = runBlocking {
                  fileRepo.listDir(uiState.activeProject.id, ".", 8).getOrThrow()
                }
                uiState =
                  uiState.copy(
                    fileNodes = nodes,
                    explicitFolders = uiState.explicitFolders + ev.relativePath,
                  )
              }
              is MainUiEvent.CreateWorkspaceFile -> {
                runBlocking {
                  fileRepo.writeFile(uiState.activeProject.id, ev.relativePath, ev.content)
                }
                val nodes = runBlocking {
                  fileRepo.listDir(uiState.activeProject.id, ".", 8).getOrThrow()
                }
                uiState =
                  uiState.copy(
                    fileNodes = nodes,
                    selectedFilePreview =
                      com.shellpilot.app.domain.model.WorkspaceFilePreview(
                        path = ev.relativePath,
                        content = ev.content,
                        byteCount = ev.content.length,
                      ),
                  )
              }
              is MainUiEvent.SaveWorkspaceFile -> {
                runBlocking {
                  fileRepo.writeFile(uiState.activeProject.id, ev.relativePath, ev.content)
                }
                uiState =
                  uiState.copy(
                    selectedFilePreview =
                      com.shellpilot.app.domain.model.WorkspaceFilePreview(
                        path = ev.relativePath,
                        content = ev.content,
                        byteCount = ev.content.length,
                      ),
                  )
              }
              is MainUiEvent.OpenFilePreview -> {
                val content = runBlocking {
                  fileRepo.readFile(uiState.activeProject.id, ev.node.path).getOrThrow()
                }
                uiState =
                  uiState.copy(
                    selectedFilePreview =
                      com.shellpilot.app.domain.model.WorkspaceFilePreview(
                        path = ev.node.path,
                        content = content,
                        byteCount = content.length,
                      ),
                  )
              }
              is MainUiEvent.CloseFilePreview ->
                uiState = uiState.copy(selectedFilePreview = null)
              else -> Unit
            }
          },
        )
      }
    }

    // 1. Top header on Files screen hides project/branch pill and shows +File / +Folder / breadcrumb
    composeRule.onNodeWithTag("project_switcher_button").assertDoesNotExist()
    composeRule.onNodeWithTag("breadcrumb_root").assertIsDisplayed()
    composeRule.onNodeWithTag("new_file_button").assertIsDisplayed()
    composeRule.onNodeWithTag("new_dir_button").assertIsDisplayed()
    composeRule.onNodeWithTag("files_empty_workspace_state").assertIsDisplayed()

    // 2. Create empty folder -> visible immediately -> open it
    composeRule.onNodeWithTag("empty_state_new_dir_button").performClick()
    composeRule.onNodeWithTag("create_node_path_input").assertIsDisplayed()
    composeRule.onNodeWithTag("create_node_path_input").performTextInput("server")
    composeRule.onNodeWithTag("create_node_confirm_button").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("file_node_server").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("breadcrumb_server").assertIsDisplayed()
    composeRule.onNodeWithTag("file_parent_up_row").assertIsDisplayed()

    // 3. Create file relative to cwd ('server/app.ts') -> opens full-screen IDE editor
    composeRule.onNodeWithTag("new_file_button").performClick()
    composeRule.onNodeWithTag("create_node_path_input").performTextInput("app.ts")
    composeRule.onNodeWithTag("create_node_content_input").performTextInput("const ok = true")
    composeRule.onNodeWithTag("create_node_confirm_button").performClick()
    composeRule.waitForIdle()

    // 4. Full-screen IDE editor: line numbers, symbol bar, unsaved prompt, save, back to cwd
    composeRule.onNodeWithTag("file_editor_screen").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_line_numbers").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_symbol_bar").assertIsDisplayed()
    composeRule.onNodeWithTag("editor_wrap_toggle").assertIsDisplayed()

    composeRule.onNodeWithTag("editor_symbol_semicolon").performClick()
    composeRule.onNodeWithTag("editor_unsaved_indicator").assertIsDisplayed()

    composeRule.onNodeWithTag("editor_back_button").performClick()
    composeRule.onNodeWithTag("discard_changes_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("keep_editing_button").performClick()
    composeRule.onNodeWithTag("discard_changes_dialog").assertDoesNotExist()

    composeRule.onNodeWithTag("save_selected_file_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("editor_unsaved_indicator").assertDoesNotExist()

    // Back preserves current folder ('server')
    composeRule.onNodeWithTag("editor_back_button").performClick()
    composeRule.waitForIdle()
    assertEquals("server", uiState.currentDirectory)

    // 5. Go back to root via '..' row, then search & autocomplete jump to server/app.ts
    composeRule.onNodeWithTag("file_parent_up_row").performClick()
    composeRule.waitForIdle()
    assertEquals("", uiState.currentDirectory)

    composeRule.onNodeWithTag("file_search_input").performTextInput("app")
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("file_search_autocomplete").assertIsDisplayed()
    composeRule.onNodeWithTag("autocomplete_item_server/app.ts").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("file_editor_screen").assertIsDisplayed()
  }

  @Test
  fun `draggable floating button separates drag from tap and persists position across reload`() {
    val (vm, _) = createHarness("drag_fab")
    waitUntil(timeoutMs = 8000L) { vm.uiState.value.recentChats.isNotEmpty() }

    composeRule.setContent {
      val state by vm.uiState.collectAsState()
      ShellPilotTheme(darkTheme = true) {
        MainScreen(uiState = state, onEvent = vm::onEvent)
      }
    }

    // Dragging > 6px moves the button and does NOT open Pages Switcher
    composeRule.onNodeWithTag("pages_switcher_fab").performTouchInput {
      swipe(
        start = center,
        end = center + Offset(-120f, -140f),
        durationMillis = 200,
      )
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("pages_switcher_overlay").assertDoesNotExist()
    val movedX = vm.uiState.value.floatingSwitcherXFraction
    val movedY = vm.uiState.value.floatingSwitcherYFraction
    assertTrue(movedX < 1.0f)

    // Pump main looper so viewModelScope DataStore write completes, then reload a fresh MainViewModel
    val prefsRepo = UserPreferencesRepository.create(ApplicationProvider.getApplicationContext())
    val deadline = System.currentTimeMillis() + 5000L
    var persisted = runBlocking { prefsRepo.preferencesFlow.first() }
    while (persisted.floatingSwitcherXFraction >= 1.0f && System.currentTimeMillis() < deadline) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(25)
      persisted = runBlocking { prefsRepo.preferencesFlow.first() }
    }
    assertEquals(movedX, persisted.floatingSwitcherXFraction, 0.01f)
    assertEquals(movedY, persisted.floatingSwitcherYFraction, 0.01f)

    val (reloadedVm, _) = createHarness("drag_fab_reload")
    waitUntil(timeoutMs = 5000L) { reloadedVm.uiState.value.floatingSwitcherXFraction < 1.0f }
    assertEquals(movedX, reloadedVm.uiState.value.floatingSwitcherXFraction, 0.01f)
    assertEquals(movedY, reloadedVm.uiState.value.floatingSwitcherYFraction, 0.01f)

    // Tapping (without drag) opens Pages Switcher
    composeRule.onNodeWithTag("pages_switcher_fab").performClick()
    composeRule.onNodeWithTag("pages_switcher_overlay").assertIsDisplayed()
    composeRule.onNodeWithText("Pages").assertIsDisplayed()
  }
}
