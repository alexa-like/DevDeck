package com.shellpilot.app

import com.shellpilot.app.data.cli.CliBufferedResult
import com.shellpilot.app.data.cli.CliCommandSafety
import com.shellpilot.app.data.cli.CliEnvironmentStatus
import com.shellpilot.app.data.cli.CliExecutionSpec
import com.shellpilot.app.data.cli.CliInteractiveHandle
import com.shellpilot.app.data.cli.CliInvocationException
import com.shellpilot.app.data.cli.CliProcessExecutor
import com.shellpilot.app.data.cli.CliTimeoutException
import com.shellpilot.app.data.cli.HostCliProcessExecutor
import com.shellpilot.app.data.cli.OpenCodeKiloCliAdapter
import com.shellpilot.app.data.llm.LiveAgentLlmClient
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliErrorKind
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.repository.LlmStreamEvent
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeAndKiloAdapterTest {

  @Test
  fun `parseExtraArgsSafely allows safe flags and blocks shell metacharacters or tool-override flags`() {
    val safe = CliCommandSafety.parseExtraArgsSafely("--model-override 'foo bar' --variant=low")
    assertEquals(listOf("--model-override", "foo bar", "--variant=low"), safe)

    assertThrows(IllegalArgumentException::class.java) {
      CliCommandSafety.parseExtraArgsSafely("--foo; rm -rf /")
    }
    assertThrows(IllegalArgumentException::class.java) {
      CliCommandSafety.parseExtraArgsSafely("--agent build")
    }
    assertThrows(IllegalArgumentException::class.java) {
      CliCommandSafety.parseExtraArgsSafely("--format=text")
    }
    assertThrows(IllegalArgumentException::class.java) {
      CliCommandSafety.parseExtraArgsSafely("--dangerously-skip-permissions")
    }
    assertThrows(IllegalArgumentException::class.java) {
      CliCommandSafety.parseExtraArgsSafely("--arg $(whoami)")
    }
  }

  @Test
  fun `parseAuthListOutput strips ANSI and Kilo banner while detecting accounts and signed-out state`() {
    val signedInStdout =
      """
      \u001B[36m█ █ █ █\u001B[0m
      ┌  Credentials ~/.local/share/kilo/auth.json
      │
      ●  Kilo Gateway oauth
      │
      ●  OpenAI api
      │
      └  2 credentials
      """.trimIndent().replace("\\u001B", "\u001B")

    val signedIn = OpenCodeKiloCliAdapter.parseAuthListOutput(0, signedInStdout, "")
    assertEquals(CliAuthStatus.SIGNED_IN, signedIn.authStatus)
    assertEquals(listOf("Kilo Gateway oauth", "OpenAI api"), signedIn.accounts)
    assertEquals("Kilo Gateway", OpenCodeKiloCliAdapter.extractLogoutProviderTarget("Kilo Gateway oauth"))
    assertEquals("OpenAI", OpenCodeKiloCliAdapter.extractLogoutProviderTarget("OpenAI api"))

    val signedOutStdout =
      """
      ┌  Credentials ~/.local/share/opencode/auth.json
      │
      └  0 credentials
      """.trimIndent()
    val signedOut = OpenCodeKiloCliAdapter.parseAuthListOutput(0, signedOutStdout, "")
    assertEquals(CliAuthStatus.SIGNED_OUT, signedOut.authStatus)
    assertTrue(signedOut.accounts.isEmpty())

    val mixedBulletsStdout =
      """
      ◆  GitHub Copilot (oauth)
      ✓  Anthropic api-key
      •  Custom Provider token
      """.trimIndent()
    val mixed = OpenCodeKiloCliAdapter.parseAuthListOutput(0, mixedBulletsStdout, "")
    assertEquals(CliAuthStatus.SIGNED_IN, mixed.authStatus)
    assertEquals(
      listOf("GitHub Copilot (oauth)", "Anthropic api-key", "Custom Provider token"),
      mixed.accounts,
    )
    assertEquals(
      "GitHub Copilot",
      OpenCodeKiloCliAdapter.extractLogoutProviderTarget("GitHub Copilot (oauth)"),
    )
    assertEquals(
      "Anthropic",
      OpenCodeKiloCliAdapter.extractLogoutProviderTarget("Anthropic api-key"),
    )
    assertEquals(
      "Custom Provider",
      OpenCodeKiloCliAdapter.extractLogoutProviderTarget("Custom Provider token"),
    )
  }

  @Test
  fun `parseModelsVerboseOutput classifies free vs paid models and sets supportsToolCalling false`() {
    val stdout =
      """
      █ █ █
      kilo/kilo-auto/free
      {
        "id": "kilo-auto/free",
        "providerID": "kilo",
        "name": "Kilo Auto Free",
        "limit": { "context": 200000 },
        "cost": { "input": 0, "output": 0 },
        "capabilities": { "toolcall": true, "reasoning": true }
      }
      openai/gpt-4o
      {
        "id": "gpt-4o",
        "providerID": "openai",
        "name": "GPT-4o",
        "limit": { "context": 128000 },
        "cost": { "input": 2.5, "output": 10.0 },
        "capabilities": { "toolcall": true }
      }
      """.trimIndent()

    val models = OpenCodeKiloCliAdapter.parseModelsVerboseOutput(stdout, "cli-kilo")
    assertEquals(2, models.size)

    val freeModel = models[0]
    assertEquals("kilo/kilo-auto/free", freeModel.id)
    assertEquals(ModelTier.FREE, freeModel.tier)
    assertTrue(freeModel.effectiveIsAlwaysFree)
    assertEquals(200_000, freeModel.contextWindowTokens)
    assertEquals(false, freeModel.supportsToolCalling)

    val paidModel = models[1]
    assertEquals("openai/gpt-4o", paidModel.id)
    assertEquals(ModelTier.PAID, paidModel.tier)
    assertFalse(paidModel.effectiveIsAlwaysFree)
    assertEquals(false, paidModel.supportsToolCalling)
  }

  @Test
  fun `runStreamingTurn uses verified flags, disables CLI tools in env, and streams reasoning and text`() =
    runTest {
      val fakeExecutor =
        RecordingCliExecutor(
          streamLines =
            listOf(
              false to "█ █ Kilo ASCII Banner (non-JSON line ignored)",
              false to """{"type":"reasoning","part":{"type":"reasoning","text":"Thinking step"}}""",
              false to """{"type":"text","part":{"type":"text","text":"Hello from CLI"}}""",
              false to """{"type":"step_finish","part":{"reason":"stop","tokens":{"input":11,"output":7}}}""",
            ),
          streamExitCode = 0,
        )
      val adapter = OpenCodeKiloCliAdapter(CliProviderCatalog.KILO)
      val events = mutableListOf<LlmStreamEvent>()

      val result =
        adapter.runStreamingTurn(
          executor = fakeExecutor,
          binaryPath = "/usr/local/bin/kilo",
          config = CliProviderConfig(cliId = "kilo", defaultModel = "kilo/kilo-auto/free", timeoutSeconds = 90),
          modelId = "kilo/kilo-auto/free",
          prompt = "Say hello",
          workingDir = "/root/project",
          effort = AgentEffort.HIGH,
          thinkingEnabled = true,
          onEvent = { ev -> events.add(ev) },
        )

      assertTrue(result.isSuccess)
      val turn = result.getOrThrow()
      assertEquals("Hello from CLI", turn.text)
      assertEquals("Thinking step", turn.reasoning)
      assertEquals(11, turn.inputTokens)
      assertEquals(7, turn.outputTokens)

      val spec = fakeExecutor.lastStreamingSpec!!
      assertTrue(spec.command.contains("--pure run --format json --agent shellpilot_chat"))
      assertTrue(spec.command.contains("-m 'kilo/kilo-auto/free'"))
      assertTrue(spec.command.contains("--thinking"))
      assertTrue(spec.command.contains("--variant high"))
      assertEquals("Say hello", spec.stdinText)
      assertEquals(90_000L, spec.timeoutMs)
      assertEquals(
        OpenCodeKiloCliAdapter.TOOLS_DISABLED_CONFIG_JSON,
        spec.extraEnv["KILO_CONFIG_CONTENT"],
      )
      assertTrue(events.any { it is LlmStreamEvent.ReasoningDelta && it.text == "Thinking step" })
      assertTrue(events.any { it is LlmStreamEvent.TextDelta && it.text == "Hello from CLI" })
      assertTrue(events.any { it is LlmStreamEvent.Usage && it.inputTokens == 11 && it.outputTokens == 7 })
      assertTrue(events.last() == LlmStreamEvent.Finished)
    }

  @Test
  fun `runStreamingTurn classifies 401 and 429 JSON error events`() = runTest {
    val authFailExecutor =
      RecordingCliExecutor(
        streamLines =
          listOf(
            false to
              """{"type":"error","error":{"name":"APIError","data":{"message":"Invalid API key","statusCode":401}}}""",
          ),
        streamExitCode = 1,
      )
    val adapter = OpenCodeKiloCliAdapter(CliProviderCatalog.OPENCODE)
    val authErr =
      adapter.runStreamingTurn(
        executor = authFailExecutor,
        binaryPath = "/usr/local/bin/opencode",
        config = CliProviderConfig(cliId = "opencode"),
        modelId = "openai/gpt-4o-mini",
        prompt = "hi",
        workingDir = "/root",
      ) {}
    assertTrue(authErr.isFailure)
    val authEx = authErr.exceptionOrNull() as CliInvocationException
    assertEquals(CliErrorKind.NOT_AUTHENTICATED, authEx.kind)

    val rateLimitExecutor =
      RecordingCliExecutor(
        streamLines =
          listOf(
            false to
              """{"type":"error","error":{"name":"APIError","data":{"message":"Rate limit exceeded","statusCode":429}}}""",
          ),
        streamExitCode = 1,
      )
    val rateErr =
      adapter.runStreamingTurn(
        executor = rateLimitExecutor,
        binaryPath = "/usr/local/bin/opencode",
        config = CliProviderConfig(cliId = "opencode"),
        modelId = "openai/gpt-4o-mini",
        prompt = "hi",
        workingDir = "/root",
      ) {}
    assertTrue(rateErr.isFailure)
    val rateEx = rateErr.exceptionOrNull() as CliInvocationException
    assertEquals(CliErrorKind.RATE_LIMITED, rateEx.kind)
  }

  @Test
  fun `detectBinaryAndVersion reports PROOT_NOT_READY when executor environment is unready`() = runTest {
    val adapter = OpenCodeKiloCliAdapter(CliProviderCatalog.OPENCODE)
    val unreadyExecutor =
      RecordingCliExecutor(
        envStatus = CliEnvironmentStatus(isReady = false, reason = "Rootfs missing"),
      )
    val probe = adapter.detectBinaryAndVersion(unreadyExecutor, CliProviderConfig("opencode"))
    assertEquals(CliInstallStatus.PROOT_NOT_READY, probe.installStatus)
    assertEquals(CliErrorKind.PROOT_NOT_READY, probe.errorKind)
  }

  @Test
  fun `HostCliProcessExecutor streams line by line and enforces timeout and cancellation`() = runTest {
    val executor = HostCliProcessExecutor()
    val streamed = Collections.synchronizedList(mutableListOf<String>())
    val exitCode =
      executor.runStreaming(
        CliExecutionSpec(
          command = "printf 'line1\n'; sleep 0.05; printf 'line2\n'",
          workingDir = "/tmp",
          timeoutMs = 5_000L,
        )
      ) { _, line ->
        streamed.add(line)
      }
    assertEquals(0, exitCode)
    assertEquals(listOf("line1", "line2"), streamed)

    var timedOut = false
    try {
      executor.runStreaming(
        CliExecutionSpec(
          command = "sleep 5",
          workingDir = "/tmp",
          timeoutMs = 1_000L,
        )
      ) { _, _ -> }
    } catch (_: CliTimeoutException) {
      timedOut = true
    }
    assertTrue("Expected CliTimeoutException", timedOut)

    val job =
      launch {
        executor.runStreaming(
          CliExecutionSpec(
            command = "sleep 10",
            workingDir = "/tmp",
            timeoutMs = 15_000L,
          )
        ) { _, _ -> }
      }
    delay(150)
    job.cancel()
    job.join()
    assertTrue(job.isCancelled)
  }

  @Test
  fun `runStreamingTurn sums tokens across multiple step_finish events`() = runTest {
    val fakeExecutor =
      RecordingCliExecutor(
        streamLines =
          listOf(
            false to """{"type":"text","part":{"type":"text","text":"Part 1. "}}""",
            false to """{"type":"step_finish","part":{"reason":"tool-calls","tokens":{"input":10,"output":4}}}""",
            false to """{"type":"text","part":{"type":"text","text":"Part 2."}}""",
            false to """{"type":"step_finish","part":{"reason":"stop","tokens":{"input":15,"output":6}}}""",
          ),
        streamExitCode = 0,
      )
    val adapter = OpenCodeKiloCliAdapter(CliProviderCatalog.KILO)
    val events = mutableListOf<LlmStreamEvent>()

    val result =
      adapter.runStreamingTurn(
        executor = fakeExecutor,
        binaryPath = "/usr/local/bin/kilo",
        config = CliProviderConfig(cliId = "kilo"),
        modelId = "kilo/kilo-auto/free",
        prompt = "Run",
        workingDir = "/root",
      ) { events.add(it) }

    assertTrue(result.isSuccess)
    val turn = result.getOrThrow()
    assertEquals("Part 1. Part 2.", turn.text)
    assertEquals(25, turn.inputTokens)
    assertEquals(10, turn.outputTokens)
    assertEquals(1, events.count { it == LlmStreamEvent.Finished })
  }

  @Test
  fun `CliStreamingTagFilter suppresses split shellpilot_tool_call blocks and preserves text`() {
    val events = mutableListOf<LlmStreamEvent>()
    val filter = LiveAgentLlmClient.CliStreamingTagFilter(mode = AgentMode.BUILD) { events.add(it) }

    filter.accept(LlmStreamEvent.TextDelta("Let me inspect "))
    filter.accept(LlmStreamEvent.TextDelta("<shell"))
    filter.accept(LlmStreamEvent.TextDelta("pilot_tool_call>\n{\"name\":\"read_file\",\"arguments\":{\"path\":\"a.kt\"}}\n</shellpi"))
    filter.accept(LlmStreamEvent.TextDelta("lot_tool_call>Check 2 < 5"))
    filter.accept(LlmStreamEvent.Finished)

    val streamedText = events.filterIsInstance<LlmStreamEvent.TextDelta>().joinToString("") { it.text }
    assertEquals("Let me inspect Check 2 < 5", streamedText)
    assertTrue(events.any { it is LlmStreamEvent.ToolCallStarted })
    assertEquals(LlmStreamEvent.Finished, events.last())
  }

  @Test
  fun `CliProviderCatalog defines all 7 CLI providers with unique cliId and providerId`() {
    val defs = CliProviderCatalog.DEFAULT_DEFINITIONS
    assertEquals(7, defs.size)
    val cliIds = defs.map { it.cliId }
    assertEquals(listOf("opencode", "kilo", "claude", "antigravity", "codex", "deepseek", "aider"), cliIds)
    val providerIds = defs.map { it.providerId }
    assertEquals(7, providerIds.distinct().size)
  }

  @Test
  fun `adapters for all 7 CLIs produce default flagship models without probing`() = runTest {
    val fakeExecutor = RecordingCliExecutor()
    val defs = CliProviderCatalog.DEFAULT_DEFINITIONS

    for (def in defs) {
      val adapter = OpenCodeKiloCliAdapter(def)
      val modelsResult = adapter.listModels(
        executor = fakeExecutor,
        binaryPath = "/bin/${def.binaryName}",
        config = CliProviderConfig(cliId = def.cliId),
      )
      assertTrue("Models for ${def.cliId} should succeed", modelsResult.isSuccess)
      val models = modelsResult.getOrThrow()
      assertTrue("Models for ${def.cliId} should not be empty", models.isNotEmpty())
    }
  }

  @Test
  fun `Claude Code adapter builds -p command and parses Claude JSON stream`() = runTest {
    val fakeExecutor =
      RecordingCliExecutor(
        streamLines =
          listOf(
            false to """{"type":"content_block_delta","delta":{"type":"text_delta","text":"Hello from Claude"}}""",
            false to """{"type":"message_delta","usage":{"output_tokens":12}}""",
          ),
      )
    val adapter = OpenCodeKiloCliAdapter(CliProviderCatalog.CLAUDE)
    val events = mutableListOf<LlmStreamEvent>()

    val result =
      adapter.runStreamingTurn(
        executor = fakeExecutor,
        binaryPath = "/root/.npm-global/bin/claude",
        config = CliProviderConfig(cliId = "claude"),
        modelId = "claude-3-7-sonnet-20250219",
        prompt = "Explain quantum computing",
        workingDir = "/root",
      ) { events.add(it) }

    assertTrue(result.isSuccess)
    val turn = result.getOrThrow()
    assertEquals("Hello from Claude", turn.text)
    assertEquals(12, turn.outputTokens)
    val executedCmd = fakeExecutor.lastStreamingSpec!!.command
    assertTrue(executedCmd.contains("-p 'Explain quantum computing'"))
    assertTrue(executedCmd.contains("--output-format json"))
    assertTrue(executedCmd.contains("--model 'claude-3-7-sonnet-20250219'"))
  }

  @Test
  fun `Aider adapter builds --message command and streams plain text lines`() = runTest {
    val fakeExecutor =
      RecordingCliExecutor(
        streamLines =
          listOf(
            false to "Applied changes to src/main.rs",
            false to "All unit tests passed successfully.",
          ),
      )
    val adapter = OpenCodeKiloCliAdapter(CliProviderCatalog.AIDER)
    val events = mutableListOf<LlmStreamEvent>()

    val result =
      adapter.runStreamingTurn(
        executor = fakeExecutor,
        binaryPath = "/usr/local/bin/aider",
        config = CliProviderConfig(cliId = "aider"),
        modelId = "gpt-4o",
        prompt = "Fix the build",
        workingDir = "/root",
      ) { events.add(it) }

    assertTrue(result.isSuccess)
    val turn = result.getOrThrow()
    assertTrue(turn.text.contains("Applied changes to src/main.rs"))
    assertTrue(turn.text.contains("All unit tests passed successfully."))
    val executedCmd = fakeExecutor.lastStreamingSpec!!.command
    assertTrue(executedCmd.contains("--message 'Fix the build'"))
    assertTrue(executedCmd.contains("--no-git"))
    assertTrue(executedCmd.contains("--yes-always"))
    assertTrue(executedCmd.contains("--model 'gpt-4o'"))
  }

  private class RecordingCliExecutor(
    private val envStatus: CliEnvironmentStatus = CliEnvironmentStatus(isReady = true),
    private val streamLines: List<Pair<Boolean, String>> = emptyList(),
    private val streamExitCode: Int = 0,
  ) : CliProcessExecutor {
    var lastStreamingSpec: CliExecutionSpec? = null

    override fun checkEnvironment(): CliEnvironmentStatus = envStatus

    override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
      CliBufferedResult(0, "", "")

    override suspend fun runStreaming(
      spec: CliExecutionSpec,
      onLine: suspend (isStderr: Boolean, line: String) -> Unit,
    ): Int {
      lastStreamingSpec = spec
      streamLines.forEach { (isStderr, line) -> onLine(isStderr, line) }
      return streamExitCode
    }

    override fun startInteractive(
      command: String,
      workingDir: String,
      extraEnv: Map<String, String>,
      onOutputChunk: (String) -> Unit,
      onExit: (Int) -> Unit,
    ): Result<CliInteractiveHandle> = Result.failure(UnsupportedOperationException())

    override fun cancelAllActive() = Unit
  }
}
