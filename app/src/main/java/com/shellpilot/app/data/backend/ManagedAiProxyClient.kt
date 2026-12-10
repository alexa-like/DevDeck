package com.shellpilot.app.data.backend

import com.shellpilot.app.data.llm.ProviderHealthTracker
import com.shellpilot.app.data.llm.ProviderHttpException
import com.shellpilot.app.data.llm.ProviderTimeoutException
import com.shellpilot.app.data.llm.ProviderTransportException
import com.shellpilot.app.data.llm.RoutedCandidate
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class ExecutionEndpointTarget(
  val baseUrl: String,
  val viaManagedProxy: Boolean,
  val extraHeaders: Map<String, String> = emptyMap(),
)

data class ManagedBackendState(
  val effectiveBaseUrl: String = "",
  val capabilities: BackendCapabilities = BackendCapabilities(),
  val catalogVersion: String? = null,
  val syncedKeylessProviderIds: Set<String> = DEFAULT_KEYLESS_PROVIDER_IDS,
  val healthModelsCount: Int = 0,
  val isSyncing: Boolean = false,
  val lastSyncAtMs: Long = 0L,
  val lastHealthSyncAtMs: Long = 0L,
  val lastSyncStatus: String? = null,
  val isReachable: Boolean = false,
  val proxyCooldownUntilMs: Long = 0L,
) {
  companion object {
    val DEFAULT_KEYLESS_PROVIDER_IDS = setOf("pollinations", "kilo-gateway-free", "ai-horde")
  }
}

/**
 * Coordinates ShellPilot's Kotlin runtime with the optional Vercel serverless backend:
 * 1. Keeps `/api/capabilities`, `/api/catalog`, and `/api/health` fresh via single-flight TTL caching
 *    without delaying or blocking chats when the backend is unconfigured or unreachable.
 * 2. Hydrates [KeyVaultRepository] with live keyless endpoints/models and blends crowd health
 *    adjustments into [ProviderHealthTracker] for smarter multi-provider routing.
 * 3. Resolves execution endpoints per candidate: direct on-device execution in `direct_device`
 *    mode (so every user uses their own provider-side limits with $0 developer API keys) or
 *    managed proxy relay with automatic direct fallback when the backend advertises a proxy route.
 * 4. Submits strictly sanitized, burst-guarded anonymous telemetry (`providerId`, `modelId`, `ok`,
 *    `httpStatus`, `latencyMs`) back to `/api/telemetry` — never prompts, user tokens, or BYOK keys.
 */
