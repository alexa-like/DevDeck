package com.shellpilot.app.data.sandbox

import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.TerminalStreamKind
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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
 * Resilient remote WebSocket sandbox client (OkHttp WebSockets + SharedFlow)
 * with exponential-backoff reconnection, heartbeat ping/pong, session auth headers,
 * and an offline dry-run Simulated Sandbox fallback runner.
 */
class SandboxTerminalClient(
  private val fileRepository: WorkspaceFileRepository,
  dispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .pingInterval(15, TimeUnit.SECONDS)
      .connectTimeout(10, TimeUnit.SECONDS)
      .readTimeout(0, TimeUnit.MILLISECONDS)
      .build(),
  private val simulatedChunkDelayMs: Long = 80L,
  private val sandboxProviderClient: SandboxProviderClient? = null,
  private val context: android.content.Context? = null,
) : SandboxTransport {

  private val prootRunner = context?.let { ProotProcessRunner(it) }

  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val lineIdCounter = AtomicLong(0)

  private val _connectionState = MutableStateFlow(SandboxConnectionState.SIMULATED)
  private val _terminalLines =
    MutableStateFlow(
      listOf(
        TerminalLine(
          id = nextLineId(),
          kind = TerminalStreamKind.SYSTEM,
          text = "\u001B[2m[shellpilot] sandbox bridge initialized · SIMULATED DRY-RUN mode active\u001B[0m",
        ),
        TerminalLine(
          id = nextLineId(),
          kind = TerminalStreamKind.SYSTEM,
          text = "\u001B[2m[hint] tap 'Remote WSS' above to attach a Docker/Firecracker container, or run commands offline.\u001B[0m",
        ),
      )
    )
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
  private var activeCommandJob: Job? = null
  private var activePtySession: ProotInteractiveSession? = null
  @Volatile private var activePtyProjectId: String? = null
  private var ptyRefreshJob: Job? = null
  private val ptyLock = Any()
  private val ptyPartialLineBuffer = StringBuilder()
  private var ptyPartialLineId: String? = null
  private var pendingRemoteResult: CompletableDeferred<CommandExecutionResult>? = null
  private var remoteStdoutAcc = StringBuilder()
  private var remoteStderrAcc = StringBuilder()
  private var manualDisconnect = false
  @Volatile private var activeRemoteEndpointUrl: String? = null
  @Volatile private var activeSandboxProvider: SavedSandboxProviderConfig? = null
  private val sessionCommandCount = java.util.concurrent.atomic.AtomicInteger(0)
  private val sessionDurationMs = AtomicLong(0L)

  override fun observeConnectionState(): StateFlow<SandboxConnectionState> =
    _connectionState.asStateFlow()

  override fun observeTerminalStream(): StateFlow<List<TerminalLine>> =
    _terminalLines.asStateFlow()

  override fun observeLastExitCode(): StateFlow<Int?> = _lastExitCode.asStateFlow()

  override fun observeCommandHistory(): StateFlow<List<String>> = _commandHistory.asStateFlow()

  override fun observeIsCommandRunning(): StateFlow<Boolean> = _isCommandRunning.asStateFlow()

  override fun observePtyActive(): StateFlow<Boolean> = _isPtyActive.asStateFlow()

  override fun isLocalProotReady(): Boolean = prootRunner?.isReadyForExecution() == true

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
        if (provider.isLocalFallback) "Docker / Local Execution (fallback)"
        else "${provider.displayName} (${provider.endpointTargetLabel})"
      appendLine(
        TerminalStreamKind.SYSTEM,
        "\u001B[36m[sandbox] active provider switched to $modeLabel\u001B[0m",
      )
    }
  }

  override fun currentSessionStats(): Pair<Int, Long> =
    sessionCommandCount.get() to sessionDurationMs.get()

  override fun observeProotEnvironment(): StateFlow<ProotEnvironmentSnapshot> =
    prootRunner?.observeEnvironment() ?: MutableStateFlow(ProotEnvironmentSnapshot())

  override fun observeProotSetupProgress(): StateFlow<ProotSetupProgress> =
    prootRunner?.observeSetupProgress() ?: MutableStateFlow(ProotSetupProgress())

  override fun refreshProotEnvironment(): ProotEnvironmentSnapshot =
    prootRunner?.refreshEnvironment() ?: ProotEnvironmentSnapshot()

  override suspend fun setupProotEnvironment(forceReinstall: Boolean): Result<Unit> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[proot] starting Ubuntu 24.04 ARM64 & AI CLI provisioning...\u001B[0m",
    )
    val res = runner.setupUbuntuAndCliTools(forceReinstall = forceReinstall)
    res.fold(
      onSuccess = {
        appendLine(
          TerminalStreamKind.SYSTEM,
          "\u001B[32m[proot] Ubuntu rootfs & AI CLIs ready in /root/projects\u001B[0m",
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

  override suspend fun runProotDiagnostic(command: String): Result<CommandExecutionResult> {
    val runner =
      prootRunner
        ?: return Result.failure(IllegalStateException("On-device PRoot runner unavailable."))
    appendLine(TerminalStreamKind.COMMAND, "$ $command")
    val res =
      runner.runDiagnosticCheck(command = command) { isErr, line ->
        appendLine(if (isErr) TerminalStreamKind.STDERR else TerminalStreamKind.STDOUT, line)
      }
    res.onSuccess { exec ->
      _lastExitCode.value = exec.exitCode
      appendLine(
        if (exec.exitCode == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
        if (exec.exitCode == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit ${exec.exitCode}]\u001B[0m",
        exitCode = exec.exitCode,
      )
    }.onFailure { err ->
      _lastExitCode.value = 1
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[proot diagnostic] ${err.message}\u001B[0m",
        exitCode = 1,
      )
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

    manualDisconnect = false
    activeRemoteEndpointUrl = cleanUrl
    reconnectJob?.cancel()
    webSocket?.close(1000, "Reconnecting")
    webSocket = null

    _connectionState.value = SandboxConnectionState.CONNECTING
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[wss] connecting to $cleanUrl (project=$projectId, heartbeat=15s)...\u001B[0m",
    )

    openSocketWithBackoff(
      endpointWss = cleanUrl,
      sessionToken = sessionToken,
      projectId = projectId,
      attempt = 0,
    )
    return Result.success(Unit)
  }

  override suspend fun enableSimulatedMode(projectId: String) {
    manualDisconnect = true
    activeRemoteEndpointUrl = null
    reconnectJob?.cancel()
    stopPtySessionInternal(emitNotice = false)
    webSocket?.close(1000, "Switching to simulated mode")
    webSocket = null
    _connectionState.value = SandboxConnectionState.SIMULATED
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[33m[sandbox] switched to SIMULATED DRY-RUN runner for '$projectId'\u001B[0m",
    )
  }

  override suspend fun disconnect(): Result<Unit> {
    manualDisconnect = true
    activeRemoteEndpointUrl = null
    reconnectJob?.cancel()
    activeCommandJob?.cancel()
    stopPtySessionInternal(emitNotice = false)
    pendingRemoteResult?.cancel(CancellationException("Sandbox disconnected"))
    pendingRemoteResult = null
    webSocket?.close(1000, "Operator disconnected")
    webSocket = null
    _isCommandRunning.value = false
    _connectionState.value = SandboxConnectionState.DISCONNECTED
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[2m[sandbox] disconnected\u001B[0m",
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

    stopPtySessionInternal(emitNotice = false)
    synchronized(ptyLock) {
      ptyPartialLineBuffer.setLength(0)
      ptyPartialLineId = null
    }

    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[36m[pty] starting interactive Ubuntu shell in /root/projects/$projectId...\u001B[0m",
    )

    val sessionResult =
      runner.startInteractiveSession(
        workingDir = workingDir,
        projectId = projectId,
        cols = 80,
        rows = 28,
        onOutputChunk = { chunk ->
          consumePtyOutputChunk(chunk, projectId)
        },
        onExit = { code ->
          flushPtyPartialLine()
          activePtySession = null
          activePtyProjectId = null
          _isPtyActive.value = false
          _lastExitCode.value = code
          appendLine(
            if (code == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
            "\u001B[2m[pty] interactive shell exited ($code)\u001B[0m",
            exitCode = code,
          )
          scope.launch { fileRepository.refreshFileTree(projectId) }
        },
      )

    sessionResult.onSuccess { session ->
      activePtySession = session
      activePtyProjectId = projectId
      _isPtyActive.value = true
    }.onFailure { err ->
      _isPtyActive.value = false
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[pty start failed] ${err.message ?: err.javaClass.simpleName}\u001B[0m",
      )
    }

    return sessionResult.map { Unit }
  }

  override suspend fun sendPtyInput(rawInput: String): Result<Unit> {
    val session = activePtySession
    if (!_isPtyActive.value || session == null || !session.isAlive) {
      _isPtyActive.value = false
      activePtySession = null
      return Result.failure(IllegalStateException("No active interactive PTY session."))
    }

    if (rawInput.endsWith("\n")) {
      val trimmed = rawInput.trim()
      if (trimmed.isNotEmpty() && !trimmed.startsWith("\u001B") && trimmed.none { it.code < 32 }) {
        _commandHistory.update { history ->
          if (history.lastOrNull() == trimmed) history else (history + trimmed).takeLast(50)
        }
      }
    }

    val written = session.writeInput(rawInput)
    if (!written) {
      return Result.failure(IllegalStateException("Failed to write input to PTY stdin."))
    }
    return Result.success(Unit)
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
    val cleanCmd = command.trim()
    if (cleanCmd.isEmpty()) {
      return Result.failure(IllegalArgumentException("Command cannot be empty."))
    }

    _commandHistory.update { history ->
      if (history.lastOrNull() == cleanCmd) history else (history + cleanCmd).takeLast(50)
    }
    appendLine(TerminalStreamKind.COMMAND, "$ $cleanCmd")

    if (_connectionState.value == SandboxConnectionState.DISCONNECTED) {
      _connectionState.value = SandboxConnectionState.SIMULATED
      appendLine(
        TerminalStreamKind.SYSTEM,
        "\u001B[33m[fallback] no active WSS tunnel; running inside offline SIMULATED sandbox.\u001B[0m",
      )
    }

    val startMs = System.currentTimeMillis()
    _isCommandRunning.value = true

    return try {
      val cloudProvider = activeSandboxProvider
      val result =
        when {
          _connectionState.value == SandboxConnectionState.CONNECTED && webSocket != null ->
            executeOverRemoteWebSocket(projectId, cleanCmd, workingDir, startMs)
          cloudProvider != null &&
            !cloudProvider.isLocalFallback &&
            cloudProvider.isConfigured &&
            sandboxProviderClient != null &&
            !cloudProvider.baseUrl.startsWith("wss://") &&
            !cloudProvider.baseUrl.startsWith("ws://") ->
            executeOverCloudSandboxRest(cloudProvider, projectId, cleanCmd, workingDir)
          prootRunner != null &&
            prootRunner.isReadyForExecution() &&
            (cloudProvider == null || cloudProvider.isLocalFallback) -> {
            val res =
              prootRunner.runCommand(cleanCmd, workingDir, projectId = projectId) { isErr, line ->
                appendLine(
                  if (isErr) TerminalStreamKind.STDERR else TerminalStreamKind.STDOUT,
                  line,
                )
              }
            appendLine(
              if (res.exitCode == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
              if (res.exitCode == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit ${res.exitCode}]\u001B[0m",
              exitCode = res.exitCode,
            )
            res
          }
          else ->
            executeInSimulatedSandbox(projectId, cleanCmd, workingDir, startMs)
        }
      _lastExitCode.value = result.exitCode
      sessionCommandCount.incrementAndGet()
      sessionDurationMs.addAndGet(result.durationMs.coerceAtLeast(1L))
      fileRepository.refreshFileTree(projectId)
      Result.success(result)
    } catch (ce: CancellationException) {
      _lastExitCode.value = 130
      appendLine(TerminalStreamKind.STDERR, "\u001B[31m^C (exit 130)\u001B[0m", exitCode = 130)
      Result.failure(ce)
    } catch (t: Throwable) {
      _lastExitCode.value = 1
      appendLine(
        TerminalStreamKind.STDERR,
        "\u001B[31m[exec error] ${t.message ?: t.javaClass.simpleName}\u001B[0m",
        exitCode = 1,
      )
      Result.failure(t)
    } finally {
      _isCommandRunning.value = false
      activeCommandJob = null
    }
  }

  override suspend fun sendInterrupt() {
    val pty = activePtySession
    if (_isPtyActive.value && pty != null && pty.isAlive) {
      pty.sendInterrupt()
      return
    }
    if (_connectionState.value == SandboxConnectionState.CONNECTED) {
      webSocket?.send("""{"type":"signal","sig":"SIGINT"}""")
    }
    activeCommandJob?.cancel(CancellationException("SIGINT"))
    pendingRemoteResult?.cancel(CancellationException("SIGINT"))
    pendingRemoteResult = null
    _isCommandRunning.value = false
  }

  override fun clearTerminal() {
    synchronized(ptyLock) {
      ptyPartialLineBuffer.setLength(0)
      ptyPartialLineId = null
    }
    _terminalLines.value = emptyList()
    _lastExitCode.value = null
  }

  fun close() {
    manualDisconnect = true
    reconnectJob?.cancel()
    activeCommandJob?.cancel()
    ptyRefreshJob?.cancel()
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
    )
    val res = client.executeCloudCommand(provider, projectId, command, workingDir).getOrThrow()
    if (res.stdout.isNotBlank()) {
      res.stdout.lines().forEach { appendLine(TerminalStreamKind.STDOUT, it) }
    }
    if (res.stderr.isNotBlank()) {
      res.stderr.lines().forEach { appendLine(TerminalStreamKind.STDERR, it) }
    }
    appendLine(
      if (res.exitCode == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
      if (res.exitCode == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit ${res.exitCode}]\u001B[0m",
      exitCode = res.exitCode,
    )
    return res
  }

  private suspend fun executeInSimulatedSandbox(
    projectId: String,
    command: String,
    workingDir: String,
    startMs: Long,
  ): CommandExecutionResult {
    val jobDeferred = CompletableDeferred<CommandExecutionResult>()
    val stdout = StringBuilder()
    val stderr = StringBuilder()

    val job =
      scope.launch {
        try {
          val exitCode = runSimulatedCommand(projectId, command, workingDir, stdout, stderr)
          val duration = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
          jobDeferred.complete(
            CommandExecutionResult(
              command = command,
              exitCode = exitCode,
              stdout = stdout.toString().trimEnd(),
              stderr = stderr.toString().trimEnd(),
              durationMs = duration,
              sandboxMode = SandboxConnectionState.SIMULATED,
            )
          )
        } catch (ce: CancellationException) {
          jobDeferred.cancel(ce)
          throw ce
        } catch (t: Throwable) {
          jobDeferred.completeExceptionally(t)
        }
      }
    activeCommandJob = job
    return jobDeferred.await()
  }

  private suspend fun runSimulatedCommand(
    projectId: String,
    command: String,
    workingDir: String,
    stdoutAcc: StringBuilder,
    stderrAcc: StringBuilder,
  ): Int {
    val tokens = command.trim().split(Regex("\\s+"))
    val bin = tokens.firstOrNull().orEmpty()

    suspend fun emitOut(line: String) {
      currentCoroutineContext().ensureActive()
      stdoutAcc.appendLine(stripAnsi(line))
      appendLine(TerminalStreamKind.STDOUT, line)
      if (simulatedChunkDelayMs > 0) delay(simulatedChunkDelayMs)
    }

    suspend fun emitErr(line: String, exitCode: Int? = null) {
      currentCoroutineContext().ensureActive()
      stderrAcc.appendLine(stripAnsi(line))
      appendLine(TerminalStreamKind.STDERR, line, exitCode = exitCode)
      if (simulatedChunkDelayMs > 0) delay(simulatedChunkDelayMs)
    }

    return when {
      bin == "clear" -> {
        clearTerminal()
        0
      }

      bin == "help" -> {
        emitOut("Built-in sandbox commands: ls [dir], cat <file>, head <file>, tail <file>, wc <file>, grep <query>, mkdir <dir>, touch <file>, pwd, echo, git status, clear")
        0
      }

      bin == "pwd" -> {
        emitOut(workingDir)
        0
      }

      bin == "echo" -> {
        val rest = command.removePrefix("echo").trim()
        emitOut(rest)
        0
      }

      bin == "ls" -> {
        val subPath = tokens.getOrNull(1)?.takeIf { it.isNotBlank() } ?: "."
        val entriesRes = fileRepository.listDir(projectId, subPath, depth = 2)
        entriesRes.fold(
          onSuccess = { entries ->
            if (entries.isEmpty()) {
              emitOut("(empty workspace)")
            } else {
              entries.forEach { node ->
                val formatted =
                  if (node.isDirectory) "\u001B[34m${node.path}/\u001B[0m" else node.path
                emitOut(formatted)
              }
            }
            0
          },
          onFailure = { err ->
            emitErr("\u001B[31mls: ${err.message}\u001B[0m", exitCode = 1)
            1
          },
        )
      }

      bin == "mkdir" -> {
        val target = tokens.getOrNull(1)
        if (target.isNullOrBlank()) {
          emitErr("\u001B[31mmkdir: missing operand\u001B[0m", exitCode = 1)
          1
        } else {
          fileRepository.createDir(projectId, target).fold(
            onSuccess = {
              emitOut("created directory '$target'")
              0
            },
            onFailure = { err ->
              emitErr("\u001B[31mmkdir: ${err.message}\u001B[0m", exitCode = 1)
              1
            },
          )
        }
      }

      bin == "touch" -> {
        val target = tokens.getOrNull(1)
        if (target.isNullOrBlank()) {
          emitErr("\u001B[31mtouch: missing file operand\u001B[0m", exitCode = 1)
          1
        } else {
          val existing = fileRepository.readFile(projectId, target)
          if (existing.isSuccess) {
            0
          } else {
            fileRepository.writeFile(projectId, target, "").fold(
              onSuccess = { 0 },
              onFailure = { err ->
                emitErr("\u001B[31mtouch: ${err.message}\u001B[0m", exitCode = 1)
                1
              },
            )
          }
        }
      }

      bin == "head" || bin == "tail" -> {
        val flag = tokens.getOrNull(1)
        val count =
          if (flag != null && flag.startsWith("-") && flag.drop(1).toIntOrNull() != null) {
            flag.drop(1).toInt().coerceIn(1, 200)
          } else {
            10
          }
        val target =
          if (flag != null && flag.startsWith("-") && flag.drop(1).toIntOrNull() != null) {
            tokens.getOrNull(2)
          } else {
            tokens.getOrNull(1)
          }
        if (target.isNullOrBlank()) {
          emitErr("\u001B[31m$bin: missing file operand\u001B[0m", exitCode = 1)
          1
        } else {
          fileRepository.readFile(projectId, target).fold(
            onSuccess = { text ->
              val lines = text.lines()
              val slice = if (bin == "head") lines.take(count) else lines.takeLast(count)
              slice.forEach { emitOut(it) }
              0
            },
            onFailure = { err ->
              emitErr("\u001B[31m$bin: ${err.message}\u001B[0m", exitCode = 1)
              1
            },
          )
        }
      }

      bin == "wc" -> {
        val target = tokens.getOrNull(1)
        if (target.isNullOrBlank()) {
          emitErr("\u001B[31mwc: missing file operand\u001B[0m", exitCode = 1)
          1
        } else {
          fileRepository.readFile(projectId, target).fold(
            onSuccess = { text ->
              val lineCount = if (text.isEmpty()) 0 else text.lines().size
              val wordCount = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
              val byteCount = text.toByteArray(Charsets.UTF_8).size
              emitOut(" $lineCount  $wordCount $byteCount $target")
              0
            },
            onFailure = { err ->
              emitErr("\u001B[31mwc: ${err.message}\u001B[0m", exitCode = 1)
              1
            },
          )
        }
      }

      bin == "grep" -> {
        val query = tokens.getOrNull(1)?.trim('"', '\'')
        val scopePath = tokens.getOrNull(2) ?: "."
        if (query.isNullOrBlank()) {
          emitErr("\u001B[31mgrep: missing search pattern\u001B[0m", exitCode = 1)
          1
        } else {
          val filesRes = fileRepository.listDir(projectId, scopePath, depth = 5)
          filesRes.fold(
            onSuccess = { nodes ->
              var hits = 0
              nodes.filter { !it.isDirectory }.forEach { node ->
                val text = fileRepository.readFile(projectId, node.path).getOrNull() ?: return@forEach
                text.lines().forEachIndexed { idx, line ->
                  if (line.contains(query, ignoreCase = true) && hits < 50) {
                    emitOut("\u001B[36m${node.path}:${idx + 1}:\u001B[0m $line")
                    hits++
                  }
                }
              }
              if (hits == 0) 1 else 0
            },
            onFailure = { err ->
              emitErr("\u001B[31mgrep: ${err.message}\u001B[0m", exitCode = 1)
              1
            },
          )
        }
      }

      bin == "cat" -> {
        val target = tokens.getOrNull(1)
        if (target.isNullOrBlank()) {
          emitErr("\u001B[31mcat: missing file operand\u001B[0m", exitCode = 1)
          1
        } else {
          val readRes = fileRepository.readFile(projectId, target)
          readRes.fold(
            onSuccess = { text ->
              text.lines().forEach { emitOut(it) }
              0
            },
            onFailure = { err ->
              emitErr("\u001B[31mcat: ${err.message}\u001B[0m", exitCode = 1)
              1
            },
          )
        }
      }

      bin == "git" && tokens.getOrNull(1) == "status" -> {
        val entries = fileRepository.listDir(projectId, ".", depth = 5).getOrNull().orEmpty()
        val changed = entries.filter { it.statusBadge != null }
        if (changed.isEmpty()) {
          emitOut("\u001B[32mOn branch main · nothing to commit, working tree clean\u001B[0m")
        } else {
          changed.forEach {
            val badge = it.statusBadge ?: "M"
            emitOut(" \u001B[33m$badge\u001B[0m  ${it.path}")
          }
        }
        0
      }

      command.startsWith("npm test") -> {
        emitOut("\u001B[2m> vitest run --environment isolated-node\u001B[0m")
        val guardContent =
          fileRepository.readFile(projectId, "server/src/auth/jwt_guard.ts").getOrNull().orEmpty()
        if (guardContent.contains("TODO: reject missing kid") ||
          (!guardContent.contains("MISSING_KID") && !guardContent.contains("hardened"))
        ) {
          emitErr(
            "\u001B[31mFAIL\u001B[0m server/src/auth/jwt_guard.test.ts",
          )
          emitErr(
            "\u001B[31m  AssertionError: expected missing 'kid' header to reject with MISSING_KID\u001B[0m",
          )
          emitErr(
            "\u001B[2m    at verifyBearerToken (server/src/auth/jwt_guard.ts:10:21)\u001B[0m",
            exitCode = 1,
          )
          1
        } else {
          emitOut("\u001B[32mPASS\u001B[0m server/src/auth/jwt_guard.test.ts (2 tests, 14ms)")
          0
        }
      }

      command.startsWith("cargo test") -> {
        emitOut("\u001B[2m   Compiling rust-sandbox-daemon v0.1.0 ($workingDir)\u001B[0m")
        emitOut("\u001B[32mtest result: ok.\u001B[0m 4 passed; 0 failed; 0 ignored")
        0
      }

      command.startsWith("python3") -> {
        val scriptPath = tokens.getOrNull(1)
        if (scriptPath != null && fileRepository.readFile(projectId, scriptPath).isFailure) {
          emitErr("\u001B[31mpython3: can't open file '$scriptPath': No such file\u001B[0m", exitCode = 2)
          2
        } else {
          emitOut("""{"valid": true, "egress": "deny", "sandbox": "isolated"}""")
          0
        }
      }

      bin == "exit" -> {
        val code = tokens.getOrNull(1)?.toIntOrNull() ?: 1
        if (code == 0) {
          emitOut("\u001B[32m[exit 0]\u001B[0m")
        } else {
          emitErr("\u001B[31m[simulated non-zero exit $code]\u001B[0m", exitCode = code)
        }
        code
      }

      command.contains("fail") -> {
        emitErr("\u001B[31m[stderr] simulated failure triggered by command '$command'\u001B[0m", exitCode = 1)
        1
      }

      else -> {
        emitOut("\u001B[32m[simulated-exec]\u001B[0m ran '$command' in $workingDir (exit 0)")
        0
      }
    }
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
            )
          }

          override fun onMessage(webSocket: WebSocket, text: String) {
            handleRemoteFrame(text)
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
        "\u001B[31m[wss] max reconnect attempts reached ($reason). Switch to SIMULATED mode to work offline.\u001B[0m",
      )
      return
    }

    val delayMs = (1000L shl (nextAttempt - 1).coerceAtMost(4)).coerceAtMost(30_000L)
    _connectionState.value = SandboxConnectionState.CONNECTING
    appendLine(
      TerminalStreamKind.SYSTEM,
      "\u001B[33m[wss] dropped ($reason). Reconnecting attempt $nextAttempt/$MAX_RECONNECT_ATTEMPTS in ${delayMs}ms...\u001B[0m",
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

  private fun handleRemoteFrame(frame: String) {
    val trimmed = frame.trim()
    val parsedJson = runCatching { JSONObject(trimmed) }.getOrNull()
    if (parsedJson != null) {
      val frameType = parsedJson.optString("type", "")
      val chunkText = parsedJson.optString("chunk", "")
      when {
        frameType == "stderr" -> {
          remoteStderrAcc.appendLine(stripAnsi(chunkText))
          appendLine(TerminalStreamKind.STDERR, chunkText)
        }
        frameType == "exit" || parsedJson.has("exit_code") -> {
          val code = parsedJson.optInt("exit_code", 0)
          _lastExitCode.value = code
          appendLine(
            if (code == 0) TerminalStreamKind.SYSTEM else TerminalStreamKind.STDERR,
            if (code == 0) "\u001B[32m[exit 0]\u001B[0m" else "\u001B[31m[exit $code]\u001B[0m",
            exitCode = code,
          )
          pendingRemoteResult?.complete(
            CommandExecutionResult(
              command = _commandHistory.value.lastOrNull().orEmpty(),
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
          appendLine(TerminalStreamKind.STDOUT, out)
        }
      }
      return
    }

    remoteStdoutAcc.appendLine(stripAnsi(trimmed))
    appendLine(TerminalStreamKind.STDOUT, trimmed)
  }

  private fun stopPtySessionInternal(emitNotice: Boolean) {
    val existing = activePtySession
    activePtySession = null
    val prevProject = activePtyProjectId
    activePtyProjectId = null
    _isPtyActive.value = false
    existing?.close()
    flushPtyPartialLine()
    if (emitNotice && existing != null) {
      appendLine(TerminalStreamKind.SYSTEM, "\u001B[2m[pty] interactive shell closed\u001B[0m")
    }
    if (prevProject != null) {
      scope.launch { fileRepository.refreshFileTree(prevProject) }
    }
  }

  private fun schedulePtyFileRefresh(projectId: String) {
    ptyRefreshJob?.cancel()
    ptyRefreshJob =
      scope.launch {
        delay(450L)
        fileRepository.refreshFileTree(projectId)
      }
  }

  internal fun consumePtyOutputChunk(rawChunk: String, projectId: String) {
    if (rawChunk.isEmpty()) return
    // Strip OSC sequences and non-SGR CSI cursor/mode sequences while keeping \u001B[...m SGR colors
    val sanitized =
      rawChunk
        .replace("\r\n", "\n")
        .replace(OSC_REGEX, "")
        .replace(NON_SGR_CSI_REGEX, "")

    var completedLines = false
    synchronized(ptyLock) {
      for (ch in sanitized) {
        when (ch) {
          '\n' -> {
            val finalized = ptyPartialLineBuffer.toString()
            commitPartialOrAppendLocked(finalized, finalize = true)
            ptyPartialLineBuffer.setLength(0)
            ptyPartialLineId = null
            completedLines = true
          }
          '\r' -> {
            ptyPartialLineBuffer.setLength(0)
          }
          '\u0008', '\u007F' -> {
            if (ptyPartialLineBuffer.isNotEmpty()) {
              ptyPartialLineBuffer.deleteCharAt(ptyPartialLineBuffer.length - 1)
            }
          }
          else -> {
            ptyPartialLineBuffer.append(ch)
          }
        }
      }
      if (ptyPartialLineBuffer.isNotEmpty()) {
        commitPartialOrAppendLocked(ptyPartialLineBuffer.toString(), finalize = false)
      }
    }
    if (completedLines) {
      schedulePtyFileRefresh(projectId)
    }
  }

  private fun commitPartialOrAppendLocked(text: String, finalize: Boolean) {
    val currentId = ptyPartialLineId
    if (currentId == null) {
      val newId = nextLineId()
      val line = TerminalLine(id = newId, kind = TerminalStreamKind.STDOUT, text = text)
      if (!finalize) {
        ptyPartialLineId = newId
      }
      _terminalLines.update { existing -> (existing + line).takeLast(MAX_BUFFER_LINES) }
      if (finalize) {
        _streamEvents.tryEmit(line)
      }
    } else {
      val updatedLine = TerminalLine(id = currentId, kind = TerminalStreamKind.STDOUT, text = text)
      _terminalLines.update { existing ->
        val idx = existing.indexOfLast { it.id == currentId }
        if (idx >= 0) {
          existing.toMutableList().apply { set(idx, updatedLine) }
        } else {
          (existing + updatedLine).takeLast(MAX_BUFFER_LINES)
        }
      }
      if (finalize) {
        _streamEvents.tryEmit(updatedLine)
      }
    }
  }

  private fun flushPtyPartialLine() {
    synchronized(ptyLock) {
      ptyPartialLineBuffer.setLength(0)
      ptyPartialLineId = null
    }
  }

  private fun appendLine(
    kind: TerminalStreamKind,
    text: String,
    exitCode: Int? = null,
  ) {
    val line =
      TerminalLine(
        id = nextLineId(),
        kind = kind,
        text = text,
        exitCode = exitCode,
      )
    _streamEvents.tryEmit(line)
    _terminalLines.update { existing -> (existing + line).takeLast(MAX_BUFFER_LINES) }
  }

  private fun nextLineId(): String = "tl-${lineIdCounter.incrementAndGet()}"

  private fun stripAnsi(input: String): String =
    input.replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), "")

  companion object {
    private const val MAX_BUFFER_LINES = 500
    private const val MAX_RECONNECT_ATTEMPTS = 5
    private val OSC_REGEX = Regex("\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)")
    private val NON_SGR_CSI_REGEX = Regex("\u001B\\[[0-9;?]*[A-LN-Za-ln-z]")
  }
}
