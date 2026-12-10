package com.shellpilot.app.data.backend

import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelCategoryClassifier
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProviderCatalogEntry
import com.shellpilot.app.domain.model.ProviderModelInfo
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class BackendCapabilities(
  val oauthEnabled: Boolean = false,
  val vercelConnectModes: List<String> = listOf("token"),
  val keylessRoutingMode: String = "direct_device",
  val requiresDeveloperAiKeys: Boolean = false,
  val supportsSharedTelemetry: Boolean = false,
  val managedProxyPath: String? = null,
  val backendVersion: String? = null,
  val features: List<String> = emptyList(),
) {
  val supportsManagedProxy: Boolean
    get() =
      !managedProxyPath.isNullOrBlank() ||
        keylessRoutingMode in setOf("managed_proxy", "proxy_first")
}

data class RemoteModelHealth(
  val providerId: String,
  val modelId: String,
  val successCount: Int,
  val failureCount: Int,
  val rateLimitCount: Int,
  val successRate: Double,
  val medianLatencyMs: Long,
  val trustAdjustment: Int,
  val lastHttpStatus: Int?,
)

data class BackendSyncResult(
  val baseUrl: String,
  val capabilities: BackendCapabilities,
  val catalogVersion: String?,
  val keylessProviders: List<ProviderCatalogEntry>,
  val healthModels: List<RemoteModelHealth>,
  val syncedAtMs: Long = System.currentTimeMillis(),
)

data class BackendHealthPingResult(
  val baseUrl: String,
  val ok: Boolean,
  val httpStatus: Int? = null,
  val latencyMs: Long = 0L,
  val trackedModels: Int = 0,
  val statusLabel: String,
)

/**
 * Connects to ShellPilot's optional Vercel serverless backend for:
 * - capabilities discovery (OAuth availability, keyless routing mode, optional managed proxy path)
 * - live keyless provider catalog & endpoint updates
 * - anonymized shared health telemetry across keyless models
 *
 * Never sends prompts, user tokens, API keys, or user identifiers.
 */
