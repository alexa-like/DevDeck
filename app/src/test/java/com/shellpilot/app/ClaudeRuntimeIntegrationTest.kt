package com.shellpilot.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.auth.GitHubAuthManager
import com.shellpilot.app.data.git.GitHubRepositoryClient
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.ProotClaudeBridgeTransport
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.agent.AgentEngineEvent
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.AgentSessionConfig
import com.shellpilot.app.domain.agent.AgentSessionState
import com.shellpilot.app.domain.agent.ClaudeAgentEngine
import com.shellpilot.app.domain.agent.ClaudeBridgePaths
import com.shellpilot.app.domain.agent.ClaudeBridgeProcessHandle
import com.shellpilot.app.domain.agent.ClaudeBridgeTransport
import com.shellpilot.app.domain.agent.ClaudeProviderResolver
import com.shellpilot.app.domain.agent.ClaudeSessionStore
import com.shellpilot.app.domain.agent.EngineRoutingDecision
import com.shellpilot.app.domain.agent.EphemeralGuestSecretFile
import com.shellpilot.app.domain.agent.ExistingAgentEngine
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.ProviderCompatibilityErrorKind
import com.shellpilot.app.domain.agent.ClaudeBackendKind
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainViewModel
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClaudeRuntimeIntegrationTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private val sampleProject =
    ProjectContext(
      id = "proj-runtime",
      name = "runtime-workspace",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/proj-runtime",
    )

  private fun createIsolatedContext(
    filesDir: File,
    cacheDir: File,
    nativeLibDir: File,
  ): Context {
    val base = ApplicationProvider.getApplicationContext<Application>()
    val info =
      ApplicationInfo(base.applicationInfo).apply {
        this.nativeLibraryDir = nativeLibDir.absolutePath
      }
    return object : ContextWrapper(base) {
      override fun getFilesDir(): File = filesDir
      override fun getCacheDir(): File = cacheDir
      override fun getApplicationInfo(): ApplicationInfo = info
      override fun getApplicationContext(): Context = this
    }
  }

  private fun createIsolatedVault(name: String): SecureKeyVault {
    val filesDir = tempFolder.newFolder("${name}_files")
    val cacheDir = tempFolder.newFolder("${name}_cache")
    val nativeDir = tempFolder.newFolder("${name}_native")
    val ctx = createIsolatedContext(filesDir, cacheDir, nativeDir)
    val prefs = ctx.getSharedPreferences("${name}_prefs", Context.MODE_PRIVATE)
    return SecureKeyVault(ctx, Dispatchers.IO, preferencesOverride = prefs)
  }

  private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition() && System.currentTimeMillis() < deadline) {
      ShadowLooper.idleMainLooper()
      Thread.sleep(20L)
    }
    ShadowLooper.idleMainLooper()
    assertTrue("Timed out after ${timeoutMs}ms waiting for condition", condition())
  }

  @Test
  fun `prootClaudeBridgeTransport gates unprovisioned runtime, extracts real SDK assets with symlinked node, and cleans secret files`() =
    runBlocking {
      val filesDir = tempFolder.newFolder("proot_files")
      val cacheDir = tempFolder.newFolder("proot_cache")
      val nativeDir = tempFolder.newFolder("proot_native")
      val context = createIsolatedContext(filesDir, cacheDir, nativeDir)
      val fileRepo = LocalWorkspaceFileRepository(File(filesDir, "ubuntu-rootfs/root/projects"))
      val sandbox = SandboxTerminalClient(fileRepo, Dispatchers.IO, context = context)
      val transport = ProotClaudeBridgeTransport(context, sandbox)

      assertFalse(transport.isRuntimeReady())
      val unprovisioned = transport.ensureBridgeInstalled()
      assertTrue(unprovisioned.isFailure)
      assertTrue(
        unprovisioned.exceptionOrNull()?.message?.contains("Ubuntu / PRoot is not provisioned yet") == true
      )

      File(nativeDir, "libproot.so").writeBytes(byteArrayOf(0x7f, 0x45, 0x4c, 0x46))
      val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
      File(rootfs, "bin").mkdirs()
      File(rootfs, "usr/bin").mkdirs()
      File(rootfs, "bin/sh").writeText("#!/bin/sh\n")
      File(rootfs, "usr/bin/apt-get").writeText("#!/bin/sh\n")
      val nodeLink = File(rootfs, "usr/bin/node")
      val symlinkCreated =
        runCatching {
          Files.createSymbolicLink(nodeLink.toPath(), Paths.get("/etc/alternatives/node"))
          true
        }.getOrDefault(false)
      if (!symlinkCreated) {
        nodeLink.writeText("#!/bin/sh\n")
      } else {
        assertFalse(nodeLink.exists())
        assertTrue(Files.isSymbolicLink(nodeLink.toPath()))
      }

      val hostBridgeDir = File(rootfs, "root/.shellpilot/claude-bridge").apply { mkdirs() }
      File(hostBridgeDir, "node_modules/@anthropic-ai/claude-agent-sdk").mkdirs()
      File(hostBridgeDir, "node_modules/@anthropic-ai/claude-agent-sdk/package.json")
        .writeText("""{"name":"@anthropic-ai/claude-agent-sdk","version":"0.3.340"}""")

      waitUntil { transport.isRuntimeReady() }
      assertTrue(transport.isRuntimeReady())

      val paths = transport.ensureBridgeInstalled().getOrThrow()
      assertEquals(ProotClaudeBridgeTransport.GUEST_BRIDGE_DIR + "/bridge.mjs", paths.guestBridgeScriptPath)
      val pkgJson = File(paths.hostBridgeDir, "package.json").readText()
      val bridgeMjs = File(paths.hostBridgeDir, "bridge.mjs").readText()
      val shaMarker = File(paths.hostBridgeDir, ".bridge-version-sha256").readText().trim()

      assertTrue(pkgJson.contains("\"@anthropic-ai/claude-agent-sdk\": \"^0.3.340\""))
      assertTrue(bridgeMjs.contains("createSdkMcpServer"))
      assertTrue(bridgeMjs.contains("canUseTool"))
      assertTrue(bridgeMjs.contains("PreToolUse"))
      assertEquals(64, shaMarker.length)
      assertTrue(File(paths.hostBridgeDir, "bridge.mjs").canExecute())

      val secret = transport.writeEphemeralSecretFile("vertex-sa", """{"type":"service_account"}""").getOrThrow()
      assertTrue(secret.guestPath.startsWith("/tmp/vertex-sa_"))
      assertTrue(secret.hostFile.exists())
      assertEquals("""{"type":"service_account"}""", secret.hostFile.readText())
      secret.cleanup()
      assertFalse(secret.hostFile.exists())
    }

  @Test
  fun `userPreferencesRepository persists and isolates Claude session IDs across simulated restarts`() =
    runBlocking {
      val prefsDir = tempFolder.newFolder("datastore_restart")
      val prefsFile = File(prefsDir, "shellpilot_user_prefs.preferences_pb")

      val scope1Job = SupervisorJob()
      val scope1 = CoroutineScope(scope1Job + Dispatchers.IO)
      val store1 = PreferenceDataStoreFactory.create(scope = scope1) { prefsFile }
      val repo1 = UserPreferencesRepository(store1)
      repo1.setClaudeSessionId("chat-alpha", "sess-alpha-001")
      repo1.setClaudeSessionId("chat-beta", "sess-beta-002")
      assertEquals("sess-alpha-001", repo1.getClaudeSessionId("chat-alpha"))
      assertEquals("sess-beta-002", repo1.getClaudeSessionId("chat-beta"))
      scope1.cancel()
      scope1Job.join()

      val scope2Job = SupervisorJob()
      val scope2 = CoroutineScope(scope2Job + Dispatchers.IO)
      try {
        val store2 = PreferenceDataStoreFactory.create(scope = scope2) { prefsFile }
        val repo2 = UserPreferencesRepository(store2)
        assertEquals("sess-alpha-001", repo2.getClaudeSessionId("chat-alpha"))
        assertEquals("sess-beta-002", repo2.getClaudeSessionId("chat-beta"))

        repo2.clearClaudeSessionId("chat-alpha")
        assertNull(repo2.getClaudeSessionId("chat-alpha"))
        assertEquals("sess-beta-002", repo2.getClaudeSessionId("chat-beta"))
      } finally {
        scope2.cancel()
        scope2Job.join()
      }
    }

  @Test
  fun `providerCompatibilityRouting preserves free keyless and BYOK non-Anthropic providers while routing Anthropic to Claude Agent SDK`() =
    runBlocking {
      val vault = createIsolatedVault("compat_routing")
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_compat"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)
      val bridge = RecordingRuntimeBridge(tempFolder.newFolder("bridge_compat"))
      val server = MockWebServer()
      server.start()

      try {
        val sseResponse =
          buildString {
            append("""data: {"choices":[{"delta":{"content":"Free keyless reply via existing engine."}}]}""" + "\n\n")
            append("data: [DONE]\n\n")
          }
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(sseResponse)
        )

        val llmClient =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = repo,
            okHttpClient = OkHttpClient(),
            ioDispatcher = Dispatchers.IO,
            baseUrlOverride = server.url("/v1").toString(),
          )
        val claudeEngine =
          ClaudeAgentEngine(
            bridgeTransport = bridge,
            providerResolver = ClaudeProviderResolver(vault),
            fileRepository = repo,
            toolExecutor = FileToolExecutor(repo),
          )
        val orchestrator =
          AgentOrchestrator(
            fileRepository = repo,
            toolExecutor = FileToolExecutor(repo),
            stepDelayMs = 0L,
            dispatcher = Dispatchers.Default,
            llmClient = llmClient,
            claudeAgentEngine = claudeEngine,
            activeChatIdProvider = { "chat-compat" },
          )

        // 1. Default GlobalAuto with NO keys routes to ExistingAgentEngine using free keyless providers!
        assertEquals(ChatModelSelection.GlobalAuto, vault.observeChatModelSelection().value)
        orchestrator.startTask(sampleProject, "Respond with free provider")
        val freeCompleted =
          withTimeout(5_000) {
            orchestrator.loopState.first {
              it is AgentLoopState.Completed || it is AgentLoopState.Error
            }
          }
        assertTrue("Expected Completed from free provider, got $freeCompleted", freeCompleted is AgentLoopState.Completed)
        assertEquals(ExistingAgentEngine.ENGINE_ID, orchestrator.activeEngineId.value)
        assertEquals(0, bridge.recordedStartRequests.size)
        assertTrue(
          orchestrator.messages.value.any { it.body.contains("Free keyless reply via existing engine.") }
        )

        // 2. Selecting OpenAI without a key must route to ExistingAgentEngine and report BYOK key error (never Claude SDK error).
        vault.setChatModelSelection(ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o-mini")).getOrThrow()
        orchestrator.startTask(sampleProject, "Test OpenAI without key")
        val missingOpenAiErr =
          withTimeout(5_000) {
            orchestrator.loopState.first { it is AgentLoopState.Error } as AgentLoopState.Error
          }
        assertEquals(ExistingAgentEngine.ENGINE_ID, orchestrator.activeEngineId.value)
        assertFalse(missingOpenAiErr.message.contains("Claude Agent SDK"))
        assertTrue(missingOpenAiErr.message.contains("BYOK API key required"))

        // 3. Selecting Anthropic WITH key routes cleanly to ClaudeAgentEngine!
        vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-compat-test".toCharArray()).getOrThrow()
        vault.setChatModelSelection(
          ChatModelSelection.SpecificModel("anthropic", "Anthropic", "claude-sonnet-4-20250514")
        ).getOrThrow()
        orchestrator.startTask(sampleProject, "Test Anthropic via Claude SDK")
        withTimeout(5_000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed }
        }
        assertEquals(ClaudeAgentEngine.ENGINE_ID, orchestrator.activeEngineId.value)
        assertEquals(1, bridge.recordedStartRequests.size)

        // 4. GlobalAuto with ALWAYS_FREE preserves free keyless providers on ExistingAgentEngine even when paid Anthropic key exists!
        vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(
              """data: {"choices":[{"delta":{"content":"Always free preserved."}}]}""" + "\n\ndata: [DONE]\n\n"
            )
        )
        orchestrator.startTask(
          project = sampleProject,
          userPrompt = "Run under always free preference",
          routingPreference = RoutingPreference.ALWAYS_FREE,
        )
        withTimeout(5_000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed }
        }
        assertEquals(ExistingAgentEngine.ENGINE_ID, orchestrator.activeEngineId.value)
        assertEquals(1, bridge.recordedStartRequests.size)

        // 5. Explicit switch back to free keyless Pollinations works seamlessly via ExistingAgentEngine.
        vault.setChatModelSelection(
          ChatModelSelection.SpecificModel("pollinations", "Pollinations AI", "openai")
        ).getOrThrow()
        server.enqueue(
          MockResponse()
            .setResponseCode(200)
            .addHeader("Content-Type", "text/event-stream")
            .setBody(
              """data: {"choices":[{"delta":{"content":"Pollinations direct reply."}}]}""" + "\n\ndata: [DONE]\n\n"
            )
        )
        orchestrator.startTask(sampleProject, "Run on Pollinations")
        withTimeout(5_000) {
          orchestrator.loopState.first { it is AgentLoopState.Completed }
        }
        assertEquals(ExistingAgentEngine.ENGINE_ID, orchestrator.activeEngineId.value)
        assertTrue(orchestrator.messages.value.any { it.body.contains("Pollinations direct reply.") })
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `claudeProviderResolver classifies unsupported protocol, missing auth, invalid endpoint, unsupported model, and unconfigured errors clearly`() =
    runBlocking {
      // 1. Unconfigured when GlobalAuto has zero Anthropic providers and fallback disabled
      val uncfgVault = createIsolatedVault("err_uncfg")
      val uncfgDecision =
        ClaudeProviderResolver(uncfgVault).resolveEngineForActiveSelection(hasExistingEngineFallback = false)
      assertTrue(uncfgDecision is EngineRoutingDecision.Failure)
      assertEquals(
        ProviderCompatibilityErrorKind.UNCONFIGURED_CLAUDE_PROVIDER,
        (uncfgDecision as EngineRoutingDecision.Failure).kind,
      )

      // 2. Unsupported API protocol (OpenAI-compatible when Claude SDK is required directly)
      uncfgVault.setChatModelSelection(ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o-mini")).getOrThrow()
      val protoDecision =
        ClaudeProviderResolver(uncfgVault).resolveEngineForActiveSelection(hasExistingEngineFallback = false)
      assertTrue(protoDecision is EngineRoutingDecision.Failure)
      assertEquals(
        ProviderCompatibilityErrorKind.UNSUPPORTED_PROTOCOL,
        (protoDecision as EngineRoutingDecision.Failure).kind,
      )

      // 3. Missing authentication on selected Anthropic provider
      val authVault = createIsolatedVault("err_auth")
      authVault.setChatModelSelection(
        ChatModelSelection.SpecificModel("anthropic", "Anthropic", "claude-sonnet-4-20250514")
      ).getOrThrow()
      val authDecision =
        ClaudeProviderResolver(authVault).resolveEngineForActiveSelection(hasExistingEngineFallback = true)
      assertTrue(authDecision is EngineRoutingDecision.Failure)
      assertEquals(
        ProviderCompatibilityErrorKind.MISSING_AUTHENTICATION,
        (authDecision as EngineRoutingDecision.Failure).kind,
      )

      // 4. Unsupported non-Claude model explicitly chosen on official Anthropic endpoint
      authVault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-valid".toCharArray()).getOrThrow()
      authVault.setChatModelSelection(
        ChatModelSelection.SpecificModel("anthropic", "Anthropic", "gpt-4o")
      ).getOrThrow()
      val modelDecision =
        ClaudeProviderResolver(authVault).resolveEngineForActiveSelection(hasExistingEngineFallback = true)
      assertTrue(modelDecision is EngineRoutingDecision.Failure)
      assertEquals(
        ProviderCompatibilityErrorKind.UNSUPPORTED_MODEL,
        (modelDecision as EngineRoutingDecision.Failure).kind,
      )

      // 5. Invalid endpoint URL on custom Anthropic gateway (simulated persisted invalid URL)
      val invalidEndpointProvider =
        com.shellpilot.app.domain.model.SavedProviderConfig(
          providerId = "custom_bad_gw",
          displayName = "Bad Gateway",
          slug = "custom-bad-gw",
          protocol = LlmProviderType.ANTHROPIC,
          baseUrl = "ftp://not-valid-endpoint",
          keystoreAlias = "byok_custom_bad_gw",
          defaultModel = "claude-sonnet-4-20250514",
          isCustom = true,
          isKeyConfigured = true,
        )
      val endpointVaultBase = createIsolatedVault("err_endpoint")
      endpointVaultBase.storeKey("byok_custom_bad_gw", "gw-token".toCharArray()).getOrThrow()
      val endpointProvidersState =
        kotlinx.coroutines.flow.MutableStateFlow(listOf(invalidEndpointProvider))
      val endpointSelectionState =
        kotlinx.coroutines.flow.MutableStateFlow<ChatModelSelection>(
          ChatModelSelection.ProviderAuto(
            invalidEndpointProvider.providerId,
            invalidEndpointProvider.slug,
            invalidEndpointProvider.displayName,
          )
        )
      val endpointVault =
        object : com.shellpilot.app.domain.repository.KeyVaultRepository by endpointVaultBase {
          override fun observeProviderConfigs() = endpointProvidersState
          override fun observeChatModelSelection() = endpointSelectionState
        }
      val endpointDecision =
        ClaudeProviderResolver(endpointVault).resolveEngineForActiveSelection(hasExistingEngineFallback = true)
      assertTrue(endpointDecision is EngineRoutingDecision.Failure)
      assertEquals(
        ProviderCompatibilityErrorKind.INVALID_ENDPOINT,
        (endpointDecision as EngineRoutingDecision.Failure).kind,
      )
    }

  @Test
  fun `agentEngine interface manages session lifecycle, streaming, resume, and cancellation across both engines`() =
    runBlocking {
      val vault = createIsolatedVault("engine_iface")
      vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-iface".toCharArray()).getOrThrow()
      vault.setChatModelSelection(
        ChatModelSelection.SpecificModel("anthropic", "Anthropic", "claude-sonnet-4-20250514")
      ).getOrThrow()
      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_iface"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)
      val bridge = RecordingRuntimeBridge(tempFolder.newFolder("bridge_iface"))

      val claudeEngine =
        ClaudeAgentEngine(
          bridgeTransport = bridge,
          providerResolver = ClaudeProviderResolver(vault),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
        )
      val events = CopyOnWriteArrayList<AgentEngineEvent>()
      val collector = launch(Dispatchers.Unconfined) { claudeEngine.streamEvents().collect { events += it } }

      val cfg = AgentSessionConfig(project = sampleProject, chatId = "iface-chat")
      val started = claudeEngine.startSession(cfg).getOrThrow()
      assertEquals(ClaudeAgentEngine.ENGINE_ID, started.engineId)
      assertEquals(AgentSessionState.IDLE, claudeEngine.getSessionStatus().state)

      claudeEngine.sendMessage("Run interface check").getOrThrow()
      waitUntil { claudeEngine.getSessionStatus().state == AgentSessionState.COMPLETED }
      assertTrue(events.any { it is AgentEngineEvent.TextDelta })
      assertTrue(events.any { it is AgentEngineEvent.Completed })

      val resumed = claudeEngine.resumeSession("sess-resumed-xyz", cfg).getOrThrow()
      assertEquals("sess-resumed-xyz", resumed.sessionId)
      claudeEngine.cancelSession()
      assertEquals(AgentSessionState.CANCELLED, claudeEngine.getSessionStatus().state)
      collector.cancel()

      // ExistingAgentEngine lifecycle
      val existingEngine =
        ExistingAgentEngine(
          llmClient = null,
          runner = { _, _ -> },
        )
      val existingStarted = existingEngine.startSession(cfg).getOrThrow()
      assertEquals(ExistingAgentEngine.ENGINE_ID, existingStarted.engineId)
      existingEngine.sendMessage("Ping existing engine").getOrThrow()
      assertEquals(AgentSessionState.COMPLETED, existingEngine.getSessionStatus().state)
      existingEngine.cancelSession()
      assertEquals(AgentSessionState.CANCELLED, existingEngine.getSessionStatus().state)
    }

  @Test
  fun `default MainViewModel boots GlobalAuto cleanly without false Claude error and clears session on ClearConversation`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val prefsRepo = UserPreferencesRepository.create(app)
      val vm = MainViewModel(app)

      vm.onEvent(MainUiEvent.SubmitAgentPrompt("Cold start diagnostic prompt"))

      waitUntil(timeoutMs = 8_000L) {
        vm.uiState.value.isThemeLoaded &&
          vm.uiState.value.activeChatId != null &&
          vm.uiState.value.messages.any { !it.isAgent && it.body == "Cold start diagnostic prompt" }
      }

      val activeChatId = vm.uiState.value.activeChatId!!
      waitUntil(timeoutMs = 8_000L) {
        vm.uiState.value.loopState !is AgentLoopState.Idle
      }
      Thread.sleep(150L)
      ShadowLooper.idleMainLooper()
      assertFalse(
        "Default GlobalAuto must not show 'No Claude Agent SDK compatible provider is configured.'",
        vm.uiState.value.messages.any {
          it.body.contains("No Claude Agent SDK compatible provider is configured.")
        }
      )
      val errMsg = (vm.uiState.value.loopState as? AgentLoopState.Error)?.message.orEmpty()
      assertFalse(
        "Default GlobalAuto must not error with Claude compatibility error, got: $errMsg",
        errMsg.contains("Claude Agent SDK")
      )

      prefsRepo.setClaudeSessionId(activeChatId, "sess-cold-start-seed")
      assertEquals("sess-cold-start-seed", prefsRepo.getClaudeSessionId(activeChatId))

      vm.onEvent(MainUiEvent.ClearConversation)
      waitUntil(timeoutMs = 5_000L) {
        runBlocking { prefsRepo.getClaudeSessionId(activeChatId) } == null
      }
    }

  @Test
  fun `mainViewModel preserves Claude session resume across multi-turn prompts, simulated app restart, chat switching, and clear`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val isolatedFiles = tempFolder.newFolder("vm_files")
      val isolatedCache = tempFolder.newFolder("vm_cache")
      val isolatedNative = tempFolder.newFolder("vm_native")
      val vmContext = createIsolatedContext(isolatedFiles, isolatedCache, isolatedNative)

      val db = ShellPilotDatabase.createInMemory(app)
      val prefsDir = tempFolder.newFolder("vm_datastore")
      val prefsFile = File(prefsDir, "shellpilot_vm_prefs.preferences_pb")

      suspend fun withPrefsScope(block: suspend (UserPreferencesRepository) -> Unit) {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        try {
          val store = PreferenceDataStoreFactory.create(scope = scope) { prefsFile }
          block(UserPreferencesRepository(store))
        } finally {
          scope.cancel()
          job.join()
        }
      }

      val bridge = RecordingRuntimeBridge(tempFolder.newFolder("bridge_runtime"))

      fun buildViewModel(
        prefsRepo: UserPreferencesRepository,
        activeChatRef: AtomicReference<() -> String?>,
      ): MainViewModel {
        val fileRepo = LocalWorkspaceFileRepository(File(isolatedFiles, "workspaces"))
        val vault = SecureKeyVault(vmContext)
        runBlocking {
          vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-runtime-test".toCharArray())
          vault.setChatModelSelection(
            ChatModelSelection.SpecificModel(
              providerId = "anthropic",
              providerName = "Anthropic",
              modelId = "claude-sonnet-4-20250514",
            )
          )
        }
        val gitClient =
          GitHubRepositoryClient(
            keyVault = vault,
            fileRepository = fileRepo,
            okHttpClient = OkHttpClient(),
            workspaceDao = db.workspaceDao(),
          )
        val gitAuth = GitHubAuthManager(vault, gitClient)
        val sandbox = SandboxTerminalClient(fileRepo, Dispatchers.IO)
        val market = MarketStreamEngine()
        val workspaceRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo)
        val llmClient =
          LiveAgentLlmClient(
            keyVault = vault,
            fileRepository = fileRepo,
            sandboxTransport = sandbox,
          )
        val sessionStore =
          object : ClaudeSessionStore {
            override suspend fun getSessionId(chatId: String): String? =
              prefsRepo.getClaudeSessionId(chatId)

            override suspend fun saveSessionId(chatId: String, sessionId: String) {
              prefsRepo.setClaudeSessionId(chatId, sessionId)
            }

            override suspend fun clearSessionId(chatId: String) {
              prefsRepo.clearClaudeSessionId(chatId)
            }
          }
        val fileToolExecutor = FileToolExecutor(fileRepo, sandbox, market, gitClient)
        val claudeEngine =
          ClaudeAgentEngine(
            bridgeTransport = bridge,
            providerResolver = ClaudeProviderResolver(vault),
            fileRepository = fileRepo,
            toolExecutor = fileToolExecutor,
            sessionStore = sessionStore,
          )
        val orchestrator =
          AgentOrchestrator(
            fileRepository = fileRepo,
            toolExecutor = fileToolExecutor,
            initialMessages = workspaceRepo.getInitialMessages(),
            stepDelayMs = 0L,
            llmClient = llmClient,
            sandboxTransport = sandbox,
            claudeAgentEngine = claudeEngine,
            activeChatIdProvider = { activeChatRef.get().invoke() },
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
        lateinit var chatAId: String
        lateinit var chatBId: String

        withPrefsScope { prefsRepo ->
          val activeChatRef = AtomicReference<() -> String?> { null }
          val vm1 = buildViewModel(prefsRepo, activeChatRef)
          activeChatRef.set { vm1.uiState.value.activeChatId }

          waitUntil { vm1.uiState.value.isThemeLoaded && vm1.uiState.value.activeChatId != null }
          chatAId = vm1.uiState.value.activeChatId!!

          vm1.onEvent(MainUiEvent.SubmitAgentPrompt("Initialize feature alpha"))
          waitUntil {
            vm1.uiState.value.loopState is AgentLoopState.Completed &&
              bridge.recordedStartRequests.size == 1
          }
          assertEquals("", bridge.recordedStartRequests[0].optString("resumeSessionId"))
          assertEquals("sess-chatA-1", prefsRepo.getClaudeSessionId(chatAId))

          vm1.onEvent(MainUiEvent.StartNewChat)
          waitUntil {
            vm1.uiState.value.chats.size == 2 &&
              vm1.uiState.value.activeChatId != null &&
              vm1.uiState.value.activeChatId != chatAId
          }
          chatBId = vm1.uiState.value.activeChatId!!
          vm1.onEvent(MainUiEvent.SubmitAgentPrompt("Initialize feature beta"))
          waitUntil {
            vm1.uiState.value.loopState is AgentLoopState.Completed &&
              bridge.recordedStartRequests.size == 2
          }
          assertEquals("", bridge.recordedStartRequests[1].optString("resumeSessionId"))
          assertEquals("sess-chatB-2", prefsRepo.getClaudeSessionId(chatBId))
          assertEquals("sess-chatA-1", prefsRepo.getClaudeSessionId(chatAId))

          vm1.onEvent(MainUiEvent.SelectChat(chatAId))
          vm1.onEvent(MainUiEvent.SubmitAgentPrompt("Continue feature alpha before switch settles"))
          waitUntil {
            vm1.uiState.value.loopState is AgentLoopState.Completed &&
              bridge.recordedStartRequests.size == 3
          }
          assertEquals("sess-chatA-1", bridge.recordedStartRequests[2].optString("resumeSessionId"))
        }

        withPrefsScope { prefsRepoRestarted ->
          val activeChatRef = AtomicReference<() -> String?> { null }
          val vm2 = buildViewModel(prefsRepoRestarted, activeChatRef)
          activeChatRef.set { vm2.uiState.value.activeChatId }

          waitUntil {
            vm2.uiState.value.isThemeLoaded &&
              vm2.uiState.value.activeChatId == chatAId
          }

          vm2.onEvent(MainUiEvent.SubmitAgentPrompt("Follow-up after app restart"))
          waitUntil {
            vm2.uiState.value.loopState is AgentLoopState.Completed &&
              bridge.recordedStartRequests.size == 4
          }
          assertEquals("sess-chatA-1", bridge.recordedStartRequests[3].optString("resumeSessionId"))

          vm2.onEvent(MainUiEvent.ClearConversation)
          waitUntil {
            runBlocking { prefsRepoRestarted.getClaudeSessionId(chatAId) } == null
          }
          assertEquals("sess-chatB-2", prefsRepoRestarted.getClaudeSessionId(chatBId))

          vm2.onEvent(MainUiEvent.SelectChat(chatBId))
          waitUntil { vm2.uiState.value.activeChatId == chatBId }
          vm2.onEvent(MainUiEvent.SubmitAgentPrompt("Resume feature beta after restart"))
          waitUntil {
            vm2.uiState.value.loopState is AgentLoopState.Completed &&
              bridge.recordedStartRequests.size == 5
          }
          assertEquals("sess-chatB-2", bridge.recordedStartRequests[4].optString("resumeSessionId"))
        }
      } finally {
        db.close()
      }
    }

  @Test
  fun `claudeAgentSdk session initialization, payload handshake, event streaming, resume, and cancellation`() =
    runBlocking {
      val vault = createIsolatedVault("sdk_session_init")
      vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-session-init-token".toCharArray()).getOrThrow()
      vault.setChatModelSelection(
        ChatModelSelection.SpecificModel("anthropic", "Anthropic", "claude-sonnet-4-20250514")
      ).getOrThrow()

      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_sdk_init"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)
      val bridge = RecordingRuntimeBridge(tempFolder.newFolder("bridge_sdk_init"))

      val memorySessionStore =
        object : ClaudeSessionStore {
          val store = ConcurrentHashMap<String, String>()
          override suspend fun getSessionId(chatId: String): String? = store[chatId]
          override suspend fun saveSessionId(chatId: String, sessionId: String) { store[chatId] = sessionId }
          override suspend fun clearSessionId(chatId: String) { store.remove(chatId) }
        }

      val claudeEngine =
        ClaudeAgentEngine(
          bridgeTransport = bridge,
          providerResolver = ClaudeProviderResolver(vault),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          sessionStore = memorySessionStore,
        )

      val emittedEvents = CopyOnWriteArrayList<AgentEngineEvent>()
      val collector = launch(Dispatchers.Unconfined) {
        claudeEngine.streamEvents().collect { emittedEvents += it }
      }

      val sessionConfig =
        AgentSessionConfig(
          project = sampleProject,
          chatId = "chat-init-001",
          mode = AgentMode.BUILD,
          effort = AgentEffort.HIGH,
          thinkingEnabled = true,
          webSearchEnabled = false,
        )

      // 1. Initial Session Start
      val initialStatus = claudeEngine.startSession(sessionConfig).getOrThrow()
      assertEquals(ClaudeAgentEngine.ENGINE_ID, initialStatus.engineId)
      assertEquals("chat-init-001", initialStatus.chatId)
      assertEquals(sampleProject.id, initialStatus.projectId)
      assertEquals(AgentSessionState.IDLE, initialStatus.state)
      assertTrue(initialStatus.providerSummary?.contains("Anthropic API") == true)
      assertNull(initialStatus.sessionId)

      // 2. Send Message and Verify Bridge Handshake Payload
      claudeEngine.sendMessage("Refactor user authenticator").getOrThrow()
      waitUntil { claudeEngine.getSessionStatus().state == AgentSessionState.COMPLETED }

      assertEquals(1, bridge.recordedStartRequests.size)
      val startPayload = bridge.recordedStartRequests[0]
      assertEquals("start", startPayload.optString("type"))
      assertEquals("Refactor user authenticator", startPayload.optString("prompt"))
      assertEquals("/root/projects/proj-runtime", startPayload.optString("cwd"))
      assertEquals("BUILD", startPayload.optString("mode"))
      assertEquals("claude-sonnet-4-20250514", startPayload.optString("model"))
      assertEquals(35, startPayload.optInt("maxTurns")) // HIGH effort = 35 turns
      assertTrue(startPayload.optBoolean("thinkingEnabled"))
      assertEquals("", startPayload.optString("resumeSessionId"))
      assertEquals("sk-ant-session-init-token", startPayload.optJSONObject("env")?.optString("ANTHROPIC_API_KEY"))

      // 3. Verify Session ID was automatically persisted to sessionStore
      val persistedSessionId = memorySessionStore.getSessionId("chat-init-001")
      assertNotNull(persistedSessionId)
      assertEquals("sess-chatA-1", persistedSessionId)

      // 4. Verify Emitted Events
      assertTrue(emittedEvents.any { it is AgentEngineEvent.StatusChanged && it.status.state == AgentSessionState.STARTING })
      assertTrue(emittedEvents.any { it is AgentEngineEvent.TextDelta })
      assertTrue(emittedEvents.any { it is AgentEngineEvent.Completed })

      // 5. Resume Session with Stored ID
      val resumedStatus = claudeEngine.resumeSession(persistedSessionId!!, sessionConfig).getOrThrow()
      assertEquals(persistedSessionId, resumedStatus.sessionId)
      assertEquals(AgentSessionState.IDLE, resumedStatus.state)

      claudeEngine.sendMessage("Add rate limit unit test").getOrThrow()
      waitUntil { claudeEngine.getSessionStatus().state == AgentSessionState.COMPLETED }

      assertEquals(2, bridge.recordedStartRequests.size)
      val resumePayload = bridge.recordedStartRequests[1]
      assertEquals(persistedSessionId, resumePayload.optString("resumeSessionId"))
      assertEquals("Add rate limit unit test", resumePayload.optString("prompt"))

      // 6. Test Cancellation
      claudeEngine.cancelSession()
      assertEquals(AgentSessionState.CANCELLED, claudeEngine.getSessionStatus().state)
      assertTrue(emittedEvents.any { it is AgentEngineEvent.StatusChanged && it.status.state == AgentSessionState.CANCELLED })

      collector.cancel()
    }

  @Test
  fun `providerCompatibilityRouting full matrix verification across all protocols and configurations`() =
    runBlocking {
      val vault = createIsolatedVault("matrix_compat")
      val resolver = ClaudeProviderResolver(vault)

      // A. Free Keyless Providers -> MUST route to ExistingAgentEngine
      val freeProviders = listOf("pollinations", "kilo-gateway-free", "ai-horde")
      for (pid in freeProviders) {
        vault.setChatModelSelection(ChatModelSelection.ProviderAuto(pid, pid, pid)).getOrThrow()
        val decision = resolver.resolveEngineForActiveSelection(hasExistingEngineFallback = true)
        assertTrue("Expected UseExistingEngine for free provider $pid, got $decision", decision is EngineRoutingDecision.UseExistingEngine)
      }

      // B. OpenAI-compatible / Gemini BYOK Providers -> MUST route to ExistingAgentEngine
      val nonAnthropicByok = listOf("openai", "google", "groq", "openrouter", "mistral", "deepseek")
      for (pid in nonAnthropicByok) {
        vault.setChatModelSelection(ChatModelSelection.ProviderAuto(pid, pid, pid)).getOrThrow()
        val decision = resolver.resolveEngineForActiveSelection(hasExistingEngineFallback = true)
        assertTrue("Expected UseExistingEngine for BYOK provider $pid, got $decision", decision is EngineRoutingDecision.UseExistingEngine)
      }

      // C. Anthropic Claude WITH Key -> MUST route to ClaudeAgentEngine
      vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-valid-key".toCharArray()).getOrThrow()
      vault.setChatModelSelection(
        ChatModelSelection.SpecificModel("anthropic", "Anthropic", "claude-sonnet-4-20250514")
      ).getOrThrow()
      val anthropicDecision = resolver.resolveEngineForActiveSelection(hasExistingEngineFallback = true)
      assertTrue(anthropicDecision is EngineRoutingDecision.UseClaudeSdk)
      val resolvedSdk = (anthropicDecision as EngineRoutingDecision.UseClaudeSdk).resolved
      assertEquals(ClaudeBackendKind.ANTHROPIC_API, resolvedSdk.backendKind)
      assertEquals("sk-ant-valid-key", resolvedSdk.envVars["ANTHROPIC_API_KEY"])

      // D. Custom Anthropic Gateway -> MUST route to ClaudeAgentEngine
      val customGw =
        vault.saveCustomProvider(
          providerId = "test_custom_gw",
          displayName = "Custom Anthropic Proxy",
          baseUrl = "https://claude-proxy.internal.net/v1",
          protocol = LlmProviderType.ANTHROPIC,
          defaultModel = "claude-sonnet-4-20250514",
        ).getOrThrow()
      vault.storeKey(customGw.keystoreAlias, "Bearer gw-token-1234".toCharArray()).getOrThrow()
      vault.setChatModelSelection(
        ChatModelSelection.ProviderAuto(customGw.providerId, customGw.slug, customGw.displayName)
      ).getOrThrow()
      val gwDecision = resolver.resolveEngineForActiveSelection(hasExistingEngineFallback = true)
      assertTrue(gwDecision is EngineRoutingDecision.UseClaudeSdk)
      val resolvedGw = (gwDecision as EngineRoutingDecision.UseClaudeSdk).resolved
      assertEquals(ClaudeBackendKind.ANTHROPIC_GATEWAY, resolvedGw.backendKind)
      assertEquals("https://claude-proxy.internal.net/v1", resolvedGw.envVars["ANTHROPIC_BASE_URL"])
      assertEquals("gw-token-1234", resolvedGw.envVars["ANTHROPIC_AUTH_TOKEN"])

      // E. GlobalAuto Matrix:
      // E1: GlobalAuto with ALWAYS_FREE -> Must use ExistingAgentEngine (never spend Anthropic credits)
      vault.setChatModelSelection(ChatModelSelection.GlobalAuto).getOrThrow()
      val alwaysFreeDecision =
        resolver.resolveEngineForActiveSelection(
          routingPreference = RoutingPreference.ALWAYS_FREE,
          hasExistingEngineFallback = true,
        )
      assertTrue(alwaysFreeDecision is EngineRoutingDecision.UseExistingEngine)

      // E2: GlobalAuto with Anthropic key and PRoot ready -> Uses Claude Agent SDK
      val autoSdkDecision =
        resolver.resolveEngineForActiveSelection(
          routingPreference = RoutingPreference.BALANCED,
          isClaudeRuntimeReady = true,
          hasExistingEngineFallback = true,
        )
      assertTrue(autoSdkDecision is EngineRoutingDecision.UseClaudeSdk)

      // E3: GlobalAuto with Anthropic key but PRoot UNREADY -> Falls back safely to ExistingAgentEngine
      val autoFallbackDecision =
        resolver.resolveEngineForActiveSelection(
          routingPreference = RoutingPreference.BALANCED,
          isClaudeRuntimeReady = false,
          hasExistingEngineFallback = true,
        )
      assertTrue(autoFallbackDecision is EngineRoutingDecision.UseExistingEngine)
    }

  @Test
  fun `claudeAgentSdk session continuity flow verifies resume persistence and self heals from stale session error`() =
    runBlocking {
      val vault = createIsolatedVault("sdk_continuity")
      vault.storeKey(SecureKeyVault.ALIAS_ANTHROPIC, "sk-ant-test-key".toCharArray()).getOrThrow()
      vault.setChatModelSelection(
        ChatModelSelection.SpecificModel("anthropic", "Anthropic", "claude-sonnet-4-20250514")
      ).getOrThrow()

      val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_sdk_cont"), Dispatchers.IO)
      repo.ensureProjectInitialized(sampleProject.id)
      val bridge = RecordingRuntimeBridge(tempFolder.newFolder("bridge_sdk_cont"))

      val memorySessionStore =
        object : ClaudeSessionStore {
          val store = ConcurrentHashMap<String, String>()
          override suspend fun getSessionId(chatId: String): String? = store[chatId]
          override suspend fun saveSessionId(chatId: String, sessionId: String) { store[chatId] = sessionId }
          override suspend fun clearSessionId(chatId: String) { store.remove(chatId) }
        }

      val claudeEngine =
        ClaudeAgentEngine(
          bridgeTransport = bridge,
          providerResolver = ClaudeProviderResolver(vault),
          fileRepository = repo,
          toolExecutor = FileToolExecutor(repo),
          sessionStore = memorySessionStore,
        )

      val configChatA =
        AgentSessionConfig(
          project = sampleProject,
          chatId = "chat-continuity-A",
          mode = AgentMode.BUILD,
        )

      // Turn 1: Fresh session in Chat A
      claudeEngine.startSession(configChatA).getOrThrow()
      claudeEngine.sendMessage("Turn 1 Chat A").getOrThrow()
      waitUntil { claudeEngine.getSessionStatus().state == AgentSessionState.COMPLETED }
      val sessA1 = memorySessionStore.getSessionId("chat-continuity-A")
      assertNotNull(sessA1)
      assertEquals("sess-chatA-1", sessA1)
      assertEquals("", bridge.recordedStartRequests[0].optString("resumeSessionId"))

      // Turn 2: Follow-up turn in Chat A (resumes sessA1)
      claudeEngine.sendMessage("Turn 2 Chat A").getOrThrow()
      waitUntil { claudeEngine.getSessionStatus().state == AgentSessionState.COMPLETED }
      assertEquals(2, bridge.recordedStartRequests.size)
      assertEquals(sessA1, bridge.recordedStartRequests[1].optString("resumeSessionId"))
      assertEquals(sessA1, memorySessionStore.getSessionId("chat-continuity-A"))

      // Turn 3: Simulate stale session error on resume (e.g. session purged or expired on remote bridge)
      bridge.forceStaleSessionForSessionId = sessA1
      claudeEngine.sendMessage("Turn 3 Chat A with stale resume").getOrThrow()
      waitUntil { claudeEngine.getSessionStatus().state == AgentSessionState.COMPLETED }

      // Total start requests should be 4:
      // req 0: Turn 1 (initial)
      // req 1: Turn 2 (resumed sessA1)
      // req 2: Turn 3 attempt 1 (failed with stale session error on sessA1)
      // req 3: Turn 3 attempt 2 (self-healed, resumeSessionId = "", received fresh session ID)
      assertEquals(4, bridge.recordedStartRequests.size)
      assertEquals(sessA1, bridge.recordedStartRequests[2].optString("resumeSessionId"))
      assertEquals("", bridge.recordedStartRequests[3].optString("resumeSessionId"))
      val sessA3 = memorySessionStore.getSessionId("chat-continuity-A")
      assertNotNull(sessA3)
      assertTrue(sessA3 != sessA1)
      assertEquals("sess-chatA-4", sessA3)
    }

  private class RecordingRuntimeBridge(
    private val rootDir: File,
  ) : ClaudeBridgeTransport {
    val recordedStartRequests = CopyOnWriteArrayList<JSONObject>()
    val recordedCancelRequests = CopyOnWriteArrayList<JSONObject>()
    @Volatile var forceStaleSessionForSessionId: String? = null
    private val turnCounter = AtomicInteger(0)

    override fun isRuntimeReady(): Boolean = true

    override fun guestWorkspacePath(projectId: String): String = "/root/projects/$projectId"

    override suspend fun ensureBridgeInstalled(
      onProgressLine: (String) -> Unit,
    ): Result<ClaudeBridgePaths> =
      Result.success(
        ClaudeBridgePaths(
          hostBridgeDir = rootDir,
          guestBridgeScriptPath = "/root/.shellpilot/claude-bridge/bridge.mjs",
        )
      )

    override fun startBridgeProcess(
      projectId: String,
      guestWorkingDir: String,
      onOutputLine: (isStderr: Boolean, line: String) -> Unit,
      onExit: (Int) -> Unit,
    ): Result<ClaudeBridgeProcessHandle> {
      val alive = AtomicBoolean(true)
      val incoming = LinkedBlockingQueue<JSONObject>()

      return Result.success(
        object : ClaudeBridgeProcessHandle {
          override val isAlive: Boolean
            get() = alive.get()

          override fun writeLine(line: String): Boolean {
            if (!alive.get()) return false
            val cmd = JSONObject(line)
            incoming.offer(cmd)
            if (cmd.optString("type") == "start") {
              recordedStartRequests.add(cmd)
              val runIdx = turnCounter.incrementAndGet()
              val resumed = cmd.optString("resumeSessionId").takeIf { it.isNotBlank() }
              val emittedSessionId =
                resumed ?: if (cmd.optString("prompt").contains("beta")) "sess-chatB-$runIdx" else "sess-chatA-$runIdx"

              Thread {
                try {
                  incoming.poll(10, TimeUnit.MILLISECONDS)
                  val staleTarget = forceStaleSessionForSessionId
                  if (resumed != null && staleTarget != null && resumed == staleTarget) {
                    forceStaleSessionForSessionId = null
                    onOutputLine(
                      false,
                      JSONObject()
                        .put("type", "error")
                        .put("message", "No conversation found for session $resumed")
                        .toString(),
                    )
                  } else {
                    onOutputLine(
                      false,
                      JSONObject()
                        .put("type", "init")
                        .put("session_id", emittedSessionId)
                        .toString(),
                    )
                    onOutputLine(
                      false,
                      JSONObject()
                        .put("type", "delta_text")
                        .put("text", "Verified runtime turn $runIdx ($emittedSessionId).")
                        .toString(),
                    )
                    onOutputLine(
                      false,
                      JSONObject()
                        .put("type", "result")
                        .put("session_id", emittedSessionId)
                        .put("is_error", false)
                        .put("result_text", "Verified runtime turn $runIdx ($emittedSessionId).")
                        .put("input_tokens", 15)
                        .put("output_tokens", 12)
                        .put("duration_ms", 42)
                        .toString(),
                    )
                  }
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
            alive.set(false)
          }
        }
      )
    }

    override suspend fun writeEphemeralSecretFile(
      prefix: String,
      content: String,
    ): Result<EphemeralGuestSecretFile> {
      val file = File(rootDir, "${prefix}_tmp.json").apply { writeText(content) }
      return Result.success(
        EphemeralGuestSecretFile(
          hostFile = file,
          guestPath = "/tmp/${file.name}",
          cleanup = { file.delete() },
        )
      )
    }
  }
}
