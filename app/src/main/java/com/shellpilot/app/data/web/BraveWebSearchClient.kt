package com.shellpilot.app.data.web

import com.shellpilot.app.domain.model.WebSearchResult
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.WebSearchPort
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import org.json.JSONObject

class BraveWebSearchClient(
  private val keyVault: KeyVaultRepository,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .callTimeout(20, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val baseUrl: String = BRAVE_SEARCH_BASE_URL,
) : WebSearchPort {

  override suspend fun search(query: String, maxResults: Int): Result<List<WebSearchResult>> =
    withContext(ioDispatcher) {
      try {
        val cleanQuery = query.trim()
        require(cleanQuery.length in 2..MAX_QUERY_LENGTH) {
          "Search query must be between 2 and $MAX_QUERY_LENGTH characters."
        }
        val token =
          keyVault.readSecret(BRAVE_SEARCH_KEY_ALIAS)?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Connect Brave Search in Settings > Connectors first.")
        val endpoint =
          "${baseUrl.trimEnd('/')}/web/search"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("q", cleanQuery)
            .addQueryParameter("count", maxResults.coerceIn(1, MAX_RESULTS).toString())
            .build()
        val request =
          Request.Builder()
            .url(endpoint)
            .header("X-Subscription-Token", token)
            .header("Accept", "application/json")
            .header("User-Agent", "ShellPilot-Android")
            .get()
            .build()

        val call = okHttpClient.newCall(request)
        val registration = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
        val results =
          try {
            call.execute().use { response ->
              if (!response.isSuccessful) {
                throw IllegalStateException("Brave Search failed (HTTP ${response.code}).")
              }
              val body = readBoundedUtf8(response.body, MAX_RESPONSE_BYTES)
              val results = JSONObject(body).optJSONObject("web")?.optJSONArray("results")
              (0 until (results?.length() ?: 0))
                .mapNotNull { index ->
                  results?.optJSONObject(index)?.let { result ->
                    val url = result.optString("url").trim()
                    if (!url.startsWith("https://") && !url.startsWith("http://")) {
                      null
                    } else {
                      WebSearchResult(
                        title = result.optString("title").take(MAX_FIELD_LENGTH),
                        url = url.take(MAX_FIELD_LENGTH),
                        description = result.optString("description").take(MAX_FIELD_LENGTH),
                      )
                    }
                  }
                }
                .take(maxResults.coerceIn(1, MAX_RESULTS))
            }
          } finally {
            registration?.dispose()
          }
        Result.success(results)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        Result.failure(error)
      }
    }

  private fun readBoundedUtf8(body: ResponseBody?, maxBytes: Long): String {
    if (body == null) return ""
    return runCatching {
      body.byteStream().use { stream ->
        val buffer = ByteArray(4096)
        val out = StringBuilder()
        var total = 0L
        while (total < maxBytes) {
          val remaining = (maxBytes - total).toInt().coerceAtMost(buffer.size)
          val read = stream.read(buffer, 0, remaining)
          if (read <= 0) break
          out.append(String(buffer, 0, read, Charsets.UTF_8))
          total += read
        }
        out.toString()
      }
    }.getOrDefault("")
  }

  companion object {
    const val BRAVE_SEARCH_KEY_ALIAS = "byok_brave_search_api_key"
    const val BRAVE_SEARCH_BASE_URL = "https://api.search.brave.com/res/v1"
    const val MAX_QUERY_LENGTH = 400
    const val MAX_RESULTS = 10
    private const val MAX_FIELD_LENGTH = 1_200
    private const val MAX_RESPONSE_BYTES = 524_288L
  }
}
