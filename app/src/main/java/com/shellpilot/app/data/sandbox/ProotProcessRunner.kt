package com.shellpilot.app.data.sandbox

import android.content.Context
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateCheck
import com.shellpilot.app.domain.model.ProotSetupProgress
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Bridges ProotLinuxManager execution, setup provisioning, and diagnostics
 * with SandboxTerminalClient.
 */
class ProotProcessRunner(
  context: Context,
  val linuxManager: ProotLinuxManager = ProotLinuxManager(context),
) {

  val runtimeManager: LinuxRuntimeManager = LinuxRuntimeManager(context, linuxManager)

  fun sessionManager(): LinuxSessionManager = runtimeManager.sessionManager

  fun performHealthCheck(): LinuxRuntimeHealthReport = runtimeManager.performHealthCheck()

  fun resetRuntimeKeepingProjects(): Result<Unit> = runtimeManager.resetRuntimeKeepingProjects()

  suspend fun installToolchain(tool: String, onLog: (String) -> Unit): Result<String> =
    runtimeManager.installToolchainPackage(tool, onLog)

  fun initializeIfNeeded() = linuxManager.initializeIfNeeded()

  fun isAvailable(): Boolean = linuxManager.isProotAvailable()

  fun isReadyForExecution(): Boolean = linuxManager.isReadyForExecution()

  fun observeEnvironment(): StateFlow<ProotEnvironmentSnapshot> = linuxManager.environmentSnapshot

  fun observeSetupProgress(): StateFlow<ProotSetupProgress> = linuxManager.setupProgress

  fun refreshEnvironment(): ProotEnvironmentSnapshot = linuxManager.refreshEnvironmentSnapshot()

  suspend fun setupUbuntuBase(forceReinstall: Boolean = false): Result<Unit> =
    linuxManager.setupUbuntuBase(forceReinstall)

  suspend fun setupDeveloperPackages(forceReinstall: Boolean = false): Result<Unit> =
    linuxManager.setupDeveloperPackages(forceReinstall)

  suspend fun setupUbuntuAndDevTools(forceReinstall: Boolean = false): Result<Unit> =
    linuxManager.setupUbuntuAndDevTools(forceReinstall)

  suspend fun checkUbuntuPackageUpdates(): Result<ProotPackageUpdateCheck> =
    linuxManager.checkUbuntuPackageUpdates()

  suspend fun updateUbuntuPackages(): Result<Unit> = linuxManager.updateUbuntuPackages()

  fun pauseUbuntuSetup() = linuxManager.pauseUbuntuSetup()

  fun resumeUbuntuSetup() = linuxManager.resumeUbuntuSetup()

  suspend fun runDiagnosticCheck(
    command: String = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): Result<CommandExecutionResult> =
    linuxManager.runDiagnosticCheck(command = command, onOutputLine = onOutputLine)

  suspend fun runCommand(
    command: String,
    workingDir: String,
    projectId: String? = null,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): CommandExecutionResult =
    withContext(Dispatchers.IO) {
      linuxManager.executeCommand(
        command = command,
        workingDir = workingDir,
        projectId = projectId,
        onOutputLine = onOutputLine,
      )
    }

  fun startInteractiveSession(
    workingDir: String,
    projectId: String? = null,
    cols: Int = 80,
    rows: Int = 28,
    commandArgs: List<String>? = null,
    extraEnv: Map<String, String> = emptyMap(),
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ProotInteractiveSession> =
    linuxManager.startInteractiveSession(
      workingDir = workingDir,
      projectId = projectId,
      cols = cols,
      rows = rows,
      commandArgs = commandArgs,
      extraEnv = extraEnv,
      onOutputChunk = onOutputChunk,
      onExit = onExit,
    )

  fun startBackgroundCommand(
    command: String,
    workingDir: String,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
    stdinText: String? = null,
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ProotBackgroundProcess> =
    linuxManager.startBackgroundCommand(
      command = command,
      workingDir = workingDir,
      projectId = projectId,
      extraEnv = extraEnv,
      stdinText = stdinText,
      onOutputLine = onOutputLine,
      onExit = onExit,
    )

  fun startBidirectionalCommand(
    command: String,
    workingDir: String,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ProotBidirectionalProcess> =
    linuxManager.startBidirectionalCommand(
      command = command,
      workingDir = workingDir,
      projectId = projectId,
      extraEnv = extraEnv,
      onOutputLine = onOutputLine,
      onExit = onExit,
    )

  fun rootfsDir(): File? = linuxManager.resolvedRootfsDir()
}
