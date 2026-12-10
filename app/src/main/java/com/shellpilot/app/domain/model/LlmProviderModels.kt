package com.shellpilot.app.domain.model

import java.util.Locale

enum class ModelTier(val badge: String) {
  FREE("FREE"),
  PAID("PAID"),
  UNKNOWN("STD"),
}

enum class ModelPricingFilter(val label: String) {
  ALL("All"),
  FREE("Free"),
  PAID("Paid"),
}

enum class ModelCategory(val label: String) {
  ALL("All"),
  FREE("Free"),
  PAID("Paid"),
  CHAT("Chat"),
  REASONING("Reasoning"),
  CODING("Coding"),
  VISION("Vision"),
  TOOLS("Tools"),
}

enum class ProviderKeyRoutingMode(val label: String, val description: String) {
  FAILOVER(
    label = "Failover on Error",
    description = "Use primary key first; switch automatically on rate limit or error",
  ),
  ROUND_ROBIN(
    label = "Round-Robin",
    description = "Rotate evenly across all saved keys for each request",
  ),
}

enum class RoutingPreference(val label: String, val description: String) {
  BALANCED("Balanced", "Fast for simple requests, stronger models for complex work"),
  FAST("Fast", "Prioritize low-latency verified models"),
  ALWAYS_FREE("Always Free", "Only route to always-free & keyless models — never spend paid credits"),
  LOW_COST("Low cost", "Prefer free and lower-priced models"),
  INTELLIGENCE_TOOLS("Intelligence & tools", "Prioritize reasoning and reliable tool use"),
}

data class ModelProbeResult(
  val providerId: String,
  val modelId: String,
  val success: Boolean,
  val latencyMs: Long,
  val message: String,
  val httpStatus: Int? = null,
)

data class ProviderApiKeyEntry(
  val keyId: String,
  val alias: String,
  val label: String,
  val maskedPreview: String? = null,
  val isPrimary: Boolean = false,
  val lastTestSuccess: Boolean? = null,
  val lastTestMessage: String? = null,
)

enum class ModelTestStatus {
  UNTESTED,
  TESTING,
  PASSED,
  FAILED,
}

data class ProviderModelInfo(
  val id: String,
  val displayName: String = id,
  val testStatus: ModelTestStatus = ModelTestStatus.UNTESTED,
  val testMessage: String? = null,
  val tier: ModelTier = ModelTier.UNKNOWN,
  val pricingLabel: String? = null,
  val contextWindowTokens: Int? = null,
  val inputPricePerMillion: Double? = null,
  val outputPricePerMillion: Double? = null,
  val supportsToolCalling: Boolean? = null,
  val supportsVision: Boolean? = null,
  val categories: Set<ModelCategory> = emptySet(),
  val isManual: Boolean = false,
  val isAlwaysFree: Boolean = false,
  val lastLatencyMs: Long? = null,
  val lastTestedAtMs: Long? = null,
) {
  val effectiveIsAlwaysFree: Boolean
    get() = isAlwaysFree || tier == ModelTier.FREE

  val effectiveCategories: Set<ModelCategory>
    get() =
      categories.ifEmpty {
        ModelCategoryClassifier.classify(
          modelId = id,
          displayName = displayName,
          tier = tier,
          supportsToolCalling = supportsToolCalling,
          supportsVision = supportsVision,
        )
      }
}

data class ProviderCatalogEntry(
  val id: String,
  val slug: String,
  val displayName: String,
  val protocol: LlmProviderType,
  val defaultBaseUrl: String,
  val defaultModel: String,
  val keystoreAlias: String,
  val requiresApiKey: Boolean = true,
  val apiKeyPortalUrl: String? = null,
  val defaultModels: List<ProviderModelInfo> = emptyList(),
)

