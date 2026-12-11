package com.shellpilot.app.data.sandbox

import android.content.Context
import android.util.Log
import com.shellpilot.app.data.background.AgentBackgroundBridge
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateCheck
import com.shellpilot.app.domain.model.ProotSetupProgress
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.StateFlow

/**
 * Single authoritative Linux runtime and process manager for ShellPilot.
 * Coordinates interactive terminal sessions, AI agent tool execution,
 * background servers, package management, and runtime health.
 */
class LinuxRuntimeManager(
  private val context: Context,
  val linuxManager: ProotLinuxManager = ProotLinuxManager(context, eagerInit = false),
  val sessionManager: LinuxSessionManager = LinuxSessionManager(),
  val bootstrapInstaller: TermuxBootstrapInstaller = TermuxBootstrapInstaller(),
) {

  private val TAG = "LinuxRuntimeManager"
  private val activeBackgroundProcesses = ConcurrentHashMap<String, ProotBackgroundProcess>()
  private val backgroundCounter = AtomicInteger(1)

  fun initializeIfNeeded() {
    linuxManager.initializeIfNeeded()
  }

  fun isReady(): Boolean = linuxManager.isReadyForExecution()

  fun environmentSnapshot(): StateFlow<ProotEnvironmentSnapshot> =
    linuxManager.environmentSnapshot

  fun setupProgress(): StateFlow<ProotSetupProgress> =
    linuxManager.setupProgress

  fun refreshEnvironment(): ProotEnvironmentSnapshot =
    linuxManager.refreshEnvironmentSnapshot()

  /**
   * Performs comprehensive health check.
   */
  fun performHealthCheck(): LinuxRuntimeHealthReport {
    val rootfs = linuxManager.resolvedRootfsDir() ?: File(context.filesDir, "ubuntu-rootfs")
    return bootstrapInstaller.performHealthCheck(context, rootfs)
  }

  /**
   * Executes a command within the unified Linux environment.
   * Both the terminal and the AI agent use this exact execution path.
   */
  suspend fun executeCommand(
    command: String,
    workingDir: String,
    projectId: String? = null,
    timeoutMs: Long = 60_000L,
    onOutputLine: ((isStderr: Boolean, line: String) -> Unit)? = null,
  ): CommandExecutionResult {
    return linuxManager.executeCommand(
      command = command,
      workingDir = workingDir,
      timeoutMs = timeoutMs,
      projectId = projectId,
      onOutputLine = onOutputLine,
    )
  }

  /**
   * Starts an interactive terminal shell session.
   */
  fun startInteractiveSession(
    workingDir: String,
    projectId: String? = null,
    cols: Int = 80,
    rows: Int = 28,
    commandArgs: List<String>? = null,
    extraEnv: Map<String, String> = emptyMap(),
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<Pair<String, ProotInteractiveSession>> {
    val result =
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

    return result.map { session ->
      val sessionId = sessionManager.registerSession(
        projectId = projectId ?: "default",
        workingDir = workingDir,
        session = session,
      )
      sessionId to session
    }
  }

  /**
   * Starts a monitored background process (e.g. dev server, build watcher).
   */
  fun startBackgroundProcess(
    command: String,
    workingDir: String,
    projectId: String? = null,
    extraEnv: Map<String, String> = emptyMap(),
    stdinText: String? = null,
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<String> {
    val procId = "bg-${backgroundCounter.getAndIncrement()}"
    val result =
      linuxManager.startBackgroundCommand(
        command = command,
        workingDir = workingDir,
        projectId = projectId,
        extraEnv = extraEnv,
        stdinText = stdinText,
        onOutputLine = onOutputLine,
        onExit = { code ->
          activeBackgroundProcesses.remove(procId)
          onExit(code)
        },
      )

    return result.map { proc ->
      activeBackgroundProcesses[procId] = proc
      Log.i(TAG, "Started background process $procId: $command")
      procId
    }
  }

  /**
   * Stops an active background process.
   */
  fun stopBackgroundProcess(processId: String): Boolean {
    val proc = activeBackgroundProcesses.remove(processId) ?: return false
    proc.stop()
    return true
  }

  /**
   * Installs a development toolchain package (Git, Python, Node, Go, Java, TypeScript, etc.)
   */
  suspend fun installToolchainPackage(
    toolName: String,
    onLog: (String) -> Unit,
  ): Result<String> {
    val clean = toolName.trim().lowercase()
    val command =
      when (clean) {
        "git" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends git"
        "python", "python3" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends python3 python3-pip"
        "node", "nodejs" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends nodejs npm"
        "typescript" -> "npm install -g typescript"
        "go", "golang" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends golang-go"
        "java" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends default-jre-headless"
        "build-essential", "build" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends build-essential"
        else -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends $clean"
      }

    onLog("[pkg] executing: $command")
    val res = executeCommand(
      command = command,
      workingDir = "/root",
      timeoutMs = 300_000L,
      onOutputLine = { isErr, line -> onLog(line) },
    )

    return if (res.exitCode == 0) {
      Result.success("Successfully installed $clean.")
    } else {
      Result.failure(IllegalStateException("Failed to install $clean: ${res.stderr.ifBlank { res.stdout }}"))
    }
  }

  /**
   * Resets runtime non-destructively, preserving all user projects.
   */
  fun resetRuntimeKeepingProjects(): Result<Unit> {
    val rootfs = linuxManager.resolvedRootfsDir() ?: File(context.filesDir, "ubuntu-rootfs")
    return bootstrapInstaller.resetRuntimeKeepingProjects(rootfs)
  }

  fun rootfsDir(): File? = linuxManager.resolvedRootfsDir()
}
