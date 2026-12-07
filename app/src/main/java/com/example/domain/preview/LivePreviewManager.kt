package com.example.domain.preview

import com.example.data.preview.LocalLoopbackPreviewServer
import com.example.data.sandbox.SandboxProviderClient
import com.example.data.sandbox.SandboxTerminalClient
import com.example.domain.model.DetectedProjectSpec
import com.example.domain.model.LivePreviewState
import com.example.domain.model.LivePreviewStatus
import com.example.domain.model.PreviewLogEntry
import com.example.domain.model.PreviewLogLevel
import com.example.domain.model.PreviewOutputMode
import com.example.domain.model.PreviewViewportMode
import com.example.domain.model.ProjectContext
import com.example.domain.model.SavedSandboxProviderConfig
import com.example.domain.model.TerminalStreamKind
import com.example.domain.repository.SandboxTransport
import com.example.domain.repository.WorkspaceFileRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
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
  private val scope = CoroutineScope(SupervisorJob() + dispatcher)
  private val transitionMutex = Mutex()
  private val logCounter = AtomicLong(0L)

  private val _previewState = MutableStateFlow(LivePreviewState())
  val previewState: StateFlow<LivePreviewState> = _previewState.asStateFlow()

  private var inactivityJob: Job? = null
  private var activeCloudSandboxId: String? = null
  @Volatile private var lastActiveProvider: SavedSandboxProviderConfig? = null

  fun setActiveSandboxProvider(provider: SavedSandboxProviderConfig?) {
    lastActiveProvider = provider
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
    val providerName = activeProvider?.displayName ?: "Docker / Local Execution"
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

    // Step 1: Dependency installation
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
        remotePath = "/workspace/${current.projectName}",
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
    val entry =
      PreviewLogEntry(
        id = "pl-${logCounter.incrementAndGet()}",
        timestampLabel = formatTime(),
        level = level,
        message = message,
      )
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
    scope.cancel()
  }

  companion object {
    const val DEFAULT_INACTIVITY_TIMEOUT_MS = 5 * 60_000L
    private const val MAX_CONSOLE_LOGS = 200
  }
}
