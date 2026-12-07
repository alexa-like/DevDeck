package com.shellpilot.app.data.llm

import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal data class RoutedCandidate(
  val provider: SavedProviderConfig,
  val modelId: String,
  val apiKey: String,
  val baseUrl: String,
)

/**
 * Resolves ordered candidate (provider, model) pairs for [ChatModelSelection], handles
 * Global Auto / Provider Auto ranking by task complexity + availability, and parses
 * provider `/models` discovery payloads across Gemini, Anthropic, and OpenAI-compatible APIs.
 */
internal object ProviderModelRouter {

  private val PERPLEXITY_FALLBACK_MODELS =
    listOf(
      ProviderModelInfo(id = "sonar", displayName = "Sonar"),
      ProviderModelInfo(id = "sonar-pro", displayName = "Sonar Pro"),
      ProviderModelInfo(id = "sonar-reasoning", displayName = "Sonar Reasoning"),
      ProviderModelInfo(id = "sonar-reasoning-pro", displayName = "Sonar Reasoning Pro"),
      ProviderModelInfo(id = "sonar-deep-research", displayName = "Sonar Deep Research"),
    )

  suspend fun resolveCandidates(
    keyVault: KeyVaultRepository,
    conversation: List<AgentMessage>,
    baseUrlOverride: String?,
  ): List<RoutedCandidate> {
    val selection = keyVault.observeChatModelSelection().value
    val providers = keyVault.observeProviderConfigs().value
    val legacyConfig = keyVault.observeLlmConfig().value
    val latestPrompt = conversation.lastOrNull { !it.isAgent }?.body.orEmpty()
    val preferHeavyModel = isComplexTask(latestPrompt)

    return when (selection) {
      is ChatModelSelection.SpecificModel -> {
        val provider =
          providers.firstOrNull { it.providerId == selection.providerId }
            ?: synthesizeLegacyProvider(legacyConfig)
        val key = keyVault.readSecret(provider.keystoreAlias)
        if (key.isNullOrBlank()) {
          emptyList()
        } else {
          val effectiveBaseUrl =
            resolveCandidateBaseUrl(
              providerBaseUrl =
                if (legacyConfig.customBaseUrl.isNotBlank() &&
                  provider.protocol == legacyConfig.activeProvider
                ) {
                  legacyConfig.customBaseUrl
                } else {
                  provider.baseUrl
                },
              baseUrlOverride = baseUrlOverride,
            )
          listOf(
            RoutedCandidate(
              provider = provider,
              modelId = selection.modelId.ifBlank { provider.defaultModel },
              apiKey = key,
              baseUrl = effectiveBaseUrl,
            )
          )
        }
      }

      is ChatModelSelection.ProviderAuto -> {
        val provider = providers.firstOrNull { it.providerId == selection.providerId } ?: return emptyList()
        val key = keyVault.readSecret(provider.keystoreAlias)
        if (key.isNullOrBlank()) return emptyList()
        val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
        val rankedModels = rankModelsForProvider(provider, preferHeavyModel)
        rankedModels.map { modelId ->
          RoutedCandidate(
            provider = provider,
            modelId = modelId,
            apiKey = key,
            baseUrl = baseUrl,
          )
        }
      }

      is ChatModelSelection.GlobalAuto -> {
        val configuredQueues = mutableListOf<List<RoutedCandidate>>()
        for (provider in providers) {
          val key = keyVault.readSecret(provider.keystoreAlias)
          if (key.isNullOrBlank()) continue
          val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
          val rankedModels = rankModelsForProvider(provider, preferHeavyModel)
          val candidates =
            rankedModels.map { modelId ->
              RoutedCandidate(
                provider = provider,
                modelId = modelId,
                apiKey = key,
                baseUrl = baseUrl,
              )
            }
          if (candidates.isNotEmpty()) {
            configuredQueues.add(candidates)
          }
        }

        if (configuredQueues.isEmpty()) {
          // Legacy fallback if a key was stored directly without matching catalog entries
          val key = keyVault.readSecret(legacyConfig.activeProvider.slotAlias)
          if (!key.isNullOrBlank()) {
            val provider = synthesizeLegacyProvider(legacyConfig)
            val baseUrl =
              resolveCandidateBaseUrl(
                legacyConfig.customBaseUrl.ifBlank { provider.baseUrl },
                baseUrlOverride,
              )
            listOf(
              RoutedCandidate(
                provider = provider,
                modelId = legacyConfig.modelId.ifBlank { provider.defaultModel },
                apiKey = key,
                baseUrl = baseUrl,
              )
            )
          } else {
            emptyList()
          }
        } else {
          // Interleave across active providers so failover tries healthy alternative providers first
          val interleaved = mutableListOf<RoutedCandidate>()
          val maxDepth = configuredQueues.maxOf { it.size }
          for (depth in 0 until maxDepth) {
            for (queue in configuredQueues) {
              if (depth < queue.size) {
                interleaved.add(queue[depth])
              }
            }
          }
          interleaved
        }
      }
    }
  }