val PRECONFIGURED_PROVIDERS: List<ProviderCatalogEntry> =
  listOf(
    ProviderCatalogEntry(
      id = "openai",
      slug = "openai",
      displayName = "OpenAI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.openai.com/v1",
      defaultModel = "gpt-4o-mini",
      keystoreAlias = "byok_openai_api_key",
      apiKeyPortalUrl = "https://platform.openai.com/api-keys",
    ),
    ProviderCatalogEntry(
      id = "anthropic",
      slug = "anthropic",
      displayName = "Anthropic",
      protocol = LlmProviderType.ANTHROPIC,
      defaultBaseUrl = "https://api.anthropic.com",
      defaultModel = "claude-sonnet-4-20250514",
      keystoreAlias = "byok_anthropic_api_key",
      apiKeyPortalUrl = "https://console.anthropic.com/settings/keys",
    ),
    ProviderCatalogEntry(
      id = "google",
      slug = "google",
      displayName = "Google Gemini",
      protocol = LlmProviderType.GEMINI,
      defaultBaseUrl = "https://generativelanguage.googleapis.com",
      defaultModel = "gemini-2.5-flash",
      keystoreAlias = "byok_gemini_api_key",
      apiKeyPortalUrl = "https://aistudio.google.com/apikey",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "gemini-2.5-flash",
            displayName = "Gemini 2.5 Flash (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 1_000_000,
            supportsToolCalling = true,
            supportsVision = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "groq",
      slug = "groq",
      displayName = "Groq",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.groq.com/openai/v1",
      defaultModel = "llama-3.3-70b-versatile",
      keystoreAlias = "byok_groq_api_key",
      apiKeyPortalUrl = "https://console.groq.com/keys",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "llama-3.3-70b-versatile",
            displayName = "Llama 3.3 70B Versatile",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "llama-3.1-8b-instant",
            displayName = "Llama 3.1 8B Instant",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "openrouter",
      slug = "openrouter",
      displayName = "OpenRouter",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://openrouter.ai/api/v1",
      defaultModel = "openai/gpt-4o-mini",
      keystoreAlias = "byok_openrouter_api_key",
      apiKeyPortalUrl = "https://openrouter.ai/keys",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "openrouter/free",
            displayName = "OpenRouter Free Auto",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "qwen/qwen3-coder:free",
            displayName = "Qwen3 Coder (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "mistral",
      slug = "mistral",
      displayName = "Mistral",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.mistral.ai/v1",
      defaultModel = "mistral-large-latest",
      keystoreAlias = "byok_mistral_api_key",
      apiKeyPortalUrl = "https://console.mistral.ai/api-keys",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "mistral-small-latest",
            displayName = "Mistral Small (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "deepseek",
      slug = "deepseek",
      displayName = "DeepSeek",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.deepseek.com/v1",
      defaultModel = "deepseek-chat",
      keystoreAlias = "byok_deepseek_api_key",
      apiKeyPortalUrl = "https://platform.deepseek.com/api_keys",
    ),
    ProviderCatalogEntry(
      id = "cohere",
      slug = "cohere",
      displayName = "Cohere",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.cohere.ai/compatibility/v1",
      defaultModel = "command-a-03-2025",
      keystoreAlias = "byok_cohere_api_key",
      apiKeyPortalUrl = "https://dashboard.cohere.com/api-keys",
    ),
    ProviderCatalogEntry(
      id = "nvidia-nim",
      slug = "nvidia-nim",
      displayName = "NVIDIA NIM",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
      defaultModel = "meta/llama-3.1-8b-instruct",
      keystoreAlias = "byok_nvidia_nim_api_key",
      apiKeyPortalUrl = "https://build.nvidia.com/settings/api-keys",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "meta/llama-3.1-8b-instruct",
            displayName = "Llama 3.1 8B Instruct (NIM)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "perplexity",
      slug = "perplexity",
      displayName = "Perplexity",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.perplexity.ai",
      defaultModel = "sonar",
      keystoreAlias = "byok_perplexity_api_key",
      apiKeyPortalUrl = "https://www.perplexity.ai/settings/api",
    ),
    ProviderCatalogEntry(
      id = "together",
      slug = "together",
      displayName = "Together AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.together.xyz/v1",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct-Turbo",
      keystoreAlias = "byok_together_api_key",
      apiKeyPortalUrl = "https://api.together.xyz/settings/api-keys",
    ),
    ProviderCatalogEntry(
      id = "requesty",
      slug = "requesty",
      displayName = "Requesty",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://router.requesty.ai/v1",
      defaultModel = "nvidia/nemotron-3-super-120b-a12b",
      keystoreAlias = "byok_requesty_api_key",
      apiKeyPortalUrl = "https://app.requesty.ai/api-keys",
    ),
    ProviderCatalogEntry(
      id = "vercel-ai-gateway",
      slug = "vercel-ai-gateway",
      displayName = "Vercel AI Gateway",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ai-gateway.vercel.sh/v1",
      defaultModel = "nvidia/nemotron-3.5-lightning-free",
      keystoreAlias = "byok_vercel_ai_gateway_api_key",
      apiKeyPortalUrl = "https://vercel.com/d?to=%2F%5Bteam%5D%2F%7E%2Fai",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "nvidia/nemotron-3.5-lightning-free",
            displayName = "Nemotron 3.5 Lightning Free",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "zai",
      slug = "zai",
      displayName = "Z.ai",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.z.ai/api/paas/v4",
      defaultModel = "glm-4.7-flash",
      keystoreAlias = "byok_zai_api_key",
      apiKeyPortalUrl = "https://z.ai/manage-apikey/apikey-list",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "glm-4.7-flash",
            displayName = "GLM-4.7 Flash (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "pollinations",
      slug = "pollinations",
      displayName = "Pollinations AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://gen.pollinations.ai/v1",
      defaultModel = "openai",
      keystoreAlias = "byok_pollinations_keyless",
      requiresApiKey = false,
      apiKeyPortalUrl = "https://enter.pollinations.ai/",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "openai",
            displayName = "OpenAI (Pollinations Auto)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "openai-fast",
            displayName = "OpenAI Fast (Pollinations)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "qwen-coder",
            displayName = "Qwen Coder (Pollinations)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = false,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "kilo-gateway-free",
      slug = "kilo-free",
      displayName = "Kilo Gateway",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ai-gateway.kilo.ai/api/v1",
      defaultModel = "kilo-auto/free",
      keystoreAlias = "byok_kilo_gateway_keyless",
      requiresApiKey = false,
      apiKeyPortalUrl = "https://app.kilo.ai/",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "kilo-auto/free",
            displayName = "Kilo Auto (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = false,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "ai-horde",
      slug = "ai-horde",
      displayName = "AI Horde",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://aihorde.net",
      defaultModel = "horde",
      keystoreAlias = "byok_ai_horde_keyless",
      requiresApiKey = false,
      apiKeyPortalUrl = "https://aihorde.net/register",
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "horde",
            displayName = "AI Horde Auto Pool",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 16_000,
            supportsToolCalling = false,
            supportsVision = false,
            isAlwaysFree = true,
          )
        ),
    ),
  )

