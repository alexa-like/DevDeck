package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.GitHubBranch
import com.shellpilot.app.domain.model.GitHubPullRequest
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.presentation.shell.components.GitHubBranchPrSheet
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class GitHubBranchAndPrTest {
  @get:Rule val tempFolder = TemporaryFolder()
  @get:Rule val composeRule = createComposeRule()

  private val sampleProject =
    ProjectContext(
      id = "proj-git-pr",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/edge-gateway-ts",
    )

  private fun createVault(app: Application, name: String): SecureKeyVault {
    val prefs = app.getSharedPreferences("test_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, preferencesOverride = prefs)
  }

  @Test
  fun `gitHubRepositoryClient listBranches and createBranch operate correctly`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createVault(app, "branch_test")
    vault.storeKey(SecureKeyVault.ALIAS_GITHUB_PAT, "ghp_mock_token_999".toCharArray())

    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_branch"), dispatcher)
    fileRepo.ensureProjectInitialized(sampleProject.id)

    val server = MockWebServer()
    server.start()

    try {
      // 1. listBranches mock response
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """
            [
              {"name": "main", "commit": {"sha": "sha_main_123"}, "protected": true},
              {"name": "feature/auth", "commit": {"sha": "sha_auth_456"}, "protected": false}
            ]
            """.trimIndent()
          )
      )

      // 2. createBranch mock: lookup source branch SHA then POST git ref
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("""{"name": "main", "commit": {"sha": "sha_main_123"}}""")
      )
      server.enqueue(
        MockResponse()
          .setResponseCode(201)
          .setBody("""{"ref": "refs/heads/feature/jwt-guard", "object": {"sha": "sha_main_123"}}""")
      )

      val client =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = fileRepo,
          okHttpClient = OkHttpClient(),
          apiBaseUrl = server.url("/").toString(),
          ioDispatcher = dispatcher,
        )

      // Test listBranches
      val branchesRes = client.listBranches("acme/gateway")
      assertTrue(branchesRes.isSuccess)
      val branches = branchesRes.getOrThrow()
      assertEquals(2, branches.size)
      assertEquals("main", branches[0].name)
      assertEquals("sha_main_123", branches[0].sha)
      assertTrue(branches[0].isProtected)
      assertTrue(branches[0].isDefault)

      assertEquals("feature/auth", branches[1].name)
      assertFalse(branches[1].isProtected)

      // Test createBranch
      val createRes = client.createBranch("acme/gateway", "feature/jwt-guard", "main")
      assertTrue(createRes.isSuccess)
      val created = createRes.getOrThrow()
      assertEquals("feature/jwt-guard", created.name)
      assertEquals("sha_main_123", created.sha)
      assertFalse(created.isProtected)

      // Validate name validations
      assertTrue(client.createBranch("acme/gateway", "", "main").isFailure)
      assertTrue(client.createBranch("acme/gateway", "invalid branch name", "main").isFailure)
    } finally {
      runCatching { server.shutdown() }
    }
  }

  @Test
  fun `gitHubRepositoryClient listPullRequests and createPullRequest operate correctly`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createVault(app, "pr_test")
    vault.storeKey(SecureKeyVault.ALIAS_GITHUB_PAT, "ghp_mock_token_999".toCharArray())

    val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_pr"), dispatcher)
    fileRepo.ensureProjectInitialized(sampleProject.id)

    val server = MockWebServer()
    server.start()

    try {
      // 1. listPullRequests mock response
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """
            [
              {
                "number": 42,
                "title": "Harden JWT guard verification",
                "body": "Fixes missing kid vulnerability",
                "html_url": "https://github.com/acme/gateway/pull/42",
                "state": "open",
                "draft": false,
                "user": {"login": "octocat"},
                "head": {"ref": "feature/jwt-guard"},
                "base": {"ref": "main"},
                "created_at": "2026-12-06T12:00:00Z"
              }
            ]
            """.trimIndent()
          )
      )

      // 2. createPullRequest mock response
      server.enqueue(
        MockResponse()
          .setResponseCode(201)
          .setBody(
            """
            {
              "number": 43,
              "title": "Add rate limiter middleware",
              "body": "Protects against brute force",
              "html_url": "https://github.com/acme/gateway/pull/43",
              "state": "open",
              "draft": true,
              "user": {"login": "octocat"},
              "head": {"ref": "feature/rate-limiter"},
              "base": {"ref": "main"},
              "created_at": "2026-12-06T13:00:00Z"
            }
            """.trimIndent()
          )
      )

      val client =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = fileRepo,
          okHttpClient = OkHttpClient(),
          apiBaseUrl = server.url("/").toString(),
          ioDispatcher = dispatcher,
        )

      // Test listPullRequests
      val prsRes = client.listPullRequests("acme/gateway", "open")
      assertTrue(prsRes.isSuccess)
      val prs = prsRes.getOrThrow()
      assertEquals(1, prs.size)
      assertEquals(42, prs[0].number)
      assertEquals("Harden JWT guard verification", prs[0].title)
      assertEquals("feature/jwt-guard", prs[0].headBranch)
      assertEquals("main", prs[0].baseBranch)
      assertEquals("octocat", prs[0].authorUsername)
      assertFalse(prs[0].isDraft)

      // Test createPullRequest
      val createPrRes =
        client.createPullRequest(
          repoFullName = "acme/gateway",
          title = "Add rate limiter middleware",
          body = "Protects against brute force",
          headBranch = "feature/rate-limiter",
          baseBranch = "main",
          isDraft = true,
        )
      assertTrue(createPrRes.isSuccess)
      val createdPr = createPrRes.getOrThrow()
      assertEquals(43, createdPr.number)
      assertEquals("Add rate limiter middleware", createdPr.title)
      assertTrue(createdPr.isDraft)

      // Validation
      assertTrue(client.createPullRequest("acme/gateway", "", "body", "feat", "main").isFailure)
      assertTrue(client.createPullRequest("acme/gateway", "title", "body", "", "main").isFailure)
    } finally {
      runCatching { server.shutdown() }
    }
  }

  @Test
  fun `gitHubBranchPrSheet renders branches and pull requests tabs and handles dialog actions`() {
    val sampleBranches =
      listOf(
        GitHubBranch(name = "main", sha = "1234567890", isProtected = true, isDefault = true),
        GitHubBranch(name = "feature/jwt-guard", sha = "abcdef1234", isProtected = false, isDefault = false),
      )

    val samplePRs =
      listOf(
        GitHubPullRequest(
          number = 101,
          title = "Enforce kid in JWT tokens",
          body = "Closes security gap in token parser",
          headBranch = "feature/jwt-guard",
          baseBranch = "main",
          htmlUrl = "https://github.com/acme/gateway/pull/101",
          state = "open",
          authorUsername = "staff-dev",
          createdAt = "2026-12-06",
          isDraft = false,
        )
      )

    val syncState =
      GitWorkspaceSyncState(
        boundRepoFullName = "acme/gateway",
        branch = "main",
        branches = sampleBranches,
        pullRequests = samplePRs,
      )

    var createdBranchName = ""
    var switchedBranchName = ""
    var createdPrTitle = ""

    composeRule.setContent {
      ShellPilotTheme(darkTheme = false) {
        GitHubBranchPrSheet(
          gitSyncState = syncState,
          isDraftingPrWithAi = false,
          lastAiPrDraft = null,
          onRefresh = {},
          onCreateBranch = { newB, _ -> createdBranchName = newB },
          onSwitchBranch = { switchedBranchName = it },
          onCreatePullRequest = { title, _, _, _, _ -> createdPrTitle = title },
          onDraftPrWithAi = { _, _ -> },
          onDismiss = {},
        )
      }
    }

    // 1. Verify branches tab content
    composeRule.onNodeWithTag("branch_pr_sheet").assertIsDisplayed()
    composeRule.onNodeWithText("main").assertIsDisplayed()
    composeRule.onNodeWithText("feature/jwt-guard").assertIsDisplayed()
    composeRule.onNodeWithTag("switch_branch_btn_feature/jwt-guard").assertIsDisplayed().performClick()
    assertEquals("feature/jwt-guard", switchedBranchName)

    // 2. Open Create Branch modal and submit
    composeRule.onNodeWithTag("new_branch_button").performClick()
    composeRule.onNodeWithTag("branch_name_input").performTextInput("feature/cors-fix")
    composeRule.onNodeWithTag("confirm_create_branch_button").performClick()
    assertEquals("feature/cors-fix", createdBranchName)

    // 3. Switch to Pull Requests tab
    composeRule.onNodeWithTag("pr_tab_button").performClick()
    composeRule.onNodeWithTag("pr_item_101").assertIsDisplayed()
    composeRule.onNodeWithText("Enforce kid in JWT tokens").assertIsDisplayed()

    // 4. Open Create PR modal and submit
    composeRule.onNodeWithTag("open_create_pr_modal_button").performClick()
    composeRule.onNodeWithTag("pr_title_input").performTextInput("feat: add health endpoint")
    composeRule.onNodeWithTag("submit_create_pr_button").performClick()
    assertEquals("feat: add health endpoint", createdPrTitle)
  }
}
