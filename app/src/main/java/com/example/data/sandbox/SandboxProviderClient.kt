package com.example.data.sandbox

import com.example.data.security.SecureKeyVault
import com.example.domain.model.CommandExecutionResult
import com.example.domain.model.SandboxAdapterKind
import com.example.domain.model.SandboxAuthScheme
import com.example.domain.model.SandboxConnectionState
import com.example.domain.model.SavedSandboxProviderConfig
import com.example.domain.repository.KeyVaultRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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
          return@runCatching "Docker / Local Execution ready · local fallback runner active (no cloud key required)."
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