object ModelTierClassifier {
  fun classify(
    providerId: String,
    modelId: String,
    promptPrice: Double? = null,
    completionPrice: Double? = null,
  ): Pair<ModelTier, String?> {
    if (promptPrice != null && completionPrice != null) {
      return if (promptPrice == 0.0 && completionPrice == 0.0) {
        ModelTier.FREE to "Always Free"
      } else {
        ModelTier.PAID to "Paid"
      }
    }

    val lowerId = modelId.lowercase(Locale.US)
    if (lowerId.endsWith(":free") || lowerId.endsWith("-free") || lowerId.contains(":free") || lowerId.contains("/free")) {
      return ModelTier.FREE to "Always Free"
    }

    return when (providerId) {
      "ollama" -> ModelTier.FREE to "Local"
      "pollinations", "kilo-gateway-free", "ai-horde" -> ModelTier.FREE to "Always Free"
      "groq" -> ModelTier.FREE to "Always Free"
      "nvidia-nim" -> ModelTier.FREE to "Always Free"
      "google" ->
        if (lowerId.contains("flash") || lowerId.contains("gemma")) {
          ModelTier.FREE to "Always Free"
        } else {
          ModelTier.PAID to "Paid"
        }
      "mistral" ->
        if (lowerId.contains("small") || lowerId.contains("nemo") || lowerId.contains("codestral")) {
          ModelTier.FREE to "Always Free"
        } else {
          ModelTier.PAID to "Paid"
        }
      "zai" ->
        if (lowerId.contains("flash")) {
          ModelTier.FREE to "Always Free"
        } else {
          ModelTier.PAID to "Paid"
        }
      "openai", "anthropic", "deepseek", "perplexity" -> ModelTier.PAID to "Paid"
      else -> ModelTier.UNKNOWN to null
    }
  }
}

