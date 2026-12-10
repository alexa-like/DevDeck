package com.shellpilot.app

import com.shellpilot.app.data.cli.CliBufferedResult
import com.shellpilot.app.data.cli.CliEnvironmentStatus
import com.shellpilot.app.data.cli.CliExecutionSpec
import com.shellpilot.app.data.cli.CliInteractiveHandle
import com.shellpilot.app.data.cli.CliProcessExecutor
import com.shellpilot.app.data.cli.HostCliProcessExecutor
import com.shellpilot.app.data.cli.OpenCodeKiloCliAdapter
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.repository.LlmStreamEvent
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Verifies [OpenCodeKiloCliAdapter] directly against the real local x86_64 binaries (`opencode` and
 * `kilo`) in an isolated temp XDG environment when installed at `/tmp/cli-verify`.
 */
class RealCliBinaryVerificationTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private val opencodeBin = File("/tmp/cli-verify/node_modules/.bin/opencode")
  private val kiloBin = File("/tmp/cli-verify/node_modules/.bin/kilo")

  @Test
  fun `real opencode and kilo binaries verify detection, auth list, logout, models, and streaming run with tools disabled`() =
    runTest {
      assumeTrue(
        "Skipping real binary test: /tmp/cli-verify binaries not present",
        opencodeBin.canExecute() && kiloBin.canExecute(),
      )

      verifyRealBinary(
        binaryFile = opencodeBin,
        definition = CliProviderCatalog.OPENCODE,
        xdgSubdir = "opencode",
      )
      verifyRealBinary(
        binaryFile = kiloBin,
        definition = CliProviderCatalog.KILO,
        xdgSubdir = "kilo",
      )
    }

  private suspend fun verifyRealBinary(
    binaryFile: File,
    definition: com.shellpilot.app.domain.model.CliProviderDefinition,
    xdgSubdir: String,
  ) {
    val sandboxRoot = tempFolder.newFolder("sandbox-$xdgSubdir")
    val homeDir = File(sandboxRoot, "home").apply { mkdirs() }
    val dataDir = File(sandboxRoot, "xdg-data").apply { mkdirs() }
    val configDir = File(sandboxRoot, "xdg-config").apply { mkdirs() }
    val cacheDir = File(sandboxRoot, "xdg-cache").apply { mkdirs() }
    val stateDir = File(sandboxRoot, "xdg-state").apply { mkdirs() }
    val workDir = File(sandboxRoot, "workdir").apply { mkdirs() }

    val server = MockWebServer()
    val capturedRequests = Collections.synchronizedList(mutableListOf<Pair<String, String>>())
    server.dispatcher =
      object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          val path = request.path.orEmpty()
          val body = request.body.readUtf8()
          capturedRequests.add(path to body)
          return when {
            path.endsWith("/chat/completions") ->
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(
                  listOf(
                    """data: {"id":"cmpl-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":"PONG_FROM_MOCK"},"finish_reason":null}]}""",
                    "",
                    """data: {"id":"cmpl-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":9,"completion_tokens":4}}""",
                    "",
                    "data: [DONE]",
                    "",
                  ).joinToString("\n")
                )
            path.endsWith("/responses") ->
              MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody(
                  listOf(
                    """event: response.created""" +
                      "\n" +
                      """data: {"type":"response.created","sequence_number":0,"response":{"id":"resp_1","object":"response","status":"in_progress","output":[]}}""",
                    """event: response.in_progress""" +
                      "\n" +
                      """data: {"type":"response.in_progress","sequence_number":1,"response":{"id":"resp_1","object":"response","status":"in_progress","output":[]}}""",
                    """event: response.output_item.added""" +
                      "\n" +
                      """data: {"type":"response.output_item.added","sequence_number":2,"output_index":0,"item":{"id":"msg_1","type":"message","status":"in_progress","role":"assistant","content":[]}}""",
                    """event: response.content_part.added""" +
                      "\n" +
                      """data: {"type":"response.content_part.added","sequence_number":3,"item_id":"msg_1","output_index":0,"content_index":0,"part":{"type":"output_text","text":""}}""",
                    """event: response.output_text.delta""" +
                      "\n" +
                      """data: {"type":"response.output_text.delta","sequence_number":4,"item_id":"msg_1","output_index":0,"content_index":0,"delta":"PONG_FROM_MOCK"}""",
                    """event: response.output_text.done""" +
                      "\n" +
                      """data: {"type":"response.output_text.done","sequence_number":5,"item_id":"msg_1","output_index":0,"content_index":0,"text":"PONG_FROM_MOCK"}""",
                    """event: response.content_part.done""" +
                      "\n" +
                      """data: {"type":"response.content_part.done","sequence_number":6,"item_id":"msg_1","output_index":0,"content_index":0,"part":{"type":"output_text","text":"PONG_FROM_MOCK"}}""",
                    """event: response.output_item.done""" +
                      "\n" +
                      """data: {"type":"response.output_item.done","sequence_number":7,"output_index":0,"item":{"id":"msg_1","type":"message","status":"completed","role":"assistant","content":[{"type":"output_text","text":"PONG_FROM_MOCK"}]}}""",
                    """event: response.completed""" +
                      "\n" +
                      """data: {"type":"response.completed","sequence_number":8,"response":{"id":"resp_1","object":"response","status":"completed","output":[{"id":"msg_1","type":"message","status":"completed","role":"assistant","content":[{"type":"output_text","text":"PONG_FROM_MOCK"}]}],"usage":{"input_tokens":10,"output_tokens":5,"total_tokens":15}}}""",
                  ).joinToString("\n\n", postfix = "\n\n")
                )
            else -> MockResponse().setResponseCode(404)
          }
        }
      }
    server.start()

    try {
      val baseUrl = server.url("/v1").toString().trimEnd('/')
      val cliConfigDir = File(configDir, xdgSubdir).apply { mkdirs() }
      val configFileName = if (xdgSubdir == "kilo") "kilo.json" else "opencode.json"
      File(cliConfigDir, configFileName).writeText(
        """
        {
          "provider": {
            "openai": {
              "options": {
                "baseURL": "$baseUrl"
              }
            }
          }
        }
        """.trimIndent()
      )

      val executor =
        IsolatedHomeCliExecutor(
          delegate = HostCliProcessExecutor(),
          envOverrides =
            mapOf(
              "HOME" to homeDir.absolutePath,
              "XDG_DATA_HOME" to dataDir.absolutePath,
              "XDG_CONFIG_HOME" to configDir.absolutePath,
              "XDG_CACHE_HOME" to cacheDir.absolutePath,
              "XDG_STATE_HOME" to stateDir.absolutePath,
            ),
        )
      val adapter = OpenCodeKiloCliAdapter(definition)
      val testModel = "openai/gpt-5.4-mini"
      val config =
        CliProviderConfig(
          cliId = definition.cliId,
          binaryPathOverride = binaryFile.absolutePath,
          defaultModel = testModel,
          timeoutSeconds = 45,
        )

      // 1. Detect binary and version
      val probe = adapter.detectBinaryAndVersion(executor, config)
      assertEquals("${definition.cliId} install status", CliInstallStatus.INSTALLED, probe.installStatus)
      assertEquals(binaryFile.absolutePath, probe.resolvedBinaryPath)
      assertNotNull("${definition.cliId} version must parse", probe.version)

      // 2. Clean home -> signed out
      val cleanAuth = adapter.checkAuthStatus(executor, binaryFile.absolutePath, config)
      assertEquals("${definition.cliId} initial auth", CliAuthStatus.SIGNED_OUT, cleanAuth.authStatus)

      // 3. Seed auth.json -> signed in
      val authDir = File(dataDir, xdgSubdir).apply { mkdirs() }
      File(authDir, "auth.json").writeText(
        """{"openai":{"type":"api","key":"sk-local-test-key"}}"""
      )
      val signedInAuth = adapter.checkAuthStatus(executor, binaryFile.absolutePath, config)
      assertEquals("${definition.cliId} seeded auth", CliAuthStatus.SIGNED_IN, signedInAuth.authStatus)
      assertTrue(signedInAuth.accounts.any { it.contains("OpenAI", ignoreCase = true) })

      // 4. Models list parses model entry
      val modelsRes = adapter.listModels(executor, binaryFile.absolutePath, config, refresh = false)
      assertTrue("${definition.cliId} models should succeed", modelsRes.isSuccess)
      assertTrue(
        "${definition.cliId} models should contain $testModel",
        modelsRes.getOrThrow().any { it.id == testModel },
      )

      // 5. Real streaming run against MockWebServer with tools disabled
      val events = mutableListOf<LlmStreamEvent>()
      val turnRes =
        adapter.runStreamingTurn(
          executor = executor,
          binaryPath = binaryFile.absolutePath,
          config = config,
          modelId = testModel,
          prompt = "Reply with PONG_FROM_MOCK",
          workingDir = workDir.absolutePath,
          effort = AgentEffort.LOW,
          thinkingEnabled = false,
          onEvent = { ev -> events.add(ev) },
        )
      assertTrue("${definition.cliId} turn error: ${turnRes.exceptionOrNull()}", turnRes.isSuccess)
      assertTrue(turnRes.getOrThrow().text.contains("PONG_FROM_MOCK"))

      // Verify outgoing LLM request had built-in tools stripped/disabled
      val completionReq =
        capturedRequests.firstOrNull { (path, _) ->
          path.endsWith("/chat/completions") || path.endsWith("/responses")
        }
      assertNotNull("${definition.cliId} should hit mock LLM endpoint", completionReq)
      val reqJson = JSONObject(completionReq!!.second)
      val toolsArr = reqJson.optJSONArray("tools")
      assertTrue(
        "${definition.cliId} must send zero built-in tools, saw: $toolsArr",
        toolsArr == null || toolsArr.length() == 0,
      )

      // 6. Real logout clears credentials back to SIGNED_OUT
      val logoutRes = adapter.logout(executor, binaryFile.absolutePath, signedInAuth.accounts)
      assertTrue("${definition.cliId} logout error: ${logoutRes.exceptionOrNull()}", logoutRes.isSuccess)
      val afterLogout = adapter.checkAuthStatus(executor, binaryFile.absolutePath, config)
      assertEquals("${definition.cliId} post-logout auth", CliAuthStatus.SIGNED_OUT, afterLogout.authStatus)

      assertNotNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    } finally {
      server.shutdown()
    }
  }

  private class IsolatedHomeCliExecutor(
    private val delegate: HostCliProcessExecutor,
    private val envOverrides: Map<String, String>,
  ) : CliProcessExecutor {
    override fun checkEnvironment(): CliEnvironmentStatus = delegate.checkEnvironment()

    override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
      delegate.runBuffered(spec.copy(extraEnv = envOverrides + spec.extraEnv))

    override suspend fun runStreaming(
      spec: CliExecutionSpec,
      onLine: suspend (isStderr: Boolean, line: String) -> Unit,
    ): Int = delegate.runStreaming(spec.copy(extraEnv = envOverrides + spec.extraEnv), onLine)

    override fun startInteractive(
      command: String,
      workingDir: String,
      extraEnv: Map<String, String>,
      onOutputChunk: (String) -> Unit,
      onExit: (Int) -> Unit,
    ): Result<CliInteractiveHandle> =
      delegate.startInteractive(command, workingDir, envOverrides + extraEnv, onOutputChunk, onExit)

    override fun cancelAllActive() = delegate.cancelAllActive()
  }
}
