package com.shellpilot.app.data.git

import android.util.Base64
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.VercelTeamScope
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class VercelProjectSummary(
  val id: String,
  val name: String,
  val framework: String?,
  val latestUrl: String?,
)

data class VercelInlineFile(
  val relativePath: String,
  val contentBytes: ByteArray,
)

data class VercelDeploymentOutcome(
  val deploymentId: String,
  val url: String,
  val inspectorUrl: String?,
  val readyState: String,
  val projectName: String,
  val targetEnvironment: String,
  val teamId: String?,
)

/**
 * Verifies & inspects developer integrations (GitLab, Vercel, Brave Search) and deploys
 * workspaces directly to the end-user's own Vercel cloud using credentials stored in [KeyVaultRepository].
 */
class ExternalConnectorClient(
  private val keyVault: KeyVaultRepository,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(30, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val baseUrlOverrides: Map<ExternalConnectorType, String> = emptyMap(),
) {

  suspend fun connectAndVerify(
    type: ExternalConnectorType,
    tokenInput: String = "",
    preferredTeamId: String? = null,
    authMode: String = "token",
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
          ExternalConnectorType.VERCEL -> verifyVercel(type, baseUrl, resolvedToken, preferredTeamId, authMode)
          ExternalConnectorType.BRAVE_SEARCH -> verifyBraveSearch(type, baseUrl, resolvedToken)
        }
      }
    }

  suspend fun listVercelProjects(teamId: String? = null): Result<List<VercelProjectSummary>> =
    withContext(ioDispatcher) {
      runCatching {
        val token =
          keyVault.readSecret(ExternalConnectorType.VERCEL.keystoreAlias).orEmpty().trim()
        require(token.isNotEmpty()) {
          "Connect your Vercel account in Settings -> Connectors first."
        }
        val baseUrl =
          (baseUrlOverrides[ExternalConnectorType.VERCEL] ?: ExternalConnectorType.VERCEL.defaultBaseUrl)
            .trim()
            .trimEnd('/')
        val urlBuilder =
          "$baseUrl/v9/projects".toHttpUrl().newBuilder().addQueryParameter("limit", "15")
        if (!teamId.isNullOrBlank()) {
          urlBuilder.addQueryParameter("teamId", teamId.trim())
        }
        val req =
          Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
          val body = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            throw IllegalStateException("Vercel HTTP ${resp.code}: ${extractMessage(body, resp.message)}")
          }
          val root = JSONObject(body)
          val arr = root.optJSONArray("projects") ?: JSONArray()
          buildList {
            for (i in 0 until arr.length()) {
              val obj = arr.optJSONObject(i) ?: continue
              val id = obj.optString("id").trim()
              val name = obj.optString("name").trim()
              if (name.isEmpty()) continue
              val latestArr = obj.optJSONArray("latestDeployments")
              val rawAliasUrl =
                latestArr?.optJSONObject(0)?.optString("url")?.trim()?.takeIf { it.isNotBlank() }
              val fullUrl = rawAliasUrl?.let { if (it.startsWith("http")) it else "https://$it" }
              add(
                VercelProjectSummary(
                  id = id.ifEmpty { name },
                  name = name,
                  framework = obj.optString("framework").takeIf { it.isNotBlank() },
                  latestUrl = fullUrl,
                )
              )
            }
          }
        }
      }
    }

  suspend fun deployWorkspaceToVercel(
    projectName: String,
    targetEnvironment: String,
    files: List<VercelInlineFile>,
    teamId: String? = null,
    framework: String? = null,
  ): Result<VercelDeploymentOutcome> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanName =
          projectName.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9._-]"), "-")
            .trim('-')
            .take(100)
        require(cleanName.isNotBlank()) { "Provide a valid Vercel project name." }
        require(files.isNotEmpty()) { "Workspace contains no deployable files." }

        val token =
          keyVault.readSecret(ExternalConnectorType.VERCEL.keystoreAlias).orEmpty().trim()
        require(token.isNotEmpty()) {
          "Connect your Vercel account in Settings -> Connectors before deploying."
        }
        val baseUrl =
          (baseUrlOverrides[ExternalConnectorType.VERCEL] ?: ExternalConnectorType.VERCEL.defaultBaseUrl)
            .trim()
            .trimEnd('/')

        val deployUrlBuilder = "$baseUrl/v13/deployments".toHttpUrl().newBuilder()
        val cleanTeamId = teamId?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanTeamId != null) {
          deployUrlBuilder.addQueryParameter("teamId", cleanTeamId)
        }

        val filesArray =
          JSONArray().apply {
            files.forEach { file ->
              put(
                JSONObject()
                  .put("file", file.relativePath)
                  .put("data", Base64.encodeToString(file.contentBytes, Base64.NO_WRAP))
                  .put("encoding", "base64")
              )
            }
          }

        val cleanTarget =
          if (targetEnvironment.equals("production", ignoreCase = true)) "production" else "preview"

        val bodyJson =
          JSONObject().apply {
            put("name", cleanName)
            put("files", filesArray)
            if (cleanTarget == "production") {
              put("target", "production")
            }
            if (!framework.isNullOrBlank()) {
              put("projectSettings", JSONObject().put("framework", framework.trim()))
            }
          }

        val postReq =
          Request.Builder()
            .url(deployUrlBuilder.build())
            .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .build()

        val initial =
          okHttpClient.newCall(postReq).execute().use { resp ->
            val respBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              throw IllegalStateException("Vercel deploy HTTP ${resp.code}: ${extractMessage(respBody, resp.message)}")
            }
            JSONObject(respBody)
          }

        val deployId = initial.optString("id").trim()
        var currentState = initial.optString("readyState", initial.optString("status", "QUEUED"))
        var rawUrl = initial.optString("url").trim()
        var inspectorUrl = initial.optString("inspectorUrl").takeIf { it.isNotBlank() }

        // Bounded poll until READY or terminal failure
        var attempts = 0
        while (
          deployId.isNotBlank() &&
            currentState.uppercase() !in setOf("READY", "ERROR", "CANCELED") &&
            attempts < 10
        ) {
          delay(1_500L)
          attempts++
          val pollUrlBuilder = "$baseUrl/v13/deployments/$deployId".toHttpUrl().newBuilder()
          if (cleanTeamId != null) {
            pollUrlBuilder.addQueryParameter("teamId", cleanTeamId)
          }
          val pollReq =
            Request.Builder()
              .url(pollUrlBuilder.build())
              .header("Authorization", "Bearer $token")
              .header("Accept", "application/json")
              .get()
              .build()
          runCatching {
            okHttpClient.newCall(pollReq).execute().use { pollResp ->
              if (pollResp.isSuccessful) {
                val obj = JSONObject(pollResp.body?.string().orEmpty())
                currentState = obj.optString("readyState", currentState)
                obj.optString("url").trim().takeIf { it.isNotBlank() }?.let { rawUrl = it }
                obj.optString("inspectorUrl").takeIf { it.isNotBlank() }?.let { inspectorUrl = it }
              }
            }
          }
        }

        val normalizedUrl =
          when {
            rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> rawUrl
            rawUrl.isNotBlank() -> "https://$rawUrl"
            else -> inspectorUrl.orEmpty()
          }

        if (currentState.equals("ERROR", ignoreCase = true) || currentState.equals("CANCELED", ignoreCase = true)) {
          throw IllegalStateException("Vercel deployment finished with state $currentState.")
        }

        VercelDeploymentOutcome(
          deploymentId = deployId.ifEmpty { cleanName },
          url = normalizedUrl,
          inspectorUrl = inspectorUrl,
          readyState = currentState,
          projectName = cleanName,
          targetEnvironment = cleanTarget,
          teamId = cleanTeamId,
        )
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
    preferredTeamId: String?,
    authMode: String,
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

    // Optional teams lookup: returns empty cleanly for non-team Personal (Hobby) accounts
    val teams =
      runCatching {
        val teamsReq =
          Request.Builder()
            .url("$baseUrl/v2/teams?limit=20")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
            .get()
            .build()
        okHttpClient.newCall(teamsReq).execute().use { resp ->
          if (!resp.isSuccessful) return@use emptyList()
          val root = JSONObject(resp.body?.string().orEmpty())
          val arr = root.optJSONArray("teams") ?: JSONArray()
          buildList {
            for (i in 0 until arr.length()) {
              val t = arr.optJSONObject(i) ?: continue
              val id = t.optString("id").trim()
              val slug = t.optString("slug").trim().ifEmpty { id }
              val name = t.optString("name").trim().ifEmpty { slug }
              if (id.isNotEmpty()) {
                add(VercelTeamScope(id = id, slug = slug, name = name))
              }
            }
          }
        }
      }.getOrDefault(emptyList())

    val selectedTeam = preferredTeamId?.let { target -> teams.firstOrNull { it.id == target } }
    val projectsUrlBuilder = "$baseUrl/v9/projects".toHttpUrl().newBuilder().addQueryParameter("limit", "5")
    if (selectedTeam != null) {
      projectsUrlBuilder.addQueryParameter("teamId", selectedTeam.id)
    }
    val projectsReq =
      Request.Builder()
        .url(projectsUrlBuilder.build())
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

    val scopeDesc = selectedTeam?.let { "Team: ${it.slug}" } ?: "Personal (Hobby)"
    return ExternalConnectorState(
      type = type,
      isConfigured = true,
      connectedHandle = handle,
      projectsSummary = projectsSummary,
      statusMessage = "Connected to Vercel ($handle · $scopeDesc)",
      verificationSuccess = true,
      selectedTeamId = selectedTeam?.id,
      selectedTeamSlug = selectedTeam?.slug,
      availableTeams = teams,
      authMode = authMode,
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

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
