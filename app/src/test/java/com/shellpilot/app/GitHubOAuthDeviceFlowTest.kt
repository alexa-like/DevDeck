package com.shellpilot.app

import com.shellpilot.app.data.auth.GitHubDeviceAuthorization
import com.shellpilot.app.data.auth.GitHubOAuthDeviceFlow
import java.net.URLDecoder
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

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
}
