package com.shellpilot.app.data.llm

import java.io.IOException
import java.security.MessageDigest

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

  private val disabledKeys = mutableMapOf<KeyIdentity, String>()
  private val cooldowns = mutableMapOf<CandidateIdentity, Long>()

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
    cooldowns.remove(candidate.identity(fingerprint(candidate.apiKey)))
    disabledKeys.remove(KeyIdentity(candidate.provider.providerId, candidate.keyAlias))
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
        cooldowns[identity] = cooldownDeadline(RATE_LIMIT_COOLDOWN_MS)
      }
    } else if (statusCode == 429) {
      val cooldown = httpError.retryAfterMillis ?: RATE_LIMIT_COOLDOWN_MS
      cooldowns[identity] = cooldownDeadline(cooldown)
    } else if (statusCode in listOf(402, 404, 405, 408, 422)) {
      cooldowns[identity] = cooldownDeadline(UNAVAILABLE_COOLDOWN_MS)
    } else if (statusCode != null && statusCode in 500..599) {
      cooldowns[identity] = cooldownDeadline(SERVER_COOLDOWN_MS)
    } else if (httpError == null && (error is IOException || error is ProviderTransportException)) {
      cooldowns[identity] = cooldownDeadline(SERVER_COOLDOWN_MS)
    }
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
