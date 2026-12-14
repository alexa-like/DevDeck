package com.shellpilot.app.data.llm

import com.shellpilot.app.domain.model.ModelProbeResult
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.KeyVaultRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

data class ProbeTarget(
  val provider: SavedProviderConfig,
  val modelId: String,
)

data class AutoProbeSweepSummary(
  val probedCount: Int,
  val passedCount: Int,
  val failedCount: Int,
  val fastestProviderId: String? = null,
  val fastestModelId: String? = null,
  val fastestLatencyMs: Long? = null,
  val completedAtMs: Long = System.currentTimeMillis(),
) {
  fun toStatusText(): String {
    if (probedCount == 0) return "No ready models to ping."
    val speedPart =
      if (fastestModelId != null && fastestLatencyMs != null) {
        " · Fastest: ${fastestModelId.substringAfterLast('/')} (${fastestLatencyMs}ms)"
      } else {
        ""
      }
    return "Pinged $probedCount model(s): $passedCount ready, $failedCount unavailable$speedPart"
  }
}

class ModelAutoProbeCoordinator(
  private val keyVault: KeyVaultRepository,
  private val llmClient: AgentLlmClient,
) {
  fun selectProbeTargets(
    providers: List<SavedProviderConfig>,
    providerFilterId: String? = null,
    alwaysFreeOnly: Boolean = false,
    staleAfterMs: Long = DEFAULT_PROBE_TTL_MS,
    forceAll: Boolean = false,
    includeCliBacked: Boolean = providerFilterId != null,
  ): List<ProbeTarget> {
    val nowMs = System.currentTimeMillis()
    val perProviderCap = if (providerFilterId != null) 4 else MAX_TARGETS_PER_PROVIDER
    val targets = mutableListOf<ProbeTarget>()

    val readyProviders =
      providers.filter { provider ->
        (providerFilterId == null || provider.providerId == providerFilterId) &&
          (includeCliBacked || provider.protocol != com.shellpilot.app.domain.model.LlmProviderType.CLI_BACKED) &&
          provider.isReadyForSelection
      }

    for (provider in readyProviders) {
      val infoById = provider.fetchedModels.associateBy { it.id }
      val freeModels = provider.fetchedModels.filter { it.effectiveIsAlwaysFree }.map { it.id }
      val candidateModelIds =
        (provider.enabledModelIds + freeModels + listOf(provider.defaultModel))
          .map { it.trim() }
          .filter { it.isNotEmpty() }
          .distinct()
          .filter { !alwaysFreeOnly || provider.isAlwaysFreeModel(it) }
          .sortedWith(
            compareBy<String>(
              { if (it in provider.enabledModelIds) 0 else 1 },
              { if (provider.isAlwaysFreeModel(it)) 0 else 1 },
              { if (it == provider.defaultModel) 0 else 1 },
            )
          )

      val selectedForProvider =
        candidateModelIds
          .filter { modelId ->
            if (forceAll) {
              true
            } else {
              val info = infoById[modelId]
              val testedAt = info?.lastTestedAtMs ?: 0L
              info == null ||
                info.testStatus == ModelTestStatus.UNTESTED ||
                (testedAt > 0L && nowMs - testedAt >= staleAfterMs)
            }
          }
          .take(perProviderCap)

      selectedForProvider.forEach { modelId ->
        targets.add(ProbeTarget(provider = provider, modelId = modelId))
      }
    }

    return targets.take(MAX_TARGETS_PER_SWEEP)
  }

  suspend fun runSweep(
    providers: List<SavedProviderConfig>,
    providerFilterId: String? = null,
    alwaysFreeOnly: Boolean = false,
    forceAll: Boolean = false,
    includeCliBacked: Boolean = providerFilterId != null,
    onModelStarted: (providerId: String, modelId: String) -> Unit = { _, _ -> },
    onModelFinished: (providerId: String, modelId: String, result: ModelProbeResult) -> Unit = { _, _, _ -> },
  ): AutoProbeSweepSummary {
    val targets =
      selectProbeTargets(
        providers = providers,
        providerFilterId = providerFilterId,
        alwaysFreeOnly = alwaysFreeOnly,
        forceAll = forceAll,
        includeCliBacked = includeCliBacked,
      )
    if (targets.isEmpty()) {
      return AutoProbeSweepSummary(probedCount = 0, passedCount = 0, failedCount = 0)
    }

    val gate = Semaphore(MAX_CONCURRENCY)
    val results =
      coroutineScope {
        targets.map { target ->
          async {
            gate.withPermit {
              onModelStarted(target.provider.providerId, target.modelId)
              keyVault.updateModelProbeResult(
                providerId = target.provider.providerId,
                modelId = target.modelId,
                status = ModelTestStatus.TESTING,
                message = "Pinging...",
              )
              val res =
                try {
                  llmClient.probeModelQuick(target.provider, target.modelId)
                } catch (ce: CancellationException) {
                  throw ce
                }
              val probeResult =
                res.getOrElse { err ->
                  ModelProbeResult(
                    providerId = target.provider.providerId,
                    modelId = target.modelId,
                    success = false,
                    latencyMs = 0L,
                    message = err.message ?: "Ping failed",
                  )
                }
              if (probeResult.success) {
                keyVault.updateModelProbeResult(
                  providerId = target.provider.providerId,
                  modelId = target.modelId,
                  status = ModelTestStatus.PASSED,
                  message = probeResult.message,
                  latencyMs = probeResult.latencyMs,
                  testedAtMs = System.currentTimeMillis(),
                )
              } else {
                keyVault.updateModelProbeResult(
                  providerId = target.provider.providerId,
                  modelId = target.modelId,
                  status = ModelTestStatus.FAILED,
                  message = probeResult.message,
                  latencyMs = null,
                  testedAtMs = System.currentTimeMillis(),
                )
              }
              onModelFinished(target.provider.providerId, target.modelId, probeResult)
              probeResult
            }
          }
        }.awaitAll()
      }

    val passed = results.filter { it.success }
    val fastest = passed.minByOrNull { it.latencyMs }
    return AutoProbeSweepSummary(
      probedCount = results.size,
      passedCount = passed.size,
      failedCount = results.size - passed.size,
      fastestProviderId = fastest?.providerId,
      fastestModelId = fastest?.modelId,
      fastestLatencyMs = fastest?.latencyMs,
    )
  }

  fun findFastestReadyTarget(
    providers: List<SavedProviderConfig>,
    alwaysFreeOnly: Boolean = true,
  ): Pair<SavedProviderConfig, String>? {
    val candidates =
      providers
        .filter { it.isReadyForSelection }
        .flatMap { provider ->
          val ids =
            (provider.enabledModelIds + provider.fetchedModels.filter { it.effectiveIsAlwaysFree }.map { it.id } + listOf(provider.defaultModel))
              .filter { it.isNotBlank() }
              .distinct()
          ids
            .filter { !alwaysFreeOnly || provider.isAlwaysFreeModel(it) }
            .map { modelId ->
              val info = provider.fetchedModels.firstOrNull { it.id == modelId }
              Triple(provider, modelId, info)
            }
        }
        .sortedWith(
          compareBy(
            {
              when (it.third?.testStatus) {
                ModelTestStatus.PASSED -> 0
                ModelTestStatus.UNTESTED, ModelTestStatus.TESTING, null -> 1
                ModelTestStatus.FAILED -> 2
              }
            },
            { it.third?.lastLatencyMs ?: Long.MAX_VALUE },
            { if (!it.first.requiresApiKey) 0 else 1 },
          )
        )
    return candidates.firstOrNull()?.let { it.first to it.second }
  }

  companion object {
    const val MAX_CONCURRENCY = 4
    const val MAX_TARGETS_PER_PROVIDER = 6
    const val MAX_TARGETS_PER_SWEEP = 36
    const val DEFAULT_PROBE_TTL_MS = 10 * 60 * 1_000L
  }
}
