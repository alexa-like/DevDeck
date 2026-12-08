package com.shellpilot.app.data.llm

import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ModelTierClassifier
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject

internal data class RoutedCandidate(
  val provider: SavedProviderConfig,
  val modelId: String,
  val apiKey: String,
  val baseUrl: String,
  val keyAlias: String = provider.keystoreAlias,
)

/**
 * Resolves ordered candidate (provider, model, key) tuples for [ChatModelSelection], handles
 * multi-key failover & round-robin routing, Global Auto / Provider Auto ranking, and parses
 * provider `/models` payloads with Free / Paid pricing metadata across Gemini, Anthropic, and
 * OpenAI-compatible APIs.
 */
internal object ProviderModelRouter {

  private val roundRobinCounters = ConcurrentHashMap<String, AtomicInteger>()

  private val PERPLEXITY_FALLBACK_MODELS =
    listOf(
      ProviderModelInfo(id = "sonar", displayName = "Sonar", tier = ModelTier.PAID, pricingLabel = "Paid"),
      ProviderModelInfo(id = "sonar-pro", displayName = "Sonar Pro", tier = ModelTier.PAID, pricingLabel = "Paid"),
      ProviderModelInfo(id = "sonar-reasoning", displayName = "Sonar Reasoning", tier = ModelTier.PAID, pricingLabel = "Paid"),
      ProviderModelInfo(id = "sonar-reasoning-pro", displayName = "Sonar Reasoning Pro", tier = ModelTier.PAID, pricingLabel = "Paid"),
      ProviderModelInfo(id = "sonar-deep-research", displayName = "Sonar Deep Research", tier = ModelTier.PAID, pricingLabel = "Paid"),
    )

  internal fun nextRoundRobinOffset(providerId: String): Int {
    val counter = roundRobinCounters.getOrPut(providerId) { AtomicInteger(0) }
    return counter.getAndIncrement() and Int.MAX_VALUE
  }

  internal fun resetRoundRobinForTests() {
    roundRobinCounters.clear()
  }

  /**
   * Orders a provider's configured key entries according to [SavedProviderConfig.keyRoutingMode].
   * Healthy/untested keys are prioritized in FAILOVER mode; keys rotate per call in ROUND_ROBIN
   * mode while keeping all remaining keys behind the starting key for automatic error fallback.
   */
  internal fun orderKeyEntriesForProvider(
    provider: SavedProviderConfig,
    roundRobinCounter: Int = nextRoundRobinOffset(provider.providerId),
  ): List<ProviderApiKeyEntry> {
    val entries =
      if (provider.apiKeys.isNotEmpty()) {
        provider.apiKeys
      } else if (provider.isKeyConfigured) {
        listOf(
          ProviderApiKeyEntry(
            keyId = "primary",
            alias = provider.keystoreAlias,
            label = "Key #1",
            maskedPreview = provider.maskedKeyPreview,
            isPrimary = true,
          )
        )
      } else {
        emptyList()
      }
    if (entries.size <= 1) return entries

    return when (provider.keyRoutingMode) {
      ProviderKeyRoutingMode.FAILOVER -> {
        val healthy = entries.filter { it.lastTestSuccess != false }
        val unhealthy = entries.filter { it.lastTestSuccess == false }
        healthy + unhealthy
      }
      ProviderKeyRoutingMode.ROUND_ROBIN -> {
        val healthy = entries.filter { it.lastTestSuccess != false }
        val pool = healthy.ifEmpty { entries }
        val start = ((roundRobinCounter % pool.size) + pool.size) % pool.size
        val rotatedHealthy = (0 until pool.size).map { idx -> pool[(start + idx) % pool.size] }
        val unhealthy = if (healthy.isNotEmpty()) entries.filter { it.lastTestSuccess == false } else emptyList()
        rotatedHealthy + unhealthy
      }
    }
  }

