package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.DiffLine
import com.shellpilot.app.domain.model.DiffLineType
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.WebSearchResult
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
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
@Config(sdk = [34])
@OptIn(ExperimentalCoroutinesApi::class)
class WorkspacePersistenceAndEventsTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `persistentWorkspaceRepository creates renames and deletes workspaces with directory cleanup`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val db = ShellPilotDatabase.createInMemory(app)
      try {
        val workspacesRoot = tempFolder.newFolder("workspaces_crud")
        val fileRepo = LocalWorkspaceFileRepository(workspacesRoot, ioDispatcher = dispatcher)
        val repo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = dispatcher)

        val seeded = repo.ensureSeeded()
        assertEquals(1, seeded.size)
        assertEquals("proj-api", seeded.first().id)

        // Guardrail: cannot delete last workspace
        assertTrue(repo.deleteProject("proj-api").isFailure)

        val created = repo.createProject("billing-api", "develop", "python:3.12").getOrThrow()
        assertEquals("billing-api", created.name)
        assertEquals("develop", created.branch)
        assertEquals("python:3.12", created.sandboxImage)
        assertTrue(File(workspacesRoot, created.id).isDirectory)
        assertTrue(File(workspacesRoot, created.id).listFiles().isNullOrEmpty())

        // Reloading an empty workspace must not re-add placeholder files
        fileRepo.ensureProjectInitialized(created.id)
        assertTrue(File(workspacesRoot, created.id).listFiles().isNullOrEmpty())

        assertTrue(repo.renameProject(created.id, "billing-core").isSuccess)
        val renamed = repo.observeProjects().first().first { it.id == created.id }
        assertEquals("billing-core", renamed.name)

        assertTrue(repo.deleteProject(created.id).isSuccess)
        assertFalse(File(workspacesRoot, created.id).exists())
        assertEquals(1, repo.observeProjects().first().size)
      } finally {
        db.close()
      }
    }

  @Test
  fun `per-project AgentMessage and AgentToolCall serialization roundtrips cleanly`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val db = ShellPilotDatabase.createInMemory(app)
    try {
      val fileRepo =
        LocalWorkspaceFileRepository(tempFolder.newFolder("workspaces_msgs"), ioDispatcher = dispatcher)
      val repo1 = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = dispatcher)
      repo1.ensureSeeded()
      val second = repo1.createProject("mobile-ui", "main", "ubuntu:24.04").getOrThrow()

      val writeTool =
        AgentToolCall.WriteFile(
          id = "tool-write-1",
          path = "src/index.ts",
          originalContent = "old",
          proposedContent = "new",
          summary = "Update handler",
          diffPreview = listOf(DiffLine("1", DiffLineType.ADDED, "new")),
          approvalStatus = ApprovalStatus.APPROVED,
        )
      val cmdTool =
        AgentToolCall.RunCommand(
          id = "tool-cmd-2",
          command = "npm test",
          workingDir = "/workspace/edge-gateway-ts",
          sandboxTarget = "node:22-alpine",
          approvalStatus = ApprovalStatus.APPROVED,
        )
      val gitTool =
        AgentToolCall.GitSync(
          id = "tool-git-3",
          action = GitSyncAction.PUSH,
          repoFullName = "acme/gateway",
          branch = "main",
          commitMessage = "Ship fix",
          changedFiles = listOf("src/index.ts"),
          diffSummary = "1 file",
          approvalStatus = ApprovalStatus.REJECTED,
        )
      val messagesForApi =
        listOf(
          AgentMessage(id = "m1", isAgent = false, timestamp = "10:00", body = "Harden gateway"),
          AgentMessage(
            id = "m2",
            isAgent = true,
            timestamp = "10:01",
            body = "Executed 3 tools",
            toolCalls = listOf(writeTool, cmdTool, gitTool),
            toolResults =
              listOf(
                ToolExecutionResult(
                  toolCallId = "tool-write-1",
                  toolName = "write_file",
                  success = true,
                  jsonPayload = """{"bytes":3}""",
                  summary = "Wrote src/index.ts",
                )
              ),
            webSources =
              listOf(
                WebSearchResult(
                  title = "TypeScript guide",
                  url = "https://www.typescriptlang.org/docs/",
                  description = "Official language documentation.",
                )
              ),
          ),
        )

      repo1.saveMessages("proj-api", messagesForApi)

      // Fresh repository instance simulates app cold restart
      val repo2 = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = dispatcher)
      val restoredApi = repo2.loadMessages("proj-api", "edge-gateway-ts")
      val restoredSecond = repo2.loadMessages(second.id, second.name)

      assertEquals(2, restoredApi.size)
      assertEquals(3, restoredApi[1].toolCalls.size)
      assertEquals(ApprovalStatus.APPROVED, restoredApi[1].toolCalls[0].approvalStatus)
      assertTrue(restoredApi[1].toolCalls[1] is AgentToolCall.RunCommand)
      assertTrue(restoredApi[1].toolCalls[2] is AgentToolCall.GitSync)
      assertEquals("Wrote src/index.ts", restoredApi[1].toolResults.first().summary)
      assertEquals("TypeScript guide", restoredApi[1].webSources.single().title)
      assertEquals("https://www.typescriptlang.org/docs/", restoredApi[1].webSources.single().url)

      // Separate workspace stays isolated with its own default welcome message
      assertEquals(1, restoredSecond.size)
      assertTrue(restoredSecond.first().body.contains("mobile-ui"))
    } finally {
      db.close()
    }
  }

  @Test
  fun `workspace chats keep independent histories while sharing the same workspace`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val db = ShellPilotDatabase.createInMemory(app)
    try {
      val fileRepo =
        LocalWorkspaceFileRepository(tempFolder.newFolder("workspaces_chat_isolation"), ioDispatcher = dispatcher)
      val repo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = dispatcher)
      repo.ensureSeeded()
      val firstChatId = "chat-default-proj-api"
      repo.saveChatMessages(
        workspaceId = "proj-api",
        chatId = firstChatId,
        messages =
          listOf(
            AgentMessage(id = "user-a", isAgent = false, timestamp = "10:00", body = "First thread"),
            AgentMessage(id = "assistant-a", isAgent = true, timestamp = "10:01", body = "First answer"),
          ),
      )

      val secondChat = repo.createChat("proj-api", "edge-gateway-ts").getOrThrow()
      val firstChatMessages =
        repo.loadMessagesForChat("proj-api", firstChatId, "edge-gateway-ts")
      val secondChatMessages =
        repo.loadMessagesForChat("proj-api", secondChat.id, "edge-gateway-ts")

      assertEquals("proj-api", secondChat.workspaceId)
      assertEquals(2, repo.loadWorkspaceChats("proj-api", "edge-gateway-ts").size)
      assertEquals(listOf("First thread", "First answer"), firstChatMessages.map { it.body })
      assertTrue(secondChatMessages.single().body.contains("edge-gateway-ts"))
    } finally {
      db.close()
    }
  }

  @Test
  fun `message checkpoints update only changed rows and remove deleted messages`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val db = ShellPilotDatabase.createInMemory(app)
    try {
      val fileRepo =
        LocalWorkspaceFileRepository(tempFolder.newFolder("workspaces_message_delta"), ioDispatcher = dispatcher)
      val repo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = dispatcher)
      repo.ensureSeeded()
      val original =
        listOf(
          AgentMessage(id = "user-1", isAgent = false, timestamp = "10:00", body = "First prompt"),
          AgentMessage(id = "agent-1", isAgent = true, timestamp = "10:01", body = "First answer"),
        )
      repo.saveMessages("proj-api", original)

      val updated =
        original + AgentMessage(
          id = "user-2",
          isAgent = false,
          timestamp = "10:02",
          body = "Follow-up prompt",
        )
      assertTrue(repo.saveMessageChanges("proj-api", original, updated))
      assertEquals(listOf("First prompt", "First answer", "Follow-up prompt"), repo.loadMessages("proj-api", "edge-gateway-ts").map { it.body })
      assertFalse(repo.saveMessageChanges("proj-api", updated, updated))

      val shortened = updated.drop(1)
      assertTrue(repo.saveMessageChanges("proj-api", updated, shortened))
      assertEquals(shortened.map { it.body }, repo.loadMessages("proj-api", "edge-gateway-ts").map { it.body })
    } finally {
      db.close()
    }
  }

  @Test
  fun `gitHubRepositoryClient restores repo binding and file baselines across fresh instances`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val db = ShellPilotDatabase.createInMemory(app)
      val server = MockWebServer()
      server.start()
      try {
        val prefs = app.getSharedPreferences("workspace_git_vault", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val vault = SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
        vault.storeKey(SecureKeyVault.ALIAS_GITHUB_PAT, "ghp_test_token_123456".toCharArray())

        val fileRepo =
          LocalWorkspaceFileRepository(
            tempFolder.newFolder("workspaces_git_persist"),
            ioDispatcher = dispatcher,
          )
        val workspaceRepo =
          PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, ioDispatcher = dispatcher)
        workspaceRepo.ensureSeeded()

        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .setBody(
              """{"tree":[{"path":"app.ts","type":"blob","size":16}]}"""
            )
        )
        server.enqueue(
          MockResponse().setResponseCode(200).setBody("export const v = 1;")
        )

        val baseUrl = server.url("/").toString().trimEnd('/')
        val clientBeforeRestart =
          GitHubRepositoryClient(
            keyVault = vault,
            fileRepository = fileRepo,
            okHttpClient = OkHttpClient(),
            apiBaseUrl = baseUrl,
            ioDispatcher = dispatcher,
            workspaceDao = db.workspaceDao(),
          )

        val pulledCount =
          clientBeforeRestart
            .pullRepositoryIntoWorkspace("proj-api", "acme/demo-repo", "main")
            .getOrThrow()
        assertEquals(1, pulledCount)

        // Modify pulled file and add a new untracked file
        fileRepo.writeFile("proj-api", "app.ts", "export const v = 2;").getOrThrow()
        fileRepo.writeFile("proj-api", "notes.md", "local notes").getOrThrow()

        // Fresh GitHubRepositoryClient with empty in-memory maps simulates cold restart
        val clientAfterRestart =
          GitHubRepositoryClient(
            keyVault = vault,
            fileRepository = fileRepo,
            okHttpClient = OkHttpClient(),
            apiBaseUrl = baseUrl,
            ioDispatcher = dispatcher,
            workspaceDao = db.workspaceDao(),
          )

        val restoredStatus = clientAfterRestart.inspectWorkspaceStatus("proj-api").getOrThrow()
        assertEquals("acme/demo-repo", restoredStatus.boundRepoFullName)
        assertTrue("app.ts" in restoredStatus.modifiedFiles)
        assertTrue("notes.md" in restoredStatus.addedFiles)
      } finally {
        server.shutdown()
        db.close()
      }
    }

  @Test
  fun `userPreferencesRepository defaults telemetry off and persists settings`() = runTest {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val prefsRepo = UserPreferencesRepository.create(app)

    val initial = prefsRepo.preferencesFlow.first()
    assertFalse(initial.isMarketTelemetryEnabled)
    assertEquals(ThemeMode.SYSTEM, initial.themeMode)

    prefsRepo.setThemeMode(ThemeMode.DARK)
    prefsRepo.setActiveProjectId("ws-custom")
    prefsRepo.setSandboxWssUrl("wss://runner.example.com/exec")
    prefsRepo.setMarketTelemetryEnabled(true)
    prefsRepo.setFloatingSwitcherPosition(0.25f, 0.75f)

    val updated = prefsRepo.preferencesFlow.first()
    assertEquals(ThemeMode.DARK, updated.themeMode)
    assertEquals("ws-custom", updated.activeProjectId)
    assertEquals("wss://runner.example.com/exec", updated.sandboxWssUrl)
    assertTrue(updated.isMarketTelemetryEnabled)
    assertEquals(0.25f, updated.floatingSwitcherXFraction, 0.001f)
    assertEquals(0.75f, updated.floatingSwitcherYFraction, 0.001f)
  }

  @Test
  fun `mainViewModel workspace events create workspace save file clear chat and toggle telemetry`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vm = MainViewModel(app)

    assertFalse(vm.uiState.value.isMarketTelemetryEnabled)

    vm.onEvent(MainUiEvent.CreateWorkspaceFile("notes.txt", "v1"))
    waitUntil { vm.uiState.value.selectedFilePreview?.content == "v1" }

    vm.onEvent(MainUiEvent.SaveWorkspaceFile("notes.txt", "v2"))
    waitUntil { vm.uiState.value.selectedFilePreview?.content == "v2" }
    assertEquals("v2", vm.uiState.value.selectedFilePreview?.content)

    vm.onEvent(MainUiEvent.SetMarketTelemetryEnabled(true))
    assertTrue(vm.uiState.value.isMarketTelemetryEnabled)

    vm.onEvent(MainUiEvent.CreateProject("workspace-app", "main", "node:22-alpine"))
    waitUntil { vm.uiState.value.activeProject.name == "workspace-app" }
    assertEquals("workspace-app", vm.uiState.value.activeProject.name)

    vm.onEvent(MainUiEvent.ClearConversation)
    waitUntil {
      vm.uiState.value.messages.singleOrNull()?.body?.contains("Conversation cleared") == true
    }
    assertEquals(1, vm.uiState.value.messages.size)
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
