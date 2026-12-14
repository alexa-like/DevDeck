package com.shellpilot.app.data.llm

import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelCategoryClassifier
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ModelTierClassifier
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.net.URI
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

internal data class RoutingTaskProfile(
  val isComplex: Boolean,
  val requiresTools: Boolean,
  val requiresVision: Boolean,
  val estimatedInputTokens: Int,
  val hasVisionArtifacts: Boolean = false,
  val hasActiveBrowserSteps: Boolean = false,
  val mode: AgentMode = AgentMode.BUILD,
)

internal object RoutingTaskClassifier {
  private val actionTerms =
    listOf(
      "implement", "edit", "write", "create", "delete", "run", "execute", "test",
      "build", "refactor", "fix", "debug", "search files", "inspect files", "change",
      "patch", "modify", "verify", "navigate", "click",
    )
  private val complexTerms =
    listOf(
      "architect", "refactor", "security", "audit", "debug", "migrate", "optimize",
      "review", "implement", "algorithm", "multi-step", "plan",
    )
  private val visionTerms =
    listOf("attached image", "attached photo", "screenshot", "look at this image", "analyze this photo")

  fun classify(
    conversation: List<AgentMessage>,
    workspaceFiles: List<String>,
    mode: AgentMode = AgentMode.BUILD,
  ): RoutingTaskProfile {
    val recentWindow = conversation.takeLast(12)
    val latestPrompt = conversation.lastOrNull { !it.isAgent }?.body.orEmpty()
    val prompt = latestPrompt.lowercase(Locale.US)
    val recentUserText = recentWindow.filter { !it.isAgent }.joinToString("\n") { it.body }.lowercase(Locale.US)
    val hasVisionArtifacts =
      recentWindow.any { msg ->
        msg.toolResults.any { res -> !res.imageBase64.isNullOrBlank() }
      }
    val hasActiveBrowserSteps =
      recentWindow.any { msg ->
        msg.toolCalls.any { it.toolName.startsWith("browser_") } ||
          msg.toolResults.any { it.toolName.startsWith("browser_") }
      }
    val hasToolActivity =
      recentWindow.any { it.toolCalls.isNotEmpty() || it.toolResults.isNotEmpty() }
    val requiresVision =
      visionTerms.any(prompt::contains) ||
        visionTerms.any(recentUserText::contains) ||
        hasVisionArtifacts
    val requiresTools =
      actionTerms.any(prompt::contains) ||
        hasVisionArtifacts ||
        hasActiveBrowserSteps ||
        hasToolActivity
    val estimatedTokens =
      ((conversation.sumOf { it.body.length } + workspaceFiles.take(40).sumOf { it.length }) / 4 + 2_000)
        .coerceAtLeast(1)
    return RoutingTaskProfile(
      isComplex =
        estimatedTokens >= 12_000 ||
          complexTerms.any(prompt::contains) ||
          complexTerms.any(recentUserText::contains),
      requiresTools = requiresTools,
      requiresVision = requiresVision,
      estimatedInputTokens = estimatedTokens,
      hasVisionArtifacts = hasVisionArtifacts,
      hasActiveBrowserSteps = hasActiveBrowserSteps,
      mode = mode,
    )
  }
}

/**
 * Resolves ordered candidate (provider, model, key) tuples for [ChatModelSelection], handles
 * multi-key failover & round-robin routing, Global Auto / Provider Auto ranking, and parses
 * provider `/models` payloads with Free / Paid pricing metadata across Gemini, Anthropic, and
 * OpenAI-compatible APIs.
 */
internal object ProviderModelRouter {

  private val roundRobinCounters = ConcurrentHashMap<String, AtomicInteger>()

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

  internal suspend fun resolveCandidateKeys(
    provider: SavedProviderConfig,
    keyVault: KeyVaultRepository,
  ): List<Pair<String, String>> {
    val configured = resolveOrderedKeys(provider, keyVault)
    return if (provider.requiresApiKey) {
      configured
    } else {
      configured.ifEmpty { listOf(provider.keystoreAlias to "") }
    }
  }

