package com.shellpilot.app.data.cli

import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliErrorKind
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderDefinition
import com.shellpilot.app.domain.model.ModelCategoryClassifier
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.repository.LlmStreamEvent
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

data class CliBinaryProbeResult(
  val installStatus: CliInstallStatus,
  val resolvedBinaryPath: String? = null,
  val version: String? = null,
  val errorKind: CliErrorKind = CliErrorKind.NONE,
  val errorMessage: String? = null,
)

data class CliAuthCheckResult(
  val authStatus: CliAuthStatus,
  val accounts: List<String> = emptyList(),
  val authDetail: String? = null,
  val errorKind: CliErrorKind = CliErrorKind.NONE,
  val errorMessage: String? = null,
)

data class CliPromptTurnResult(
  val text: String,
  val reasoning: String? = null,
  val inputTokens: Int? = null,
  val outputTokens: Int? = null,
  val isComplete: Boolean,
)

interface CliModelAdapter {
  val definition: CliProviderDefinition

  suspend fun detectBinaryAndVersion(
    executor: CliProcessExecutor,
    config: CliProviderConfig,
  ): CliBinaryProbeResult

  suspend fun checkAuthStatus(
    executor: CliProcessExecutor,
    binaryPath: String,
    config: CliProviderConfig,
  ): CliAuthCheckResult

  suspend fun listModels(
    executor: CliProcessExecutor,
    binaryPath: String,
    config: CliProviderConfig,
    refresh: Boolean = false,
  ): Result<List<ProviderModelInfo>>

  fun buildInteractiveLoginSpec(
    binaryPath: String,
    config: CliProviderConfig,
  ): Pair<String, Map<String, String>>

  suspend fun logout(
    executor: CliProcessExecutor,
    binaryPath: String,
    knownAccounts: List<String>,
  ): Result<Unit>

  suspend fun runStreamingTurn(
    executor: CliProcessExecutor,
    binaryPath: String,
    config: CliProviderConfig,
    modelId: String?,
    prompt: String,
    workingDir: String,
    projectId: String? = null,
    effort: AgentEffort = AgentEffort.MEDIUM,
    thinkingEnabled: Boolean = true,
    onEvent: suspend (LlmStreamEvent) -> Unit,
  ): Result<CliPromptTurnResult>
}

/**
 * Adapter for OpenCode CLI (`opencode`) and Kilo Code CLI (`kilo`), using only flags directly
 * verified against `--help` in OpenCode 1.19.6 and Kilo Code 7.8.40.
 *
 * Executes text-only + reasoning turns with built-in CLI tools disabled via
 * `OPENCODE_CONFIG_CONTENT` / `KILO_CONFIG_CONTENT` and `--agent shellpilot_chat`.
 */
