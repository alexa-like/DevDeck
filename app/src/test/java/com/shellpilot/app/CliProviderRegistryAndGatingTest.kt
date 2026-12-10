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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
  fun `PRECONFIGURED_PROVIDERS keeps 17 HTTP providers and excludes CLI_BACKED`() {
    assertEquals(17, PRECONFIGURED_PROVIDERS.size)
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

  private class FakeCliAdapter(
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
