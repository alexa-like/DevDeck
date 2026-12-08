package com.shellpilot.app

import com.shellpilot.app.data.llm.ProviderModelRouter
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ModelTierClassifier
import com.shellpilot.app.domain.model.PRECONFIGURED_PROVIDERS
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ProviderRoutingAndModelsTest {

  @Before
  fun setUp() {
    ProviderModelRouter.resetRoundRobinForTests()
  }

  @Test
  fun `preconfigured catalog populates default models and HTTPS endpoints for all 10 providers`() {
    assertEquals(10, PRECONFIGURED_PROVIDERS.size)
    PRECONFIGURED_PROVIDERS.forEach { entry ->
      assertTrue("${entry.id} must use HTTPS", entry.defaultBaseUrl.startsWith("https://"))
      assertTrue("${entry.id} must pre-populate default models", entry.defaultModels.isNotEmpty())
    }
    val openRouter = PRECONFIGURED_PROVIDERS.first { it.id == "openrouter" }
    assertTrue(openRouter.defaultModels.any { it.tier == ModelTier.FREE })
    assertTrue(openRouter.defaultModels.any { it.tier == ModelTier.PAID })
  }

  @Test
  fun `modelTierClassifier distinguishes free and paid tiers from pricing and catalog`() {
    assertEquals(
      ModelTier.FREE,
      ModelTierClassifier.classify("openrouter", "custom/model", promptPrice = 0.0, completionPrice = 0.0).first,
    )
    assertEquals(
      ModelTier.PAID,
      ModelTierClassifier.classify("openrouter", "custom/model", promptPrice = 0.000001, completionPrice = 0.000002).first,
    )
    assertEquals(
      ModelTier.FREE,
      ModelTierClassifier.classify("openrouter", "deepseek/deepseek-r1:free").first,
    )
    assertEquals(
      ModelTier.FREE,
      ModelTierClassifier.classify("google", "gemini-2.5-flash").first,
    )
    assertEquals(
      ModelTier.PAID,
      ModelTierClassifier.classify("openai", "gpt-4o").first,
    )
  }

  @Test
  fun `multi-key failover puts healthy keys ahead of failed keys while round-robin rotates`() {
    val failoverProvider =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = "byok_openai_api_key",
        isKeyConfigured = true,
        keyRoutingMode = ProviderKeyRoutingMode.FAILOVER,
        apiKeys =
          listOf(
            ProviderApiKeyEntry("k1", "byok_openai_api_key", "Key #1", isPrimary = true, lastTestSuccess = false),
            ProviderApiKeyEntry("k2", "byok_pkey_openai_2", "Key #2", lastTestSuccess = true),
            ProviderApiKeyEntry("k3", "byok_pkey_openai_3", "Key #3", lastTestSuccess = null),
          ),
      )

    val failoverOrder = ProviderModelRouter.orderKeyEntriesForProvider(failoverProvider, 0).map { it.keyId }
    assertEquals(listOf("k2", "k3", "k1"), failoverOrder)

    val rrProvider =
      failoverProvider.copy(
        keyRoutingMode = ProviderKeyRoutingMode.ROUND_ROBIN,
        apiKeys =
          listOf(
            ProviderApiKeyEntry("k1", "byok_openai_api_key", "Key #1", isPrimary = true),
            ProviderApiKeyEntry("k2", "byok_pkey_openai_2", "Key #2"),
            ProviderApiKeyEntry("k3", "byok_pkey_openai_3", "Key #3"),
          ),
      )
    assertEquals(
      listOf("k1", "k2", "k3"),
      ProviderModelRouter.orderKeyEntriesForProvider(rrProvider, 0).map { it.keyId },
    )
    assertEquals(
      listOf("k2", "k3", "k1"),
      ProviderModelRouter.orderKeyEntriesForProvider(rrProvider, 1).map { it.keyId },
    )
    assertEquals(
      listOf("k3", "k1", "k2"),
      ProviderModelRouter.orderKeyEntriesForProvider(rrProvider, 2).map { it.keyId },
    )
  }

  @Test
  fun `resolveCandidates expands multiple keys under shared selected models`() = runTest {
    val provider =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = "byok_openai_api_key",
        isKeyConfigured = true,
        keyRoutingMode = ProviderKeyRoutingMode.ROUND_ROBIN,
        enabledModelIds = listOf("gpt-4o-mini"),
        apiKeys =
          listOf(
            ProviderApiKeyEntry("k1", "byok_openai_api_key", "Key #1", isPrimary = true),
            ProviderApiKeyEntry("k2", "byok_pkey_openai_2", "Key #2"),
          ),
      )
    val fakeVault =
      FakeKeyVaultRepository(
        providers = listOf(provider),
        selection = ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o-mini"),
        secrets =
          mapOf(
            "byok_openai_api_key" to "sk-first-secret",
            "byok_pkey_openai_2" to "sk-second-secret",
          ),
      )

    val firstCall =
      ProviderModelRouter.resolveCandidates(
        keyVault = fakeVault,
        conversation = listOf(AgentMessage("1", isAgent = false, timestamp = "10:00", body = "hi")),
        baseUrlOverride = null,
      )
    assertEquals(listOf("sk-first-secret", "sk-second-secret"), firstCall.map { it.apiKey })
    assertEquals(listOf("gpt-4o-mini", "gpt-4o-mini"), firstCall.map { it.modelId })

    val secondCall =
      ProviderModelRouter.resolveCandidates(
        keyVault = fakeVault,
        conversation = listOf(AgentMessage("2", isAgent = false, timestamp = "10:01", body = "next")),
        baseUrlOverride = null,
      )
    assertEquals(listOf("sk-second-secret", "sk-first-secret"), secondCall.map { it.apiKey })
    assertEquals(listOf("gpt-4o-mini", "gpt-4o-mini"), secondCall.map { it.modelId })
  }

  private class FakeKeyVaultRepository(
    providers: List<SavedProviderConfig>,
    selection: ChatModelSelection,
    private val secrets: Map<String, String>,
  ) : KeyVaultRepository {
    private val _providers = MutableStateFlow(providers)
    private val _selection = MutableStateFlow(selection)

    override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = MutableStateFlow(emptyList())
    override fun observeLlmConfig(): StateFlow<LlmConfig> = MutableStateFlow(LlmConfig())
    override fun observeBiometricLockEnabled(): StateFlow<Boolean> = MutableStateFlow(false)
    override fun observeIsVaultUnlocked(): StateFlow<Boolean> = MutableStateFlow(true)
    override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> = _providers
    override fun observeChatModelSelection(): StateFlow<ChatModelSelection> = _selection
    override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> =
      MutableStateFlow(emptyList())
    override fun observeActiveSandboxProviderId(): StateFlow<String> = MutableStateFlow("docker_local")

    override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> =
      Result.success(Unit)
    override suspend fun revokeKey(alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun readSecret(alias: String): String? = secrets[alias]
    override suspend fun getMaskedPreview(alias: String): String? = secrets[alias]
    override suspend fun addProviderApiKey(
      providerId: String,
      label: String,
      secretChars: CharArray,
    ): Result<ProviderApiKeyEntry> = Result.failure(UnsupportedOperationException())
    override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> =
      Result.success(Unit)
    override suspend fun setProviderKeyRoutingMode(
      providerId: String,
      mode: ProviderKeyRoutingMode,
    ): Result<Unit> = Result.success(Unit)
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
    override suspend fun updateProviderFetchedModels(
      providerId: String,
      models: List<ProviderModelInfo>,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderEnabledModels(
      providerId: String,
      enabledModelIds: List<String>,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun updateModelTestStatus(
      providerId: String,
      modelId: String,
      status: ModelTestStatus,
      message: String?,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> =
      Result.success(Unit)
    override suspend fun saveCustomSandboxProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
    ): Result<SavedSandboxProviderConfig> = Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> =
      Result.success(Unit)
    override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> =
      Result.success(Unit)
    override suspend fun setBiometricLockEnabled(enabled: Boolean) {}
    override fun setVaultUnlocked(unlocked: Boolean) {}
  }
}
