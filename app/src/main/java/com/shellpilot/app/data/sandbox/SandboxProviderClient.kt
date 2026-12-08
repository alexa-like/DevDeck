package com.shellpilot.app.data.sandbox

import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.SandboxAdapterKind
import com.shellpilot.app.domain.model.SandboxAuthScheme
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SandboxUsageSnapshot
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * REST adapter & connection validator for pre-configured cloud sandboxes (E2B, Daytona, Modal,
 * CodeSandbox, Gitpod, Fly.io Machines, Runloop, GitHub Codespaces, Northflank, Docker/Local)
 * and user-defined custom sandbox endpoints.
 */
class SandboxProviderClient(
  private val keyVault: KeyVaultRepository,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val baseUrlOverride: String? = null,
) {

  suspend fun testSandboxConnection(
    provider: SavedSandboxProviderConfig,
    primaryKeyInput: String = "",
    secondaryKeyInput: String = "",
    customBaseUrlOverride: String? = null,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        if (provider.isLocalFallback) {
          return@runCatching "Ubuntu / PRoot selected. Install or repair Ubuntu from Runtime before running commands; no cloud key is required."
        }

        val resolvedBaseUrl =
          (baseUrlOverride ?: customBaseUrlOverride ?: provider.baseUrl).trim().trimEnd('/')
        require(resolvedBaseUrl.isNotEmpty() && SecureKeyVault.isValidSandboxEndpointUrl(resolvedBaseUrl)) {
          "Sandbox Base Endpoint URL must use HTTPS or WSS (or http://localhost for local dev)."
        }

        val primaryKey =
          primaryKeyInput.trim().ifEmpty {
            keyVault.readSecret(provider.keystoreAlias).orEmpty().trim()
          }
        require(primaryKey.isNotEmpty()) {
          "Enter a valid ${provider.primaryKeyLabel} first."
        }

        val secondaryKey =
          if (provider.requiresSecondarySecret) {
            val sec =
              secondaryKeyInput.trim().ifEmpty {
                provider.secondaryKeystoreAlias?.let { keyVault.readSecret(it) }.orEmpty().trim()
              }
            require(sec.isNotEmpty()) {
              "Enter a valid ${provider.secondaryKeyLabel ?: "secondary token"}."
            }
            sec
          } else {
            ""
          }

        if (resolvedBaseUrl.startsWith("wss://") || resolvedBaseUrl.startsWith("ws://")) {
          // WSS-based custom sandbox validates URL + credentials cleanly before connecting socket.
          return@runCatching "Validated WSS endpoint config for ${provider.displayName} ($resolvedBaseUrl)."
        }

        val pathsToProbe =
          if (provider.isCustom) {
            listOf(provider.testEndpointPath, "/sandboxes", "")
          } else {
            listOf(provider.testEndpointPath)
          }

        var lastCode = 0
        var lastSnippet = ""
        for ((index, path) in pathsToProbe.withIndex()) {
          val normalizedPath =
            when {
              path.isBlank() -> ""
              path.startsWith("/") -> path
              else -> "/$path"
            }
          val request =
            buildAuthorizedRequest(
              url = "$resolvedBaseUrl$normalizedPath",
              provider = provider,
              primaryKey = primaryKey,
              secondaryKey = secondaryKey,
            ).get().build()

          okHttpClient.newCall(request).execute().use { response ->
            lastCode = response.code
            val bodyText = response.body?.string().orEmpty()
            if (response.isSuccessful) {
              return@runCatching "Connected to ${provider.displayName} · HTTP ${response.code}"
            }
            // Auth rejections fail immediately without fallback probing.
            if (response.code == 401 || response.code == 403) {
              val detail = extractErrorMessage(bodyText).ifBlank { "Invalid or unauthorized API credentials." }
              throw IllegalStateException("HTTP ${response.code} (${provider.displayName}): $detail")
            }
            lastSnippet = extractErrorMessage(bodyText)
            val shouldTryFallbackPath =
              provider.isCustom && response.code == 404 && index < pathsToProbe.lastIndex
            if (!shouldTryFallbackPath) {
              throw IllegalStateException(
                "HTTP ${response.code} (${provider.displayName}): ${lastSnippet.ifBlank { response.message }}"
              )
            }
          }
        }

        throw IllegalStateException(
          "HTTP $lastCode (${provider.displayName}): ${lastSnippet.ifBlank { "Endpoint check failed" }}"
        )
      }
    }

  suspend fun fetchUsageAndLimits(
    provider: SavedSandboxProviderConfig,
    activeSessionCommands: Int,
    sessionDurationMs: Long,
  ): Result<SandboxUsageSnapshot> =
    withContext(ioDispatcher) {
      runCatching {
        if (provider.isLocalFallback) {
          return@runCatching SandboxUsageSnapshot(
            providerId = provider.providerId,
            providerName = provider.displayName,
            isSupportedByApi = false,
            remainingCreditsLabel = "Local execution (no cloud credits used)",
            rateLimitLabel = "Unlimited local session",
            activeSessionCommands = activeSessionCommands,
            sessionDurationMs = sessionDurationMs,
            lastCheckedStatus = "Local / Docker fallback telemetry active",
          )
        }

        val resolvedBaseUrl = (baseUrlOverride ?: provider.baseUrl).trim().trimEnd('/')
        val primaryKey = keyVault.readSecret(provider.keystoreAlias).orEmpty().trim()
        if (primaryKey.isEmpty() ||
          !SecureKeyVault.isValidEndpointUrl(resolvedBaseUrl)
        ) {
          return@runCatching SandboxUsageSnapshot(
            providerId = provider.providerId,
            providerName = provider.displayName,
            isSupportedByApi = false,
            activeSessionCommands = activeSessionCommands,
            sessionDurationMs = sessionDurationMs,
            lastCheckedStatus = "Configure credentials to query provider usage & limits",
          )
        }

        val secondaryKey =
          if (provider.requiresSecondarySecret) {
            provider.secondaryKeystoreAlias?.let { keyVault.readSecret(it) }.orEmpty().trim()
          } else {
            ""
          }

        val probePath =
          when (provider.adapterKind) {
            SandboxAdapterKind.E2B -> "/sandboxes"
            SandboxAdapterKind.DAYTONA -> "/sandbox"
            SandboxAdapterKind.MODAL -> "/v1/apps"
            SandboxAdapterKind.CODESANDBOX -> "/v1/vm/sandboxes"
            SandboxAdapterKind.GITPOD -> "/v1/environments"
            SandboxAdapterKind.FLY_MACHINES -> "/v1/apps"
            SandboxAdapterKind.RUNLOOP -> "/v1/devboxes"
            SandboxAdapterKind.CODESPACES -> "/user/codespaces"
            SandboxAdapterKind.NORTHFLANK -> "/v1/projects"
            SandboxAdapterKind.CUSTOM_REST,
            SandboxAdapterKind.DOCKER_LOCAL -> provider.testEndpointPath
          }

        val request =
          buildAuthorizedRequest(
            url = "$resolvedBaseUrl$probePath",
            provider = provider,
            primaryKey = primaryKey,
            secondaryKey = secondaryKey,
          ).get().build()

        okHttpClient.newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            val errMsg = extractErrorMessage(bodyText).ifBlank { response.message }
            throw IllegalStateException("HTTP ${response.code} (${provider.displayName}): $errMsg")
          }

          val remaining =
            response.header("X-RateLimit-Remaining")
              ?: response.header("RateLimit-Remaining")
              ?: response.header("X-Ratelimit-Remaining")
          val limit =
            response.header("X-RateLimit-Limit")
              ?: response.header("RateLimit-Limit")
              ?: response.header("X-Ratelimit-Limit")
          val rateLimitLabel =
            when {
              remaining != null && limit != null -> "$remaining / $limit remaining"
              remaining != null -> "$remaining remaining"
              limit != null -> "Limit: $limit"
              else -> null
            }

          val creditsHeader =
            response.header("X-Credits-Remaining")
              ?: response.header("X-Balance-Remaining")
          val jsonObj = runCatching { JSONObject(bodyText) }.getOrNull()
          val jsonArray = if (jsonObj == null) runCatching { JSONArray(bodyText) }.getOrNull() else null

          val creditsJson =
            jsonObj?.let { obj ->
              listOf("remaining_credits", "credits_remaining", "credits", "balance")
                .firstNotNullOfOrNull { key ->
                  if (obj.has(key) && !obj.isNull(key)) obj.opt(key)?.toString() else null
                }
            }
          val creditsLabel = creditsHeader ?: creditsJson

          val activeCount =
            when {
              jsonArray != null -> jsonArray.length()
              jsonObj?.has("sandboxes") == true -> jsonObj.optJSONArray("sandboxes")?.length()
              jsonObj?.has("items") == true -> jsonObj.optJSONArray("items")?.length()
              jsonObj?.has("codespaces") == true -> jsonObj.optJSONArray("codespaces")?.length()
              jsonObj?.has("devboxes") == true -> jsonObj.optJSONArray("devboxes")?.length()
              jsonObj?.has("total_count") == true -> jsonObj.optInt("total_count")
              else -> null
            }

          val apiSupported = rateLimitLabel != null || creditsLabel != null || activeCount != null
          SandboxUsageSnapshot(
            providerId = provider.providerId,
            providerName = provider.displayName,
            isSupportedByApi = apiSupported,
            remainingCreditsLabel = creditsLabel,
            rateLimitLabel = rateLimitLabel,
            activeSandboxesCount = activeCount,
            activeSessionCommands = activeSessionCommands,
            sessionDurationMs = sessionDurationMs,
            lastCheckedStatus =
              if (apiSupported) {
                "Synced from ${provider.displayName} API (HTTP ${response.code})"
              } else {
                "Connected (HTTP ${response.code}) · billing/limits headers not exposed by endpoint"
              },
          )
        }
      }
    }

  suspend fun executeCloudCommand(
    provider: SavedSandboxProviderConfig,
    projectId: String,
    command: String,
    workingDir: String,
  ): Result<CommandExecutionResult> =
    withContext(ioDispatcher) {
      runCatching {
        val resolvedBaseUrl = (baseUrlOverride ?: provider.baseUrl).trim().trimEnd('/')
        require(SecureKeyVault.isValidEndpointUrl(resolvedBaseUrl)) {
          "${provider.displayName} requires an HTTPS REST endpoint."
        }
        val primaryKey = keyVault.readSecret(provider.keystoreAlias).orEmpty().trim()
        require(primaryKey.isNotEmpty()) {
          "Missing ${provider.primaryKeyLabel} for ${provider.displayName}."
        }
        val secondaryKey =
          if (provider.requiresSecondarySecret) {
            provider.secondaryKeystoreAlias?.let { keyVault.readSecret(it) }.orEmpty().trim()
          } else {
            ""
          }
        if (provider.requiresSecondarySecret) {
          require(secondaryKey.isNotEmpty()) {
            "Missing ${provider.secondaryKeyLabel ?: "secondary secret"} for ${provider.displayName}."
          }
        }

        val execPath =
          when (provider.adapterKind) {
            SandboxAdapterKind.E2B -> "/sandboxes/exec"
            SandboxAdapterKind.DAYTONA -> "/sandbox/exec"
            SandboxAdapterKind.MODAL -> "/v1/apps/exec"
            SandboxAdapterKind.CODESANDBOX -> "/v1/vm/exec"
            SandboxAdapterKind.GITPOD -> "/v1/environments/exec"
            SandboxAdapterKind.FLY_MACHINES -> "/v1/apps/exec"
            SandboxAdapterKind.RUNLOOP -> "/v1/devboxes/exec"
            SandboxAdapterKind.CODESPACES -> "/user/codespaces/exec"
            SandboxAdapterKind.NORTHFLANK -> "/v1/projects/exec"
            SandboxAdapterKind.CUSTOM_REST -> "/exec"
            SandboxAdapterKind.DOCKER_LOCAL -> "/exec"
          }

        val payloadJson =
          JSONObject().apply {
            put("project_id", projectId)
            put("command", command)
            put("cwd", workingDir)
            put("provider", provider.providerId)
          }.toString()

        val startMs = System.currentTimeMillis()
        val request =
          buildAuthorizedRequest(
            url = "$resolvedBaseUrl$execPath",
            provider = provider,
            primaryKey = primaryKey,
            secondaryKey = secondaryKey,
          )
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        okHttpClient.newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
          if (!response.isSuccessful) {
            val errMsg = extractErrorMessage(bodyText).ifBlank { response.message }
            throw IllegalStateException("${provider.displayName} HTTP ${response.code}: $errMsg")
          }
          val parsed = runCatching { JSONObject(bodyText) }.getOrNull()
          val exitCode = parsed?.optInt("exit_code", 0) ?: 0
          val stdout = parsed?.optString("stdout", "").orEmpty().ifBlank { bodyText }
          val stderr = parsed?.optString("stderr", "").orEmpty()
          CommandExecutionResult(
            command = command,
            exitCode = exitCode,
            stdout = stdout.trimEnd(),
            stderr = stderr.trimEnd(),
            durationMs = elapsed,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }
      }
    }

  suspend fun startDevServerAndExposePort(
    provider: SavedSandboxProviderConfig,
    projectId: String,
    startCommand: String,
    port: Int,
    workingDir: String,
  ): Result<CloudPreviewDeployment> =
    withContext(ioDispatcher) {
      runCatching {
        val resolvedBaseUrl = (baseUrlOverride ?: provider.baseUrl).trim().trimEnd('/')
        require(SecureKeyVault.isValidEndpointUrl(resolvedBaseUrl)) {
          "${provider.displayName} requires an HTTPS REST endpoint."
        }
        val primaryKey = keyVault.readSecret(provider.keystoreAlias).orEmpty().trim()
        require(primaryKey.isNotEmpty()) {
          "Missing ${provider.primaryKeyLabel} for ${provider.displayName}."
        }
        val secondaryKey =
          if (provider.requiresSecondarySecret) {
            provider.secondaryKeystoreAlias?.let { keyVault.readSecret(it) }.orEmpty().trim()
          } else {
            ""
          }
        if (provider.requiresSecondarySecret) {
          require(secondaryKey.isNotEmpty()) {
            "Missing ${provider.secondaryKeyLabel ?: "secondary secret"} for ${provider.displayName}."
          }
        }

        val execPath =
          when (provider.adapterKind) {
            SandboxAdapterKind.E2B -> "/sandboxes/exec"
            SandboxAdapterKind.DAYTONA -> "/sandbox/exec"
            SandboxAdapterKind.MODAL -> "/v1/apps/exec"
            SandboxAdapterKind.CODESANDBOX -> "/v1/vm/exec"
            SandboxAdapterKind.GITPOD -> "/v1/environments/exec"
            SandboxAdapterKind.FLY_MACHINES -> "/v1/apps/exec"
            SandboxAdapterKind.RUNLOOP -> "/v1/devboxes/exec"
            SandboxAdapterKind.CODESPACES -> "/user/codespaces/exec"
            SandboxAdapterKind.NORTHFLANK -> "/v1/projects/exec"
            SandboxAdapterKind.CUSTOM_REST -> "/exec"
            SandboxAdapterKind.DOCKER_LOCAL -> "/exec"
          }

        val payloadJson =
          JSONObject().apply {
            put("project_id", projectId)
            put("command", startCommand)
            put("cwd", workingDir)
            put("provider", provider.providerId)
            put("expose_port", port)
            put("port", port)
            put("background", true)
            put("preview", true)
          }.toString()

        val request =
          buildAuthorizedRequest(
            url = "$resolvedBaseUrl$execPath",
            provider = provider,
            primaryKey = primaryKey,
            secondaryKey = secondaryKey,
          )
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        okHttpClient.newCall(request).execute().use { response ->
          val bodyText = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            val errMsg = extractErrorMessage(bodyText).ifBlank { response.message }
            throw IllegalStateException("${provider.displayName} HTTP ${response.code}: $errMsg")
          }
          val parsed = runCatching { JSONObject(bodyText) }.getOrNull()
          val sandboxId =
            parsed?.let { obj ->
              listOf("sandbox_id", "sandboxId", "id", "devbox_id", "environment_id", "machine_id", "app_name")
                .firstNotNullOfOrNull { key ->
                  obj.optString(key, "").takeIf { it.isNotBlank() }
                }
            }
          val explicitUrl =
            parsed?.let { obj ->
              listOf("preview_url", "public_url", "forwarded_url", "url", "app_url", "host")
                .firstNotNullOfOrNull { key ->
                  obj.optString(key, "").takeIf { it.startsWith("http://") || it.startsWith("https://") }
                }
            }
          val resolvedPort = parsed?.optInt("port", port)?.takeIf { it in 1..65535 } ?: port
          val previewUrl =
            explicitUrl ?: deriveForwardedPreviewUrl(provider.adapterKind, resolvedBaseUrl, sandboxId, resolvedPort, projectId)

          CloudPreviewDeployment(
            previewUrl = previewUrl,
            port = resolvedPort,
            sandboxId = sandboxId,
            stdout = parsed?.optString("stdout", "").orEmpty().trimEnd(),
            stderr = parsed?.optString("stderr", "").orEmpty().trimEnd(),
            isDerivedUrl = explicitUrl == null,
          )
        }
      }
    }

  suspend fun stopCloudPreview(
    provider: SavedSandboxProviderConfig,
    projectId: String,
    sandboxId: String?,
  ): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        if (provider.isLocalFallback || sandboxId.isNullOrBlank()) return@runCatching Unit
        val resolvedBaseUrl = (baseUrlOverride ?: provider.baseUrl).trim().trimEnd('/')
        if (!SecureKeyVault.isValidEndpointUrl(resolvedBaseUrl)) return@runCatching Unit
        val primaryKey = keyVault.readSecret(provider.keystoreAlias).orEmpty().trim()
        if (primaryKey.isEmpty()) return@runCatching Unit
        val secondaryKey =
          if (provider.requiresSecondarySecret) {
            provider.secondaryKeystoreAlias?.let { keyVault.readSecret(it) }.orEmpty().trim()
          } else {
            ""
          }
        val payload =
          JSONObject().apply {
            put("project_id", projectId)
            put("sandbox_id", sandboxId)
            put("action", "stop_preview")
          }.toString()
        val request =
          buildAuthorizedRequest(
            url = "$resolvedBaseUrl/sandboxes/stop",
            provider = provider,
            primaryKey = primaryKey,
            secondaryKey = secondaryKey,
          )
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        runCatching { okHttpClient.newCall(request).execute().close() }
        Unit
      }
    }

  private fun deriveForwardedPreviewUrl(
    adapterKind: SandboxAdapterKind,
    baseUrl: String,
    sandboxId: String?,
    port: Int,
    projectId: String,
  ): String {
    val cleanId =
      (sandboxId ?: projectId)
        .lowercase()
        .replace(Regex("[^a-z0-9-]"), "-")
        .trim('-')
        .ifBlank { "preview" }
    return when (adapterKind) {
      SandboxAdapterKind.E2B -> "https://$port-$cleanId.e2b.app"
      SandboxAdapterKind.DAYTONA -> "https://$port-$cleanId.daytona.app"
      SandboxAdapterKind.MODAL -> "https://$cleanId-$port.modal.run"
      SandboxAdapterKind.CODESANDBOX -> "https://$cleanId-$port.csb.app"
      SandboxAdapterKind.GITPOD -> "https://$port-$cleanId.gitpod.io"
      SandboxAdapterKind.FLY_MACHINES -> "https://$cleanId.fly.dev"
      SandboxAdapterKind.RUNLOOP -> "https://$port-$cleanId.runloop.dev"
      SandboxAdapterKind.CODESPACES -> "https://$cleanId-$port.app.github.dev"
      SandboxAdapterKind.NORTHFLANK -> "https://$port-$cleanId.code.run"
      SandboxAdapterKind.CUSTOM_REST,
      SandboxAdapterKind.DOCKER_LOCAL -> "${baseUrl.trimEnd('/')}/preview/$port"
    }
  }

  private fun buildAuthorizedRequest(
    url: String,
    provider: SavedSandboxProviderConfig,
    primaryKey: String,
    secondaryKey: String,
  ): Request.Builder {
    val builder =
      Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("User-Agent", "ShellPilot-Android/1.0")

    when (provider.authScheme) {
      SandboxAuthScheme.X_API_KEY -> {
        builder.header("X-API-Key", primaryKey)
      }
      SandboxAuthScheme.DUAL_TOKEN_HEADER -> {
        builder.header("Modal-Key", primaryKey)
        builder.header("Modal-Secret", secondaryKey)
      }
      SandboxAuthScheme.BEARER -> {
        builder.header("Authorization", "Bearer $primaryKey")
        if (provider.adapterKind == SandboxAdapterKind.CODESPACES) {
          builder.header("Accept", "application/vnd.github+json")
        }
      }
      SandboxAuthScheme.NONE_LOCAL -> {
        if (primaryKey.isNotBlank()) {
          builder.header("Authorization", "Bearer $primaryKey")
        }
      }
    }
    return builder
  }

  private fun extractErrorMessage(raw: String): String {
    if (raw.isBlank()) return ""
    val obj = runCatching { JSONObject(raw) }.getOrNull()
    if (obj != null) {
      val msg =
        obj.optString("message").ifBlank {
          obj.optString("error").ifBlank {
            obj.optJSONObject("error")?.optString("message").orEmpty()
          }
        }
      if (msg.isNotBlank()) return msg.take(180)
    }
    return raw.trim().take(180)
  }

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}

data class CloudPreviewDeployment(
  val previewUrl: String,
  val port: Int,
  val sandboxId: String?,
  val stdout: String = "",
  val stderr: String = "",
  val isDerivedUrl: Boolean = false,
)
