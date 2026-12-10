package com.shellpilot.app

import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.repository.AgentLlmClient
import com.shellpilot.app.domain.repository.LlmTurnResponse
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
class AgentEngineApprovalTest {
  @get:Rule val tempFolder = TemporaryFolder()

  private val sampleProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "feat/jwt-rotation",
      sandboxImage = "node:22-alpine",
      remotePath = "/workspace/edge-gateway-ts",
    )

  @Test
  fun `fileToolExecutor blocks unapproved mutating write_file`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    repo.writeFile(
      sampleProject.id,
      "server/src/auth/jwt_guard.ts",
      "// TODO: reject missing kid before cache lookup\nconst signingKey = jwksCache.getOrDefault(keyId);\n",
    )
    val executor = FileToolExecutor(repo)

    val unapprovedWrite =
      AgentToolCall.WriteFile(
        id = "w1",
        path = "server/src/auth/jwt_guard.ts",
        originalContent = "",
        proposedContent = "// unauthorized",
        diffPreview = emptyList(),
        summary = "test",
        approvalStatus = ApprovalStatus.PENDING_APPROVAL,
      )

    val result = executor.dispatchToolCall(sampleProject.id, unapprovedWrite)
    assertFalse(result.success)
    assertTrue(result.jsonPayload.contains("HITL_APPROVAL_REQUIRED"))
  }

  @Test
  fun `agentOrchestrator pauses for HITL edit and applies edited content to disk`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    repo.writeFile(
      sampleProject.id,
      "server/src/auth/jwt_guard.ts",
      "// TODO: reject missing kid before cache lookup\nconst signingKey = jwksCache.getOrDefault(keyId);\n",
    )
    val executor = FileToolExecutor(repo)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = executor,
        stepDelayMs = 0L,
        dispatcher = dispatcher,
      )

    orchestrator.startTask(sampleProject, "Harden jwt_guard.ts")

    val awaiting =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
          as AgentLoopState.AwaitingApproval
      }

    val editedCode = "// Edited by operator\nexport const hardened = true;\n"
    orchestrator.submitApprovalDecision(
      awaiting.toolCall.id,
      HitlDecision.EditAndApprove(editedCode),
    )

    val completed =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      }
    assertTrue(completed is AgentLoopState.Completed)

    val saved = repo.readFile(sampleProject.id, "server/src/auth/jwt_guard.ts").getOrThrow()
    assertEquals(editedCode, saved)
  }

  @Test
  fun `agentOrchestrator adapts when operator rejects with feedback`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    repo.writeFile(
      sampleProject.id,
      "server/src/auth/jwt_guard.ts",
      "// TODO: reject missing kid before cache lookup\nconst signingKey = jwksCache.getOrDefault(keyId);\n",
    )
    val executor = FileToolExecutor(repo)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = executor,
        stepDelayMs = 0L,
        dispatcher = dispatcher,
      )

    orchestrator.startTask(sampleProject, "Harden jwt_guard.ts")

    val firstPending =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
          as AgentLoopState.AwaitingApproval
      }

    orchestrator.submitApprovalDecision(
      firstPending.toolCall.id,
      HitlDecision.Reject("Include explicit kid check comment"),
    )

    val revisedPending =
      withTimeout(3000) {
        orchestrator.loopState.first {
          it is AgentLoopState.AwaitingApproval && it.toolCall.id != firstPending.toolCall.id
        } as AgentLoopState.AwaitingApproval
      }

    val revisedWrite = revisedPending.toolCall as AgentToolCall.WriteFile
    assertTrue(revisedWrite.proposedContent.contains("Include explicit kid check comment"))

    orchestrator.submitApprovalDecision(revisedWrite.id, HitlDecision.Approve)

    withTimeout(3000) {
      orchestrator.loopState.first { it is AgentLoopState.Completed }
    }
  }

  @Test
  fun `agentOrchestrator abort cancels suspended HITL task immediately`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    repo.writeFile(
      sampleProject.id,
      "server/src/auth/jwt_guard.ts",
      "// TODO: reject missing kid before cache lookup\nconst signingKey = jwksCache.getOrDefault(keyId);\n",
    )
    val executor = FileToolExecutor(repo)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = executor,
        stepDelayMs = 0L,
        dispatcher = dispatcher,
      )

    orchestrator.startTask(sampleProject, "Harden jwt_guard.ts")

    withTimeout(3000) {
      orchestrator.loopState.first { it is AgentLoopState.AwaitingApproval }
    }

    orchestrator.abort()
    assertTrue(orchestrator.loopState.value is AgentLoopState.Aborted)
  }

  @Test
  fun `plan mode prevents code writes and command execution in local orchestrator loop`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_plan_local"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    val originalCode = "// original file\nexport const safe = true;\n"
    repo.writeFile(sampleProject.id, "server/src/auth/jwt_guard.ts", originalCode)

    val executor = FileToolExecutor(repo)
    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = executor,
        stepDelayMs = 0L,
        dispatcher = dispatcher,
      )

    orchestrator.startTask(
      project = sampleProject,
      userPrompt = "Harden jwt_guard.ts and run test",
      mode = AgentMode.PLAN,
      effort = AgentEffort.EXTRA_HIGH,
    )

    val completed =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      } as AgentLoopState.Completed
    assertTrue(completed.summary.contains("Plan mode active"))

    val contentAfter = repo.readFile(sampleProject.id, "server/src/auth/jwt_guard.ts").getOrThrow()
    assertEquals(originalCode, contentAfter)
  }

  @Test
  fun `plan mode blocks code writes and run_command while allowing README edits in live LLM loop`() = runTest {
    val dispatcher = UnconfinedTestDispatcher(testScheduler)
    val repo = LocalWorkspaceFileRepository(tempFolder.newFolder("ws_plan_llm"), dispatcher)
    repo.ensureProjectInitialized(sampleProject.id)
    repo.writeFile(sampleProject.id, "src/app.ts", "export const untouched = 1;\n")
    repo.writeFile(sampleProject.id, "README.md", "# Old\n")

    var turnIndex = 0
    val fakeLlm =
      object : AgentLlmClient {
        override suspend fun isConfigured(): Boolean = true
        override suspend fun testConnection(): Result<String> = Result.success("ok")
        override suspend fun planNextTurn(
          project: ProjectContext,
          conversation: List<AgentMessage>,
          workspaceFiles: List<String>,
          mode: AgentMode,
          effort: AgentEffort,
          onTokenDelta: (String) -> Unit,
        ): Result<LlmTurnResponse> {
          assertEquals(AgentMode.PLAN, mode)
          assertEquals(AgentEffort.HIGH, effort)
          turnIndex++
          return when (turnIndex) {
            1 ->
              Result.success(
                LlmTurnResponse(
                  assistantMessage = "",
                  toolCalls =
                    listOf(
                      AgentToolCall.WriteFile(
                        id = "tc-code",
                        path = "src/app.ts",
                        originalContent = "",
                        proposedContent = "export const untouched = 2;\n",
                        diffPreview = emptyList(),
                        summary = "Modify code",
                      ),
                      AgentToolCall.RunCommand(
                        id = "tc-cmd",
                        command = "npm test",
                        workingDir = project.remotePath,
                      ),
                      AgentToolCall.WriteFile(
                        id = "tc-readme",
                        path = "README.md",
                        originalContent = "# Old\n",
                        proposedContent = "# Plan Updated\n",
                        diffPreview = emptyList(),
                        summary = "Update README",
                        approvalStatus = ApprovalStatus.APPROVED,
                      ),
                    ),
                  providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                  modelUsed = "gpt-4o",
                )
              )
            else ->
              Result.success(
                LlmTurnResponse(
                  assistantMessage = "Architecture plan ready.",
                  toolCalls = emptyList(),
                  providerUsed = LlmProviderType.OPENAI_COMPATIBLE,
                  modelUsed = "gpt-4o",
                )
              )
          }
        }
      }

    val orchestrator =
      AgentOrchestrator(
        fileRepository = repo,
        toolExecutor = FileToolExecutor(repo),
        stepDelayMs = 0L,
        dispatcher = dispatcher,
        llmClient = fakeLlm,
      )
    orchestrator.setAutoAllowSession(true)

    orchestrator.startTask(
      project = sampleProject,
      userPrompt = "Plan updates",
      mode = AgentMode.PLAN,
      effort = AgentEffort.HIGH,
    )

    val completed =
      withTimeout(3000) {
        orchestrator.loopState.first { it is AgentLoopState.Completed }
      } as AgentLoopState.Completed
    assertEquals("Architecture plan ready.", completed.summary)

    // Code file stays untouched; README.md was allowed to update
    assertEquals("export const untouched = 1;\n", repo.readFile(sampleProject.id, "src/app.ts").getOrThrow())
    assertEquals("# Plan Updated\n", repo.readFile(sampleProject.id, "README.md").getOrThrow())
  }

  @Test
  fun `model selector labels omit provider prefix and effort includes Easy through Extra High`() {
    assertEquals(
      "gpt-4o",
      ChatModelSelection.SpecificModel("openrouter", "OpenRouter", "openai/gpt-4o").displayLabel(),
    )
    assertEquals(
      "Auto",
      ChatModelSelection.ProviderAuto("openai", "openai", "OpenAI").displayLabel(),
    )
    assertEquals("Low", AgentEffort.LOW.label)
    assertEquals("Medium", AgentEffort.MEDIUM.label)
    assertEquals("High", AgentEffort.HIGH.label)
    assertEquals("Extra High", AgentEffort.EXTRA_HIGH.label)
  }
}
