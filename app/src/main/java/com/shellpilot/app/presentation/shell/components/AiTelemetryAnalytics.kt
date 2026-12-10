package com.shellpilot.app.presentation.shell.components

import com.shellpilot.app.data.llm.ModelHealthSnapshot
import com.shellpilot.app.data.llm.ProviderUsageSnapshot
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.presentation.shell.MainUiState
import java.util.Locale
import kotlin.math.roundToInt

enum class ModelAvailabilityStatus {
  UNRESPONSIVE,
  HEALTHY,
  TESTING,
  UNTESTED,
}

enum class LatencySeriesSource {
  CHAT_TURNS,
  MODEL_PROBES,
  NONE,
}

data class LatencyDataPoint(
  val label: String,
  val latencyMs: Long,
  val isHealthy: Boolean = true,
)

data class ModelHealthEntry(
  val providerId: String,
  val providerName: String,
  val modelId: String,
  val displayName: String,
  val status: ModelAvailabilityStatus,
  val isAlwaysFree: Boolean,
  val isTesting: Boolean,
  val latencyMs: Long?,
  val httpStatus: Int?,
  val successCount: Int,
  val failureCount: Int,
  val consecutiveFailures: Int,
  val isInCooldown: Boolean,
  val isKeyDisabled: Boolean,
  val reasonMessage: String?,
  val lastCheckedAtMs: Long?,
  val canRetest: Boolean,
)

data class RankedProviderTelemetry(
  val providerId: String,
  val displayName: String,
  val slug: String,
  val protocol: LlmProviderType,
  val isReady: Boolean,
  val isKeylessOrFree: Boolean,
  val isActiveSelection: Boolean,
  val healthScore: Int,
  val readyModelsCount: Int,
  val unresponsiveModelsCount: Int,
  val untestedModelsCount: Int,
  val bestModelId: String?,
  val bestLatencyMs: Long?,
  val avgLatencyMs: Long?,
  val requestsSucceeded: Int,
  val requestsRateLimited: Int,
  val requestsFailed: Int,
  val totalRequests: Int,
  val successRatePercent: Int?,
  val inputTokens: Int,
  val outputTokens: Int,
  val totalTokens: Int,
  val lastHttpStatus: Int?,
)

data class AiTelemetryDashboardSummary(
  val totalProvidersConfigured: Int,
  val bestProvider: RankedProviderTelemetry?,
  val rankedProviders: List<RankedProviderTelemetry>,
  val providersWithUsage: List<RankedProviderTelemetry>,
  val totalRequests: Int,
  val succeededRequests: Int,
  val rateLimitedRequests: Int,
  val failedRequests: Int,
  val overallSuccessRatePercent: Int?,
  val totalInputTokens: Int,
  val totalOutputTokens: Int,
  val totalTokens: Int,
  val chatSessionTokens: Int,
  val avgLatencyMs: Long?,
  val latencyPoints: List<LatencyDataPoint>,
  val latencySeriesSource: LatencySeriesSource,
  val allModels: List<ModelHealthEntry>,
  val unresponsiveModels: List<ModelHealthEntry>,
  val healthyModels: List<ModelHealthEntry>,
  val untestedModels: List<ModelHealthEntry>,
)

object AiTelemetryAnalyzer {

