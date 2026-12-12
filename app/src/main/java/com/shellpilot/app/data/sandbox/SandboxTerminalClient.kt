package com.shellpilot.app.data.sandbox

import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateCheck
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.TerminalStreamKind
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import com.shellpilot.app.ui.terminal.VtTerminalEmulator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject

/**
 * Local Ubuntu/PRoot terminal with optional remote WSS and cloud sandbox transports.
 */
class SandboxTerminalClient(
  private val fileRepository: WorkspaceFileRepository,
  private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .pingInterval(15, TimeUnit.SECONDS)
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(0, TimeUnit.MILLISECONDS)
      .build(),
  private val sandboxProviderClient: SandboxProviderClient? = null,
  private val context: android.content.Context? = null,
) : SandboxTransport {

  private val prootRunner =
    context?.let { ProotProcessRunner(it, ProotLinuxManager(it, eagerInit = false)) }

  internal fun prootProcessRunnerOrNull(): ProotProcessRunner? = prootRunner

  private val scope =
    CoroutineScope(
      SupervisorJob() +
        dispatcher +
        CoroutineExceptionHandler { _, error ->
          android.util.Log.e("SandboxTerminalClient", "Uncaught terminal coroutine error", error)
        }
    )
  private val lineIdCounter = AtomicLong(0)

  private val _connectionState = MutableStateFlow(SandboxConnectionState.DISCONNECTED)

  init {
    prootRunner?.let { runner ->
      scope.launch {
        runner.initializeIfNeeded()
        if (_connectionState.value == SandboxConnectionState.DISCONNECTED && runner.isReadyForExecution()) {
          _connectionState.value = SandboxConnectionState.LOCAL_PROOT
        }
      }
    }
  }
  private data class WorkspaceTerminalBuffer(
    var prePtyLines: List<TerminalLine> = emptyList(),
    var lines: List<TerminalLine> = emptyList(),
    val vtEmulator: VtTerminalEmulator = VtTerminalEmulator(initialCols = 80, initialRows = 28),
    val vtLineIds: MutableList<String> = mutableListOf(),
    var commandHistory: List<String> = emptyList(),
    var lastExitCode: Int? = null,
    var isCommandRunning: Boolean = false,
  )

  private val workspaceLock = Any()
  private val workspaceBuffers = LinkedHashMap<String, WorkspaceTerminalBuffer>()
  @Volatile private var activeProjectId: String = DEFAULT_PROJECT_ID
  @Volatile private var ptyCols: Int = 80
  @Volatile private var ptyRows: Int = 28

  private val _terminalLines = MutableStateFlow<List<TerminalLine>>(emptyList())
  private val _lastExitCode = MutableStateFlow<Int?>(null)
  private val _commandHistory = MutableStateFlow<List<String>>(emptyList())
  private val _isCommandRunning = MutableStateFlow(false)
  private val _isPtyActive = MutableStateFlow(false)

  private val _streamEvents =
    MutableSharedFlow<TerminalLine>(
      replay = 0,
      extraBufferCapacity = 128,
      onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
  val streamEvents: SharedFlow<TerminalLine> = _streamEvents.asSharedFlow()

  private var webSocket: WebSocket? = null
  private var reconnectJob: Job? = null
  private val activeCommandJobs = ConcurrentHashMap<String, Job>()
  private var activePtySession: ProotInteractiveSession? = null
  @Volatile private var activePtyProjectId: String? = null
  private var ptyRefreshJob: Job? = null
  private var ptyPublishJob: Job? = null
  private var ptyPublishEpoch: Long = 0L
  private var consecutiveBurstChunks: Int = 0
  @Volatile private var lastPtyPublishAtMs: Long = 0L
  private var pendingRemoteResult: CompletableDeferred<CommandExecutionResult>? = null
  private var remoteStdoutAcc = StringBuilder()
  private var remoteStderrAcc = StringBuilder()
  @Volatile private var activeRemoteProjectId: String = DEFAULT_PROJECT_ID
  private var manualDisconnect = false
  @Volatile private var activeRemoteEndpointUrl: String? = null
  @Volatile private var activeSandboxProvider: SavedSandboxProviderConfig? = null
  private val sessionCommandCount = java.util.concurrent.atomic.AtomicInteger(0)
  private val sessionDurationMs = AtomicLong(0L)

  private fun normalizeProjectId(projectId: String?): String =
    projectId?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_PROJECT_ID

  private fun bufferForLocked(projectId: String): WorkspaceTerminalBuffer =
    workspaceBuffers.getOrPut(normalizeProjectId(projectId)) { WorkspaceTerminalBuffer() }

  private fun syncActiveFlowsLocked() {
    val active = normalizeProjectId(activeProjectId)
    val buffer = bufferForLocked(active)
    _terminalLines.value = buffer.lines
    _commandHistory.value = buffer.commandHistory
    _lastExitCode.value = buffer.lastExitCode
    _isCommandRunning.value = buffer.isCommandRunning
    _isPtyActive.value = activePtySession?.isAlive == true && activePtyProjectId == active
  }

  override fun observeConnectionState(): StateFlow<SandboxConnectionState> =
    _connectionState.asStateFlow()

  override fun observeTerminalStream(): StateFlow<List<TerminalLine>> =
    _terminalLines.asStateFlow()

  override fun observeLastExitCode(): StateFlow<Int?> = _lastExitCode.asStateFlow()

  override fun observeCommandHistory(): StateFlow<List<String>> = _commandHistory.asStateFlow()

  override fun observeIsCommandRunning(): StateFlow<Boolean> = _isCommandRunning.asStateFlow()

  override fun observePtyActive(): StateFlow<Boolean> = _isPtyActive.asStateFlow()

  override fun isLocalProotReady(): Boolean = prootRunner?.isReadyForExecution() == true

  override fun setActiveProject(projectId: String) {
    val target = normalizeProjectId(projectId)
    val ptyToStop =
      synchronized(workspaceLock) {
        val prevActive = activeProjectId
        val crossProjectPty =
          if (activePtySession != null && activePtyProjectId != null && activePtyProjectId != target) {
            val session = activePtySession
            activePtySession = null
            activePtyProjectId = null
            ptyPublishEpoch++
            ptyPublishJob?.cancel()
            ptyPublishJob = null
            session
          } else {
            null
          }
        activeProjectId = target
        syncActiveFlowsLocked()
        crossProjectPty
      }
    ptyToStop?.close()
  }

  override fun clearWorkspaceState(projectId: String) {
    val target = normalizeProjectId(projectId)
    val ptyToStop =
      synchronized(workspaceLock) {
        val session =
          if (activePtyProjectId == target) {
            val existing = activePtySession
            activePtySession = null
            activePtyProjectId = null
            existing
          } else {
            null
          }
        ptyPublishEpoch++
        ptyPublishJob?.cancel()
        ptyPublishJob = null
        workspaceBuffers.remove(target)
        if (activeProjectId == target) {
          syncActiveFlowsLocked()
        }
        session
      }
    activeCommandJobs.remove(target)?.cancel(CancellationException("Workspace deleted"))
    ptyToStop?.close()
  }

  override fun currentEndpointUrl(): String? =
    when {
      _connectionState.value == SandboxConnectionState.CONNECTED -> activeRemoteEndpointUrl
      activeSandboxProvider != null && activeSandboxProvider?.isLocalFallback == false ->
        activeSandboxProvider?.endpointTargetLabel
      else -> null
    }

  override fun setActiveSandboxProvider(provider: SavedSandboxProviderConfig?) {
    val previousId = activeSandboxProvider?.providerId
    activeSandboxProvider = provider
    if (provider != null && provider.providerId != previousId) {
      val modeLabel =
        if (provider.isLocalFallback) "Ubuntu / PRoot on this device"
        else "${provider.displayName} (${provider.endpointTargetLabel})"
      if (_connectionState.value != SandboxConnectionState.CONNECTED &&
        _connectionState.value != SandboxConnectionState.CONNECTING
      ) {
        _connectionState.value =
          if (provider.isLocalFallback && prootRunner?.isReadyForExecution() == true) {
            SandboxConnectionState.LOCAL_PROOT
          } else {
            SandboxConnectionState.DISCONNECTED
          }
      }
      if (previousId != null && !provider.isLocalFallback) {
        appendLine(
          TerminalStreamKind.SYSTEM,
          "\u001B[36m[sandbox] active provider switched to $modeLabel\u001B[0m",
        )
      }
    }
  }

  override fun currentSessionStats(): Pair<Int, Long> =
    sessionCommandCount.get() to sessionDurationMs.get()

  override fun observeProotEnvironment(): StateFlow<ProotEnvironmentSnapshot> =
    prootRunner?.observeEnvironment() ?: MutableStateFlow(ProotEnvironmentSnapshot())

  override fun observeProotSetupProgress(): StateFlow<ProotSetupProgress> =
    prootRunner?.observeSetupProgress() ?: MutableStateFlow(ProotSetupProgress())

  override fun refreshProotEnvironment(): ProotEnvironmentSnapshot =
    (prootRunner?.refreshEnvironment() ?: ProotEnvironmentSnapshot()).also { environment ->
      if (_connectionState.value != SandboxConnectionState.CONNECTED &&
        _connectionState.value != SandboxConnectionState.CONNECTING
      ) {
        _connectionState.value =
          if (environment.isRootfsReady && activeSandboxProvider?.isLocalFallback != false) {
            SandboxConnectionState.LOCAL_PROOT
          } else {
            SandboxConnectionState.DISCONNECTED
          }
      }
    }

  override suspend fun setupUbuntuBase(forceReinstall: Boolean): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[proot] installing Ubuntu 24.04 ARM64 base container...\u001B[0m",
    )
    val res = runner.setupUbuntuBase(forceReinstall = forceReinstall)
    res.fold(
      onSuccess = {
        if (activeSandboxProvider?.isLocalFallback != false &&
          _connectionState.value != SandboxConnectionState.CONNECTED
        ) {
          _connectionState.value = SandboxConnectionState.LOCAL_PROOT
        }
        appendLine(
          TerminalStreamKind.SYSTEM,
          "\u001B[32m[proot] Ubuntu 24.04 base container ready in /root/projects\u001B[0m",
        )
      },
      onFailure = { err ->
        appendLine(
          TerminalStreamKind.STDERR,
          "\u001B[31m[ubuntu setup failed] ${err.message}\u001B[0m",
        )
      },
    )
    return res
  }

  override suspend fun setupDeveloperPackages(forceReinstall: Boolean): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[proot] downloading and installing developer packages (Node.js, Python 3, Git)...\u001B[0m",
    )
    val res = runner.setupDeveloperPackages(forceReinstall = forceReinstall)
    res.fold(
      onSuccess = {
        appendLine(
          TerminalStreamKind.SYSTEM,
          "\u001B[32m[proot] Developer packages installed and verified\u001B[0m",
        )
      },
      onFailure = { err ->
        appendLine(
          TerminalStreamKind.STDERR,
          "\u001B[31m[package install failed] ${err.message}\u001B[0m",
        )
      },
    )
    return res
  }

  override suspend fun setupProotEnvironment(forceReinstall: Boolean): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[proot] starting Ubuntu 24.04 ARM64 and developer-tools provisioning...\u001B[0m",
    )
    val res = runner.setupUbuntuAndDevTools(forceReinstall = forceReinstall)
    res.fold(
      onSuccess = {
        if (activeSandboxProvider?.isLocalFallback != false &&
          _connectionState.value != SandboxConnectionState.CONNECTED
        ) {
          _connectionState.value = SandboxConnectionState.LOCAL_PROOT
        }
        appendLine(
          TerminalStreamKind.SYSTEM,
          "\u001B[32m[proot] Ubuntu rootfs and developer tools ready in /root/projects\u001B[0m",
        )
      },
      onFailure = { err ->
        appendLine(
          TerminalStreamKind.STDERR,
          "\u001B[31m[proot setup failed] ${err.message}\u001B[0m",
        )
      },
    )
    return res
  }

  override suspend fun checkProotPackageUpdates(): Result<ProotPackageUpdateCheck> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    return runner.checkUbuntuPackageUpdates()
  }

  override suspend fun updateProotPackages(): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    val result = runner.updateUbuntuPackages()
    result.onSuccess {
      if (activeSandboxProvider?.isLocalFallback != false &&
        _connectionState.value != SandboxConnectionState.CONNECTED
      ) {
        _connectionState.value = SandboxConnectionState.LOCAL_PROOT
      }
    }
    return result
  }

  override fun pauseProotSetup() {
    prootRunner?.pauseUbuntuSetup()
  }

  override fun resumeProotSetup() {
    prootRunner?.resumeUbuntuSetup()
  }

  override suspend fun runProotDiagnostic(command: String): Result<CommandExecutionResult> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    val targetProject = activeProjectId
    appendLine(TerminalStreamKind.COMMAND, "$ $command", projectId = targetProject)
    val res =
      runner.runDiagnosticCheck(command = command) { isErr, line ->
        appendLine(
          if (isErr) TerminalStreamKind.STDERR else TerminalStreamKind.STDOUT,
          line,
          projectId = targetProject,
        )
      }
    res.onSuccess { exec ->
      setLastExitCode(exec.exitCode, targetProject)
      appendLine(
        if (exec.exitCode == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
        if (exec.exitCode == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit ${exec.exitCode}]\u001B[0m",
        exitCode = exec.exitCode,
        projectId = targetProject,
      )
    }.onFailure { err ->
      setLastExitCode(1, targetProject)
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[proot diagnostic] ${err.message}\u001B[0m",
        exitCode = 1,
        projectId = targetProject,
      )
    }
    return res
  }

  override suspend fun installToolchain(tool: String): Result<String> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    appendLine(TerminalStreamKind.SYSTEM, "\u001B[36m[runtime] installing $tool...\u001B[0m")
    val res = runner.installToolchain(tool) { line ->
      appendLine(TerminalStreamKind.STDOUT, line)
    }
    res.onSuccess {
      appendLine(TerminalStreamKind.SYSTEM, "\u001B[32m[runtime] $it\u001B[0m")
    }.onFailure { err ->
      appendLine(TerminalStreamKind.STDERR, "\u001B[31m[runtime] ${err.message}\u001B[0m")
    }
    return res
  }

  override fun resetRuntimeKeepingProjects(): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    val res = runner.resetRuntimeKeepingProjects()
    res.onSuccess {
      appendLine(TerminalStreamKind.SYSTEM, "\u001B[32m[runtime] Reset complete. User projects preserved.\u001B[0m")
    }.onFailure { err ->
      appendLine(TerminalStreamKind.STDERR, "\u001B[31m[runtime reset failed] ${err.message}\u001B[0m")
    }
    return res
  }

  override suspend fun connectRemote(
    endpointWss: String,
    sessionToken: String,
    projectId: String,
  ): Result<Unit> {
    val cleanUrl = endpointWss.trim()
    val isWss = cleanUrl.startsWith("wss://")
    val isAllowedLocalWs =
      cleanUrl.startsWith("ws://localhost") ||
        cleanUrl.startsWith("ws://127.0.0.1") ||
        cleanUrl.startsWith("ws://10.0.2.2")
    if (!isWss && !isAllowedLocalWs) {
      return Result.failure(
        IllegalArgumentException(
          "Remote sandbox endpoint must use wss:// (ws:// is permitted only for localhost/127.0.0.1)."
        )
      )
    }

    val targetProject = normalizeProjectId(projectId)
    manualDisconnect = false
    activeRemoteEndpointUrl = cleanUrl
    activeRemoteProjectId = targetProject
    reconnectJob?.cancel()
    webSocket?.close(1000, "Reconnecting")
    webSocket = null

    _connectionState.value = SandboxConnectionState.CONNECTING
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[wss] connecting to $cleanUrl (project=$targetProject, heartbeat=15s)...\u001B[0m",
      projectId = targetProject,
    )

    openSocketWithBackoff(
      endpointWss = cleanUrl,
      sessionToken = sessionToken,
      projectId = targetProject,
      attempt = 0,
    )
    return Result.success(Unit)
  }

  override suspend fun disconnect(): Result<Unit> {
    manualDisconnect = true
    activeRemoteEndpointUrl = null
    reconnectJob?.cancel()
    activeCommandJobs.values.forEach { it.cancel(CancellationException("Sandbox disconnected")) }
    activeCommandJobs.clear()
    stopPtySessionInternal(emitNotice = false)
    pendingRemoteResult?.cancel(CancellationException("Sandbox disconnected"))
    pendingRemoteResult = null
    webSocket?.close(1000, "Operator disconnected")
    webSocket = null
    synchronized(workspaceLock) {
      workspaceBuffers.values.forEach { it.isCommandRunning = false }
      syncActiveFlowsLocked()
    }
    _connectionState.value =
      if (activeSandboxProvider?.isLocalFallback != false &&
        prootRunner?.isReadyForExecution() == true
      ) {
        SandboxConnectionState.LOCAL_PROOT
      } else {
        SandboxConnectionState.DISCONNECTED
      }
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[2m[sandbox] disconnected\u001B[0m",
      projectId = activeProjectId,
    )
    return Result.success(Unit)
  }

  override suspend fun startPtySession(
    projectId: String,
    workingDir: String,
  ): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    if (!runner.isReadyForExecution()) {
      return Result.failure(
        IllegalStateException("Ubuntu PRoot rootfs is not provisioned yet. Open RUNTIME to install.")
      )
    }

    val targetProject = normalizeProjectId(projectId)
    stopPtySessionInternal(emitNotice = false)
    flushPtyPartialLine(targetProject)

    val launchCols = ptyCols
    val launchRows = ptyRows
    synchronized(workspaceLock) {
      bufferForLocked(targetProject).vtEmulator.resize(launchCols, launchRows)
    }

    _connectionState.value = SandboxConnectionState.LOCAL_PROOT

    val sessionResult =
      runner.startInteractiveSession(
        workingDir = workingDir,
        projectId = targetProject,
        cols = launchCols,
        rows = launchRows,
        onOutputChunk = { chunk ->
          consumePtyOutputChunk(chunk, targetProject)
        },
        onExit = { code ->
          flushPtyPartialLine(targetProject)
          synchronized(workspaceLock) {
            if (activePtyProjectId == targetProject) {
              activePtySession = null
              activePtyProjectId = null
            }
            bufferForLocked(targetProject).lastExitCode = code
            if (activeProjectId == targetProject) {
              syncActiveFlowsLocked()
            }
          }
          appendLine(
            if (code == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
            "\u001B[2m[pty] interactive shell exited ($code)\u001B[0m",
            exitCode = code,
            projectId = targetProject,
          )
          scope.launch { fileRepository.refreshFileTree(targetProject) }
        },
      )

    sessionResult.onSuccess { session ->
      synchronized(workspaceLock) {
        activePtySession = session
        activePtyProjectId = targetProject
        if (activeProjectId == targetProject) {
          _isPtyActive.value = true
        }
      }
    }.onFailure { err ->
      synchronized(workspaceLock) {
        if (activeProjectId == targetProject) {
          _isPtyActive.value = false
        }
      }
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[pty start failed] ${err.message ?: err.javaClass.simpleName}\u001B[0m",
        projectId = targetProject,
      )
    }

    return sessionResult.fold(
      onSuccess = { Result.success(Unit) },
      onFailure = { Result.failure(it) },
    )
  }

  override suspend fun sendPtyInput(rawInput: String): Result<Unit> {
    val session = activePtySession
    val ptyProjectId = activePtyProjectId ?: activeProjectId
    if (!_isPtyActive.value || session == null || !session.isAlive) {
      synchronized(workspaceLock) {
        _isPtyActive.value = false
        activePtySession = null
        activePtyProjectId = null
      }
      return Result.failure(IllegalStateException("No active interactive PTY session."))
    }

    recordPtySubmittedInputIfCommand(rawInput, ptyProjectId)

    val written = session.writeInput(rawInput)
    if (!written) {
      return Result.failure(IllegalStateException("Failed to write input to PTY stdin."))
    }
    return Result.success(Unit)
  }

  internal fun recordPtySubmittedInputIfCommand(
    rawInput: String,
    projectId: String = activeProjectId,
  ) {
    if (rawInput.endsWith("\n") || rawInput.endsWith("\r")) {
      val trimmed = rawInput.trim()
      if (trimmed.isNotEmpty() && !trimmed.startsWith("\u001B") && trimmed.none { it.code < 32 }) {
        recordHistory(trimmed, projectId)
      }
    }
  }

  override fun resizePty(cols: Int, rows: Int) {
    val clampedCols = cols.coerceIn(20, 300)
    val clampedRows = rows.coerceIn(8, 120)
    ptyCols = clampedCols
    ptyRows = clampedRows
    val session = activePtySession
    if (session != null && session.isAlive) {
      session.resize(clampedCols, clampedRows)
    }
    synchronized(workspaceLock) {
      val target = normalizeProjectId(activePtyProjectId ?: activeProjectId)
      val buffer = bufferForLocked(target)
      if (buffer.vtEmulator.cols != clampedCols || buffer.vtEmulator.rows != clampedRows) {
        buffer.vtEmulator.resize(clampedCols, clampedRows)
        if (!buffer.vtEmulator.isEmpty()) {
          rebuildBufferLinesLocked(buffer, target)
        }
      }
    }
  }

  override suspend fun stopPtySession(): Result<Unit> {
    stopPtySessionInternal(emitNotice = true)
    return Result.success(Unit)
  }

  override fun startLocalDevServer(
    projectId: String,
    command: String,
    workingDir: String,
    extraEnv: Map<String, String>,
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<() -> Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    if (!runner.isReadyForExecution()) {
      return Result.failure(IllegalStateException("Ubuntu PRoot runtime is not ready."))
    }
    return runner.startBackgroundCommand(
      command = command,
      workingDir = workingDir,
      projectId = projectId,
      extraEnv = extraEnv,
      onOutputLine = onOutputLine,
      onExit = onExit,
    ).map { proc -> { proc.stop() } }
  }

  override suspend fun executeCommand(
    projectId: String,
    command: String,
    workingDir: String,
  ): Result<CommandExecutionResult> {
    val targetProject = normalizeProjectId(projectId)
    val cleanCmd = command.trim()
    if (cleanCmd.isEmpty()) {
      return Result.failure(IllegalArgumentException("Command cannot be empty."))
    }

    recordHistory(cleanCmd, targetProject)
    appendLine(TerminalStreamKind.COMMAND, "$ $cleanCmd", projectId = targetProject)

    val startMs = System.currentTimeMillis()
    setCommandRunning(true, targetProject)
    coroutineContext[Job]?.let { job -> activeCommandJobs[targetProject] = job }

    return try {
      val cloudProvider = activeSandboxProvider
      val result =
        when {
          _connectionState.value == SandboxConnectionState.CONNECTED && webSocket != null ->
            executeOverRemoteWebSocket(targetProject, cleanCmd, workingDir, startMs)
          cloudProvider != null &&
            !cloudProvider.isLocalFallback &&
            cloudProvider.isConfigured &&
            sandboxProviderClient != null &&
            !cloudProvider.baseUrl.startsWith("wss://") &&
            !cloudProvider.baseUrl.startsWith("ws://") ->
            executeOverCloudSandboxRest(cloudProvider, targetProject, cleanCmd, workingDir)
          prootRunner != null &&
            prootRunner.isReadyForExecution() &&
            (cloudProvider == null || cloudProvider.isLocalFallback) &&
            _connectionState.value != SandboxConnectionState.CONNECTING -> {
            _connectionState.value = SandboxConnectionState.LOCAL_PROOT
            val res =
              prootRunner.runCommand(cleanCmd, workingDir, projectId = targetProject) { isErr, line ->
                appendLine(
                  if (isErr) TerminalStreamKind.STDERR else TerminalStreamKind.STDOUT,
                  line,
                  projectId = targetProject,
                )
              }
            appendLine(
              if (res.exitCode == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
              if (res.exitCode == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit ${res.exitCode}]\u001B[0m",
              exitCode = res.exitCode,
              projectId = targetProject,
            )
            res
          }
          cloudProvider != null && !cloudProvider.isLocalFallback &&
            !cloudProvider.isConfigured ->
            throw IllegalStateException(
              "${cloudProvider.displayName} is selected but has no valid credentials. Configure it in Settings → Sandbox, or switch back to Ubuntu / PRoot."
            )
          cloudProvider != null && !cloudProvider.isLocalFallback &&
            (cloudProvider.baseUrl.startsWith("wss://") ||
              cloudProvider.baseUrl.startsWith("ws://")) ->
            throw IllegalStateException(
              "The selected provider uses a WebSocket endpoint. Connect it from the sandbox connection panel before running commands."
            )
          cloudProvider != null && !cloudProvider.isLocalFallback ->
            throw IllegalStateException(
              "The selected cloud sandbox transport is unavailable. Reconnect it or switch back to Ubuntu / PRoot."
            )
          _connectionState.value == SandboxConnectionState.CONNECTING ->
            throw IllegalStateException(
              "The remote sandbox is still connecting. Wait for the connection to finish, or disconnect to use Ubuntu / PRoot."
            )
          prootRunner == null ->
            throw IllegalStateException(
              "On-device Ubuntu is unavailable in this app process. Restart ShellPilot and retry."
            )
          !prootRunner.isReadyForExecution() ->
            throw IllegalStateException(
              "Ubuntu / PRoot is not ready. Open Runtime from the terminal toolbar and install or repair Ubuntu before running commands."
            )
          else ->
            throw IllegalStateException(
              "No execution environment is available. Select Ubuntu / PRoot or configure a cloud sandbox."
            )
        }
      setLastExitCode(result.exitCode, targetProject)
      sessionCommandCount.incrementAndGet()
      sessionDurationMs.addAndGet(result.durationMs.coerceAtLeast(1L))
      fileRepository.refreshFileTree(targetProject)
      Result.success(result)
    } catch (ce: CancellationException) {
      setLastExitCode(130, targetProject)
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m^C (exit 130)\u001B[0m",
        exitCode = 130,
        projectId = targetProject,
      )
      Result.failure(ce)
    } catch (t: Throwable) {
      setLastExitCode(1, targetProject)
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[exec error] ${t.message ?: t.javaClass.simpleName}\u001B[0m",
        exitCode = 1,
        projectId = targetProject,
      )
      Result.failure(t)
    } finally {
      setCommandRunning(false, targetProject)
      activeCommandJobs.remove(targetProject)
    }
  }

  override suspend fun sendInterrupt() {
    val currentProject = activeProjectId
    val pty = activePtySession
    if (_isPtyActive.value && pty != null && pty.isAlive && activePtyProjectId == currentProject) {
      pty.sendInterrupt()
      return
    }
    if (_connectionState.value == SandboxConnectionState.CONNECTED) {
      webSocket?.send("""{"type":"signal","sig":"SIGINT"}""")
    }
    activeCommandJobs.remove(currentProject)?.cancel(CancellationException("SIGINT"))
    if (activeRemoteProjectId == currentProject) {
      pendingRemoteResult?.cancel(CancellationException("SIGINT"))
      pendingRemoteResult = null
    }
    setCommandRunning(false, currentProject)
  }

  override fun clearTerminal() {
    val currentProject = activeProjectId
    synchronized(workspaceLock) {
      ptyPublishEpoch++
      ptyPublishJob?.cancel()
      ptyPublishJob = null
      consecutiveBurstChunks = 0
      lastPtyPublishAtMs = 0L
      val buffer = bufferForLocked(currentProject)
      buffer.prePtyLines = emptyList()
      buffer.vtEmulator.reset(clearScrollback = true)
      buffer.vtLineIds.clear()
      buffer.lines = emptyList()
      buffer.lastExitCode = null
      syncActiveFlowsLocked()
    }
  }

  fun close() {
    manualDisconnect = true
    reconnectJob?.cancel()
    activeCommandJobs.values.forEach { it.cancel() }
    activeCommandJobs.clear()
    ptyRefreshJob?.cancel()
    synchronized(workspaceLock) {
      ptyPublishEpoch++
      ptyPublishJob?.cancel()
      ptyPublishJob = null
    }
    stopPtySessionInternal(emitNotice = false)
    pendingRemoteResult?.cancel()
    webSocket?.close(1000, "Closed")
    webSocket = null
    scope.coroutineContext[Job]?.cancel()
  }

  private suspend fun executeOverRemoteWebSocket(
    projectId: String,
    command: String,
    workingDir: String,
    startMs: Long,
  ): CommandExecutionResult {
    remoteStdoutAcc.setLength(0)
    remoteStderrAcc.setLength(0)
    val deferred = CompletableDeferred<CommandExecutionResult>()
    pendingRemoteResult = deferred

    val payload =
      JSONObject().apply {
        put("type", "exec")
        put("project_id", projectId)
        put("cwd", workingDir)
        put("cmd", command)
      }.toString()
    val sent = webSocket?.send(payload) == true
    if (!sent) {
      pendingRemoteResult = null
      throw IllegalStateException("WebSocket send failed; socket closed.")
    }

    return withTimeout(30_000L) {
      val res = deferred.await()
      res.copy(durationMs = System.currentTimeMillis() - startMs)
    }
  }

  private suspend fun executeOverCloudSandboxRest(
    provider: SavedSandboxProviderConfig,
    projectId: String,
    command: String,
    workingDir: String,
  ): CommandExecutionResult {
    val client =
      sandboxProviderClient ?: throw IllegalStateException("SandboxProviderClient unavailable.")
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[${provider.slug}] executing via ${provider.displayName}...\u001B[0m",
      projectId = projectId,
    )
    val res = client.executeCloudCommand(provider, projectId, command, workingDir).getOrThrow()
    if (res.stdout.isNotBlank()) {
      res.stdout.lines().forEach { appendLine(TerminalStreamKind.STDOUT, it, projectId = projectId) }
    }
    if (res.stderr.isNotBlank()) {
      res.stderr.lines().forEach { appendLine(TerminalStreamKind.STDERR, it, projectId = projectId) }
    }
    appendLine(
      if (res.exitCode == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
      if (res.exitCode == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit ${res.exitCode}]\u001B[0m",
      exitCode = res.exitCode,
      projectId = projectId,
    )
    return res
  }

  private fun openSocketWithBackoff(
    endpointWss: String,
    sessionToken: String,
    projectId: String,
    attempt: Int,
  ) {
    val requestBuilder =
      Request.Builder()
        .url(endpointWss)
        .header("X-ShellPilot-Project", projectId)
    if (sessionToken.isNotBlank()) {
      requestBuilder.header("Authorization", "Bearer ${sessionToken.trim()}")
    }

    webSocket =
      okHttpClient.newWebSocket(
        requestBuilder.build(),
        object : WebSocketListener() {
          override fun onOpen(webSocket: WebSocket, response: Response) {
            _connectionState.value = SandboxConnectionState.CONNECTED
            appendLine(
              TerminalStreamKind.SYSTEM,
              "\u001B[32m[wss] connected to isolated sandbox (${response.code})\u001B[0m",
              projectId = projectId,
            )
          }

          override fun onMessage(webSocket: WebSocket, text: String) {
            handleRemoteFrame(text, projectId)
          }

          override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            if (!manualDisconnect) {
              scheduleReconnect(endpointWss, sessionToken, projectId, attempt + 1, reason)
            }
          }

          override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            pendingRemoteResult?.completeExceptionally(t)
            pendingRemoteResult = null
            if (!manualDisconnect) {
              scheduleReconnect(
                endpointWss,
                sessionToken,
                projectId,
                attempt + 1,
                t.message ?: t.javaClass.simpleName,
              )
            }
          }
        },
      )
  }

  private fun scheduleReconnect(
    endpointWss: String,
    sessionToken: String,
    projectId: String,
    nextAttempt: Int,
    reason: String,
  ) {
    if (nextAttempt > MAX_RECONNECT_ATTEMPTS) {
      _connectionState.value = SandboxConnectionState.DISCONNECTED
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[wss] max reconnect attempts reached ($reason). Use Ubuntu / PRoot locally or reconnect a cloud sandbox.\u001B[0m",
        projectId = projectId,
      )
      return
    }

    val delayMs = (1000L shl (nextAttempt - 1).coerceAtMost(4)).coerceAtMost(30_000L)
    _connectionState.value = SandboxConnectionState.CONNECTING
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[33m[wss] dropped ($reason). Reconnecting attempt $nextAttempt/$MAX_RECONNECT_ATTEMPTS in ${delayMs}ms...\u001B[0m",
      projectId = projectId,
    )
    reconnectJob?.cancel()
    reconnectJob =
      scope.launch {
        delay(delayMs)
        if (!manualDisconnect) {
          openSocketWithBackoff(endpointWss, sessionToken, projectId, nextAttempt)
        }
      }
  }

  private fun handleRemoteFrame(frame: String, projectId: String) {
    val trimmed = frame.trim()
    val parsedJson = runCatching { JSONObject(trimmed) }.getOrNull()
    if (parsedJson != null) {
      val frameType = parsedJson.optString("type", "")
      val chunkText = parsedJson.optString("chunk", "")
      when {
        frameType == "stderr" -> {
          remoteStderrAcc.appendLine(stripAnsi(chunkText))
          appendLine(TerminalStreamKind.STDERR, chunkText, projectId = projectId)
        }
        frameType == "exit" || parsedJson.has("exit_code") -> {
          val code = parsedJson.optInt("exit_code", 0)
          setLastExitCode(code, projectId)
          appendLine(
            if (code == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
            if (code == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit $code]\u001B[0m",
            exitCode = code,
            projectId = projectId,
          )
          val lastCmd = synchronized(workspaceLock) { bufferForLocked(projectId).commandHistory.lastOrNull().orEmpty() }
          pendingRemoteResult?.complete(
            CommandExecutionResult(
              command = lastCmd,
              exitCode = code,
              stdout = remoteStdoutAcc.toString().trimEnd(),
              stderr = remoteStderrAcc.toString().trimEnd(),
              durationMs = 0L,
              sandboxMode = SandboxConnectionState.CONNECTED,
            )
          )
          pendingRemoteResult = null
        }
        else -> {
          val out = chunkText.ifEmpty { trimmed }
          remoteStdoutAcc.appendLine(stripAnsi(out))
          appendLine(TerminalStreamKind.STDOUT, out, projectId = projectId)
        }
      }
      return
    }

    remoteStdoutAcc.appendLine(stripAnsi(trimmed))
    appendLine(TerminalStreamKind.STDOUT, trimmed, projectId = projectId)
  }

  private fun stopPtySessionInternal(emitNotice: Boolean) {
    val (existing, prevProject) =
      synchronized(workspaceLock) {
        val session = activePtySession
        val prev = activePtyProjectId
        activePtySession = null
        activePtyProjectId = null
        _isPtyActive.value = false
        session to prev
      }
    existing?.close()
    if (prevProject != null) {
      flushPtyPartialLine(prevProject)
      if (emitNotice) {
        appendLine(
          TerminalStreamKind.SYSTEM,
          "\u001B[2m[pty] interactive shell stopped\u001B[0m",
          projectId = prevProject,
        )
      }
      scope.launch { fileRepository.refreshFileTree(prevProject) }
    }
  }

  private fun schedulePtyFileRefresh(projectId: String) {
    ptyRefreshJob?.cancel()
    ptyRefreshJob =
      scope.launch {
        delay(1200L)
        fileRepository.refreshFileTree(projectId)
      }
  }

  private fun schedulePtyPublish(projectId: String, expectedEpoch: Long) {
    if (ptyPublishJob?.isActive == true) return
    ptyPublishJob =
      scope.launch {
        delay(32L)
        synchronized(workspaceLock) {
          if (ptyPublishEpoch != expectedEpoch) return@synchronized
          val buffer = bufferForLocked(projectId)
          rebuildBufferLinesLocked(buffer, projectId)
          lastPtyPublishAtMs = System.currentTimeMillis()
        }
      }
  }

  internal fun consumePtyOutputChunk(rawChunk: String, projectId: String) {
    if (rawChunk.isEmpty()) return
    val targetProject = normalizeProjectId(projectId)
    var completedLine = false
    var publishEpochForSchedule: Long? = null
    synchronized(workspaceLock) {
      val buffer = bufferForLocked(targetProject)
      if (buffer.vtEmulator.cols != ptyCols || buffer.vtEmulator.rows != ptyRows) {
        buffer.vtEmulator.resize(ptyCols, ptyRows)
      }
      val feedResult = buffer.vtEmulator.feed(rawChunk)
      completedLine = feedResult.completedLine
      if (feedResult.screenCleared) {
        buffer.prePtyLines = emptyList()
        buffer.vtLineIds.clear()
      }
      val now = System.currentTimeMillis()
      val isUnconfined = dispatcher == Dispatchers.Unconfined
      val elapsed = now - lastPtyPublishAtMs
      if (lastPtyPublishAtMs == 0L || elapsed >= 48L || feedResult.screenCleared) {
        consecutiveBurstChunks = 0
      } else if (elapsed < 16L) {
        consecutiveBurstChunks++
      }
      if (isUnconfined || feedResult.screenCleared || consecutiveBurstChunks < 4 || elapsed >= 32L) {
        ptyPublishEpoch++
        ptyPublishJob?.cancel()
        ptyPublishJob = null
        rebuildBufferLinesLocked(buffer, targetProject)
        lastPtyPublishAtMs = now
      } else {
        publishEpochForSchedule = ptyPublishEpoch
      }
    }
    publishEpochForSchedule?.let { epoch ->
      schedulePtyPublish(targetProject, epoch)
    }
    if (completedLine) {
      schedulePtyFileRefresh(targetProject)
    }
  }

  private fun rebuildBufferLinesLocked(
    buffer: WorkspaceTerminalBuffer,
    projectId: String,
  ) {
    val ansiLines = buffer.vtEmulator.toAnsiLines()
    while (buffer.vtLineIds.size < ansiLines.size) {
      buffer.vtLineIds.add(nextLineId())
    }
    while (buffer.vtLineIds.size > ansiLines.size) {
      buffer.vtLineIds.removeAt(buffer.vtLineIds.lastIndex)
    }
    val vtLines =
      ansiLines.mapIndexed { idx, txt ->
        TerminalLine(
          id = buffer.vtLineIds[idx],
          kind = TerminalStreamKind.STDOUT,
          text = txt,
        )
      }
    buffer.lines =
      if (buffer.vtEmulator.isAlternateScreen) {
        vtLines.takeLast(MAX_BUFFER_LINES)
      } else {
        (buffer.prePtyLines + vtLines).takeLast(MAX_BUFFER_LINES)
      }
    if (activeProjectId == projectId) {
      _terminalLines.value = buffer.lines
    }
  }

  private fun freezeVtLinesToPrePtyLocked(buffer: WorkspaceTerminalBuffer) {
    if (!buffer.vtEmulator.isEmpty() && !buffer.vtEmulator.isAlternateScreen) {
      val ansiLines = buffer.vtEmulator.toAnsiLines()
      while (buffer.vtLineIds.size < ansiLines.size) {
        buffer.vtLineIds.add(nextLineId())
      }
      val vtLines =
        ansiLines.mapIndexed { idx, txt ->
          TerminalLine(
            id = buffer.vtLineIds[idx],
            kind = TerminalStreamKind.STDOUT,
            text = txt,
          )
        }
      buffer.prePtyLines = (buffer.prePtyLines + vtLines).takeLast(MAX_BUFFER_LINES)
    }
    buffer.vtEmulator.reset(clearScrollback = true)
    buffer.vtLineIds.clear()
    buffer.lines = buffer.prePtyLines
  }

  private fun flushPtyPartialLine(projectId: String = activeProjectId) {
    synchronized(workspaceLock) {
      ptyPublishEpoch++
      ptyPublishJob?.cancel()
      ptyPublishJob = null
      val target = normalizeProjectId(projectId)
      val buffer = bufferForLocked(target)
      freezeVtLinesToPrePtyLocked(buffer)
      if (activeProjectId == target) {
        _terminalLines.value = buffer.lines
      }
    }
  }

  private fun recordHistory(command: String, projectId: String = activeProjectId) {
    synchronized(workspaceLock) {
      val target = normalizeProjectId(projectId)
      val buffer = bufferForLocked(target)
      buffer.commandHistory =
        if (buffer.commandHistory.lastOrNull() == command) buffer.commandHistory
        else (buffer.commandHistory + command).takeLast(50)
      if (activeProjectId == target) {
        _commandHistory.value = buffer.commandHistory
      }
    }
  }

  private fun setLastExitCode(code: Int?, projectId: String = activeProjectId) {
    synchronized(workspaceLock) {
      val target = normalizeProjectId(projectId)
      val buffer = bufferForLocked(target)
      buffer.lastExitCode = code
      if (activeProjectId == target) {
        _lastExitCode.value = code
      }
    }
  }

  private fun setCommandRunning(running: Boolean, projectId: String = activeProjectId) {
    synchronized(workspaceLock) {
      val target = normalizeProjectId(projectId)
      val buffer = bufferForLocked(target)
      buffer.isCommandRunning = running
      if (activeProjectId == target) {
        _isCommandRunning.value = running
      }
    }
  }

  private fun appendLine(
    kind: TerminalStreamKind,
    text: String,
    exitCode: Int? = null,
    projectId: String = activeProjectId,
  ) {
    val line =
      TerminalLine(
        id = nextLineId(),
        kind = kind,
        text = text,
        exitCode = exitCode,
      )
    _streamEvents.tryEmit(line)
    synchronized(workspaceLock) {
      ptyPublishEpoch++
      ptyPublishJob?.cancel()
      ptyPublishJob = null
      val target = normalizeProjectId(projectId)
      val buffer = bufferForLocked(target)
      if (!buffer.vtEmulator.isEmpty()) {
        freezeVtLinesToPrePtyLocked(buffer)
      }
      buffer.prePtyLines = (buffer.prePtyLines + line).takeLast(MAX_BUFFER_LINES)
      buffer.lines = buffer.prePtyLines
      if (activeProjectId == target) {
        _terminalLines.value = buffer.lines
      }
    }
  }

  private fun nextLineId(): String = "tl-${lineIdCounter.incrementAndGet()}"

  private fun stripAnsi(input: String): String =
    input.replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), "")

  companion object {
    private const val DEFAULT_PROJECT_ID = "proj-api"
    private const val MAX_BUFFER_LINES = 500
    private const val MAX_RECONNECT_ATTEMPTS = 5
  }
}