object ModelCategoryClassifier {
  fun classify(
    modelId: String,
    displayName: String = modelId,
    tier: ModelTier = ModelTier.UNKNOWN,
    supportsToolCalling: Boolean? = null,
    supportsVision: Boolean? = null,
  ): Set<ModelCategory> {
    val haystack = "${modelId.lowercase(Locale.US)} ${displayName.lowercase(Locale.US)}"
    val cats = linkedSetOf<ModelCategory>()

    when (tier) {
      ModelTier.FREE -> cats += ModelCategory.FREE
      ModelTier.PAID -> cats += ModelCategory.PAID
      ModelTier.UNKNOWN -> Unit
    }

    val hasReasoning =
      Regex("(^|[/:_-])(o1|o3|o4|r1|qwq)([/:_.-]|$)").containsMatchIn(haystack) ||
        haystack.contains("reason") ||
        haystack.contains("thinking") ||
        haystack.contains("deepseek-r") ||
        haystack.contains("claude-3-7") ||
        haystack.contains("claude-sonnet-4") ||
        haystack.contains("claude-opus-4") ||
        haystack.contains("gemini-2.5") ||
        haystack.contains("gemini-3")
    if (hasReasoning) cats += ModelCategory.REASONING

    val hasCoding =
      haystack.contains("code") ||
        haystack.contains("coder") ||
        haystack.contains("codestral") ||
        haystack.contains("devstral") ||
        haystack.contains("starcoder") ||
        haystack.contains("deepseek-chat") ||
        haystack.contains("claude") ||
        haystack.contains("gpt-4") ||
        haystack.contains("gpt-5")
    if (hasCoding) cats += ModelCategory.CODING

    val hasVision =
      supportsVision == true ||
        Regex("(^|[/:_-])(vl|vision|multimodal|pixtral|llava|molmo)([/:_.-]|$)").containsMatchIn(haystack) ||
        haystack.contains("gpt-4o") ||
        haystack.contains("gpt-4.1") ||
        haystack.contains("gpt-4.5") ||
        haystack.contains("gpt-5") ||
        Regex("(^|[/:_-])(o3|o4)([/:_.-]|$)").containsMatchIn(haystack) ||
        haystack.contains("gemini-2") ||
        haystack.contains("gemini-3") ||
        haystack.contains("gemini-1.5") ||
        haystack.contains("gemma-3") ||
        haystack.contains("llama-4") ||
        haystack.contains("claude-3") ||
        haystack.contains("claude-sonnet-4") ||
        haystack.contains("claude-opus-4") ||
        haystack.contains("nova-pro") ||
        haystack.contains("nova-lite") ||
        haystack.contains("glm-4.6v")
    if (hasVision) cats += ModelCategory.VISION

    if (supportsToolCalling == true) {
      cats += ModelCategory.TOOLS
    }

    val isNonChatUtility =
      haystack.contains("embed") ||
        haystack.contains("whisper") ||
        haystack.contains("moderation") ||
        haystack.contains("rerank") ||
        haystack.contains("dall-e") ||
        haystack.contains("imagen") ||
        haystack.endsWith("-tts")
    if (!isNonChatUtility) {
      cats += ModelCategory.CHAT
    }

    return cats
  }
}

