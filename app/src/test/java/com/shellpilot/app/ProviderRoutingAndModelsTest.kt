package com.shellpilot.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.shellpilot.app.data.llm.ProviderModelRouter
import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.llm.ProviderHttpException
import com.shellpilot.app.data.llm.RoutedCandidate
import com.shellpilot.app.data.llm.RoutingTaskProfile
import com.shellpilot.app.data.local.prefs.UserPreferencesRepository
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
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
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProviderRoutingAndModelsTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Before
  fun setUp() {
    ProviderModelRouter.resetRoundRobinForTests()
  }

  @Test
  fun `preconfigured catalog populates default models and HTTPS endpoints for all 53 providers`() {
    assertEquals(53, PRECONFIGURED_PROVIDERS.size)
    PRECONFIGURED_PROVIDERS.forEach { entry ->
      assertTrue("${entry.id} must use HTTPS", entry.defaultBaseUrl.startsWith("https://"))
      assertTrue("${entry.id} must define defaultModel", entry.defaultModel.isNotBlank())
      assertTrue("${entry.id} must define keystoreAlias", entry.keystoreAlias.isNotBlank())
      assertTrue("${entry.id} must provide API portal URL", entry.apiKeyPortalUrl?.startsWith("https://") == true)
    }
    val keylessProviders = PRECONFIGURED_PROVIDERS.filterNot { it.requiresApiKey }
    assertEquals(
      setOf("pollinations", "kilo-gateway-free", "ai-horde"),
      keylessProviders.map { it.id }.toSet(),
    )
    assertEquals("https://gen.pollinations.ai/v1", PRECONFIGURED_PROVIDERS.first { it.id == "pollinations" }.defaultBaseUrl)
    assertEquals("https://ai-gateway.kilo.ai/api/v1", PRECONFIGURED_PROVIDERS.first { it.id == "kilo-gateway-free" }.defaultBaseUrl)
    assertEquals("https://aihorde.net", PRECONFIGURED_PROVIDERS.first { it.id == "ai-horde" }.defaultBaseUrl)
    val nvidia = PRECONFIGURED_PROVIDERS.first { it.id == "nvidia-nim" }
    assertTrue(nvidia.requiresApiKey)
    assertEquals("https://integrate.api.nvidia.com/v1", nvidia.defaultBaseUrl)
    assertEquals("https://build.nvidia.com/settings/api-keys", nvidia.apiKeyPortalUrl)
  }

  @Test
  fun `global auto resolves keyless providers in fallback order without credentials`() = runTest {
    val providers =
      PRECONFIGURED_PROVIDERS
        .filterNot { it.requiresApiKey }
        .map { entry ->
          SavedProviderConfig(
            providerId = entry.id,
            displayName = entry.displayName,
            slug = entry.slug,
            protocol = entry.protocol,
            baseUrl = entry.defaultBaseUrl,
            keystoreAlias = entry.keystoreAlias,
            defaultModel = entry.defaultModel,
            fetchedModels = listOf(
              ProviderModelInfo(
                id = entry.defaultModel,
                displayName = entry.defaultModel,
                tier = ModelTier.FREE,
                supportsToolCalling = entry.id != "ai-horde",
              )
            ),
            enabledModelIds = listOf(entry.defaultModel),
            requiresApiKey = false,
          )
        }
    val vault =
      FakeKeyVaultRepository(
        providers = providers,
        selection = ChatModelSelection.GlobalAuto,
        secrets = emptyMap(),
      )

    val planCandidates =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = listOf(AgentMessage("user", false, "NOW", "hello")),
        mode = AgentMode.PLAN,
        baseUrlOverride = null,
      )

    assertEquals(
      listOf("pollinations", "kilo-gateway-free", "ai-horde"),
      planCandidates.map { it.provider.providerId },
    )
    assertTrue(planCandidates.all { it.apiKey.isEmpty() })
    assertEquals(
      listOf("openai", "kilo-auto/free", "horde"),
      planCandidates.map { it.modelId },
    )

    val buildCandidates =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = listOf(AgentMessage("user", false, "NOW", "hello")),
        mode = AgentMode.BUILD,
        baseUrlOverride = null,
      )
    assertEquals(
      listOf("pollinations", "kilo-gateway-free"),
      buildCandidates.map { it.provider.providerId },
    )
    assertEquals(
      ChatModelSelection.GlobalAuto,
      ChatModelSelection.deserialize("free_keyless_auto", providers),
    )
  }

  @Test
  fun `global auto unifies BYOK and keyless providers and honors low cost preference`() = runTest {
    val openaiEntry = PRECONFIGURED_PROVIDERS.first { it.id == "openai" }
    val openaiConfig =
      SavedProviderConfig(
        providerId = openaiEntry.id,
        displayName = openaiEntry.displayName,
        slug = openaiEntry.slug,
        protocol = openaiEntry.protocol,
        baseUrl = openaiEntry.defaultBaseUrl,
        keystoreAlias = openaiEntry.keystoreAlias,
        isKeyConfigured = true,
        apiKeys = listOf(ProviderApiKeyEntry("k1", openaiEntry.keystoreAlias, "Primary")),
        defaultModel = openaiEntry.defaultModel,
        fetchedModels = listOf(ProviderModelInfo("gpt-4o", "GPT-4o", tier = ModelTier.PAID, supportsToolCalling = true)),
        enabledModelIds = listOf("gpt-4o"),
        requiresApiKey = true,
      )
    val keylessConfigs =
      PRECONFIGURED_PROVIDERS
        .filterNot { it.requiresApiKey }
        .map { entry ->
          SavedProviderConfig(
            providerId = entry.id,
            displayName = entry.displayName,
            slug = entry.slug,
            protocol = entry.protocol,
            baseUrl = entry.defaultBaseUrl,
            keystoreAlias = entry.keystoreAlias,
            defaultModel = entry.defaultModel,
            fetchedModels = listOf(
              ProviderModelInfo(
                id = entry.defaultModel,
                displayName = entry.defaultModel,
                tier = ModelTier.FREE,
                supportsToolCalling = entry.id != "ai-horde",
              )
            ),
            enabledModelIds = listOf(entry.defaultModel),
            requiresApiKey = false,
          )
        }
    val vault =
      FakeKeyVaultRepository(
        providers = listOf(openaiConfig) + keylessConfigs,
        selection = ChatModelSelection.GlobalAuto,
        secrets = mapOf(openaiEntry.keystoreAlias to "sk-openai-test"),
      )

    val balanced =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = listOf(AgentMessage("user", false, "NOW", "hello")),
        routingPreference = RoutingPreference.BALANCED,
        baseUrlOverride = null,
      )
    assertEquals("openai", balanced.first().provider.providerId)
    assertTrue(balanced.any { it.provider.providerId == "pollinations" })
    assertTrue(balanced.any { it.provider.providerId == "kilo-gateway-free" })

    val lowCost =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = listOf(AgentMessage("user", false, "NOW", "hello")),
        routingPreference = RoutingPreference.LOW_COST,
        baseUrlOverride = null,
      )
    val firstKeylessIdx = lowCost.indexOfFirst { !it.provider.requiresApiKey }
    val firstPaidByokIdx = lowCost.indexOfFirst { it.provider.providerId == "openai" }
    assertTrue(firstKeylessIdx in 0 until firstPaidByokIdx)
  }

  @Test
  fun `global auto and pinned ai-horde remain routable on coding prompts and support optional keys`() =
    runTest {
      val providers =
        PRECONFIGURED_PROVIDERS
          .filterNot { it.requiresApiKey }
          .map { entry ->
            val models =
              listOf(
                ProviderModelInfo(
                  entry.defaultModel,
                  entry.defaultModel,
                  tier = ModelTier.FREE,
                  supportsToolCalling = entry.id != "ai-horde",
                )
              )
            if (entry.id == "pollinations") {
              SavedProviderConfig(
                providerId = entry.id,
                displayName = entry.displayName,
                slug = entry.slug,
                protocol = entry.protocol,
                baseUrl = entry.defaultBaseUrl,
                keystoreAlias = entry.keystoreAlias,
                isKeyConfigured = true,
                apiKeys = listOf(ProviderApiKeyEntry("pk1", entry.keystoreAlias, "Optional")),
                defaultModel = entry.defaultModel,
                fetchedModels = models,
                enabledModelIds = listOf(entry.defaultModel),
                requiresApiKey = false,
              )
            } else {
              SavedProviderConfig(
                providerId = entry.id,
                displayName = entry.displayName,
                slug = entry.slug,
                protocol = entry.protocol,
                baseUrl = entry.defaultBaseUrl,
                keystoreAlias = entry.keystoreAlias,
                defaultModel = entry.defaultModel,
                fetchedModels = models,
                enabledModelIds = listOf(entry.defaultModel),
                requiresApiKey = false,
              )
            }
          }
      val manyFiles = (1..80).map { "src/module_$it/VeryLongFileNameForTokenBudgetCheck_$it.kt" }

      val autoVault =
        FakeKeyVaultRepository(
          providers = providers,
          selection = ChatModelSelection.GlobalAuto,
          secrets = mapOf("byok_pollinations_keyless" to "pk_optional_secret"),
        )
      val codingPrompt = listOf(AgentMessage("user", false, "NOW", "Refactor MainViewModel.kt and run tests"))
      val autoBuildCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = autoVault,
          conversation = codingPrompt,
          workspaceFiles = manyFiles,
          mode = AgentMode.BUILD,
          baseUrlOverride = null,
        )
      // ai-horde does not support tool calling and is excluded during BUILD / tool loops
      assertEquals(
        listOf("pollinations", "kilo-gateway-free"),
        autoBuildCandidates.map { it.provider.providerId },
      )
      assertEquals("pk_optional_secret", autoBuildCandidates.first().apiKey)
      assertEquals("", autoBuildCandidates[1].apiKey)

      val autoPlanCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = autoVault,
          conversation = listOf(AgentMessage("user", false, "NOW", "Say hello")),
          workspaceFiles = emptyList(),
          mode = AgentMode.PLAN,
          baseUrlOverride = null,
        )
      assertEquals(
        listOf("pollinations", "kilo-gateway-free", "ai-horde"),
        autoPlanCandidates.map { it.provider.providerId },
      )

      val hordeVault =
        FakeKeyVaultRepository(
          providers = providers,
          selection = ChatModelSelection.SpecificModel("ai-horde", "AI Horde (Anonymous)", "horde"),
          secrets = emptyMap(),
          llmConfig = LlmConfig(customBaseUrl = "https://custom-proxy.example.com/v1"),
        )
      val pinnedHorde =
        ProviderModelRouter.resolveCandidates(
          keyVault = hordeVault,
          conversation = listOf(AgentMessage("user", false, "NOW", "Say hello")),
          workspaceFiles = emptyList(),
          mode = AgentMode.PLAN,
          baseUrlOverride = null,
        )
      assertEquals(1, pinnedHorde.size)
      assertEquals("ai-horde", pinnedHorde.first().provider.providerId)
      assertEquals("https://aihorde.net", pinnedHorde.first().baseUrl)
      assertEquals("", pinnedHorde.first().apiKey)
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

  @Test
  fun `routing profiles rank fast and reasoning models and filter unsupported tools and context`() {
    val provider =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = "openai-key",
        enabledModelIds = listOf("gpt-4o", "gpt-4o-mini", "text-embedding-3-small", "gpt-4.1"),
      )
    val simpleTask = RoutingTaskProfile(false, false, false, 1_000)
    val fastOrder =
      ProviderModelRouter.rankModelsForProvider(provider, simpleTask, RoutingPreference.FAST)
    val intelligenceOrder =
      ProviderModelRouter.rankModelsForProvider(
        provider,
        simpleTask,
        RoutingPreference.INTELLIGENCE_TOOLS,
      )
    assertEquals("gpt-4o-mini", fastOrder.first())
    assertEquals("gpt-4o", intelligenceOrder.first())

    val toolTask = simpleTask.copy(requiresTools = true)
    val toolModels = ProviderModelRouter.rankModelsForProvider(provider, toolTask)
    assertFalse(toolModels.contains("text-embedding-3-small"))

    val longContextTask = simpleTask.copy(estimatedInputTokens = 150_000)
    val longContextModels =
      ProviderModelRouter.rankModelsForProvider(provider, longContextTask, RoutingPreference.BALANCED)
    assertTrue(longContextModels.contains("gpt-4.1"))
    assertFalse(longContextModels.contains("gpt-4o-mini"))
  }

  @Test
  fun `routing preference defaults to balanced and persists the selected profile`() = runTest {
    val store =
      PreferenceDataStoreFactory.create(
        scope = backgroundScope,
        produceFile = { File(tempFolder.root, "routing.preferences_pb") },
      )
    val repository = UserPreferencesRepository(store)

    assertEquals(RoutingPreference.BALANCED, repository.preferencesFlow.first().routingPreference)

    repository.setRoutingPreference(RoutingPreference.FAST)

    assertEquals(RoutingPreference.FAST, repository.preferencesFlow.first().routingPreference)
  }

  @Test
  fun `provider health applies Retry-After and disables only the rejected key fingerprint`() {
    var now = 1_000L
    val tracker = ProviderHealthTracker { now }
    val provider =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = "openai-key",
      )
    val candidate =
      RoutedCandidate(
        provider = provider,
        modelId = "gpt-4o-mini",
        apiKey = "old-key",
        baseUrl = provider.baseUrl,
      )

    tracker.recordFailure(candidate, ProviderHttpException(429, 5_000L, "rate limited"))
    assertFalse(tracker.isAvailable(candidate))
    now += 5_001L
    assertTrue(tracker.isAvailable(candidate))

    tracker.recordFailure(candidate, ProviderHttpException(401, null, "invalid key"))
    assertFalse(tracker.isAvailable(candidate))
    assertTrue(tracker.isAvailable(candidate.copy(apiKey = "updated-key")))

    val keylessCandidate =
      RoutedCandidate(
        provider =
          SavedProviderConfig(
            providerId = "pollinations",
            displayName = "Pollinations AI",
            slug = "pollinations",
            protocol = LlmProviderType.OPENAI_COMPATIBLE,
            baseUrl = "https://gen.pollinations.ai/v1",
            keystoreAlias = "byok_pollinations_keyless",
            requiresApiKey = false,
          ),
        modelId = "openai",
        apiKey = "",
        baseUrl = "https://gen.pollinations.ai/v1",
      )
    tracker.recordFailure(keylessCandidate, ProviderHttpException(401, null, "anon rate limit"))
    assertFalse(tracker.isAvailable(keylessCandidate))
    now += 31_000L
    assertFalse(tracker.isAvailable(keylessCandidate))
    now += 30_000L
    assertTrue(tracker.isAvailable(keylessCandidate))
  }

  @Test
  fun `specific model candidates are pinned and fallback queue is capped at three`() = runTest {
    val aliases = listOf("key-1", "key-2", "key-3", "key-4")
    val provider =
      SavedProviderConfig(
        providerId = "openai",
        displayName = "OpenAI",
        slug = "openai",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://api.openai.com/v1",
        keystoreAlias = aliases.first(),
        isKeyConfigured = true,
        apiKeys = aliases.mapIndexed { index, alias ->
          ProviderApiKeyEntry("key-${index + 1}", alias, "Key ${index + 1}")
        },
        enabledModelIds = listOf("gpt-4o-mini", "gpt-4o"),
      )
    val vault =
      FakeKeyVaultRepository(
        providers = listOf(provider),
        selection = ChatModelSelection.SpecificModel("openai", "OpenAI", "gpt-4o-mini"),
        secrets = aliases.associateWith { "secret-$it" },
      )

    val candidates =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = listOf(AgentMessage("user", false, "NOW", "hi")),
        baseUrlOverride = null,
      )

    assertEquals(3, candidates.size)
    assertTrue(candidates.all { it.modelId == "gpt-4o-mini" })
  }

  @Test
  fun `provider health cools down HTTP 405 routes and router normalizes endpoint paths`() {
    var now = 1_000L
    val tracker = ProviderHealthTracker { now }
    val pollinations =
      SavedProviderConfig(
        providerId = "pollinations",
        displayName = "Pollinations AI",
        slug = "pollinations",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://gen.pollinations.ai/v1",
        keystoreAlias = "byok_pollinations_keyless",
        requiresApiKey = false,
      )
    val candidate = RoutedCandidate(pollinations, "openai", "", pollinations.baseUrl)
    tracker.recordFailure(candidate, ProviderHttpException(405, null, ""))
    assertFalse(tracker.isAvailable(candidate))
    now += 61_000L
    assertTrue(tracker.isAvailable(candidate))

    assertEquals(
      "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
      ProviderModelRouter.geminiStreamUrl("https://generativelanguage.googleapis.com/v1beta/", "gemini-2.5-flash"),
    )
    assertEquals(
      "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
      ProviderModelRouter.geminiGenerateUrl("https://generativelanguage.googleapis.com/v1beta", "models/gemini-2.5-flash"),
    )
    assertEquals(
      "https://api.anthropic.com/v1/messages",
      ProviderModelRouter.anthropicMessagesUrl("https://api.anthropic.com/v1"),
    )
    assertEquals(
      "https://api.anthropic.com/v1/messages",
      ProviderModelRouter.anthropicMessagesUrl("https://api.anthropic.com/v1/messages"),
    )
    assertEquals(
      "https://api.openai.com/v1/models",
      ProviderModelRouter.modelsEndpointUrl(LlmProviderType.OPENAI_COMPATIBLE, "https://api.openai.com/v1/models"),
    )
  }

  @Test
  fun `kilo auto free handles 128k context without forcing vision on accessibility browser loops`() = runTest {
    val kiloEntry = PRECONFIGURED_PROVIDERS.first { it.id == "kilo-gateway-free" }
    assertTrue(kiloEntry.defaultModels.any { it.id == "kilo-auto/free" && it.supportsToolCalling == true })
    val kiloConfig =
      SavedProviderConfig(
        providerId = kiloEntry.id,
        displayName = kiloEntry.displayName,
        slug = kiloEntry.slug,
        protocol = kiloEntry.protocol,
        baseUrl = kiloEntry.defaultBaseUrl,
        keystoreAlias = kiloEntry.keystoreAlias,
        defaultModel = kiloEntry.defaultModel,
        fetchedModels = kiloEntry.defaultModels,
        enabledModelIds = emptyList(),
        requiresApiKey = false,
      )
    val vault =
      FakeKeyVaultRepository(
        providers = listOf(kiloConfig),
        selection = ChatModelSelection.GlobalAuto,
        secrets = emptyMap(),
      )

    val browserDomHistory =
      listOf(
        AgentMessage(
          id = "u1",
          isAgent = false,
          timestamp = "NOW",
          body = "Click the login button in browser and check DOM refs",
        ),
        AgentMessage(
          id = "a1",
          isAgent = true,
          timestamp = "NOW",
          body = "Observing DOM tree",
          toolCalls =
            listOf(
              com.shellpilot.app.domain.model.AgentToolCall.Extension(
                id = "tc1",
                toolName = "browser_observe",
                argumentsJson = "{}",
                riskLevel = com.shellpilot.app.domain.model.ToolRiskLevel.READ_ONLY,
              )
            ),
        ),
      )

    val candidates =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = browserDomHistory,
        mode = AgentMode.BUILD,
        baseUrlOverride = null,
      )
    assertEquals(1, candidates.size)
    assertEquals("kilo-gateway-free", candidates.first().provider.providerId)
    assertEquals("kilo-auto/free", candidates.first().modelId)
    assertFalse(ProviderModelRouter.supportsVision(kiloConfig, candidates.first().modelId))
    val ranked128k =
      ProviderModelRouter.rankModelsForProvider(
        provider = kiloConfig,
        task = RoutingTaskProfile(isComplex = true, requiresTools = true, requiresVision = false, estimatedInputTokens = 128_000),
      )
    assertTrue(ranked128k.contains("kilo-auto/free"))
  }

  @Test
  fun `provider health trustScoreAdjustment promotes fast reliable providers ahead of slow failing ones`() {
    var now = 1_000L
    val tracker = ProviderHealthTracker { now }
    val pollinations =
      SavedProviderConfig(
        providerId = "pollinations",
        displayName = "Pollinations AI",
        slug = "pollinations",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://gen.pollinations.ai/v1",
        keystoreAlias = "byok_pollinations_keyless",
        defaultModel = "openai",
        enabledModelIds = listOf("openai"),
        requiresApiKey = false,
      )
    val kilo =
      SavedProviderConfig(
        providerId = "kilo-gateway-free",
        displayName = "Kilo Gateway (Free)",
        slug = "kilo-gateway-free",
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://ai-gateway.kilo.ai/api/v1",
        keystoreAlias = "byok_kilo_gateway_free",
        defaultModel = "kilo-auto/free",
        enabledModelIds = listOf("kilo-auto/free"),
        requiresApiKey = false,
      )

    assertEquals(0, tracker.trustScoreAdjustment("pollinations", "openai"))
    assertEquals(0, tracker.trustScoreAdjustment("kilo-gateway-free", "kilo-auto/free"))

    val polCandidate = RoutedCandidate(pollinations, "openai", "", pollinations.baseUrl)
    val kiloCandidate = RoutedCandidate(kilo, "kilo-auto/free", "", kilo.baseUrl)

    tracker.recordFailure(polCandidate, ProviderHttpException(400, null, "bad request"))
    assertFalse(tracker.isAvailable(polCandidate))
    now += 61_000L
    assertTrue(tracker.isAvailable(polCandidate))

    tracker.recordSuccess(kiloCandidate, latencyMs = 650L)
    tracker.recordSuccess(kiloCandidate, latencyMs = 700L)

    val kiloScore = tracker.trustScoreAdjustment("kilo-gateway-free", "kilo-auto/free")
    val polScore = tracker.trustScoreAdjustment("pollinations", "openai")
    assertTrue("Trusted fast kilo ($kiloScore) must outrank penalized pollinations ($polScore)", kiloScore < polScore)
  }

  @Test
  fun `routingPreference ALWAYS_FREE excludes paid models and prioritizes low-latency verified free models`() =
    runTest {
      val openaiPaid =
        SavedProviderConfig(
          providerId = "openai",
          displayName = "OpenAI",
          slug = "openai",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://api.openai.com/v1",
          keystoreAlias = "byok_openai_api_key",
          isKeyConfigured = true,
          apiKeys = listOf(ProviderApiKeyEntry("k1", "byok_openai_api_key", "Primary")),
          defaultModel = "gpt-4o",
          fetchedModels = listOf(
            ProviderModelInfo("gpt-4o", "GPT-4o", tier = ModelTier.PAID, supportsToolCalling = true, isAlwaysFree = false),
          ),
          enabledModelIds = listOf("gpt-4o"),
          requiresApiKey = true,
        )
      val openRouterMixed =
        SavedProviderConfig(
          providerId = "openrouter",
          displayName = "OpenRouter",
          slug = "openrouter",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://openrouter.ai/api/v1",
          keystoreAlias = "byok_openrouter_api_key",
          isKeyConfigured = true,
          apiKeys = listOf(ProviderApiKeyEntry("k2", "byok_openrouter_api_key", "Primary")),
          defaultModel = "openrouter/free",
          fetchedModels = listOf(
            ProviderModelInfo(
              id = "openrouter/free",
              displayName = "OpenRouter Free Auto",
              tier = ModelTier.FREE,
              supportsToolCalling = true,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.PASSED,
              lastLatencyMs = 45L,
            ),
            ProviderModelInfo(
              id = "anthropic/claude-opus-4",
              displayName = "Claude Opus 4",
              tier = ModelTier.PAID,
              supportsToolCalling = true,
              isAlwaysFree = false,
            ),
          ),
          enabledModelIds = listOf("anthropic/claude-opus-4", "openrouter/free"),
          requiresApiKey = true,
        )
      val pollinations =
        SavedProviderConfig(
          providerId = "pollinations",
          displayName = "Pollinations AI",
          slug = "pollinations",
          protocol = LlmProviderType.OPENAI_COMPATIBLE,
          baseUrl = "https://gen.pollinations.ai/v1",
          keystoreAlias = "byok_pollinations_keyless",
          defaultModel = "openai",
          fetchedModels = listOf(
            ProviderModelInfo(
              id = "openai",
              displayName = "Pollinations OpenAI",
              tier = ModelTier.FREE,
              supportsToolCalling = true,
              isAlwaysFree = true,
              testStatus = ModelTestStatus.PASSED,
              lastLatencyMs = 310L,
            )
          ),
          enabledModelIds = listOf("openai"),
          requiresApiKey = false,
        )
      val vault =
        FakeKeyVaultRepository(
          providers = listOf(openaiPaid, openRouterMixed, pollinations),
          selection = ChatModelSelection.GlobalAuto,
          secrets = mapOf(
            "byok_openai_api_key" to "sk-paid-key",
            "byok_openrouter_api_key" to "sk-or-key",
          ),
        )

      val alwaysFreeCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = vault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Write a quick hello world")),
          routingPreference = RoutingPreference.ALWAYS_FREE,
          baseUrlOverride = null,
        )

      assertFalse(
        "Paid OpenAI model must never be routed under ALWAYS_FREE",
        alwaysFreeCandidates.any { it.provider.providerId == "openai" || it.modelId == "anthropic/claude-opus-4" },
      )
      assertTrue(alwaysFreeCandidates.any { it.modelId == "openrouter/free" })
      assertTrue(alwaysFreeCandidates.any { it.provider.providerId == "pollinations" })

      val fastCandidates =
        ProviderModelRouter.resolveCandidates(
          keyVault = vault,
          conversation = listOf(AgentMessage("u2", false, "NOW", "Say ok")),
          routingPreference = RoutingPreference.ALWAYS_FREE,
          baseUrlOverride = null,
        )
      assertEquals("openrouter/free", fastCandidates.first().modelId)
    }

  @Test
  fun `github models endpoint and anthropic gateway models metadata parse across protocols`() {
    assertEquals(
      "https://models.github.ai/catalog/models",
      ProviderModelRouter.modelsEndpointUrl(
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        baseUrl = "https://models.github.ai/inference",
        providerId = "github-models",
      ),
    )
    assertEquals(
      "https://openrouter.ai/api/v1/models",
      ProviderModelRouter.modelsEndpointUrl(
        protocol = LlmProviderType.ANTHROPIC,
        baseUrl = "https://openrouter.ai/api",
        providerId = "openrouter",
      ),
    )
    assertEquals(
      "https://api.z.ai/api/anthropic/v1/messages",
      ProviderModelRouter.anthropicMessagesUrl("https://api.z.ai/api/anthropic"),
    )

    val githubCatalog =
      """
      [
        {"id":"openai/gpt-4o-mini","name":"OpenAI GPT-4o mini"},
        {"id":"meta/meta-llama-3.1-8b-instruct","name":"Llama 3.1 8B"}
      ]
      """.trimIndent()
    val githubParsed =
      ProviderModelRouter.parseModelsResponse(
        protocol = LlmProviderType.OPENAI_COMPATIBLE,
        body = githubCatalog,
        providerId = "github-models",
      )
    assertEquals(listOf("openai/gpt-4o-mini", "meta/meta-llama-3.1-8b-instruct"), githubParsed.map { it.id })
    assertTrue(githubParsed.all { it.tier == ModelTier.FREE && it.isAlwaysFree })

    val openRouterAnthropicModels =
      """
      {
        "data": [
          {
            "id": "qwen/qwen3-coder:free",
            "name": "Qwen3 Coder Free",
            "context_length": 262144,
            "pricing": {"prompt": "0", "completion": "0"},
            "architecture": {"input_modalities": ["text"]},
            "supported_parameters": ["tools", "max_tokens"]
          },
          {
            "id": "anthropic/claude-opus-4",
            "display_name": "Claude Opus 4",
            "max_input_tokens": 200000,
            "pricing": {"prompt": "0.000015", "completion": "0.000075"},
            "architecture": {"input_modalities": ["text", "image"]},
            "supported_parameters": ["tools"]
          }
        ]
      }
      """.trimIndent()
    val anthropicParsed =
      ProviderModelRouter.parseModelsResponse(
        protocol = LlmProviderType.ANTHROPIC,
        body = openRouterAnthropicModels,
        providerId = "openrouter",
      )
    assertEquals(2, anthropicParsed.size)
    val freeModel = anthropicParsed[0]
    assertEquals(ModelTier.FREE, freeModel.tier)
    assertTrue(freeModel.isAlwaysFree)
    assertEquals(262144, freeModel.contextWindowTokens)
    assertEquals(true, freeModel.supportsToolCalling)
    assertEquals(false, freeModel.supportsVision)

    val paidModel = anthropicParsed[1]
    assertEquals(ModelTier.PAID, paidModel.tier)
    assertFalse(paidModel.isAlwaysFree)
    assertEquals(200000, paidModel.contextWindowTokens)
    assertEquals(true, paidModel.supportsVision)
  }

  @Test
  fun `modelTierClassifier and ALWAYS_FREE routing include new free providers and anthropic gateways`() = runTest {
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("github-models", "openai/gpt-4o-mini").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("cerebras", "llama3.1-8b").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("huggingface", "Qwen/Qwen2.5-72B-Instruct").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("scaleway", "llama-3.3-70b-instruct").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("modelscope", "Qwen/Qwen2.5-72B-Instruct").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("siliconflow", "Qwen/Qwen2.5-7B-Instruct").first)
    assertEquals(ModelTier.UNKNOWN, ModelTierClassifier.classify("siliconflow", "Qwen/Qwen2.5-72B-Instruct").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("zai", "glm-4.7-flash").first)
    assertEquals(ModelTier.FREE, ModelTierClassifier.classify("openrouter", "qwen/qwen3-coder:free").first)

    val targetIds = listOf("zai", "openrouter", "github-models", "cerebras")
    val configs =
      targetIds.map { id ->
        val entry = PRECONFIGURED_PROVIDERS.first { it.id == id }
        val testModel = if (id == "openrouter") "qwen/qwen3-coder:free" else entry.defaultModel
        SavedProviderConfig(
          providerId = entry.id,
          displayName = entry.displayName,
          slug = entry.slug,
          protocol = entry.protocol,
          baseUrl = entry.defaultBaseUrl,
          keystoreAlias = entry.keystoreAlias,
          isKeyConfigured = true,
          apiKeys = listOf(ProviderApiKeyEntry("k-$id", entry.keystoreAlias, "Primary")),
          defaultModel = testModel,
          fetchedModels = listOf(
            ProviderModelInfo(
              id = testModel,
              displayName = testModel,
              tier = ModelTier.FREE,
              supportsToolCalling = true,
              isAlwaysFree = true,
            )
          ),
          enabledModelIds = listOf(testModel),
          requiresApiKey = true,
        )
      }
    val vault =
      FakeKeyVaultRepository(
        providers = configs,
        selection = ChatModelSelection.GlobalAuto,
        secrets = configs.associate { it.keystoreAlias to "tok-${it.providerId}" },
      )
    val candidates =
      ProviderModelRouter.resolveCandidates(
        keyVault = vault,
        conversation = listOf(AgentMessage("u-free", false, "NOW", "Inspect files in repo")),
        routingPreference = RoutingPreference.ALWAYS_FREE,
        mode = AgentMode.BUILD,
        baseUrlOverride = null,
      )
    assertEquals(4, candidates.size)
    assertTrue(candidates.all { it.provider.providerId in targetIds })
  }

  @Test
  fun `CLI_BACKED ProviderAuto routes in BUILD mode with exclusions health cooldown and ALWAYS_FREE while GlobalAuto falls back cleanly`() =
    runTest {
      var now = 1_000L
      val tracker = ProviderHealthTracker { now }
      val cliConfig =
        SavedProviderConfig(
          providerId = "cli-opencode",
          displayName = "OpenCode CLI",
          slug = "opencode-cli",
          protocol = LlmProviderType.CLI_BACKED,
          baseUrl = "cli://opencode",
          keystoreAlias = "cli_opencode_store",
          defaultModel = "opencode/gpt-5-nano",
          fetchedModels =
            listOf(
              ProviderModelInfo(
                id = "opencode/gpt-5-nano",
                displayName = "GPT-5 Nano",
                tier = ModelTier.FREE,
                supportsToolCalling = false,
                isAlwaysFree = true,
              ),
              ProviderModelInfo(
                id = "openai/gpt-5",
                displayName = "GPT-5",
                tier = ModelTier.PAID,
                supportsToolCalling = false,
                isAlwaysFree = false,
              ),
            ),
          enabledModelIds = listOf("opencode/gpt-5-nano", "openai/gpt-5"),
          requiresApiKey = false,
          isCliReady = true,
          isCliProbePending = false,
        )

      val autoVault =
        FakeKeyVaultRepository(
          providers = listOf(cliConfig),
          selection = ChatModelSelection.ProviderAuto("cli-opencode", "opencode-cli", "OpenCode CLI"),
          secrets = emptyMap(),
        )

      val buildAll =
        ProviderModelRouter.resolveCandidates(
          keyVault = autoVault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Edit MainViewModel.kt")),
          mode = AgentMode.BUILD,
          healthTracker = tracker,
          baseUrlOverride = null,
        )
      assertEquals(listOf("opencode/gpt-5-nano", "openai/gpt-5"), buildAll.map { it.modelId })

      val firstCandidate = buildAll.first()
      val buildExcluded =
        ProviderModelRouter.resolveCandidates(
          keyVault = autoVault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Edit MainViewModel.kt")),
          mode = AgentMode.BUILD,
          healthTracker = tracker,
          excludedCandidateKeys = setOf(ProviderModelRouter.candidateIdentityKey(firstCandidate)),
          baseUrlOverride = null,
        )
      assertEquals(listOf("openai/gpt-5"), buildExcluded.map { it.modelId })

      tracker.recordFailure(firstCandidate, ProviderHttpException(429, 10_000L, "rate limited"))
      val buildCooledDown =
        ProviderModelRouter.resolveCandidates(
          keyVault = autoVault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Edit MainViewModel.kt")),
          mode = AgentMode.BUILD,
          healthTracker = tracker,
          baseUrlOverride = null,
        )
      assertEquals(listOf("openai/gpt-5"), buildCooledDown.map { it.modelId })

      now += 10_001L
      val alwaysFree =
        ProviderModelRouter.resolveCandidates(
          keyVault = autoVault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Edit MainViewModel.kt")),
          mode = AgentMode.BUILD,
          routingPreference = RoutingPreference.ALWAYS_FREE,
          healthTracker = tracker,
          baseUrlOverride = null,
        )
      assertEquals(listOf("opencode/gpt-5-nano"), alwaysFree.map { it.modelId })

      val globalCliOnlyVault =
        FakeKeyVaultRepository(
          providers = listOf(cliConfig),
          selection = ChatModelSelection.GlobalAuto,
          secrets = emptyMap(),
        )
      val globalBuildFallback =
        ProviderModelRouter.resolveCandidates(
          keyVault = globalCliOnlyVault,
          conversation = listOf(AgentMessage("u1", false, "NOW", "Edit MainViewModel.kt")),
          mode = AgentMode.BUILD,
          healthTracker = tracker,
          baseUrlOverride = null,
        )
      assertTrue(globalBuildFallback.isNotEmpty())
      assertEquals("cli-opencode", globalBuildFallback.first().provider.providerId)
    }

  private class FakeKeyVaultRepository(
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
