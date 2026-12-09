package com.shellpilot.app.data.auth

import java.net.URI
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class GitHubDeviceAuthorization(
  val deviceCode: String,
  val userCode: String,
  val verificationUri: String,
  val expiresInSeconds: Long,
  val intervalSeconds: Long,
)

internal data class GitHubOAuthTokens(
  val accessToken: String,
  val refreshToken: String?,
  val expiresInSeconds: Long?,
)

internal class GitHubOAuthDeviceFlow(
  private val clientId: String,
  private val httpClient: OkHttpClient = OkHttpClient(),
  private val baseUrl: String = GITHUB_OAUTH_BASE_URL,
  private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
) {
  init {
    val cleanBaseUrl = baseUrl.trimEnd('/')
    require(
      cleanBaseUrl.startsWith("https://") ||
        cleanBaseUrl.startsWith("http://localhost") ||
        cleanBaseUrl.startsWith("http://127.0.0.1")
    ) {
      "GitHub OAuth endpoints must use HTTPS."
    }
  }

  suspend fun authorize(
    onDeviceAuthorization: (GitHubDeviceAuthorization) -> Unit,
  ): GitHubOAuthTokens {
    require(clientId.isNotBlank()) {
      "GitHub sign-in is not configured. Add the GitHub OAuth client ID to the app build."
    }

    val device = requestDeviceAuthorization()
    currentCoroutineContext().ensureActive()
    onDeviceAuthorization(device)
    val expiresAt = System.currentTimeMillis() + device.expiresInSeconds * 1_000L
    var pollIntervalSeconds = device.intervalSeconds.coerceAtLeast(1L)

    while (System.currentTimeMillis() < expiresAt) {
      delay(pollIntervalSeconds * 1_000L)
      val response =
        postForm(
          path = "/login/oauth/access_token",
          fields =
            listOf(
              "client_id" to clientId,
              "device_code" to device.deviceCode,
              "grant_type" to DEVICE_CODE_GRANT_TYPE,
            ),
        )
      currentCoroutineContext().ensureActive()
      val accessToken = response.optString("access_token")
      if (accessToken.isNotBlank()) return parseTokens(response)

      when (response.optString("error")) {
        "authorization_pending" -> Unit
        "slow_down" -> pollIntervalSeconds += SLOW_DOWN_INCREMENT_SECONDS
        "expired_token" -> throw IllegalStateException("The GitHub sign-in code expired. Try again.")
        "access_denied" -> throw IllegalStateException("GitHub sign-in was denied.")
        else ->
          throw IllegalStateException(
            response.optString("error_description").ifBlank {
              "GitHub could not complete device sign-in."
            }
          )
      }
    }

    throw IllegalStateException("The GitHub sign-in code expired. Try again.")
  }

  suspend fun refreshAccessToken(refreshToken: String): GitHubOAuthTokens {
    val response =
      postForm(
        path = "/login/oauth/access_token",
        fields =
          listOf(
            "client_id" to clientId,
            "grant_type" to REFRESH_TOKEN_GRANT_TYPE,
            "refresh_token" to refreshToken,
          ),
      )
    currentCoroutineContext().ensureActive()
    return parseTokens(response)
  }

  private suspend fun requestDeviceAuthorization(): GitHubDeviceAuthorization {
    val response =
      postForm(
        path = "/login/device/code",
        fields = listOf("client_id" to clientId, "scope" to REQUESTED_SCOPES),
      )
    val verificationUri = response.optString("verification_uri")
    val verification = runCatching { URI(verificationUri) }.getOrNull()
    require(
      verification != null &&
        verification.scheme == "https" &&
        verification.host.equals("github.com", ignoreCase = true) &&
        verification.path == "/login/device" &&
        verification.port == -1 &&
        verification.rawUserInfo == null &&
        verification.rawQuery == null &&
        verification.rawFragment == null
    ) {
      "GitHub returned an invalid device verification URL."
    }
    val deviceCode = response.optString("device_code")
    val userCode = response.optString("user_code")
    val expiresIn = response.optLong("expires_in", 0L)
    require(deviceCode.isNotBlank() && userCode.isNotBlank() && expiresIn > 0L) {
      "GitHub returned an incomplete device authorization response."
    }
    return GitHubDeviceAuthorization(
      deviceCode = deviceCode,
      userCode = userCode,
      verificationUri = verificationUri,
      expiresInSeconds = expiresIn,
      intervalSeconds = response.optLong("interval", DEFAULT_POLL_INTERVAL_SECONDS),
    )
  }

  private suspend fun postForm(
    path: String,
    fields: List<Pair<String, String>>,
  ): JSONObject =
    kotlinx.coroutines.withContext(ioDispatcher) {
      val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
      val request =
        Request.Builder()
          .url("${baseUrl.trimEnd('/')}$path")
          .header("Accept", "application/json")
          .header("User-Agent", "ShellPilot-Android")
          .post(form)
          .build()
      httpClient.newCall(request).execute().use { response ->
        val body = response.body?.string()
          ?: throw IllegalStateException("GitHub returned an empty OAuth response.")
        val json =
          runCatching { JSONObject(body) }.getOrElse {
            throw IllegalStateException("GitHub returned an invalid OAuth response.")
          }
        if (!response.isSuccessful) {
          throw IllegalStateException(
            json.optString("error_description").ifBlank {
              "GitHub OAuth request failed (HTTP ${response.code})."
            }
          )
        }
        json
      }
    }

  private fun parseTokens(response: JSONObject): GitHubOAuthTokens {
    val accessToken = response.optString("access_token")
    require(accessToken.isNotBlank()) {
      response.optString("error_description").ifBlank {
        "GitHub did not return an access token."
      }
    }
    return GitHubOAuthTokens(
      accessToken = accessToken,
      refreshToken = response.optString("refresh_token").takeIf { it.isNotBlank() },
      expiresInSeconds = response.optLong("expires_in", 0L).takeIf { it > 0L },
    )
  }

  companion object {
    const val GITHUB_OAUTH_BASE_URL = "https://github.com"
    const val REQUESTED_SCOPES = "repo read:user offline_access"
    const val DEVICE_CODE_GRANT_TYPE = "urn:ietf:params:oauth:grant-type:device_code"
    const val REFRESH_TOKEN_GRANT_TYPE = "refresh_token"
    const val DEFAULT_POLL_INTERVAL_SECONDS = 5L
    const val SLOW_DOWN_INCREMENT_SECONDS = 5L
  }
}