  internal fun rankModelsForProvider(
    provider: SavedProviderConfig,
    preferHeavyModel: Boolean,
  ): List<String> {
    val rawIds =
      if (provider.enabledModelIds.isNotEmpty()) provider.enabledModelIds
      else listOf(provider.defaultModel)
    val statusById = provider.fetchedModels.associateBy({ it.id }, { it.testStatus })

    return rawIds
      .distinct()
      .sortedWith(
        compareBy<String>(
          { statusPriority(statusById[it] ?: ModelTestStatus.UNTESTED) },
          { modelTaskPenalty(it, preferHeavyModel) },
        )
      )
  }

  private fun statusPriority(status: ModelTestStatus): Int =
    when (status) {
      ModelTestStatus.PASSED -> 0
      ModelTestStatus.UNTESTED -> 1
      ModelTestStatus.TESTING -> 1
      ModelTestStatus.FAILED -> 2
    }

  private fun modelTaskPenalty(modelId: String, preferHeavy: Boolean): Int {
    val lower = modelId.lowercase(Locale.US)
    val isHeavy =
      lower.contains("pro") ||
        lower.contains("opus") ||
        lower.contains("sonnet") ||
        lower.contains("large") ||
        lower.contains("reasoner") ||
        lower.contains("reasoning") ||
        lower.contains("70b") ||
        lower.contains("405b") ||
        (lower.contains("gpt-4o") && !lower.contains("mini")) ||
        lower.contains("o1") ||
        lower.contains("o3")
    val isFast =
      lower.contains("mini") ||
        lower.contains("flash") ||
        lower.contains("haiku") ||
        lower.contains("lite") ||
        lower.contains("nano") ||
        lower.contains("8b") ||
        lower.contains("small")
    return if (preferHeavy) {
      when {
        isHeavy -> 0
        isFast -> 2
        else -> 1
      }
    } else {
      when {
        isFast -> 0
        isHeavy -> 2
        else -> 1
      }
    }
  }

  internal fun isComplexTask(prompt: String): Boolean {
    if (prompt.length >= 220) return true
    val lower = prompt.lowercase(Locale.US)
    return listOf(
      "architect",
      "refactor",
      "security",
      "audit",
      "debug",
      "migrate",
      "optimize",
      "review",
      "implement",
      "algorithm",
    ).any { lower.contains(it) }
  }

  fun resolveValidatedUrl(rawUrl: String): String {
    val clean = rawUrl.trim().trimEnd('/')
    val isLocalTest =
      clean.startsWith("http://localhost") || clean.startsWith("http://127.0.0.1")
    require(clean.startsWith("https://") || isLocalTest) {
      "LLM endpoint must use HTTPS."
    }
    return clean
  }

  private fun resolveCandidateBaseUrl(
    providerBaseUrl: String,
    baseUrlOverride: String?,
  ): String {
    val raw = baseUrlOverride?.takeIf { it.isNotBlank() } ?: providerBaseUrl
    return resolveValidatedUrl(raw)
  }

