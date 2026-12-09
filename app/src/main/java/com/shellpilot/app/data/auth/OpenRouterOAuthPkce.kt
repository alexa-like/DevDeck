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

internal class OpenRouterOAuthPkce(
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
  private val apiBaseUrl: String = OPENROUTER_BASE_URL,
  private val secureRandom: SecureRandom = SecureRandom(),
) {
  private data class PendingAuthorization(
    val state: String,
    val codeVerifier: String,
  )

  private var pendingAuthorization: PendingAuthorization? = null

  @Synchronized
  fun beginAuthorization(): String {
    val verifier = randomBase64Url(secureRandom, 32)
    val state = randomBase64Url(secureRandom, 32)
    pendingAuthorization = PendingAuthorization(state, verifier)
    val challenge =
      Base64Url.encode(
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
      )

    return Uri.parse("$OPENROUTER_BASE_URL/auth")
      .buildUpon()
      .appendQueryParameter("callback_url", CALLBACK_URI)
      .appendQueryParameter("code_challenge", challenge)
      .appendQueryParameter("code_challenge_method", "S256")
      .appendQueryParameter("key_label", "ShellPilot")
      .appendQueryParameter("state", state)
      .build()
      .toString()
  }

  suspend fun exchangeCallback(callbackUri: Uri): String {
    require(
      callbackUri.scheme == CALLBACK_SCHEME &&
        callbackUri.host == CALLBACK_HOST &&
        callbackUri.path == CALLBACK_PATH
    ) {
      "OpenRouter returned an unexpected sign-in callback."
    }

    val transaction =
      synchronized(this) {
        val pending =
          pendingAuthorization
            ?: throw IllegalStateException("No OpenRouter sign-in is currently pending.")
        require(callbackUri.getQueryParameter("state") == pending.state) {
          "OpenRouter sign-in state did not match. Start sign-in again."
        }
        pendingAuthorization = null
        pending
      }

    val providerError = callbackUri.getQueryParameter("error")
    if (!providerError.isNullOrBlank()) {
      throw IllegalStateException("OpenRouter sign-in was not completed.")
    }
    val code =
      callbackUri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("OpenRouter did not return an authorization code.")
    val payload =
      JSONObject()
        .put("code", code)
        .put("code_verifier", transaction.codeVerifier)
        .put("code_challenge_method", "S256")
        .toString()
    val request =
      Request.Builder()
        .url("${apiBaseUrl.trimEnd('/')}/api/v1/auth/keys")
        .post(payload.toRequestBody(JSON_MEDIA_TYPE))
        .header("Content-Type", "application/json")
        .build()

    return execute(request).use { response ->
      if (!response.isSuccessful) {
        throw IllegalStateException("OpenRouter key exchange failed (HTTP ${response.code}).")
      }
      val key = JSONObject(response.body?.string().orEmpty()).optString("key")
      key.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("OpenRouter did not return an API key.")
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
    const val OPENROUTER_BASE_URL = "https://openrouter.ai"
    const val CALLBACK_SCHEME = "shellpilot"
    const val CALLBACK_HOST = "oauth"
    const val CALLBACK_PATH = "/openrouter"
    const val CALLBACK_URI = "$CALLBACK_SCHEME://$CALLBACK_HOST$CALLBACK_PATH"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