data class SavedProviderConfig(
  val providerId: String,
  val displayName: String,
  val slug: String,
  val protocol: LlmProviderType,
  val baseUrl: String,
  val keystoreAlias: String,
  val defaultModel: String = protocol.defaultModel,
  val isCustom: Boolean = false,
  val isKeyConfigured: Boolean = false,
  val maskedKeyPreview: String? = null,
  val fetchedModels: List<ProviderModelInfo> = emptyList(),
  val enabledModelIds: List<String> = emptyList(),
  val apiKeys: List<ProviderApiKeyEntry> = emptyList(),
  val keyRoutingMode: ProviderKeyRoutingMode = ProviderKeyRoutingMode.FAILOVER,
  val requiresApiKey: Boolean = true,
  val apiKeyPortalUrl: String? = null,
  val isCliReady: Boolean = false,
) {
  val keyCount: Int
    get() = apiKeys.size

  val isReadyForSelection: Boolean
    get() =
      if (protocol == LlmProviderType.CLI_BACKED) isCliReady
      else !requiresApiKey || isKeyConfigured

  val effectiveKeyAliases: List<String>
    get() =
      if (apiKeys.isNotEmpty()) apiKeys.map { it.alias }
      else if (isKeyConfigured) listOf(keystoreAlias)
      else emptyList()

  val supportsProviderAuto: Boolean
    get() = enabledModelIds.size > 1

  val autoRouteLabel: String
    get() = "$slug/auto"

  fun isAlwaysFreeModel(modelId: String): Boolean {
    if (protocol == LlmProviderType.CLI_BACKED) {
      // Explicit readiness gate: missing, unauthenticated, or PRoot-unready CLIs never enter ALWAYS_FREE.
      if (!isCliReady) return false
      val info = fetchedModels.firstOrNull { it.id == modelId } ?: return false
      return info.isAlwaysFree || info.tier == ModelTier.FREE
    }
    if (!requiresApiKey) return true
    val info = fetchedModels.firstOrNull { it.id == modelId }
    if (info != null && (info.isAlwaysFree || info.tier == ModelTier.FREE)) return true
    if (info?.tier == ModelTier.PAID) return false
    return ModelTierClassifier.classify(providerId, modelId).first == ModelTier.FREE
  }
}

sealed interface ChatModelSelection {
  data object GlobalAuto : ChatModelSelection

  data class ProviderAuto(
    val providerId: String,
    val providerSlug: String,
    val providerName: String,
  ) : ChatModelSelection

  data class SpecificModel(
    val providerId: String,
    val providerName: String,
    val modelId: String,
  ) : ChatModelSelection

  fun displayLabel(): String =
    when (this) {
      is GlobalAuto -> "Auto"
      is ProviderAuto -> "Auto"
      is SpecificModel -> modelId.substringAfterLast('/')
    }

  fun compactLabel(): String =
    when (this) {
      is GlobalAuto -> "Auto"
      is ProviderAuto -> "Auto"
      is SpecificModel -> modelId.substringAfterLast('/')
    }

  fun serialize(): String =
    when (this) {
      is GlobalAuto -> "global_auto"
      is ProviderAuto -> "provider_auto:$providerId"
      is SpecificModel -> "specific:$providerId:$modelId"
    }

  companion object {
    fun toSlug(name: String): String {
      val cleaned =
        name.trim()
          .lowercase(Locale.US)
          .replace(Regex("[^a-z0-9]+"), "-")
          .trim('-')
      return cleaned.ifEmpty { "custom" }
    }

    fun deserialize(
      raw: String?,
      providers: List<SavedProviderConfig>,
    ): ChatModelSelection {
      if (raw.isNullOrBlank() || raw == "global_auto" || raw == "free_keyless_auto") {
        return GlobalAuto
      }
      if (raw.startsWith("provider_auto:")) {
        val id = raw.removePrefix("provider_auto:")
        val provider = providers.firstOrNull { it.providerId == id }
        return if (
          provider != null &&
            provider.isReadyForSelection &&
            provider.supportsProviderAuto
        ) {
          ProviderAuto(provider.providerId, provider.slug, provider.displayName)
        } else {
          GlobalAuto
        }
      }
      if (raw.startsWith("specific:")) {
        val rest = raw.removePrefix("specific:")
        val sep = rest.indexOf(':')
        if (sep > 0 && sep < rest.lastIndex) {
          val id = rest.substring(0, sep)
          val modelId = rest.substring(sep + 1)
          val provider = providers.firstOrNull { it.providerId == id }
          if (provider != null) {
            if (provider.protocol == LlmProviderType.CLI_BACKED && !provider.isCliReady) {
              return GlobalAuto
            }
            return SpecificModel(provider.providerId, provider.displayName, modelId)
          }
        }
      }
      return GlobalAuto
    }
  }
}