  internal suspend fun resolveOrderedKeys(
    provider: SavedProviderConfig,
    keyVault: KeyVaultRepository,
  ): List<Pair<String, String>> {
    val orderedEntries = orderKeyEntriesForProvider(provider)
    val resolved = mutableListOf<Pair<String, String>>()
    for (entry in orderedEntries) {
      val secret = keyVault.readSecret(entry.alias)
      if (!secret.isNullOrBlank()) {
        resolved.add(entry.alias to secret)
      }
    }
    if (resolved.isEmpty()) {
      val fallbackSecret = keyVault.readSecret(provider.keystoreAlias)
      if (!fallbackSecret.isNullOrBlank()) {
        resolved.add(provider.keystoreAlias to fallbackSecret)
      }
    }
    return resolved
  }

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
        val keys = resolveOrderedKeys(provider, keyVault)
        if (keys.isEmpty()) {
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
          val modelId = selection.modelId.ifBlank { provider.defaultModel }
          keys.map { (alias, secret) ->
            RoutedCandidate(
              provider = provider,
              modelId = modelId,
              apiKey = secret,
              baseUrl = effectiveBaseUrl,
              keyAlias = alias,
            )
          }
        }
      }

      is ChatModelSelection.ProviderAuto -> {
        val provider = providers.firstOrNull { it.providerId == selection.providerId } ?: return emptyList()
        val keys = resolveOrderedKeys(provider, keyVault)
        if (keys.isEmpty()) return emptyList()
        val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
        val rankedModels = rankModelsForProvider(provider, preferHeavyModel)
        buildList {
          for (modelId in rankedModels) {
            for ((alias, secret) in keys) {
              add(
                RoutedCandidate(
                  provider = provider,
                  modelId = modelId,
                  apiKey = secret,
                  baseUrl = baseUrl,
                  keyAlias = alias,
                )
              )
            }
          }
        }
      }

      is ChatModelSelection.GlobalAuto -> {
        val configuredQueues = mutableListOf<List<RoutedCandidate>>()
        for (provider in providers) {
          val keys = resolveOrderedKeys(provider, keyVault)
          if (keys.isEmpty()) continue
          val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
          val rankedModels = rankModelsForProvider(provider, preferHeavyModel)
          val candidates =
            buildList {
              for (modelId in rankedModels) {
                for ((alias, secret) in keys) {
                  add(
                    RoutedCandidate(
                      provider = provider,
                      modelId = modelId,
                      apiKey = secret,
                      baseUrl = baseUrl,
                      keyAlias = alias,
                    )
                  )
                }
              }
            }
          if (candidates.isNotEmpty()) {
            configuredQueues.add(candidates)
          }
        }

        if (configuredQueues.isEmpty()) {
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
                keyAlias = legacyConfig.activeProvider.slotAlias,
              )
            )
          } else {
            emptyList()
          }
        } else {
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
    providerId: String = "",
  ): List<ProviderModelInfo> {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return emptyList()

    val parsed =
      when (protocol) {
        LlmProviderType.GEMINI -> parseGeminiModels(trimmed, providerId.ifBlank { "google" })
        LlmProviderType.ANTHROPIC -> parseAnthropicModels(trimmed, providerId.ifBlank { "anthropic" })
        LlmProviderType.OPENAI_COMPATIBLE -> parseOpenAiModels(trimmed, providerId)
      }
    return parsed.distinctBy { it.id }
  }

  fun perplexityFallbackModels(): List<ProviderModelInfo> = PERPLEXITY_FALLBACK_MODELS

  private fun parseGeminiModels(body: String, providerId: String): List<ProviderModelInfo> {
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
        val (tier, pricingLabel) = ModelTierClassifier.classify(providerId, id)
        add(
          ProviderModelInfo(
            id = id,
            displayName = display,
            tier = tier,
            pricingLabel = pricingLabel,
          )
        )
      }
    }
  }

  private fun parseAnthropicModels(body: String, providerId: String): List<ProviderModelInfo> {
    val json = JSONObject(body)
    val arr = json.optJSONArray("data") ?: return emptyList()
    return buildList {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id").trim()
        if (id.isBlank()) continue
        val display = obj.optString("display_name", id).trim().ifEmpty { id }
        val (tier, pricingLabel) = ModelTierClassifier.classify(providerId, id)
        add(
          ProviderModelInfo(
            id = id,
            displayName = display,
            tier = tier,
            pricingLabel = pricingLabel,
          )
        )
      }
    }
  }

  private fun parseOpenAiModels(body: String, providerId: String): List<ProviderModelInfo> {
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
        val pricingObj = obj.optJSONObject("pricing")
        val promptPrice = pricingObj?.optString("prompt")?.toDoubleOrNull()
        val completionPrice = pricingObj?.optString("completion")?.toDoubleOrNull()
        val (tier, pricingLabel) =
          ModelTierClassifier.classify(
            providerId = providerId,
            modelId = id,
            promptPrice = promptPrice,
            completionPrice = completionPrice,
          )
        add(
          ProviderModelInfo(
            id = id,
            displayName = display,
            tier = tier,
            pricingLabel = pricingLabel,
          )
        )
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
