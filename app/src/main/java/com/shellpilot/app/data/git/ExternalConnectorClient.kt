package com.shellpilot.app.data.git

import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Verifies & inspects developer integrations (GitLab, Vercel) using credentials stored in [KeyVaultRepository].
 */
class ExternalConnectorClient(
  private val keyVault: KeyVaultRepository,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val baseUrlOverrides: Map<ExternalConnectorType, String> = emptyMap(),
) {

  suspend fun connectAndVerify(
    type: ExternalConnectorType,
    tokenInput: String = "",
  ): Result<ExternalConnectorState> =
    withContext(ioDispatcher) {
      runCatching {
        val resolvedToken =
          tokenInput.trim().ifEmpty {
            keyVault.readSecret(type.keystoreAlias).orEmpty().trim()
          }
        require(resolvedToken.isNotEmpty()) {
          "Enter a valid ${type.displayName} access token."
        }

        val baseUrl = (baseUrlOverrides[type] ?: type.defaultBaseUrl).trim().trimEnd('/')
        when (type) {
          ExternalConnectorType.GITLAB -> verifyGitLab(type, baseUrl, resolvedToken)
          ExternalConnectorType.VERCEL -> verifyVercel(type, baseUrl, resolvedToken)
          ExternalConnectorType.BRAVE_SEARCH -> verifyBraveSearch(type, baseUrl, resolvedToken)
        }
      }
    }

  private fun verifyGitLab(
    type: ExternalConnectorType,
    baseUrl: String,
    token: String,
  ): ExternalConnectorState {
    val userReq =
      Request.Builder()
        .url("$baseUrl/user")
        .header("PRIVATE-TOKEN", token)
        .header("Accept", "application/json")
        .get()
        .build()

    val username =
      okHttpClient.newCall(userReq).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw IllegalStateException("GitLab HTTP ${resp.code}: ${extractMessage(body, resp.message)}")
        }
        val obj = runCatching { JSONObject(body) }.getOrNull()
        obj?.optString("username")?.takeIf { it.isNotBlank() }
          ?: obj?.optString("name")?.takeIf { it.isNotBlank() }
          ?: "gitlab-user"
      }

    val projectsReq =
      Request.Builder()
        .url("$baseUrl/projects?membership=true&per_page=5")
        .header("PRIVATE-TOKEN", token)
        .header("Accept", "application/json")
        .get()
        .build()

    val projectsSummary =
      runCatching {
        okHttpClient.newCall(projectsReq).execute().use { resp ->
          if (!resp.isSuccessful) return@use null
          val arr = JSONArray(resp.body?.string().orEmpty())
          if (arr.length() == 0) {
            "0 accessible repositories"
          } else {
            val names =
              (0 until minOf(arr.length(), 3)).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("path_with_namespace")?.takeIf { it.isNotBlank() }
              }
            "${arr.length()}+ repos (${names.joinToString(", ")})"
          }
        }
      }.getOrNull()

    return ExternalConnectorState(
      type = type,
      isConfigured = true,
      connectedHandle = "@$username",
      projectsSummary = projectsSummary,
      statusMessage = "Connected to GitLab as @$username",
      verificationSuccess = true,
    )
  }

  private fun verifyVercel(
    type: ExternalConnectorType,
    baseUrl: String,
    token: String,
  ): ExternalConnectorState {
    val userReq =
      Request.Builder()
        .url("$baseUrl/v2/user")
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")
        .get()
        .build()

    val handle =
      okHttpClient.newCall(userReq).execute().use { resp ->
        val body = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw IllegalStateException("Vercel HTTP ${resp.code}: ${extractMessage(body, resp.message)}")
        }
        val root = runCatching { JSONObject(body) }.getOrNull()
        val userObj = root?.optJSONObject("user") ?: root
        userObj?.optString("username")?.takeIf { it.isNotBlank() }
          ?: userObj?.optString("email")?.takeIf { it.isNotBlank() }
          ?: "vercel-account"
      }

    val projectsReq =
      Request.Builder()
        .url("$baseUrl/v9/projects?limit=5")
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")
        .get()
        .build()

    val projectsSummary =
      runCatching {
        okHttpClient.newCall(projectsReq).execute().use { resp ->
          if (!resp.isSuccessful) return@use null
          val root = JSONObject(resp.body?.string().orEmpty())
          val arr = root.optJSONArray("projects") ?: JSONArray()
          if (arr.length() == 0) {
            "0 Vercel projects"
          } else {
            val names =
              (0 until minOf(arr.length(), 3)).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
              }
            "${arr.length()}+ projects (${names.joinToString(", ")})"
          }
        }
      }.getOrNull()

    return ExternalConnectorState(
      type = type,
      isConfigured = true,
      connectedHandle = handle,
      projectsSummary = projectsSummary,
      statusMessage = "Connected to Vercel ($handle)",
      verificationSuccess = true,
    )
  }

  private fun verifyBraveSearch(
    type: ExternalConnectorType,
    baseUrl: String,
    token: String,
  ): ExternalConnectorState {
    val url =
      "$baseUrl/web/search".toHttpUrl()
        .newBuilder()
        .addQueryParameter("q", "ShellPilot search API connection test")
        .addQueryParameter("count", "1")
        .build()
    val request =
      Request.Builder()
        .url(url)
        .header("X-Subscription-Token", token)
        .header("Accept", "application/json")
        .header("User-Agent", "ShellPilot-Android")
        .get()
        .build()

    val resultCount =
      okHttpClient.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) {
          throw IllegalStateException(
            "Brave Search HTTP ${response.code}: ${extractMessage(body, response.message)}"
          )
        }
        JSONObject(body).optJSONObject("web")?.optJSONArray("results")?.length() ?: 0
      }

    return ExternalConnectorState(
      type = type,
      isConfigured = true,
      connectedHandle = "Brave Search",
      projectsSummary = "Search API ready · $resultCount test result(s)",
      statusMessage = "Connected to Brave Search.",
      verificationSuccess = true,
    )
  }

  private fun extractMessage(body: String, fallback: String): String {
    val obj = runCatching { JSONObject(body) }.getOrNull()
    val msg =
      obj?.optString("message").orEmpty()
        .ifBlank { obj?.optJSONObject("error")?.optString("message").orEmpty() }
    return msg.ifBlank { fallback }.take(160)
  }
}
