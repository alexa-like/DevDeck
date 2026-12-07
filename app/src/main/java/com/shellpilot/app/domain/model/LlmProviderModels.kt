package com.shellpilot.app.domain.model

import java.util.Locale

data class ProviderCatalogEntry(
  val id: String,
  val slug: String,
  val displayName: String,
  val protocol: LlmProviderType,
  val defaultBaseUrl: String,
  val defaultModel: String,
  val keystoreAlias: String,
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
    ),
    ProviderCatalogEntry(
      id = "anthropic",
      slug = "anthropic",
      displayName = "Anthropic",
      protocol = LlmProviderType.ANTHROPIC,
      defaultBaseUrl = "https://api.anthropic.com",
      defaultModel = "claude-sonnet-4-20250514",
      keystoreAlias = "byok_anthropic_api_key",
    ),
    ProviderCatalogEntry(
      id = "google",
      slug = "google",
      displayName = "Google Gemini",
      protocol = LlmProviderType.GEMINI,
      defaultBaseUrl = "https://generativelanguage.googleapis.com",
      defaultModel = "gemini-2.5-flash",
      keystoreAlias = "byok_gemini_api_key",
    ),
    ProviderCatalogEntry(
      id = "groq",
      slug = "groq",
      displayName = "Groq",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.groq.com/openai/v1",
      defaultModel = "llama-3.3-70b-versatile",
      keystoreAlias = "byok_groq_api_key",
    ),
    ProviderCatalogEntry(
      id = "openrouter",
      slug = "openrouter",
      displayName = "OpenRouter",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://openrouter.ai/api/v1",
      defaultModel = "openai/gpt-4o-mini",
      keystoreAlias = "byok_openrouter_api_key",
    ),
    ProviderCatalogEntry(
      id = "mistral",
      slug = "mistral",
      displayName = "Mistral",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.mistral.ai/v1",
      defaultModel = "mistral-large-latest",
      keystoreAlias = "byok_mistral_api_key",
    ),
    ProviderCatalogEntry(
      id = "deepseek",
      slug = "deepseek",
      displayName = "DeepSeek",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.deepseek.com/v1",
      defaultModel = "deepseek-chat",
      keystoreAlias = "byok_deepseek_api_key",
    ),
    ProviderCatalogEntry(
      id = "cohere",
      slug = "cohere",
      displayName = "Cohere",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.cohere.ai/compatibility/v1",
      defaultModel = "command-a-03-2025",
      keystoreAlias = "byok_cohere_api_key",
    ),
    ProviderCatalogEntry(
      id = "perplexity",
      slug = "perplexity",
      displayName = "Perplexity",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.perplexity.ai",
      defaultModel = "sonar",
      keystoreAlias = "byok_perplexity_api_key",
    ),
    ProviderCatalogEntry(
      id = "together",
      slug = "together",
      displayName = "Together AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.together.xyz/v1",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct-Turbo",
      keystoreAlias = "byok_together_api_key",
    ),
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
)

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
) {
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
      is ProviderAuto -> "$providerSlug/auto"
      is SpecificModel -> "$providerName · $modelId"
    }

  fun compactLabel(): String =
    when (this) {
      is GlobalAuto -> "Auto"
      is ProviderAuto -> "$providerSlug/auto"
      is SpecificModel -> modelId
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
      if (raw.isNullOrBlank() || raw == "global_auto") return GlobalAuto
      if (raw.startsWith("provider_auto:")) {
        val id = raw.removePrefix("provider_auto:")
        val provider = providers.firstOrNull { it.providerId == id }
        return if (provider != null && provider.isKeyConfigured && provider.supportsProviderAuto) {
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