class ShellPilotBackendClient(
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(10, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

  fun normalizeBackendRootUrl(rawUrl: String): String? {
    var trimmed = rawUrl.trim().trim('"', '\'').trimEnd('/')
    if (trimmed.isEmpty()) return null
    if (!trimmed.startsWith("http://", ignoreCase = true) &&
        !trimmed.startsWith("https://", ignoreCase = true)
    ) {
      trimmed = "https://$trimmed"
    }
    val parsed = trimmed.toHttpUrlOrNull() ?: return null
    val isHttps = parsed.scheme.equals("https", ignoreCase = true)
    val hostLower = parsed.host.lowercase(Locale.US)
    val isLocalLoopback =
      parsed.scheme.equals("http", ignoreCase = true) &&
        hostLower in setOf("localhost", "127.0.0.1")
    if (!isHttps && !isLocalLoopback) return null

    var cleanUrl = trimmed
    for (suffix in listOf("/api/health", "/api/capabilities", "/api/catalog", "/api/telemetry", "/api")) {
      if (cleanUrl.endsWith(suffix, ignoreCase = true)) {
        cleanUrl = cleanUrl.substring(0, cleanUrl.length - suffix.length).trimEnd('/')
      }
    }
    return cleanUrl.ifEmpty { null }
  }

  fun normalizeValidBaseUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim().trim('"', '\'').trimEnd('/')
    if (trimmed.isEmpty()) return null
    val parsed =
      trimmed.toHttpUrlOrNull()
        ?: if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
          ("https://$trimmed").toHttpUrlOrNull()
        } else {
          null
        }
        ?: return null
    val isHttps = parsed.scheme.equals("https", ignoreCase = true)
    val isLocalLoopback =
      parsed.scheme.equals("http", ignoreCase = true) &&
        parsed.host.lowercase(Locale.US) in setOf("localhost", "127.0.0.1")
    if (!isHttps && !isLocalLoopback) return null
    return if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
      trimmed
    } else {
      "https://$trimmed"
    }
  }

  suspend fun fetchCapabilities(rawBaseUrl: String): Result<BackendCapabilities> =
    withContext(ioDispatcher) {
      runCatching {
        val baseUrl =
          normalizeBackendRootUrl(rawBaseUrl)
            ?: normalizeValidBaseUrl(rawBaseUrl)
            ?: throw IllegalArgumentException("Backend URL must use HTTPS.")
        getJson("$baseUrl/api/capabilities").let { json ->
          val modes = json.optJSONArray("vercelConnectModes")
          val modeList =
            buildList {
              if (modes != null) {
                for (i in 0 until modes.length()) {
                  modes.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
              }
            }.ifEmpty { listOf("token") }
          val routingMode = json.optString("keylessRoutingMode", "direct_device").trim()
            .ifEmpty { "direct_device" }
          val rawProxyPath =
            json.optString("managedProxyPath")
              .ifBlank { json.optString("proxyEndpoint") }
              .trim()
          val normalizedProxyPath =
            rawProxyPath.takeIf { it.startsWith("/") }
              ?: if (routingMode in setOf("managed_proxy", "proxy_first")) {
                DEFAULT_MANAGED_PROXY_PATH
              } else {
                null
              }
          val featArr = json.optJSONArray("features")
          val featuresList =
            buildList {
              if (featArr != null) {
                for (i in 0 until featArr.length()) {
                  featArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
              }
            }
          val version = json.optString("backendVersion").takeIf { it.isNotBlank() }
          BackendCapabilities(
            oauthEnabled = json.optBoolean("oauthEnabled", false),
            vercelConnectModes = modeList,
            keylessRoutingMode = routingMode,
            requiresDeveloperAiKeys = json.optBoolean("requiresDeveloperAiKeys", false),
            supportsSharedTelemetry = json.optBoolean("supportsSharedTelemetry", false),
            managedProxyPath = normalizedProxyPath,
            backendVersion = version,
            features = featuresList,
          )
        }
      }
    }

  suspend fun fetchCatalog(rawBaseUrl: String): Result<Pair<String?, List<ProviderCatalogEntry>>> =
    withContext(ioDispatcher) {
      runCatching {
        val baseUrl =
          normalizeBackendRootUrl(rawBaseUrl)
            ?: normalizeValidBaseUrl(rawBaseUrl)
            ?: throw IllegalArgumentException("Backend URL must use HTTPS.")
        val json = getJson("$baseUrl/api/catalog")
        val version = json.optString("version").takeIf { it.isNotBlank() }
        val providersArr = json.optJSONArray("providers") ?: JSONArray()
        val entries =
          buildList {
            for (i in 0 until providersArr.length()) {
              val obj = providersArr.optJSONObject(i) ?: continue
              parseCatalogEntry(obj)?.let(::add)
            }
          }
        version to entries
      }
    }

  suspend fun fetchHealth(rawBaseUrl: String): Result<List<RemoteModelHealth>> =
    withContext(ioDispatcher) {
      runCatching {
        val baseUrl =
          normalizeBackendRootUrl(rawBaseUrl)
            ?: normalizeValidBaseUrl(rawBaseUrl)
            ?: throw IllegalArgumentException("Backend URL must use HTTPS.")
        val json = getJson("$baseUrl/api/health")
        val modelsArr = json.optJSONArray("models") ?: JSONArray()
        buildList {
          for (i in 0 until modelsArr.length()) {
            val obj = modelsArr.optJSONObject(i) ?: continue
            val providerId = obj.optString("providerId").trim()
            val modelId = obj.optString("modelId").trim()
            if (providerId.isEmpty() || modelId.isEmpty()) continue
            add(
              RemoteModelHealth(
                providerId = providerId,
                modelId = modelId,
                successCount = obj.optInt("successCount", 0),
                failureCount = obj.optInt("failureCount", 0),
                rateLimitCount = obj.optInt("rateLimitCount", 0),
                successRate = obj.optDouble("successRate", 1.0),
                medianLatencyMs = obj.optLong("medianLatencyMs", 0L),
                trustAdjustment = obj.optInt("trustAdjustment", 0),
                lastHttpStatus =
                  if (obj.has("lastHttpStatus") && !obj.isNull("lastHttpStatus")) {
                    obj.optInt("lastHttpStatus")
                  } else {
                    null
                  },
              )
            )
          }
        }
      }
    }

  suspend fun syncAll(rawBaseUrl: String): Result<BackendSyncResult> =
    withContext(ioDispatcher) {
      runCatching {
        val baseUrl =
          normalizeBackendRootUrl(rawBaseUrl)
            ?: normalizeValidBaseUrl(rawBaseUrl)
            ?: throw IllegalArgumentException("Enter a valid HTTPS Vercel backend URL.")
        val capabilities = fetchCapabilities(baseUrl).getOrThrow()
        val (catalogVersion, catalogProviders) =
          fetchCatalog(baseUrl).getOrElse { null to emptyList() }
        val healthModels = fetchHealth(baseUrl).getOrElse { emptyList() }
        BackendSyncResult(
          baseUrl = baseUrl,
          capabilities = capabilities,
          catalogVersion = catalogVersion,
          keylessProviders = catalogProviders,
          healthModels = healthModels,
        )
      }
    }

  suspend fun pingHealth(rawBaseUrl: String): Result<BackendHealthPingResult> =
    withContext(ioDispatcher) {
      val baseUrl =
        normalizeBackendRootUrl(rawBaseUrl)
          ?: normalizeValidBaseUrl(rawBaseUrl)
          ?: return@withContext Result.failure(
            IllegalArgumentException("Enter a valid HTTPS Vercel backend URL.")
          )
      val req =
        Request.Builder()
          .url("$baseUrl/api/health")
          .header("Accept", "application/json")
          .header("Cache-Control", "no-cache")
          .header("Pragma", "no-cache")
          .get()
          .build()
      val startedNs = System.nanoTime()
      try {
        okHttpClient.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          val latencyMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
          val json =
            body.trim().takeIf { it.startsWith("{") }?.let { raw ->
              runCatching { JSONObject(raw) }.getOrNull()
            }
          val jsonOk = if (json != null && json.has("ok")) json.optBoolean("ok", true) else true
          val trackedModels =
            json?.let {
              if (it.has("modelCount")) it.optInt("modelCount", 0)
              else it.optJSONArray("models")?.length() ?: 0
            } ?: 0
          val isOk = resp.isSuccessful && jsonOk
          val httpReason = resp.message.trim().takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
          val statusLabel =
            when {
              isOk -> "Online · HTTP ${resp.code}"
              resp.isSuccessful -> "Degraded · HTTP ${resp.code}"
              else -> "Error · HTTP ${resp.code}$httpReason"
            }
          Result.success(
            BackendHealthPingResult(
              baseUrl = baseUrl,
              ok = isOk,
              httpStatus = resp.code,
              latencyMs = latencyMs,
              trackedModels = trackedModels.coerceAtLeast(0),
              statusLabel = statusLabel,
            )
          )
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val latencyMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        Result.success(
          BackendHealthPingResult(
            baseUrl = baseUrl,
            ok = false,
            httpStatus = null,
            latencyMs = latencyMs,
            trackedModels = 0,
            statusLabel = "Unreachable · ${e.message ?: "Network error"}",
          )
        )
      }
    }

  suspend fun submitAnonymousTelemetry(
    rawBaseUrl: String,
    providerId: String,
    modelId: String,
    ok: Boolean,
    httpStatus: Int?,
    latencyMs: Long,
  ): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val baseUrl =
          normalizeBackendRootUrl(rawBaseUrl)
            ?: normalizeValidBaseUrl(rawBaseUrl)
            ?: return@runCatching
        val cleanProvider = providerId.trim()
        val cleanModel = modelId.trim()
        require(cleanProvider.isNotEmpty() && cleanModel.isNotEmpty())
        val payload =
          JSONObject().apply {
            put("providerId", cleanProvider)
            put("modelId", cleanModel)
            put("ok", ok)
            if (httpStatus != null && httpStatus in 100..599) {
              put("httpStatus", httpStatus)
            }
            put("latencyMs", latencyMs.coerceIn(0L, 120_000L))
          }
        val request =
          Request.Builder()
            .url("$baseUrl/api/telemetry")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()
        okHttpClient.newCall(request).execute().use { resp ->
          if (!resp.isSuccessful) {
            throw IllegalStateException("Telemetry HTTP ${resp.code}")
          }
        }
      }
    }

  private fun getJson(url: String): JSONObject {
    val req =
      Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .get()
        .build()
    okHttpClient.newCall(req).execute().use { resp ->
      val body = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw IllegalStateException("Backend HTTP ${resp.code}: ${resp.message}")
      }
      return JSONObject(body)
    }
  }

  private fun parseCatalogEntry(obj: JSONObject): ProviderCatalogEntry? {
    val id = obj.optString("id").trim()
    val slug = obj.optString("slug").trim().ifEmpty { id }
    val displayName = obj.optString("displayName").trim().ifEmpty { id }
    val baseUrl = obj.optString("baseUrl").trim()
    val defaultModel = obj.optString("defaultModel").trim()
    val requiresApiKey = obj.optBoolean("requiresApiKey", false)
    if (id.isEmpty() || baseUrl.isEmpty() || defaultModel.isEmpty()) return null
    val protocolName = obj.optString("protocol", LlmProviderType.OPENAI_COMPATIBLE.name)
    val protocol =
      LlmProviderType.entries.firstOrNull { it.name.equals(protocolName, ignoreCase = true) }
        ?: LlmProviderType.OPENAI_COMPATIBLE
    val modelsArr = obj.optJSONArray("models") ?: JSONArray()
    val parsedModels =
      buildList {
        for (i in 0 until modelsArr.length()) {
          val m = modelsArr.optJSONObject(i) ?: continue
          val modelId = m.optString("id").trim()
          if (modelId.isEmpty()) continue
          val tierName = m.optString("tier", ModelTier.FREE.name)
          val tier =
            ModelTier.entries.firstOrNull { it.name.equals(tierName, ignoreCase = true) }
              ?: ModelTier.FREE
          val modelDisplayName = m.optString("displayName", modelId).trim().ifEmpty { modelId }
          val supportsTools =
            if (m.has("supportsToolCalling")) m.optBoolean("supportsToolCalling") else null
          val supportsVision =
            if (m.has("supportsVision")) m.optBoolean("supportsVision") else null
          add(
            ProviderModelInfo(
              id = modelId,
              displayName = modelDisplayName,
              tier = tier,
              pricingLabel = m.optString("pricingLabel").takeIf { it.isNotBlank() } ?: "Free",
              contextWindowTokens = m.optInt("contextWindowTokens", 0).takeIf { it > 0 },
              supportsToolCalling = supportsTools,
              supportsVision = supportsVision,
              categories =
                ModelCategoryClassifier.classify(
                  modelId = modelId,
                  displayName = modelDisplayName,
                  tier = tier,
                  supportsToolCalling = supportsTools,
                  supportsVision = supportsVision,
                ),
            )
          )
        }
      }
    val sanitizedId = id.lowercase(Locale.US).replace(Regex("[^a-z0-9_]"), "_")
    val keystoreAlias =
      when (id) {
        "pollinations" -> "byok_pollinations_keyless"
        "kilo-gateway-free" -> "byok_kilo_gateway_keyless"
        "ai-horde" -> "byok_ai_horde_keyless"
        else -> if (!requiresApiKey) "byok_${sanitizedId}_keyless" else "byok_$sanitizedId"
      }
    return ProviderCatalogEntry(
      id = id,
      slug = slug,
      displayName = displayName,
      protocol = protocol,
      defaultBaseUrl = baseUrl,
      defaultModel = defaultModel,
      keystoreAlias = keystoreAlias,
      requiresApiKey = requiresApiKey,
      apiKeyPortalUrl = obj.optString("apiKeyPortalUrl").takeIf { it.isNotBlank() },
      defaultModels = parsedModels,
    )
  }

  companion object {
    const val DEFAULT_MANAGED_PROXY_PATH = "/api/ai/chat/completions"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