  fun build(uiState: MainUiState): AiTelemetryDashboardSummary {
    val activeProviderId =
      when (val sel = uiState.chatModelSelection) {
        is ChatModelSelection.SpecificModel -> sel.providerId
        is ChatModelSelection.ProviderAuto -> sel.providerId
        is ChatModelSelection.GlobalAuto -> null
      }

    val allModelEntries = mutableListOf<ModelHealthEntry>()
    val rankedProviders = mutableListOf<RankedProviderTelemetry>()

    for (provider in uiState.providerConfigs) {
      val usage = uiState.providerUsageSnapshots[provider.providerId]
      val runtimeForProvider =
        uiState.modelHealthSnapshots.values.filter { it.providerId == provider.providerId }
      val runtimeByModel = runtimeForProvider.associateBy { it.modelId }
      val infoById = provider.fetchedModels.associateBy { it.id }

      val candidateModelIds =
        (provider.enabledModelIds +
          provider.fetchedModels.map { it.id } +
          runtimeForProvider.map { it.modelId } +
          listOf(provider.defaultModel))
          .map { it.trim() }
          .filter { it.isNotEmpty() }
          .distinct()

      val providerModelEntries =
        candidateModelIds.map { modelId ->
          val info = infoById[modelId]
          val runtime = runtimeByModel[modelId]
          val isTesting =
            modelId in uiState.testingModelIds || info?.testStatus == ModelTestStatus.TESTING

          val vaultFailed = info?.testStatus == ModelTestStatus.FAILED
          val vaultPassed = info?.testStatus == ModelTestStatus.PASSED
          val runtimeFailed =
            runtime != null &&
              (runtime.isKeyDisabled || runtime.isInCooldown || runtime.consecutiveFailures > 0)
          val runtimeRecovered =
            runtime != null &&
              runtime.successCount > 0 &&
              runtime.consecutiveFailures == 0 &&
              !runtime.isInCooldown &&
              !runtime.isKeyDisabled &&
              runtime.lastUpdatedMs >= (info?.lastTestedAtMs ?: 0L)

          val status =
            when {
              isTesting -> ModelAvailabilityStatus.TESTING
              runtimeFailed -> ModelAvailabilityStatus.UNRESPONSIVE
              vaultFailed && !runtimeRecovered -> ModelAvailabilityStatus.UNRESPONSIVE
              vaultPassed || runtimeRecovered -> ModelAvailabilityStatus.HEALTHY
              else -> ModelAvailabilityStatus.UNTESTED
            }

          val latency =
            listOfNotNull(
              runtime?.ewmaLatencyMs?.takeIf { it > 0L },
              runtime?.lastLatencyMs?.takeIf { it > 0L },
              info?.lastLatencyMs?.takeIf { it > 0L },
            ).firstOrNull()

          val reasonMessage =
            when (status) {
              ModelAvailabilityStatus.UNRESPONSIVE -> {
                runtime?.lastErrorMessage?.takeIf { it.isNotBlank() }
                  ?: info?.testMessage?.takeIf { it.isNotBlank() }
                  ?: when {
                    runtime?.isKeyDisabled == true -> "API key rejected (401/403)"
                    runtime?.isInCooldown == true && runtime.lastHttpStatus == 429 ->
                      "HTTP 429 rate limited · Cooldown active"
                    runtime?.isInCooldown == true -> "Cooldown after failure"
                    runtime?.lastHttpStatus != null -> "HTTP ${runtime.lastHttpStatus} error"
                    else -> "Did not respond"
                  }
              }
              ModelAvailabilityStatus.HEALTHY -> info?.testMessage
              ModelAvailabilityStatus.TESTING -> "Pinging…"
              ModelAvailabilityStatus.UNTESTED -> null
            }

          val lastCheckedAtMs =
            maxOf(info?.lastTestedAtMs ?: 0L, runtime?.lastUpdatedMs ?: 0L).takeIf { it > 0L }

          ModelHealthEntry(
            providerId = provider.providerId,
            providerName = provider.displayName,
            modelId = modelId,
            displayName = info?.displayName?.takeIf { it.isNotBlank() } ?: modelId,
            status = status,
            isAlwaysFree = provider.isAlwaysFreeModel(modelId),
            isTesting = isTesting,
            latencyMs = latency,
            httpStatus = runtime?.lastHttpStatus,
            successCount = runtime?.successCount ?: 0,
            failureCount = runtime?.failureCount ?: 0,
            consecutiveFailures = runtime?.consecutiveFailures ?: if (vaultFailed) 1 else 0,
            isInCooldown = runtime?.isInCooldown == true,
            isKeyDisabled = runtime?.isKeyDisabled == true,
            reasonMessage = reasonMessage,
            lastCheckedAtMs = lastCheckedAtMs,
            canRetest = provider.isReadyForSelection,
          )
        }

      allModelEntries += providerModelEntries

      val readyModels = providerModelEntries.filter { it.status == ModelAvailabilityStatus.HEALTHY }
      val unresponsiveModels =
        providerModelEntries.filter { it.status == ModelAvailabilityStatus.UNRESPONSIVE }
      val untestedModels =
        providerModelEntries.filter { it.status == ModelAvailabilityStatus.UNTESTED }

      val measuredLatencies =
        readyModels.mapNotNull { it.latencyMs } +
          listOfNotNull(usage?.lastLatencyMs?.takeIf { it > 0L })
      val bestModel = readyModels.minByOrNull { it.latencyMs ?: Long.MAX_VALUE }
      val bestLatencyMs =
        bestModel?.latencyMs ?: measuredLatencies.minOrNull()
      val avgLatencyMs =
        if (measuredLatencies.isNotEmpty()) {
          measuredLatencies.average().roundToInt().toLong()
        } else {
          null
        }

      val reqOk = usage?.requestsSucceeded ?: 0
      val req429 = usage?.requestsRateLimited ?: 0
      val reqFail = usage?.requestsFailed ?: 0
      val totalReqs = reqOk + reqFail
      val probedCount = readyModels.size + unresponsiveModels.size

      val successRatePercent =
        when {
          totalReqs > 0 -> ((reqOk * 100.0) / totalReqs).roundToInt()
          probedCount > 0 -> ((readyModels.size * 100.0) / probedCount).roundToInt()
          else -> null
        }

      val healthScore =
        computeProviderHealthScore(
          isReady = provider.isReadyForSelection,
          readyCount = readyModels.size,
          unresponsiveCount = unresponsiveModels.size,
          successRatePercent = successRatePercent,
          avgLatencyMs = avgLatencyMs,
          rateLimitedCount = req429,
        )

      val inTokens = usage?.estimatedInputTokens ?: 0
      val outTokens = usage?.estimatedOutputTokens ?: 0

      rankedProviders +=
        RankedProviderTelemetry(
          providerId = provider.providerId,
          displayName = provider.displayName,
          slug = provider.slug,
          protocol = provider.protocol,
          isReady = provider.isReadyForSelection,
          isKeylessOrFree = !provider.requiresApiKey || provider.fetchedModels.any { it.effectiveIsAlwaysFree },
          isActiveSelection = provider.providerId == activeProviderId,
          healthScore = healthScore,
          readyModelsCount = readyModels.size,
          unresponsiveModelsCount = unresponsiveModels.size,
          untestedModelsCount = untestedModels.size,
          bestModelId = bestModel?.modelId ?: provider.defaultModel.takeIf { it.isNotBlank() },
          bestLatencyMs = bestLatencyMs,
          avgLatencyMs = avgLatencyMs,
          requestsSucceeded = reqOk,
          requestsRateLimited = req429,
          requestsFailed = reqFail,
          totalRequests = totalReqs,
          successRatePercent = successRatePercent,
          inputTokens = inTokens,
          outputTokens = outTokens,
          totalTokens = inTokens + outTokens,
          lastHttpStatus = usage?.lastHttpStatus,
        )
    }

    val sortedProviders =
      rankedProviders.sortedWith(
        compareByDescending<RankedProviderTelemetry> { it.isReady }
          .thenByDescending { it.readyModelsCount > 0 || it.requestsSucceeded > 0 }
          .thenByDescending { it.healthScore }
          .thenBy { it.avgLatencyMs ?: Long.MAX_VALUE }
          .thenByDescending { it.requestsSucceeded }
          .thenBy { it.displayName.lowercase(Locale.US) }
      )

    val providersWithUsage =
      sortedProviders
        .filter { it.totalRequests > 0 || it.totalTokens > 0 }
        .sortedWith(
          compareByDescending<RankedProviderTelemetry> { it.totalTokens }
            .thenByDescending { it.totalRequests }
            .thenBy { it.displayName.lowercase(Locale.US) }
        )

    val totalOk = uiState.providerUsageSnapshots.values.sumOf { it.requestsSucceeded }
    val total429 = uiState.providerUsageSnapshots.values.sumOf { it.requestsRateLimited }
    val totalFail = uiState.providerUsageSnapshots.values.sumOf { it.requestsFailed }
    val totalReqs = totalOk + totalFail

    val totalInTokens = uiState.providerUsageSnapshots.values.sumOf { it.estimatedInputTokens }
    val totalOutTokens = uiState.providerUsageSnapshots.values.sumOf { it.estimatedOutputTokens }
    val chatSessionTokens = uiState.messages.mapNotNull { it.totalTokens }.sum()
    val totalTokens = totalInTokens + totalOutTokens

    val unresponsiveList =
      allModelEntries
        .filter { it.status == ModelAvailabilityStatus.UNRESPONSIVE }
        .sortedWith(
          compareByDescending<ModelHealthEntry> { it.isKeyDisabled }
            .thenByDescending { it.consecutiveFailures }
            .thenBy { it.providerName.lowercase(Locale.US) }
            .thenBy { it.modelId.lowercase(Locale.US) }
        )

    val healthyList =
      allModelEntries
        .filter { it.status == ModelAvailabilityStatus.HEALTHY }
        .sortedWith(
          compareBy<ModelHealthEntry> { it.latencyMs ?: Long.MAX_VALUE }
            .thenByDescending { it.successCount }
            .thenBy { it.providerName.lowercase(Locale.US) }
        )

    val untestedList =
      allModelEntries
        .filter {
          it.status == ModelAvailabilityStatus.UNTESTED ||
            it.status == ModelAvailabilityStatus.TESTING
        }
        .sortedWith(
          compareBy<ModelHealthEntry> { !it.canRetest }
            .thenBy { it.providerName.lowercase(Locale.US) }
            .thenBy { it.modelId.lowercase(Locale.US) }
        )

    val probedModelsCount = healthyList.size + unresponsiveList.size
    val overallSuccessRate =
      when {
        totalReqs > 0 -> ((totalOk * 100.0) / totalReqs).roundToInt()
        probedModelsCount > 0 -> ((healthyList.size * 100.0) / probedModelsCount).roundToInt()
        else -> null
      }

    val turnLatencies =
      uiState.messages
        .filter { it.isAgent && (it.latencyMs ?: 0L) > 0L }
        .takeLast(12)
        .mapIndexed { idx, msg ->
          LatencyDataPoint(
            label = "T${idx + 1}",
            latencyMs = msg.latencyMs ?: 0L,
            isHealthy = true,
          )
        }

    val probeLatencies =
      healthyList
        .mapNotNull { entry ->
          entry.latencyMs?.takeIf { it > 0L }?.let { ms ->
            LatencyDataPoint(
              label = entry.modelId.substringAfterLast('/').take(10),
              latencyMs = ms,
              isHealthy = true,
            )
          }
        }
        .take(10)

    val (latencyPoints, latencySource) =
      when {
        turnLatencies.isNotEmpty() -> turnLatencies to LatencySeriesSource.CHAT_TURNS
        probeLatencies.isNotEmpty() -> probeLatencies to LatencySeriesSource.MODEL_PROBES
        else -> emptyList<LatencyDataPoint>() to LatencySeriesSource.NONE
      }

    val allPositiveLatencies =
      latencyPoints.map { it.latencyMs } +
        sortedProviders.mapNotNull { it.avgLatencyMs }
    val avgLatencyMs =
      if (allPositiveLatencies.isNotEmpty()) {
        allPositiveLatencies.average().roundToInt().toLong()
      } else {
        null
      }

    val bestProvider =
      sortedProviders.firstOrNull {
        it.isReady && (it.readyModelsCount > 0 || it.requestsSucceeded > 0)
      } ?: sortedProviders.firstOrNull { it.isReady }

    return AiTelemetryDashboardSummary(
      totalProvidersConfigured = uiState.providerConfigs.count { it.isReadyForSelection },
      bestProvider = bestProvider,
      rankedProviders = sortedProviders,
      providersWithUsage = providersWithUsage,
      totalRequests = totalReqs,
      succeededRequests = totalOk,
      rateLimitedRequests = total429,
      failedRequests = totalFail,
      overallSuccessRatePercent = overallSuccessRate,
      totalInputTokens = totalInTokens,
      totalOutputTokens = totalOutTokens,
      totalTokens = totalTokens,
      chatSessionTokens = chatSessionTokens,
      avgLatencyMs = avgLatencyMs,
      latencyPoints = latencyPoints,
      latencySeriesSource = latencySource,
      allModels = allModelEntries,
      unresponsiveModels = unresponsiveList,
      healthyModels = healthyList,
      untestedModels = untestedList,
    )
  }

