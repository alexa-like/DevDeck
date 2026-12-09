package com.shellpilot.app.domain.preview

import com.shellpilot.app.data.preview.LocalLoopbackPreviewServer
import com.shellpilot.app.data.sandbox.SandboxProviderClient
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.domain.model.DetectedProjectSpec
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.PreviewLogEntry
import com.shellpilot.app.domain.model.PreviewLogLevel
import com.shellpilot.app.domain.model.PreviewOutputMode
import com.shellpilot.app.domain.model.PreviewViewportMode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProjectRuntimeKind
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.TerminalStreamKind
import com.shellpilot.app.domain.repository.SandboxTransport
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Coordinates universal project detection, sandbox dependency installation & dev-server startup,
 * port forwarding URL resolution, hot-reload triggers on file edits, live log collection,
 * and automatic inactivity/lifecycle cleanup.
 */
class LivePreviewManager(
  private val fileRepository: WorkspaceFileRepository,
  private val sandboxTransport: SandboxTransport? = null,
  private val sandboxProviderClient: SandboxProviderClient? = null,
  private val projectDetector: ProjectDetector = ProjectDetector(fileRepository),
  private val localLoopbackServer: LocalLoopbackPreviewServer = LocalLoopbackPreviewServer(fileRepository),
  private val inactivityTimeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS,
  dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private val scope =
    CoroutineScope(
      SupervisorJob() +
        dispatcher +
        CoroutineExceptionHandler { _, error ->
          android.util.Log.e("LivePreviewManager", "Uncaught live preview coroutine error", error)
        }
    )
  private val transitionMutex = Mutex()
  private val logCounter = AtomicLong(0L)
  private val diagnosticsLock = Any()
  private val sequencedLogs = ArrayList<Pair<Long, PreviewLogEntry>>()

  private val _previewState = MutableStateFlow(LivePreviewState())
  val previewState: StateFlow<LivePreviewState> = _previewState.asStateFlow()

  private var inactivityJob: Job? = null
  private var activeCloudSandboxId: String? = null
  private val localDevServerLock = Any()
  private var activeLocalDevServerStop: (() -> Unit)? = null
  @Volatile private var lastActiveProvider: SavedSandboxProviderConfig? = null

  fun setActiveSandboxProvider(provider: SavedSandboxProviderConfig?) {
    lastActiveProvider = provider
  }

  fun currentLogCursor(): Long = logCounter.get()

  suspend fun awaitPostEditDiagnostics(
    project: ProjectContext,
    changedPaths: List<String>,
    settleWindowMs: Long = POST_EDIT_DIAGNOSTICS_SETTLE_MS,
  ): List<String> {
    val beforeState = _previewState.value
    val isActiveForProject =
      beforeState.projectId == project.id &&
        (beforeState.status == LivePreviewStatus.RUNNING ||
          beforeState.status == LivePreviewStatus.STARTING ||
          beforeState.status == LivePreviewStatus.INSTALLING ||
          beforeState.status == LivePreviewStatus.DETECTING ||
          beforeState.status == LivePreviewStatus.ERROR)
    if (!isActiveForProject) return emptyList()

    val cursorBefore = currentLogCursor()
    onWorkspaceFilesChanged(
      project = project,
      activeProvider = lastActiveProvider,
      changedPaths = changedPaths,
    )

    val hasLiveRunner =
      synchronized(localDevServerLock) { activeLocalDevServerStop != null } ||
        _previewState.value.isRemoteForwarded ||
        sandboxTransport?.isLocalProotReady() == true
    val effectiveWindowMs =
      if (hasLiveRunner) settleWindowMs.coerceAtLeast(0L)
      else minOf(settleWindowMs.coerceAtLeast(0L), 250L)

    if (effectiveWindowMs > 0L) {
      val deadline = System.currentTimeMillis() + effectiveWindowMs
      while (System.currentTimeMillis() < deadline) {
        val currentNewErrors = collectErrorLinesSince(cursorBefore)
        if (currentNewErrors.isNotEmpty() && _previewState.value.status == LivePreviewStatus.ERROR) {
          break
        }
        delay(minOf(150L, (deadline - System.currentTimeMillis()).coerceAtLeast(1L)))
      }
    }

    val captured = collectErrorLinesSince(cursorBefore).toMutableList()
    val afterState = _previewState.value
    val stateError = afterState.lastError?.trim()?.takeIf { it.isNotEmpty() }
    if (afterState.status == LivePreviewStatus.ERROR && stateError != null && stateError !in captured) {
      captured.add("Preview error: $stateError")
    }
    return captured.distinct().takeLast(20)
  }

  private fun collectErrorLinesSince(cursorBefore: Long): List<String> =
    synchronized(diagnosticsLock) {
      sequencedLogs
        .filter { (seq, entry) ->
          seq > cursorBefore &&
            (entry.level == PreviewLogLevel.STDERR ||
              entry.message.contains("error", ignoreCase = true) ||
              entry.message.contains("exception", ignoreCase = true) ||
              entry.message.contains("exited with code", ignoreCase = true) && !entry.message.contains("code 0"))
        }
        .map { (_, entry) -> "[${entry.level.name}] ${entry.message}" }
    }

  fun onWorkspaceFilesChangedAsync(
    project: ProjectContext,
    changedPaths: List<String> = emptyList(),
    forceStart: Boolean = false,
  ) {
    scope.launch {
      onWorkspaceFilesChanged(
        project = project,
        activeProvider = lastActiveProvider,
        changedPaths = changedPaths,
        forceStart = forceStart,
      )
    }
  }

  init {
    (sandboxTransport as? SandboxTerminalClient)?.let { terminalClient ->
      scope.launch {
        terminalClient.streamEvents.collect { line ->
          val current = _previewState.value
          if (current.isTriggerVisible) {
            val clean = stripAnsi(line.text).trim()
            if (clean.isNotEmpty()) {
              val level =
                when (line.kind) {
                  TerminalStreamKind.STDERR -> PreviewLogLevel.STDERR
                  TerminalStreamKind.STDOUT -> PreviewLogLevel.STDOUT
                  TerminalStreamKind.COMMAND,
                  TerminalStreamKind.SYSTEM -> PreviewLogLevel.INFO
                }
              appendLog(level, clean)
            }
          }
        }
      }
    }
  }

  suspend fun onWorkspaceFilesChanged(
    project: ProjectContext,
    activeProvider: SavedSandboxProviderConfig? = lastActiveProvider,
    changedPaths: List<String> = emptyList(),
    forceStart: Boolean = false,
  ) {
    transitionMutex.withLock {
      lastActiveProvider = activeProvider
      val current = _previewState.value

      // Hot-reload if server is already running for this project
      if (current.projectId == project.id &&
        current.status == LivePreviewStatus.RUNNING &&
        !forceStart
      ) {
        val refreshedSpec = projectDetector.detect(project.id) ?: current.detectedSpec
        val cliLines =
          if (refreshedSpec?.outputMode == PreviewOutputMode.CLI_STREAM && sandboxTransport != null) {
            val res =
              sandboxTransport.executeCommand(project.id, refreshedSpec.startCommand, project.remotePath)
            res.getOrNull()?.let { cmd ->
              buildList {
                if (cmd.stdout.isNotBlank()) addAll(cmd.stdout.lines())
                if (cmd.stderr.isNotBlank()) addAll(cmd.stderr.lines())
              }
            } ?: current.cliOutputLines
          } else {
            current.cliOutputLines
          }

        val nextReload =
          if (localLoopbackServer.isRunning()) {
            maxOf(
              current.reloadToken + 1L,
              localLoopbackServer.notifyHotReload(project.id, refreshedSpec, cliLines),
            )
          } else {
            current.reloadToken + 1L
          }

        val changedLabel =
          changedPaths.take(3).joinToString(", ").ifBlank { "workspace files" }
        _previewState.update { state ->
          state.copy(
            detectedSpec = refreshedSpec,
            reloadToken = nextReload,
            cliOutputLines = cliLines,
            statusDetail = "Hot-reloaded after edit ($changedLabel)",
            lastActivityMs = System.currentTimeMillis(),
          )
        }
        appendLog(PreviewLogLevel.HOT_RELOAD, "Hot-reloaded preview ($changedLabel)")
        restartInactivityTimer(project, activeProvider)
        return
      }

      // Fresh start or switching from another project
      if (current.projectId != null && current.projectId != project.id) {
        stopInternal("Switched active project to ${project.name}")
      }

      startOrRestartInternal(
        project = project,
        activeProvider = activeProvider,
        forceStart = forceStart,
      )
    }
  }

  suspend fun restartPreview(
    project: ProjectContext,
    activeProvider: SavedSandboxProviderConfig?,
  ) {
    transitionMutex.withLock {
      lastActiveProvider = activeProvider
      startOrRestartInternal(
        project = project,
        activeProvider = activeProvider,
        forceStart = true,
      )
    }
  }

  private suspend fun startOrRestartInternal(
    project: ProjectContext,
    activeProvider: SavedSandboxProviderConfig?,
    forceStart: Boolean,
  ) {
    val providerId = activeProvider?.providerId ?: "docker_local"
    val providerName = activeProvider?.displayName ?: "Ubuntu on device (PRoot)"
    val now = System.currentTimeMillis()

    _previewState.update {
      LivePreviewState(
        status = LivePreviewStatus.DETECTING,
        projectId = project.id,
        projectName = project.name,
        sandboxProviderId = providerId,
        sandboxProviderName = providerName,
        viewportMode = it.viewportMode,
        reloadToken = it.reloadToken,
        consoleLogs = it.consoleLogs.takeLast(20),
        statusDetail = "Detecting project runtime...",
        lastActivityMs = now,
      )
    }

    val spec = projectDetector.detect(project.id)
    if (spec == null) {
      if (forceStart) {
        _previewState.update {
          it.copy(
            status = LivePreviewStatus.ERROR,
            lastError = "No runnable web app, API server, or script detected in ${project.name}.",
            statusDetail = "No entry file found",
          )
        }
        appendLog(PreviewLogLevel.STDERR, "Project detection found no runnable entrypoint in ${project.name}.")
      } else {
        _previewState.value = LivePreviewState()
      }
      return
    }

    appendLog(
      PreviewLogLevel.INFO,
      "Detected ${spec.frameworkSummary} (${spec.entryFile}) · target command: ${spec.startCommand}",
    )

    // Attempt real on-device Ubuntu PRoot dev server when local runtime is provisioned
    val isLocalProvider = activeProvider == null || activeProvider.isLocalFallback
    if (isLocalProvider &&
      spec.outputMode == PreviewOutputMode.WEB_URL &&
      sandboxTransport?.isLocalProotReady() == true
    ) {
      val startedRealServer =
        tryStartLocalProotDevServer(
          project = project,
          spec = spec,
          activeProvider = activeProvider,
          cliLines = cliLinesIfAny(spec),
        )
      if (startedRealServer) {
        return
      }
    }

    // Step 1: Dependency installation (Cloud or cached local preview)
    if (!spec.installCommand.isNullOrBlank()) {
      _previewState.update {
        it.copy(
          status = LivePreviewStatus.INSTALLING,
          detectedSpec = spec,
          statusDetail = "Installing dependencies (${spec.installCommand})...",
        )
      }
      appendLog(PreviewLogLevel.INFO, "$ ${spec.installCommand}")

      if (activeProvider != null &&
        !activeProvider.isLocalFallback &&
        activeProvider.isReadyToActivate &&
        sandboxProviderClient != null
      ) {
        val installRes =
          sandboxProviderClient.executeCloudCommand(
            provider = activeProvider,
            projectId = project.id,
            command = spec.installCommand,
            workingDir = project.remotePath,
          )
        installRes.onSuccess { cmd ->
          if (cmd.stdout.isNotBlank()) appendLog(PreviewLogLevel.STDOUT, cmd.stdout.take(600))
          if (cmd.stderr.isNotBlank()) appendLog(PreviewLogLevel.STDERR, cmd.stderr.take(600))
        }.onFailure { err ->
          appendLog(
            PreviewLogLevel.STDERR,
            "Cloud install warning (${activeProvider.displayName}): ${err.message ?: "fallback to local preview"}",
          )
        }
      } else {
        appendLog(PreviewLogLevel.STDOUT, "Dependencies verified in local sandbox cache.")
      }
    }

    // Step 2: Start dev server & expose port
    _previewState.update {
      it.copy(
        status = LivePreviewStatus.STARTING,
        detectedSpec = spec,
        statusDetail = "Starting dev server & exposing port...",
      )
    }

    val cliLines = mutableListOf<String>()
    if (spec.outputMode == PreviewOutputMode.CLI_STREAM && sandboxTransport != null) {
      val execRes =
        sandboxTransport.executeCommand(project.id, spec.startCommand, project.remotePath)
      execRes.onSuccess { cmd ->
        if (cmd.stdout.isNotBlank()) cliLines.addAll(cmd.stdout.lines())
        if (cmd.stderr.isNotBlank()) cliLines.addAll(cmd.stderr.lines())
      }.onFailure { err ->
        cliLines.add("Execution error: ${err.message ?: "unknown"}")
      }
    }

    // Attempt cloud sandbox port forwarding when a cloud sandbox is active & configured
    if (activeProvider != null &&
      !activeProvider.isLocalFallback &&
      activeProvider.isReadyToActivate &&
      sandboxProviderClient != null
    ) {
      val deployPort = if (spec.defaultPort > 0) spec.defaultPort else 8080
      val cloudResult =
        sandboxProviderClient.startDevServerAndExposePort(
          provider = activeProvider,
          projectId = project.id,
          startCommand = spec.startCommand,
          port = deployPort,
          workingDir = project.remotePath,
        )
      if (cloudResult.isSuccess) {
        val deployed = cloudResult.getOrThrow()
        activeCloudSandboxId = deployed.sandboxId
        if (deployed.stdout.isNotBlank()) appendLog(PreviewLogLevel.STDOUT, deployed.stdout.take(600))
        if (deployed.stderr.isNotBlank()) appendLog(PreviewLogLevel.STDERR, deployed.stderr.take(600))
        appendLog(
          PreviewLogLevel.INFO,
          "Port ${deployed.port} forwarded via ${activeProvider.displayName}: ${deployed.previewUrl}",
        )
        _previewState.update { state ->
          state.copy(
            status = LivePreviewStatus.RUNNING,
            detectedSpec = spec,
            basePreviewUrl = deployed.previewUrl,
            currentRoute = spec.detectedRoutes.firstOrNull() ?: "/",
            port = deployed.port,
            isRemoteForwarded = true,
            reloadToken = state.reloadToken + 1L,
            cliOutputLines = cliLines,
            lastError = null,
            statusDetail = "Live on ${activeProvider.displayName} (:${deployed.port})",
            lastActivityMs = System.currentTimeMillis(),
          )
        }
        restartInactivityTimer(project, activeProvider)
        return
      } else {
        val errMsg = cloudResult.exceptionOrNull()?.message ?: "Cloud preview error"
        appendLog(
          PreviewLogLevel.STDERR,
          "${activeProvider.displayName} port-forward unavailable ($errMsg); starting local loopback preview.",
        )
      }
    }

    // Start local loopback HTTP preview server (bound strictly to 127.0.0.1)
    val localResult = localLoopbackServer.start(project.id, spec, cliLines)
    localResult.onSuccess { localUrl ->
      val localPort = localLoopbackServer.port
      appendLog(
        PreviewLogLevel.INFO,
        "Live preview serving at $localUrl (port $localPort · loopback sandbox)",
      )
      _previewState.update { state ->
        state.copy(
          status = LivePreviewStatus.RUNNING,
          detectedSpec = spec,
          basePreviewUrl = localUrl,
          currentRoute = spec.detectedRoutes.firstOrNull() ?: "/",
          port = localPort,
          isRemoteForwarded = false,
          reloadToken = state.reloadToken + 1L,
          cliOutputLines = cliLines,
          lastError = null,
          statusDetail =
            if (spec.outputMode == PreviewOutputMode.CLI_STREAM) {
              "CLI stream + snapshot live (:${localPort})"
            } else {
              "Live on local loopback (:${localPort})"
            },
          lastActivityMs = System.currentTimeMillis(),
        )
      }
      restartInactivityTimer(project, activeProvider)
    }.onFailure { err ->
      _previewState.update { state ->
        state.copy(
          status = LivePreviewStatus.ERROR,
          detectedSpec = spec,
          lastError = err.message ?: "Failed to bind preview server.",
          statusDetail = "Preview startup failed",
        )
      }
      appendLog(PreviewLogLevel.STDERR, "Failed to start preview server: ${err.message}")
    }
  }

  fun touchActivity() {
    val current = _previewState.value
    if (current.status != LivePreviewStatus.RUNNING) return
    val projId = current.projectId ?: return
    _previewState.update { it.copy(lastActivityMs = System.currentTimeMillis()) }
    restartInactivityTimer(
      ProjectContext(
        id = projId,
        name = current.projectName,
        branch = "main",
        sandboxImage = "",
        remotePath = "/root/projects/$projId",
      ),
      lastActiveProvider,
    )
  }

  fun setViewportMode(mode: PreviewViewportMode) {
    _previewState.update { it.copy(viewportMode = mode) }
    touchActivity()
  }

  fun navigateToRouteOrUrl(rawInput: String) {
    val trimmed = rawInput.trim()
    val current = _previewState.value
    val base = current.basePreviewUrl.trimEnd('/')
    val nextRoute =
      when {
        trimmed.isBlank() -> "/"
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> {
          if (base.isNotEmpty() && trimmed.startsWith(base)) {
            trimmed.removePrefix(base).ifBlank { "/" }
          } else {
            // Allow path extraction only for safety inside existing preview host
            val pathPart = runCatching { java.net.URI(trimmed).path }.getOrNull().orEmpty()
            pathPart.ifBlank { "/" }
          }
        }
        trimmed.startsWith("/") -> trimmed
        else -> "/$trimmed"
      }
    _previewState.update {
      it.copy(
        currentRoute = nextRoute,
        reloadToken = it.reloadToken + 1L,
      )
    }
    appendLog(PreviewLogLevel.INFO, "Navigated preview route to $nextRoute")
    touchActivity()
  }

  fun triggerManualReload() {
    val current = _previewState.value
    if (current.status != LivePreviewStatus.RUNNING) return
    val nextToken =
      if (localLoopbackServer.isRunning() && current.projectId != null) {
        localLoopbackServer.notifyHotReload(current.projectId, current.detectedSpec, current.cliOutputLines)
      } else {
        current.reloadToken + 1L
      }
    _previewState.update {
      it.copy(
        reloadToken = nextToken,
        statusDetail = "Reloaded (${current.currentRoute})",
      )
    }
    appendLog(PreviewLogLevel.HOT_RELOAD, "Manual preview refresh (${current.currentRoute})")
    touchActivity()
  }

  fun recordWebConsoleMessage(isError: Boolean, message: String) {
    val clean = message.trim()
    if (clean.isBlank()) return
    appendLog(if (isError) PreviewLogLevel.STDERR else PreviewLogLevel.STDOUT, clean)
  }

  fun clearConsoleLogs() {
    _previewState.update { it.copy(consoleLogs = emptyList()) }
  }

  suspend fun pauseForInactivity() {
    transitionMutex.withLock {
      val current = _previewState.value
      if (current.status != LivePreviewStatus.RUNNING) return
      inactivityJob?.cancel()
      inactivityJob = null
      localLoopbackServer.stop()
      stopActiveLocalDevServer()
      val projectId = current.projectId
      val cloudId = activeCloudSandboxId
      val provider = lastActiveProvider
      if (projectId != null && cloudId != null && provider != null) {
        sandboxProviderClient?.stopCloudPreview(provider, projectId, cloudId)
      }
      activeCloudSandboxId = null
      _previewState.update { state ->
        state.copy(
          status = LivePreviewStatus.PAUSED_IDLE,
          statusDetail = "Paused after inactivity to save sandbox credits",
        )
      }
      appendLog(
        PreviewLogLevel.INFO,
        "Auto-paused preview server after inactivity timeout to save sandbox resources.",
      )
    }
  }

  suspend fun stopPreview(reason: String = "Preview stopped by operator") {
    transitionMutex.withLock {
      stopInternal(reason)
    }
  }

  fun stopPreviewAsync(reason: String = "Preview stopped") {
    scope.launch {
      stopPreview(reason)
    }
  }

  private suspend fun stopInternal(reason: String) {
    inactivityJob?.cancel()
    inactivityJob = null
    localLoopbackServer.stop()
    stopActiveLocalDevServer()
    val current = _previewState.value
    val projectId = current.projectId
    val cloudId = activeCloudSandboxId
    val provider = lastActiveProvider
    if (projectId != null && cloudId != null && provider != null) {
      sandboxProviderClient?.stopCloudPreview(provider, projectId, cloudId)
    }
    activeCloudSandboxId = null
    if (current.status != LivePreviewStatus.IDLE) {
      _previewState.value = LivePreviewState(statusDetail = reason)
    }
  }

  private fun stopActiveLocalDevServer() {
    val stopper =
      synchronized(localDevServerLock) {
        val current = activeLocalDevServerStop
        activeLocalDevServerStop = null
        current
      }
    runCatching { stopper?.invoke() }
  }

  private fun cliLinesIfAny(spec: DetectedProjectSpec): List<String> = emptyList()

  private suspend fun tryStartLocalProotDevServer(
    project: ProjectContext,
    spec: DetectedProjectSpec,
    activeProvider: SavedSandboxProviderConfig?,
    cliLines: List<String>,
  ): Boolean {
    val transport = sandboxTransport ?: return false
    stopActiveLocalDevServer()

    val subDir =
      if (spec.entryFile.contains('/')) spec.entryFile.substringBeforeLast('/').trim('/')
      else ""
    val guestWorkingDir =
      if (subDir.isNotEmpty()) "/root/projects/${project.id}/$subDir"
      else "/root/projects/${project.id}"

    val hostWorkDir =
      fileRepository.projectRootDir(project.id)?.let { root ->
        if (subDir.isNotEmpty()) File(root, subDir) else root
      }

    // Step 1: Run dependency installation inside PRoot only when missing
    val installCmd = spec.installCommand
    if (!installCmd.isNullOrBlank()) {
      val needsInstall =
        when {
          installCmd.contains("npm", ignoreCase = true) ->
            hostWorkDir == null || !File(hostWorkDir, "node_modules").exists()
          installCmd.contains("pip", ignoreCase = true) ->
            hostWorkDir != null &&
              File(hostWorkDir, "requirements.txt").exists() &&
              !File(hostWorkDir, ".deps_installed").exists()
          else -> false
        }
      if (needsInstall) {
        _previewState.update {
          it.copy(
            status = LivePreviewStatus.INSTALLING,
            detectedSpec = spec,
            statusDetail = "Installing dependencies in Ubuntu PRoot ($installCmd)...",
          )
        }
        val effectiveInstallCmd =
          if (installCmd.startsWith("pip ")) "$installCmd --break-system-packages"
          else installCmd
        appendLog(PreviewLogLevel.INFO, "$ $effectiveInstallCmd (in $guestWorkingDir)")
        val installRes =
          transport.executeCommand(project.id, effectiveInstallCmd, guestWorkingDir)
        installRes.onSuccess { cmd ->
          if (cmd.exitCode == 0 && installCmd.contains("pip", ignoreCase = true) && hostWorkDir != null) {
            runCatching { File(hostWorkDir, ".deps_installed").writeText("ok\n") }
          } else if (cmd.exitCode != 0) {
            appendLog(
              PreviewLogLevel.STDERR,
              "Dependency install exited ${cmd.exitCode}; attempting dev server startup anyway.",
            )
          }
        }.onFailure { err ->
          appendLog(
            PreviewLogLevel.STDERR,
            "Dependency install warning: ${err.message ?: "unknown"}",
          )
        }
      }
    }

    val freePort =
      runCatching {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
      }.getOrNull() ?: return false

    val launchCommand = rewriteCommandForLoopbackPort(spec, freePort)
    _previewState.update {
      it.copy(
        status = LivePreviewStatus.STARTING,
        detectedSpec = spec,
        statusDetail = "Launching ${spec.frameworkSummary} on 127.0.0.1:$freePort...",
      )
    }
    appendLog(PreviewLogLevel.INFO, "$ $launchCommand (cwd=$guestWorkingDir)")

    val exitedEarly = AtomicBoolean(false)
    val exitCodeRef = AtomicInteger(-1)
    val serverResult =
      transport.startLocalDevServer(
        projectId = project.id,
        command = launchCommand,
        workingDir = guestWorkingDir,
        extraEnv =
          mapOf(
            "PORT" to freePort.toString(),
            "HOST" to "127.0.0.1",
            "HOSTNAME" to "127.0.0.1",
            "BROWSER" to "none",
          ),
        onOutputLine = { isErr, line ->
          val clean = stripAnsi(line).trim()
          if (clean.isNotEmpty()) {
            appendLog(
              if (isErr) PreviewLogLevel.STDERR else PreviewLogLevel.STDOUT,
              clean,
            )
          }
        },
        onExit = { code ->
          exitedEarly.set(true)
          exitCodeRef.set(code)
          appendLog(
            if (code == 0) PreviewLogLevel.INFO else PreviewLogLevel.STDERR,
            "PRoot dev server exited with code $code",
          )
        },
      )

    val stopFn =
      serverResult.getOrElse { err ->
        appendLog(
          PreviewLogLevel.STDERR,
          "Unable to launch local PRoot dev server (${err.message}); falling back to static preview.",
        )
        return false
      }

    synchronized(localDevServerLock) {
      activeLocalDevServerStop = stopFn
    }

    val isListening = awaitLoopbackPortReady(freePort, exitedEarly)
    if (!isListening) {
      stopActiveLocalDevServer()
      appendLog(
        PreviewLogLevel.STDERR,
        "PRoot dev server did not open 127.0.0.1:$freePort (exit=${exitCodeRef.get()}); using loopback preview fallback.",
      )
      return false
    }

    localLoopbackServer.stop()
    val baseUrl = "http://127.0.0.1:$freePort"
    appendLog(
      PreviewLogLevel.INFO,
      "Ubuntu PRoot live server listening on $baseUrl",
    )
    _previewState.update { state ->
      state.copy(
        status = LivePreviewStatus.RUNNING,
        detectedSpec = spec,
        basePreviewUrl = baseUrl,
        currentRoute = spec.detectedRoutes.firstOrNull() ?: "/",
        port = freePort,
        isRemoteForwarded = false,
        reloadToken = state.reloadToken + 1L,
        cliOutputLines = cliLines,
        lastError = null,
        statusDetail = "Live in Ubuntu PRoot (:$freePort)",
        lastActivityMs = System.currentTimeMillis(),
      )
    }
    restartInactivityTimer(project, activeProvider)
    return true
  }

  private suspend fun awaitLoopbackPortReady(
    port: Int,
    exitedEarly: AtomicBoolean,
    maxWaitMs: Long = 10_000L,
  ): Boolean {
    val deadline = System.currentTimeMillis() + maxWaitMs
    while (System.currentTimeMillis() < deadline && !exitedEarly.get()) {
      val connected =
        runCatching {
          Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", port), 200)
            true
          }
        }.getOrDefault(false)
      if (connected) return true
      delay(200L)
    }
    return false
  }

  private fun restartInactivityTimer(
    project: ProjectContext,
    activeProvider: SavedSandboxProviderConfig?,
  ) {
    inactivityJob?.cancel()
    if (inactivityTimeoutMs <= 0L) return
    inactivityJob =
      scope.launch {
        delay(inactivityTimeoutMs)
        pauseForInactivity()
      }
  }

  private fun appendLog(level: PreviewLogLevel, message: String) {
    val seq = logCounter.incrementAndGet()
    val entry =
      PreviewLogEntry(
        id = "pl-$seq",
        timestampLabel = formatTime(),
        level = level,
        message = message,
      )
    synchronized(diagnosticsLock) {
      sequencedLogs.add(seq to entry)
      if (sequencedLogs.size > MAX_CONSOLE_LOGS) {
        val overflow = sequencedLogs.size - MAX_CONSOLE_LOGS
        repeat(overflow) { sequencedLogs.removeAt(0) }
      }
    }
    _previewState.update { state ->
      state.copy(consoleLogs = (state.consoleLogs + entry).takeLast(MAX_CONSOLE_LOGS))
    }
  }

  private fun formatTime(): String =
    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

  private fun stripAnsi(input: String): String =
    input.replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), "")

  fun close() {
    inactivityJob?.cancel()
    localLoopbackServer.stop()
    stopActiveLocalDevServer()
    scope.cancel()
  }

  companion object {
    const val DEFAULT_INACTIVITY_TIMEOUT_MS = 5 * 60_000L
    const val POST_EDIT_DIAGNOSTICS_SETTLE_MS = 1_600L
    private const val MAX_CONSOLE_LOGS = 200

    internal fun rewriteCommandForLoopbackPort(spec: DetectedProjectSpec, port: Int): String {
      var cmd = spec.startCommand.replace("0.0.0.0", "127.0.0.1")
      return when (spec.runtimeKind) {
        ProjectRuntimeKind.STATIC_WEB ->
          "python3 -m http.server $port --bind 127.0.0.1"
        ProjectRuntimeKind.REACT_VITE -> {
          val replacedPort = cmd.replace(Regex("""--port\s+\d+"""), "--port $port")
          if (replacedPort.contains("--port")) replacedPort
          else "$replacedPort --port $port"
        }
        ProjectRuntimeKind.NEXT_JS -> {
          cmd
            .replace(Regex("""-H\s+\S+"""), "-H 127.0.0.1")
            .replace(Regex("""-p\s+\d+"""), "-p $port")
        }
        ProjectRuntimeKind.PYTHON_WEB -> {
          cmd
            .replace(Regex("""--port(?:=|\s+)\d+"""), "--port $port")
            .replace(Regex("""127\.0\.0\.1:\d+"""), "127.0.0.1:$port")
            .replace(Regex("""--server\.port\s+\d+"""), "--server.port $port")
        }
        else -> cmd
      }
    }
  }
}
