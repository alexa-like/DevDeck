package com.shellpilot.app

import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.domain.agent.AgentOrchestrator
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ProjectContext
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
class Phase1EngineTest {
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
}
