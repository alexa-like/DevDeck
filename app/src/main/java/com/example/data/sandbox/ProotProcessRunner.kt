package com.example.data.sandbox

import android.content.Context
import com.example.domain.model.CommandExecutionResult
import com.example.domain.model.ProotDiagnosticReport
import com.example.domain.model.ProotEnvironmentSnapshot
import com.example.domain.model.ProotSetupProgress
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

  fun isAvailable(): Boolean = linuxManager.isProotAvailable()

  fun isReadyForExecution(): Boolean = linuxManager.isReadyForExecution()

  fun observeEnvironment(): StateFlow<ProotEnvironmentSnapshot> = linuxManager.environmentSnapshot

  fun observeSetupProgress(): StateFlow<ProotSetupProgress> = linuxManager.setupProgress

  fun refreshEnvironment(): ProotEnvironmentSnapshot = linuxManager.refreshEnvironmentSnapshot()

  suspend fun setupUbuntuAndCliTools(forceReinstall: Boolean = false): Result<Unit> =
    linuxManager.setupDevToolsAndAiClis(forceReinstall)

  suspend fun runDiagnosticCheck(
    command: String = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): Result<CommandExecutionResult> =
    linuxManager.runDiagnosticCheck(command = command, onOutputLine = onOutputLine)

  suspend fun runCommand(
    command: String,
    workingDir: String,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): CommandExecutionResult =
    withContext(Dispatchers.IO) {
      linuxManager.executeCommand(
        command = command,
        workingDir = workingDir,
        onOutputLine = onOutputLine,
      )
    }
}