  suspend fun resolveCandidates(
    keyVault: KeyVaultRepository,
    conversation: List<AgentMessage>,
    baseUrlOverride: String?,
    workspaceFiles: List<String> = emptyList(),
    routingPreference: RoutingPreference = RoutingPreference.BALANCED,
    healthTracker: ProviderHealthTracker? = null,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
    pinnedCandidateKey: String? = null,
    excludedCandidateKeys: Set<String> = emptySet(),
    allowCrossProviderEscalation: Boolean = false,
    selectionOverride: ChatModelSelection? = null,
  ): List<RoutedCandidate> {
    val selection = selectionOverride ?: keyVault.observeChatModelSelection().value
    val providers = keyVault.observeProviderConfigs().value
    val legacyConfig = keyVault.observeLlmConfig().value
    val classifiedTask = RoutingTaskClassifier.classify(conversation, workspaceFiles, mode)
    val task =
      if (effort == AgentEffort.HIGH || effort == AgentEffort.EXTRA_HIGH) {
        classifiedTask.copy(isComplex = true)
      } else {
        classifiedTask
      }
    val disallowNonToolModels =
      mode == AgentMode.BUILD || task.requiresTools || task.hasVisionArtifacts || task.hasActiveBrowserSteps

    val specificEscalated =
      selection is ChatModelSelection.SpecificModel &&
        allowCrossProviderEscalation &&
        excludedCandidateKeys.isNotEmpty()
    val effectiveSelection =
      if (specificEscalated) ChatModelSelection.GlobalAuto else selection

    val candidates =
      when (effectiveSelection) {
        is ChatModelSelection.SpecificModel -> {
          val provider =
            providers.firstOrNull { it.providerId == effectiveSelection.providerId }
              ?: synthesizeLegacyProvider(legacyConfig)
          if (provider.protocol == LlmProviderType.CLI_BACKED) {
            if (!provider.isCliReady) {
              emptyList()
            } else {
              val modelId = effectiveSelection.modelId.ifBlank { provider.defaultModel }
              listOf(
                RoutedCandidate(
                  provider = provider,
                  modelId = modelId,
                  apiKey = "",
                  baseUrl = provider.baseUrl,
                  keyAlias = provider.keystoreAlias,
                )
              )
            }
          } else {
            val keys = resolveCandidateKeys(provider, keyVault)
            if (keys.isEmpty()) {
              emptyList()
            } else {
              val isLegacyDirectProvider =
                !provider.isCustom &&
                  provider.requiresApiKey &&
                  provider.providerId == legacyProviderId(legacyConfig.activeProvider)
              val effectiveBaseUrl =
                resolveCandidateBaseUrl(
                  providerBaseUrl =
                    if (isLegacyDirectProvider && legacyConfig.customBaseUrl.isNotBlank()) {
                      legacyConfig.customBaseUrl
                    } else {
                      provider.baseUrl
                    },
                  baseUrlOverride = baseUrlOverride,
                )
              val modelId = effectiveSelection.modelId.ifBlank { provider.defaultModel }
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
        }

        is ChatModelSelection.ProviderAuto -> {
          val provider = providers.firstOrNull { it.providerId == effectiveSelection.providerId } ?: return emptyList()
          if (provider.protocol == LlmProviderType.CLI_BACKED) {
            if (!provider.isCliReady) {
              emptyList()
            } else {
              val cliTask = task.copy(requiresTools = false, requiresVision = false)
              val rankedModels =
                rankModelsForProvider(provider, cliTask, routingPreference, healthTracker)
                  .ifEmpty {
                    val fallbackPool =
                      (provider.enabledModelIds + listOf(provider.defaultModel))
                        .filter { it.isNotBlank() }
                        .distinct()
                    if (routingPreference == RoutingPreference.ALWAYS_FREE) {
                      fallbackPool.filter { provider.isAlwaysFreeModel(it) }
                    } else {
                      fallbackPool
                    }
                  }
              rankedModels.map { modelId ->
                RoutedCandidate(
                  provider = provider,
                  modelId = modelId,
                  apiKey = "",
                  baseUrl = provider.baseUrl,
                  keyAlias = provider.keystoreAlias,
                )
              }
            }
          } else {
            if (disallowNonToolModels && provider.providerId == "ai-horde") return emptyList()
            val keys = resolveCandidateKeys(provider, keyVault)
            if (keys.isEmpty()) return emptyList()
            val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
            val rankedModels =
              rankModelsForProvider(provider, task, routingPreference, healthTracker)
                .ifEmpty {
                  if (!provider.requiresApiKey) {
                    val fallbackPool = provider.enabledModelIds.ifEmpty { listOf(provider.defaultModel) }
                    if (disallowNonToolModels) {
                      fallbackPool.filter { supportsToolCalling(provider, it) }
                    } else {
                      fallbackPool
                    }
                  } else {
                    emptyList()
                  }
                }
            buildList {
              for ((alias, secret) in keys) {
                for (modelId in rankedModels) {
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
        }

        is ChatModelSelection.GlobalAuto -> {
          val byokQueues = mutableListOf<List<RoutedCandidate>>()
          for (provider in providers.filter { it.requiresApiKey && it.protocol != LlmProviderType.CLI_BACKED }) {
            val keys = resolveOrderedKeys(provider, keyVault)
            if (keys.isEmpty()) continue
            val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
            val rankedModels = rankModelsForProvider(provider, task, routingPreference, healthTracker)
            val providerCandidates =
              buildList {
                for ((alias, secret) in keys) {
                  for (modelId in rankedModels) {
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
            if (providerCandidates.isNotEmpty()) {
              byokQueues.add(providerCandidates)
            }
          }

          if (byokQueues.isEmpty()) {
            val legacyKey = keyVault.readSecret(legacyConfig.activeProvider.slotAlias)
            if (!legacyKey.isNullOrBlank()) {
              val provider = synthesizeLegacyProvider(legacyConfig)
              val baseUrl =
                resolveCandidateBaseUrl(
                  legacyConfig.customBaseUrl.ifBlank { provider.baseUrl },
                  baseUrlOverride,
                )
              byokQueues.add(
                listOf(
                  RoutedCandidate(
                    provider = provider,
                    modelId = legacyConfig.modelId.ifBlank { provider.defaultModel },
                    apiKey = legacyKey,
                    baseUrl = baseUrl,
                    keyAlias = legacyConfig.activeProvider.slotAlias,
                  )
                )
              )
            }
          }

          val orderedKeylessIds = listOf("pollinations", "kilo-gateway-free", "ai-horde")
          val orderedKeylessProviders =
            buildList {
              listOf("pollinations", "kilo-gateway-free").forEach { id ->
                providers.firstOrNull { it.providerId == id }?.let(::add)
              }
              providers
                .filter {
                  !it.requiresApiKey &&
                    it.protocol != LlmProviderType.CLI_BACKED &&
                    it.providerId !in orderedKeylessIds
                }
                .forEach(::add)
              if (!disallowNonToolModels) {
                providers.firstOrNull { it.providerId == "ai-horde" }?.let(::add)
              }
            }

          val keylessQueues =
            orderedKeylessProviders.mapNotNull { provider ->
              val keys = resolveCandidateKeys(provider, keyVault)
              val baseUrl = resolveCandidateBaseUrl(provider.baseUrl, baseUrlOverride)
              val eligibleModels = rankModelsForProvider(provider, task, routingPreference, healthTracker)
              val rawFallbackModels =
                provider.enabledModelIds.ifEmpty { listOf(provider.defaultModel) }
              val fallbackModels =
                if (disallowNonToolModels) {
                  rawFallbackModels.filter { supportsToolCalling(provider, it) }
                } else {
                  rawFallbackModels
                }
              val orderedModels = (eligibleModels + fallbackModels).distinct()
              val primaryKey = keys.firstOrNull() ?: (provider.keystoreAlias to "")
              orderedModels
                .map { modelId ->
                  RoutedCandidate(
                    provider = provider,
                    modelId = modelId,
                    apiKey = primaryKey.second,
                    baseUrl = baseUrl,
                    keyAlias = primaryKey.first,
                  )
                }
                .takeIf { it.isNotEmpty() }
            }

          // Explicit readiness gate: only authenticated, installed PRoot CLI providers can join GlobalAuto.
          // Prefer HTTP tool-capable providers during BUILD/tool turns, but allow CLI XML tool-bridge fallback
          // when no eligible BYOK/keyless HTTP candidates exist (and never when vision is required).
          val hasHttpCandidates = byokQueues.isNotEmpty() || keylessQueues.isNotEmpty()
          val allowCliXmlToolBridgeInGlobalAuto = !task.requiresVision && (!disallowNonToolModels || !hasHttpCandidates)
          val readyCliQueues =
            if (allowCliXmlToolBridgeInGlobalAuto) {
              val cliTask = if (disallowNonToolModels) task.copy(requiresTools = false, requiresVision = false) else task
              providers
                .filter { it.protocol == LlmProviderType.CLI_BACKED && it.isCliReady }
                .mapNotNull { provider ->
                  val rankedModels =
                    rankModelsForProvider(provider, cliTask, routingPreference, healthTracker)
                  val fallbackModels =
                    if (rankedModels.isNotEmpty()) {
                      emptyList()
                    } else {
                      (provider.enabledModelIds + listOf(provider.defaultModel))
                        .filter { it.isNotBlank() }
                        .distinct()
                        .filter {
                          routingPreference != RoutingPreference.ALWAYS_FREE ||
                            provider.isAlwaysFreeModel(it)
                        }
                    }
                  val orderedModels = (rankedModels + fallbackModels).distinct()
                  orderedModels
                    .map { modelId ->
                      RoutedCandidate(
                        provider = provider,
                        modelId = modelId,
                        apiKey = "",
                        baseUrl = provider.baseUrl,
                        keyAlias = provider.keystoreAlias,
                      )
                    }
                    .takeIf { it.isNotEmpty() }
                }
            } else {
              emptyList()
            }

          val interleavedByok = interleaveQueues(byokQueues)
          val interleavedKeyless = interleaveQueues(keylessQueues)
          val interleavedCli = interleaveQueues(readyCliQueues)
          interleavedByok + interleavedKeyless + interleavedCli
        }
      }

    val nonExcluded =
      if (excludedCandidateKeys.isEmpty()) candidates
      else candidates.filterNot { candidateIdentityKey(it) in excludedCandidateKeys }

    if (effectiveSelection is ChatModelSelection.SpecificModel) {
      val specificPool = nonExcluded.ifEmpty { candidates }
      return specificPool
        .filter { candidate -> healthTracker?.isAvailable(candidate) != false }
        .ifEmpty { specificPool }
        .take(MAX_SPECIFIC_MODEL_CANDIDATES)
    }

    val allowCliXmlToolBridge =
      effectiveSelection is ChatModelSelection.ProviderAuto ||
        (effectiveSelection is ChatModelSelection.GlobalAuto &&
          !task.requiresVision &&
          nonExcluded.none { it.provider.protocol != LlmProviderType.CLI_BACKED && supportsToolCalling(it.provider, it.modelId) })

    val healthy =
      nonExcluded.filter { candidate ->
        val isCli = candidate.provider.protocol == LlmProviderType.CLI_BACKED
        if (isCli && !candidate.provider.isCliReady) {
          return@filter false
        }
        val toolRequirementMet =
          !disallowNonToolModels ||
            (candidate.provider.providerId != "ai-horde" &&
              (supportsToolCalling(candidate.provider, candidate.modelId) ||
                (isCli && allowCliXmlToolBridge)))
        healthTracker?.isAvailable(candidate) != false &&
          toolRequirementMet &&
          (routingPreference != RoutingPreference.ALWAYS_FREE ||
            candidate.provider.isAlwaysFreeModel(candidate.modelId))
      }
    val healthyEligible =
      healthy.filter { candidate ->
        val effectiveTask =
          if (candidate.provider.protocol == LlmProviderType.CLI_BACKED && allowCliXmlToolBridge) {
            task.copy(requiresTools = false, requiresVision = false)
          } else {
            task
          }
        isEligible(candidate.provider, candidate.modelId, effectiveTask, routingPreference)
      }
    val eligibleIds = healthyEligible.mapTo(HashSet()) { candidateIdentityKey(it) }
    val healthyByokEligible =
      healthyEligible.filter { it.provider.requiresApiKey && it.provider.protocol != LlmProviderType.CLI_BACKED }
    val healthyKeylessEligible =
      healthyEligible.filter { !it.provider.requiresApiKey && it.provider.protocol != LlmProviderType.CLI_BACKED }
    val healthyCliEligible =
      healthyEligible.filter { it.provider.protocol == LlmProviderType.CLI_BACKED }
    val healthyKeylessFallback =
      healthy.filter { candidate ->
        !candidate.provider.requiresApiKey &&
          candidate.provider.protocol != LlmProviderType.CLI_BACKED &&
          candidateIdentityKey(candidate) !in eligibleIds &&
          (!disallowNonToolModels ||
            (candidate.provider.providerId != "ai-horde" &&
              supportsToolCalling(candidate.provider, candidate.modelId)))
      }

    val sortedByok =
      healthyByokEligible
        .withIndex()
        .sortedWith(
          compareBy<IndexedValue<RoutedCandidate>> {
            candidatePriority(it.value, task, routingPreference, healthTracker)
          }.thenBy { it.index }
        )
        .map { it.value }

    val sortedKeylessRaw =
      healthyKeylessEligible
        .withIndex()
        .sortedWith(
          compareBy<IndexedValue<RoutedCandidate>> {
            candidatePriority(it.value, task, routingPreference, healthTracker)
          }.thenBy { it.index }
        )
        .map { it.value }
    val sortedKeyless =
      if (disallowNonToolModels) {
        sortedKeylessRaw.filterNot { it.provider.providerId == "ai-horde" }
      } else {
        sortedKeylessRaw.filterNot { it.provider.providerId == "ai-horde" } +
          sortedKeylessRaw.filter { it.provider.providerId == "ai-horde" }
      }
    val sortedCli =
      healthyCliEligible
        .withIndex()
        .sortedWith(
          compareBy<IndexedValue<RoutedCandidate>> {
            candidatePriority(it.value, task, routingPreference, healthTracker)
          }.thenBy { it.index }
        )
        .map { it.value }

    val merged =
      when {
        effectiveSelection is ChatModelSelection.GlobalAuto &&
          routingPreference == RoutingPreference.ALWAYS_FREE ->
          (sortedByok + sortedKeyless + sortedCli + healthyKeylessFallback).distinctBy(::candidateIdentityKey)
        effectiveSelection is ChatModelSelection.GlobalAuto &&
          routingPreference == RoutingPreference.LOW_COST -> {
          val freeByok =
            sortedByok.filter { it.provider.isAlwaysFreeModel(it.modelId) }
          val otherByok =
            sortedByok.filterNot { it.provider.isAlwaysFreeModel(it.modelId) }
          (freeByok + sortedKeyless + sortedCli + otherByok + healthyKeylessFallback)
            .distinctBy(::candidateIdentityKey)
        }
        else ->
          (sortedByok + sortedKeyless + sortedCli + healthyKeylessFallback).distinctBy(::candidateIdentityKey)
      }

    val diversified =
      enforceProviderDiversity(merged, MAX_CANDIDATES_PER_PROVIDER)
        .take(MAX_AUTO_CANDIDATES_PER_TURN)

    if (pinnedCandidateKey.isNullOrBlank()) {
      return diversified
    }
    val pinnedCandidate =
      healthyEligible.firstOrNull { candidateIdentityKey(it) == pinnedCandidateKey }
        ?: if (!task.requiresVision) {
          healthy.firstOrNull { candidateIdentityKey(it) == pinnedCandidateKey }
        } else {
          null
        }
    return if (pinnedCandidate != null) {
      (listOf(pinnedCandidate) + diversified.filterNot { candidateIdentityKey(it) == pinnedCandidateKey })
        .take(MAX_AUTO_CANDIDATES_PER_TURN)
    } else {
      diversified
    }
  }

  private fun interleaveQueues(queues: List<List<RoutedCandidate>>): List<RoutedCandidate> {
    if (queues.isEmpty()) return emptyList()
    val interleaved = mutableListOf<RoutedCandidate>()
    val maxDepth = queues.maxOf { it.size }
    for (depth in 0 until maxDepth) {
      for (queue in queues) {
        if (depth < queue.size) {
          interleaved.add(queue[depth])
        }
      }
    }
    return interleaved
  }

  internal fun candidateIdentityKey(candidate: RoutedCandidate): String =
    "${candidate.provider.providerId}::${candidate.modelId}::${candidate.keyAlias}"

  private fun enforceProviderDiversity(
    candidates: List<RoutedCandidate>,
    maxPerProvider: Int,
  ): List<RoutedCandidate> {
    if (candidates.size <= 1) return candidates
    val counts = mutableMapOf<String, Int>()
    val primaryPass = mutableListOf<RoutedCandidate>()
    val deferredPass = mutableListOf<RoutedCandidate>()
    for (candidate in candidates) {
      val count = counts[candidate.provider.providerId] ?: 0
      if (count < maxPerProvider) {
        counts[candidate.provider.providerId] = count + 1
        primaryPass.add(candidate)
      } else {
        deferredPass.add(candidate)
      }
    }
    return primaryPass + deferredPass
  }

  internal fun rankModelsForProvider(
    provider: SavedProviderConfig,
    task: RoutingTaskProfile,
    routingPreference: RoutingPreference = RoutingPreference.BALANCED,
    healthTracker: ProviderHealthTracker? = null,
  ): List<String> {
    val rawIds =
      if (provider.providerId == "kilo-gateway-free") {
        (provider.enabledModelIds + provider.defaultModel).filter { it.isNotBlank() }.distinct()
      } else if (provider.enabledModelIds.isNotEmpty()) {
        provider.enabledModelIds
      } else {
        (listOf(provider.defaultModel) + provider.fetchedModels.filter { it.effectiveIsAlwaysFree }.map { it.id })
          .filter { it.isNotBlank() }
          .distinct()
      }
    val statusById = provider.fetchedModels.associateBy({ it.id }, { it.testStatus })

    return rawIds
      .distinct()
      .filter { isEligible(provider, it, task, routingPreference) }
      .sortedWith(
        compareBy<String>(
          { statusPriority(statusById[it] ?: ModelTestStatus.UNTESTED) },
          {
            modelPriority(provider, it, task, routingPreference) * 5 +
              probeLatencyPenalty(provider, it) +
              (healthTracker?.trustScoreAdjustment(provider.providerId, it) ?: 0)
          },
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

  private fun modelPriority(
    provider: SavedProviderConfig,
    modelId: String,
    task: RoutingTaskProfile,
    preference: RoutingPreference,
  ): Int {
    val lower = modelId.lowercase(Locale.US)
    val heavy = isHeavyModel(lower)
    val fast = isFastModel(lower)
    val info = modelInfo(provider, modelId)
    val isFree = provider.isAlwaysFreeModel(modelId)
    val isHorde = provider.providerId == "ai-horde"
    val base = when (preference) {
      RoutingPreference.FAST -> if (fast) 0 else if (heavy) 2 else 1
      RoutingPreference.ALWAYS_FREE ->
        when {
          isFree && fast -> 0
          isFree -> 1
          else -> 4
        }
      RoutingPreference.LOW_COST ->
        when {
          isFree -> 0
          info?.inputPricePerMillion != null || info?.outputPricePerMillion != null -> 1
          info?.tier == ModelTier.PAID -> 2
          else -> 3
        }
      RoutingPreference.INTELLIGENCE_TOOLS -> if (heavy) 0 else if (fast) 2 else 1
      RoutingPreference.BALANCED ->
        if (task.isComplex) {
          if (heavy) 0 else if (fast) 2 else 1
        } else {
          if (fast) 0 else if (heavy) 2 else 1
        }
    }
    return base + if (isHorde) 50 else 0
  }

  private fun probeLatencyPenalty(provider: SavedProviderConfig, modelId: String): Int {
    val latencyMs = modelInfo(provider, modelId)?.lastLatencyMs ?: return 0
    return when {
      latencyMs <= 800L -> -8
      latencyMs <= 1_800L -> -4
      latencyMs <= 3_500L -> 0
      latencyMs <= 6_000L -> 4
      else -> 9
    }
  }

  private fun candidatePriority(
    candidate: RoutedCandidate,
    task: RoutingTaskProfile,
    preference: RoutingPreference,
    healthTracker: ProviderHealthTracker? = null,
  ): Int {
    val status = modelInfo(candidate.provider, candidate.modelId)?.testStatus ?: ModelTestStatus.UNTESTED
    val trustDelta = healthTracker?.trustScoreAdjustment(candidate.provider.providerId, candidate.modelId) ?: 0
    return statusPriority(status) * 20 +
      modelPriority(candidate.provider, candidate.modelId, task, preference) * 5 +
      probeLatencyPenalty(candidate.provider, candidate.modelId) +
      trustDelta
  }

  private fun isEligible(
    provider: SavedProviderConfig,
    modelId: String,
    task: RoutingTaskProfile,
    routingPreference: RoutingPreference = RoutingPreference.BALANCED,
  ): Boolean {
    if (routingPreference == RoutingPreference.ALWAYS_FREE && !provider.isAlwaysFreeModel(modelId)) {
      return false
    }
    val contextWindow = contextWindow(provider, modelId)
    if (task.estimatedInputTokens > contextWindow) return false
    if (task.requiresTools && !supportsToolCalling(provider, modelId)) return false
    if (task.requiresVision && !supportsVision(provider, modelId)) return false
    return true
  }

  private fun modelInfo(provider: SavedProviderConfig, modelId: String): ProviderModelInfo? =
    provider.fetchedModels.firstOrNull { it.id.equals(modelId, ignoreCase = true) }

  private fun contextWindow(provider: SavedProviderConfig, modelId: String): Int {
    modelInfo(provider, modelId)?.contextWindowTokens?.takeIf { it > 0 }?.let { return it }
    val lower = modelId.lowercase(Locale.US)
    return when {
      provider.providerId == "kilo-gateway-free" || lower.contains("kilo-auto") -> 128_000
      provider.providerId == "pollinations" && lower == "openai" -> 128_000
      lower.contains("gemini-2") || lower.contains("gemini-3") -> 1_000_000
      lower.contains("claude") -> 200_000
      lower.contains("gpt-4.1") || lower.contains("gpt-5") -> 1_000_000
      lower.contains("gpt-4o") || lower.contains("gpt-4.5") -> 128_000
      lower.contains("o4") || lower.contains("o3") || lower.contains("o1") -> 200_000
      lower.contains("deepseek") || lower.contains("qwen") -> 64_000
      lower.contains("llama-4") -> 128_000
      lower.contains("llama") || lower.contains("mistral") -> 32_000
      else -> 16_000
    }
  }

  internal fun supportsToolCalling(provider: SavedProviderConfig, modelId: String): Boolean {
    if (provider.protocol == LlmProviderType.CLI_BACKED || provider.providerId == "ai-horde") return false
    modelInfo(provider, modelId)?.supportsToolCalling?.let { return it }
    val lower = modelId.lowercase(Locale.US)
    if (listOf("embedding", "embed-", "whisper", "moderation", "rerank", "tts", "image-").any(lower::contains)) {
      return false
    }
    return listOf(
      "gemini", "claude", "gpt-", "o1", "o3", "o4", "deepseek", "llama", "qwen",
      "mistral", "mixtral", "command", "sonar", "openai", "kilo-auto", "grok", "nova", "glm",
    ).any(lower::contains) && !lower.contains("gemma")
  }

  internal fun supportsVision(provider: SavedProviderConfig, modelId: String): Boolean {
    if (provider.protocol == LlmProviderType.CLI_BACKED) return false
    modelInfo(provider, modelId)?.supportsVision?.let { return it }
    val lower = modelId.lowercase(Locale.US)
    if (provider.providerId == "pollinations" && lower in setOf("openai", "openai-large", "openai-fast", "gemini-fast", "claude-hybridspace")) {
      return true
    }
    return listOf(
      "gemini", "claude", "gpt-4o", "gpt-4.1", "gpt-4.5", "gpt-5",
      "o3", "o4", "qwen-vl", "qwen2-vl", "qwen2.5-vl", "qwen3-vl",
      "llava", "pixtral", "molmo", "llama-4", "llama-3.2-11b-vision", "llama-3.2-90b-vision",
      "gemma-3", "grok-2-vision", "grok-vision", "nova-pro", "nova-lite", "openai/gpt-4o",
    ).any(lower::contains)
  }

  private fun isHeavyModel(lower: String): Boolean =
    listOf("pro", "opus", "sonnet", "large", "reasoner", "reasoning", "70b", "405b", "gpt-4o", "o1", "o3")
      .any(lower::contains) && !isFastModel(lower)

  private fun isFastModel(lower: String): Boolean =
    listOf("mini", "flash", "haiku", "lite", "nano", "8b", "small", "instant")
      .any(lower::contains)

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

  private const val MAX_SPECIFIC_MODEL_CANDIDATES = 3
  private const val MAX_AUTO_CANDIDATES_PER_TURN = 8
  private const val MAX_CANDIDATES_PER_PROVIDER = 2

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

  fun modelsEndpointUrl(
    protocol: LlmProviderType,
    baseUrl: String,
    providerId: String = "",
  ): String {
    val clean = baseUrl.trim().trimEnd('/')
    if (providerId == "ai-horde") {
      return if (clean.endsWith("/api/v2/status/models")) "$clean?type=text"
      else "$clean/api/v2/status/models?type=text"
    }
    if (providerId == "github-models" ||
      runCatching { URI(clean).host?.lowercase(Locale.US) }.getOrNull() == "models.github.ai"
    ) {
      return when {
        clean.endsWith("/catalog/models") -> clean
        clean.endsWith("/inference") -> clean.removeSuffix("/inference") + "/catalog/models"
        else -> "$clean/catalog/models"
      }
    }
    return when (protocol) {
      LlmProviderType.GEMINI ->
        when {
          clean.endsWith("/models") -> clean
          clean.endsWith("/v1beta") || clean.endsWith("/v1") -> "$clean/models"
          else -> "$clean/v1beta/models"
        }
      LlmProviderType.ANTHROPIC ->
        when {
          clean.endsWith("/models") -> clean
          clean.endsWith("/v1") -> "$clean/models"
          else -> "$clean/v1/models"
        }
      LlmProviderType.OPENAI_COMPATIBLE, LlmProviderType.CLI_BACKED -> {
        val base = clean.removeSuffix("/chat/completions").trimEnd('/')
        if (base.endsWith("/models")) base else "$base/models"
      }
    }
  }

  fun chatCompletionsUrl(baseUrl: String): String {
    val clean = baseUrl.trim().trimEnd('/')
    return if (clean.endsWith("/chat/completions")) clean else "$clean/chat/completions"
  }

  fun geminiGenerateUrl(baseUrl: String, modelId: String): String {
    val clean = baseUrl.trim().trimEnd('/')
    val normalizedModel = modelId.removePrefix("models/")
    return when {
      clean.endsWith("/v1beta/models") || clean.endsWith("/v1/models") ->
        "$clean/$normalizedModel:generateContent"
      clean.endsWith("/v1beta") || clean.endsWith("/v1") ->
        "$clean/models/$normalizedModel:generateContent"
      else -> "$clean/v1beta/models/$normalizedModel:generateContent"
    }
  }

  fun geminiStreamUrl(baseUrl: String, modelId: String): String {
    val clean = baseUrl.trim().trimEnd('/')
    val normalizedModel = modelId.removePrefix("models/")
    return when {
      clean.endsWith("/v1beta/models") || clean.endsWith("/v1/models") ->
        "$clean/$normalizedModel:streamGenerateContent?alt=sse"
      clean.endsWith("/v1beta") || clean.endsWith("/v1") ->
        "$clean/models/$normalizedModel:streamGenerateContent?alt=sse"
      else -> "$clean/v1beta/models/$normalizedModel:streamGenerateContent?alt=sse"
    }
  }

  fun anthropicMessagesUrl(baseUrl: String): String {
    val clean = baseUrl.trim().trimEnd('/')
    return when {
      clean.endsWith("/messages") -> clean
      clean.endsWith("/v1") -> "$clean/messages"
      else -> "$clean/v1/messages"
    }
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
        LlmProviderType.OPENAI_COMPATIBLE, LlmProviderType.CLI_BACKED -> parseOpenAiModels(trimmed, providerId)
      }
    return parsed.distinctBy { it.id }
  }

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
        val supportsTools = !id.contains("gemma", ignoreCase = true)
        val supportsVision = !id.contains("gemma", ignoreCase = true)
        add(
          ProviderModelInfo(
            id = id,
            displayName = display,
            tier = tier,
            pricingLabel = pricingLabel,
            contextWindowTokens = obj.optInt("inputTokenLimit").takeIf { it > 0 },
            supportsToolCalling = supportsTools,
            supportsVision = supportsVision,
            isAlwaysFree = tier == ModelTier.FREE,
            categories =
              ModelCategoryClassifier.classify(
                modelId = id,
                displayName = display,
                tier = tier,
                supportsToolCalling = supportsTools,
                supportsVision = supportsVision,
              ),
          )
        )
      }
    }
  }

  private fun parseAnthropicModels(body: String, providerId: String): List<ProviderModelInfo> {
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
        val architecture = obj.optJSONObject("architecture")
        val inputModalities = architecture?.optJSONArray("input_modalities")
        val supportsVision =
          inputModalities?.let { modalities ->
            (0 until modalities.length()).any { modalities.optString(it) == "image" }
          } ?: true
        val supportedParameters = obj.optJSONArray("supported_parameters")
        val supportsTools =
          supportedParameters?.let { parameters ->
            (0 until parameters.length()).any { parameters.optString(it) == "tools" }
          } ?: true
        val topProvider = obj.optJSONObject("top_provider")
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
            contextWindowTokens =
              obj.optInt("max_input_tokens").takeIf { it > 0 }
                ?: obj.optInt("context_length").takeIf { it > 0 }
                ?: topProvider?.optInt("context_length")?.takeIf { it > 0 },
            inputPricePerMillion = promptPrice?.times(1_000_000.0),
            outputPricePerMillion = completionPrice?.times(1_000_000.0),
            supportsToolCalling = supportsTools,
            supportsVision = supportsVision,
            isAlwaysFree = tier == ModelTier.FREE,
            categories =
              ModelCategoryClassifier.classify(
                modelId = id,
                displayName = display,
                tier = tier,
                supportsToolCalling = supportsTools,
                supportsVision = supportsVision,
              ),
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
        val architecture = obj.optJSONObject("architecture")
        val inputModalities = architecture?.optJSONArray("input_modalities")
        val supportsVision =
          inputModalities?.let { modalities ->
            (0 until modalities.length()).any { modalities.optString(it) == "image" }
          }
        val supportedParameters = obj.optJSONArray("supported_parameters")
        val supportsTools =
          supportedParameters?.let { parameters ->
            (0 until parameters.length()).any { parameters.optString(it) == "tools" }
          }
        val topProvider = obj.optJSONObject("top_provider")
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
            contextWindowTokens =
              obj.optInt("context_length").takeIf { it > 0 }
                ?: topProvider?.optInt("context_length")?.takeIf { it > 0 },
            inputPricePerMillion = promptPrice?.times(1_000_000.0),
            outputPricePerMillion = completionPrice?.times(1_000_000.0),
            supportsToolCalling = supportsTools,
            supportsVision = supportsVision,
            isAlwaysFree = tier == ModelTier.FREE,
            categories =
              ModelCategoryClassifier.classify(
                modelId = id,
                displayName = display,
                tier = tier,
                supportsToolCalling = supportsTools,
                supportsVision = supportsVision,
              ),
          )
        )
      }
    }
  }

  private fun legacyProviderId(protocol: LlmProviderType): String =
    when (protocol) {
      LlmProviderType.GEMINI -> "google"
      LlmProviderType.ANTHROPIC -> "anthropic"
      LlmProviderType.OPENAI_COMPATIBLE -> "openai"
      LlmProviderType.CLI_BACKED -> "cli-opencode"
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
