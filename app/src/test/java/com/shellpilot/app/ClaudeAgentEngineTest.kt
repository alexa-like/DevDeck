package com.shellpilot.app

import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.ClaudeAgentEngine
import com.shellpilot.app.domain.agent.ClaudeBackendKind
import com.shellpilot.app.domain.agent.ClaudeBridgePaths
import com.shellpilot.app.domain.agent.ClaudeBridgeProcessHandle
import com.shellpilot.app.domain.agent.ClaudeBridgeTransport
import com.shellpilot.app.domain.agent.ClaudeProviderResolver
import com.shellpilot.app.domain.agent.ClaudeSessionStore
import com.shellpilot.app.domain.agent.EphemeralGuestSecretFile
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ExecutionPlanStatus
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
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ClaudeAgentEngineTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private val sampleProject =
    ProjectContext(
      id = "proj-claude",
      name = "claude-workspace",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/proj-claude",
    )

  @Test
  fun `providerResolver configures Anthropic API, Gateway, Bedrock, Vertex AI, and Foundry without leaking secrets`() =
    runTest {
      // 1. Anthropic API
      val anthropicCfg =
        SavedProviderConfig(
          providerId = "anthropic",
          displayName = "Anthropic Claude",
          slug = "anthropic",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://api.anthropic.com",
          keystoreAlias = "byok_anthropic_api_key",
          defaultModel = "claude-sonnet-4-20250514",
          enabledModelIds = listOf("claude-sonnet-4-20250514"),
          isKeyConfigured = true,
        )
      val anthropicRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(anthropicCfg),
            selection = ChatModelSelection.SpecificModel("anthropic", "Anthropic Claude", "claude-sonnet-4-20250514"),
            secrets = mapOf("byok_anthropic_api_key" to "sk-ant-secret-123"),
          )
        ).resolveActiveProvider().getOrThrow()
      assertEquals(ClaudeBackendKind.ANTHROPIC_API, anthropicRes.backendKind)
      assertEquals("sk-ant-secret-123", anthropicRes.envVars["ANTHROPIC_API_KEY"])
      assertFalse(anthropicRes.redactedSummary().contains("sk-ant-secret-123"))

      // 2. Anthropic-compatible gateway
      val gatewayCfg =
        SavedProviderConfig(
          providerId = "custom_gw",
          displayName = "LiteLLM Anthropic Gateway",
          slug = "custom_gw",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://gateway.internal.example/anthropic",
          keystoreAlias = "custom_gw_key",
          defaultModel = "claude-3-7-sonnet",
          isKeyConfigured = true,
          isCustom = true,
        )
      val gwRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(gatewayCfg),
            selection = ChatModelSelection.ProviderAuto("custom_gw", "custom_gw", "LiteLLM Anthropic Gateway"),
            secrets = mapOf("custom_gw_key" to "Bearer gw-tok-xyz"),
          )
        ).resolveActiveProvider().getOrThrow()
      assertEquals(ClaudeBackendKind.ANTHROPIC_GATEWAY, gwRes.backendKind)
      assertEquals("https://gateway.internal.example/anthropic", gwRes.envVars["ANTHROPIC_BASE_URL"])
      assertEquals("gw-tok-xyz", gwRes.envVars["ANTHROPIC_AUTH_TOKEN"])

      // 3. Amazon Bedrock
      val bedrockCfg =
        SavedProviderConfig(
          providerId = "custom_bedrock",
          displayName = "Bedrock Claude",
          slug = "custom_bedrock",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://bedrock-runtime.us-west-2.amazonaws.com",
          keystoreAlias = "bedrock_key",
          defaultModel = "us.anthropic.claude-sonnet-4-20250514-v1:0",
          isKeyConfigured = true,
          isCustom = true,
        )
      val bedrockRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(bedrockCfg),
            selection = ChatModelSelection.ProviderAuto("custom_bedrock", "custom_bedrock", "Bedrock Claude"),
            secrets =
              mapOf(
                "bedrock_key" to
                  """{"accessKeyId":"AKIA_TEST","secretAccessKey":"SECRET_TEST","region":"us-west-2"}"""
              ),
          )
        ).resolveActiveProvider().getOrThrow()
      assertEquals(ClaudeBackendKind.AMAZON_BEDROCK, bedrockRes.backendKind)
      assertEquals("1", bedrockRes.envVars["CLAUDE_CODE_USE_BEDROCK"])
      assertEquals("AKIA_TEST", bedrockRes.envVars["AWS_ACCESS_KEY_ID"])
      assertEquals("SECRET_TEST", bedrockRes.envVars["AWS_SECRET_ACCESS_KEY"])
      assertEquals("us-west-2", bedrockRes.envVars["AWS_REGION"])

      // 4. Google Vertex AI (service account JSON staged cleanly as ephemeral file)
      val vertexCfg =
        SavedProviderConfig(
          providerId = "custom_vertex",
          displayName = "Vertex Claude",
          slug = "custom_vertex",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://us-east5-aiplatform.googleapis.com/v1/projects/my-gcp-proj/locations/us-east5",
          keystoreAlias = "vertex_sa",
          defaultModel = "claude-sonnet-4@20250514",
          isKeyConfigured = true,
          isCustom = true,
        )
      val vertexRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(vertexCfg),
            selection = ChatModelSelection.ProviderAuto("custom_vertex", "custom_vertex", "Vertex Claude"),
            secrets =
              mapOf(
                "vertex_sa" to
                  """{"type":"service_account","project_id":"my-gcp-proj","private_key":"FAKE"}"""
              ),
          )
        ).resolveActiveProvider().getOrThrow()
      assertEquals(ClaudeBackendKind.GOOGLE_VERTEX, vertexRes.backendKind)
      assertEquals("1", vertexRes.envVars["CLAUDE_CODE_USE_VERTEX"])
      assertEquals("my-gcp-proj", vertexRes.envVars["ANTHROPIC_VERTEX_PROJECT_ID"])
      assertEquals("us-east5", vertexRes.envVars["CLOUD_ML_REGION"])
      assertNotNull(vertexRes.ephemeralGcpServiceAccountJson)

      // 5. Microsoft Foundry
      val foundryCfg =
        SavedProviderConfig(
          providerId = "custom_foundry",
          displayName = "Azure Foundry",
          slug = "custom_foundry",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://my-resource.services.ai.azure.com/anthropic",
          keystoreAlias = "foundry_key",
          defaultModel = "claude-sonnet-4",
          isKeyConfigured = true,
          isCustom = true,
        )
      val foundryRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(foundryCfg),
            selection = ChatModelSelection.ProviderAuto("custom_foundry", "custom_foundry", "Azure Foundry"),
            secrets = mapOf("foundry_key" to "azure-foundry-secret"),
          )
        ).resolveActiveProvider().getOrThrow()
      assertEquals(ClaudeBackendKind.MICROSOFT_FOUNDRY, foundryRes.backendKind)
      assertEquals("1", foundryRes.envVars["CLAUDE_CODE_USE_FOUNDRY"])
      assertEquals("azure-foundry-secret", foundryRes.envVars["ANTHROPIC_FOUNDRY_API_KEY"])
      assertEquals("https://my-resource.services.ai.azure.com/anthropic", foundryRes.envVars["ANTHROPIC_FOUNDRY_BASE_URL"])

      // 6. Generic Anthropic gateway with OpenRouter endpoint auto-binds raw keys to ANTHROPIC_AUTH_TOKEN
      val customGatewayCfg =
        SavedProviderConfig(
          providerId = "openrouter-gw",
          displayName = "OpenRouter Gateway",
          slug = "openrouter-gw",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://openrouter.ai/api",
          keystoreAlias = "custom_gw_api_key",
          defaultModel = "qwen/qwen3-coder:free",
          isKeyConfigured = true,
        )
      val customGatewayRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(customGatewayCfg),
            selection = ChatModelSelection.SpecificModel("openrouter-gw", "OpenRouter Gateway", "qwen/qwen3-coder:free"),
            secrets = mapOf("custom_gw_api_key" to "sk-custom-gw-token"),
          )
        ).resolveActiveProvider().getOrThrow()
      assertEquals(ClaudeBackendKind.ANTHROPIC_GATEWAY, customGatewayRes.backendKind)
      assertEquals("https://openrouter.ai/api", customGatewayRes.envVars["ANTHROPIC_BASE_URL"])
      assertEquals("sk-custom-gw-token", customGatewayRes.envVars["ANTHROPIC_AUTH_TOKEN"])

      // 7. Incompatible OpenAI-compatible provider rejected explicitly
      val openaiCfg =
        SavedProviderConfig(
          providerId = "openai",
          displayName = "OpenAI",
          slug = "openai",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://api.openai.com/v1",
          keystoreAlias = "byok_openai_api_key",
          defaultModel = "gpt-4o",
          isKeyConfigured = true,
        )
      val openaiRes =
        ClaudeProviderResolver(
          TestKeyVault(
            providers = listOf(openaiCfg),
            selection = ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o"),
            secrets = mapOf("byok_openai_api_key" to "sk-openai"),
          )
        ).resolveActiveProvider()
      assertTrue(openaiRes.isFailure)
      assertTrue(openaiRes.exceptionOrNull()?.message?.contains("not compatible") == true)
    }

  @Test
  fun `claudeAgentEngine streams text, gates Write via HITL EditAndApprove, captures checkpoint, and persists session`() =
    runBlocking {
      val dispatcher = Dispatchers.Default
      val wsRoot = tempFolder.newFolder("ws_stream")
      val repo = LocalWorkspaceFileRepository(wsRoot, dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)
      repo.writeFile(sampleProject.id, "src/app.ts", "export const v = 1;\n")

      val sessionStore = InMemorySessionStore()
      val fakeBridge =
        FakeClaudeBridgeTransport(tempFolder.newFolder("tmp_secrets")) { startJson, emit, awaitStdin ->
          assertEquals("/root/projects/proj-claude", startJson.getString("cwd"))
          assertEquals("sk-ant-test", startJson.getJSONObject("env").getString("ANTHROPIC_API_KEY"))

          emit(JSONObject().put("type", "init").put("session_id", "sess-claude-001"))
          emit(JSONObject().put("type", "delta_thinking").put("text", "Inspecting workspace first."))
          emit(JSONObject().put("type", "delta_text").put("text", "Updating "))
          emit(
            JSONObject()
              .put("type", "checkpoint_capture")
              .put("relative_path", "src/app.ts")
          )
          emit(
            JSONObject()
              .put("type", "permission_request")
              .put("request_id", "perm-1")
              .put("tool_use_id", "tu-write-1")
              .put("tool_name", "Write")
              .put("relative_path", "src/app.ts")
              .put("original_content", "export const v = 1;\n")
              .put(
                "input",
                JSONObject()
                  .put("file_path", "/root/projects/proj-claude/src/app.ts")
                  .put("content", "export const v = 2;\n")
              )
          )

          val permResp = awaitStdin { it.optString("type") == "permission_response" }
          assertEquals("allow", permResp.getString("behavior"))
          val editedContent = permResp.getJSONObject("updatedInput").getString("content")
          assertEquals("export const v = 42;\n", editedContent)

          emit(
            JSONObject()
              .put("type", "tool_use")
              .put("tool_use_id", "tu-write-1")
              .put("tool_name", "Write")
              .put("relative_path", "src/app.ts")
              .put("input", permResp.getJSONObject("updatedInput"))
          )
          emit(
            JSONObject()
              .put("type", "tool_result")
              .put("tool_use_id", "tu-write-1")
              .put("tool_name", "Write")
              .put("relative_path", "src/app.ts")
              .put("is_error", false)
              .put("output", "Wrote src/app.ts")
          )
          emit(JSONObject().put("type", "delta_text").put("text", "src/app.ts successfully."))
          emit(
            JSONObject()
              .put("type", "result")
              .put("session_id", "sess-claude-001")
              .put("is_error", false)
              .put("input_tokens", 120)
              .put("output_tokens", 45)
              .put("duration_ms", 640L)
          )
        }

      val mutatedPaths = CopyOnWriteArrayList<String>()
      val engine =
        ClaudeAgentEngine(
          bridgeTransport = fakeBridge,
          providerResolver = ClaudeProviderResolver(anthropicKeyVault("sk-ant-test")),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          sessionStore = sessionStore,
        )

      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          onWorkspaceFilesMutated = { _, paths -> mutatedPaths.addAll(paths) },
          claudeAgentEngine = engine,
          activeChatIdProvider = { "chat-alpha" },
        )

      orchestrator.startTask(
        project = sampleProject,
        userPrompt = "Bump version in src/app.ts",
        mode = AgentMode.BUILD,
        effort = AgentEffort.MEDIUM,
        thinkingEnabled = true,
      )

      val awaiting =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
            as AgentLoopState.AwaitingApproval
        }
      assertTrue(awaiting.toolCall is AgentToolCall.WriteFile)
      orchestrator.submitApprovalDecision(
        awaiting.toolCall.id,
        HitlDecision.EditAndApprove("export const v = 42;\n"),
      )

      val completed =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed }
            as AgentLoopState.Completed
        }
      assertEquals(1, completed.stepsExecuted)
      assertEquals("sess-claude-001", sessionStore.getSessionId("chat-alpha"))
      assertTrue(mutatedPaths.contains("src/app.ts"))
      assertNotNull(orchestrator.latestCheckpoint.value)

      val messages = orchestrator.messages.value
      val streamMsg = messages.lastOrNull { it.timestamp == "DONE" }
      assertNotNull(streamMsg)
      assertEquals("Updating src/app.ts successfully.", streamMsg!!.body)
      assertEquals("Inspecting workspace first.", streamMsg.reasoning)
      assertEquals(165, streamMsg.totalTokens)
      val plan = messages.firstNotNullOfOrNull { it.executionPlan }
      assertNotNull(plan)
      assertEquals(ExecutionPlanStatus.COMPLETED, plan!!.status)
    }

  @Test
  fun `session continuity passes saved sessionId and retries cleanly when stale`() =
    runBlocking {
      val dispatcher = Dispatchers.Default
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_resume"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)

      val sessionStore = InMemorySessionStore()
      sessionStore.saveSessionId("chat-beta", "stale-sess-999")
      val attemptCount = AtomicInteger(0)
      val seenResumes = CopyOnWriteArrayList<String?>()

      val fakeBridge =
        FakeClaudeBridgeTransport(tempFolder.newFolder("tmp_resume")) { startJson, emit, _ ->
          val attempt = attemptCount.incrementAndGet()
          seenResumes += if (startJson.has("resumeSessionId")) startJson.getString("resumeSessionId") else null
          if (attempt == 1) {
            emit(
              JSONObject()
                .put("type", "result")
                .put("is_error", true)
                .put("error_message", "No conversation found with session ID: stale-sess-999")
            )
          } else {
            emit(JSONObject().put("type", "init").put("session_id", "fresh-sess-777"))
            emit(JSONObject().put("type", "delta_text").put("text", "Recovered session answer."))
            emit(
              JSONObject()
                .put("type", "result")
                .put("session_id", "fresh-sess-777")
                .put("is_error", false)
            )
          }
        }

      val engine =
        ClaudeAgentEngine(
          bridgeTransport = fakeBridge,
          providerResolver = ClaudeProviderResolver(anthropicKeyVault("sk-ant-resume")),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          sessionStore = sessionStore,
        )
      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          claudeAgentEngine = engine,
          activeChatIdProvider = { "chat-beta" },
        )

      orchestrator.startTask(sampleProject, "Continue previous work")
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      }

      assertEquals(listOf("stale-sess-999", null), seenResumes)
      assertEquals("fresh-sess-777", sessionStore.getSessionId("chat-beta"))
    }

  @Test
  fun `hitl reject sends deny behavior and operator feedback back to Claude bridge`() =
    runBlocking {
      val dispatcher = Dispatchers.Default
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_reject"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)
      val seenDenyMessage = AtomicInteger(0)
      var capturedDenyReason = ""

      val fakeBridge =
        FakeClaudeBridgeTransport(tempFolder.newFolder("tmp_reject")) { _, emit, awaitStdin ->
          emit(
            JSONObject()
              .put("type", "permission_request")
              .put("request_id", "perm-deny-1")
              .put("tool_use_id", "tu-bash-1")
              .put("tool_name", "Bash")
              .put("input", JSONObject().put("command", "rm -rf build"))
          )
          val resp = awaitStdin { it.optString("type") == "permission_response" }
          if (resp.optString("behavior") == "deny") {
            seenDenyMessage.incrementAndGet()
            capturedDenyReason = resp.optString("message")
          }
          emit(
            JSONObject()
              .put("type", "result")
              .put("is_error", false)
              .put("result_text", "Skipped command per operator guidance.")
          )
        }

      val engine =
        ClaudeAgentEngine(
          bridgeTransport = fakeBridge,
          providerResolver = ClaudeProviderResolver(anthropicKeyVault("sk-ant-deny")),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
        )
      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          claudeAgentEngine = engine,
        )

      orchestrator.startTask(sampleProject, "Clean build")
      val awaiting =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
            as AgentLoopState.AwaitingApproval
        }
      assertTrue(awaiting.toolCall is AgentToolCall.RunCommand)
      orchestrator.submitApprovalDecision(
        awaiting.toolCall.id,
        HitlDecision.Reject("Use ./gradlew clean instead"),
      )

      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      }
      assertEquals(1, seenDenyMessage.get())
      assertEquals("Use ./gradlew clean instead", capturedDenyReason)
    }

  @Test
  fun `ephemeral Vertex AI service account file is cleaned up after bridge exits`() =
    runBlocking {
      val dispatcher = Dispatchers.Default
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_gcp"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)
      val tmpDir = tempFolder.newFolder("tmp_gcp")

      val vertexCfg =
        SavedProviderConfig(
          providerId = "custom_vertex",
          displayName = "Vertex Claude",
          slug = "custom_vertex",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "https://us-east5-aiplatform.googleapis.com/v1/projects/gcp-p1/locations/us-east5",
          keystoreAlias = "vertex_sa",
          defaultModel = "claude-sonnet-4@20250514",
          isKeyConfigured = true,
          isCustom = true,
        )
      val vault =
        TestKeyVault(
          providers = listOf(vertexCfg),
          selection = ChatModelSelection.ProviderAuto("custom_vertex", "custom_vertex", "Vertex Claude"),
          secrets = mapOf("vertex_sa" to """{"type":"service_account","project_id":"gcp-p1"}"""),
        )

      val fakeBridge =
        FakeClaudeBridgeTransport(tmpDir) { startJson, emit, _ ->
          val gcpCredPath = startJson.getJSONObject("env").optString("GOOGLE_APPLICATION_CREDENTIALS")
          assertTrue(gcpCredPath.startsWith("/tmp/gcp_sa_"))
          assertTrue(tmpDir.listFiles()?.isNotEmpty() == true)
          emit(JSONObject().put("type", "result").put("is_error", false).put("result_text", "Vertex ok"))
        }

      val engine =
        ClaudeAgentEngine(
          bridgeTransport = fakeBridge,
          providerResolver = ClaudeProviderResolver(vault),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
        )
      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          claudeAgentEngine = engine,
        )
      orchestrator.startTask(sampleProject, "Hello Vertex")
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      }
      assertEquals(0, tmpDir.listFiles()?.size ?: 0)
    }

  @Test
  fun `plan mode allows read-only web search and git status but blocks mutating git actions`() =
    runBlocking {
      val dispatcher = Dispatchers.Default
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_plan_mode"), dispatcher)
      repo.ensureProjectInitialized(sampleProject.id)

      val fakeBridge =
        FakeClaudeBridgeTransport(tempFolder.newFolder("tmp_plan_mode")) { _, emit, awaitStdin ->
          emit(JSONObject().put("type", "init").put("session_id", "sess-plan-1"))
          // 1. Emit mutating git commit tool call -> should be blocked in plan mode
          emit(
            JSONObject()
              .put("type", "mcp_tool_call")
              .put("call_id", "mcp-git-commit")
              .put("tool_name", "git_sync")
              .put("arguments", JSONObject().put("action", "commit").put("commit_message", "test commit"))
          )
          val commitResp = awaitStdin { it.optString("call_id") == "mcp-git-commit" }
          assertFalse(commitResp.getBoolean("success"))
          assertTrue(commitResp.optString("summary").contains("Blocked in Plan Mode"))

          // 2. Emit read-only web_search tool call -> allowed in plan mode
          emit(
            JSONObject()
              .put("type", "mcp_tool_call")
              .put("call_id", "mcp-web-search")
              .put("tool_name", "web_search")
              .put("arguments", JSONObject().put("query", "kotlin coroutines"))
          )
          val searchResp = awaitStdin { it.optString("call_id") == "mcp-web-search" }
          assertTrue(searchResp.getBoolean("success"))

          emit(
            JSONObject()
              .put("type", "result")
              .put("is_error", false)
              .put("result_text", "Plan inspection completed.")
          )
        }

      val stubWebSearch =
        object : com.shellpilot.app.domain.repository.WebSearchPort {
          override suspend fun search(
            query: String,
            maxResults: Int,
          ): Result<List<com.shellpilot.app.domain.model.WebSearchResult>> =
            Result.success(
              listOf(
                com.shellpilot.app.domain.model.WebSearchResult(
                  title = "Coroutines",
                  url = "https://kotlinlang.org",
                  description = "Async docs",
                )
              )
            )
        }

      val toolExec = FileToolExecutor(repo, webSearchPort = stubWebSearch)
      val engine =
        ClaudeAgentEngine(
          bridgeTransport = fakeBridge,
          providerResolver = ClaudeProviderResolver(anthropicKeyVault("sk-ant-plan")),
          fileRepository = repo,
          toolExecutor = toolExec,
        )
      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = toolExec,
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          claudeAgentEngine = engine,
        )

      orchestrator.startTask(
        project = sampleProject,
        userPrompt = "Plan the changes",
        mode = AgentMode.PLAN,
      )

      val completed =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed }
        }
      assertTrue(completed is AgentLoopState.Completed)
    }

  private class InMemorySessionStore : ClaudeSessionStore {
    private val map = mutableMapOf<String, String>()
    override suspend fun getSessionId(chatId: String): String? = map[chatId]
    override suspend fun saveSessionId(chatId: String, sessionId: String) {
      map[chatId] = sessionId
    }
    override suspend fun clearSessionId(chatId: String) {
      map.remove(chatId)
    }
  }

  private fun anthropicKeyVault(apiKey: String): KeyVaultRepository =
    TestKeyVault(
      providers =
        listOf(
          SavedProviderConfig(
            providerId = "anthropic",
            displayName = "Anthropic Claude",
            slug = "anthropic",
            protocol = LlmProviderType.ANTHROPIC,
            baseUrl = "https://api.anthropic.com",
            keystoreAlias = "byok_anthropic_api_key",
            defaultModel = "claude-sonnet-4-20250514",
            enabledModelIds = listOf("claude-sonnet-4-20250514"),
            isKeyConfigured = true,
          )
        ),
      selection = ChatModelSelection.SpecificModel("anthropic", "Anthropic Claude", "claude-sonnet-4-20250514"),
      secrets = mapOf("byok_anthropic_api_key" to apiKey),
    )

  private class FakeClaudeBridgeTransport(
    private val secretTmpDir: File,
    private val script: (
      startJson: JSONObject,
      emit: (JSONObject) -> Unit,
      awaitStdin: (predicate: (JSONObject) -> Boolean) -> JSONObject,
    ) -> Unit,
  ) : ClaudeBridgeTransport {
    val stoppedCount = AtomicInteger(0)

    override fun isRuntimeReady(): Boolean = true

    override fun guestWorkspacePath(projectId: String): String = "/root/projects/$projectId"

    override suspend fun ensureBridgeInstalled(onProgressLine: (String) -> Unit): Result<ClaudeBridgePaths> =
      Result.success(
        ClaudeBridgePaths(
          hostBridgeDir = secretTmpDir,
          guestBridgeScriptPath = "/root/.shellpilot/claude-bridge/bridge.mjs",
        )
      )

    override fun startBridgeProcess(
      projectId: String,
      guestWorkingDir: String,
      onOutputLine: (isStderr: Boolean, line: String) -> Unit,
      onExit: (Int) -> Unit,
    ): Result<ClaudeBridgeProcessHandle> {
      val incoming = java.util.concurrent.LinkedBlockingQueue<JSONObject>()
      val alive = AtomicBoolean(true)
      val startedWorker = AtomicBoolean(false)

      return Result.success(
        object : ClaudeBridgeProcessHandle {
          override val isAlive: Boolean
            get() = alive.get()

          override fun writeLine(line: String): Boolean {
            if (!alive.get()) return false
            val obj = JSONObject(line)
            incoming.put(obj)
            if (obj.optString("type") == "start" && startedWorker.compareAndSet(false, true)) {
              Thread {
                try {
                  script(
                    obj,
                    { event -> onOutputLine(false, event.toString()) },
                    { pred ->
                      val deadline = System.currentTimeMillis() + 4000L
                      while (System.currentTimeMillis() < deadline) {
                        val next = incoming.poll(50, java.util.concurrent.TimeUnit.MILLISECONDS)
                        if (next != null && pred(next)) return@script next
                        if (!alive.get()) {
                          val cancelObj = JSONObject().put("type", "cancel")
                          if (pred(cancelObj)) return@script cancelObj
                          break
                        }
                      }
                      val remaining = incoming.poll()
                      if (remaining != null && pred(remaining)) return@script remaining
                      if (!alive.get()) {
                        return@script JSONObject().put("type", "cancel")
                      }
                      throw IllegalStateException("Timed out waiting for bridge stdin message")
                    },
                  )
                } catch (e: Throwable) {
                  if (alive.get()) throw e
                } finally {
                  alive.set(false)
                  onExit(0)
                }
              }.apply {
                isDaemon = true
                start()
              }
            }
            return true
          }

          override fun stop() {
            stoppedCount.incrementAndGet()
            alive.set(false)
            incoming.offer(JSONObject().put("type", "cancel"))
          }
        }
      )
    }

    override suspend fun writeEphemeralSecretFile(
      prefix: String,
      content: String,
    ): Result<EphemeralGuestSecretFile> {
      val fileName = "${prefix}_test.json"
      val file = File(secretTmpDir, fileName).apply { writeText(content) }
      return Result.success(
        EphemeralGuestSecretFile(
          hostFile = file,
          guestPath = "/tmp/$fileName",
          cleanup = { file.delete() },
        )
      )
    }
  }

  private class TestKeyVault(
    providers: List<SavedProviderConfig>,
    selection: ChatModelSelection,
    private val secrets: Map<String, String>,
    private val llmConfig: LlmConfig = LlmConfig(),
  ) : KeyVaultRepository {
    private val _providers = MutableStateFlow(providers)
    private val _selection = MutableStateFlow(selection)

    override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = MutableStateFlow(emptyList())
    override fun observeLlmConfig(): StateFlow<LlmConfig> = MutableStateFlow(llmConfig)
    override fun observeBiometricLockEnabled(): StateFlow<Boolean> = MutableStateFlow(false)
    override fun observeIsVaultUnlocked(): StateFlow<Boolean> = MutableStateFlow(true)
    override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> = _providers
    override fun observeChatModelSelection(): StateFlow<ChatModelSelection> = _selection
    override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> =
      MutableStateFlow(emptyList())
    override fun observeActiveSandboxProviderId(): StateFlow<String> = MutableStateFlow("docker_local")

    override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> = Result.success(Unit)
    override suspend fun revokeKey(alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun readSecret(alias: String): String? = secrets[alias]
    override suspend fun getMaskedPreview(alias: String): String? = secrets[alias]
    override suspend fun addProviderApiKey(
      providerId: String,
      label: String,
      secretChars: CharArray,
    ): Result<ProviderApiKeyEntry> = Result.failure(UnsupportedOperationException())
    override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun setProviderKeyRoutingMode(providerId: String, mode: ProviderKeyRoutingMode): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateKeyTestStatus(
      providerId: String,
      alias: String,
      success: Boolean,
      message: String?,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateLlmConfig(config: LlmConfig): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
      protocol: LlmProviderType,
      defaultModel: String,
    ): Result<SavedProviderConfig> = Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderFetchedModels(providerId: String, models: List<ProviderModelInfo>): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateProviderEnabledModels(providerId: String, enabledModelIds: List<String>): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateModelTestStatus(
      providerId: String,
      modelId: String,
      status: ModelTestStatus,
      message: String?,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomSandboxProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
    ): Result<SavedSandboxProviderConfig> = Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setBiometricLockEnabled(enabled: Boolean) {}
    override fun setVaultUnlocked(unlocked: Boolean) {}
  }
}
