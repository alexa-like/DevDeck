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
  FAST("Fast", "Prioritize low-latency models"),
  LOW_COST("Low cost", "Prefer free and lower-priced models"),
  INTELLIGENCE_TOOLS("Intelligence & tools", "Prioritize reasoning and reliable tool use"),
}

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
)

data class ProviderCatalogEntry(
  val id: String,
  val slug: String,
  val displayName: String,
  val protocol: LlmProviderType,
  val defaultBaseUrl: String,
  val defaultModel: String,
  val keystoreAlias: String,
  val requiresApiKey: Boolean = true,
  val defaultModels: List<ProviderModelInfo> = emptyList(),
)

val PRECONFIGURED_PROVIDERS: List<ProviderCatalogEntry> =
  listOf(
    ProviderCatalogEntry(
      id = "ollama",
      slug = "ollama",
      displayName = "Ollama (Local)",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "http://localhost:11434/v1",
      defaultModel = "llama3",
      keystoreAlias = "byok_ollama_api_key",
      requiresApiKey = false,
      defaultModels =
        listOf(
          ProviderModelInfo("llama3", "Llama 3", tier = ModelTier.FREE, pricingLabel = "Local Free"),
          ProviderModelInfo("deepseek-r1", "DeepSeek R1", tier = ModelTier.FREE, pricingLabel = "Local Free"),
          ProviderModelInfo("qwen2.5-coder", "Qwen 2.5 Coder", tier = ModelTier.FREE, pricingLabel = "Local Free"),
          ProviderModelInfo("mistral", "Mistral", tier = ModelTier.FREE, pricingLabel = "Local Free"),
        ),
    ),
    ProviderCatalogEntry(
      id = "openai",
      slug = "openai",
      displayName = "OpenAI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.openai.com/v1",
      defaultModel = "gpt-4o-mini",
      keystoreAlias = "byok_openai_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo("gpt-4o-mini", "GPT-4o mini", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("gpt-4o", "GPT-4o", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("gpt-4.1-mini", "GPT-4.1 mini", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("gpt-4.1", "GPT-4.1", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("o3-mini", "o3-mini", tier = ModelTier.PAID, pricingLabel = "Paid"),
        ),
    ),
    ProviderCatalogEntry(
      id = "anthropic",
      slug = "anthropic",
      displayName = "Anthropic",
      protocol = LlmProviderType.ANTHROPIC,
      defaultBaseUrl = "https://api.anthropic.com",
      defaultModel = "claude-sonnet-4-20250514",
      keystoreAlias = "byok_anthropic_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo("claude-sonnet-4-20250514", "Claude Sonnet 4", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("claude-3-5-haiku-latest", "Claude 3.5 Haiku", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("claude-3-7-sonnet-latest", "Claude 3.7 Sonnet", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("claude-opus-4-20250514", "Claude Opus 4", tier = ModelTier.PAID, pricingLabel = "Paid"),
        ),
    ),
    ProviderCatalogEntry(
      id = "google",
      slug = "google",
      displayName = "Google Gemini",
      protocol = LlmProviderType.GEMINI,
      defaultBaseUrl = "https://generativelanguage.googleapis.com",
      defaultModel = "gemini-2.5-flash",
      keystoreAlias = "byok_gemini_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo("gemini-2.5-flash", "Gemini 2.5 Flash", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("gemini-2.5-flash-lite", "Gemini 2.5 Flash-Lite", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("gemini-2.0-flash", "Gemini 2.0 Flash", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("gemini-2.5-pro", "Gemini 2.5 Pro", tier = ModelTier.PAID, pricingLabel = "Paid"),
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
      defaultModels =
        listOf(
          ProviderModelInfo("llama-3.3-70b-versatile", "Llama 3.3 70B Versatile", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("llama-3.1-8b-instant", "Llama 3.1 8B Instant", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("deepseek-r1-distill-llama-70b", "DeepSeek R1 Distill 70B", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("qwen-qwq-32b", "Qwen QwQ 32B", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("mixtral-8x7b-32768", "Mixtral 8x7B", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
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
      defaultModels =
        listOf(
          ProviderModelInfo("deepseek/deepseek-chat-v3-0324:free", "DeepSeek V3 (free)", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("deepseek/deepseek-r1:free", "DeepSeek R1 (free)", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("google/gemini-2.0-flash-exp:free", "Gemini 2.0 Flash (free)", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("meta-llama/llama-3.3-70b-instruct:free", "Llama 3.3 70B (free)", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("qwen/qwen-2.5-coder-32b-instruct:free", "Qwen 2.5 Coder 32B (free)", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("openai/gpt-4o-mini", "GPT-4o mini", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("anthropic/claude-sonnet-4", "Claude Sonnet 4", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("google/gemini-2.5-pro", "Gemini 2.5 Pro", tier = ModelTier.PAID, pricingLabel = "Paid"),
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
      defaultModels =
        listOf(
          ProviderModelInfo("mistral-small-latest", "Mistral Small", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("codestral-latest", "Codestral", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("open-mistral-nemo", "Mistral Nemo", tier = ModelTier.FREE, pricingLabel = "Free Tier"),
          ProviderModelInfo("mistral-large-latest", "Mistral Large", tier = ModelTier.PAID, pricingLabel = "Paid"),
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
      defaultModels =
        listOf(
          ProviderModelInfo("deepseek-chat", "DeepSeek Chat V3", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("deepseek-reasoner", "DeepSeek Reasoner R1", tier = ModelTier.PAID, pricingLabel = "Paid"),
        ),
    ),
    ProviderCatalogEntry(
      id = "cohere",
      slug = "cohere",
      displayName = "Cohere",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.cohere.ai/compatibility/v1",
      defaultModel = "command-a-03-2025",
      keystoreAlias = "byok_cohere_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo("command-r-08-2024", "Command R", tier = ModelTier.FREE, pricingLabel = "Free Trial"),
          ProviderModelInfo("command-a-03-2025", "Command A", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("command-r-plus-08-2024", "Command R+", tier = ModelTier.PAID, pricingLabel = "Paid"),
        ),
    ),
    ProviderCatalogEntry(
      id = "nvidia-nim",
      slug = "nvidia-nim",
      displayName = "NVIDIA NIM",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
      defaultModel = "meta/llama-3.1-8b-instruct",
      keystoreAlias = "byok_nvidia_nim_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo(
            "meta/llama-3.1-8b-instruct",
            "Llama 3.1 8B Instruct",
            tier = ModelTier.FREE,
            pricingLabel = "NVIDIA NIM free tier",
          ),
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
      defaultModels =
        listOf(
          ProviderModelInfo("sonar", "Sonar", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("sonar-pro", "Sonar Pro", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("sonar-reasoning", "Sonar Reasoning", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("sonar-reasoning-pro", "Sonar Reasoning Pro", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("sonar-deep-research", "Sonar Deep Research", tier = ModelTier.PAID, pricingLabel = "Paid"),
        ),
    ),
    ProviderCatalogEntry(
      id = "together",
      slug = "together",
      displayName = "Together AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.together.xyz/v1",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct-Turbo",
      keystoreAlias = "byok_together_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo("meta-llama/Llama-3.3-70B-Instruct-Turbo-Free", "Llama 3.3 70B Free", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("deepseek-ai/DeepSeek-R1-Distill-Llama-70B-free", "DeepSeek R1 70B Free", tier = ModelTier.FREE, pricingLabel = "Free"),
          ProviderModelInfo("meta-llama/Llama-3.3-70B-Instruct-Turbo", "Llama 3.3 70B Turbo", tier = ModelTier.PAID, pricingLabel = "Paid"),
          ProviderModelInfo("Qwen/Qwen2.5-Coder-32B-Instruct", "Qwen 2.5 Coder 32B", tier = ModelTier.PAID, pricingLabel = "Paid"),
        ),
    ),
    ProviderCatalogEntry(
      id = "requesty",
      slug = "requesty",
      displayName = "Requesty",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://router.requesty.ai/v1",
      defaultModel = "nvidia/nemotron-3-super-120b-a12b",
      keystoreAlias = "byok_requesty_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo(
            "nvidia/nemotron-3-super-120b-a12b",
            "Nemotron 3 Super 120B (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free models - daily limit",
          ),
          ProviderModelInfo(
            "nvidia/nemotron-3-nano-30b-a3b",
            "Nemotron 3 Nano 30B (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free models - daily limit",
          ),
          ProviderModelInfo(
            "google/gemma-4-31b-it",
            "Gemma 4 31B (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free models - daily limit",
          ),
          ProviderModelInfo(
            "mistral/leanstral-1-5",
            "Leanstral 1.5 (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free models - daily limit",
          ),
          ProviderModelInfo(
            "nvidia/nemotron-3.5-lightning-30b-a3b",
            "Nemotron 3.5 Lightning 30B (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free models - daily limit",
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "vercel-ai-gateway",
      slug = "vercel-ai-gateway",
      displayName = "Vercel AI Gateway",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ai-gateway.vercel.sh/v1",
      defaultModel = "nvidia/nemotron-3.5-lightning-free",
      keystoreAlias = "byok_vercel_ai_gateway_api_key",
      defaultModels =
        listOf(
          ProviderModelInfo(
            "nvidia/nemotron-3.5-lightning-free",
            "Nemotron 3.5 Lightning (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free model - monthly credits",
            supportsToolCalling = true,
          ),
          ProviderModelInfo(
            "reflection/beam-contributor",
            "Beam Contributor (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Free model - monthly credits",
            supportsToolCalling = true,
          ),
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
      defaultModels =
        listOf(
          ProviderModelInfo("glm-4.7-flash", "GLM-4.7 Flash", tier = ModelTier.FREE, pricingLabel = "Free model"),
          ProviderModelInfo("glm-4.5-flash", "GLM-4.5 Flash", tier = ModelTier.FREE, pricingLabel = "Free model"),
          ProviderModelInfo("glm-4.6v-flash", "GLM-4.6V Flash", tier = ModelTier.FREE, pricingLabel = "Free model"),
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
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "openai",
            displayName = "OpenAI (Pollinations)",
            tier = ModelTier.FREE,
            pricingLabel = "Free · no API key",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "kilo-gateway-free",
      slug = "kilo-free",
      displayName = "Kilo Gateway Free",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ai-gateway.kilo.ai/api/v1",
      defaultModel = "kilo-auto/free",
      keystoreAlias = "byok_kilo_gateway_keyless",
      requiresApiKey = false,
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "kilo-auto/free",
            displayName = "Kilo Auto Free",
            tier = ModelTier.FREE,
            pricingLabel = "Free · no API key",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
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
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "horde",
            displayName = "AI Horde (Anonymous)",
            tier = ModelTier.FREE,
            pricingLabel = "Free · anonymous access",
            contextWindowTokens = 8_192,
            supportsToolCalling = false,
            supportsVision = false,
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
        ModelTier.FREE to "Free"
      } else {
        ModelTier.PAID to "Paid"
      }
    }

    val lowerId = modelId.lowercase(Locale.US)
    if (lowerId.endsWith(":free") || lowerId.endsWith("-free") || lowerId.contains(":free")) {
      return ModelTier.FREE to "Free"
    }

    val catalogDefault =
      PRECONFIGURED_PROVIDERS
        .firstOrNull { it.id == providerId }
        ?.defaultModels
        ?.firstOrNull { it.id.equals(modelId, ignoreCase = true) }
    if (catalogDefault != null && catalogDefault.tier != ModelTier.UNKNOWN) {
      return catalogDefault.tier to catalogDefault.pricingLabel
    }

    return when (providerId) {
      "groq" -> ModelTier.FREE to "Free Tier"
      "pollinations", "kilo-gateway-free" -> ModelTier.FREE to "Free · no API key"
      "ai-horde" -> ModelTier.FREE to "Free · anonymous access"
      "google" ->
        if (lowerId.contains("flash") || lowerId.contains("gemma")) {
          ModelTier.FREE to "Free Tier"
        } else {
          ModelTier.PAID to "Paid"
        }
      "mistral" ->
        if (lowerId.contains("small") || lowerId.contains("nemo") || lowerId.contains("codestral")) {
          ModelTier.FREE to "Free Tier"
        } else {
          ModelTier.PAID to "Paid"
        }
      "openai", "anthropic", "deepseek", "perplexity" -> ModelTier.PAID to "Paid"
      else -> ModelTier.UNKNOWN to null
    }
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
) {
  val keyCount: Int
    get() = apiKeys.size

  val effectiveKeyAliases: List<String>
    get() =
      if (apiKeys.isNotEmpty()) apiKeys.map { it.alias }
      else if (isKeyConfigured) listOf(keystoreAlias)
      else emptyList()

  val supportsProviderAuto: Boolean
    get() = enabledModelIds.size > 1

  val autoRouteLabel: String
    get() = "$slug/auto"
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
            (!provider.requiresApiKey || provider.isKeyConfigured) &&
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
            return SpecificModel(provider.providerId, provider.displayName, modelId)
          }
        }
      }
      return GlobalAuto
    }
  }
}
