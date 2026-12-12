package com.shellpilot.app

import com.shellpilot.app.data.cli.CliAuthCheckResult
import com.shellpilot.app.data.cli.CliBinaryProbeResult
import com.shellpilot.app.data.cli.CliBufferedResult
import com.shellpilot.app.data.cli.CliEnvironmentStatus
import com.shellpilot.app.data.cli.CliExecutionSpec
import com.shellpilot.app.data.cli.CliInteractiveHandle
import com.shellpilot.app.data.cli.CliModelAdapter
import com.shellpilot.app.data.cli.CliProcessExecutor
import com.shellpilot.app.data.cli.CliPromptTurnResult
import com.shellpilot.app.data.cli.CliProviderRegistry
import com.shellpilot.app.data.llm.ProviderModelRouter
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliErrorKind
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderDefinition
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.LlmStreamEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CliProviderRegistryAndGatingTest {

  @Before
  fun setUp() {
    ProviderModelRouter.resetRoundRobinForTests()
  }

  @Test
  fun `PRECONFIGURED_PROVIDERS keeps 53 HTTP providers and excludes CLI_BACKED`() {
    assertEquals(53, PRECONFIGURED_PROVIDERS.size)
    assertFalse(PRECONFIGURED_PROVIDERS.any { it.protocol == LlmProviderType.CLI_BACKED })
  }

  @Test
  fun `missing, unauthenticated, or PRoot-unready CLI never enters GlobalAuto, ALWAYS_FREE, or deserialize`() =
    runTest {
      val vault = InMemoryKeyVaultRepository()
      val fakeOpenCode =
        FakeCliAdapter(
          definition = CliProviderCatalog.OPENCODE,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.PROOT_NOT_READY,
              errorKind = CliErrorKind.PROOT_NOT_READY,
              errorMessage = "PRoot not installed",
            ),
        )
      val fakeKilo =
        FakeCliAdapter(
          definition = CliProviderCatalog.KILO,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/usr/local/bin/kilo",
              version = "7.8.40",
            ),
          auth =
            CliAuthCheckResult(
              authStatus = CliAuthStatus.SIGNED_OUT,
              authDetail = "0 credentials",
            ),
          models =
            listOf(
              ProviderModelInfo(
                id = "kilo/kilo-auto/free",
                displayName = "Kilo Auto Free",
                tier = ModelTier.FREE,
                supportsToolCalling = false,
                isAlwaysFree = true,
              )
            ),
        )

      val registry =
        CliProviderRegistry(
          executor = DummyExecutor(),
          keyVault = vault,
          adapters =
            mapOf(
              "opencode" to fakeOpenCode,
              "kilo" to fakeKilo,
            ),
          ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

      registry.refreshAll()

      val cliSavedConfigs = vault.observeProviderConfigs().value.filter { it.protocol == LlmProviderType.CLI_BACKED }
      assertEquals(2, cliSavedConfigs.size)
      assertTrue(cliSavedConfigs.all { !it.isReadyForSelection })

      val autoCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = vault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "hello")),
          mode = AgentMode.PLAN,
          routingPreference = RoutingPreference.BALANCED,
          baseUrlOverride = null,
        )
      assertFalse(autoCandidates.any { it.provider.protocol == LlmProviderType.CLI_BACKED })

      val freeCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = vault,
          conversation = listOf(AgentMessage("u2", false, "NOW", "hello")),
          mode = AgentMode.PLAN,
          routingPreference = RoutingPreference.ALWAYS_FREE,
          baseUrlOverride = null,
        )
      assertFalse(freeCandidates.any { it.provider.protocol == LlmProviderType.CLI_BACKED })

      assertEquals(
        ChatModelSelection.GlobalAuto,
        ChatModelSelection.deserialize("provider_auto:cli-kilo", vault.observeProviderConfigs().value),
      )
      assertEquals(
        ChatModelSelection.GlobalAuto,
        ChatModelSelection.deserialize("specific:cli-opencode:openai/gpt-5.4-mini", vault.observeProviderConfigs().value),
      )
    }

  @Test
  fun `ready CLI enters GlobalAuto on text turns, respects ALWAYS_FREE model tiers, and logout clears readiness`() =
    runTest {
      val vault = InMemoryKeyVaultRepository()
      val fakeKilo =
        FakeCliAdapter(
          definition = CliProviderCatalog.KILO,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/usr/local/bin/kilo",
              version = "7.8.40",
            ),
          auth =
            CliAuthCheckResult(
              authStatus = CliAuthStatus.SIGNED_IN,
              accounts = listOf("Kilo Gateway oauth"),
              authDetail = "Kilo Gateway oauth",
            ),
          models =
            listOf(
              ProviderModelInfo(
                id = "kilo/kilo-auto/free",
                displayName = "Kilo Auto Free",
                tier = ModelTier.FREE,
                supportsToolCalling = false,
                isAlwaysFree = true,
              ),
              ProviderModelInfo(
                id = "anthropic/claude-opus-4",
                displayName = "Claude Opus 4",
                tier = ModelTier.PAID,
                supportsToolCalling = false,
                isAlwaysFree = false,
              ),
            ),
        )

      val registry =
        CliProviderRegistry(
          executor = DummyExecutor(),
          keyVault = vault,
          adapters = mapOf("kilo" to fakeKilo),
          ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

      registry.refreshAll()
      val kiloState = registry.runtimeStates.value["kilo"]!!
      assertTrue(kiloState.isReady)

      val providers = vault.observeProviderConfigs().value
      val kiloSaved = providers.first { it.providerId == "cli-kilo" }
      assertTrue(kiloSaved.isReadyForSelection)

      val alwaysFreeCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = vault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Explain mutexes")),
          mode = AgentMode.PLAN,
          routingPreference = RoutingPreference.ALWAYS_FREE,
          baseUrlOverride = null,
        )
      val kiloFreeModels = alwaysFreeCandidates.filter { it.provider.providerId == "cli-kilo" }.map { it.modelId }
      assertEquals(listOf("kilo/kilo-auto/free"), kiloFreeModels)
      assertFalse(kiloFreeModels.contains("anthropic/claude-opus-4"))

      val deserialized = ChatModelSelection.deserialize("specific:cli-kilo:kilo/kilo-auto/free", providers)
      assertTrue(deserialized is ChatModelSelection.SpecificModel)
      vault.setChatModelSelection(deserialized)

      val testPromptRes = registry.testPrompt("kilo")
      assertTrue(testPromptRes.isSuccess)
      assertEquals(
        ModelTestStatus.PASSED,
        vault.observeProviderConfigs().value.first { it.providerId == "cli-kilo" }
          .fetchedModels.first { it.id == "kilo/kilo-auto/free" }.testStatus,
      )

      // Sign out and verify readiness gate disables CLI and resets pinned selection back to GlobalAuto
      val logoutRes = registry.logout("kilo")
      assertTrue(logoutRes.isSuccess)
      assertEquals(listOf("Kilo Gateway oauth"), fakeKilo.loggedOutAccounts)
      assertFalse(registry.runtimeStates.value["kilo"]!!.isReady)
      assertFalse(vault.observeProviderConfigs().value.first { it.providerId == "cli-kilo" }.isReadyForSelection)
      assertEquals(ChatModelSelection.GlobalAuto, vault.observeChatModelSelection().value)
    }

  @Test
  fun `config serialization roundtrip and safety validation`() = runTest {
    var persistedJson: String? = null
    val vault = InMemoryKeyVaultRepository()
    val registry =
      CliProviderRegistry(
        executor = DummyExecutor(),
        keyVault = vault,
        adapters = mapOf("opencode" to FakeCliAdapter(CliProviderCatalog.OPENCODE)),
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        onPersistConfigs = { json -> persistedJson = json },
      )

    val badRes =
      registry.updateConfig(
        CliProviderConfig(cliId = "opencode", extraArgs = "--agent build")
      )
    assertTrue(badRes.isFailure)
    assertNull(persistedJson)

    val goodRes =
      registry.updateConfig(
        CliProviderConfig(
          cliId = "opencode",
          defaultModel = "openai/gpt-4o-mini",
          binaryPathOverride = "/opt/bin/opencode",
          extraArgs = "--print-logs",
          timeoutSeconds = 900,
        )
      )
    assertTrue(goodRes.isSuccess)
    assertEquals(600, goodRes.getOrThrow().timeoutSeconds)

    val parsed = CliProviderRegistry.parseConfigsJson(persistedJson!!)
    assertEquals("openai/gpt-4o-mini", parsed["opencode"]?.defaultModel)
    assertEquals("/opt/bin/opencode", parsed["opencode"]?.binaryPathOverride)
    assertEquals("--print-logs", parsed["opencode"]?.extraArgs)
    assertEquals(600, parsed["opencode"]?.timeoutSeconds)
  }

  @Test
  fun `installProvider streams npm install logs, refreshes state, and handles missing npm`() = runTest {
    val vault = InMemoryKeyVaultRepository()
    val fakeKilo = FakeCliAdapter(CliProviderCatalog.KILO)
    val installExecutor =
      object : CliProcessExecutor {
        var npmInstalled = false
        var lastInstallCmd: String? = null

        override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)

        override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
          if (!npmInstalled && spec.command.contains("command -v npm")) {
            CliBufferedResult(0, "", "")
          } else {
            CliBufferedResult(0, "/usr/bin/npm\n", "")
          }

        override suspend fun runStreaming(
          spec: CliExecutionSpec,
          onLine: suspend (isStderr: Boolean, line: String) -> Unit,
        ): Int {
          lastInstallCmd = spec.command
          onLine(false, "added 42 packages in 3s")
          fakeKilo.probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/root/.npm-global/bin/kilo",
              version = "7.9.0",
            )
          return 0
        }

        override fun startInteractive(
          command: String,
          workingDir: String,
          extraEnv: Map<String, String>,
          onOutputChunk: (String) -> Unit,
          onExit: (Int) -> Unit,
        ): Result<CliInteractiveHandle> = Result.failure(UnsupportedOperationException())

        override fun cancelAllActive() = Unit
      }

    val registry =
      CliProviderRegistry(
        executor = installExecutor,
        keyVault = vault,
        adapters = mapOf("kilo" to fakeKilo),
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
      )

    // First attempt without npm fails cleanly with actionable message
    val missingNpmRes = registry.installProvider("kilo")
    assertTrue(missingNpmRes.isFailure)
    assertFalse(registry.runtimeStates.value["kilo"]!!.isInstalling)
    assertTrue(registry.runtimeStates.value["kilo"]!!.lastError?.contains("npm") == true)

    // Now npm exists -> succeeds and discovers installed binary
    installExecutor.npmInstalled = true
    val installRes = registry.installProvider("kilo")
    assertTrue(installRes.isSuccess)
    assertTrue(installExecutor.lastInstallCmd?.contains("npm install -g '@kilocode/cli'") == true)
    assertEquals(CliInstallStatus.INSTALLED, registry.runtimeStates.value["kilo"]!!.installStatus)
    assertEquals("7.9.0", registry.runtimeStates.value["kilo"]!!.version)
  }

  @Test
  fun `startInteractiveLogin renders VT TUI frames cleanly and forwards raw keystrokes`() = runTest {
    val vault = InMemoryKeyVaultRepository()
    val fakeOpenCode =
      FakeCliAdapter(
        definition = CliProviderCatalog.OPENCODE,
        probe =
          CliBinaryProbeResult(
            installStatus = CliInstallStatus.INSTALLED,
            resolvedBinaryPath = "/usr/local/bin/opencode",
            version = "1.2.0",
          ),
      )
    val sentRawInputs = mutableListOf<String>()
    var interrupted = false
    var chunkCallback: ((String) -> Unit)? = null
    val interactiveExecutor =
      object : CliProcessExecutor {
        override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)
        override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult = CliBufferedResult(0, "", "")
        override suspend fun runStreaming(spec: CliExecutionSpec, onLine: suspend (Boolean, String) -> Unit): Int = 0
        override fun startInteractive(
          command: String,
          workingDir: String,
          extraEnv: Map<String, String>,
          onOutputChunk: (String) -> Unit,
          onExit: (Int) -> Unit,
        ): Result<CliInteractiveHandle> {
          chunkCallback = onOutputChunk
          return Result.success(
            object : CliInteractiveHandle {
              override fun writeInput(text: String): Boolean {
                sentRawInputs.add(text)
                return true
              }
              override fun sendInterrupt(): Boolean {
                interrupted = true
                return true
              }
              override fun close() = Unit
            }
          )
        }
        override fun cancelAllActive() = Unit
      }

    val registry =
      CliProviderRegistry(
        executor = interactiveExecutor,
        keyVault = vault,
        adapters = mapOf("opencode" to fakeOpenCode),
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
      )
    registry.refreshProvider("opencode")
    val loginRes = registry.startInteractiveLogin("opencode")
    assertTrue(loginRes.isSuccess)

    // Emit VT100 redraw frame with cursor positioning + device URL/code
    chunkCallback?.invoke("\u001B[2J\u001B[HSelect provider:\r\n> Anthropic\r\n  OpenAI\r\n")
    chunkCallback?.invoke("\u001B[2;1H  Anthropic\r\n\u001B[3;1H> OpenAI\r\nhttps://auth.example.test/device code WXYZ-5678")

    val session = registry.authSession.value!!
    assertTrue(session.outputLines.any { it.contains("> OpenAI") })
    assertEquals("https://auth.example.test/device", session.detectedUrl)
    assertEquals("WXYZ-5678", session.detectedCode)

    registry.sendRawLoginInput("\u001B[B")
    registry.sendRawLoginInput("\r")
    registry.sendLoginInterrupt()
    assertEquals(listOf("\u001B[B", "\r"), sentRawInputs)
    assertTrue(interrupted)
    registry.cancelLogin()
  }

  @Test
  fun `runStreamingTurnForProvider lazily probes UNKNOWN state, persists auto defaultModel, and forwards thinkingEnabled`() =
    runTest {
      var persistedJson: String? = null
      val vault = InMemoryKeyVaultRepository()
      val observedThinking = mutableListOf<Boolean>()
      val fakeKilo =
        object : FakeCliAdapter(
          definition = CliProviderCatalog.KILO,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/usr/local/bin/kilo",
              version = "7.9.0",
            ),
          auth = CliAuthCheckResult(CliAuthStatus.SIGNED_IN, accounts = listOf("Kilo Gateway oauth"), authDetail = "Kilo Gateway oauth"),
          models =
            listOf(
              ProviderModelInfo(
                id = "kilo/kilo-auto/free",
                displayName = "Kilo Auto Free",
                tier = ModelTier.FREE,
                supportsToolCalling = false,
                isAlwaysFree = true,
              )
            ),
        ) {
          override suspend fun runStreamingTurn(
            executor: CliProcessExecutor,
            binaryPath: String,
            config: CliProviderConfig,
            modelId: String?,
            prompt: String,
            workingDir: String,
            projectId: String?,
            effort: AgentEffort,
            thinkingEnabled: Boolean,
            onEvent: suspend (LlmStreamEvent) -> Unit,
          ): Result<CliPromptTurnResult> {
            observedThinking.add(thinkingEnabled)
            return super.runStreamingTurn(
              executor, binaryPath, config, modelId, prompt, workingDir, projectId, effort, thinkingEnabled, onEvent
            )
          }
        }

      val registry =
        CliProviderRegistry(
          executor = DummyExecutor(),
          keyVault = vault,
          adapters = mapOf("kilo" to fakeKilo),
          ioDispatcher = UnconfinedTestDispatcher(testScheduler),
          onPersistConfigs = { json -> persistedJson = json },
        )

      // Intentionally skip registry.refreshAll() — turn must lazily probe and succeed
      val turn =
        registry.runStreamingTurnForProvider(
          providerId = "cli-kilo",
          modelId = null,
          prompt = "Hello",
          workingDir = "/root/projects/demo",
          projectId = "demo",
          effort = AgentEffort.MEDIUM,
          thinkingEnabled = false,
          onEvent = {},
        )
      assertEquals("OK", turn.text)
      assertEquals(listOf(false), observedThinking)
      assertEquals(
        "kilo/kilo-auto/free",
        CliProviderRegistry.parseConfigsJson(persistedJson!!)["kilo"]?.defaultModel,
      )
    }

  @Test
  fun `installProvider extracts meaningful npm failure instead of log path and rejects broken npm`() =
    runTest {
      val vault = InMemoryKeyVaultRepository()
      val fakeOpenCode = FakeCliAdapter(CliProviderCatalog.OPENCODE)
      var npmCheckExitCode = 1
      var npmCheckStderr = "/usr/bin/node: error while loading shared libraries: libatomic.so.1"
      var recordedInstallCmd: String? = null
      var recordedTimeoutMs: Long? = null

      val executor =
        object : CliProcessExecutor {
          override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)

          override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
            CliBufferedResult(npmCheckExitCode, "/usr/bin/npm\n", npmCheckStderr)

          override suspend fun runStreaming(
            spec: CliExecutionSpec,
            onLine: suspend (isStderr: Boolean, line: String) -> Unit,
          ): Int {
            recordedInstallCmd = spec.command
            recordedTimeoutMs = spec.timeoutMs
            onLine(false, "\u001B[33mnpm warn\u001B[0m deprecated pkg@1.0.0\rnpm http fetch GET 200")
            onLine(true, "npm error code ENOTEMPTY")
            onLine(true, "npm error syscall rename")
            onLine(true, "npm error A complete log of this run can be found in: /root/.npm/_logs/2026-debug-0.log")
            return 1
          }

          override fun startInteractive(
            command: String,
            workingDir: String,
            extraEnv: Map<String, String>,
            onOutputChunk: (String) -> Unit,
            onExit: (Int) -> Unit,
          ): Result<CliInteractiveHandle> = Result.failure(UnsupportedOperationException())

          override fun cancelAllActive() = Unit
        }

      val registry =
        CliProviderRegistry(
          executor = executor,
          keyVault = vault,
          adapters = mapOf("opencode" to fakeOpenCode),
          ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

      val brokenNpmRes = registry.installProvider("opencode")
      assertTrue(brokenNpmRes.isFailure)
      val brokenState = registry.runtimeStates.value["opencode"]!!
      assertFalse(brokenState.isInstalling)
      assertTrue(brokenState.lastError?.contains("libatomic") == true)

      npmCheckExitCode = 0
      npmCheckStderr = ""
      val failedInstallRes = registry.installProvider("opencode")
      assertTrue(failedInstallRes.isFailure)
      assertTrue(recordedInstallCmd?.contains("--no-audit --no-fund --progress=false") == true)
      assertTrue(recordedInstallCmd?.contains("find \"\$HOME/.npm-global/lib/node_modules\"") == true)
      assertTrue((recordedTimeoutMs ?: 0L) >= 480_000L)

      val failedState = registry.runtimeStates.value["opencode"]!!
      assertFalse(failedState.isInstalling)
      assertEquals(CliInstallStatus.ERROR, failedState.installStatus)
      assertTrue(failedState.lastError?.contains("ENOTEMPTY") == true)
      assertFalse(failedState.lastError?.contains("complete log of this run") == true)
      assertTrue(failedState.installLogLines.isNotEmpty())
    }

  @Test
  fun `refreshAll catches unexpected adapter exceptions without crashing`() = runTest {
    val vault = InMemoryKeyVaultRepository()
    val throwingAdapter =
      object : FakeCliAdapter(CliProviderCatalog.OPENCODE) {
        override suspend fun detectBinaryAndVersion(
          executor: CliProcessExecutor,
          config: CliProviderConfig,
        ): CliBinaryProbeResult {
          throw IllegalStateException("Simulated unexpected probe crash")
        }
      }

    val registry =
      CliProviderRegistry(
        executor = DummyExecutor(),
        keyVault = vault,
        adapters = mapOf("opencode" to throwingAdapter),
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
      )

    val states = registry.refreshAll()
    val state = states["opencode"]!!
    assertFalse(state.isChecking)
    assertEquals(CliInstallStatus.ERROR, state.installStatus)
    assertEquals(CliErrorKind.PROCESS_FAILED, state.lastErrorKind)
    assertTrue(state.lastError?.contains("Simulated unexpected probe crash") == true)
  }

  @Test
  fun `refreshModels and testPrompt lazily probe UNKNOWN state, clear models when uninstalled, and record failure`() =
    runTest {
      val vault = InMemoryKeyVaultRepository()
      var shouldThrowInTurn = false
      val fakeKilo =
        object : FakeCliAdapter(
          definition = CliProviderCatalog.KILO,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/usr/local/bin/kilo",
              version = "7.9.0",
            ),
          auth =
            CliAuthCheckResult(
              authStatus = CliAuthStatus.SIGNED_IN,
              accounts = listOf("Kilo Gateway oauth"),
              authDetail = "Kilo Gateway oauth",
            ),
          models =
            listOf(
              ProviderModelInfo(
                id = "kilo/kilo-auto/free",
                displayName = "Kilo Auto Free",
                tier = ModelTier.FREE,
                supportsToolCalling = false,
                isAlwaysFree = true,
              )
            ),
        ) {
          override suspend fun runStreamingTurn(
            executor: CliProcessExecutor,
            binaryPath: String,
            config: CliProviderConfig,
            modelId: String?,
            prompt: String,
            workingDir: String,
            projectId: String?,
            effort: AgentEffort,
            thinkingEnabled: Boolean,
            onEvent: suspend (LlmStreamEvent) -> Unit,
          ): Result<CliPromptTurnResult> {
            if (shouldThrowInTurn) throw IllegalStateException("unexpected runtime crash")
            return super.runStreamingTurn(
              executor, binaryPath, config, modelId, prompt, workingDir, projectId, effort, thinkingEnabled, onEvent
            )
          }
        }

      val registry =
        CliProviderRegistry(
          executor = DummyExecutor(),
          keyVault = vault,
          adapters = mapOf("kilo" to fakeKilo),
          ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

      val refreshedModels = registry.refreshModels("kilo")
      assertTrue(refreshedModels.isSuccess)
      assertEquals(listOf("kilo/kilo-auto/free"), refreshedModels.getOrThrow().map { it.id })

      val promptOk = registry.testPrompt("kilo")
      assertTrue(promptOk.isSuccess)
      assertEquals(
        ModelTestStatus.PASSED,
        vault.observeProviderConfigs().value.first { it.providerId == "cli-kilo" }
          .fetchedModels.first { it.id == "kilo/kilo-auto/free" }.testStatus,
      )

      shouldThrowInTurn = true
      val promptThrown = registry.testPrompt("kilo")
      assertTrue(promptThrown.isFailure)
      assertEquals(
        ModelTestStatus.FAILED,
        vault.observeProviderConfigs().value.first { it.providerId == "cli-kilo" }
          .fetchedModels.first { it.id == "kilo/kilo-auto/free" }.testStatus,
      )

      fakeKilo.probe =
        CliBinaryProbeResult(
          installStatus = CliInstallStatus.MISSING,
          errorKind = CliErrorKind.MISSING_BINARY,
        )
      registry.refreshProvider("kilo")
      assertTrue(registry.runtimeStates.value["kilo"]!!.discoveredModels.isEmpty())
    }

  @Test
  fun `cancelling one runStreamingTurnForProvider does not call cancelAllActive`() = runTest {
    val vault = InMemoryKeyVaultRepository()
    var cancelAllCalls = 0
    val started = CompletableDeferred<Unit>()
    val blocker = CompletableDeferred<Unit>()
    val fakeKilo =
      object : FakeCliAdapter(
        definition = CliProviderCatalog.KILO,
        probe =
          CliBinaryProbeResult(
            installStatus = CliInstallStatus.INSTALLED,
            resolvedBinaryPath = "/usr/local/bin/kilo",
            version = "7.9.0",
          ),
        auth = CliAuthCheckResult(CliAuthStatus.SIGNED_IN, accounts = listOf("Kilo"), authDetail = "Kilo"),
        models = listOf(ProviderModelInfo("kilo/kilo-auto/free", "Kilo Auto Free", tier = ModelTier.FREE)),
      ) {
        override suspend fun runStreamingTurn(
          executor: CliProcessExecutor,
          binaryPath: String,
          config: CliProviderConfig,
          modelId: String?,
          prompt: String,
          workingDir: String,
          projectId: String?,
          effort: AgentEffort,
          thinkingEnabled: Boolean,
          onEvent: suspend (LlmStreamEvent) -> Unit,
        ): Result<CliPromptTurnResult> {
          started.complete(Unit)
          blocker.await()
          return Result.success(CliPromptTurnResult("done", isComplete = true))
        }
      }
    val countingExecutor =
      object : CliProcessExecutor {
        override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)
        override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult = CliBufferedResult(0, "", "")
        override suspend fun runStreaming(spec: CliExecutionSpec, onLine: suspend (Boolean, String) -> Unit): Int = 0
        override fun startInteractive(
          command: String,
          workingDir: String,
          extraEnv: Map<String, String>,
          onOutputChunk: (String) -> Unit,
          onExit: (Int) -> Unit,
        ): Result<CliInteractiveHandle> = Result.failure(UnsupportedOperationException())
        override fun cancelAllActive() {
          cancelAllCalls++
        }
      }
    val registry =
      CliProviderRegistry(
        executor = countingExecutor,
        keyVault = vault,
        adapters = mapOf("kilo" to fakeKilo),
        ioDispatcher = UnconfinedTestDispatcher(testScheduler),
      )

    val job =
      launch {
        registry.runStreamingTurnForProvider(
          providerId = "cli-kilo",
          modelId = "kilo/kilo-auto/free",
          prompt = "Hello",
          workingDir = "/root",
          projectId = null,
          effort = AgentEffort.LOW,
          thinkingEnabled = false,
          onEvent = {},
        )
      }
    started.await()
    job.cancel()
    job.join()
    assertEquals(0, cancelAllCalls)
  }

  @Test
  fun `interactive auth detects localhost callback URL, avoids false positive needsTextInput on URLs, and ignores stale onExit`() =
    runTest {
      val vault = InMemoryKeyVaultRepository()
      val fakeOpenCode =
        FakeCliAdapter(
          definition = CliProviderCatalog.OPENCODE,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/usr/local/bin/opencode",
              version = "1.2.0",
            ),
        )
      val fakeKilo =
        FakeCliAdapter(
          definition = CliProviderCatalog.KILO,
          probe =
            CliBinaryProbeResult(
              installStatus = CliInstallStatus.INSTALLED,
              resolvedBinaryPath = "/usr/local/bin/kilo",
              version = "7.9.0",
            ),
        )

      val exitCallbacks = mutableListOf<(Int) -> Unit>()
      val chunkCallbacks = mutableListOf<(String) -> Unit>()
      val interactiveExecutor =
        object : CliProcessExecutor {
          override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)
          override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult = CliBufferedResult(0, "", "")
          override suspend fun runStreaming(spec: CliExecutionSpec, onLine: suspend (Boolean, String) -> Unit): Int = 0
          override fun startInteractive(
            command: String,
            workingDir: String,
            extraEnv: Map<String, String>,
            onOutputChunk: (String) -> Unit,
            onExit: (Int) -> Unit,
          ): Result<CliInteractiveHandle> {
            chunkCallbacks.add(onOutputChunk)
            exitCallbacks.add(onExit)
            return Result.success(
              object : CliInteractiveHandle {
                override fun writeInput(text: String): Boolean = true
                override fun sendInterrupt(): Boolean = true
                override fun close() = Unit
              }
            )
          }
          override fun cancelAllActive() = Unit
        }

      val registry =
        CliProviderRegistry(
          executor = interactiveExecutor,
          keyVault = vault,
          adapters = mapOf("opencode" to fakeOpenCode, "kilo" to fakeKilo),
          ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

      assertTrue(registry.startInteractiveLogin("opencode").isSuccess)
      chunkCallbacks[0]("[12:34:56] Listening at http://127.0.0.1:1455/auth/callback\r\nWaiting...\r\n")
      val firstSession = registry.authSession.value!!
      assertEquals("http://127.0.0.1:1455/auth/callback", firstSession.detectedUrl)
      assertFalse(firstSession.needsTextInput)

      assertTrue(registry.startInteractiveLogin("kilo").isSuccess)
      exitCallbacks[0](1) // stale onExit from first session must not disturb second session
      val secondSession = registry.authSession.value!!
      assertEquals("kilo", secondSession.cliId)
      assertTrue(secondSession.isActive)
      registry.cancelLogin()
    }

  private open class FakeCliAdapter(
    override val definition: CliProviderDefinition,
    var probe: CliBinaryProbeResult =
      CliBinaryProbeResult(CliInstallStatus.MISSING, errorKind = CliErrorKind.MISSING_BINARY),
    var auth: CliAuthCheckResult = CliAuthCheckResult(CliAuthStatus.SIGNED_OUT),
    var models: List<ProviderModelInfo> = emptyList(),
  ) : CliModelAdapter {
    var loggedOutAccounts: List<String> = emptyList()

    override suspend fun detectBinaryAndVersion(
      executor: CliProcessExecutor,
      config: CliProviderConfig,
    ): CliBinaryProbeResult = probe

    override suspend fun checkAuthStatus(
      executor: CliProcessExecutor,
      binaryPath: String,
      config: CliProviderConfig,
    ): CliAuthCheckResult = auth

    override suspend fun listModels(
      executor: CliProcessExecutor,
      binaryPath: String,
      config: CliProviderConfig,
      refresh: Boolean,
    ): Result<List<ProviderModelInfo>> = Result.success(models)

    override fun buildInteractiveLoginSpec(
      binaryPath: String,
      config: CliProviderConfig,
    ): Pair<String, Map<String, String>> = "${definition.binaryName} --pure auth login" to emptyMap()

    override suspend fun logout(
      executor: CliProcessExecutor,
      binaryPath: String,
      knownAccounts: List<String>,
    ): Result<Unit> {
      loggedOutAccounts = knownAccounts
      auth = CliAuthCheckResult(CliAuthStatus.SIGNED_OUT, accounts = emptyList(), authDetail = "0 credentials")
      return Result.success(Unit)
    }

    override suspend fun runStreamingTurn(
      executor: CliProcessExecutor,
      binaryPath: String,
      config: CliProviderConfig,
      modelId: String?,
      prompt: String,
      workingDir: String,
      projectId: String?,
      effort: AgentEffort,
      thinkingEnabled: Boolean,
      onEvent: suspend (LlmStreamEvent) -> Unit,
    ): Result<CliPromptTurnResult> {
      onEvent(LlmStreamEvent.TextDelta("OK"))
      onEvent(LlmStreamEvent.Finished)
      return Result.success(CliPromptTurnResult(text = "OK", isComplete = true))
    }
  }

  private class DummyExecutor : CliProcessExecutor {
    override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)
    override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult = CliBufferedResult(0, "", "")
    override suspend fun runStreaming(
      spec: CliExecutionSpec,
      onLine: suspend (isStderr: Boolean, line: String) -> Unit,
    ): Int = 0
    override fun startInteractive(
      command: String,
      workingDir: String,
      extraEnv: Map<String, String>,
      onOutputChunk: (String) -> Unit,
      onExit: (Int) -> Unit,
    ): Result<CliInteractiveHandle> = Result.failure(UnsupportedOperationException())
    override fun cancelAllActive() = Unit
  }

  private class InMemoryKeyVaultRepository : KeyVaultRepository {
    private val _providers =
      MutableStateFlow(
        listOf(
          SavedProviderConfig(
            providerId = "pollinations",
            displayName = "Pollinations AI",
            slug = "pollinations",
            protocol = LlmProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://gen.pollinations.ai/v1",
            keystoreAlias = "byok_pollinations_keyless",
            defaultModel = "openai",
            fetchedModels =
              listOf(
                ProviderModelInfo(
                  id = "openai",
                  displayName = "Pollinations OpenAI",
                  tier = ModelTier.FREE,
                  supportsToolCalling = true,
                  isAlwaysFree = true,
                )
              ),
            enabledModelIds = listOf("openai"),
            requiresApiKey = false,
          )
        )
      )
    private val _selection = MutableStateFlow<ChatModelSelection>(ChatModelSelection.GlobalAuto)

    override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = MutableStateFlow(emptyList())
    override fun observeLlmConfig(): StateFlow<LlmConfig> = MutableStateFlow(LlmConfig())
    override fun observeBiometricLockEnabled(): StateFlow<Boolean> = MutableStateFlow(false)
    override fun observeIsVaultUnlocked(): StateFlow<Boolean> = MutableStateFlow(true)
    override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> = _providers
    override fun observeChatModelSelection(): StateFlow<ChatModelSelection> = _selection
    override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> = MutableStateFlow(emptyList())
    override fun observeActiveSandboxProviderId(): StateFlow<String> = MutableStateFlow("docker_local")
    override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> = Result.success(Unit)
    override suspend fun revokeKey(alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun readSecret(alias: String): String? = null
    override suspend fun getMaskedPreview(alias: String): String? = null
    override suspend fun addProviderApiKey(providerId: String, label: String, secretChars: CharArray): Result<ProviderApiKeyEntry> =
      Result.failure(UnsupportedOperationException())
    override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun setProviderKeyRoutingMode(providerId: String, mode: ProviderKeyRoutingMode): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateKeyTestStatus(providerId: String, alias: String, success: Boolean, message: String?): Result<Unit> =
      Result.success(Unit)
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
    override suspend fun updateModelTestStatus(providerId: String, modelId: String, status: ModelTestStatus, message: String?): Result<Unit> =
      Result.success(Unit)

    override suspend fun updateModelProbeResult(
      providerId: String,
      modelId: String,
      status: ModelTestStatus,
      message: String?,
      latencyMs: Long?,
      testedAtMs: Long?,
    ): Result<Unit> {
      _providers.value =
        _providers.value.map { p ->
          if (p.providerId != providerId) p
          else {
            p.copy(
              fetchedModels =
                p.fetchedModels.map { m ->
                  if (m.id == modelId) m.copy(testStatus = status, testMessage = message, lastLatencyMs = latencyMs)
                  else m
                }
            )
          }
        }
      return Result.success(Unit)
    }

    override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> {
      _selection.value = selection
      return Result.success(Unit)
    }

    override suspend fun syncCliBackedProviders(configs: List<SavedProviderConfig>) {
      val nonCli = _providers.value.filterNot { it.protocol == LlmProviderType.CLI_BACKED }
      val updated = nonCli + configs
      _providers.value = updated
      val currentSel = _selection.value
      val targetPid =
        when (currentSel) {
          is ChatModelSelection.ProviderAuto -> currentSel.providerId
          is ChatModelSelection.SpecificModel -> currentSel.providerId
          ChatModelSelection.GlobalAuto -> null
        }
      if (targetPid != null) {
        val matched = updated.firstOrNull { it.providerId == targetPid }
        if (matched?.protocol == LlmProviderType.CLI_BACKED && !matched.isReadyForSelection) {
          _selection.value = ChatModelSelection.GlobalAuto
        }
      }
    }

    override suspend fun saveCustomSandboxProvider(providerId: String?, displayName: String, baseUrl: String): Result<SavedSandboxProviderConfig> =
      Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setBiometricLockEnabled(enabled: Boolean) {}
    override fun setVaultUnlocked(unlocked: Boolean) {}
  }
}
