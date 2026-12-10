package com.shellpilot.app

import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.market.MarketStreamEngine
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.ui.terminal.AnsiParser
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class SandboxAndMarketStreamTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private val apiProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "feat/jwt-rotation",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/edge-gateway-ts",
    )

  @Test
  fun `ansiParser strips escape sequences and preserves readable text`() {
    val raw = "\u001B[32mPASS\u001B[0m server/src/auth/jwt_guard.test.ts"
    val parsedLight = AnsiParser.parse(raw, isDarkTheme = false)
    val parsedDark = AnsiParser.parse(raw, isDarkTheme = true)

    assertEquals("PASS server/src/auth/jwt_guard.test.ts", parsedLight.text)
    assertEquals("PASS server/src/auth/jwt_guard.test.ts", parsedDark.text)
    assertTrue(parsedLight.spanStyles.isNotEmpty())
  }

  @Test
  fun `marketStreamEngine ring buffer absorbs high-frequency bursts without stalling`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val engine =
      MarketStreamEngine(
        dispatcher = dispatcher,
        ringCapacity = 64,
        flushIntervalMs = 50L,
      )
    try {
      engine.injectBurst(250)
      val snapshot = engine.telemetry.value
      assertEquals(250L, snapshot.totalIngested)
      assertTrue(snapshot.droppedOrConflated > 0L)
      assertEquals(64, engine.recentRingTicks().size)
      assertTrue(snapshot.latestBySymbol.containsKey("BTC-USD"))
    } finally {
      engine.close()
    }
  }

  @Test
  fun `sandboxTerminalClient rejects insecure endpoints and does not fake command success`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    repo.ensureProjectInitialized(apiProject.id)
    val client =
      SandboxTerminalClient(
        fileRepository = repo,
        dispatcher = dispatcher,
      )
    try {
      assertEquals(SandboxConnectionState.DISCONNECTED, client.observeConnectionState().value)
      assertTrue(client.connectRemote("http://insecure", "", apiProject.id).isFailure)

      val result = client.executeCommand(apiProject.id, "npm test", apiProject.remotePath)
      assertTrue(result.isFailure)
      assertEquals(1, client.observeLastExitCode().value)
      assertEquals(listOf("npm test"), client.observeCommandHistory().value)
      assertTrue(client.observeTerminalStream().value.none { it.text.contains("simulated-exec", ignoreCase = true) })
    } finally {
      client.close()
    }
  }

  @Test
  fun `query_market_snapshot auto-executes as read-only tool and returns live ticks`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    val market = MarketStreamEngine(dispatcher = dispatcher, flushIntervalMs = 50L)
    try {
      market.injectBurst(12)
      val executor = FileToolExecutor(repo, marketStreamSource = market)

      val call =
        AgentToolCall.QueryMarketSnapshot(
          id = "mkt-1",
          symbols = listOf("BTC-USD", "ETH-USD"),
          approvalStatus = ApprovalStatus.AUTO_PERMITTED,
        )
      val result = executor.dispatchToolCall(apiProject.id, call)
      assertTrue(result.success)
      assertTrue(result.jsonPayload.contains("BTC-USD"))
      assertTrue(result.jsonPayload.contains("conflated_dropped"))
    } finally {
      market.close()
    }
  }

  @Test
  fun `agentOrchestrator self-debugs failed test run after HITL fix approval`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    repo.ensureProjectInitialized(apiProject.id)
    repo.writeFile(
      apiProject.id,
      "server/src/auth/jwt_guard.ts",
      "export async function verifyBearerToken(header: any, token: string) {\n  // TODO: reject missing kid before cache lookup\n  const signingKey = jwksCache.getOrDefault(keyId);\n  return !!signingKey;\n}\n",
    )
    val terminal = SandboxTerminalClient(fileRepository = repo, dispatcher = dispatcher)
    val commandCount = AtomicInteger()
    val sandbox =
      object : SandboxTransport by terminal {
        override suspend fun executeCommand(
          projectId: String,
          command: String,
          workingDir: String,
        ): Result<CommandExecutionResult> {
          val exitCode = if (commandCount.incrementAndGet() == 1) 1 else 0
          return Result.success(
            CommandExecutionResult(
              command = command,
              exitCode = exitCode,
              stdout = if (exitCode == 0) "Tests passed" else "",
              stderr = if (exitCode != 0) "Test failed" else "",
              durationMs = 1L,
              sandboxMode = SandboxConnectionState.LOCAL_PROOT,
            )
          )
        }
      }
    val market = MarketStreamEngine(dispatcher = dispatcher, flushIntervalMs = 50L)
    try {
      val executor = FileToolExecutor(repo, sandboxTransport = sandbox, marketStreamSource = market)
      val orchestrator =
        AgentOrchestrator(
          fileRepository = repo,
          toolExecutor = executor,
          stepDelayMs = 0L,
          dispatcher = dispatcher,
        )

      orchestrator.startTask(apiProject, "Run test and self-debug")

      // 1. Approve initial failing npm test
      val cmdPending1 =
        withTimeout(3000) {
          orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
            as AgentLoopState.AwaitingApproval
        }
      assertTrue(cmdPending1.toolCall is AgentToolCall.RunCommand)
      orchestrator.submitApprovalDecision(cmdPending1.toolCall.id, HitlDecision.Approve)

      // 2. Agent observes exit code 1 and queues self-debug write_file patch
      val fixPending =
        withTimeout(3000) {
          orchestrator.loopState.first {
            it is AgentLoopState.AwaitingApproval && it.toolCall.id != cmdPending1.toolCall.id
          } as AgentLoopState.AwaitingApproval
        }
      assertTrue(fixPending.toolCall is AgentToolCall.WriteFile)
      orchestrator.submitApprovalDecision(fixPending.toolCall.id, HitlDecision.Approve)

      // 3. Agent re-queues npm test after applying fix
      val retryPending =
        withTimeout(3000) {
          orchestrator.loopState.first {
            it is AgentLoopState.AwaitingApproval && it.toolCall.id != fixPending.toolCall.id
          } as AgentLoopState.AwaitingApproval
        }
      assertTrue(retryPending.toolCall is AgentToolCall.RunCommand)
      orchestrator.submitApprovalDecision(retryPending.toolCall.id, HitlDecision.Approve)

      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      }
      assertEquals(2, commandCount.get())
      val patched = repo.readFile(apiProject.id, "server/src/auth/jwt_guard.ts").getOrThrow()
      assertFalse(patched.contains("TODO: reject missing kid"))
    } finally {
      terminal.close()
      market.close()
    }
  }
}
