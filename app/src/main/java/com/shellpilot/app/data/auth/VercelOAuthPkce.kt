package com.shellpilot.app.data.auth

import android.net.Uri
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject

data class VercelOAuthTokenResponse(
  val accessToken: String,
  val userId: String? = null,
  val teamId: String? = null,
)

/**
 * Optional PKCE S256 OAuth helper for "Sign in with Vercel" via the configured
 * ShellPilot Vercel backend relay. Never embeds client secrets on-device.
 */
internal class VercelOAuthPkce(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
  private val secureRandom: SecureRandom = SecureRandom(),
) {
  private data class PendingAuthorization(
    val backendBaseUrl: String,
    val state: String,
    val codeVerifier: String,
  )

  private var pendingAuthorization: PendingAuthorization? = null

  @Synchronized
  fun beginAuthorization(backendBaseUrl: String): String {
    val normalizedBase = backendBaseUrl.trim().trimEnd('/')
    require(normalizedBase.startsWith("https://") || normalizedBase.startsWith("http://localhost") || normalizedBase.startsWith("http://127.0.0.1")) {
      "Configure a valid HTTPS ShellPilot backend URL first."
    }
    val verifier = randomBase64Url(secureRandom, 32)
    val state = randomBase64Url(secureRandom, 32)
    pendingAuthorization =
      PendingAuthorization(
        backendBaseUrl = normalizedBase,
        state = state,
        codeVerifier = verifier,
      )
    val challenge =
      Base64Url.encode(
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
      )

    return Uri.parse("$normalizedBase/api/auth/vercel/start")
      .buildUpon()
      .appendQueryParameter("code_challenge", challenge)
      .appendQueryParameter("code_challenge_method", "S256")
      .appendQueryParameter("state", state)
      .build()
      .toString()
  }

  suspend fun exchangeCallback(callbackUri: Uri): VercelOAuthTokenResponse {
    require(
      callbackUri.scheme == CALLBACK_SCHEME &&
        callbackUri.host == CALLBACK_HOST &&
        callbackUri.path == CALLBACK_PATH
    ) {
      "Vercel returned an unexpected sign-in callback."
    }

    val transaction =
      synchronized(this) {
        val pending =
          pendingAuthorization
            ?: throw IllegalStateException("No Vercel sign-in is currently pending.")
        require(callbackUri.getQueryParameter("state") == pending.state) {
          "Vercel sign-in state did not match. Please try again."
        }
        pendingAuthorization = null
        pending
      }

    val oauthError = callbackUri.getQueryParameter("error")
    if (!oauthError.isNullOrBlank()) {
      val detail = callbackUri.getQueryParameter("error_description").orEmpty().ifBlank { oauthError }
      throw IllegalStateException("Vercel sign-in cancelled or failed ($detail).")
    }

    val code =
      callbackUri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Vercel did not return an authorization code.")

    val payload =
      JSONObject()
        .put("code", code)
        .put("code_verifier", transaction.codeVerifier)
        .put("redirect_uri", "${transaction.backendBaseUrl}/api/auth/vercel/callback")
        .toString()

    val request =
      Request.Builder()
        .url("${transaction.backendBaseUrl}/api/auth/vercel/exchange")
        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        .header("Content-Type", "application/json")
        .header("Accept", "application/json")
        .build()

    return execute(request).use { response ->
      val bodyText = response.body?.string().orEmpty()
      val json = runCatching { JSONObject(bodyText) }.getOrNull()
      if (!response.isSuccessful) {
        val msg = json?.optString("message").orEmpty().ifBlank { "Vercel OAuth exchange failed (HTTP ${response.code})." }
        throw IllegalStateException(msg)
      }
      val token = json?.optString("access_token")?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Vercel backend did not return a user access token.")
      VercelOAuthTokenResponse(
        accessToken = token,
        userId = json.optString("user_id").takeIf { it.isNotBlank() },
        teamId = json.optString("team_id").takeIf { it.isNotBlank() },
      )
    }
  }

  private suspend fun execute(request: Request): Response =
    suspendCancellableCoroutine { continuation ->
      val call = httpClient.newCall(request)
      continuation.invokeOnCancellation { call.cancel() }
      call.enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: java.io.IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
          }

          override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) {
              continuation.resume(response)
            } else {
              response.close()
            }
          }
        }
      )
    }

  private fun randomBase64Url(random: SecureRandom, byteCount: Int): String {
    val bytes = ByteArray(byteCount)
    random.nextBytes(bytes)
    return Base64Url.encode(bytes)
  }

  private object Base64Url {
    fun encode(bytes: ByteArray): String =
      android.util.Base64.encodeToString(
        bytes,
        android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING,
      )
  }

  companion object {
    const val CALLBACK_SCHEME = "shellpilot"
    const val CALLBACK_HOST = "oauth"
    const val CALLBACK_PATH = "/vercel"
    const val TOKEN_PORTAL_URL = "https://vercel.com/account/tokens"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
