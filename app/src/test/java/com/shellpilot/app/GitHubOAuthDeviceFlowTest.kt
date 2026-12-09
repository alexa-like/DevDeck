package com.shellpilot.app

import android.net.Uri
import android.util.Base64
import com.shellpilot.app.data.auth.GitHubDeviceAuthorization
import com.shellpilot.app.data.auth.GitHubOAuthDeviceFlow
import com.shellpilot.app.data.auth.OpenRouterOAuthPkce
import java.security.MessageDigest
import java.net.URLDecoder
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GitHubOAuthDeviceFlowTest {
  @get:Rule val server = MockWebServer()

  @Test
  fun requestsDeviceCodePollsUntilApprovedAndReturnsAccessToken() = runTest {
    server.enqueue(
      MockResponse().setBody(
        """
        {
          "device_code":"device-code-secret",
          "user_code":"ABCD-1234",
          "verification_uri":"https://github.com/login/device",
          "expires_in":600,
          "interval":1
        }
        """.trimIndent()
      )
    )
    server.enqueue(MockResponse().setBody("""{"error":"authorization_pending"}"""))
    server.enqueue(MockResponse().setBody("""{"access_token":"gho-user-token"}"""))
    val flow =
      GitHubOAuthDeviceFlow(
        clientId = "Iv1.public-client-id",
        httpClient = OkHttpClient(),
        baseUrl = server.url("/").toString(),
      )
    var displayedAuthorization: GitHubDeviceAuthorization? = null

    val tokens = flow.authorize { displayedAuthorization = it }

    assertEquals("gho-user-token", tokens.accessToken)
    assertEquals("ABCD-1234", displayedAuthorization?.userCode)
    assertEquals("https://github.com/login/device", displayedAuthorization?.verificationUri)
    val deviceRequest = server.takeRequest()
    assertEquals("/login/device/code", deviceRequest.path)
    val deviceRequestBody = URLDecoder.decode(deviceRequest.body.readUtf8(), "UTF-8")
    assertTrue(deviceRequestBody.contains("scope=repo read:user offline_access"))
    val firstPoll = server.takeRequest()
    assertEquals("/login/oauth/access_token", firstPoll.path)
    val pollRequestBody = URLDecoder.decode(firstPoll.body.readUtf8(), "UTF-8")
    assertTrue(
      pollRequestBody.contains(
        "grant_type=urn:ietf:params:oauth:grant-type:device_code"
      )
    )
    assertEquals("/login/oauth/access_token", server.takeRequest().path)
  }

  @Test
  fun refreshesExpiringAccessTokenAndReturnsRotatedRefreshToken() = runTest {
    server.enqueue(
      MockResponse().setBody(
        """{"access_token":"gho-new-access","refresh_token":"ghr-new-refresh","expires_in":28800}"""
      )
    )
    val flow =
      GitHubOAuthDeviceFlow(
        clientId = "Iv1.public-client-id",
        httpClient = OkHttpClient(),
        baseUrl = server.url("/").toString(),
      )

    val tokens = flow.refreshAccessToken("ghr-old-refresh")

    assertEquals("gho-new-access", tokens.accessToken)
    assertEquals("ghr-new-refresh", tokens.refreshToken)
    assertEquals(28_800L, tokens.expiresInSeconds)
    val request = server.takeRequest()
    assertEquals("/login/oauth/access_token", request.path)
    val body = request.body.readUtf8()
    assertTrue(body.contains("grant_type=refresh_token"))
    assertTrue(body.contains("refresh_token=ghr-old-refresh"))
  }

  @Test
  fun rejectsDeviceVerificationUrlOutsideGitHub() = runTest {
    server.enqueue(
      MockResponse().setBody(
        """
        {
          "device_code":"device-code",
          "user_code":"ABCD-1234",
          "verification_uri":"https://attacker.example/login/device",
          "expires_in":600,
          "interval":1
        }
        """.trimIndent()
      )
    )
    val flow =
      GitHubOAuthDeviceFlow(
        clientId = "Iv1.public-client-id",
        httpClient = OkHttpClient(),
        baseUrl = server.url("/").toString(),
      )

    val failure = runCatching { flow.authorize {} }.exceptionOrNull()

    assertEquals("GitHub returned an invalid device verification URL.", failure?.message)
    assertEquals(1, server.requestCount)
  }

  @Test
  fun openRouterOAuthUsesPkceAndValidatesStateBeforeExchangingCode() = runTest {
    server.enqueue(MockResponse().setBody("""{"key":"sk-test-openrouter"}"""))
    val oauth =
      OpenRouterOAuthPkce(
        httpClient = OkHttpClient(),
        apiBaseUrl = server.url("/").toString().trimEnd('/'),
      )
    val authorizationUri = Uri.parse(oauth.beginAuthorization())
    val state = authorizationUri.getQueryParameter("state").orEmpty()
    val challenge = authorizationUri.getQueryParameter("code_challenge").orEmpty()

    assertEquals("https", authorizationUri.scheme)
    assertEquals("openrouter.ai", authorizationUri.host)
    assertEquals(
      "shellpilot://oauth/openrouter",
      authorizationUri.getQueryParameter("callback_url"),
    )
    assertEquals("S256", authorizationUri.getQueryParameter("code_challenge_method"))
    assertTrue(state.isNotBlank())
    assertTrue(challenge.isNotBlank())
    assertFalse(authorizationUri.toString().contains("code_verifier"))

    val invalidCallback =
      Uri.parse(OpenRouterOAuthPkce.CALLBACK_URI)
        .buildUpon()
        .appendQueryParameter("code", "one-time-test-code")
        .appendQueryParameter("state", "wrong-state")
        .build()
    assertTrue(runCatching { oauth.exchangeCallback(invalidCallback) }.isFailure)
    assertEquals(0, server.requestCount)

    val callback =
      Uri.parse(OpenRouterOAuthPkce.CALLBACK_URI)
        .buildUpon()
        .appendQueryParameter("code", "one-time-test-code")
        .appendQueryParameter("state", state)
        .build()
    assertEquals("sk-test-openrouter", oauth.exchangeCallback(callback))

    val request = server.takeRequest()
    assertEquals("/api/v1/auth/keys", request.path)
    assertNull(request.getHeader("Authorization"))
    val body = org.json.JSONObject(request.body.readUtf8())
    assertEquals("one-time-test-code", body.getString("code"))
    assertEquals("S256", body.getString("code_challenge_method"))
    val verifier = body.getString("code_verifier")
    val actualChallenge =
      Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
      )
    assertEquals(challenge, actualChallenge)
  }
}