  fun modelsEndpointUrl(protocol: LlmProviderType, baseUrl: String): String {
    val clean = baseUrl.trim().trimEnd('/')
    return when (protocol) {
      LlmProviderType.GEMINI ->
        if (clean.endsWith("/v1beta")) "$clean/models" else "$clean/v1beta/models"
      LlmProviderType.ANTHROPIC ->
        if (clean.endsWith("/v1")) "$clean/models" else "$clean/v1/models"
      LlmProviderType.OPENAI_COMPATIBLE ->
        clean.removeSuffix("/chat/completions").trimEnd('/') + "/models"
    }
  }

  fun chatCompletionsUrl(baseUrl: String): String {
    val clean = baseUrl.trim().trimEnd('/')
    return if (clean.endsWith("/chat/completions")) clean else "$clean/chat/completions"
  }

  fun parseModelsResponse(
    protocol: LlmProviderType,
    body: String,
  ): List<ProviderModelInfo> {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return emptyList()

    val parsed =
      when (protocol) {
        LlmProviderType.GEMINI -> parseGeminiModels(trimmed)
        LlmProviderType.ANTHROPIC -> parseAnthropicModels(trimmed)
        LlmProviderType.OPENAI_COMPATIBLE -> parseOpenAiModels(trimmed)
      }
    return parsed.distinctBy { it.id }
  }

  fun perplexityFallbackModels(): List<ProviderModelInfo> = PERPLEXITY_FALLBACK_MODELS

  private fun parseGeminiModels(body: String): List<ProviderModelInfo> {
    val json = JSONObject(body)
    val arr = json.optJSONArray("models") ?: return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val methods = obj.optJSONArray("supportedGenerationMethods")
        if (methods != null && methods.length() > 0) {
          val supportsGenerate =
            (0 until methods.length()).any { idx ->
              methods.optString(idx) == "generateContent"
            }
          if (!supportsGenerate) continue
        }
        val rawName = obj.optString("name").trim()
        val id = rawName.removePrefix("models/").trim()
        if (id.isBlank()) continue
        val display = obj.optString("displayName", id).trim().ifEmpty { id }
        add(ProviderModelInfo(id = id, displayName = display))
      }
    }
  }

  private fun parseAnthropicModels(body: String): List<ProviderModelInfo> {
    val json = JSONObject(body)
    val arr = json.optJSONArray("data") ?: return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id").trim()
        if (id.isBlank()) continue
        val display = obj.optString("display_name", id).trim().ifEmpty { id }
        add(ProviderModelInfo(id = id, displayName = display))
      }
    }
  }

  private fun parseOpenAiModels(body: String): List<ProviderModelInfo> {
    val arr: JSONArray =
      if (body.startsWith("[")) {
        JSONArray(body)
      } else {
        val obj = JSONObject(body)
        obj.optJSONArray("data") ?: obj.optJSONArray("models") ?: return emptyList()
      }
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id").trim().ifEmpty { obj.optString("name").trim() }
        if (id.isBlank()) continue
        val display =
          obj.optString("display_name", "")
            .ifBlank { obj.optString("name", "") }
            .trim()
            .ifEmpty { id }
        add(ProviderModelInfo(id = id, displayName = display))
      }
    }
  }

  private fun synthesizeLegacyProvider(config: LlmConfig): SavedProviderConfig =
    SavedProviderConfig(
      providerId = config.activeProvider.name.lowercase(Locale.US),
      displayName = config.activeProvider.displayName,
      slug = config.activeProvider.name.lowercase(Locale.US),
      protocol = config.activeProvider,
      baseUrl = config.customBaseUrl.ifBlank { config.activeProvider.defaultBaseUrl },
      keystoreAlias = config.activeProvider.slotAlias,
      defaultModel = config.activeProvider.defaultModel,
      isKeyConfigured = true,
    )
}