  private fun computeProviderHealthScore(
    isReady: Boolean,
    readyCount: Int,
    unresponsiveCount: Int,
    successRatePercent: Int?,
    avgLatencyMs: Long?,
    rateLimitedCount: Int,
  ): Int {
    if (!isReady) return 0
    var score = 50
    score +=
      when {
        successRatePercent != null -> ((successRatePercent / 100.0) * 30.0).roundToInt()
        else -> 10
      }
    val totalProbed = readyCount + unresponsiveCount
    if (totalProbed > 0) {
      val ratio = readyCount.toDouble() / totalProbed.toDouble()
      score += (ratio * 10.0).roundToInt()
    }
    if (avgLatencyMs != null && avgLatencyMs > 0L) {
      score +=
        when {
          avgLatencyMs <= 400L -> 15
          avgLatencyMs <= 1_000L -> 11
          avgLatencyMs <= 2_500L -> 7
          avgLatencyMs <= 5_000L -> 3
          else -> 0
        }
    }
    score -= (unresponsiveCount * 7).coerceAtMost(28)
    score -= (rateLimitedCount * 4).coerceAtMost(16)
    if (totalProbed > 0 && readyCount == 0) {
      score -= 15
    }
    return score.coerceIn(0, 100)
  }

  fun formatCompactTokens(tokens: Int): String =
    when {
      tokens >= 1_000_000 -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
      tokens >= 1_000 -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
      else -> tokens.toString()
    }
}
