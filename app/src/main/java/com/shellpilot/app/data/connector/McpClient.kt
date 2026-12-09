package com.shellpilot.app.data.connector

import com.shellpilot.app.domain.model.ConnectorToolSchema
import com.shellpilot.app.domain.model.McpTransport
import com.shellpilot.app.domain.model.RiskLevel
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class McpHandshakeResult(
  val serverName: String,
  val protocolVersion: String,
  val tools: List<ConnectorToolSchema>,
)

data class McpToolCallResult(
  val success: Boolean,
  val outputText: String,
  val rawJson: String,
)

/**
 * Lightweight MCP (Model Context Protocol) JSON-RPC 2.0 client supporting:
 * - HTTP / SSE endpoints (`initialize`, `notifications/initialized`, `tools/list`, `tools/call`)
 * - Local TCP socket probe (e.g. `tcp://127.0.0.1:9876` for Blender MCP)
 * - Local `stdio` subprocess execution (`ProcessBuilder`)
 */
class McpClient(
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(8, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val requestIdCounter = AtomicInteger(1)

  suspend fun initializeAndDiscoverTools(
    transport: McpTransport,
    url: String?,
    command: String?,
    args: List<String>,
    envVars: Map<String, String>,
  ): Result<McpHandshakeResult> =
    withContext(ioDispatcher) {
      runCatching {
        when (transport) {
          McpTransport.SSE_HTTP -> {
            val cleanUrl = url?.trim()?.takeIf { it.isNotBlank() }
              ?: throw IllegalArgumentException("HTTP/SSE MCP URL is required.")
            require(
              cleanUrl.startsWith("https://") ||
                cleanUrl.startsWith("http://localhost") ||
                cleanUrl.startsWith("http://127.0.0.1")
            ) {
              "MCP HTTP URL must use HTTPS (or http://localhost for local servers)."
            }
            val headers = buildAuthHeaders(envVars)
            val initResp =
              postJsonRpc(
                url = cleanUrl,
                headers = headers,
                method = "initialize",
                params =
                  JSONObject()
                    .put("protocolVersion", MCP_PROTOCOL_VERSION)
                    .put("capabilities", JSONObject())
                    .put(
                      "clientInfo",
                      JSONObject().put("name", "ShellPilot").put("version", "1.0.6"),
                    ),
              )
            val resultObj = initResp.optJSONObject("result") ?: JSONObject()
            val serverInfo = resultObj.optJSONObject("serverInfo")
            val serverName = serverInfo?.optString("name")?.takeIf { it.isNotBlank() } ?: "MCP Server"
            val protocol = resultObj.optString("protocolVersion", MCP_PROTOCOL_VERSION)

            // Best-effort initialized notification
            runCatching {
              postJsonRpcNotification(cleanUrl, headers, "notifications/initialized", JSONObject())
            }

            val listResp = postJsonRpc(cleanUrl, headers, "tools/list", JSONObject())
            val tools = parseToolsList(listResp.optJSONObject("result")?.optJSONArray("tools"))
            McpHandshakeResult(
              serverName = serverName,
              protocolVersion = protocol,
              tools = tools,
            )
          }

          McpTransport.STDIO -> {
            val cleanUrl = url?.trim().orEmpty()
            if (cleanUrl.startsWith("tcp://")) {
              val hostPort = cleanUrl.removePrefix("tcp://").split(":")
              val host = hostPort.getOrNull(0)?.ifBlank { "127.0.0.1" } ?: "127.0.0.1"
              val port = hostPort.getOrNull(1)?.toIntOrNull() ?: 9876
              probeTcpSocket(host, port)
              return@runCatching McpHandshakeResult(
                serverName = "$host:$port",
                protocolVersion = MCP_PROTOCOL_VERSION,
                tools = emptyList(),
              )
            }
            val bin = command?.trim()?.takeIf { it.isNotBlank() }
              ?: throw IllegalArgumentException("stdio command is required.")
            runStdioHandshake(bin, args, envVars)
          }
        }
      }
    }

  suspend fun callTool(
    transport: McpTransport,
    url: String?,
    command: String?,
    args: List<String>,
    envVars: Map<String, String>,
    toolName: String,
    argumentsJson: String,
  ): Result<McpToolCallResult> =
    withContext(ioDispatcher) {
      runCatching {
        val argsObj = runCatching { JSONObject(argumentsJson) }.getOrElse { JSONObject() }
        when (transport) {
          McpTransport.SSE_HTTP -> {
            val cleanUrl = url?.trim()?.takeIf { it.isNotBlank() }
              ?: throw IllegalArgumentException("MCP endpoint URL is missing.")
            val headers = buildAuthHeaders(envVars)
            val rpcResp =
              postJsonRpc(
                url = cleanUrl,
                headers = headers,
                method = "tools/call",
                params =
                  JSONObject()
                    .put("name", toolName)
                    .put("arguments", argsObj),
              )
            parseToolCallResponse(rpcResp)
          }

          McpTransport.STDIO -> {
            val cleanUrl = url?.trim().orEmpty()
            if (cleanUrl.startsWith("tcp://")) {
              val hostPort = cleanUrl.removePrefix("tcp://").split(":")
              val host = hostPort.getOrNull(0)?.ifBlank { "127.0.0.1" } ?: "127.0.0.1"
              val port = hostPort.getOrNull(1)?.toIntOrNull() ?: 9876
              callTcpJsonCommand(host, port, toolName, argsObj)
            } else {
              val bin = command?.trim()?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("MCP stdio command is missing.")
              runStdioToolCall(bin, args, envVars, toolName, argsObj)
            }
          }
        }
      }
    }

  fun probeTcpSocket(host: String, port: Int, timeoutMs: Int = 900) {
    Socket().use { socket ->
      socket.connect(InetSocketAddress(host, port), timeoutMs)
    }
  }

  private fun callTcpJsonCommand(
    host: String,
    port: Int,
    toolName: String,
    argsObj: JSONObject,
  ): McpToolCallResult {
    Socket().use { socket ->
      socket.connect(InetSocketAddress(host, port), 1_500)
      socket.soTimeout = 10_000
      val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8))
      val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
      val payload =
        JSONObject()
          .put("type", toolName)
          .put("params", argsObj)
          .toString()
      writer.write(payload)
      writer.newLine()
      writer.flush()
      val rawLine = reader.readLine().orEmpty()
      val parsed = runCatching { JSONObject(rawLine) }.getOrNull()
      val isErr = parsed?.optString("status") == "error" || parsed?.has("error") == true
      val text =
        parsed?.optString("message")?.takeIf { it.isNotBlank() }
          ?: parsed?.optJSONObject("result")?.toString()
          ?: rawLine.ifBlank { "Executed $toolName via $host:$port." }
      return McpToolCallResult(
        success = !isErr,
        outputText = text,
        rawJson = rawLine.ifBlank { JSONObject().put("status", "ok").toString() },
      )
    }
  }

  private fun postJsonRpc(
    url: String,
    headers: Map<String, String>,
    method: String,
    params: JSONObject,
  ): JSONObject {
    val reqBody =
      JSONObject()
        .put("jsonrpc", "2.0")
        .put("id", requestIdCounter.getAndIncrement())
        .put("method", method)
        .put("params", params)
        .toString()
    val builder =
      Request.Builder()
        .url(url)
        .header("Accept", "application/json, text/event-stream")
        .header("Content-Type", "application/json")
        .header("User-Agent", "ShellPilot-MCP/1.0")
        .post(reqBody.toRequestBody(JSON_MEDIA_TYPE))
    headers.forEach { (k, v) -> builder.header(k, v) }

    return okHttpClient.newCall(builder.build()).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw IllegalStateException("MCP HTTP ${resp.code}: ${raw.take(200).ifBlank { resp.message }}")
      }
      val jsonObj = extractJsonFromHttpOrSse(raw)
      if (jsonObj.has("error")) {
        val err = jsonObj.opt("error")
        val msg =
          (err as? JSONObject)?.optString("message")?.takeIf { it.isNotBlank() }
            ?: err?.toString()
            ?: "Unknown MCP JSON-RPC error"
        throw IllegalStateException(msg)
      }
      jsonObj
    }
  }

  private fun postJsonRpcNotification(
    url: String,
    headers: Map<String, String>,
    method: String,
    params: JSONObject,
  ) {
    val reqBody =
      JSONObject()
        .put("jsonrpc", "2.0")
        .put("method", method)
        .put("params", params)
        .toString()
    val builder =
      Request.Builder()
        .url(url)
        .header("Accept", "application/json, text/event-stream")
        .header("Content-Type", "application/json")
        .post(reqBody.toRequestBody(JSON_MEDIA_TYPE))
    headers.forEach { (k, v) -> builder.header(k, v) }
    okHttpClient.newCall(builder.build()).execute().close()
  }

  private fun runStdioHandshake(
    command: String,
    args: List<String>,
    envVars: Map<String, String>,
  ): McpHandshakeResult {
    val pb = ProcessBuilder(listOf(command) + args)
    pb.environment().putAll(envVars)
    val process =
      try {
        pb.start()
      } catch (e: Exception) {
        throw IllegalStateException(
          "Could not start stdio MCP command '$command': ${e.message ?: "Executable not found on device"}",
          e,
        )
      }
    try {
      val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
      val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))
      val initId = requestIdCounter.getAndIncrement()
      val initReq =
        JSONObject()
          .put("jsonrpc", "2.0")
          .put("id", initId)
          .put("method", "initialize")
          .put(
            "params",
            JSONObject()
              .put("protocolVersion", MCP_PROTOCOL_VERSION)
              .put("capabilities", JSONObject())
              .put("clientInfo", JSONObject().put("name", "ShellPilot").put("version", "1.0.6")),
          )
      writer.write(initReq.toString())
      writer.newLine()
      writer.flush()

      val initLine = reader.readLine()
        ?: throw IllegalStateException("MCP stdio server '$command' exited before responding to initialize.")
      val initJson = JSONObject(initLine)
      val serverName =
        initJson.optJSONObject("result")?.optJSONObject("serverInfo")?.optString("name")
          ?.takeIf { it.isNotBlank() } ?: command
      val protocol =
        initJson.optJSONObject("result")?.optString("protocolVersion", MCP_PROTOCOL_VERSION)
          ?: MCP_PROTOCOL_VERSION

      val listId = requestIdCounter.getAndIncrement()
      val listReq =
        JSONObject()
          .put("jsonrpc", "2.0")
          .put("id", listId)
          .put("method", "tools/list")
          .put("params", JSONObject())
      writer.write(listReq.toString())
      writer.newLine()
      writer.flush()

      val listLine = reader.readLine() ?: "{}"
      val listJson = runCatching { JSONObject(listLine) }.getOrElse { JSONObject() }
      val tools = parseToolsList(listJson.optJSONObject("result")?.optJSONArray("tools"))
      return McpHandshakeResult(
        serverName = serverName,
        protocolVersion = protocol,
        tools = tools,
      )
    } finally {
      process.destroy()
    }
  }

  private fun runStdioToolCall(
    command: String,
    args: List<String>,
    envVars: Map<String, String>,
    toolName: String,
    argsObj: JSONObject,
  ): McpToolCallResult {
    val pb = ProcessBuilder(listOf(command) + args)
    pb.environment().putAll(envVars)
    val process =
      try {
        pb.start()
      } catch (e: Exception) {
        throw IllegalStateException(
          "Could not start stdio MCP command '$command': ${e.message ?: "Executable not found"}",
          e,
        )
      }
    try {
      val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
      val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))
      val initReq =
        JSONObject()
          .put("jsonrpc", "2.0")
          .put("id", requestIdCounter.getAndIncrement())
          .put("method", "initialize")
          .put(
            "params",
            JSONObject()
              .put("protocolVersion", MCP_PROTOCOL_VERSION)
              .put("capabilities", JSONObject())
              .put("clientInfo", JSONObject().put("name", "ShellPilot").put("version", "1.0.6")),
          )
      writer.write(initReq.toString())
      writer.newLine()
      writer.flush()
      reader.readLine()

      val callReq =
        JSONObject()
          .put("jsonrpc", "2.0")
          .put("id", requestIdCounter.getAndIncrement())
          .put("method", "tools/call")
          .put("params", JSONObject().put("name", toolName).put("arguments", argsObj))
      writer.write(callReq.toString())
      writer.newLine()
      writer.flush()

      val respLine = reader.readLine()
        ?: throw IllegalStateException("MCP stdio server '$command' returned empty response for '$toolName'.")
      return parseToolCallResponse(JSONObject(respLine))
    } finally {
      process.destroy()
    }
  }

  private fun parseToolCallResponse(rpcResp: JSONObject): McpToolCallResult {
    if (rpcResp.has("error")) {
      val errObj = rpcResp.optJSONObject("error")
      val msg = errObj?.optString("message").orEmpty().ifBlank { "MCP tool error" }
      return McpToolCallResult(success = false, outputText = msg, rawJson = rpcResp.toString())
    }
    val result = rpcResp.optJSONObject("result") ?: JSONObject()
    val isError = result.optBoolean("isError", false)
    val contentArr = result.optJSONArray("content")
    val text =
      if (contentArr != null && contentArr.length() > 0) {
        (0 until contentArr.length())
          .mapNotNull { idx -> contentArr.optJSONObject(idx)?.optString("text")?.takeIf { it.isNotBlank() } }
          .joinToString("\n")
          .ifBlank { result.toString() }
      } else {
        result.toString()
      }
    return McpToolCallResult(
      success = !isError,
      outputText = text,
      rawJson = rpcResp.toString(),
    )
  }

  private fun buildAuthHeaders(envVars: Map<String, String>): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    val bearer =
      envVars["GITHUB_PERSONAL_ACCESS_TOKEN"]
        ?: envVars["SUPABASE_ACCESS_TOKEN"]
        ?: envVars["API_KEY"]
        ?: envVars["AUTH_TOKEN"]
        ?: envVars["BEARER_TOKEN"]
        ?: envVars.entries.firstOrNull { (k, v) ->
          v.isNotBlank() && (k.contains("TOKEN", ignoreCase = true) || k.contains("KEY", ignoreCase = true))
        }?.value
    if (!bearer.isNullOrBlank()) {
      headers["Authorization"] = "Bearer $bearer"
    }
    return headers
  }

  private fun extractJsonFromHttpOrSse(raw: String): JSONObject {
    val trimmed = raw.trim()
    if (trimmed.startsWith("{")) {
      return runCatching { JSONObject(trimmed) }.getOrElse { JSONObject() }
    }
    val dataLines =
      trimmed.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("data:") }
        .map { it.removePrefix("data:").trim() }
        .filter { it.startsWith("{") }
        .toList()
    for (line in dataLines.asReversed()) {
      val parsed = runCatching { JSONObject(line) }.getOrNull()
      if (parsed != null) return parsed
    }
    return JSONObject()
  }

  private fun parseToolsList(arr: JSONArray?): List<ConnectorToolSchema> {
    if (arr == null) return emptyList()
    return buildList(arr.length()) {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val name = obj.optString("name").trim()
        if (name.isEmpty()) continue
        val description = obj.optString("description", "MCP tool $name").trim()
        val inputSchema = obj.optJSONObject("inputSchema")?.toString()
          ?: """{"type":"object","properties":{}}"""
        val lowerName = name.lowercase()
        val risk =
          when {
            lowerName.startsWith("get_") ||
              lowerName.startsWith("list_") ||
              lowerName.startsWith("read_") ||
              lowerName.contains("_get_") ||
              lowerName.contains("_list_") ||
              lowerName.contains("_read_") ||
              lowerName.contains("inspect") ||
              lowerName.contains("status") -> RiskLevel.READ
            lowerName.contains("exec") || lowerName.contains("bpy") || lowerName.contains("run") ->
              RiskLevel.SYSTEM_EXEC
            else -> RiskLevel.WRITE
          }
        add(
          ConnectorToolSchema(
            name = name,
            description = description,
            inputSchemaJson = inputSchema,
            riskLevel = risk,
          )
        )
      }
    }
  }

  companion object {
    const val MCP_PROTOCOL_VERSION = "2024-11-05"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
