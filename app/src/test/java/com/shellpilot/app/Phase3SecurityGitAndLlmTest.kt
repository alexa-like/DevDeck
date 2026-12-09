package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.data.browser.BrowserPageDriver
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.BrowserToolPlugins
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class Phase3SecurityGitAndLlmTest {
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
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("test_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  @Test
  fun `secureKeyVault stores masks locks and zeroes transient char array`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "mask_lock", dispatcher)

    val secretChars = "sk-live-secret-9876".toCharArray()
    val storeRes = vault.storeKey(SecureKeyVault.ALIAS_OPENAI, secretChars)
    assertTrue(storeRes.isSuccess)
    assertTrue(secretChars.all { it == '\u0000' })
    assertEquals("sk-live-secret-9876", vault.readSecret(SecureKeyVault.ALIAS_OPENAI))
    assertEquals("sk-••••9876", vault.getMaskedPreview(SecureKeyVault.ALIAS_OPENAI))

    vault.setBiometricLockEnabled(true)
    vault.setVaultUnlocked(false)
    assertNull(vault.getMaskedPreview(SecureKeyVault.ALIAS_OPENAI))
    val lockedSlot = vault.observeKeySlots().first().first { it.alias == SecureKeyVault.ALIAS_OPENAI }
    assertTrue(lockedSlot.isConfigured)
    assertEquals("LOCKED", lockedSlot.maskedPreview)

    vault.revokeKey(SecureKeyVault.ALIAS_OPENAI)
    assertNull(vault.readSecret(SecureKeyVault.ALIAS_OPENAI))
  }

  @Test
  fun `secureKeyVault rejects non-https custom LLM base URL`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "https_check", dispatcher)

    val insecure =
      vault.updateLlmConfig(
        LlmConfig(
          activeProvider = LlmProviderType.OPENAI_COMPATIBLE,
          modelId = "gpt-4o-mini",
          customBaseUrl = "http://insecure.example.com/v1",
        )
      )
    assertTrue(insecure.isFailure)

    val secure =
      vault.updateLlmConfig(
        LlmConfig(
          activeProvider = LlmProviderType.OPENAI_COMPATIBLE,
          modelId = "gpt-4o-mini",
          customBaseUrl = "https://api.example.com/v1",
        )
      )
    assertTrue(secure.isSuccess)
  }

  @Test
  fun `gitHubAuthManager reports Unavailable when direct OAuth client ID is missing`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "gh_unavail", dispatcher)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_auth"), dispatcher)
    val server = MockWebServer()
    server.start()
    try {
      val gitClient =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient = OkHttpClient(),
          apiBaseUrl = server.url("/").toString(),
          ioDispatcher = dispatcher,
        )
      val authManager = GitHubAuthManager(vault, gitClient, dispatcher)
      authManager.refreshSession()
      assertTrue(authManager.authState.value is GitHubAuthState.Unavailable)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `gitHubRepositoryClient lists pulls and executes HITL-approved push`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "gh_sync", dispatcher)
    vault.storeKey(SecureKeyVault.ALIAS_GITHUB_PAT, "ghp_test_token_1234".toCharArray())

    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_git"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)

    val server = MockWebServer()
    server.start()
    try {
      // 1. listRepositories response
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """[{"id":1,"full_name":"acme/gateway","name":"gateway","default_branch":"main","private":true,"description":"Edge API"}]"""
          )
      )
      // 2. pullRepository tree + blob content
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody("""{"tree":[{"path":"src/index.ts","type":"blob","size":42}]}""")
      )
      server.enqueue(
        MockResponse().setResponseCode(200).setBody("export const status = 'initial';\n")
      )
      // 3. commitAndPush lookup sha + PUT commit
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"sha":"abc123sha"}"""))
      server.enqueue(MockResponse().setResponseCode(200).setBody("""{"commit":{"sha":"def456"}}"""))

      val gitClient =
        GitHubRepositoryClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient = OkHttpClient(),
          apiBaseUrl = server.url("/").toString(),
          ioDispatcher = dispatcher,
        )

      val repos = gitClient.listRepositories().getOrThrow()
      assertEquals(1, repos.size)
      assertEquals("acme/gateway", repos.first().fullName)

      val pulledCount = gitClient.pullRepositoryIntoWorkspace(sampleProject.id, "acme/gateway", "main").getOrThrow()
      assertEquals(1, pulledCount)

      // Modify file locally so push has a delta
      repo.writeFile(sampleProject.id, "src/index.ts", "export const status = 'hardened';\n").getOrThrow()

      val executor = FileToolExecutor(repo, gitSyncPort = gitClient)
      val unapprovedPush =
        AgentToolCall.GitSync(
          id = "g1",
          action = GitSyncAction.PUSH,
          repoFullName = "acme/gateway",
          branch = "main",
          commitMessage = "Harden gateway",
          approvalStatus = ApprovalStatus.PENDING_APPROVAL,
        )
      val blocked = executor.dispatchToolCall(sampleProject.id, unapprovedPush)
      assertFalse(blocked.success)
      assertTrue(blocked.jsonPayload.contains("HITL_APPROVAL_REQUIRED"))

      val approvedResult =
        executor.dispatchToolCall(
          sampleProject.id,
          unapprovedPush.withApprovalStatus(ApprovalStatus.APPROVED),
        )
      assertTrue(approvedResult.success)
      assertTrue(approvedResult.summary.contains("Pushed 1 file(s)"))
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `liveAgentLlmClient streams OpenAI-compatible SSE tool_calls into HITL orchestrator`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val app = ApplicationProvider.getApplicationContext<Application>()
    val vault = createIsolatedVault(app, "llm_sse", dispatcher)
    vault.storeKey(SecureKeyVault.ALIAS_OPENAI, "sk-test-openai-9999".toCharArray())

    val server = MockWebServer()
    server.start()
    try {
      vault
        .updateLlmConfig(
          LlmConfig(
            activeProvider = LlmProviderType.OPENAI_COMPATIBLE,
            modelId = "gpt-4o-mini",
            customBaseUrl = "https://api.openai.com/v1",
          )
        )
        .getOrThrow()

      // Turn 1 SSE response: propose write_file tool call
      val turn1Sse =
        """
        data: {"choices":[{"delta":{"content":"Inspecting and patching jwt_guard.ts."}}]}

        data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"write_file","arguments":"{\"path\":\"server/src/auth/jwt_guard.ts\","}}]}}]}

        data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"content\":\"export const strictKid = true;\\n\",\"summary\":\"Require JWT kid\"}"}}]}}]}

        data: [DONE]

        """.trimIndent()

      // Turn 2 SSE response: premature completion without running verification
      val turn2Sse =
        """
        data: {"choices":[{"delta":{"content":"Patch written."}}]}

        data: [DONE]

        """.trimIndent()

      // Turn 3 SSE response: after Verify-Before-Complete nudge, run browser_observe + browser_assert_clean
      val turn3Sse =
        """
        data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_obs","type":"function","function":{"name":"browser_observe","arguments":"{}"}},{"index":1,"id":"call_clean","type":"function","function":{"name":"browser_assert_clean","arguments":"{}"}}]}}]}

        data: [DONE]

        """.trimIndent()

      // Turn 4 SSE response: final completion text after verification passes
      val turn4Sse =
        """
        data: {"choices":[{"delta":{"content":"Applied strictKid patch after operator approval."}}]}

        data: [DONE]

        """.trimIndent()

      server.enqueue(
        MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(turn1Sse)
      )
      server.enqueue(
        MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(turn2Sse)
      )
      server.enqueue(
        MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(turn3Sse)
      )
      server.enqueue(
        MockResponse().setResponseCode(200).addHeader("Content-Type", "text/event-stream").setBody(turn4Sse)
      )

      val noopDriver =
        object : BrowserPageDriver {
          override val cdpEndpointHint: String = "localabstract:test"
          override suspend fun navigate(tabId: String, url: String): Result<Unit> = Result.success(Unit)
          override suspend fun evaluateJavascript(tabId: String, script: String): Result<String> =
            Result.success("""{"url":"http://127.0.0.1:3000","title":"App","elements":[],"tree":""}""")
          override suspend fun captureScreenshotBase64(tabId: String, fullPage: Boolean): Result<Pair<String, String>> =
            Result.success("AQID" to "image/jpeg")
          override suspend fun currentMeta(tabId: String): Pair<String, String> = "http://127.0.0.1:3000" to "App"
        }
      val browserController = BrowserControllerService(customDriver = noopDriver, settleDelayMs = 0L)
      val toolRegistry = AgentToolRegistry(BrowserToolPlugins.createAll(browserController))

      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_llm"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)
      val llmClient =
        LiveAgentLlmClient(
          keyVault = vault,
          fileRepository = repo,
          okHttpClient = OkHttpClient(),
          ioDispatcher = dispatcher,
          baseUrlOverride = server.url("/v1").toString(),
          toolRegistry = toolRegistry,
        )
      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo, toolRegistry = toolRegistry),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          llmClient = llmClient,
        )

      orchestrator.startTask(sampleProject, "Enforce strict JWT kid check")

      val awaiting =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
            as AgentLoopState.AwaitingApproval
        }
      assertTrue(awaiting.toolCall is AgentToolCall.WriteFile)

      orchestrator.submitApprovalDecision(awaiting.toolCall.id, HitlDecision.Approve)

      val completed =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed }
            as AgentLoopState.Completed
        }
      assertTrue(completed.summary.contains("Applied strictKid patch"))
      val written = repo.readFile(sampleProject.id, "server/src/auth/jwt_guard.ts").getOrThrow()
      assertEquals("export const strictKid = true;\n", written)

      server.takeRequest()
      server.takeRequest()
      val turn3ReqJson = org.json.JSONObject(server.takeRequest().body.readUtf8())
      val turn3Msgs = turn3ReqJson.getJSONArray("messages")
      val hasVerifyNudge =
        (0 until turn3Msgs.length()).any { idx ->
          turn3Msgs.getJSONObject(idx).optString("content").contains(AgentOrchestrator.VERIFY_BEFORE_COMPLETE_NUDGE)
        }
      assertTrue(hasVerifyNudge)
      server.takeRequest()
    } finally {
      server.shutdown()
    }
  }
}
