package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import com.shellpilot.app.presentation.shell.components.DiffApprovalSheet
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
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
@Config(sdk = [36], qualifiers = "w420dp-h900dp")
@OptIn(ExperimentalCoroutinesApi::class)
class AgentPermissionOptimizationTest {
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

  @Test
  fun `diffApprovalSheet hides code by default exposes 4 actions and paginates large diff on Show Details`() {
    val largeOld = (1..240).joinToString("\n") { "val line$it = $it" }
    val largeNew = (1..240).joinToString("\n") { "val line$it = ${it * 2}" }
    val largeWrite =
      AgentToolCall.WriteFile(
        id = "w-large",
        path = "src/LargeConfig.kt",
        originalContent = largeOld,
        proposedContent = largeNew,
        diffPreview = emptyList(),
        summary = "Update 240 configuration constants",
        approvalStatus = ApprovalStatus.PENDING_APPROVAL,
      )

    val decisions = mutableListOf<HitlDecision>()

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        DiffApprovalSheet(
          toolCall = largeWrite,
          onResolveDecision = { decisions.add(it) },
          onDismiss = {},
        )
      }
    }

    // Default view shows lightweight summary & all 4 actions, but does NOT render diff viewer
    composeRule.onNodeWithTag("hitl_summary_card").assertIsDisplayed()
    composeRule.onNodeWithText("Agent wants to modify 1 file").assertIsDisplayed()
    composeRule.onNodeWithTag("unified_diff_viewer").assertDoesNotExist()
    composeRule.onNodeWithTag("hitl_approve_button").assertIsDisplayed()
    composeRule.onNodeWithTag("hitl_reject_button").assertIsDisplayed()
    composeRule.onNodeWithTag("hitl_auto_allow_session_button").assertIsDisplayed()
    composeRule.onNodeWithTag("hitl_always_allow_button").assertIsDisplayed()

    // Clicking Accept directly works without opening details
    composeRule.onNodeWithTag("hitl_approve_button").performClick()
    assertEquals(listOf(HitlDecision.Approve), decisions)

    // Clicking Show Details lazily computes and paginates the large diff
    composeRule.onNodeWithTag("hitl_show_details_toggle").performClick()
    composeRule.waitUntil(timeoutMillis = 3000L) {
      composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag("unified_diff_viewer"))
        .fetchSemanticsNodes()
        .isNotEmpty()
    }
    composeRule.onNodeWithTag("unified_diff_viewer").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("diff_pagination_bar").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("unified_diff_list").performScrollTo().assertIsDisplayed()

    // Clicking Auto-allow this session & Always allow emit their respective decisions
    composeRule.onNodeWithTag("hitl_auto_allow_session_button").performClick()
    composeRule.onNodeWithTag("hitl_always_allow_button").performClick()
    composeRule.onNodeWithTag("hitl_reject_button").performClick()
    assertEquals(
      listOf(
        HitlDecision.Approve,
        HitlDecision.AutoAllowSession,
        HitlDecision.AlwaysAllow,
        HitlDecision.Reject(""),
      ),
      decisions,
    )
  }

  @Test
  fun `unifiedDiffGenerator handles huge diffs safely without OOM`() {
    val oldHuge = (1..2500).joinToString("\n") { "old_$it" }
    val newHuge = (1..2500).joinToString("\n") { "new_$it" }
    val diff = UnifiedDiffGenerator.computeDiff(oldHuge, newHuge, "huge.txt")
    assertEquals(2500, diff.removedCount)
    assertEquals(2500, diff.addedCount)
    assertTrue(diff.lines.isNotEmpty())
  }

  @Test
  fun `orchestrator autoAllowSession approves subsequent actions until reset`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_session_auto"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    val executor = FileToolExecutor(repo)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = executor,
        stepDelayMs = 0L,
        dispatcher = dispatcher,
      )

    // First task: user selects AutoAllowSession on first HITL prompt -> second tool (RunCommand) runs automatically
    orchestrator.startTask(sampleProject, "Harden jwt_guard.ts and run test")
    val pending =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
          as AgentLoopState.AwaitingApproval
      }
    orchestrator.submitApprovalDecision(pending.toolCall.id, HitlDecision.AutoAllowSession)

    withTimeout(3000) {
      orchestrator.loopState.first { it is AgentLoopState.Completed }
    }
    assertTrue(orchestrator.autoAllowSession.value)

    // Second task in same session: runs without prompting
    orchestrator.startTask(sampleProject, "Update README.md")
    withTimeout(3000) {
      orchestrator.loopState.first { it is AgentLoopState.Completed }
    }

    // Ending/resetting session disables session auto-allow
    orchestrator.resetSessionAutoAllow()
    assertFalse(orchestrator.autoAllowSession.value)

    orchestrator.startTask(sampleProject, "Update jwt_guard.ts again")
    val nextPending =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
      }
    assertTrue(nextPending is AgentLoopState.AwaitingApproval)
    orchestrator.abort()
  }

  @Test
  fun `mainViewModel persists AlwaysAllow across instances and clears session auto-allow on clear chat`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val db = ShellPilotDatabase.createInMemory(app)
      val prefsRepo = UserPreferencesRepository.create(app)
      prefsRepo.setAlwaysAllowAgentChanges(false)

      fun buildVm(wsName: String): MainViewModel {
        val vaultPrefs = app.getSharedPreferences("perm_test_$wsName", Context.MODE_PRIVATE)
        vaultPrefs.edit().clear().commit()
        val vault = SecureKeyVault(app, Dispatchers.IO, preferencesOverride = vaultPrefs)
        val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder(wsName), Dispatchers.IO)
        val gitClient = GitHubRepositoryClient(vault, fileRepo, workspaceDao = db.workspaceDao())
        val gitAuth = GitHubAuthManager(app, vault, gitClient)
        val sandbox = SandboxTerminalClient(fileRepo, Dispatchers.IO, simulatedChunkDelayMs = 0L)
        val market = MarketStreamEngine()
        val llmClient = LiveAgentLlmClient(vault, fileRepo, OkHttpClient(), Dispatchers.IO)
        val workspaceRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo)
        val orchestrator =
          AgentOrchestrator(
            fileRepository = fileRepo,
            toolExecutor = FileToolExecutor(fileRepo, sandbox, market, gitClient),
            initialMessages = workspaceRepo.getInitialMessages(),
            stepDelayMs = 0L,
            llmClient = null,
            sandboxTransport = sandbox,
          )
        return MainViewModel(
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
      }

      try {
        val vm1 = buildVm("ws_perm_1")
        waitUntil { vm1.uiState.value.keySlots.isNotEmpty() }

        // Session auto-allow turns on and resets on ClearConversation
        vm1.onEvent(MainUiEvent.SetSessionAutoAllow(true))
        waitUntil { vm1.uiState.value.isSessionAutoAllowEnabled }
        vm1.onEvent(MainUiEvent.ClearConversation)
        waitUntil { !vm1.uiState.value.isSessionAutoAllowEnabled }

        // Always allow persists in DataStore and restores on fresh ViewModel instance
        vm1.onEvent(MainUiEvent.SubmitHitlDecision("any", HitlDecision.AlwaysAllow))
        waitUntil {
          vm1.uiState.value.isAlwaysAllowEnabled &&
            runBlocking { prefsRepo.preferencesFlow.first().alwaysAllowAgentChanges }
        }

        val vm2 = buildVm("ws_perm_2")
        waitUntil { vm2.uiState.value.isAlwaysAllowEnabled }
        assertTrue(vm2.uiState.value.isAlwaysAllowEnabled)

        // Turning off persistent AlwaysAllow updates DataStore back to false
        vm2.onEvent(MainUiEvent.SetAlwaysAllow(false))
        waitUntil {
          !vm2.uiState.value.isAlwaysAllowEnabled &&
            !runBlocking { prefsRepo.preferencesFlow.first().alwaysAllowAgentChanges }
        }
      } finally {
        prefsRepo.setAlwaysAllowAgentChanges(false)
        db.close()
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
