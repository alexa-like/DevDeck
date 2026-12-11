package com.shellpilot.app.data.web

import com.shellpilot.app.domain.model.WebSearchResult
import com.shellpilot.app.domain.repository.WebSearchPort
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import org.json.JSONArray
import org.json.JSONObject

class KeylessWebSearchClient(
  private val keenableClient: OkHttpClient = defaultClient(KEENABLE_TIMEOUT_SECONDS),
  private val parallelClient: OkHttpClient = defaultClient(PARALLEL_TIMEOUT_SECONDS),
  private val keenableSearchUrl: String = KEENABLE_SEARCH_URL,
  private val parallelMcpUrl: String = PARALLEL_MCP_URL,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : WebSearchPort {

  override suspend fun search(query: String, maxResults: Int): Result<List<WebSearchResult>> =
    withContext(ioDispatcher) {
      val rawQuery = query.trim()
      if (rawQuery.length < 2) {
        return@withContext Result.failure(
          IllegalArgumentException("Search query must contain at least 2 characters.")
        )
      }
      val cleanQuery = rawQuery.take(MAX_QUERY_LENGTH).trim()

      val boundedResultCount = maxResults.coerceIn(1, MAX_RESULTS)
      var keenableFailure: Exception? = null
      try {
        val results = searchKeenable(cleanQuery, boundedResultCount)
        if (results.isNotEmpty()) return@withContext Result.success(results)
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        keenableFailure = error
      }

      currentCoroutineContext().ensureActive()
      try {
        Result.success(searchParallel(cleanQuery, boundedResultCount))
      } catch (error: CancellationException) {
        throw error
      } catch (error: Exception) {
        keenableFailure?.let(error::addSuppressed)
        Result.failure(IOException("Keenable and Parallel web search failed.", error))
      }
    }

  private suspend fun searchKeenable(
    query: String,
    maxResults: Int,
  ): List<WebSearchResult> {
    val payload =
      JSONObject()
        .put("query", query)
        .put("max_results", maxResults)
        .put("snippet_max_length", SNIPPET_MAX_LENGTH)
    val request =
      Request.Builder()
        .url(keenableSearchUrl)
        .header("Accept", "application/json")
        .header("User-Agent", USER_AGENT)
        .header("X-Keenable-Title", APP_TITLE)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    return executeCancellable(keenableClient, request) { response ->
      if (!response.isSuccessful) {
        throw IOException("Keenable search failed (HTTP ${response.code}).")
      }
      val rawBody = readBoundedUtf8(response.body, MAX_RESPONSE_BYTES)
      val results = runCatching { JSONObject(rawBody).optJSONArray("results") }.getOrNull()
      mapResults(results, maxResults) { result ->
        result.optString("snippet").take(MAX_FIELD_LENGTH)
      }
    }
  }

  private suspend fun searchParallel(
    query: String,
    maxResults: Int,
  ): List<WebSearchResult> {
    val initialize =
      JSONObject()
        .put("jsonrpc", JSON_RPC_VERSION)
        .put("id", INITIALIZE_REQUEST_ID)
        .put("method", "initialize")
        .put(
          "params",
          JSONObject()
            .put("protocolVersion", MCP_PROTOCOL_VERSION)
            .put("capabilities", JSONObject())
            .put(
              "clientInfo",
              JSONObject().put("name", APP_TITLE).put("version", CLIENT_VERSION),
            ),
        )
    val initializedResponse = postMcp(initialize, sessionId = null, protocolNegotiated = false)
    val initializeResult = parseRpcResponse(initializedResponse.body, "initialize")
    throwIfRpcError(initializeResult, "initialize")

    currentCoroutineContext().ensureActive()
    val sessionId = initializedResponse.sessionId
    val initializedNotification =
      JSONObject()
        .put("jsonrpc", JSON_RPC_VERSION)
        .put("method", "notifications/initialized")
        .put("params", JSONObject())
    postMcp(initializedNotification, sessionId, protocolNegotiated = true)

    currentCoroutineContext().ensureActive()
    val call =
      JSONObject()
        .put("jsonrpc", JSON_RPC_VERSION)
        .put("id", SEARCH_REQUEST_ID)
        .put("method", "tools/call")
        .put(
          "params",
          JSONObject()
            .put("name", PARALLEL_SEARCH_TOOL)
            .put(
              "arguments",
              JSONObject()
                .put(
                  "objective",
                  "Find reliable technical documentation, software development guides, API references, and programming resources that answer: ${query.take(MAX_QUERY_LENGTH)}",
                )
                .put("search_queries", JSONArray().put(toKeywordQuery(query))),
            ),
        )
    val callResponse = postMcp(call, sessionId, protocolNegotiated = true)
    val rpcResponse = parseRpcResponse(callResponse.body, "web_search")
    throwIfRpcError(rpcResponse, "web_search")

    val toolResult =
      rpcResponse.optJSONObject("result")
        ?: throw IOException("Parallel web_search returned no result.")
    if (toolResult.optBoolean("isError")) {
      throw IOException("Parallel web_search reported an error.")
    }

    val resultPayload = findSearchPayload(toolResult)
      ?: throw IOException("Parallel web_search returned an unsupported response.")
    return mapResults(resultPayload.optJSONArray("results"), maxResults) { result ->
      result.optString("snippet")
        .ifBlank { result.optString("description") }
        .ifBlank {
          result.optJSONArray("excerpts")
            ?.let { excerpts ->
              (0 until excerpts.length()).joinToString("\n") { excerpts.optString(it) }
            }
            .orEmpty()
        }
        .take(MAX_FIELD_LENGTH)
    }
  }

  private suspend fun postMcp(
    payload: JSONObject,
    sessionId: String?,
    protocolNegotiated: Boolean,
  ): McpResponse {
    val requestBuilder =
      Request.Builder()
        .url(parallelMcpUrl)
        .header("Accept", "application/json, text/event-stream")
        .header("User-Agent", USER_AGENT)
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
    sessionId?.let { requestBuilder.header(MCP_SESSION_HEADER, it) }
    if (protocolNegotiated) {
      requestBuilder.header(MCP_PROTOCOL_HEADER, MCP_PROTOCOL_VERSION)
    }

    return executeCancellable(parallelClient, requestBuilder.build()) { response ->
      if (!response.isSuccessful) {
        throw IOException("Parallel MCP request failed (HTTP ${response.code}).")
      }
      McpResponse(
        body = readBoundedUtf8(response.body, MAX_RESPONSE_BYTES),
        sessionId = response.header(MCP_SESSION_HEADER) ?: sessionId,
      )
    }
  }

  private suspend fun <T> executeCancellable(
    client: OkHttpClient,
    request: Request,
    block: (Response) -> T,
  ): T {
    val call = client.newCall(request)
    val registration = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
    return try {
      call.execute().use(block)
    } finally {
      registration?.dispose()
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

  private fun parseRpcResponse(
    body: String,
    operation: String,
  ): JSONObject {
    val eventData =
      body.lineSequence()
        .filter { it.startsWith("data:") }
        .map { it.removePrefix("data:").trim() }
        .filter { it.isNotBlank() && it != "[DONE]" }
        .toList()
    val candidates = if (eventData.isEmpty()) listOf(body.trim()) else eventData.asReversed()
    for (candidate in candidates) {
      val parsed = parseJsonObject(candidate)
      if (parsed != null && (parsed.has("result") || parsed.has("error"))) return parsed
    }
    throw IOException("Parallel MCP returned an invalid $operation response.")
  }

  private fun findSearchPayload(toolResult: JSONObject): JSONObject? {
    toolResult.optJSONObject("structuredContent")?.let { return it }
    val content = toolResult.optJSONArray("content") ?: return null
    for (index in 0 until content.length()) {
      val text = content.optJSONObject(index)?.optString("text").orEmpty()
      parseJsonObject(text)?.let { return it }
    }
    return null
  }

  private fun parseJsonObject(text: String): JSONObject? {
    val candidate = text.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    runCatching { JSONObject(candidate) }.getOrNull()?.let { return it }
    val start = candidate.indexOf('{')
    val end = candidate.lastIndexOf('}')
    if (start >= 0 && end > start) {
      return runCatching { JSONObject(candidate.substring(start, end + 1)) }.getOrNull()
    }
    return null
  }

  private fun throwIfRpcError(
    response: JSONObject,
    operation: String,
  ) {
    if (response.has("error")) {
      throw IOException("Parallel MCP $operation request returned an error.")
    }
  }

  private fun mapResults(
    results: JSONArray?,
    maxResults: Int,
    snippet: (JSONObject) -> String,
  ): List<WebSearchResult> {
    val excludedDomains = setOf(
      "genius.com", "spotify.com", "soundcloud.com", "shazam.com", "last.fm",
      "pandora.com", "azlyrics.com", "musixmatch.com", "discogs.com", "metrolyrics.com",
      "tiktok.com", "instagram.com"
    )
    return buildList {
      for (index in 0 until (results?.length() ?: 0)) {
        val result = results?.optJSONObject(index) ?: continue
        val url = result.optString("url").trim()
        val parsedUrl = url.toHttpUrlOrNull()
        if (parsedUrl == null || parsedUrl.scheme !in ALLOWED_SCHEMES) continue
        val host = parsedUrl.host.lowercase(Locale.ROOT)
        if (excludedDomains.any { host == it || host.endsWith(".$it") }) continue
        add(
          WebSearchResult(
            title = result.optString("title").ifBlank { parsedUrl.host }.take(MAX_TITLE_LENGTH),
            url = url.take(MAX_URL_LENGTH),
            description = snippet(result),
          )
        )
        if (size >= maxResults) break
      }
    }
  }

  private fun toKeywordQuery(query: String): String {
    val words =
      query.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length > 1 }
    val keywords = words.filterNot { it in COMMON_QUERY_WORDS }.take(6)
    val selectedWords = if (keywords.size >= 3) keywords else words.take(6)
    return selectedWords.joinToString(" ").ifBlank { query.take(MAX_QUERY_LENGTH) }
  }

  private data class McpResponse(
    val body: String,
    val sessionId: String?,
  )

  companion object {
    const val KEENABLE_SEARCH_URL = "https://api.keenable.ai/v1/search/public"
    const val PARALLEL_MCP_URL = "https://mcp.parallel.ai/mcp"
    const val MAX_QUERY_LENGTH = 400
    const val MAX_RESULTS = 5

    private const val APP_TITLE = "ShellPilot Android"
    private const val CLIENT_VERSION = "1.0"
    private const val JSON_RPC_VERSION = "2.0"
    private const val MCP_PROTOCOL_VERSION = "2025-03-26"
    private const val MCP_SESSION_HEADER = "Mcp-Session-Id"
    private const val MCP_PROTOCOL_HEADER = "MCP-Protocol-Version"
    private const val PARALLEL_SEARCH_TOOL = "web_search"
    private const val INITIALIZE_REQUEST_ID = 1
    private const val SEARCH_REQUEST_ID = 2
    private const val SNIPPET_MAX_LENGTH = 500
    private const val MAX_TITLE_LENGTH = 240
    private const val MAX_URL_LENGTH = 2_048
    private const val MAX_FIELD_LENGTH = 1_200
    private const val MAX_RESPONSE_BYTES = 524_288L
    private const val USER_AGENT = "ShellPilot-Android/1.0"
    private const val KEENABLE_TIMEOUT_SECONDS = 8L
    private const val PARALLEL_TIMEOUT_SECONDS = 12L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val COMMON_QUERY_WORDS =
      setOf(
        "a", "an", "and", "are", "as", "at", "be", "by", "can", "does", "for", "from",
        "how", "in", "is", "it", "latest", "me", "of", "on", "or", "please", "the", "to",
        "what", "when", "where", "which", "who", "with",
      )

    private fun defaultClient(timeoutSeconds: Long): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
  }
}
