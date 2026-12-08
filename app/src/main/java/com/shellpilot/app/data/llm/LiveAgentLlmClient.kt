package com.shellpilot.app.data.llm

import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.LlmTurnResponse
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Multi-provider live HTTPS streaming SSE LLM client supporting Google Gemini,
 * Anthropic Claude, and OpenAI-compatible endpoints using BYOK keys from [KeyVaultRepository].
 */
class LiveAgentLlmClient(
  private val keyVault: KeyVaultRepository,
  private val fileRepository: WorkspaceFileRepository,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(90, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val baseUrlOverride: String? = null,
) : AgentLlmClient {

  private val callCounter = AtomicInteger(500)

  override suspend fun isConfigured(): Boolean {
    val providers = keyVault.observeProviderConfigs().value
    val selection = keyVault.observeChatModelSelection().value
    val legacyConfig = keyVault.observeLlmConfig().value

    return when (selection) {
      is ChatModelSelection.GlobalAuto ->
        providers.any { it.isKeyConfigured } ||
          !keyVault.readSecret(legacyConfig.activeProvider.slotAlias).isNullOrBlank()
      is ChatModelSelection.ProviderAuto ->
        providers.firstOrNull { it.providerId == selection.providerId }?.isKeyConfigured == true
      is ChatModelSelection.SpecificModel ->
        providers.firstOrNull { it.providerId == selection.providerId }?.isKeyConfigured == true ||
          !keyVault.readSecret(legacyConfig.activeProvider.slotAlias).isNullOrBlank()
    }
  }

  override suspend fun testConnection(): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val config = keyVault.observeLlmConfig().value
        val apiKey =
          keyVault.readSecret(config.activeProvider.slotAlias)
            ?: throw IllegalStateException(
              "No BYOK key bound for ${config.activeProvider.displayName}. Store a key first."
            )
        val baseUrl = resolveValidatedBaseUrl(config)
        val modelId = config.modelId.ifBlank { config.activeProvider.defaultModel }
        val request = buildModelPingRequest(config.activeProvider, baseUrl, apiKey, modelId)

        executeCancellable(request) { response ->
          if (!response.isSuccessful) {
            val errBody = response.body?.string().orEmpty().take(240)
            throw IllegalStateException("HTTP ${response.code}: $errBody")
          }
          "Verified ${config.activeProvider.displayName} ($modelId) · HTTP ${response.code}"
        }
      }
    }

  override suspend fun testProviderKey(
    protocol: LlmProviderType,
    baseUrl: String,
    apiKey: String,
    fallbackModel: String,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "Enter an API key to test." }
        val effectiveBase =
          ProviderModelRouter.resolveValidatedUrl(
            baseUrlOverride?.takeIf { it.isNotBlank() } ?: baseUrl
          )
        val modelsRequest = buildModelsListRequest(protocol, effectiveBase, cleanKey)

        executeCancellable(modelsRequest) { response ->
          when {
            response.isSuccessful -> {
              "API key verified · HTTP ${response.code}"
            }
            response.code == 401 || response.code == 403 -> {
              val err = response.body?.string().orEmpty().take(200)
              throw IllegalStateException("Authentication failed (HTTP ${response.code}): $err")
            }
            response.code == 404 || response.code == 405 -> {
              val pingModel = fallbackModel.ifBlank { protocol.defaultModel }
              val pingReq = buildModelPingRequest(protocol, effectiveBase, cleanKey, pingModel)
              executeCancellable(pingReq) { pingResp ->
                if (!pingResp.isSuccessful) {
                  val err = pingResp.body?.string().orEmpty().take(200)
                  throw IllegalStateException("HTTP ${pingResp.code}: $err")
                }
                "API key verified ($pingModel) · HTTP ${pingResp.code}"
              }
            }
            else -> {
              val err = response.body?.string().orEmpty().take(200)
              throw IllegalStateException("HTTP ${response.code}: $err")
            }
          }
        }
      }
    }

  override suspend fun fetchProviderModels(
    provider: SavedProviderConfig,
  ): Result<List<ProviderModelInfo>> =
    withContext(ioDispatcher) {
      runCatching {
        val keys = ProviderModelRouter.resolveOrderedKeys(provider, keyVault)
        if (keys.isEmpty()) {
          throw IllegalStateException("Save an API key for ${provider.displayName} first.")
        }
        val effectiveBase =
          ProviderModelRouter.resolveValidatedUrl(
            baseUrlOverride?.takeIf { it.isNotBlank() } ?: provider.baseUrl
          )

        var lastError: Throwable? = null
        for ((_, apiKey) in keys) {
          val request = buildModelsListRequest(provider.protocol, effectiveBase, apiKey)
          val result =
            runCatching {
              executeCancellable(request) { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                  if (
                    (response.code == 404 || response.code == 405) &&
                      (provider.providerId == "perplexity" || effectiveBase.contains("perplexity.ai"))
                  ) {
                    return@executeCancellable ProviderModelRouter.perplexityFallbackModels()
                  }
                  throw IllegalStateException("HTTP ${response.code}: ${body.take(220)}")
                }
                val parsed =
                  ProviderModelRouter.parseModelsResponse(
                    protocol = provider.protocol,
                    body = body,
                    providerId = provider.providerId,
                  )
                if (parsed.isEmpty()) {
                  throw IllegalStateException("No models returned by ${provider.displayName} /models.")
                }
                parsed
              }
            }
          if (result.isSuccess) {
            return@runCatching result.getOrThrow()
          } else {
            val err = result.exceptionOrNull()
            if (err is CancellationException) throw err
            lastError = err
          }
        }
        throw (lastError ?: IllegalStateException("Failed to fetch models for ${provider.displayName}."))
      }
    }

  override suspend fun testSingleModel(
    provider: SavedProviderConfig,
    modelId: String,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanModel = modelId.trim()
        require(cleanModel.isNotEmpty()) { "Model ID cannot be blank." }
        val keys = ProviderModelRouter.resolveOrderedKeys(provider, keyVault)
        if (keys.isEmpty()) {
          throw IllegalStateException("Save an API key for ${provider.displayName} first.")
        }
        val effectiveBase =
          ProviderModelRouter.resolveValidatedUrl(
            baseUrlOverride?.takeIf { it.isNotBlank() } ?: provider.baseUrl
          )

        var lastError: Throwable? = null
        for ((_, apiKey) in keys) {
          val request = buildModelPingRequest(provider.protocol, effectiveBase, apiKey, cleanModel)
          val result =
            runCatching {
              executeCancellable(request) { response ->
                if (!response.isSuccessful) {
                  val err = response.body?.string().orEmpty().take(220)
                  throw IllegalStateException("HTTP ${response.code}: $err")
                }
                "Verified $cleanModel · HTTP ${response.code}"
              }
            }
          if (result.isSuccess) {
            return@runCatching result.getOrThrow()
          } else {
            val err = result.exceptionOrNull()
            if (err is CancellationException) throw err
            lastError = err
          }
        }
        throw (lastError ?: IllegalStateException("Model ping failed for $cleanModel."))
      }
    }

  override suspend fun planNextTurn(
    project: ProjectContext,
    conversation: List<AgentMessage>,
    workspaceFiles: List<String>,
    mode: AgentMode,
    effort: AgentEffort,
    onTokenDelta: (String) -> Unit,
  ): Result<LlmTurnResponse> =
    withContext(ioDispatcher) {
      runCatching {
        val candidates =
          ProviderModelRouter.resolveCandidates(
            keyVault = keyVault,
            conversation = conversation,
            baseUrlOverride = baseUrlOverride,
          )
        if (candidates.isEmpty()) {
          val activeConfig = keyVault.observeLlmConfig().value
          throw IllegalStateException(
            "No BYOK key configured for ${activeConfig.activeProvider.displayName}. Open Keys Vault to bind a key."
          )
        }

        val systemPrompt = buildSystemPrompt(project, workspaceFiles, mode, effort)
        val turns = buildNormalizedTurns(conversation)

        var lastError: Throwable? = null
        var winningCandidate: RoutedCandidate? = null
        var winningRaw: RawLlmResult? = null

        for (candidate in candidates) {
          currentCoroutineContext().ensureActive()
          val streamedInAttempt = StringBuilder()
          val attemptResult =
            try {
              val raw =
                when (candidate.provider.protocol) {
                  LlmProviderType.GEMINI ->
                    callGeminiSse(
                      baseUrl = candidate.baseUrl,
                      modelId = candidate.modelId,
                      apiKey = candidate.apiKey,
                      systemPrompt = systemPrompt,
                      turns = turns,
                      mode = mode,
                      onTokenDelta = { delta ->
                        streamedInAttempt.append(delta)
                        onTokenDelta(delta)
                      },
                    )

                  LlmProviderType.ANTHROPIC ->
                    callAnthropicSse(
                      baseUrl = candidate.baseUrl,
                      modelId = candidate.modelId,
                      apiKey = candidate.apiKey,
                      systemPrompt = systemPrompt,
                      turns = turns,
                      mode = mode,
                      onTokenDelta = { delta ->
                        streamedInAttempt.append(delta)
                        onTokenDelta(delta)
                      },
                    )

                  LlmProviderType.OPENAI_COMPATIBLE ->
                    callOpenAiSse(
                      baseUrl = candidate.baseUrl,
                      modelId = candidate.modelId,
                      apiKey = candidate.apiKey,
                      systemPrompt = systemPrompt,
                      turns = turns,
                      mode = mode,
                      onTokenDelta = { delta ->
                        streamedInAttempt.append(delta)
                        onTokenDelta(delta)
                      },
                    )
                }
              Result.success(raw)
            } catch (ce: CancellationException) {
              throw ce
            } catch (t: Throwable) {
              Result.failure(t)
            }

          if (attemptResult.isSuccess) {
            winningCandidate = candidate
            winningRaw = attemptResult.getOrThrow()
            break
          } else {
            lastError = attemptResult.exceptionOrNull()
            // Do not fail over after partial output was already emitted to the user stream
            if (streamedInAttempt.isNotEmpty()) {
              throw lastError ?: IllegalStateException("Streaming failed mid-response.")
            }
          }
        }

        val resolvedCandidate =
          winningCandidate
            ?: throw (lastError ?: IllegalStateException("All routed LLM providers failed."))
        val rawResult = winningRaw!!

        val materializedCalls =
          rawResult.toolCalls.map { raw -> materializeToolCall(project, raw) }

        LlmTurnResponse(
          assistantMessage = rawResult.text.trim(),
          toolCalls = materializedCalls,
          providerUsed = resolvedCandidate.provider.protocol,
          modelUsed = resolvedCandidate.modelId,
        )
      }
    }

  private fun buildModelsListRequest(
    protocol: LlmProviderType,
    baseUrl: String,
    apiKey: String,
  ): Request {
    val url = ProviderModelRouter.modelsEndpointUrl(protocol, baseUrl)
    val builder = Request.Builder().url(url).get()
    return when (protocol) {
      LlmProviderType.GEMINI -> builder.header("x-goog-api-key", apiKey).build()
      LlmProviderType.ANTHROPIC ->
        builder
          .header("x-api-key", apiKey)
          .header("anthropic-version", "2023-06-01")
          .build()
      LlmProviderType.OPENAI_COMPATIBLE ->
        builder.header("Authorization", "Bearer $apiKey").build()
    }
  }

  private fun buildModelPingRequest(
    protocol: LlmProviderType,
    baseUrl: String,
    apiKey: String,
    modelId: String,
  ): Request =
    when (protocol) {
      LlmProviderType.GEMINI -> {
        val payload =
          JSONObject().apply {
            put(
              "contents",
              JSONArray().put(
                JSONObject().apply {
                  put("role", "user")
                  put("parts", JSONArray().put(JSONObject().put("text", "hello")))
                }
              ),
            )
            put("generationConfig", JSONObject().put("maxOutputTokens", 1))
          }
        Request.Builder()
          .url("$baseUrl/v1beta/models/$modelId:generateContent")
          .header("x-goog-api-key", apiKey)
          .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
          .build()
      }

      LlmProviderType.ANTHROPIC -> {
        val payload =
          JSONObject().apply {
            put("model", modelId)
            put("max_tokens", 1)
            put(
              "messages",
              JSONArray().put(JSONObject().put("role", "user").put("content", "hello")),
            )
          }
        Request.Builder()
          .url("$baseUrl/v1/messages")
          .header("x-api-key", apiKey)
          .header("anthropic-version", "2023-06-01")
          .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
          .build()
      }

      LlmProviderType.OPENAI_COMPATIBLE -> {
        val chatUrl = ProviderModelRouter.chatCompletionsUrl(baseUrl)
        val payload =
          JSONObject().apply {
            put("model", modelId)
            put("max_tokens", 1)
            put(
              "messages",
              JSONArray().put(JSONObject().put("role", "user").put("content", "hello")),
            )
          }
        Request.Builder()
          .url(chatUrl)
          .header("Authorization", "Bearer $apiKey")
          .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
          .build()
      }
    }

  private suspend fun callGeminiSse(
    baseUrl: String,
    modelId: String,
    apiKey: String,
    systemPrompt: String,
    turns: List<NormalizedTurn>,
    mode: AgentMode,
    onTokenDelta: (String) -> Unit,
  ): RawLlmResult {
    val contents = JSONArray()
    turns.forEach { turn ->
      val role = if (turn.isModel) "model" else "user"
      contents.put(
        JSONObject().apply {
          put("role", role)
          put("parts", JSONArray().put(JSONObject().put("text", turn.text)))
        }
      )
    }

    val payload =
      JSONObject().apply {
        put(
          "systemInstruction",
          JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))),
        )
        put("contents", contents)
        put(
          "tools",
          JSONArray().put(JSONObject().put("functionDeclarations", buildGeminiFunctionDeclarations(mode))),
        )
      }

    val url = "$baseUrl/v1beta/models/$modelId:streamGenerateContent?alt=sse"
    val request =
      Request.Builder()
        .url(url)
        .header("x-goog-api-key", apiKey)
        .header("Accept", "text/event-stream")
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    val textBuilder = StringBuilder()
    val parsedCalls = mutableListOf<RawToolInvocation>()

    streamSseEvents(request) { _, dataLine ->
      if (dataLine == "[DONE]") return@streamSseEvents
      val json = runCatching { JSONObject(dataLine) }.getOrNull() ?: return@streamSseEvents
      val candidates = json.optJSONArray("candidates") ?: return@streamSseEvents
      if (candidates.length() == 0) return@streamSseEvents
      val content = candidates.getJSONObject(0).optJSONObject("content") ?: return@streamSseEvents
      val parts = content.optJSONArray("parts") ?: return@streamSseEvents
      for (i in 0 until parts.length()) {
        val part = parts.getJSONObject(i)
        if (part.has("text")) {
          val delta = part.optString("text")
          if (delta.isNotEmpty()) {
            textBuilder.append(delta)
            onTokenDelta(delta)
          }
        }
        val fnCall = part.optJSONObject("functionCall")
        if (fnCall != null) {
          val name = fnCall.optString("name")
          val args = fnCall.optJSONObject("args") ?: JSONObject()
          if (name.isNotBlank()) {
            parsedCalls.add(RawToolInvocation(name = name, args = args))
          }
        }
      }
    }

    return RawLlmResult(text = textBuilder.toString(), toolCalls = parsedCalls)
  }

  private suspend fun callAnthropicSse(
    baseUrl: String,
    modelId: String,
    apiKey: String,
    systemPrompt: String,
    turns: List<NormalizedTurn>,
    mode: AgentMode,
    onTokenDelta: (String) -> Unit,
  ): RawLlmResult {
    val messages = JSONArray()
    turns.forEach { turn ->
      val role = if (turn.isModel) "assistant" else "user"
      messages.put(JSONObject().put("role", role).put("content", turn.text))
    }

    val payload =
      JSONObject().apply {
        put("model", modelId)
        put("max_tokens", 4096)
        put("stream", true)
        put("system", systemPrompt)
        put("messages", messages)
        put("tools", buildAnthropicTools(mode))
      }

    val request =
      Request.Builder()
        .url("$baseUrl/v1/messages")
        .header("x-api-key", apiKey)
        .header("anthropic-version", "2023-06-01")
        .header("Accept", "text/event-stream")
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    val textBuilder = StringBuilder()
    val parsedCalls = mutableListOf<RawToolInvocation>()
    val activeToolBlocks = mutableMapOf<Int, Pair<String, StringBuilder>>()

    streamSseEvents(request) { _, dataLine ->
      if (dataLine == "[DONE]") return@streamSseEvents
      val json = runCatching { JSONObject(dataLine) }.getOrNull() ?: return@streamSseEvents
      when (json.optString("type")) {
        "content_block_start" -> {
          val index = json.optInt("index", -1)
          val block = json.optJSONObject("content_block") ?: return@streamSseEvents
          if (block.optString("type") == "tool_use" && index >= 0) {
            val name = block.optString("name")
            val initialInput = block.optJSONObject("input")
            val buffer = StringBuilder()
            if (initialInput != null && initialInput.length() > 0) {
              buffer.append(initialInput.toString())
            }
            activeToolBlocks[index] = name to buffer
          }
        }

        "content_block_delta" -> {
          val index = json.optInt("index", -1)
          val delta = json.optJSONObject("delta") ?: return@streamSseEvents
          when (delta.optString("type")) {
            "text_delta" -> {
              val text = delta.optString("text")
              if (text.isNotEmpty()) {
                textBuilder.append(text)
                onTokenDelta(text)
              }
            }
            "input_json_delta" -> {
              val partial = delta.optString("partial_json")
              activeToolBlocks[index]?.second?.append(partial)
            }
          }
        }

        "content_block_stop" -> {
          val index = json.optInt("index", -1)
          val entry = activeToolBlocks.remove(index) ?: return@streamSseEvents
          val argsJson =
            runCatching { JSONObject(entry.second.toString().ifBlank { "{}" }) }
              .getOrDefault(JSONObject())
          if (entry.first.isNotBlank()) {
            parsedCalls.add(RawToolInvocation(name = entry.first, args = argsJson))
          }
        }
      }
    }

    activeToolBlocks.values.forEach { (name, buf) ->
      if (name.isNotBlank()) {
        val argsJson =
          runCatching { JSONObject(buf.toString().ifBlank { "{}" }) }.getOrDefault(JSONObject())
        parsedCalls.add(RawToolInvocation(name = name, args = argsJson))
      }
    }

    return RawLlmResult(text = textBuilder.toString(), toolCalls = parsedCalls)
  }

  private suspend fun callOpenAiSse(
    baseUrl: String,
    modelId: String,
    apiKey: String,
    systemPrompt: String,
    turns: List<NormalizedTurn>,
    mode: AgentMode,
    onTokenDelta: (String) -> Unit,
  ): RawLlmResult {
    val messages = JSONArray()
    messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
    turns.forEach { turn ->
      val role = if (turn.isModel) "assistant" else "user"
      messages.put(JSONObject().put("role", role).put("content", turn.text))
    }

    val payload =
      JSONObject().apply {
        put("model", modelId)
        put("stream", true)
        put("messages", messages)
        put("tools", buildOpenAiTools(mode))
      }

    val chatUrl =
      if (baseUrl.endsWith("/chat/completions")) baseUrl
      else "$baseUrl/chat/completions"

    val request =
      Request.Builder()
        .url(chatUrl)
        .header("Authorization", "Bearer $apiKey")
        .header("Accept", "text/event-stream")
        .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
        .build()

    val textBuilder = StringBuilder()
    val toolBuffers = linkedMapOf<Int, Pair<StringBuilder, StringBuilder>>()

    streamSseEvents(request) { _, dataLine ->
      if (dataLine == "[DONE]") return@streamSseEvents
      val json = runCatching { JSONObject(dataLine) }.getOrNull() ?: return@streamSseEvents
      val choices = json.optJSONArray("choices") ?: return@streamSseEvents
      if (choices.length() == 0) return@streamSseEvents
      val delta = choices.getJSONObject(0).optJSONObject("delta") ?: return@streamSseEvents

      val content = delta.optString("content", "")
      if (content.isNotEmpty() && content != "null") {
        textBuilder.append(content)
        onTokenDelta(content)
      }

      val toolCalls = delta.optJSONArray("tool_calls")
      if (toolCalls != null) {
        for (i in 0 until toolCalls.length()) {
          val tc = toolCalls.getJSONObject(i)
          val idx = tc.optInt("index", i)
          val entry = toolBuffers.getOrPut(idx) { StringBuilder() to StringBuilder() }
          val fn = tc.optJSONObject("function")
          if (fn != null) {
            val fnName = fn.optString("name", "")
            if (fnName.isNotEmpty()) entry.first.append(fnName)
            val fnArgs = fn.optString("arguments", "")
            if (fnArgs.isNotEmpty()) entry.second.append(fnArgs)
          }
        }
      }
    }

    val parsedCalls =
      toolBuffers.values.mapNotNull { (nameBuf, argsBuf) ->
        val name = nameBuf.toString().trim()
        if (name.isEmpty()) return@mapNotNull null
        val args =
          runCatching { JSONObject(argsBuf.toString().ifBlank { "{}" }) }
            .getOrDefault(JSONObject())
        RawToolInvocation(name = name, args = args)
      }

    return RawLlmResult(text = textBuilder.toString(), toolCalls = parsedCalls)
  }

  private suspend fun <T> executeCancellable(
    request: Request,
    block: suspend (okhttp3.Response) -> T,
  ): T {
    val call = okHttpClient.newCall(request)
    val registration = currentCoroutineContext()[Job]?.invokeOnCompletion { call.cancel() }
    return try {
      call.execute().use { response -> block(response) }
    } finally {
      registration?.dispose()
    }
  }

  private suspend fun streamSseEvents(
    request: Request,
    onEvent: (eventName: String?, data: String) -> Unit,
  ) {
    executeCancellable(request) { response ->
      if (!response.isSuccessful) {
        val errBody = response.body?.string().orEmpty().take(300)
        throw IllegalStateException("LLM HTTP ${response.code}: $errBody")
      }
      val stream = response.body?.byteStream() ?: return@executeCancellable
      BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
        var currentEvent: String? = null
        val dataLines = mutableListOf<String>()

        while (true) {
          currentCoroutineContext().ensureActive()
          val line = reader.readLine() ?: break
          when {
            line.isBlank() -> {
              if (dataLines.isNotEmpty()) {
                onEvent(currentEvent, dataLines.joinToString("\n"))
                dataLines.clear()
                currentEvent = null
              }
            }
            line.startsWith("event:") -> {
              currentEvent = line.removePrefix("event:").trim()
            }
            line.startsWith("data:") -> {
              dataLines.add(line.removePrefix("data:").trim())
            }
          }
        }

        if (dataLines.isNotEmpty()) {
          onEvent(currentEvent, dataLines.joinToString("\n"))
        }
      }
    }
  }

  /**
   * Normalizes app chat messages into strict alternating user/model turns required by
   * Gemini and Anthropic APIs: filters local system banners, converts tool observation blocks
   * into user-role observations, merges adjacent same-role entries, and ensures turn 0 is user.
   */
  internal fun buildNormalizedTurns(conversation: List<AgentMessage>): List<NormalizedTurn> {
    val rawTurns = mutableListOf<NormalizedTurn>()
    conversation
      .filterNot { msg ->
        msg.id.startsWith("welcome-") ||
          msg.id.startsWith("ready-") ||
          msg.id.startsWith("abort-") ||
          msg.id.startsWith("err-") ||
          msg.id.startsWith("llm_err-")
      }
      .takeLast(18)
      .forEach { msg ->
        if (!msg.isAgent) {
          if (msg.body.isNotBlank()) {
            rawTurns.add(NormalizedTurn(isModel = false, text = msg.body.trim()))
          }
        } else {
          if (msg.toolResults.isNotEmpty()) {
            val obs =
              buildString {
                if (msg.toolCalls.isNotEmpty()) {
                  append("Tool calls:\n")
                  msg.toolCalls.forEach { tc -> append("- ${tc.schemaPayloadJson}\n") }
                }
                append("[Tool Observations]:\n")
                msg.toolResults.forEach { res ->
                  append("- ${res.toolName} (success=${res.success}): ${res.jsonPayload.take(4500)}\n")
                }
              }.trim()
            if (obs.isNotBlank()) {
              rawTurns.add(NormalizedTurn(isModel = false, text = obs))
            }
          } else if (msg.body.isNotBlank()) {
            rawTurns.add(NormalizedTurn(isModel = true, text = msg.body.trim()))
          }
        }
      }

    val merged = mutableListOf<NormalizedTurn>()
    for (turn in rawTurns) {
      val prev = merged.lastOrNull()
      if (prev != null && prev.isModel == turn.isModel) {
        merged[merged.lastIndex] = prev.copy(text = "${prev.text}\n\n${turn.text}")
      } else {
        merged.add(turn)
      }
    }

    while (merged.isNotEmpty() && merged.first().isModel) {
      merged.removeAt(0)
    }

    if (merged.isEmpty()) {
      merged.add(NormalizedTurn(isModel = false, text = "Inspect the active workspace and assist."))
    }
    return merged
  }

  private suspend fun materializeToolCall(
    project: ProjectContext,
    raw: RawToolInvocation,
  ): AgentToolCall {
    val id = "llm-tc-${callCounter.incrementAndGet()}"
    val args = raw.args
    return when (raw.name) {
      "read_file" ->
        AgentToolCall.ReadFile(
          id = id,
          path = args.optString("path", "README.md"),
          startLine = if (args.has("start_line")) args.optInt("start_line") else null,
          endLine = if (args.has("end_line")) args.optInt("end_line") else null,
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        )

      "list_dir" ->
        AgentToolCall.ListDir(
          id = id,
          path = args.optString("path", ".").ifBlank { "." },
          depth = args.optInt("depth", 3).coerceIn(1, 6),
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        )

      "query_market_snapshot" -> {
        val symsArray = args.optJSONArray("symbols")
        val csv = args.optString("symbols_csv", "")
        val symbols =
          when {
            symsArray != null && symsArray.length() > 0 ->
              (0 until symsArray.length())
                .mapNotNull { symsArray.optString(it).trim().takeIf { s -> s.isNotEmpty() } }
            csv.isNotBlank() ->
              csv.split(',').mapNotNull { it.trim().takeIf { s -> s.isNotEmpty() } }
            else -> listOf("BTC-USD", "ETH-USD", "SOL-USD")
          }
        AgentToolCall.QueryMarketSnapshot(
          id = id,
          symbols = symbols,
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        )
      }

      "write_file" -> {
        val path = args.optString("path", "untitled.txt")
        val proposedContent = args.optString("content", "")
        val originalContent = fileRepository.readFile(project.id, path).getOrElse { "" }
        AgentToolCall.WriteFile(
          id = id,
          path = path,
          originalContent = originalContent,
          proposedContent = proposedContent,
          diffPreview = emptyList(),
          summary = args.optString("summary", "Update $path"),
        )
      }

      "delete_file" -> {
        val path = args.optString("path", "")
        val existing = fileRepository.readFile(project.id, path).getOrElse { "" }
        AgentToolCall.DeleteFile(
          id = id,
          path = path,
          reason = args.optString("reason", "Requested by LLM agent"),
          diffPreview = emptyList(),
          originalContent = existing,
        )
      }

      "create_dir" ->
        AgentToolCall.CreateDir(
          id = id,
          path = args.optString("path", "new_dir"),
          reason = args.optString("reason", "Create workspace directory"),
        )

      "run_command" ->
        AgentToolCall.RunCommand(
          id = id,
          command = args.optString("command", args.optString("cmd", "echo ok")),
          workingDir = args.optString("working_dir", project.remotePath),
        )

      "git_sync" -> {
        val actionRaw = args.optString("action", "status").uppercase()
        val action =
          GitSyncAction.entries.firstOrNull { it.name == actionRaw } ?: GitSyncAction.STATUS
        val repo = args.optString("repo", "").ifBlank { project.boundRepoFullName.orEmpty() }
        AgentToolCall.GitSync(
          id = id,
          action = action,
          repoFullName = repo,
          branch = args.optString("branch", project.branch),
          commitMessage = args.optString("commit_message", ""),
        )
      }

      else ->
        AgentToolCall.ListDir(
          id = id,
          path = ".",
          depth = 2,
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        )
    }
  }

  private fun buildSystemPrompt(
    project: ProjectContext,
    workspaceFiles: List<String>,
    mode: AgentMode = AgentMode.BUILD,
    effort: AgentEffort = AgentEffort.MEDIUM,
  ): String {
    val fileList = workspaceFiles.take(40).joinToString("\n") { "  - $it" }
    val repoLine =
      if (!project.boundRepoFullName.isNullOrBlank()) "Bound GitHub repo: ${project.boundRepoFullName}"
      else "Bound GitHub repo: none"
    val skillFiles = workspaceFiles.filter { it.contains("skills/") && it.endsWith("SKILL.md") }
    val skillsSection =
      if (skillFiles.isNotEmpty()) {
        val skillLines =
          skillFiles.joinToString("\n") { "  - ${it.substringBeforeLast("/").substringAfterLast("/")}: $it" }
        """
        Available Project Skills:
        $skillLines
        Use read_file on any skill's SKILL.md to load domain-specific instructions when executing relevant tasks.
        """.trimIndent()
      } else {
        "Skills: If .agents/skills/ or skills/ exist in workspace, read relevant SKILL.md files for domain-specific instructions."
      }
    val modeDirective =
      if (mode == AgentMode.PLAN) {
        """
        ACTIVE MODE: PLAN (Read-Only & Planning)
        - Inspect the codebase with read_file / list_dir / git_sync(status).
        - Do NOT write or modify source code files, do NOT delete files, and do NOT execute shell commands.
        - You may ONLY edit documentation markdown files (e.g., README.md) if explicitly asked.
        - Focus on producing a clear, feasible architecture and step-by-step implementation plan.
        """.trimIndent()
      } else {
        """
        ACTIVE MODE: BUILD (Full Execution)
        - Inspect files first, then implement changes via write_file, create_dir, delete_file, or run_command (subject to operator permission policy).
        """.trimIndent()
      }
    val effortDirective =
      when (effort) {
        AgentEffort.LOW -> "Effort Level: Low — keep analysis concise and direct."
        AgentEffort.MEDIUM -> "Effort Level: Medium — balance thorough inspection and concise implementation."
        AgentEffort.HIGH -> "Effort Level: High — analyze edge cases, dependencies, and verification deeply."
        AgentEffort.EXTRA_HIGH -> "Effort Level: Extra High — perform exhaustive architectural, security, and edge-case reasoning."
      }
    return """
      You are ShellPilot, an autonomous senior mobile software engineering agent.
      Active project: ${project.name} (id=${project.id}, branch=${project.branch}, remotePath=${project.remotePath}).
      $repoLine
      $modeDirective
      $effortDirective

      Workspace files:
      $fileList

      $skillsSection

      Rules:
      1. Inspect files with read_file or list_dir before proposing edits.
      2. Mutating actions (write_file, delete_file, create_dir, run_command, git_sync pull/commit/push) require operator HITL approval.
      3. Keep patches minimal, secure, and strictly scoped inside the workspace. Never invent credentials.
      4. When you create or update web apps (React/Vite/Next.js/HTML), backend APIs (Node/FastAPI/Flask), or scripts, ShellPilot automatically detects the project, starts the dev server in the active sandbox, forwards the port for Live Preview, and hot-reloads on subsequent edits.
      5. When finished, return a concise plain-language summary with no tool calls.
    """.trimIndent()
  }

  private fun resolveValidatedBaseUrl(config: LlmConfig): String {
    val raw =
      (baseUrlOverride?.takeIf { it.isNotBlank() }
        ?: config.customBaseUrl.trim().ifEmpty { config.activeProvider.defaultBaseUrl })
        .trimEnd('/')
    val isAllowedLocalTest =
      raw.startsWith("http://localhost") || raw.startsWith("http://127.0.0.1")
    require(raw.startsWith("https://") || isAllowedLocalTest) {
      "LLM endpoint must use HTTPS."
    }
    return raw
  }

  private fun buildToolSchemas(mode: AgentMode = AgentMode.BUILD): List<ToolSchemaDef> {
    val readOnlyTools =
      listOf(
        ToolSchemaDef(
          name = "list_dir",
          description = "List sanitized files and subdirectories inside the active workspace.",
          properties = mapOf("path" to "string", "depth" to "integer"),
          required = listOf("path"),
        ),
        ToolSchemaDef(
          name = "read_file",
          description = "Read a text file inside the scoped project directory.",
          properties = mapOf("path" to "string", "start_line" to "integer", "end_line" to "integer"),
          required = listOf("path"),
        ),
        ToolSchemaDef(
          name = "query_market_snapshot",
          description = "Query conflated low-latency market telemetry quotes.",
          properties = mapOf("symbols_csv" to "string"),
          required = emptyList(),
        ),
      )

    if (mode == AgentMode.PLAN) {
      return readOnlyTools +
        listOf(
          ToolSchemaDef(
            name = "write_file",
            description = "Update README.md or Markdown documentation files ONLY (source code writes are blocked in Plan mode).",
            properties = mapOf("path" to "string", "content" to "string", "summary" to "string"),
            required = listOf("path", "content", "summary"),
          ),
          ToolSchemaDef(
            name = "git_sync",
            description = "Inspect git status only (pull/commit/push are disabled in Plan mode).",
            properties = mapOf("action" to "string", "repo" to "string", "branch" to "string"),
            required = listOf("action"),
          ),
        )
    }

    return readOnlyTools +
      listOf(
        ToolSchemaDef(
          name = "write_file",
          description = "Propose writing or updating a file (requires HITL approval).",
          properties = mapOf("path" to "string", "content" to "string", "summary" to "string"),
          required = listOf("path", "content", "summary"),
        ),
        ToolSchemaDef(
          name = "delete_file",
          description = "Propose deleting a file inside the workspace (requires HITL approval).",
          properties = mapOf("path" to "string", "reason" to "string"),
          required = listOf("path", "reason"),
        ),
        ToolSchemaDef(
          name = "create_dir",
          description = "Propose creating a subdirectory inside the workspace (requires HITL approval).",
          properties = mapOf("path" to "string", "reason" to "string"),
          required = listOf("path", "reason"),
        ),
        ToolSchemaDef(
          name = "run_command",
          description = "Execute a shell command in the isolated sandbox container (requires HITL approval).",
          properties = mapOf("command" to "string", "working_dir" to "string"),
          required = listOf("command"),
        ),
        ToolSchemaDef(
          name = "git_sync",
          description = "Inspect git status or pull/commit/push changes via GitHub REST API (pull/commit/push require HITL).",
          properties =
            mapOf(
              "action" to "string",
              "repo" to "string",
              "branch" to "string",
              "commit_message" to "string",
            ),
          required = listOf("action"),
        ),
      )
  }

  private fun buildGeminiFunctionDeclarations(mode: AgentMode = AgentMode.BUILD): JSONArray =
    JSONArray().apply {
      buildToolSchemas(mode).forEach { schema ->
        put(
          JSONObject().apply {
            put("name", schema.name)
            put("description", schema.description)
            put("parameters", schema.toJsonSchemaObject(uppercaseTypes = true))
          }
        )
      }
    }

  private fun buildAnthropicTools(mode: AgentMode = AgentMode.BUILD): JSONArray =
    JSONArray().apply {
      buildToolSchemas(mode).forEach { schema ->
        put(
          JSONObject().apply {
            put("name", schema.name)
            put("description", schema.description)
            put("input_schema", schema.toJsonSchemaObject(uppercaseTypes = false))
          }
        )
      }
    }

  private fun buildOpenAiTools(mode: AgentMode = AgentMode.BUILD): JSONArray =
    JSONArray().apply {
      buildToolSchemas(mode).forEach { schema ->
        put(
          JSONObject().apply {
            put("type", "function")
            put(
              "function",
              JSONObject().apply {
                put("name", schema.name)
                put("description", schema.description)
                put("parameters", schema.toJsonSchemaObject(uppercaseTypes = false))
              },
            )
          }
        )
      }
    }

  private data class ToolSchemaDef(
    val name: String,
    val description: String,
    val properties: Map<String, String>,
    val required: List<String>,
  ) {
    fun toJsonSchemaObject(uppercaseTypes: Boolean): JSONObject {
      val propsObj = JSONObject()
      properties.forEach { (k, typeName) ->
        propsObj.put(
          k,
          JSONObject().put("type", if (uppercaseTypes) typeName.uppercase() else typeName),
        )
      }
      return JSONObject().apply {
        put("type", if (uppercaseTypes) "OBJECT" else "object")
        put("properties", propsObj)
        if (required.isNotEmpty()) {
          put("required", JSONArray(required))
        }
      }
    }
  }

  internal data class NormalizedTurn(
    val isModel: Boolean,
    val text: String,
  )

  private data class RawToolInvocation(
    val name: String,
    val args: JSONObject,
  )

  private data class RawLlmResult(
    val text: String,
    val toolCalls: List<RawToolInvocation>,
  )

  companion object {
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