class ManagedAiProxyClient(
  private val backendClient: ShellPilotBackendClient,
  private val keyVault: KeyVaultRepository,
  private val healthTracker: ProviderHealthTracker,
  private val backendUrlProvider: () -> String,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val nowMs: () -> Long = { System.currentTimeMillis() },
  private val catalogTtlMs: Long = DEFAULT_CATALOG_TTL_MS,
  private val healthTtlMs: Long = DEFAULT_HEALTH_TTL_MS,
  private val preRoutingSyncTimeoutMs: Long = DEFAULT_PRE_ROUTING_SYNC_TIMEOUT_MS,
) {
  private val syncMutex = Mutex()
  private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
  private val telemetryLock = Any()
  private var telemetryWindowStartMs: Long = 0L
  private var telemetryWindowCount: Int = 0

  private val _state = MutableStateFlow(ManagedBackendState())
  val state: StateFlow<ManagedBackendState> = _state.asStateFlow()

  fun resetForUrlChange(rawBaseUrl: String): String {
    val normalized =
      (backendClient.normalizeBackendRootUrl(rawBaseUrl)
        ?: backendClient.normalizeValidBaseUrl(rawBaseUrl)).orEmpty()
    _state.update { current ->
      if (normalized.isBlank()) {
        ManagedBackendState(
          lastSyncStatus = "Cleared custom backend URL; using on-device defaults.",
        )
      } else if (current.effectiveBaseUrl == normalized) {
        current
      } else {
        ManagedBackendState(effectiveBaseUrl = normalized)
      }
    }
    return normalized
  }

  /**
   * Ensures capabilities, live keyless catalog, and crowd health snapshots are reasonably fresh
   * before resolving keyless candidates. Never throws or blocks beyond [timeoutMs]; falls back
   * cleanly to local defaults when unconfigured or offline.
   */
  suspend fun ensureSynced(
    force: Boolean = false,
    silent: Boolean = !force,
    timeoutMs: Long = if (force) MANUAL_SYNC_TIMEOUT_MS else preRoutingSyncTimeoutMs,
  ): Result<BackendSyncResult?> {
    val resolvedUrl =
      (backendClient.normalizeBackendRootUrl(backendUrlProvider())
        ?: backendClient.normalizeValidBaseUrl(backendUrlProvider())).orEmpty()
    if (resolvedUrl.isBlank()) {
      _state.update {
        it.copy(
          effectiveBaseUrl = "",
          isSyncing = false,
          isReachable = false,
          capabilities = BackendCapabilities(),
        )
      }
      return Result.success(null)
    }

    val snapshot = _state.value
    val now = nowMs()
    val urlChanged = snapshot.effectiveBaseUrl != resolvedUrl
    val catalogFresh = !urlChanged && snapshot.lastSyncAtMs > 0L && (now - snapshot.lastSyncAtMs) < catalogTtlMs
    val healthFresh = !urlChanged && snapshot.lastHealthSyncAtMs > 0L && (now - snapshot.lastHealthSyncAtMs) < healthTtlMs

    if (!force && catalogFresh && (!snapshot.capabilities.supportsSharedTelemetry || healthFresh)) {
      return Result.success(null)
    }

    return syncMutex.withLock {
      val current = _state.value
      val lockedNow = nowMs()
      val lockedUrlChanged = current.effectiveBaseUrl != resolvedUrl
      val lockedCatalogFresh =
        !lockedUrlChanged && current.lastSyncAtMs > 0L && (lockedNow - current.lastSyncAtMs) < catalogTtlMs
      val lockedHealthFresh =
        !lockedUrlChanged &&
          current.lastHealthSyncAtMs > 0L &&
          (lockedNow - current.lastHealthSyncAtMs) < healthTtlMs

      if (!force && lockedCatalogFresh && (!current.capabilities.supportsSharedTelemetry || lockedHealthFresh)) {
        return@withLock Result.success(null)
      }

      val healthOnlyRefresh =
        !force && lockedCatalogFresh && current.capabilities.supportsSharedTelemetry && !lockedHealthFresh

      _state.update {
        it.copy(
          effectiveBaseUrl = resolvedUrl,
          isSyncing = true,
          lastSyncStatus = if (silent) it.lastSyncStatus else "Syncing catalog & telemetry...",
        )
      }

      if (healthOnlyRefresh) {
        val healthRes =
          withTimeoutOrNull(timeoutMs) { backendClient.fetchHealth(resolvedUrl) }
            ?: Result.failure(ProviderTimeoutException("Shared health sync timed out"))
        return@withLock healthRes
          .onSuccess { models ->
            healthTracker.applyRemoteHealthSnapshots(models)
            _state.update {
              it.copy(
                isSyncing = false,
                isReachable = true,
                healthModelsCount = models.size,
                lastHealthSyncAtMs = nowMs(),
              )
            }
          }
          .onFailure { err ->
            if (err is CancellationException) throw err
            _state.update { it.copy(isSyncing = false) }
          }
          .map { null }
      }

      val syncRes =
        withTimeoutOrNull(timeoutMs) { backendClient.syncAll(resolvedUrl) }
          ?: Result.failure(ProviderTimeoutException("Backend sync timed out after ${timeoutMs}ms"))

      syncRes
        .onSuccess { res ->
          if (res.keylessProviders.isNotEmpty()) {
            keyVault.applyKeylessCatalogOverrides(res.keylessProviders)
          }
          if (res.healthModels.isNotEmpty()) {
            healthTracker.applyRemoteHealthSnapshots(res.healthModels)
          }
          val syncedIds =
            (ManagedBackendState.DEFAULT_KEYLESS_PROVIDER_IDS + res.keylessProviders.map { it.id }).toSet()
          val versionLabel = res.capabilities.backendVersion?.let { " · v$it" }.orEmpty()
          val featuresCount = res.capabilities.features.size
          val featLabel = if (featuresCount > 0) " · $featuresCount feature(s)" else ""
          val summary =
            "Synced ${res.keylessProviders.size} keyless provider(s), ${res.healthModels.size} health metric(s)$versionLabel$featLabel" +
              when {
                res.capabilities.supportsManagedProxy -> " · Managed proxy + failover"
                res.capabilities.oauthEnabled -> " · Vercel OAuth ready"
                else -> " · Direct keyless mode"
              }
          val completedAt = nowMs()
          _state.update {
            it.copy(
              effectiveBaseUrl = res.baseUrl,
              capabilities = res.capabilities,
              catalogVersion = res.catalogVersion,
              syncedKeylessProviderIds = syncedIds,
              healthModelsCount = res.healthModels.size,
              isSyncing = false,
              lastSyncAtMs = completedAt,
              lastHealthSyncAtMs = completedAt,
              lastSyncStatus = summary,
              isReachable = true,
            )
          }
        }
        .onFailure { err ->
          if (err is CancellationException) throw err
          _state.update {
            it.copy(
              isSyncing = false,
              isReachable = false,
              lastSyncStatus =
                if (silent) it.lastSyncStatus
                else "Backend sync failed: ${err.message ?: "Network error"}",
            )
          }
        }
        .map { it }
    }
  }

  /**
   * Pings the backend `/api/health` endpoint directly (bypassing TTL cache) and measures
   * live HTTP status and round-trip latency for the Settings diagnostics UI.
   */
  suspend fun pingHealth(rawBaseUrl: String): Result<BackendHealthPingResult> {
    val result = backendClient.pingHealth(rawBaseUrl)
    result.onSuccess { ping ->
      val activeUrl = backendUrlProvider()
      val normalizedActive =
        _state.value.effectiveBaseUrl.ifBlank {
          (backendClient.normalizeBackendRootUrl(activeUrl)
            ?: backendClient.normalizeValidBaseUrl(activeUrl)).orEmpty()
        }
      if (normalizedActive.isBlank() || normalizedActive == ping.baseUrl) {
        _state.update {
          it.copy(
            isReachable = ping.ok,
            healthModelsCount = if (ping.ok) ping.trackedModels else it.healthModelsCount,
          )
        }
      }
    }
    return result
  }

  /**
   * Resolves ordered execution endpoints for [candidate].
   * - User BYOK keys ALWAYS go direct to the provider and NEVER pass through the backend.
   * - In `direct_device` mode (default), keyless routes execute directly from the device so each
   *   user consumes only their own provider-end limit.
   * - If the configured backend explicitly advertises a managed proxy route (`managed_proxy` /
   *   `proxy_first`), OpenAI-compatible keyless requests attempt the managed proxy first and retain
   *   direct-device execution as an immediate transparent fallback target.
   */
  internal fun resolveExecutionTargets(candidate: RoutedCandidate): List<ExecutionEndpointTarget> {
    val directTarget =
      ExecutionEndpointTarget(
        baseUrl = candidate.baseUrl,
        viaManagedProxy = false,
      )
    if (candidate.provider.requiresApiKey || candidate.apiKey.isNotBlank()) {
      return listOf(directTarget)
    }

    val current = _state.value
    val backendBase =
      current.effectiveBaseUrl.ifBlank {
        backendClient.normalizeValidBaseUrl(backendUrlProvider()).orEmpty()
      }
    if (backendBase.isBlank() || !current.capabilities.supportsManagedProxy) {
      return listOf(directTarget)
    }
    if (candidate.provider.protocol != LlmProviderType.OPENAI_COMPATIBLE ||
      candidate.provider.providerId == "ai-horde"
    ) {
      return listOf(directTarget)
    }
    if (nowMs() < current.proxyCooldownUntilMs) {
      return listOf(directTarget)
    }

    val proxyPath =
      current.capabilities.managedProxyPath
        ?.trim()
        ?.takeIf { it.startsWith("/") }
        ?: ShellPilotBackendClient.DEFAULT_MANAGED_PROXY_PATH
    val proxyBaseUrl =
      backendClient.normalizeValidBaseUrl("$backendBase$proxyPath") ?: return listOf(directTarget)

    val proxyTarget =
      ExecutionEndpointTarget(
        baseUrl = proxyBaseUrl,
        viaManagedProxy = true,
        extraHeaders =
          mapOf(
            "X-ShellPilot-Provider" to candidate.provider.providerId,
            "X-ShellPilot-Keyless-Mode" to current.capabilities.keylessRoutingMode,
            "X-ShellPilot-Client-Instance" to keyVault.clientInstanceId,
          ),
      )
    return listOf(proxyTarget, directTarget)
  }

  internal fun shouldTrackCandidateTelemetry(candidate: RoutedCandidate): Boolean {
    if (candidate.provider.protocol == LlmProviderType.CLI_BACKED) return false
    if (candidate.provider.requiresApiKey || candidate.apiKey.isNotBlank()) return false
    return !candidate.provider.requiresApiKey ||
      candidate.provider.providerId in _state.value.syncedKeylessProviderIds
  }

  internal fun reportAttemptOutcome(
    candidate: RoutedCandidate,
    viaManagedProxy: Boolean,
    ok: Boolean,
    httpStatus: Int?,
    latencyMs: Long,
    error: Throwable? = null,
  ) {
    if (viaManagedProxy && !ok) {
      val shouldTripProxy =
        httpStatus in setOf(404, 405, 500, 501, 502, 503, 504) ||
          error is ProviderTransportException ||
          error is ProviderTimeoutException ||
          error is IOException
      if (shouldTripProxy) {
        _state.update { it.copy(proxyCooldownUntilMs = nowMs() + PROXY_COOLDOWN_MS) }
      }
    } else if (viaManagedProxy && ok) {
      if (_state.value.proxyCooldownUntilMs != 0L) {
        _state.update { it.copy(proxyCooldownUntilMs = 0L) }
      }
    }

    if (!shouldTrackCandidateTelemetry(candidate)) return

    val current = _state.value
    val backendBase =
      current.effectiveBaseUrl.ifBlank {
        backendClient.normalizeValidBaseUrl(backendUrlProvider()).orEmpty()
      }
    if (backendBase.isBlank() || !current.capabilities.supportsSharedTelemetry) return
    if (!allowTelemetryDispatch()) return

    val resolvedStatus =
      httpStatus ?: (error as? ProviderHttpException)?.statusCode
    scope.launch {
      backendClient.submitAnonymousTelemetry(
        rawBaseUrl = backendBase,
        providerId = candidate.provider.providerId,
        modelId = candidate.modelId,
        ok = ok,
        httpStatus = resolvedStatus,
        latencyMs = latencyMs,
      )
    }
  }

  private fun allowTelemetryDispatch(): Boolean =
    synchronized(telemetryLock) {
      val now = nowMs()
      if (telemetryWindowStartMs == 0L || (now - telemetryWindowStartMs) >= TELEMETRY_WINDOW_MS) {
        telemetryWindowStartMs = now
        telemetryWindowCount = 1
        true
      } else if (telemetryWindowCount >= MAX_TELEMETRY_EVENTS_PER_WINDOW) {
        false
      } else {
        telemetryWindowCount += 1
        true
      }
    }

  fun close() {
    scope.cancel()
  }

  companion object {
    val DEFAULT_CATALOG_TTL_MS = TimeUnit.MINUTES.toMillis(5)
    val DEFAULT_HEALTH_TTL_MS = TimeUnit.SECONDS.toMillis(60)
    const val DEFAULT_PRE_ROUTING_SYNC_TIMEOUT_MS = 1_500L
    const val MANUAL_SYNC_TIMEOUT_MS = 10_000L
    const val PROXY_COOLDOWN_MS = 60_000L
    private const val TELEMETRY_WINDOW_MS = 60_000L
    private const val MAX_TELEMETRY_EVENTS_PER_WINDOW = 45
  }
}
