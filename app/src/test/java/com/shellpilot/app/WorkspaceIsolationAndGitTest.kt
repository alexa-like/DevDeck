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
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.git.ProjectGitCliService
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.GitBaselineEntity
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.GitCommitSummary
import com.shellpilot.app.domain.model.GitFileChange
import com.shellpilot.app.domain.model.GitFileChangeStatus
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.MainScreen
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.presentation.shell.components.GitWorkspacePane
import com.shellpilot.app.presentation.shell.components.GitHubWorkspaceHubSheet
import com.shellpilot.app.presentation.shell.deriveProjectNameFromPrompt
import com.shellpilot.app.presentation.shell.nextUntitledWorkspaceName
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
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
@Config(sdk = [34], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceIsolationAndGitTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "node:22-alpine",
      remotePath = "/root/projects/proj-api",
    )

  private fun createIsolatedVault(app: Application, name: String): SecureKeyVault {
    val prefs = app.getSharedPreferences("ws_iso_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = Dispatchers.Unconfined, preferencesOverride = prefs)
  }

  private fun waitUntil(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!predicate() && System.currentTimeMillis() < deadline) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(20)
    }
  }

  @Test
  fun `sandboxTerminalClient isolates lines history and exit codes per project`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("term_iso"), ioDispatcher = dispatcher)
    val client = SandboxTerminalClient(fileRepo, dispatcher = dispatcher)

    client.setActiveProject("proj-one")
    client.executeCommand(projectId = "proj-one", command = "echo one", workingDir = "/root/projects/proj-one")
    val oneLines = client.observeTerminalStream().value
    val oneHistory = client.observeCommandHistory().value
    assertTrue(oneLines.any { it.text.contains("echo one") })
    assertEquals(listOf("echo one"), oneHistory)

    client.setActiveProject("proj-two")
    assertTrue(client.observeTerminalStream().value.isEmpty())
    assertTrue(client.observeCommandHistory().value.isEmpty())

    client.executeCommand(projectId = "proj-two", command = "echo two", workingDir = "/root/projects/proj-two")
    assertTrue(client.observeTerminalStream().value.any { it.text.contains("echo two") })
    assertFalse(client.observeTerminalStream().value.any { it.text.contains("echo one") })
    assertEquals(listOf("echo two"), client.observeCommandHistory().value)

    // Clearing terminal on proj-two must not erase proj-one
    client.clearTerminal()
    assertTrue(client.observeTerminalStream().value.isEmpty())

    client.setActiveProject("proj-one")
    assertTrue(client.observeTerminalStream().value.any { it.text.contains("echo one") })
    assertEquals(listOf("echo one"), client.observeCommandHistory().value)

    // Removing proj-one wipes its buffer cleanly
    client.clearWorkspaceState("proj-one")
    assertTrue(client.observeTerminalStream().value.isEmpty())
    assertTrue(client.observeCommandHistory().value.isEmpty())
  }

  @Test
  fun `switching workspaces isolates terminal chat files IDE and Git while keeping browser and notes shared`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "vm_isolation")
    val db = ShellPilotDatabase.createInMemory(app)
    try {
      val wsRoot = tempFolder.newFolder("vm_isolation_ws")
      val fileRepo = LocalWorkspaceFileRepository(wsRoot, ioDispatcher = Dispatchers.Unconfined)
      val gitClient =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = fileRepo,
          workspaceDao = db.workspaceDao(),
        )
      val gitAuth = GitHubAuthManager(vault, gitClient)
      val sbxClient = SandboxProviderClient(vault)
      val extClient = ExternalConnectorClient(vault)
      val sandbox = SandboxTerminalClient(fileRepo, dispatcher = Dispatchers.Unconfined, sandboxProviderClient = sbxClient)
      val market = MarketStreamEngine()
      val llm = LiveAgentLlmClient(vault, fileRepo)
      val wsRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = Dispatchers.Unconfined)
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

      waitUntil { vm.uiState.value.projects.any { it.id == "proj-api" } }
      val projApi = vm.uiState.value.projects.first { it.id == "proj-api" }

      // Populate proj-api with a file, IDE selection, terminal line, shared note, and shared browser URL
      vm.onEvent(MainUiEvent.CreateWorkspaceFile("api.kt", "fun api() = 1"))
      waitUntil { vm.uiState.value.fileNodes.any { it.path == "api.kt" } }
      vm.onEvent(MainUiEvent.OpenIdeFile("api.kt"))
      waitUntil { vm.uiState.value.selectedFilePreview?.path == "api.kt" }

      vm.onEvent(MainUiEvent.RunTerminalCommand("pwd"))
      waitUntil { vm.uiState.value.terminalLines.any { it.text.contains("pwd") } }

      vm.onEvent(MainUiEvent.CreateWorkspaceNote(title = "Shared Notes", topic = "Architecture"))
      waitUntil { vm.uiState.value.notes.any { it.title == "Shared Notes" } }
      val createdNote = vm.uiState.value.notes.first { it.title == "Shared Notes" }
      vm.onEvent(MainUiEvent.SaveWorkspaceNote(createdNote.copy(content = "Global architectural notes")))
      waitUntil {
        vm.uiState.value.notes.any { it.id == createdNote.id && it.content == "Global architectural notes" }
      }

      val activeBrowserTabId = vm.uiState.value.browserState.activeTabId
      vm.onEvent(MainUiEvent.BrowserNavigate("https://kotlinlang.org", activeBrowserTabId))
      waitUntil {
        vm.uiState.value.browserState.activeTab.currentUrl == "https://kotlinlang.org"
      }

      // Create second workspace
      vm.onEvent(MainUiEvent.CreateProject("worker-py", "develop", "python:3.12"))
      waitUntil {
        vm.uiState.value.activeProject.name == "worker-py" &&
          vm.uiState.value.messages.isNotEmpty()
      }
      val workerProject = vm.uiState.value.activeProject

      // Second workspace must have zero files from proj-api, empty recent IDE files, isolated terminal & chat
      assertFalse(vm.uiState.value.fileNodes.any { it.path == "api.kt" })
      assertTrue(vm.uiState.value.recentIdeFiles.isEmpty())
      assertNull(vm.uiState.value.selectedFilePreview)
      assertFalse(vm.uiState.value.terminalLines.any { it.text.contains("pwd") })
      assertTrue(vm.uiState.value.messages.any { it.body.contains("worker-py") })

      // Global Browser and Notes stay intact across the new workspace
      assertEquals("https://kotlinlang.org", vm.uiState.value.browserState.activeTab.currentUrl)
      assertTrue(
        vm.uiState.value.notes.any {
          it.id == createdNote.id && it.content == "Global architectural notes"
        }
      )

      // Create a distinct file and terminal line in worker-py
      vm.onEvent(MainUiEvent.CreateWorkspaceFile("worker.py", "print('ok')"))
      vm.onEvent(MainUiEvent.RunTerminalCommand("ls"))
      waitUntil {
        vm.uiState.value.fileNodes.any { it.path == "worker.py" } &&
          vm.uiState.value.terminalLines.any { it.text.contains("ls") }
      }

      // Switch back to proj-api on IDE tab
      vm.onEvent(MainUiEvent.SelectTab(WorkspaceTab.IDE))
      vm.onEvent(MainUiEvent.SelectProject(projApi))
      waitUntil {
        vm.uiState.value.activeProject.id == "proj-api" &&
          vm.uiState.value.fileNodes.any { it.path == "api.kt" } &&
          vm.uiState.value.selectedFilePreview?.path == "api.kt"
      }

      assertFalse(vm.uiState.value.fileNodes.any { it.path == "worker.py" })
      assertTrue(vm.uiState.value.terminalLines.any { it.text.contains("pwd") })
      assertFalse(vm.uiState.value.terminalLines.any { it.text.contains("ls") })
      assertEquals("https://kotlinlang.org", vm.uiState.value.browserState.activeTab.currentUrl)
      assertTrue(
        vm.uiState.value.notes.any {
          it.id == createdNote.id && it.content == "Global architectural notes"
        }
      )
      assertTrue(workerProject.id != "proj-api")
    } finally {
      db.close()
    }
  }

  @Test
  fun `projectGitCliService parses porcelain v1 status with staged unstaged untracked and ahead behind`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "git_parse")
    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("git_parse_ws"))
    val service = ProjectGitCliService(fileRepo, vault, { null })

    val raw =
      """
      ## feature/git-ui...origin/feature/git-ui [ahead 2, behind 1]
      M  src/Main.kt
      A  src/NewFile.kt
       M README.md
      MM config.json
       D old.txt
      R  old_name.kt -> src/Renamed.kt
      ?? scratch.log
      """.trimIndent()

    val parsed = service.parsePorcelainStatus(raw, "main")
    assertEquals("feature/git-ui", parsed.branch)
    assertEquals(2, parsed.aheadCount)
    assertEquals(1, parsed.behindCount)
    assertEquals(7, parsed.changes.size)

    val byPath = parsed.changes.associateBy { it.path }
    assertTrue(byPath["src/Main.kt"]!!.staged && !byPath["src/Main.kt"]!!.unstaged)
    assertEquals(GitFileChangeStatus.ADDED, byPath["src/NewFile.kt"]!!.status)
    assertTrue(!byPath["README.md"]!!.staged && byPath["README.md"]!!.unstaged)
    assertTrue(byPath["config.json"]!!.staged && byPath["config.json"]!!.unstaged)
    assertEquals(GitFileChangeStatus.DELETED, byPath["old.txt"]!!.status)
    assertEquals(GitFileChangeStatus.RENAMED, byPath["src/Renamed.kt"]!!.status)
    assertEquals(GitFileChangeStatus.UNTRACKED, byPath["scratch.log"]!!.status)
  }

  @Test
  fun `gitHubRepositoryClient computes local diff fallback and discards modified files`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "git_diff_fallback")
    val db = ShellPilotDatabase.createInMemory(app)
    try {
      val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("git_diff_ws"), ioDispatcher = dispatcher)
      val client =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = fileRepo,
          ioDispatcher = dispatcher,
          workspaceDao = db.workspaceDao(),
        )

      fileRepo.ensureProjectInitialized("proj-api")
      fileRepo.writeFile("proj-api", "src/app.ts", "const v = 1;\n").getOrThrow()
      db.workspaceDao()
        .insertBaselines(
          listOf(
            GitBaselineEntity(
              projectId = "proj-api",
              relativePath = "src/app.ts",
              contentText = "const v = 1;\n",
            )
          )
        )

      fileRepo.writeFile("proj-api", "src/app.ts", "const v = 2;\n").getOrThrow()

      val diff = client.loadFileDiff("proj-api", "src/app.ts", staged = false).getOrThrow()
      assertTrue(diff.contains("-const v = 1;"))
      assertTrue(diff.contains("+const v = 2;"))

      client.discardFileChanges("proj-api", "src/app.ts").getOrThrow()
      val restored = fileRepo.readFile("proj-api", "src/app.ts").getOrThrow()
      assertEquals("const v = 1;\n", restored)
    } finally {
      db.close()
    }
  }

  @Test
  fun `pages switcher displays all 9 cards including Git and floating Pages icon opens switcher`() {
    val captured = mutableListOf<MainUiEvent>()
    var state by
      mutableStateOf(
        MainUiState(
          activeProject = sampleProject,
          projects = listOf(sampleProject),
          browserState = BrowserState(),
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        MainScreen(
          uiState = state,
          onEvent = { ev ->
            captured.add(ev)
            if (ev is MainUiEvent.SelectTab) {
              state = state.copy(activeTab = ev.tab)
            }
          },
        )
      }
    }

    composeRule.onNodeWithTag("pages_switcher_fab").assertIsDisplayed().performClick()
    composeRule.onNodeWithTag("pages_switcher_overlay").assertIsDisplayed()

    composeRule.onNodeWithTag("page_card_agent").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_terminal").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_files").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_ide").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_git").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_browser").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_notes").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_private_space").assertIsDisplayed()
    composeRule.onNodeWithTag("page_card_teams").assertIsDisplayed()

    composeRule.onNodeWithTag("page_card_git").performClick()
    assertTrue(captured.contains(MainUiEvent.SelectTab(WorkspaceTab.GIT)))
    composeRule.onNodeWithTag("git_workspace_pane").assertIsDisplayed()
    composeRule.onNodeWithTag("sidebar_menu_button").assertDoesNotExist()
  }

  @Test
  fun `git workspace pane supports init changes diff inspection commit and history`() {
    var initClicked = false
    var stagedAll = false
    var selectedDiffPath: String? = null
    var committedMessage: String? = null

    var gitState by
      mutableStateOf(
        GitWorkspaceSyncState(
          branch = "main",
          isGitRepoInitialized = false,
          isLocalGitAvailable = true,
        )
      )

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        GitWorkspacePane(
          project = sampleProject,
          gitSyncState = gitState,
          gitHubAuthState = GitHubAuthState.SignedOut,
          onRefreshStatus = {},
          onInitRepo = { initClicked = true },
          onConfigureRemote = {},
          onSelectDiff = { path, _ ->
            selectedDiffPath = path
            gitState =
              gitState.copy(
                selectedDiffPath = path,
                selectedDiffText = "--- a/$path\n+++ b/$path\n@@ -1 +1 @@\n-old\n+new",
              )
          },
          onClearDiff = { gitState = gitState.copy(selectedDiffPath = null, selectedDiffText = null) },
          onStageFile = {},
          onStageAll = { stagedAll = true },
          onUnstageFile = {},
          onDiscardFile = {},
          onCommitChanges = { msg, _ -> committedMessage = msg },
          onPullChanges = {},
          onPushChanges = {},
          onFetchRemote = {},
          onCheckoutBranch = { _, _ -> },
          onOpenGitHubRepoPicker = {},
          onOpenBranchPrSheet = {},
        )
      }
    }

    composeRule.onNodeWithTag("git_init_repo_button").assertIsDisplayed().performClick()
    assertTrue(initClicked)

    gitState =
      GitWorkspaceSyncState(
        branch = "main",
        remoteUrl = "https://github.com/acme/edge-gateway-ts.git",
        isGitRepoInitialized = true,
        isLocalGitAvailable = true,
        changes =
          listOf(
            GitFileChange("src/index.ts", GitFileChangeStatus.MODIFIED, staged = false, unstaged = true)
          ),
        commits =
          listOf(
            GitCommitSummary("abcdef123456", "abcdef1", "Ada", "2h ago", "Initial gateway setup")
          ),
      )
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("git_stage_all_button").assertIsDisplayed().performClick()
    assertTrue(stagedAll)

    composeRule.onNodeWithTag("git_change_row_src/index.ts").assertIsDisplayed().performClick()
    assertEquals("src/index.ts", selectedDiffPath)
    composeRule.onNodeWithTag("git_diff_viewer").assertIsDisplayed()

    composeRule.onNodeWithTag("git_commit_message_input").performTextInput("feat: harden auth")
    composeRule.onNodeWithTag("git_commit_button").performClick()
    assertEquals("feat: harden auth", committedMessage)

    composeRule.onNodeWithTag("git_tab_commits").performClick()
    composeRule.onNodeWithTag("git_commit_row_abcdef1").assertIsDisplayed()
    composeRule.onNodeWithText("Initial gateway setup").assertIsDisplayed()
  }

  @Test
  fun `deriveProjectNameFromPrompt extracts crisp slug and skips stop words`() {
    val name1 = deriveProjectNameFromPrompt("Please build a fast Weather Tracker app with Kotlin")
    assertEquals("fast-weather-tracker", name1)

    val name2 = deriveProjectNameFromPrompt("Create a nextjs-landing-page")
    assertEquals("nextjs-landing-page", name2)

    val name3 = deriveProjectNameFromPrompt("   ")
    assertTrue(name3.startsWith("project-"))
  }

  @Test
  fun `nextUntitledWorkspaceName generates sequential untitled names`() {
    assertEquals("Untitled", nextUntitledWorkspaceName(emptyList()))
    assertEquals("Untitled 2", nextUntitledWorkspaceName(listOf("Untitled")))
    assertEquals("Untitled 3", nextUntitledWorkspaceName(listOf("Untitled", "Untitled 2")))
    assertEquals("Untitled", nextUntitledWorkspaceName(listOf("project-a", "project-b")))
  }

  @Test
  fun `GitHubWorkspaceHubSheet renders tabs and triggers events`() {
    var dismissed = false
    var lastEvent: MainUiEvent? = null

    composeRule.setContent {
      ShellPilotTheme {
        GitHubWorkspaceHubSheet(
          gitHubAuthState = GitHubAuthState.SignedOut,
          repos = emptyList(),
          isLoadingRepos = false,
          isCreatingRepo = false,
          isCloningRepo = false,
          activeProject = sampleProject,
          initialTab = 1,
          onEvent = { lastEvent = it },
          onDismiss = { dismissed = true },
        )
      }
    }

    composeRule.onNodeWithTag("github_workspace_hub_sheet").assertIsDisplayed()
    composeRule.onNodeWithTag("github_hub_tab_clone").assertIsDisplayed()
    composeRule.onNodeWithTag("github_hub_clone_url_input").assertIsDisplayed()
    composeRule.onNodeWithTag("github_hub_clone_url_input").performTextInput("torvalds/linux")
    composeRule.onNodeWithTag("github_hub_clone_submit_button").assertIsDisplayed().performClick()

    assertTrue(lastEvent is MainUiEvent.CloneGitHubRepository)
    val cloneEvent = lastEvent as MainUiEvent.CloneGitHubRepository
    assertEquals("torvalds/linux", cloneEvent.repoUrlOrSlug)

    composeRule.onNodeWithTag("github_hub_close_button").performClick()
    assertTrue(dismissed)
  }
}