class OpenCodeKiloCliAdapter(
  override val definition: CliProviderDefinition,
) : CliModelAdapter {

  override suspend fun detectBinaryAndVersion(
    executor: CliProcessExecutor,
    config: CliProviderConfig,
  ): CliBinaryProbeResult {
    val envStatus = executor.checkEnvironment()
    if (!envStatus.isReady) {
      return CliBinaryProbeResult(
        installStatus = CliInstallStatus.PROOT_NOT_READY,
        errorKind = CliErrorKind.PROOT_NOT_READY,
        errorMessage = envStatus.reason ?: "Ubuntu PRoot runtime is not ready.",
      )
    }

    val safeOverride =
      try {
        CliCommandSafety.sanitizeBinaryPath(config.binaryPathOverride)
      } catch (e: IllegalArgumentException) {
        return CliBinaryProbeResult(
          installStatus = CliInstallStatus.ERROR,
          errorKind = CliErrorKind.MISSING_BINARY,
          errorMessage = e.message,
        )
      }

    val lookupCmd =
      if (safeOverride != null) {
        val quoted = CliCommandSafety.shellQuote(safeOverride)
        "if [ -x $quoted ]; then echo $quoted; fi"
      } else {
        val bin = CliCommandSafety.shellQuote(definition.binaryName)
        "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:\$HOME/.opencode/bin:\$HOME/.kilo/bin:\$HOME/.claude/bin:\$HOME/.antigravity/bin:\$HOME/.codex/bin:\$HOME/.deepseek/bin:/usr/local/bin:\$PATH\"; command -v $bin 2>/dev/null || true"
      }

    val lookupResult =
      try {
        executor.runBuffered(
          CliExecutionSpec(
            command = lookupCmd,
            timeoutMs = SHORT_PROBE_TIMEOUT_MS,
          )
        )
      } catch (_: CliTimeoutException) {
        return CliBinaryProbeResult(
          installStatus = CliInstallStatus.ERROR,
          errorKind = CliErrorKind.TIMED_OUT,
          errorMessage = "Timed out checking for ${definition.binaryName}.",
        )
      } catch (e: CliInvocationException) {
        return CliBinaryProbeResult(
          installStatus =
            if (e.kind == CliErrorKind.PROOT_NOT_READY) CliInstallStatus.PROOT_NOT_READY
            else CliInstallStatus.ERROR,
          errorKind = e.kind,
          errorMessage = e.message,
        )
      }

    val resolvedPath =
      lookupResult.stdout
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() && !it.startsWith("sh:") }

    if (resolvedPath.isNullOrBlank()) {
      return CliBinaryProbeResult(
        installStatus = CliInstallStatus.MISSING,
        errorKind = CliErrorKind.MISSING_BINARY,
        errorMessage =
          if (safeOverride != null) {
            "Binary not found or not executable at $safeOverride"
          } else {
            "${definition.binaryName} not found in PRoot PATH. Install with: ${definition.installHint}"
          },
      )
    }

    val versionCmd = "${CliCommandSafety.shellQuote(resolvedPath)} --version"
    val versionResult =
      try {
        executor.runBuffered(
          CliExecutionSpec(
            command = versionCmd,
            timeoutMs = SHORT_PROBE_TIMEOUT_MS,
          )
        )
      } catch (_: CliTimeoutException) {
        return CliBinaryProbeResult(
          installStatus = CliInstallStatus.INSTALLED,
          resolvedBinaryPath = resolvedPath,
          errorKind = CliErrorKind.TIMED_OUT,
          errorMessage = "${definition.binaryName} --version timed out.",
        )
      } catch (e: CliInvocationException) {
        return CliBinaryProbeResult(
          installStatus = CliInstallStatus.ERROR,
          resolvedBinaryPath = resolvedPath,
          errorKind = e.kind,
          errorMessage = e.message,
        )
      }

    val parsedVersion = parseVersionOutput(versionResult.stdout + "\n" + versionResult.stderr)
    return if (versionResult.exitCode == 0 || parsedVersion != null) {
      CliBinaryProbeResult(
        installStatus = CliInstallStatus.INSTALLED,
        resolvedBinaryPath = resolvedPath,
        version = parsedVersion,
      )
    } else {
      CliBinaryProbeResult(
        installStatus = CliInstallStatus.ERROR,
        resolvedBinaryPath = resolvedPath,
        errorKind = CliErrorKind.PROCESS_FAILED,
        errorMessage =
          (versionResult.stderr.ifBlank { versionResult.stdout }).take(220)
            .ifBlank { "${definition.binaryName} --version exited with code ${versionResult.exitCode}." },
      )
    }
  }

  override suspend fun checkAuthStatus(
    executor: CliProcessExecutor,
    binaryPath: String,
    config: CliProviderConfig,
  ): CliAuthCheckResult {
    val cmd =
      when (definition.cliId) {
        "opencode", "kilo" -> "${CliCommandSafety.shellQuote(binaryPath)} --pure auth list </dev/null"
        "claude" -> "${CliCommandSafety.shellQuote(binaryPath)} auth status </dev/null 2>&1 || ${CliCommandSafety.shellQuote(binaryPath)} whoami </dev/null 2>&1 || true"
        "antigravity", "codex", "deepseek" -> "${CliCommandSafety.shellQuote(binaryPath)} auth list </dev/null 2>&1 || ${CliCommandSafety.shellQuote(binaryPath)} auth status </dev/null 2>&1 || true"
        "aider" -> "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/usr/local/bin:\$PATH\"; if [ -f ~/.aider.conf.yml ] || [ -n \"\$OPENAI_API_KEY\" ] || [ -n \"\$ANTHROPIC_API_KEY\" ] || [ -n \"\$GEMINI_API_KEY\" ] || [ -n \"\$DEEPSEEK_API_KEY\" ]; then echo \"Configured\"; else echo \"0 credentials\"; fi"
        else -> "${CliCommandSafety.shellQuote(binaryPath)} --version </dev/null 2>&1"
      }
    val res =
      try {
        executor.runBuffered(
          CliExecutionSpec(
            command = cmd,
            timeoutMs = SHORT_PROBE_TIMEOUT_MS,
          )
        )
      } catch (_: CliTimeoutException) {
        return CliAuthCheckResult(
          authStatus = CliAuthStatus.ERROR,
          errorKind = CliErrorKind.TIMED_OUT,
          errorMessage = "${definition.displayName} auth check timed out.",
        )
      } catch (e: CliInvocationException) {
        return CliAuthCheckResult(
          authStatus = CliAuthStatus.ERROR,
          errorKind = e.kind,
          errorMessage = e.message,
        )
      }

    return parseAuthListOutput(res.exitCode, res.stdout, res.stderr)
  }

  override suspend fun listModels(
    executor: CliProcessExecutor,
    binaryPath: String,
    config: CliProviderConfig,
    refresh: Boolean,
  ): Result<List<ProviderModelInfo>> =
    runCatching {
      val defaultModels = defaultModelsFor(definition.cliId, definition.providerId)
      if (definition.cliId !in listOf("opencode", "kilo")) {
        return@runCatching defaultModels
      }
      val refreshFlag = if (refresh) " --refresh" else ""
      val cmd = "${CliCommandSafety.shellQuote(binaryPath)} --pure models --verbose$refreshFlag </dev/null"
      val res =
        executor.runBuffered(
          CliExecutionSpec(
            command = cmd,
            timeoutMs = if (refresh) 45_000L else SHORT_PROBE_TIMEOUT_MS,
          )
        )
      if (res.exitCode != 0 && res.stdout.isBlank()) {
        val msg = CliCommandSafety.stripAnsi(res.stderr).trim().ifBlank {
          "${definition.displayName} models failed (exit ${res.exitCode})."
        }
        if (defaultModels.isNotEmpty()) {
          return@runCatching defaultModels
        }
        throw CliInvocationException(CliErrorKind.PROCESS_FAILED, msg, exitCode = res.exitCode)
      }
      val parsed = parseModelsVerboseOutput(res.stdout, definition.providerId)
      if (parsed.isEmpty() && defaultModels.isNotEmpty()) defaultModels else parsed
    }

  override fun buildInteractiveLoginSpec(
    binaryPath: String,
    config: CliProviderConfig,
  ): Pair<String, Map<String, String>> {
    val quoted = CliCommandSafety.shellQuote(binaryPath)
    val cmd =
      when (definition.cliId) {
        "opencode", "kilo" -> "$quoted --pure auth login"
        "claude" -> "$quoted login"
        "antigravity" -> "$quoted auth login"
        "codex" -> "$quoted auth login"
        "deepseek" -> "$quoted auth login"
        "aider" -> "$quoted --help"
        else -> "$quoted auth login"
      }
    return cmd to emptyMap()
  }

  override suspend fun logout(
    executor: CliProcessExecutor,
    binaryPath: String,
    knownAccounts: List<String>,
  ): Result<Unit> =
    runCatching {
      val quotedBin = CliCommandSafety.shellQuote(binaryPath)
      val targets =
        knownAccounts
          .mapNotNull { extractLogoutProviderTarget(it) }
          .distinct()
      val commands =
        when (definition.cliId) {
          "claude" -> listOf("$quotedBin logout </dev/null 2>&1 || true")
          "antigravity", "codex", "deepseek" -> listOf("$quotedBin auth logout </dev/null 2>&1 || true")
          "aider" -> listOf("rm -f ~/.aider.conf.yml")
          else -> {
            if (targets.isEmpty()) {
              listOf("$quotedBin --pure auth logout </dev/null")
            } else {
              targets.map { target ->
                "$quotedBin --pure auth logout ${CliCommandSafety.shellQuote(target)} </dev/null"
              }
            }
          }
        }
      for (cmd in commands) {
        val res =
          executor.runBuffered(
            CliExecutionSpec(
              command = cmd,
              timeoutMs = SHORT_PROBE_TIMEOUT_MS,
            )
          )
        if (res.exitCode != 0 && definition.cliId in listOf("opencode", "kilo")) {
          val detail = CliCommandSafety.stripAnsi(res.stderr.ifBlank { res.stdout }).trim()
          throw CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = detail.ifBlank { "Logout exited with code ${res.exitCode}." },
            exitCode = res.exitCode,
          )
        }
      }
    }

  override suspend fun runStreamingTurn(
    executor: CliProcessExecutor,
    binaryPath: String,
    config: CliProviderConfig,
    modelId: String?,
    prompt: String,
    workingDir: String,
    projectId: String?,
    effort: AgentEffort,
    thinkingEnabled: Boolean,
    onEvent: suspend (LlmStreamEvent) -> Unit,
  ): Result<CliPromptTurnResult> =
    try {
      val safeExtraArgs = CliCommandSafety.parseExtraArgsSafely(config.extraArgs)
      val resolvedModel = modelId?.trim()?.takeIf { it.isNotEmpty() }
        ?: config.defaultModel.trim().takeIf { it.isNotEmpty() }

      val commandParts = buildList {
        add(CliCommandSafety.shellQuote(binaryPath))
        when (definition.cliId) {
          "opencode", "kilo" -> {
            add("--pure")
            add("run")
            add("--format")
            add("json")
            add("--agent")
            add(TOOLS_DISABLED_AGENT_ID)
            if (resolvedModel != null) {
              add("-m")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
            if (thinkingEnabled) {
              add("--thinking")
            }
            val effortVariant = mapEffortToVariant(effort)
            if (effortVariant != null && safeExtraArgs.none { it == "--variant" || it.startsWith("--variant=") }) {
              add("--variant")
              add(effortVariant)
            }
          }
          "claude" -> {
            add("-p")
            add(CliCommandSafety.shellQuote(prompt))
            add("--output-format")
            add("json")
            if (resolvedModel != null) {
              add("--model")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
          }
          "antigravity" -> {
            add("run")
            add("--format")
            add("json")
            if (resolvedModel != null) {
              add("-m")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
          }
          "codex" -> {
            add("run")
            add("--format")
            add("json")
            if (resolvedModel != null) {
              add("-m")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
          }
          "deepseek" -> {
            add("chat")
            add("--format")
            add("json")
            if (resolvedModel != null) {
              add("-m")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
          }
          "aider" -> {
            add("--message")
            add(CliCommandSafety.shellQuote(prompt))
            add("--no-git")
            add("--yes-always")
            if (resolvedModel != null) {
              add("--model")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
          }
          else -> {
            add("run")
            add("--format")
            add("json")
            if (resolvedModel != null) {
              add("-m")
              add(CliCommandSafety.shellQuote(resolvedModel))
            }
          }
        }
        safeExtraArgs.forEach { add(CliCommandSafety.shellQuote(it)) }
      }
      val fullCommand = commandParts.joinToString(" ")
      val env =
        if (definition.configEnvVar.isNotEmpty()) {
          mapOf(definition.configEnvVar to TOOLS_DISABLED_CONFIG_JSON)
        } else {
          emptyMap()
        }
      val stdinToSend =
        if (definition.cliId in listOf("claude", "aider")) null else prompt

      val textBuilder = StringBuilder()
      val reasoningBuilder = StringBuilder()
      var inputTokens: Int? = null
      var outputTokens: Int? = null
      var streamError: CliInvocationException? = null
      val stderrBuffer = StringBuilder()

      val exitCode =
        executor.runStreaming(
          CliExecutionSpec(
            command = fullCommand,
            workingDir = workingDir,
            projectId = projectId,
            extraEnv = env,
            stdinText = stdinToSend,
            timeoutMs = config.sanitizedTimeoutSeconds * 1000L,
          )
        ) { isStderr, rawLine ->
          val cleanLine = CliCommandSafety.stripAnsi(rawLine).trim()
          if (cleanLine.isEmpty()) return@runStreaming

          if (isStderr) {
            if (stderrBuffer.length < 2048) {
              stderrBuffer.appendLine(cleanLine)
            }
            return@runStreaming
          }

          val eventJson = parseJsonObjectLine(cleanLine)
          if (eventJson != null) {
            when (eventJson.optString("type")) {
              "text" -> {
                val text = eventJson.optJSONObject("part")?.optString("text")
                  ?: eventJson.optString("text").takeIf { it.isNotEmpty() }
                  ?: eventJson.optString("content").takeIf { it.isNotEmpty() }
                if (!text.isNullOrEmpty()) {
                  textBuilder.append(text)
                  onEvent(LlmStreamEvent.TextDelta(text))
                }
              }
              "content_block_delta" -> {
                val text = eventJson.optJSONObject("delta")?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                  textBuilder.append(text)
                  onEvent(LlmStreamEvent.TextDelta(text))
                }
              }
              "reasoning" -> {
                val reasoning = eventJson.optJSONObject("part")?.optString("text")
                  ?: eventJson.optString("reasoning").takeIf { it.isNotEmpty() }
                  ?: eventJson.optJSONObject("delta")?.optString("reasoning_content").orEmpty()
                if (reasoning.isNotEmpty()) {
                  reasoningBuilder.append(reasoning)
                  onEvent(LlmStreamEvent.ReasoningDelta(reasoning))
                }
              }
              "step_finish", "message_delta" -> {
                val tokensObj = eventJson.optJSONObject("part")?.optJSONObject("tokens")
                  ?: eventJson.optJSONObject("usage")
                if (tokensObj != null) {
                  val inTok = tokensObj.optInt("input", -1).takeIf { it >= 0 }
                    ?: tokensObj.optInt("input_tokens", -1).takeIf { it >= 0 }
                  val outTok = tokensObj.optInt("output", -1).takeIf { it >= 0 }
                    ?: tokensObj.optInt("output_tokens", -1).takeIf { it >= 0 }
                  if (inTok != null) inputTokens = (inputTokens ?: 0) + inTok
                  if (outTok != null) outputTokens = (outputTokens ?: 0) + outTok
                  if (inTok != null || outTok != null) {
                    onEvent(LlmStreamEvent.Usage(inputTokens = inTok, outputTokens = outTok))
                  }
                }
              }
              "error" -> {
                streamError = classifyJsonErrorEvent(eventJson)
              }
              else -> {
                val topText = eventJson.optString("response").ifEmpty {
                  eventJson.optString("output").ifEmpty {
                    eventJson.optString("result")
                  }
                }
                if (topText.isNotEmpty()) {
                  textBuilder.append(topText)
                  onEvent(LlmStreamEvent.TextDelta(topText))
                }
              }
            }
          } else {
            if (definition.cliId == "aider" && !cleanLine.startsWith("//") && !cleanLine.startsWith("Debugger listening")) {
              textBuilder.appendLine(cleanLine)
              onEvent(LlmStreamEvent.TextDelta(cleanLine + "\n"))
            }
          }
        }

      streamError?.let { throw it }

      if (exitCode != 0 && textBuilder.isEmpty()) {
        throw classifyProcessFailure(
          exitCode = exitCode,
          stderrText = stderrBuffer.toString().trim(),
        )
      }

      if (textBuilder.isEmpty() && reasoningBuilder.isEmpty()) {
        throw CliInvocationException(
          kind = CliErrorKind.PROCESS_FAILED,
          message =
            stderrBuffer.toString().trim().take(240)
              .ifBlank { "${definition.displayName} exited without producing a response." },
          exitCode = exitCode,
        )
      }

      onEvent(LlmStreamEvent.Finished)

      Result.success(
        CliPromptTurnResult(
          text = textBuilder.toString(),
          reasoning = reasoningBuilder.toString().takeIf { it.isNotBlank() },
          inputTokens = inputTokens,
          outputTokens = outputTokens,
          isComplete = true,
        )
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (t: Throwable) {
      val mapped =
        when (t) {
          is CliInvocationException -> t
          is CliTimeoutException ->
            CliInvocationException(
              kind = CliErrorKind.TIMED_OUT,
              message = t.message ?: "${definition.displayName} timed out.",
              cause = t,
            )
          else ->
            CliInvocationException(
              kind = CliErrorKind.PROCESS_FAILED,
              message = t.message ?: "${definition.displayName} failed.",
              cause = t,
            )
        }
      Result.failure(mapped)
    }

  private fun mapEffortToVariant(effort: AgentEffort): String? =
    when (effort) {
      AgentEffort.LOW -> "low"
      AgentEffort.MEDIUM -> null
      AgentEffort.HIGH -> "high"
      AgentEffort.EXTRA_HIGH -> "max"
    }

  companion object {
    const val TOOLS_DISABLED_AGENT_ID = "shellpilot_chat"
    const val TOOLS_DISABLED_CONFIG_JSON =
      """{"agent":{"shellpilot_chat":{"mode":"primary","permission":{"*":"deny"},"tools":{"*":false}}}}"""

    private const val SHORT_PROBE_TIMEOUT_MS = 35_000L
    private val VERSION_REGEX = Regex("""\b(\d+\.\d+\.\d+(?:[-+][a-zA-Z0-9._-]+)?)\b""")
    private val CREDENTIALS_COUNT_REGEX = Regex("""\b(\d+)\s+credentials?\b""", RegexOption.IGNORE_CASE)
    private val MODEL_ID_LINE_REGEX = Regex("""^[a-zA-Z0-9._-]+/[a-zA-Z0-9._:/-]+$""")

    internal fun parseVersionOutput(raw: String): String? {
      val clean = CliCommandSafety.stripAnsi(raw)
      return VERSION_REGEX.find(clean)?.groupValues?.getOrNull(1)
    }

    private val AUTH_BULLET_CHARS = charArrayOf('●', '◆', '✓', '•')
    private val KNOWN_AUTH_TYPE_SUFFIXES =
      setOf("oauth", "api", "api-key", "apikey", "token", "wellknown", "env")

    internal fun parseAuthListOutput(
      exitCode: Int,
      stdout: String,
      stderr: String,
    ): CliAuthCheckResult {
      val cleanOut = CliCommandSafety.stripAnsi(stdout)
      val cleanErr = CliCommandSafety.stripAnsi(stderr)
      val combined = "$cleanOut\n$cleanErr"

      val accounts = mutableListOf<String>()
      for (rawLine in cleanOut.lineSequence()) {
        val trimmedLine = rawLine.trim()
        if (trimmedLine.isEmpty()) continue
        val bulletIdx =
          AUTH_BULLET_CHARS
            .map { ch -> trimmedLine.indexOf(ch) }
            .filter { it >= 0 }
            .minOrNull()
        if (bulletIdx != null) {
          val afterBullet =
            trimmedLine.substring(bulletIdx + 1)
              .trim()
              .trimEnd('│', '┃', '─', ' ')
              .replace(Regex("\\s+"), " ")
          if (afterBullet.isNotEmpty() && !afterBullet.contains("credentials", ignoreCase = true)) {
            accounts.add(afterBullet)
          }
        }
      }

      val countMatch = CREDENTIALS_COUNT_REGEX.find(combined)
      val credentialCount = countMatch?.groupValues?.getOrNull(1)?.toIntOrNull()

      return when {
        accounts.isNotEmpty() || (credentialCount != null && credentialCount > 0) -> {
          val detail =
            if (accounts.isNotEmpty()) accounts.joinToString(", ")
            else "$credentialCount credential(s)"
          CliAuthCheckResult(
            authStatus = CliAuthStatus.SIGNED_IN,
            accounts = accounts.distinct(),
            authDetail = detail,
          )
        }
        credentialCount == 0 || (exitCode == 0 && accounts.isEmpty()) ->
          CliAuthCheckResult(
            authStatus = CliAuthStatus.SIGNED_OUT,
            accounts = emptyList(),
            authDetail = "0 credentials",
          )
        else ->
          CliAuthCheckResult(
            authStatus = CliAuthStatus.ERROR,
            errorKind = CliErrorKind.PROCESS_FAILED,
            errorMessage =
              cleanErr.trim().ifBlank { cleanOut.trim() }.take(220)
                .ifBlank { "auth list exited with code $exitCode." },
          )
      }
    }

    internal fun extractLogoutProviderTarget(accountLabel: String): String? {
      val clean =
        accountLabel
          .replace(Regex("\\s*\\([^)]*\\)"), "")
          .trim()
      if (clean.isEmpty()) return null
      val parts = clean.split(Regex("\\s+")).toMutableList()
      if (parts.size >= 2 && parts.last().lowercase(Locale.US) in KNOWN_AUTH_TYPE_SUFFIXES) {
        parts.removeAt(parts.lastIndex)
      }
      return parts.joinToString(" ").trim().takeIf { it.isNotEmpty() }
    }

    internal fun parseModelsVerboseOutput(
      rawStdout: String,
      providerId: String,
    ): List<ProviderModelInfo> {
      val clean = CliCommandSafety.stripAnsi(rawStdout)
      val lines = clean.lines()
      val results = mutableListOf<ProviderModelInfo>()
      val seenIds = HashSet<String>()

      var pendingIdLine: String? = null
      var idx = 0
      while (idx < lines.size) {
        val trimmed = lines[idx].trim()
        if (trimmed.isEmpty()) {
          idx++
          continue
        }
        if (trimmed.startsWith("{")) {
          val jsonBuf = StringBuilder()
          var depth = 0
          var inString = false
          var escaped = false
          while (idx < lines.size) {
            val partLine = lines[idx]
            jsonBuf.appendLine(partLine)
            for (ch in partLine) {
              when {
                escaped -> escaped = false
                ch == '\\' && inString -> escaped = true
                ch == '"' -> inString = !inString
                !inString && ch == '{' -> depth++
                !inString && ch == '}' -> depth--
              }
            }
            idx++
            if (depth <= 0) break
          }
          val obj = runCatching { JSONObject(jsonBuf.toString()) }.getOrNull()
          if (obj != null) {
            val rawModelId = obj.optString("id").trim()
            val rawProvId = obj.optString("providerID").trim()
            val fullId =
              pendingIdLine?.takeIf { MODEL_ID_LINE_REGEX.matches(it) }
                ?: when {
                  rawModelId.isBlank() -> ""
                  rawProvId.isNotBlank() && !rawModelId.startsWith("$rawProvId/") -> "$rawProvId/$rawModelId"
                  else -> rawModelId
                }
            if (fullId.isNotBlank() && seenIds.add(fullId)) {
              val display = obj.optString("name").trim().ifBlank { fullId }
              val costObj = obj.optJSONObject("cost")
              val hasCost = costObj != null && costObj.has("input") && costObj.has("output")
              val inputCost = if (hasCost) costObj.optDouble("input").takeIf { !it.isNaN() } else null
              val outputCost = if (hasCost) costObj.optDouble("output").takeIf { !it.isNaN() } else null
              val isFree =
                (inputCost != null && outputCost != null && inputCost == 0.0 && outputCost == 0.0) ||
                  fullId.lowercase(Locale.US).contains(":free") ||
                  fullId.lowercase(Locale.US).contains("/free")
              val tier =
                when {
                  isFree -> ModelTier.FREE
                  inputCost != null || outputCost != null -> ModelTier.PAID
                  else -> ModelTier.UNKNOWN
                }
              val pricingLabel =
                when (tier) {
                  ModelTier.FREE -> "Always Free"
                  ModelTier.PAID -> "CLI Account"
                  ModelTier.UNKNOWN -> "CLI Account"
                }
              val contextLimit =
                obj.optJSONObject("limit")?.optInt("context")?.takeIf { it > 0 }
              results.add(
                ProviderModelInfo(
                  id = fullId,
                  displayName = display,
                  tier = tier,
                  pricingLabel = pricingLabel,
                  contextWindowTokens = contextLimit,
                  inputPricePerMillion = inputCost,
                  outputPricePerMillion = outputCost,
                  // Text-only + reasoning turns with built-in CLI tools disabled.
                  supportsToolCalling = false,
                  supportsVision = false,
                  isAlwaysFree = isFree,
                  categories =
                    ModelCategoryClassifier.classify(
                      modelId = fullId,
                      displayName = display,
                      tier = tier,
                      supportsToolCalling = false,
                      supportsVision = false,
                    ),
                )
              )
            }
          }
          pendingIdLine = null
          continue
        }

        if (MODEL_ID_LINE_REGEX.matches(trimmed) && !trimmed.startsWith("//") && !trimmed.startsWith("http")) {
          // If the previous line was also a plain model ID without a JSON body, flush it.
          pendingIdLine?.let { prevId ->
            if (seenIds.add(prevId)) {
              results.add(synthesizePlainCliModel(prevId, providerId))
            }
          }
          pendingIdLine = trimmed
        } else {
          pendingIdLine = null
        }
        idx++
      }

      pendingIdLine?.let { leftoverId ->
        if (seenIds.add(leftoverId)) {
          results.add(synthesizePlainCliModel(leftoverId, providerId))
        }
      }
      return results
    }

    private fun synthesizePlainCliModel(modelId: String, @Suppress("UNUSED_PARAMETER") providerId: String): ProviderModelInfo {
      val lower = modelId.lowercase(Locale.US)
      val isFree = lower.contains(":free") || lower.contains("/free")
      val tier = if (isFree) ModelTier.FREE else ModelTier.UNKNOWN
      return ProviderModelInfo(
        id = modelId,
        displayName = modelId,
        tier = tier,
        pricingLabel = if (isFree) "Always Free" else "CLI Account",
        supportsToolCalling = false,
        supportsVision = false,
        isAlwaysFree = isFree,
        categories =
          ModelCategoryClassifier.classify(
            modelId = modelId,
            displayName = modelId,
            tier = tier,
            supportsToolCalling = false,
            supportsVision = false,
          ),
      )
    }

    internal fun defaultModelsFor(cliId: String, providerId: String): List<ProviderModelInfo> =
      when (cliId) {
        "opencode" ->
          listOf(
            synthesizePlainCliModel("openai/gpt-5.4-mini", providerId),
            synthesizePlainCliModel("openai/gpt-5-nano", providerId),
            synthesizePlainCliModel("anthropic/claude-3-7-sonnet", providerId),
            synthesizePlainCliModel("google/gemini-2.0-flash", providerId),
          )
        "kilo" ->
          listOf(
            synthesizePlainCliModel("kilo/free", providerId),
            synthesizePlainCliModel("anthropic/claude-3-7-sonnet", providerId),
            synthesizePlainCliModel("google/gemini-2.5-pro", providerId),
            synthesizePlainCliModel("deepseek/deepseek-r1", providerId),
          )
        "claude" ->
          listOf(
            synthesizePlainCliModel("claude-3-7-sonnet-20250219", providerId),
            synthesizePlainCliModel("claude-3-5-sonnet-20241022", providerId),
            synthesizePlainCliModel("claude-3-5-haiku-20241022", providerId),
            synthesizePlainCliModel("claude-3-opus-20240229", providerId),
          )
        "antigravity" ->
          listOf(
            synthesizePlainCliModel("gemini-2.5-pro", providerId),
            synthesizePlainCliModel("gemini-2.5-flash", providerId),
            synthesizePlainCliModel("gemini-2.0-flash", providerId),
            synthesizePlainCliModel("gemini-2.0-flash-thinking-exp", providerId),
          )
        "codex" ->
          listOf(
            synthesizePlainCliModel("gpt-4o", providerId),
            synthesizePlainCliModel("gpt-4o-mini", providerId),
            synthesizePlainCliModel("o3-mini", providerId),
            synthesizePlainCliModel("o1", providerId),
            synthesizePlainCliModel("gpt-4.5-preview", providerId),
          )
        "deepseek" ->
          listOf(
            synthesizePlainCliModel("deepseek-chat", providerId),
            synthesizePlainCliModel("deepseek-reasoner", providerId),
            synthesizePlainCliModel("deepseek-r1", providerId),
          )
        "aider" ->
          listOf(
            synthesizePlainCliModel("claude-3-7-sonnet-20250219", providerId),
            synthesizePlainCliModel("gpt-4o", providerId),
            synthesizePlainCliModel("deepseek/deepseek-r1", providerId),
            synthesizePlainCliModel("gemini/gemini-2.0-flash", providerId),
          )
        else -> emptyList()
      }

    internal fun parseJsonObjectLine(line: String): JSONObject? {
      if (!line.startsWith("{") || !line.endsWith("}")) return null
      return runCatching { JSONObject(line) }.getOrNull()
    }

    private fun classifyJsonErrorEvent(eventJson: JSONObject): CliInvocationException {
      val errObj = eventJson.optJSONObject("error")
      val dataObj = errObj?.optJSONObject("data")
      val statusCode = dataObj?.optInt("statusCode", -1)?.takeIf { it > 0 }
      val rawMessage =
        dataObj?.optString("message")?.takeIf { it.isNotBlank() }
          ?: errObj?.optString("message")?.takeIf { it.isNotBlank() }
          ?: errObj?.optString("name")?.takeIf { it.isNotBlank() }
          ?: "CLI provider returned an error."
      val lower = rawMessage.lowercase(Locale.US)
      val kind =
        when {
          statusCode == 401 || statusCode == 403 ||
            lower.contains("unauthorized") || lower.contains("invalid api key") ||
            lower.contains("not authenticated") || lower.contains("authentication") ->
            CliErrorKind.NOT_AUTHENTICATED
          statusCode == 429 || lower.contains("rate limit") || lower.contains("too many requests") ->
            CliErrorKind.RATE_LIMITED
          else -> CliErrorKind.PROCESS_FAILED
        }
      return CliInvocationException(
        kind = kind,
        message = rawMessage.take(260),
        httpStatus = statusCode,
      )
    }

    private fun classifyProcessFailure(
      exitCode: Int,
      stderrText: String,
    ): CliInvocationException {
      val lower = stderrText.lowercase(Locale.US)
      val kind =
        when {
          lower.contains("401") || lower.contains("403") || lower.contains("unauthorized") ||
            lower.contains("not logged in") || lower.contains("no credentials") ->
            CliErrorKind.NOT_AUTHENTICATED
          lower.contains("429") || lower.contains("rate limit") ->
            CliErrorKind.RATE_LIMITED
          else -> CliErrorKind.PROCESS_FAILED
        }
      return CliInvocationException(
        kind = kind,
        message = stderrText.take(240).ifBlank { "CLI exited with status $exitCode." },
        exitCode = exitCode,
      )
    }
  }
}

object CliAdapterCatalog {
  fun createDefaultAdapters(): Map<String, CliModelAdapter> =
    CliProviderCatalog.DEFAULT_DEFINITIONS.associate { def ->
      def.cliId to OpenCodeKiloCliAdapter(def)
    }
}
