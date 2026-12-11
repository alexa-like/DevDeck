package com.shellpilot.app.data.cli

import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.CliAuthSessionState
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliErrorKind
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderRuntimeState
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.LlmStreamEvent
import com.shellpilot.app.ui.terminal.VtTerminalEmulator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

class CliProviderRegistry(
  private val executor: CliProcessExecutor,
  private val keyVault: KeyVaultRepository,
  private val adapters: Map<String, CliModelAdapter> = CliAdapterCatalog.createDefaultAdapters(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val onPersistConfigs: (suspend (String) -> Unit)? = null,
) {

  private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
  private val syncMutex = Mutex()
  private val providerMutexes = ConcurrentHashMap<String, Mutex>()

  private val _runtimeStates =
    MutableStateFlow(
      adapters.entries.associate { (cliId, adapter) ->
        cliId to CliProviderRuntimeState(definition = adapter.definition)
      }
    )
  val runtimeStates: StateFlow<Map<String, CliProviderRuntimeState>> = _runtimeStates.asStateFlow()

  private val _authSession = MutableStateFlow<CliAuthSessionState?>(null)
  val authSession: StateFlow<CliAuthSessionState?> = _authSession.asStateFlow()

  private var activeAuthHandle: CliInteractiveHandle? = null
  private val authTranscript = StringBuilder()
  private var authVtEmulator: VtTerminalEmulator? = null

  private fun mutexFor(cliId: String): Mutex =
    providerMutexes.getOrPut(cliId) { Mutex() }

  fun loadSerializedConfigs(rawJson: String) {
    if (rawJson.isBlank()) return
    val loaded = parseConfigsJson(rawJson)
    if (loaded.isEmpty()) return
    _runtimeStates.update { current ->
      current.mapValues { (cliId, state) ->
        val cfg = loaded[cliId]
        if (cfg != null) state.copy(config = cfg) else state
      }
    }
    scope.launch { pushSyncedProvidersToVault() }
  }

  fun findAdapterByProviderId(providerId: String): CliModelAdapter? =
    adapters.values.firstOrNull { it.definition.providerId == providerId }

  fun findStateByProviderId(providerId: String): CliProviderRuntimeState? =
    _runtimeStates.value.values.firstOrNull { it.definition.providerId == providerId }

  suspend fun refreshAll(): Map<String, CliProviderRuntimeState> {
    for (cliId in adapters.keys) {
      refreshProvider(cliId)
    }
    return _runtimeStates.value
  }

  suspend fun refreshProvider(cliId: String): CliProviderRuntimeState? {
    if (!adapters.containsKey(cliId)) return null
    return mutexFor(cliId).withLock {
      refreshProviderUnlocked(cliId)
    }
  }

  private suspend fun refreshProviderUnlocked(cliId: String): CliProviderRuntimeState? {
    val adapter = adapters[cliId] ?: return null
    val currentConfig = _runtimeStates.value[cliId]?.config ?: CliProviderConfig(cliId = cliId)
    updateState(cliId) { it.copy(isChecking = true, lastError = null, lastErrorKind = CliErrorKind.NONE) }
    pushSyncedProvidersToVault()

    val binaryProbe = adapter.detectBinaryAndVersion(executor, currentConfig)
    if (binaryProbe.installStatus != CliInstallStatus.INSTALLED || binaryProbe.resolvedBinaryPath.isNullOrBlank()) {
      updateState(cliId) { state ->
        state.copy(
          installStatus = binaryProbe.installStatus,
          authStatus =
            if (binaryProbe.installStatus == CliInstallStatus.PROOT_NOT_READY ||
              binaryProbe.installStatus == CliInstallStatus.MISSING
            ) {
              CliAuthStatus.UNKNOWN
            } else {
              state.authStatus
            },
          resolvedBinaryPath = binaryProbe.resolvedBinaryPath,
          version = binaryProbe.version,
          authAccounts = emptyList(),
          authDetail = null,
          isChecking = false,
          lastError = binaryProbe.errorMessage,
          lastErrorKind = binaryProbe.errorKind,
          lastCheckedAtMs = System.currentTimeMillis(),
        )
      }
      pushSyncedProvidersToVault()
      return _runtimeStates.value[cliId]
    }

    val binaryPath = binaryProbe.resolvedBinaryPath
    val authResult = adapter.checkAuthStatus(executor, binaryPath, currentConfig)
    val modelsResult =
      if (authResult.authStatus == CliAuthStatus.SIGNED_IN) {
        adapter.listModels(executor, binaryPath, currentConfig, refresh = false)
      } else {
        Result.success(emptyList())
      }

    val discovered =
      modelsResult.getOrElse {
        _runtimeStates.value[cliId]?.discoveredModels.orEmpty()
      }
    val errKind =
      when {
        authResult.errorKind != CliErrorKind.NONE -> authResult.errorKind
        authResult.authStatus == CliAuthStatus.SIGNED_OUT -> CliErrorKind.NOT_AUTHENTICATED
        binaryProbe.errorKind != CliErrorKind.NONE -> binaryProbe.errorKind
        else -> CliErrorKind.NONE
      }
    val errMsg =
      authResult.errorMessage
        ?: if (authResult.authStatus == CliAuthStatus.SIGNED_OUT) {
          "Signed out. Sign in with ${adapter.definition.displayName} to enable its models."
        } else {
          modelsResult.exceptionOrNull()?.message ?: binaryProbe.errorMessage
        }

    var configChanged = false
    updateState(cliId) { state ->
      val resolvedDefaultModel =
        state.config.defaultModel.takeIf { it.isNotBlank() }
          ?: discovered.firstOrNull()?.id.orEmpty()
      val nextConfig =
        if (resolvedDefaultModel != state.config.defaultModel && state.config.defaultModel.isBlank()) {
          configChanged = true
          state.config.copy(defaultModel = resolvedDefaultModel)
        } else {
          state.config
        }
      state.copy(
        config = nextConfig,
        installStatus = binaryProbe.installStatus,
        authStatus = authResult.authStatus,
        resolvedBinaryPath = binaryPath,
        version = binaryProbe.version,
        authAccounts = authResult.accounts,
        authDetail = authResult.authDetail,
        discoveredModels = discovered,
        isChecking = false,
        lastError = errMsg,
        lastErrorKind = errKind,
        lastCheckedAtMs = System.currentTimeMillis(),
      )
    }
    if (configChanged) {
      persistConfigs()
    }
    pushSyncedProvidersToVault()
    return _runtimeStates.value[cliId]
  }

  suspend fun installProvider(cliId: String): Result<Unit> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    val pkgName = adapter.definition.npmPackageName.trim()
    if (pkgName.isEmpty()) {
      return Result.failure(
        IllegalStateException("In-app installation is unavailable for ${adapter.definition.displayName}.")
      )
    }

    return mutexFor(cliId).withLock {
      val envStatus = executor.checkEnvironment()
      if (!envStatus.isReady) {
        val msg = envStatus.reason ?: "Ubuntu PRoot runtime is not ready."
        updateState(cliId) {
          it.copy(
            installStatus = CliInstallStatus.PROOT_NOT_READY,
            lastError = msg,
            lastErrorKind = CliErrorKind.PROOT_NOT_READY,
          )
        }
        pushSyncedProvidersToVault()
        return@withLock Result.failure(CliInvocationException(CliErrorKind.PROOT_NOT_READY, msg))
      }

      updateState(cliId) {
        it.copy(
          isInstalling = true,
          installLogLines = listOf("Checking npm inside PRoot..."),
          lastError = null,
          lastErrorKind = CliErrorKind.NONE,
        )
      }

      try {
        val npmCheck =
          executor.runBuffered(
            CliExecutionSpec(
              command =
                "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/usr/local/bin:\$PATH\"; command -v npm 2>/dev/null || true",
              timeoutMs = 15_000L,
            )
          )
        if (npmCheck.stdout.trim().isEmpty()) {
          val msg =
            "npm is not installed inside Ubuntu PRoot. Install Developer Packages (Node.js/npm) in Runtime Setup first."
          updateState(cliId) {
            it.copy(
              isInstalling = false,
              lastError = msg,
              lastErrorKind = CliErrorKind.MISSING_BINARY,
            )
          }
          return@withLock Result.failure(CliInvocationException(CliErrorKind.MISSING_BINARY, msg))
        }

        val installCmd =
          "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/usr/local/bin:\$PATH\"; " +
            "mkdir -p \"\$HOME/.npm-global\" && " +
            "npm install -g ${CliCommandSafety.shellQuote(pkgName)}"
        updateState(cliId) {
          it.copy(installLogLines = listOf("Running: ${adapter.definition.installHint}"))
        }

        val tailLogs = ArrayDeque<String>()
        val exitCode =
          executor.runStreaming(
            CliExecutionSpec(
              command = installCmd,
              workingDir = "/root",
              timeoutMs = 240_000L,
            )
          ) { _, rawLine ->
            val clean = CliCommandSafety.stripAnsi(rawLine).trimEnd()
            if (clean.isNotBlank()) {
              synchronized(tailLogs) {
                tailLogs.addLast(clean)
                while (tailLogs.size > 20) tailLogs.removeFirst()
              }
              val snapshot = synchronized(tailLogs) { tailLogs.toList() }
              updateState(cliId) { it.copy(installLogLines = snapshot) }
            }
          }

        if (exitCode != 0) {
          val errDetail =
            synchronized(tailLogs) { tailLogs.lastOrNull() }
              ?: "npm install exited with status $exitCode."
          updateState(cliId) {
            it.copy(
              isInstalling = false,
              lastError = errDetail,
              lastErrorKind = CliErrorKind.PROCESS_FAILED,
            )
          }
          return@withLock Result.failure(
            CliInvocationException(
              kind = CliErrorKind.PROCESS_FAILED,
              message = errDetail,
              exitCode = exitCode,
            )
          )
        }

        updateState(cliId) { it.copy(isInstalling = false) }
        val refreshed = refreshProviderUnlocked(cliId)
        if (refreshed?.installStatus == CliInstallStatus.INSTALLED) {
          Result.success(Unit)
        } else {
          Result.failure(
            CliInvocationException(
              kind = refreshed?.lastErrorKind ?: CliErrorKind.MISSING_BINARY,
              message =
                refreshed?.lastError
                  ?: "Installed $pkgName, but '${adapter.definition.binaryName}' was not found in PRoot PATH.",
            )
          )
        }
      } catch (ce: CancellationException) {
        updateState(cliId) { it.copy(isInstalling = false) }
        throw ce
      } catch (t: Throwable) {
        val kind = (t as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED
        val msg = t.message ?: "Failed to install ${adapter.definition.displayName}."
        updateState(cliId) {
          it.copy(
            isInstalling = false,
            lastError = msg,
            lastErrorKind = kind,
          )
        }
        Result.failure(t)
      }
    }
  }

  suspend fun refreshModels(cliId: String): Result<List<ProviderModelInfo>> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    return mutexFor(cliId).withLock {
      val state = _runtimeStates.value[cliId] ?: refreshProviderUnlocked(cliId)
      val binaryPath =
        state?.resolvedBinaryPath
          ?: return@withLock Result.failure(
            CliInvocationException(
              kind = CliErrorKind.MISSING_BINARY,
              message = "${adapter.definition.displayName} is not installed in PRoot.",
            )
          )
      if (state.authStatus != CliAuthStatus.SIGNED_IN) {
        return@withLock Result.failure(
          CliInvocationException(
            kind = CliErrorKind.NOT_AUTHENTICATED,
            message = "Sign in to ${adapter.definition.displayName} before listing models.",
          )
        )
      }
      updateState(cliId) { it.copy(isChecking = true, lastError = null) }
      val result = adapter.listModels(executor, binaryPath, state.config, refresh = true)
      var configChanged = false
      result.onSuccess { models ->
        updateState(cliId) { current ->
          val nextConfig =
            if (current.config.defaultModel.isBlank() && models.isNotEmpty()) {
              configChanged = true
              current.config.copy(defaultModel = models.first().id)
            } else {
              current.config
            }
          current.copy(
            config = nextConfig,
            discoveredModels = models,
            isChecking = false,
            lastError = null,
            lastErrorKind = CliErrorKind.NONE,
          )
        }
        if (configChanged) {
          persistConfigs()
        }
        pushSyncedProvidersToVault()
      }.onFailure { err ->
        updateState(cliId) { current ->
          current.copy(
            isChecking = false,
            lastError = err.message ?: "Failed to refresh models.",
            lastErrorKind = (err as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED,
          )
        }
      }
      result
    }
  }

  suspend fun updateConfig(config: CliProviderConfig): Result<CliProviderConfig> =
    mutexFor(config.cliId).withLock {
      runCatching {
        CliCommandSafety.sanitizeBinaryPath(config.binaryPathOverride)
        CliCommandSafety.parseExtraArgsSafely(config.extraArgs)
        val sanitized =
          config.copy(
            defaultModel = config.defaultModel.trim(),
            binaryPathOverride = config.binaryPathOverride.trim(),
            extraArgs = config.extraArgs.trim(),
            timeoutSeconds = config.sanitizedTimeoutSeconds,
          )
        updateState(sanitized.cliId) { it.copy(config = sanitized, lastError = null) }
        persistConfigs()
        refreshProviderUnlocked(sanitized.cliId)
        sanitized
      }
    }

  suspend fun startInteractiveLogin(cliId: String): Result<Unit> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    val probeState =
      mutexFor(cliId).withLock {
        val current = _runtimeStates.value[cliId]
        if (current?.resolvedBinaryPath == null) refreshProviderUnlocked(cliId) else current
      }
    val binaryPath =
      probeState?.resolvedBinaryPath
        ?: return Result.failure(
          CliInvocationException(
            kind =
              if (probeState?.installStatus == CliInstallStatus.PROOT_NOT_READY) {
                CliErrorKind.PROOT_NOT_READY
              } else {
                CliErrorKind.MISSING_BINARY
              },
            message = probeState?.lastError ?: "${adapter.definition.displayName} binary not found.",
          )
        )

    cancelLogin()
    synchronized(authTranscript) {
      authTranscript.setLength(0)
      authVtEmulator = VtTerminalEmulator(initialCols = 76, initialRows = 22, maxScrollback = 80)
    }
    val (cmd, env) = adapter.buildInteractiveLoginSpec(binaryPath, probeState.config)
    val cmdBanner = "Running: ${cmd.substringAfterLast('/')}"
    updateState(cliId) { it.copy(isLoggingIn = true, lastError = null) }
    _authSession.value =
      CliAuthSessionState(
        cliId = cliId,
        displayName = adapter.definition.displayName,
        isActive = true,
        outputLines = listOf(cmdBanner),
        statusMessage = "Waiting for CLI sign-in prompt...",
      )

    val handleResult =
      executor.startInteractive(
        command = cmd,
        workingDir = "/root",
        extraEnv = env,
        onOutputChunk = { chunk -> handleAuthChunk(cliId, chunk) },
        onExit = { exitCode ->
          scope.launch {
            activeAuthHandle = null
            updateState(cliId) { it.copy(isLoggingIn = false) }
            val refreshed = refreshProvider(cliId)
            val signedIn = refreshed?.authStatus == CliAuthStatus.SIGNED_IN
            _authSession.update { current ->
              current?.takeIf { it.cliId == cliId }?.copy(
                isActive = false,
                statusMessage =
                  when {
                    signedIn -> "Signed in (${refreshed.authDetail ?: "ready"})."
                    exitCode == 0 -> "Sign-in finished; verify credential status below."
                    else -> "Sign-in exited with code $exitCode."
                  },
              )
            }
          }
        },
      )
    return handleResult.map { handle ->
      activeAuthHandle = handle
    }.onFailure { err ->
      updateState(cliId) {
        it.copy(
          isLoggingIn = false,
          lastError = err.message ?: "Failed to start CLI sign-in.",
          lastErrorKind = (err as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED,
        )
      }
      _authSession.value = null
    }
  }

  fun sendLoginInput(text: String) {
    val handle = activeAuthHandle ?: return
    val normalized =
      if (text.endsWith("\n") || text.endsWith("\r")) text else "$text\n"
    handle.writeInput(normalized)
  }

  fun sendRawLoginInput(raw: String) {
    val handle = activeAuthHandle ?: return
    handle.writeInput(raw)
  }

  fun sendLoginInterrupt() {
    activeAuthHandle?.sendInterrupt()
  }

  fun cancelLogin() {
    val activeCliId = _authSession.value?.cliId
    activeAuthHandle?.let { handle ->
      runCatching { handle.sendInterrupt() }
      runCatching { handle.close() }
    }
    activeAuthHandle = null
    synchronized(authTranscript) {
      authVtEmulator = null
      authTranscript.setLength(0)
    }
    if (activeCliId != null) {
      updateState(activeCliId) { it.copy(isLoggingIn = false) }
    }
    _authSession.value = null
  }

  fun dismissAuthSessionModal() {
    if (_authSession.value?.isActive == true) {
      cancelLogin()
    } else {
      synchronized(authTranscript) {
        authVtEmulator = null
        authTranscript.setLength(0)
      }
      _authSession.value = null
    }
  }

  suspend fun logout(cliId: String): Result<Unit> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    return mutexFor(cliId).withLock {
      val state = _runtimeStates.value[cliId]
      val binaryPath =
        state?.resolvedBinaryPath
          ?: return@withLock Result.failure(
            CliInvocationException(
              kind = CliErrorKind.MISSING_BINARY,
              message = "${adapter.definition.displayName} is not installed.",
            )
          )
      val res = adapter.logout(executor, binaryPath, state.authAccounts)
      refreshProviderUnlocked(cliId)
      res
    }
  }

  suspend fun testPrompt(
    cliId: String,
    modelOverride: String? = null,
    workingDir: String = "/root",
  ): Result<String> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    return mutexFor(cliId).withLock {
      val state = _runtimeStates.value[cliId] ?: refreshProviderUnlocked(cliId)
      val binaryPath =
        state?.resolvedBinaryPath
          ?: return@withLock Result.failure(
            CliInvocationException(
              kind =
                if (state?.installStatus == CliInstallStatus.PROOT_NOT_READY) {
                  CliErrorKind.PROOT_NOT_READY
                } else {
                  CliErrorKind.MISSING_BINARY
                },
              message = state?.lastError ?: "${adapter.definition.displayName} is not installed.",
            )
          )
      if (state.authStatus != CliAuthStatus.SIGNED_IN) {
        return@withLock Result.failure(
          CliInvocationException(
            kind = CliErrorKind.NOT_AUTHENTICATED,
            message = "Sign in to ${adapter.definition.displayName} before testing prompts.",
          )
        )
      }

      val chosenModel =
        modelOverride?.trim()?.takeIf { it.isNotEmpty() }
          ?: state.config.defaultModel.trim().takeIf { it.isNotEmpty() }
          ?: state.discoveredModels.firstOrNull()?.id

      updateState(cliId) {
        it.copy(isTestingPrompt = true, lastTestSummary = null, lastTestSuccess = null, lastError = null)
      }

      val startNs = System.nanoTime()
      val res =
        adapter.runStreamingTurn(
          executor = executor,
          binaryPath = binaryPath,
          config = state.config,
          modelId = chosenModel,
          prompt = "Reply with only: OK",
          workingDir = workingDir,
          effort = AgentEffort.LOW,
          thinkingEnabled = false,
        ) {}

      val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
      res.map { turn ->
        val preview = turn.text.replace('\n', ' ').trim().take(28).ifBlank { "OK" }
        val summary = "Verified (${elapsedMs}ms) · \"$preview\""
        updateState(cliId) { current ->
          current.copy(
            isTestingPrompt = false,
            lastTestSummary = summary,
            lastTestSuccess = true,
            lastError = null,
            lastErrorKind = CliErrorKind.NONE,
          )
        }
        if (!chosenModel.isNullOrBlank()) {
          keyVault.updateModelProbeResult(
            providerId = adapter.definition.providerId,
            modelId = chosenModel,
            status = ModelTestStatus.PASSED,
            message = summary,
            latencyMs = elapsedMs,
            testedAtMs = System.currentTimeMillis(),
          )
        }
        summary
      }.onFailure { err ->
        val kind = (err as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED
        updateState(cliId) { current ->
          current.copy(
            isTestingPrompt = false,
            lastTestSummary = err.message ?: "Prompt test failed",
            lastTestSuccess = false,
            lastError = err.message ?: "Prompt test failed",
            lastErrorKind = kind,
          )
        }
        if (!chosenModel.isNullOrBlank()) {
          keyVault.updateModelProbeResult(
            providerId = adapter.definition.providerId,
            modelId = chosenModel,
            status = ModelTestStatus.FAILED,
            message = err.message ?: "Prompt test failed",
            latencyMs = null,
            testedAtMs = System.currentTimeMillis(),
          )
        }
      }
    }
  }

  suspend fun runStreamingTurnForProvider(
    providerId: String,
    modelId: String?,
    prompt: String,
    workingDir: String,
    projectId: String?,
    effort: AgentEffort,
    thinkingEnabled: Boolean,
    onEvent: suspend (LlmStreamEvent) -> Unit,
  ): CliPromptTurnResult {
    val adapter =
      findAdapterByProviderId(providerId)
        ?: throw CliInvocationException(
          kind = CliErrorKind.MISSING_BINARY,
          message = "No CLI adapter registered for '$providerId'.",
        )
    var state = _runtimeStates.value[adapter.definition.cliId]
    if (
      state == null ||
        state.installStatus == CliInstallStatus.UNKNOWN ||
        state.authStatus == CliAuthStatus.UNKNOWN ||
        (state.installStatus == CliInstallStatus.PROOT_NOT_READY && executor.checkEnvironment().isReady)
    ) {
      state = refreshProvider(adapter.definition.cliId)
    }
    if (state == null || !state.isReady) {
      val reason =
        when {
          state == null -> "${adapter.definition.displayName} has not been checked yet."
          state.installStatus == CliInstallStatus.PROOT_NOT_READY ->
            state.lastError ?: "Ubuntu PRoot runtime is not ready."
          state.installStatus != CliInstallStatus.INSTALLED || state.resolvedBinaryPath.isNullOrBlank() ->
            state.lastError ?: "${adapter.definition.displayName} is not installed."
          state.authStatus != CliAuthStatus.SIGNED_IN ->
            "${adapter.definition.displayName} is signed out."
          else -> "${adapter.definition.displayName} is not ready."
        }
      throw CliInvocationException(
        kind =
          when {
            state?.installStatus == CliInstallStatus.PROOT_NOT_READY -> CliErrorKind.PROOT_NOT_READY
            state?.installStatus != CliInstallStatus.INSTALLED -> CliErrorKind.MISSING_BINARY
            else -> CliErrorKind.NOT_AUTHENTICATED
          },
        message = reason,
      )
    }

    val result =
      try {
        adapter.runStreamingTurn(
          executor = executor,
          binaryPath = state.resolvedBinaryPath!!,
          config = state.config,
          modelId = modelId,
          prompt = prompt,
          workingDir = workingDir,
          projectId = projectId,
          effort = effort,
          thinkingEnabled = thinkingEnabled,
          onEvent = onEvent,
        )
      } catch (ce: CancellationException) {
        executor.cancelAllActive()
        throw ce
      }

    return result.getOrElse { err ->
      val cliErr =
        err as? CliInvocationException
          ?: CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = err.message ?: "${adapter.definition.displayName} execution failed.",
            cause = err,
          )
      if (cliErr.kind == CliErrorKind.NOT_AUTHENTICATED) {
        updateState(adapter.definition.cliId) {
          it.copy(
            authStatus = CliAuthStatus.SIGNED_OUT,
            lastError = cliErr.message,
            lastErrorKind = CliErrorKind.NOT_AUTHENTICATED,
          )
        }
        pushSyncedProvidersToVault()
      } else {
        updateState(adapter.definition.cliId) {
          it.copy(lastError = cliErr.message, lastErrorKind = cliErr.kind)
        }
      }
      throw cliErr
    }
  }

  fun cancelActiveExecutions() {
    executor.cancelAllActive()
  }

  private fun handleAuthChunk(cliId: String, rawChunk: String) {
    if (rawChunk.isEmpty()) return
    val clean = CliCommandSafety.stripAnsi(rawChunk)
    synchronized(authTranscript) {
      val vt =
        authVtEmulator
          ?: VtTerminalEmulator(initialCols = 76, initialRows = 22, maxScrollback = 80).also {
            authVtEmulator = it
          }
      vt.feed(rawChunk)

      if (clean.isNotEmpty()) {
        authTranscript.append(clean)
        if (authTranscript.length > 16_000) {
          authTranscript.delete(0, authTranscript.length - 12_000)
        }
      }

      val renderedLines =
        vt.toPlainLines()
          .map { it.trimEnd() }
          .filter { it.isNotBlank() }
          .takeLast(36)

      if (renderedLines.isEmpty() && clean.isBlank()) return

      val fullText = authTranscript.toString()
      val renderedText = renderedLines.joinToString("\n")
      val detectedUrl =
        URL_REGEX.findAll(fullText).lastOrNull()?.value?.trimEnd('.', ',', ';')
          ?: URL_REGEX.findAll(renderedText).lastOrNull()?.value?.trimEnd('.', ',', ';')
      val detectedCode =
        DEVICE_CODE_REGEX.findAll(fullText).lastOrNull()?.value
          ?: DEVICE_CODE_REGEX.findAll(renderedText).lastOrNull()?.value
      val tailLower = renderedLines.takeLast(4).joinToString(" ").lowercase(Locale.US)
      val needsInput =
        tailLower.contains("enter") ||
          tailLower.contains("select") ||
          tailLower.contains("paste") ||
          tailLower.contains("token") ||
          tailLower.contains("api key") ||
          tailLower.contains("code") ||
          tailLower.contains("?") ||
          tailLower.contains(":")

      _authSession.update { current ->
        current?.takeIf { it.cliId == cliId }?.copy(
          outputLines = if (renderedLines.isNotEmpty()) renderedLines else current.outputLines,
          detectedUrl = detectedUrl ?: current.detectedUrl,
          detectedCode = detectedCode ?: current.detectedCode,
          needsTextInput = needsInput || current.needsTextInput,
          statusMessage =
            when {
              detectedUrl != null && detectedCode != null ->
                "Open the verification link in browser and enter code $detectedCode"
              detectedUrl != null ->
                "Open the authorization URL or enter prompt input below."
              else -> current.statusMessage
            },
        )
      }
    }
  }

  private suspend fun pushSyncedProvidersToVault() {
    syncMutex.withLock {
      val synced =
        adapters.values.mapNotNull { adapter ->
          val state = _runtimeStates.value[adapter.definition.cliId] ?: return@mapNotNull null
          val models =
            if (state.discoveredModels.isNotEmpty()) {
              state.discoveredModels
            } else if (state.config.defaultModel.isNotBlank()) {
              listOf(
                ProviderModelInfo(
                  id = state.config.defaultModel,
                  displayName = state.config.defaultModel,
                  pricingLabel = "CLI Account",
                  supportsToolCalling = false,
                  supportsVision = false,
                )
              )
            } else {
              emptyList()
            }
          val enabledIds =
            (listOfNotNull(state.config.defaultModel.takeIf { it.isNotBlank() }) +
              models.map { it.id })
              .distinct()
          val defaultModel =
            state.config.defaultModel.takeIf { it.isNotBlank() }
              ?: models.firstOrNull()?.id.orEmpty()
          val isProbePending =
            (state.installStatus == CliInstallStatus.UNKNOWN &&
              state.authStatus == CliAuthStatus.UNKNOWN) || state.isChecking

          SavedProviderConfig(
            providerId = adapter.definition.providerId,
            displayName = adapter.definition.displayName,
            slug = adapter.definition.slug,
            protocol = LlmProviderType.CLI_BACKED,
            baseUrl = "cli://${adapter.definition.binaryName}",
            keystoreAlias = "cli_${adapter.definition.cliId}_store",
            defaultModel = defaultModel,
            isCustom = false,
            isKeyConfigured = state.isReady,
            maskedKeyPreview = state.authDetail,
            fetchedModels = models,
            enabledModelIds = enabledIds,
            requiresApiKey = false,
            isCliReady = state.isReady,
            isCliProbePending = isProbePending,
          )
        }
      keyVault.syncCliBackedProviders(synced)
    }
  }

  private suspend fun persistConfigs() {
    val persist = onPersistConfigs ?: return
    val json = serializeConfigsJson(_runtimeStates.value.values.map { it.config })
    persist(json)
  }

  private fun updateState(
    cliId: String,
    transform: (CliProviderRuntimeState) -> CliProviderRuntimeState,
  ) {
    _runtimeStates.update { map ->
      val current = map[cliId] ?: return@update map
      map + (cliId to transform(current))
    }
  }

  companion object {
    private val URL_REGEX = Regex("""https://[^\s\)\]>\"']+""")
    private val DEVICE_CODE_REGEX = Regex("""\b[A-Z0-9]{4,6}-[A-Z0-9]{4,6}\b""")

    fun serializeConfigsJson(configs: Collection<CliProviderConfig>): String {
      val root = JSONObject()
      configs.forEach { cfg ->
        root.put(
          cfg.cliId,
          JSONObject().apply {
            put("defaultModel", cfg.defaultModel)
            put("binaryPathOverride", cfg.binaryPathOverride)
            put("extraArgs", cfg.extraArgs)
            put("timeoutSeconds", cfg.sanitizedTimeoutSeconds)
          },
        )
      }
      return root.toString()
    }

    fun parseConfigsJson(raw: String): Map<String, CliProviderConfig> =
      runCatching {
        val root = JSONObject(raw)
        val out = linkedMapOf<String, CliProviderConfig>()
        val keys = root.keys()
        while (keys.hasNext()) {
          val cliId = keys.next()
          val def = CliProviderCatalog.DEFAULT_DEFINITIONS.firstOrNull { it.cliId == cliId } ?: continue
          val obj = root.optJSONObject(cliId) ?: continue
          out[cliId] =
            CliProviderConfig(
              cliId = cliId,
              defaultModel = obj.optString("defaultModel", "").trim(),
              binaryPathOverride = obj.optString("binaryPathOverride", "").trim(),
              extraArgs = obj.optString("extraArgs", "").trim(),
              timeoutSeconds =
                obj.optInt("timeoutSeconds", def.defaultTimeoutSeconds)
                  .coerceIn(CliProviderConfig.MIN_TIMEOUT_SECONDS, CliProviderConfig.MAX_TIMEOUT_SECONDS),
            )
        }
        out
      }.getOrDefault(emptyMap())
  }
}
