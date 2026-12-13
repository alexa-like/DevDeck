package com.shellpilot.app

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.data.browser.BrowserPageDriver
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.llm.ProviderModelRouter
import com.shellpilot.app.data.llm.RoutingTaskClassifier
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.AgentToolRegistry
import com.shellpilot.app.domain.agent.BrowserToolPlugins
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ExecutionPlan
import com.shellpilot.app.domain.model.ExecutionPlanStatus
import com.shellpilot.app.domain.model.ExecutionPlanStep
import com.shellpilot.app.domain.model.ExecutionPlanStepStatus
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.preview.LivePreviewManager
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.LlmStreamEvent
import com.shellpilot.app.domain.repository.LlmTurnResponse
import com.shellpilot.app.domain.repository.SandboxTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class AgentSelfHealingUpgradeTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private val project =
    ProjectContext(
      id = "proj-upgrade",
      name = "self-heal-demo",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/proj-upgrade",
    )

  @Before
  fun setUp() {
    ProviderModelRouter.resetRoundRobinForTests()
  }

  private fun createIsolatedVault(
    app: Application,
    name: String,
    dispatcher: kotlinx.coroutines.CoroutineDispatcher,
  ): SecureKeyVault {
    val prefs = app.getSharedPreferences("upgrade_test_vault_$name", Context.MODE_PRIVATE)
    prefs.edit().clear().commit()
    return SecureKeyVault(app, ioDispatcher = dispatcher, preferencesOverride = prefs)
  }

  private fun noopBrowserDriver(): BrowserPageDriver =
    object : BrowserPageDriver {
      private var activeUrl = "http://127.0.0.1:3000"
      override val cdpEndpointHint: String = "localabstract:test"

      override suspend fun navigate(tabId: String, url: String): Result<Unit> {
        activeUrl = url
        return Result.success(Unit)
      }

      override suspend fun evaluateJavascript(tabId: String, script: String): Result<String> =
        Result.success("""{"ok":true,"url":"$activeUrl","title":"Local Preview","elements":[],"tree":"[ref=e1] button \"Go\""}""")

      override suspend fun captureScreenshotBase64(tabId: String, fullPage: Boolean): Result<Pair<String, String>> =
        Result.success("AQID" to "image/jpeg")

      override suspend fun currentMeta(tabId: String): Pair<String, String> = activeUrl to "Local Preview"
    }

  private class StubSandboxTransport(
    private val envSnapshot: ProotEnvironmentSnapshot = ProotEnvironmentSnapshot(isRootfsReady = true, hasProotBinary = true, hasProotLoaderBinary = true),
    private val prootReady: Boolean = true,
    private val exitCode: Int = 0,
    private val stdout: String = "PASS src/app.test.ts",
    private val stderr: String = "",
  ) : SandboxTransport {
    private val connState = MutableStateFlow(SandboxConnectionState.LOCAL_PROOT)
    private val terminalLines = MutableStateFlow<List<TerminalLine>>(emptyList())
    private val lastExit = MutableStateFlow<Int?>(null)
    private val cmdHistory = MutableStateFlow<List<String>>(emptyList())
    private val running = MutableStateFlow(false)
    private val envFlow = MutableStateFlow(envSnapshot)

    override fun observeConnectionState(): StateFlow<SandboxConnectionState> = connState
    override fun observeTerminalStream(): StateFlow<List<TerminalLine>> = terminalLines
    override fun observeLastExitCode(): StateFlow<Int?> = lastExit
    override fun observeCommandHistory(): StateFlow<List<String>> = cmdHistory
    override fun observeIsCommandRunning(): StateFlow<Boolean> = running
    override fun observeProotEnvironment(): StateFlow<ProotEnvironmentSnapshot> = envFlow
    override fun isLocalProotReady(): Boolean = prootReady
    override suspend fun connectRemote(endpointWss: String, sessionToken: String, projectId: String) = Result.success(Unit)
    override suspend fun disconnect() = Result.success(Unit)
    override suspend fun executeCommand(projectId: String, command: String, workingDir: String): Result<CommandExecutionResult> =
      Result.success(
        CommandExecutionResult(
          command = command,
          exitCode = exitCode,
          stdout = stdout,
          stderr = stderr,
          durationMs = 15L,
          sandboxMode = SandboxConnectionState.LOCAL_PROOT,
        )
      )
    override suspend fun sendInterrupt() {}
    override fun clearTerminal() {}
  }

  @Test
  fun `verify before complete gate blocks early stop allows completion after passing build test and supports more than 10 medium steps`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_gate"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      repo.writeFile(project.id, "src/index.ts", "export const ok = false;\n").getOrThrow()

      val scriptCalls = mutableListOf<List<AgentMessage>>()
      var turnIdx = 0
      val scriptedClient =
        object : AgentLlmClient {
          override suspend fun isConfigured(): Boolean = true
          override suspend fun testConnection(): Result<String> = Result.success("ok")
          override suspend fun planNextTurn(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            onTokenDelta: (String) -> Unit,
          ): Result<LlmTurnResponse> = Result.failure(UnsupportedOperationException())

          override suspend fun planNextTurnStream(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            thinkingEnabled: Boolean,
            routingPreference: RoutingPreference,
            pinnedCandidateKey: String?,
            excludedCandidateKeys: Set<String>,
            allowCrossProviderEscalation: Boolean,
            onEvent: (LlmStreamEvent) -> Unit,
          ): Result<LlmTurnResponse> {
            scriptCalls += conversation
            turnIdx++
            return Result.success(
              when (turnIdx) {
                in 1..11 ->
                  LlmTurnResponse(
                    assistantMessage = "Inspecting step $turnIdx",
                    toolCalls = listOf(AgentToolCall.ReadFile(id = "r-$turnIdx", path = "src/index.ts", approvalStatus = ApprovalStatus.AUTO_PERMITTED)),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                12 ->
                  LlmTurnResponse(
                    assistantMessage = "Patching file",
                    toolCalls =
                      listOf(
                        AgentToolCall.PatchFile(
                          id = "p-12",
                          path = "src/index.ts",
                          searchBlock = "export const ok = false;",
                          replaceBlock = "export const ok = true;",
                          originalContent = "export const ok = false;\n",
                          proposedContent = "export const ok = true;\n",
                          summary = "Flip ok to true",
                        )
                      ),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                13 ->
                  LlmTurnResponse(
                    assistantMessage = "Done prematurely!",
                    toolCalls = emptyList(),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                14 ->
                  LlmTurnResponse(
                    assistantMessage = "Running tests now.",
                    toolCalls = listOf(AgentToolCall.RunCommand(id = "cmd-14", command = "npm test", workingDir = project.remotePath)),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                else ->
                  LlmTurnResponse(
                    assistantMessage = "Verified passing tests and completed fix.",
                    toolCalls = emptyList(),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
              }
            )
          }
        }

      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo, sandboxTransport = StubSandboxTransport(exitCode = 0)),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          llmClient = scriptedClient,
        )

      orchestrator.startTask(project, "Flip ok and verify tests", effort = AgentEffort.MEDIUM)

      val patchAwait =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval } as AgentLoopState.AwaitingApproval
        }
      assertTrue(patchAwait.toolCall is AgentToolCall.PatchFile)
      orchestrator.submitApprovalDecision(patchAwait.toolCall.id, HitlDecision.Approve)

      // Next approval pause MUST be npm test (after Turn 13 premature stop was blocked & nudged!)
      val testAwait =
        withTimeout(3000) {
          orchestrator.loopState.first {
            it is AgentLoopState.AwaitingApproval && it.toolCall is AgentToolCall.RunCommand
          } as AgentLoopState.AwaitingApproval
        }
      assertTrue(scriptCalls[13].any { it.body == AgentOrchestrator.VERIFY_BEFORE_COMPLETE_NUDGE })
      orchestrator.submitApprovalDecision(testAwait.toolCall.id, HitlDecision.Approve)

      val completed =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed } as AgentLoopState.Completed
        }
      assertEquals(15, turnIdx)
      assertTrue(completed.summary.contains("Verified passing tests"))
      assertEquals("export const ok = true;\n", repo.readFile(project.id, "src/index.ts").getOrThrow())
    }

  @Test
  fun `extra high live agent continues past thirty turns until the model finishes`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_long_live_run"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      repo.writeFile(project.id, "src/index.ts", "export const ready = true;\n").getOrThrow()

      var turnCount = 0
      val scriptedClient =
        object : AgentLlmClient {
          override suspend fun isConfigured(): Boolean = true
          override suspend fun testConnection(): Result<String> = Result.success("ok")
          override suspend fun planNextTurn(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            onTokenDelta: (String) -> Unit,
          ): Result<LlmTurnResponse> = Result.failure(UnsupportedOperationException())

          override suspend fun planNextTurnStream(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            thinkingEnabled: Boolean,
            routingPreference: RoutingPreference,
            pinnedCandidateKey: String?,
            excludedCandidateKeys: Set<String>,
            allowCrossProviderEscalation: Boolean,
            onEvent: (LlmStreamEvent) -> Unit,
          ): Result<LlmTurnResponse> {
            turnCount++
            return Result.success(
              LlmTurnResponse(
                assistantMessage = if (turnCount <= 31) "Checking project state $turnCount" else "Work is complete.",
                toolCalls =
                  if (turnCount <= 31) {
                    listOf(
                      AgentToolCall.ReadFile(
                        id = "read-$turnCount",
                        path = "src/index.ts",
                        approvalStatus = ApprovalStatus.AUTO_PERMITTED,
                      )
                    )
                  } else {
                    emptyList()
                  },
                providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                modelUsed = "gpt-4o",
              )
            )
          }
        }

      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          llmClient = scriptedClient,
        )

      orchestrator.startTask(project, "Inspect project repeatedly", effort = AgentEffort.EXTRA_HIGH)

      val completed =
        withTimeout(10_000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed } as AgentLoopState.Completed
        }

      assertEquals(32, turnCount)
      assertEquals(31, completed.stepsExecuted)
      assertEquals("Work is complete.", completed.summary)
      assertFalse(completed.summary.contains("turn limit"))
    }

  @Test
  fun `routing task classifier locks vision and tools when screenshot artifact exists and drops non-vision pinned candidate`() =
    runTest {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "vision_pin", UnconfinedTestDispatcher(testScheduler))

      val openRouterEntry = PRECONFIGURED_PROVIDERS.first { it.id == "openrouter" }
      val openRouterProvider =
        SavedProviderConfig(
          providerId = openRouterEntry.id,
          displayName = openRouterEntry.displayName,
          slug = openRouterEntry.slug,
          protocol = openRouterEntry.protocol,
          baseUrl = openRouterEntry.defaultBaseUrl,
          keystoreAlias = openRouterEntry.keystoreAlias,
          isKeyConfigured = true,
          fetchedModels =
            listOf(
              ProviderModelInfo("deepseek/deepseek-r1", tier = ModelTier.FREE, supportsToolCalling = true, supportsVision = false),
              ProviderModelInfo("openai/gpt-4o", tier = ModelTier.PAID, supportsToolCalling = true, supportsVision = true),
            ),
          enabledModelIds = listOf("deepseek/deepseek-r1", "openai/gpt-4o"),
          requiresApiKey = true,
        )
      vault.storeKey(openRouterEntry.keystoreAlias, "sk-or-test".toCharArray()).getOrThrow()

      val msgWithScreenshot =
        AgentMessage(
          id = "obs-1",
          isAgent = true,
          timestamp = "TOOL",
          body = "Observed DOM",
          toolCalls = listOf(AgentToolCall.Extension(id = "tc-1", toolName = "browser_observe", argumentsJson = "{}", riskLevel = ToolRiskLevel.READ_ONLY)),
          toolResults =
            listOf(
              ToolExecutionResult(
                toolCallId = "tc-1",
                toolName = "browser_observe",
                success = true,
                jsonPayload = """{"url":"http://127.0.0.1:3000"}""",
                summary = "Observed",
                imageBase64 = "ZmFrZQ==",
                imageMimeType = "image/jpeg",
              )
            ),
        )
      val followUpConversation =
        listOf(
          AgentMessage("u1", false, "NOW", "Open app"),
          msgWithScreenshot,
          AgentMessage("u2", false, "NOW", "Fix the header alignment"),
        )
      val profile = RoutingTaskClassifier.classify(followUpConversation, emptyList(), AgentMode.BUILD)
      assertTrue(profile.requiresVision)
      assertTrue(profile.hasVisionArtifacts)
      assertTrue(profile.hasActiveBrowserSteps)
      assertTrue(profile.requiresTools)

      // Custom vault exposing only openrouter
      val customVault =
        object : com.shellpilot.app.domain.repository.KeyVaultRepository by vault {
          override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> =
            MutableStateFlow(listOf(openRouterProvider))
          override fun observeChatModelSelection(): StateFlow<ChatModelSelection> =
            MutableStateFlow(ChatModelSelection.GlobalAuto)
        }

      // Without vision, deepseek-r1 can be pinned
      val pinnedKey = "openrouter::deepseek/deepseek-r1::${openRouterEntry.keystoreAlias}"
      val textOnlyCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = customVault,
          conversation = listOf(AgentMessage("u0", false, "NOW", "hi")),
          baseUrlOverride = null,
          mode = AgentMode.BUILD,
          pinnedCandidateKey = pinnedKey,
        )
      assertEquals("deepseek/deepseek-r1", textOnlyCandidates.first().modelId)

      // Once screenshot appears in window, non-vision pinned model MUST be dropped in favor of gpt-4o
      val visionCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = customVault,
          conversation = followUpConversation,
          baseUrlOverride = null,
          mode = AgentMode.BUILD,
          pinnedCandidateKey = pinnedKey,
        )
      assertEquals(listOf("openai/gpt-4o"), visionCandidates.map { it.modelId })
    }

  @Test
  fun `semantic escalation triggers on repeated verification failure and repeated schema hallucination`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_esc"), dispatcher)
      repo.ensureProjectInitialized(project.id)

      val controller = BrowserControllerService(customDriver = noopBrowserDriver(), settleDelayMs = 0L)
      controller.recordConsoleEvent(level = "error", message = "Uncaught ReferenceError: broken is not defined")
      val registry = AgentToolRegistry(BrowserToolPlugins.createAll(controller))

      data class CapturedRouteArgs(
        val routingPreference: RoutingPreference,
        val pinnedCandidateKey: String?,
        val excludedCandidateKeys: Set<String>,
        val allowCrossProviderEscalation: Boolean,
        val conversation: List<AgentMessage>,
      )

      val captured = mutableListOf<CapturedRouteArgs>()
      var callIdx = 0
      val client =
        object : AgentLlmClient {
          override suspend fun isConfigured(): Boolean = true
          override suspend fun testConnection(): Result<String> = Result.success("ok")
          override suspend fun planNextTurn(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            onTokenDelta: (String) -> Unit,
          ): Result<LlmTurnResponse> = Result.failure(UnsupportedOperationException())

          override suspend fun planNextTurnStream(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            thinkingEnabled: Boolean,
            routingPreference: RoutingPreference,
            pinnedCandidateKey: String?,
            excludedCandidateKeys: Set<String>,
            allowCrossProviderEscalation: Boolean,
            onEvent: (LlmStreamEvent) -> Unit,
          ): Result<LlmTurnResponse> {
            captured +=
              CapturedRouteArgs(
                routingPreference,
                pinnedCandidateKey,
                excludedCandidateKeys,
                allowCrossProviderEscalation,
                conversation,
              )
            callIdx++
            return when (callIdx) {
              1 ->
                Result.success(
                  LlmTurnResponse(
                    assistantMessage = "Checking console errors 1",
                    toolCalls = listOf(AgentToolCall.Extension(id = "c1", toolName = "browser_assert_clean", argumentsJson = "{}", riskLevel = ToolRiskLevel.READ_ONLY)),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "weak-mini",
                    candidateKey = "prov::weak-mini::key1",
                  )
                )
              2 ->
                Result.success(
                  LlmTurnResponse(
                    assistantMessage = "Checking console errors 2",
                    toolCalls = listOf(AgentToolCall.Extension(id = "c2", toolName = "browser_assert_clean", argumentsJson = "{}", riskLevel = ToolRiskLevel.READ_ONLY)),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "weak-mini",
                    candidateKey = "prov::weak-mini::key1",
                  )
                )
              3 ->
                Result.failure(IllegalArgumentException("The model requested an unregistered tool 'hallucinated_tool'."))
              else ->
                Result.success(
                  LlmTurnResponse(
                    assistantMessage = "Recovered after escalation.",
                    toolCalls = emptyList(),
                    providerUsed = LlmProviderType.ANTHROPIC,
                    modelUsed = "claude-sonnet-4",
                    candidateKey = "anthropic::claude-sonnet-4::key1",
                  )
                )
            }
          }
        }

      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo, toolRegistry = registry),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          llmClient = client,
          browserPort = controller,
        )

      orchestrator.startTask(project, "Check and stabilize page", routingPreference = RoutingPreference.FAST)

      val completed =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed } as AgentLoopState.Completed
        }
      assertTrue(completed.summary.contains("Recovered after escalation"))

      // Turn 2 kept pinned weak-mini + FAST
      assertEquals("prov::weak-mini::key1", captured[1].pinnedCandidateKey)
      assertEquals(RoutingPreference.FAST, captured[1].routingPreference)

      // After 2 consecutive failing browser_assert_clean calls, Turn 3 MUST escalate!
      val escalatedTurn = captured[2]
      assertNull(escalatedTurn.pinnedCandidateKey)
      assertTrue(escalatedTurn.excludedCandidateKeys.contains("prov::weak-mini::key1"))
      assertTrue(escalatedTurn.allowCrossProviderEscalation)
      assertEquals(RoutingPreference.INTELLIGENCE_TOOLS, escalatedTurn.routingPreference)
      assertTrue(escalatedTurn.conversation.any { it.body.contains("[ESCALATION SUMMARY]") })
    }

  @Test
  fun `patch file enforces unique matches provides diagnostics and plan mode omits mutating file tools`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_patch"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      repo.writeFile(
        project.id,
        "app.kt",
        """
        fun greet() {
          println("hello")
        }
        fun farewell() {
          println("hello")
        }
        """.trimIndent(),
      ).getOrThrow()

      val executor = FileToolExecutor(repo)

      // 0 matches -> contextual line-numbered excerpt
      val zeroMatch =
        executor.dispatchToolCall(
          project.id,
          AgentToolCall.PatchFile(
            id = "p0",
            path = "app.kt",
            searchBlock = "println(\"nonexistent\")",
            replaceBlock = "println(\"fixed\")",
            summary = "Try non-matching patch",
            approvalStatus = ApprovalStatus.APPROVED,
          ),
        )
      assertFalse(zeroMatch.success)
      assertTrue(zeroMatch.jsonPayload.contains("\"match_count\":0"))
      assertTrue(zeroMatch.jsonPayload.contains("File lines"))

      // >1 matches -> fails reporting match line numbers
      val multiMatch =
        executor.dispatchToolCall(
          project.id,
          AgentToolCall.PatchFile(
            id = "p2",
            path = "app.kt",
            searchBlock = "println(\"hello\")",
            replaceBlock = "println(\"hi\")",
            summary = "Ambiguous patch",
            approvalStatus = ApprovalStatus.APPROVED,
          ),
        )
      assertFalse(multiMatch.success)
      assertTrue(multiMatch.jsonPayload.contains("\"match_count\":2"))
      assertTrue(multiMatch.jsonPayload.contains("2, 5"))

      // Unique match succeeds surgically
      val uniqueMatch =
        executor.dispatchToolCall(
          project.id,
          AgentToolCall.PatchFile(
            id = "p1",
            path = "app.kt",
            searchBlock = "fun greet() {\n  println(\"hello\")\n}",
            replaceBlock = "fun greet() {\n  println(\"hi shellpilot\")\n}",
            summary = "Update greet",
            approvalStatus = ApprovalStatus.APPROVED,
          ),
        )
      assertTrue(uniqueMatch.success)
      val updated = repo.readFile(project.id, "app.kt").getOrThrow()
      assertTrue(updated.contains("println(\"hi shellpilot\")"))
      assertTrue(updated.contains("fun farewell() {\n  println(\"hello\")\n}"))

      // Plan mode excludes write_file and patch_file, while BUILD includes upgraded schema properties
      val registry = AgentToolRegistry(BrowserToolPlugins.createAll(BrowserControllerService(customDriver = noopBrowserDriver(), settleDelayMs = 0L)))
      val planToolNames = registry.definitionsFor(AgentMode.PLAN).map { it.name }.toSet()
      assertFalse("write_file" in planToolNames)
      assertFalse("patch_file" in planToolNames)

      val patchSchema = registry.definition("patch_file")!!.toJsonSchemaObject(uppercaseTypes = false)
      assertEquals(false, patchSchema.getBoolean("additionalProperties"))
      val searchBlockProp = patchSchema.getJSONObject("properties").getJSONObject("search_block")
      assertTrue(searchBlockProp.getString("description").isNotBlank())

      val scrollSchema = registry.definition("browser_scroll")!!.toJsonSchemaObject(uppercaseTypes = true)
      val dirProp = scrollSchema.getJSONObject("properties").getJSONObject("direction")
      assertEquals("STRING", dirProp.getString("type"))
      assertEquals("up", dirProp.getJSONArray("enum").getString(0))
      assertEquals("down", dirProp.getJSONArray("enum").getString(1))
    }

  @Test
  fun `post edit diagnostics capture preview errors after mutation and openai 400 does not retry stripping tools`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_diag"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      repo.writeFile(project.id, "index.html", "<html><body>Hi</body></html>").getOrThrow()

      var emitDiagnosticOnReload = false
      lateinit var previewManager: LivePreviewManager
      val diagRepo =
        object : com.shellpilot.app.domain.repository.WorkspaceFileRepository by repo {
          override suspend fun listDir(projectId: String, relativePath: String, depth: Int) =
            repo.listDir(projectId, relativePath, depth).also {
              if (emitDiagnosticOnReload) {
                emitDiagnosticOnReload = false
                previewManager.recordWebConsoleMessage(
                  isError = true,
                  message = "SyntaxError in index.html: unexpected token",
                )
              }
            }
        }
      previewManager =
        LivePreviewManager(
          fileRepository = diagRepo,
          inactivityTimeoutMs = 0L,
          dispatcher = dispatcher,
        )
      try {
        previewManager.onWorkspaceFilesChanged(project, forceStart = true)
        val executor =
          FileToolExecutor(
            fileRepository = diagRepo,
            onAfterFileMutated = { _, path ->
              emitDiagnosticOnReload = true
              previewManager.awaitPostEditDiagnostics(project, listOf(path), settleWindowMs = 10L)
            },
          )
        val writeRes =
          executor.dispatchToolCall(
            project.id,
            AgentToolCall.WriteFile(
              id = "w1",
              path = "index.html",
              originalContent = "<html><body>Hi</body></html>",
              proposedContent = "<html><body>Broken",
              diffPreview = emptyList(),
              summary = "Edit index",
              approvalStatus = ApprovalStatus.APPROVED,
            ),
          )
        assertTrue(writeRes.success)
        assertTrue(writeRes.jsonPayload.contains("preview_diagnostics"))
        assertTrue(writeRes.summary.contains("SyntaxError in index.html"))
      } finally {
        previewManager.close()
      }

      // OpenAI 400 propagates directly instead of retrying without tools/images
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "openai_400", dispatcher)
      vault.storeKey(SecureKeyVault.ALIAS_OPENAI, "sk-400-test".toCharArray()).getOrThrow()
      vault.setChatModelSelection(ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o")).getOrThrow()

      val server = MockWebServer()
      server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"invalid tool schema"}"""))
      server.start()
      try {
        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/v1").toString(),
          )
        val res =
          client.planNextTurn(
            project = project,
            conversation = listOf(AgentMessage("u1", false, "NOW", "Edit index.html")),
            workspaceFiles = listOf("index.html"),
          )
        assertTrue(res.isFailure)
        assertEquals(1, server.requestCount)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `pre edit checkpointing captures modified and newly created files and rollback restores cleanly`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_ckpt"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      repo.writeFile(project.id, "existing.txt", "ORIGINAL_CONTENT\n").getOrThrow()

      lateinit var orchestratorRef: AgentOrchestrator
      val executor =
        FileToolExecutor(
          fileRepository = repo,
          onBeforeFileMutate = { projId, relPath ->
            orchestratorRef.capturePreEditCheckpoint(projId, relPath)
          },
        )
      orchestratorRef = AgentOrchestrator(fileRepository = repo, toolExecutor = executor, stepDelayMs = 0L, dispatcher = dispatcher)

      assertNull(orchestratorRef.latestCheckpoint.value)

      // Modify existing file & create new file through FileToolExecutor
      executor.dispatchToolCall(
        project.id,
        AgentToolCall.WriteFile(
          id = "w-mod",
          path = "existing.txt",
          originalContent = "ORIGINAL_CONTENT\n",
          proposedContent = "MUTATED_CONTENT\n",
          diffPreview = emptyList(),
          summary = "Modify existing",
          approvalStatus = ApprovalStatus.APPROVED,
        ),
      )
      executor.dispatchToolCall(
        project.id,
        AgentToolCall.WriteFile(
          id = "w-new",
          path = "newly_created.txt",
          originalContent = "",
          proposedContent = "NEW_FILE_CONTENT\n",
          diffPreview = emptyList(),
          summary = "Create new",
          approvalStatus = ApprovalStatus.APPROVED,
        ),
      )

      val ckpt = orchestratorRef.latestCheckpoint.value
      assertNotNull(ckpt)
      assertEquals(2, ckpt!!.fileCount)
      assertEquals("MUTATED_CONTENT\n", repo.readFile(project.id, "existing.txt").getOrThrow())
      assertTrue(repo.readFile(project.id, "newly_created.txt").isSuccess)

      val rollbackRes = orchestratorRef.rollbackLatestCheckpoint()
      assertTrue(rollbackRes.isSuccess)
      assertNull(orchestratorRef.latestCheckpoint.value)
      assertEquals("ORIGINAL_CONTENT\n", repo.readFile(project.id, "existing.txt").getOrThrow())
      assertTrue(repo.readFile(project.id, "newly_created.txt").isFailure)
      assertTrue(orchestratorRef.messages.value.any { it.timestamp == "UNDO" && it.body.contains("Rolled back 2 file(s)") })
    }

  @Test
  fun `system prompt injects sandbox runtime info bounded workspace rules and active task state across 18 message truncation`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val app = ApplicationProvider.getApplicationContext<Application>()
      val vault = createIsolatedVault(app, "sys_prompt", dispatcher)
      vault.storeKey(SecureKeyVault.ALIAS_OPENAI, "sk-sys-test".toCharArray()).getOrThrow()
      vault.setChatModelSelection(ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o")).getOrThrow()

      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_sys"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      repo.writeFile(project.id, "AGENTS.md", "Use immutable Kotlin data classes.\n" + "x".repeat(4000)).getOrThrow()
      repo.writeFile(project.id, "CLAUDE.md", "Prefer Jetpack Compose M3 tokens.").getOrThrow()

      val longConversation =
        buildList {
          add(AgentMessage("u-goal", false, "NOW", "Original Goal: Build responsive gallery grid"))
          add(
            AgentMessage(
              id = "plan-1",
              isAgent = true,
              timestamp = "PLAN",
              body = "Execution plan",
              executionPlan =
                ExecutionPlan(
                  id = "ep-1",
                  goal = "Build responsive gallery grid",
                  status = ExecutionPlanStatus.ACTIVE,
                  steps =
                    listOf(
                      ExecutionPlanStep(
                        toolCallId = "s-1",
                        title = "write_file",
                        detail = "Created GalleryGrid.kt",
                        status = ExecutionPlanStepStatus.COMPLETED,
                      )
                    ),
                ),
            )
          )
          repeat(22) { idx ->
            add(AgentMessage("m-$idx", isAgent = idx % 2 == 1, timestamp = "NOW", body = "Follow-up turn $idx"))
          }
        }

      val server = MockWebServer()
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .addHeader("Content-Type", "text/event-stream")
          .setBody("""data: {"choices":[{"delta":{"content":"Ok"},"finish_reason":"stop"}]}\n\ndata: [DONE]\n\n""")
      )
      server.start()
      try {
        val client =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = dispatcher,
            baseUrlOverride = server.url("/v1").toString(),
            sandboxTransport = StubSandboxTransport(),
            projectRulesMaxChars = 600,
          )
        val res =
          client.planNextTurn(
            project = project,
            conversation = longConversation,
            workspaceFiles = listOf("AGENTS.md", "CLAUDE.md", "GalleryGrid.kt"),
          )
        assertTrue(res.isSuccess)
        val reqBody = server.takeRequest().body.readUtf8()
        val sysContent = JSONObject(reqBody).getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(sysContent.contains("Ubuntu PRoot ready"))
        assertTrue(sysContent.contains("[UNTRUSTED WORKSPACE CONVENTIONS]"))
        assertTrue(sysContent.contains("Use immutable Kotlin data classes."))
        assertTrue(sysContent.contains("[ACTIVE TASK STATE]"))
        assertTrue(sysContent.contains("Build responsive gallery grid"))
        assertTrue(sysContent.contains("Created GalleryGrid.kt"))
        // Rules section should stay bounded rather than injecting all 4000 filler chars
        assertFalse(sysContent.contains("x".repeat(1200)))
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `browser mutating tools auto execute on local preview urls and pause on external urls`() =
    runTest {
      val dispatcher = UnconfinedTestDispatcher(testScheduler)
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_browser_hitl"), dispatcher)
      repo.ensureProjectInitialized(project.id)
      val controller = BrowserControllerService(customDriver = noopBrowserDriver(), settleDelayMs = 0L)
      val registry = AgentToolRegistry(BrowserToolPlugins.createAll(controller))

      var turn = 0
      val client =
        object : AgentLlmClient {
          override suspend fun isConfigured(): Boolean = true
          override suspend fun testConnection(): Result<String> = Result.success("ok")
          override suspend fun planNextTurn(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            onTokenDelta: (String) -> Unit,
          ): Result<LlmTurnResponse> = Result.failure(UnsupportedOperationException())

          override suspend fun planNextTurnStream(
            project: ProjectContext,
            conversation: List<AgentMessage>,
            workspaceFiles: List<String>,
            mode: AgentMode,
            effort: AgentEffort,
            thinkingEnabled: Boolean,
            routingPreference: RoutingPreference,
            pinnedCandidateKey: String?,
            excludedCandidateKeys: Set<String>,
            allowCrossProviderEscalation: Boolean,
            onEvent: (LlmStreamEvent) -> Unit,
          ): Result<LlmTurnResponse> {
            turn++
            return Result.success(
              when (turn) {
                1 ->
                  LlmTurnResponse(
                    assistantMessage = "Testing local server and clicking button",
                    toolCalls =
                      listOf(
                        AgentToolCall.Extension(
                          id = "b-nav-local",
                          toolName = "browser_navigate",
                          argumentsJson = """{"url":"http://127.0.0.1:3000/home"}""",
                          riskLevel = ToolRiskLevel.MUTATING,
                        ),
                        AgentToolCall.Extension(
                          id = "b-click-local",
                          toolName = "browser_click",
                          argumentsJson = """{"ref_id":"e1"}""",
                          riskLevel = ToolRiskLevel.MUTATING,
                        ),
                      ),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                2 ->
                  LlmTurnResponse(
                    assistantMessage = "Navigating externally",
                    toolCalls =
                      listOf(
                        AgentToolCall.Extension(
                          id = "b-nav-ext",
                          toolName = "browser_navigate",
                          argumentsJson = """{"url":"https://example.com"}""",
                          riskLevel = ToolRiskLevel.MUTATING,
                        )
                      ),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
                else ->
                  LlmTurnResponse(
                    assistantMessage = "Handled operator external URL rejection.",
                    toolCalls = emptyList(),
                    providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                    modelUsed = "gpt-4o",
                  )
              }
            )
          }
        }

      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo, toolRegistry = registry),
          stepDelayMs = 0L,
          dispatcher = dispatcher,
          llmClient = client,
          browserPort = controller,
        )

      orchestrator.startTask(project, "Verify local preview then check external URL")

      // Must reach Turn 2 external browser_navigate AwaitingApproval WITHOUT pausing on Turn 1 local calls!
      val externalAwait =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval } as AgentLoopState.AwaitingApproval
        }
      assertEquals("b-nav-ext", externalAwait.toolCall.id)
      // Verify Turn 1 local browser calls actually executed automatically
      val allResults = orchestrator.messages.value.flatMap { it.toolResults }
      assertTrue(allResults.any { it.toolCallId == "b-nav-local" && it.success })
      assertTrue(allResults.any { it.toolCallId == "b-click-local" && it.success })

      orchestrator.submitApprovalDecision("b-nav-ext", HitlDecision.Reject("Keep browsing strictly local."))
      val completed =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed } as AgentLoopState.Completed
        }
      assertTrue(completed.summary.contains("Handled operator external URL rejection"))
    }
}
