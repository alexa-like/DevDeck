package com.shellpilot.app.data.llm

import com.shellpilot.app.data.backend.RemoteModelHealth
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ProviderUsageSnapshot(
  val providerId: String,
  val requestsSucceeded: Int = 0,
  val requestsFailed: Int = 0,
  val requestsRateLimited: Int = 0,
  val estimatedInputTokens: Int = 0,
  val estimatedOutputTokens: Int = 0,
  val lastHttpStatus: Int? = null,
  val lastLatencyMs: Long = 0L,
  val lastUpdatedMs: Long = 0L,
)

class ProviderHealthTracker(
  private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
  private data class KeyIdentity(
    val providerId: String,
    val keyAlias: String,
  )

  private data class CandidateIdentity(
    val providerId: String,
    val modelId: String,
    val keyAlias: String,
    val keyFingerprint: String,
  )

  private data class ModelTrustStats(
    var successCount: Int = 0,
    var failureCount: Int = 0,
    var consecutiveSuccesses: Int = 0,
    var consecutiveFailures: Int = 0,
    var ewmaLatencyMs: Long = 0L,
  )

  private data class TrustKey(
    val providerId: String,
    val modelId: String,
  )

  private val disabledKeys = mutableMapOf<KeyIdentity, String>()
  private val cooldowns = mutableMapOf<CandidateIdentity, Long>()
  private val modelTrustStats = mutableMapOf<TrustKey, ModelTrustStats>()
  private val providerTrustStats = mutableMapOf<String, ModelTrustStats>()
  private val remoteTrustByModel = mutableMapOf<TrustKey, Int>()
  private val providerUsageMap = mutableMapOf<String, ProviderUsageSnapshot>()
  private val _usageSnapshots = MutableStateFlow<Map<String, ProviderUsageSnapshot>>(emptyMap())
  val usageSnapshots: StateFlow<Map<String, ProviderUsageSnapshot>> = _usageSnapshots.asStateFlow()

  @Synchronized
  fun applyRemoteHealthSnapshots(snapshots: List<RemoteModelHealth>) {
    remoteTrustByModel.clear()
    snapshots.forEach { snap ->
      remoteTrustByModel[TrustKey(snap.providerId, snap.modelId)] =
        snap.trustAdjustment.coerceIn(-12, 24)
    }
  }

  @Synchronized
  internal fun isAvailable(candidate: RoutedCandidate): Boolean {
    val key = KeyIdentity(candidate.provider.providerId, candidate.keyAlias)
    val fingerprint = fingerprint(candidate.apiKey)
    val disabledFingerprint = disabledKeys[key]
    if (disabledFingerprint != null && disabledFingerprint != fingerprint) {
      disabledKeys.remove(key)
    } else if (disabledFingerprint == fingerprint) {
      return false
    }

    val identity = candidate.identity(fingerprint)
    val cooldownUntil = cooldowns[identity] ?: return true
    if (cooldownUntil <= nowMillis()) {
      cooldowns.remove(identity)
      return true
    }
    return false
  }

  @Synchronized
  internal fun recordSuccess(candidate: RoutedCandidate) {
    recordSuccess(candidate, latencyMs = 0L)
  }

  @Synchronized
  internal fun recordSuccess(candidate: RoutedCandidate, latencyMs: Long) {
    cooldowns.remove(candidate.identity(fingerprint(candidate.apiKey)))
    disabledKeys.remove(KeyIdentity(candidate.provider.providerId, candidate.keyAlias))
    updateTrustSuccess(
      modelTrustStats.getOrPut(TrustKey(candidate.provider.providerId, candidate.modelId)) { ModelTrustStats() },
      latencyMs,
    )
    updateTrustSuccess(
      providerTrustStats.getOrPut(candidate.provider.providerId) { ModelTrustStats() },
      latencyMs,
    )
    val prev = providerUsageMap[candidate.provider.providerId]
      ?: ProviderUsageSnapshot(providerId = candidate.provider.providerId)
    providerUsageMap[candidate.provider.providerId] =
      prev.copy(
        requestsSucceeded = prev.requestsSucceeded + 1,
        lastHttpStatus = 200,
        lastLatencyMs = latencyMs.coerceAtLeast(prev.lastLatencyMs.takeIf { latencyMs <= 0L } ?: 0L),
        lastUpdatedMs = System.currentTimeMillis(),
      )
    _usageSnapshots.value = providerUsageMap.toMap()
  }

  @Synchronized
  fun recordTokenUsage(providerId: String, inputTokens: Int?, outputTokens: Int?) {
    if (providerId.isBlank()) return
    val inDelta = (inputTokens ?: 0).coerceAtLeast(0)
    val outDelta = (outputTokens ?: 0).coerceAtLeast(0)
    if (inDelta == 0 && outDelta == 0) return
    val prev = providerUsageMap[providerId] ?: ProviderUsageSnapshot(providerId = providerId)
    providerUsageMap[providerId] =
      prev.copy(
        estimatedInputTokens = prev.estimatedInputTokens + inDelta,
        estimatedOutputTokens = prev.estimatedOutputTokens + outDelta,
        lastUpdatedMs = System.currentTimeMillis(),
      )
    _usageSnapshots.value = providerUsageMap.toMap()
  }

  private fun updateTrustSuccess(stats: ModelTrustStats, latencyMs: Long) {
    stats.successCount++
    stats.consecutiveSuccesses++
    stats.consecutiveFailures = 0
    if (latencyMs > 0L) {
      stats.ewmaLatencyMs =
        if (stats.ewmaLatencyMs <= 0L) latencyMs
        else ((stats.ewmaLatencyMs * 7L) + (latencyMs * 3L)) / 10L
    }
  }

  private fun updateTrustFailure(stats: ModelTrustStats) {
    stats.failureCount++
    stats.consecutiveFailures++
    stats.consecutiveSuccesses = 0
  }

  @Synchronized
  internal fun resetKeyHealth(providerId: String, keyAlias: String) {
    disabledKeys.remove(KeyIdentity(providerId, keyAlias))
    cooldowns.entries.removeIf { it.key.providerId == providerId && it.key.keyAlias == keyAlias }
  }

  @Synchronized
  internal fun recordFailure(candidate: RoutedCandidate, error: Throwable) {
    val fingerprint = fingerprint(candidate.apiKey)
    val identity = candidate.identity(fingerprint)
    val httpError = error as? ProviderHttpException
    val statusCode = httpError?.statusCode
    if (statusCode == 401 || statusCode == 403) {
      if (candidate.apiKey.isNotBlank()) {
        disabledKeys[KeyIdentity(candidate.provider.providerId, candidate.keyAlias)] = fingerprint
      } else {
        cooldowns[identity] = cooldownDeadline(KEYLESS_AUTH_COOLDOWN_MS)
      }
    } else if (statusCode == 429) {
      val cooldown = httpError.retryAfterMillis ?: RATE_LIMIT_COOLDOWN_MS
      cooldowns[identity] = cooldownDeadline(cooldown)
    } else if (statusCode in listOf(400, 402, 404, 405, 408, 422)) {
      cooldowns[identity] = cooldownDeadline(UNAVAILABLE_COOLDOWN_MS)
    } else if (statusCode != null && statusCode in 500..599) {
      cooldowns[identity] = cooldownDeadline(SERVER_COOLDOWN_MS)
    } else if (
      httpError == null &&
        (error is IOException || error is ProviderTransportException || error is ProviderTimeoutException)
    ) {
      cooldowns[identity] = cooldownDeadline(SERVER_COOLDOWN_MS)
    }

    updateTrustFailure(
      modelTrustStats.getOrPut(TrustKey(candidate.provider.providerId, candidate.modelId)) { ModelTrustStats() }
    )
    updateTrustFailure(
      providerTrustStats.getOrPut(candidate.provider.providerId) { ModelTrustStats() }
    )
    val prev = providerUsageMap[candidate.provider.providerId]
      ?: ProviderUsageSnapshot(providerId = candidate.provider.providerId)
    providerUsageMap[candidate.provider.providerId] =
      prev.copy(
        requestsFailed = prev.requestsFailed + 1,
        requestsRateLimited = prev.requestsRateLimited + if (statusCode == 429) 1 else 0,
        lastHttpStatus = statusCode ?: prev.lastHttpStatus,
        lastUpdatedMs = System.currentTimeMillis(),
      )
    _usageSnapshots.value = providerUsageMap.toMap()
  }

  /**
   * Returns a priority delta where negative values reward consistently reliable, fast
   * candidates and positive values demote flaky or slow ones. Returns 0 when untested and
   * no remote health hints are synced so initial catalog order stays deterministic.
   */
  @Synchronized
  internal fun trustScoreAdjustment(providerId: String, modelId: String): Int {
    val remoteAdj = remoteTrustByModel[TrustKey(providerId, modelId)] ?: 0
    val stats = modelTrustStats[TrustKey(providerId, modelId)] ?: providerTrustStats[providerId]
    if (stats == null) {
      return remoteAdj / 2
    }
    val total = stats.successCount + stats.failureCount
    if (total == 0) return remoteAdj / 2

    var score = 0
    if (stats.consecutiveFailures > 0) {
      score += (stats.consecutiveFailures * 12).coerceAtMost(40)
    } else if (stats.successCount > 0) {
      score -= (4 + stats.consecutiveSuccesses * 2).coerceAtMost(14)
    }
    if (stats.failureCount > 0) {
      val failureRate = stats.failureCount.toDouble() / total.toDouble()
      score += (failureRate * 20.0).toInt()
    }
    val latency = stats.ewmaLatencyMs
    if (latency in 1L..2_500L) {
      score -= 6
    } else if (latency in 2_501L..6_000L) {
      score -= 2
    } else if (latency > 10_000L) {
      score += 8
    }
    return score + (remoteAdj / 3)
  }

  private fun cooldownDeadline(durationMillis: Long): Long {
    val now = nowMillis()
    val duration = durationMillis.coerceAtLeast(0L)
    return if (now > Long.MAX_VALUE - duration) Long.MAX_VALUE else now + duration
  }

  private fun RoutedCandidate.identity(fingerprint: String) =
    CandidateIdentity(provider.providerId, modelId, keyAlias, fingerprint)

  private fun fingerprint(secret: String): String =
    MessageDigest.getInstance("SHA-256")
      .digest(secret.toByteArray(Charsets.UTF_8))
      .joinToString("") { byte -> "%02x".format(byte) }

  companion object {
    const val RATE_LIMIT_COOLDOWN_MS = 60_000L
    const val UNAVAILABLE_COOLDOWN_MS = 60_000L
    const val SERVER_COOLDOWN_MS = 30_000L
    const val KEYLESS_AUTH_COOLDOWN_MS = UNAVAILABLE_COOLDOWN_MS
  }
}

internal class ProviderHttpException(
  val statusCode: Int,
  val retryAfterMillis: Long?,
  message: String,
) : IOException(message)

internal class ProviderTransportException(message: String, cause: Throwable? = null) :
  IOException(message, cause)

internal class ProviderTimeoutException(message: String, cause: Throwable? = null) :
  IOException(message, cause)
