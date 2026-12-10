package com.shellpilot.app.domain.agent

import java.io.File

data class ClaudeBridgePaths(
  val hostBridgeDir: File,
  val guestBridgeScriptPath: String,
)

interface ClaudeBridgeProcessHandle {
  val isAlive: Boolean
  fun writeLine(line: String): Boolean
  fun stop()
}

data class EphemeralGuestSecretFile(
  val hostFile: File,
  val guestPath: String,
  val cleanup: () -> Unit,
)

/**
 * Abstraction for deploying and communicating with the official
 * `@anthropic-ai/claude-agent-sdk` Node.js bridge inside ShellPilot's Linux environment.
 */
interface ClaudeBridgeTransport {
  fun isRuntimeReady(): Boolean

  fun guestWorkspacePath(projectId: String): String

  suspend fun ensureBridgeInstalled(
    onProgressLine: (String) -> Unit = {},
  ): Result<ClaudeBridgePaths>

  fun startBridgeProcess(
    projectId: String,
    guestWorkingDir: String,
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ClaudeBridgeProcessHandle>

  suspend fun writeEphemeralSecretFile(
    prefix: String,
    content: String,
  ): Result<EphemeralGuestSecretFile>
}
