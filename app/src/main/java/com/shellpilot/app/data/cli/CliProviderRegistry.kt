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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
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
  private val packageInstaller: CliPackageInstaller? = null,
) {

  private val scopeExceptionHandler = CoroutineExceptionHandler { _, _ -> }
  private val scope = CoroutineScope(SupervisorJob() + ioDispatcher + scopeExceptionHandler)
  private val syncMutex = Mutex()
  private val providerMutexes = ConcurrentHashMap<String, Mutex>()
  private val activeInstallJobs = ConcurrentHashMap<String, Job>()

  private val _runtimeStates =
    MutableStateFlow(
      adapters.entries.associate { (cliId, adapter) ->
        cliId to CliProviderRuntimeState(definition = adapter.definition)
      }
    )
  val runtimeStates: StateFlow<Map<String, CliProviderRuntimeState>> = _runtimeStates.asStateFlow()

  private val _authSession = MutableStateFlow<CliAuthSessionState?>(null)
  val authSession: StateFlow<CliAuthSessionState?> = _authSession.asStateFlow()

  private val activeAuthHandle = AtomicReference<CliInteractiveHandle?>(null)
  private val authSessionSequence = AtomicLong(0L)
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

  private suspend fun ensureProbedUnlocked(cliId: String): CliProviderRuntimeState? {
    val current = _runtimeStates.value[cliId]
    val needsProbe =
      current == null ||
        current.installStatus == CliInstallStatus.UNKNOWN ||
        current.authStatus == CliAuthStatus.UNKNOWN ||
        current.resolvedBinaryPath.isNullOrBlank() ||
        (current.installStatus == CliInstallStatus.PROOT_NOT_READY && executor.checkEnvironment().isReady)
    return if (needsProbe) refreshProviderUnlocked(cliId) else current
  }

  private suspend fun refreshProviderUnlocked(cliId: String): CliProviderRuntimeState? {
    val adapter = adapters[cliId] ?: return null
    val currentConfig = _runtimeStates.value[cliId]?.config ?: CliProviderConfig(cliId = cliId)
    updateState(cliId) { it.copy(isChecking = true, lastError = null, lastErrorKind = CliErrorKind.NONE) }
    pushSyncedProvidersToVault()

    try {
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
            discoveredModels = emptyList(),
            isChecking = false,
            lastError = binaryProbe.errorMessage,
            lastErrorKind = binaryProbe.errorKind,
            lastCheckedAtMs = System.currentTimeMillis(),
          )
        }
        if (
          binaryProbe.installStatus == CliInstallStatus.MISSING &&
            !adapter.definition.npmPackageName.isBlank() &&
            packageInstaller != null &&
            _runtimeStates.value[cliId]?.installDownloadEstimateBytes == null &&
            _runtimeStates.value[cliId]?.isCheckingInstallSize != true
        ) {
          scheduleInstallSizeEstimate(cliId, adapter.definition.npmPackageName)
        }
        pushSyncedProvidersToVault()
        return _runtimeStates.value[cliId]
      }

      val binaryPath = binaryProbe.resolvedBinaryPath
      val authResult = adapter.checkAuthStatus(executor, binaryPath, currentConfig)
      val modelsResult = adapter.listModels(executor, binaryPath, currentConfig, refresh = false)

      val discovered =
        modelsResult.getOrElse {
          _runtimeStates.value[cliId]?.discoveredModels.orEmpty()
        }
      val errKind =
        when {
          authResult.errorKind != CliErrorKind.NONE -> authResult.errorKind
          binaryProbe.errorKind != CliErrorKind.NONE -> binaryProbe.errorKind
          else -> CliErrorKind.NONE
        }
      val errMsg =
        authResult.errorMessage
          ?: modelsResult.exceptionOrNull()?.message
          ?: binaryProbe.errorMessage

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
    } catch (ce: CancellationException) {
      updateState(cliId) { it.copy(isChecking = false) }
      throw ce
    } catch (t: Throwable) {
      val kind = (t as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED
      val msg = (t.message ?: "Failed to check ${adapter.definition.displayName}.").take(320)
      updateState(cliId) { state ->
        state.copy(
          installStatus =
            if (state.installStatus == CliInstallStatus.UNKNOWN) CliInstallStatus.ERROR
            else state.installStatus,
          isChecking = false,
          lastError = msg,
          lastErrorKind = kind,
          lastCheckedAtMs = System.currentTimeMillis(),
        )
      }
      runCatching { pushSyncedProvidersToVault() }
      return _runtimeStates.value[cliId]
    }
  }

  fun cancelInstall(cliId: String) {
    activeInstallJobs.remove(cliId)?.cancel(CancellationException("Installation cancelled by user."))
  }

  private fun scheduleInstallSizeEstimate(cliId: String, packageName: String) {
    val installer = packageInstaller ?: return
    updateState(cliId) {
      it.copy(
        isCheckingInstallSize = true,
        installDownloadEstimateError = null,
      )
    }
    scope.launch {
      try {
        installer.estimatePackageDownload(packageName).fold(
          onSuccess = { estimate ->
            updateState(cliId) {
              it.copy(
                isCheckingInstallSize = false,
                installDownloadEstimateBytes = estimate.downloadBytes,
                installDownloadEstimateIsComplete = estimate.isComplete,
                installDownloadEstimateError = null,
              )
            }
          },
          onFailure = { error ->
            updateState(cliId) {
              it.copy(
                isCheckingInstallSize = false,
                installDownloadEstimateError = error.message ?: "Package download size unavailable.",
              )
            }
          },
        )
      } catch (ce: CancellationException) {
        updateState(cliId) { it.copy(isCheckingInstallSize = false) }
        throw ce
      }
    }
  }

  suspend fun installProvider(cliId: String): Result<Unit> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    val pkgName = adapter.definition.npmPackageName.trim()
    val isPip = adapter.definition.installHint.startsWith("pip")
    if (pkgName.isEmpty() && !isPip) {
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

      currentCoroutineContext()[Job]?.let { job -> activeInstallJobs[cliId] = job }

      val tailLogs = ArrayDeque<String>()
      var lastUiEmitMs = 0L
      var emittedLines = 0
      fun recordLogLine(rawLine: String, forceEmit: Boolean = false) {
        val segments =
          rawLine
            .split('\r')
            .map { CliCommandSafety.stripAnsi(it).trimEnd().take(300) }
            .filter { it.isNotBlank() }
        if (segments.isEmpty()) return
        val snapshot =
          synchronized(tailLogs) {
            for (segment in segments) {
              tailLogs.addLast(segment)
              while (tailLogs.size > 40) tailLogs.removeFirst()
            }
            tailLogs.toList()
          }
        emittedLines += segments.size
        val nowMs = System.currentTimeMillis()
        if (forceEmit || emittedLines <= 3 || nowMs - lastUiEmitMs >= 120L) {
          lastUiEmitMs = nowMs
          updateState(cliId) { it.copy(installLogLines = snapshot) }
        }
      }

      fun flushFinalLogs(): List<String> {
        val finalLogs = synchronized(tailLogs) { tailLogs.toList() }
        if (finalLogs.isNotEmpty()) {
          updateState(cliId) { it.copy(installLogLines = finalLogs) }
        }
        return finalLogs
      }

      updateState(cliId) {
        it.copy(
          isInstalling = true,
          installLogLines = listOf("Preparing installation for ${if (isPip) adapter.definition.displayName else pkgName}..."),
          installDownloadProgress = null,
          lastError = null,
          lastErrorKind = CliErrorKind.NONE,
        )
      }

      try {
        if (isPip) {
          val pipTarget =
            adapter.definition.installHint
              .removePrefix("pip install -U ")
              .removePrefix("pip install ")
              .trim()
          recordLogLine("Running in PRoot: ${adapter.definition.installHint}...", forceEmit = true)
          val installCmd =
            "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/usr/local/bin:\$PATH\"; " +
              "export HOME=\"/root\" NO_COLOR=1; " +
              "pip3 install --break-system-packages -U ${CliCommandSafety.shellQuote(pipTarget)} 2>&1 || " +
              "pip install --break-system-packages -U ${CliCommandSafety.shellQuote(pipTarget)} 2>&1"
          val exitCode =
            executor.runStreaming(
              CliExecutionSpec(
                command = installCmd,
                workingDir = "/root",
                timeoutMs = 600_000L,
              )
            ) { _, rawLine ->
              recordLogLine(rawLine)
            }
          val finalLogs = flushFinalLogs()
          if (exitCode != 0) {
            val errDetail = extractMeaningfulInstallError(finalLogs, exitCode)
            updateState(cliId) {
              it.copy(
                isInstalling = false,
                installStatus = CliInstallStatus.ERROR,
                installLogLines = if (finalLogs.isNotEmpty()) finalLogs else it.installLogLines,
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
        } else {
          var installedByFastNativePath = false
          if (packageInstaller != null) {
            val outcome =
              packageInstaller.installPackage(
                packageName = pkgName,
                binaryName = adapter.definition.binaryName,
                onLog = { line -> recordLogLine(line) },
                onDownloadProgress = { progress ->
                  updateState(cliId) { it.copy(installDownloadProgress = progress) }
                },
              )
            when (outcome) {
              is CliPackageInstallOutcome.Installed -> {
                installedByFastNativePath = true
                recordLogLine(
                  "Installed $pkgName@${outcome.version} -> ${outcome.resolvedBinaryPath}. Verifying in PRoot...",
                  forceEmit = true,
                )
                flushFinalLogs()
              }
              is CliPackageInstallOutcome.FallbackToNpm -> {
                recordLogLine("Fast installer fallback: ${outcome.reason}", forceEmit = true)
              }
            }
          }

          if (!installedByFastNativePath) {
            recordLogLine("Checking npm inside PRoot...", forceEmit = true)
            val npmCheck =
              executor.runBuffered(
                CliExecutionSpec(
                  command =
                    "export PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:/usr/local/bin:\$PATH\"; " +
                      "NPM_BIN=\"\$(command -v npm 2>/dev/null || true)\"; " +
                      "if [ -z \"\$NPM_BIN\" ]; then exit 127; fi; " +
                      "echo \"\$NPM_BIN\"; " +
                      "\"\$NPM_BIN\" --version 2>&1",
                  timeoutMs = 20_000L,
                )
              )
            if (npmCheck.exitCode != 0 || npmCheck.stdout.trim().isEmpty()) {
              val brokenDetail =
                (npmCheck.stderr.ifBlank { npmCheck.stdout })
                  .lines()
                  .map { CliCommandSafety.stripAnsi(it).trim() }
                  .lastOrNull { line ->
                    line.isNotBlank() &&
                      !(line.startsWith("/") && !line.contains(' ') && !line.contains(':'))
                  }
              val msg =
                if (brokenDetail != null && npmCheck.exitCode != 0 && npmCheck.exitCode != 127) {
                  "npm in Ubuntu PRoot failed to start ($brokenDetail). Repair Developer Packages in Runtime Setup."
                } else {
                  "npm is not installed inside Ubuntu PRoot. Install Developer Packages (Node.js/npm) in Runtime Setup first."
                }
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
                "export HOME=\"/root\" NO_COLOR=1 NODE_OPTIONS=\"\${NODE_OPTIONS:---dns-result-order=ipv4first}\"; " +
                "export npm_config_prefix=\"/root/.npm-global\" npm_config_cache=\"/root/.npm\"; " +
                "export npm_config_fund=false npm_config_audit=false npm_config_update_notifier=false npm_config_progress=false; " +
                "export npm_config_fetch_retries=3 npm_config_fetch_retry_mintimeout=1500 npm_config_fetch_retry_maxtimeout=10000 npm_config_fetch_timeout=30000 npm_config_maxsockets=4; " +
                "mkdir -p \"\$HOME/.npm-global/lib/node_modules\" \"\$HOME/.npm/_logs\"; " +
                "find \"\$HOME/.npm-global/lib/node_modules\" -maxdepth 2 -mindepth 1 -type d -name '.*' ! -name '.bin' -exec rm -rf {} + 2>/dev/null || true; " +
                "rm -rf \"\$HOME/.npm/_locks\" 2>/dev/null || true; " +
                "npm install -g ${CliCommandSafety.shellQuote(pkgName)} --no-audit --no-fund --progress=false --foreground-scripts --loglevel=http"
            recordLogLine("Running: ${adapter.definition.installHint}", forceEmit = true)

            val exitCode =
              executor.runStreaming(
                CliExecutionSpec(
                  command = installCmd,
                  workingDir = "/root",
                  timeoutMs = 600_000L,
                )
              ) { _, rawLine ->
                recordLogLine(rawLine)
              }

            val finalLogs = flushFinalLogs()
            if (exitCode != 0) {
              val errDetail = extractMeaningfulInstallError(finalLogs, exitCode)
              updateState(cliId) {
                it.copy(
                  isInstalling = false,
                  installStatus = CliInstallStatus.ERROR,
                  installLogLines = if (finalLogs.isNotEmpty()) finalLogs else it.installLogLines,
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
          }
        }

        updateState(cliId) { it.copy(isInstalling = false) }
        val refreshed = refreshProviderUnlocked(cliId)
        if (refreshed?.installStatus == CliInstallStatus.INSTALLED) {
          Result.success(Unit)
        } else {
          val errMsg =
            refreshed?.lastError
              ?: "Installed ${if (isPip) adapter.definition.displayName else pkgName}, but '${adapter.definition.binaryName}' was not found in PRoot PATH."
          updateState(cliId) {
            it.copy(
              isInstalling = false,
              installStatus =
                if (refreshed?.installStatus == CliInstallStatus.PROOT_NOT_READY) {
                  CliInstallStatus.PROOT_NOT_READY
                } else {
                  CliInstallStatus.ERROR
                },
              lastError = errMsg,
              lastErrorKind = refreshed?.lastErrorKind ?: CliErrorKind.MISSING_BINARY,
            )
          }
          Result.failure(
            CliInvocationException(
              kind = refreshed?.lastErrorKind ?: CliErrorKind.MISSING_BINARY,
              message = errMsg,
            )
          )
        }
      } catch (ce: CancellationException) {
        recordLogLine("Installation cancelled.", forceEmit = true)
        val finalLogs = flushFinalLogs()
        updateState(cliId) {
          it.copy(
            isInstalling = false,
            installLogLines = if (finalLogs.isNotEmpty()) finalLogs else it.installLogLines,
          )
        }
        throw ce
      } catch (t: Throwable) {
        val finalLogs = flushFinalLogs()
        val kind =
          when (t) {
            is CliTimeoutException -> CliErrorKind.TIMED_OUT
            is CliInvocationException -> t.kind
            else -> CliErrorKind.PROCESS_FAILED
          }
        val msg =
          if (t is CliTimeoutException) {
            val lastLine = finalLogs.lastOrNull()?.take(140)
            if (!lastLine.isNullOrBlank()) {
              "CLI installation timed out after ${t.timeoutMs / 1000L}s (last: $lastLine)."
            } else {
              "CLI installation timed out after ${t.timeoutMs / 1000L}s."
            }
          } else {
            (t.message ?: "Failed to install ${adapter.definition.displayName}.")
          }.take(320)
        updateState(cliId) {
          it.copy(
            isInstalling = false,
            installStatus =
              if (kind == CliErrorKind.PROOT_NOT_READY) CliInstallStatus.PROOT_NOT_READY
              else CliInstallStatus.ERROR,
            installLogLines = if (finalLogs.isNotEmpty()) finalLogs else it.installLogLines,
            lastError = msg,
            lastErrorKind = kind,
          )
        }
        Result.failure(t)
      } finally {
        activeInstallJobs.remove(cliId)
      }
    }
  }

  suspend fun refreshModels(cliId: String): Result<List<ProviderModelInfo>> {
    val adapter =
      adapters[cliId]
        ?: return Result.failure(IllegalArgumentException("Unknown CLI provider '$cliId'."))
    return mutexFor(cliId).withLock {
      val state = ensureProbedUnlocked(cliId)
      val binaryPath =
        state?.resolvedBinaryPath
          ?: return@withLock Result.failure(
            CliInvocationException(
              kind = CliErrorKind.MISSING_BINARY,
              message = "${adapter.definition.displayName} is not installed in PRoot.",
            )
          )
      updateState(cliId) { it.copy(isChecking = true, lastError = null) }
      try {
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
      } catch (ce: CancellationException) {
        updateState(cliId) { it.copy(isChecking = false) }
        throw ce
      } catch (t: Throwable) {
        updateState(cliId) { current ->
          current.copy(
            isChecking = false,
            lastError = (t.message ?: "Failed to refresh models.").take(320),
            lastErrorKind = (t as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED,
          )
        }
        Result.failure(t)
      }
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
        ensureProbedUnlocked(cliId)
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
    val sessionSeq = authSessionSequence.incrementAndGet()
    val sessionExited = AtomicBoolean(false)
    synchronized(authTranscript) {
      authTranscript.setLength(0)
      authVtEmulator =
        VtTerminalEmulator(
          initialCols = ProotCliProcessExecutor.DEFAULT_INTERACTIVE_COLS,
          initialRows = ProotCliProcessExecutor.DEFAULT_INTERACTIVE_ROWS,
          maxScrollback = 80,
        )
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
        onOutputChunk = { chunk -> handleAuthChunk(cliId, sessionSeq, chunk) },
        onExit = { exitCode ->
          sessionExited.set(true)
          scope.launch {
            if (authSessionSequence.get() != sessionSeq) return@launch
            activeAuthHandle.set(null)
            updateState(cliId) { it.copy(isLoggingIn = false) }
            val refreshed = refreshProvider(cliId)
            if (authSessionSequence.get() != sessionSeq) return@launch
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
      if (authSessionSequence.get() == sessionSeq && !sessionExited.get()) {
        activeAuthHandle.set(handle)
      } else {
        runCatching { handle.close() }
      }
      Unit
    }.onFailure { err ->
      if (authSessionSequence.get() == sessionSeq) {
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
  }

  fun sendLoginInput(text: String) {
    val handle = activeAuthHandle.get() ?: return
    val normalized =
      if (text.endsWith("\n") || text.endsWith("\r")) text else "$text\n"
    handle.writeInput(normalized)
  }

  fun sendRawLoginInput(raw: String) {
    val handle = activeAuthHandle.get() ?: return
    handle.writeInput(raw)
  }

  fun sendLoginInterrupt() {
    activeAuthHandle.get()?.sendInterrupt()
  }

  fun cancelLogin() {
    authSessionSequence.incrementAndGet()
    val activeCliId = _authSession.value?.cliId
    activeAuthHandle.getAndSet(null)?.let { handle ->
      runCatching { handle.sendInterrupt() }
      runCatching { handle.close() }
    }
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
      val state = ensureProbedUnlocked(cliId)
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


      val chosenModel =
        modelOverride?.trim()?.takeIf { it.isNotEmpty() }
          ?: state.config.defaultModel.trim().takeIf { it.isNotEmpty() }
          ?: state.discoveredModels.firstOrNull()?.id

      updateState(cliId) {
        it.copy(isTestingPrompt = true, lastTestSummary = null, lastTestSuccess = null, lastError = null)
      }

      val startNs = System.nanoTime()
      try {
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
      } catch (ce: CancellationException) {
        updateState(cliId) { it.copy(isTestingPrompt = false) }
        throw ce
      } catch (t: Throwable) {
        val kind = (t as? CliInvocationException)?.kind ?: CliErrorKind.PROCESS_FAILED
        val msg = (t.message ?: "Prompt test failed").take(320)
        updateState(cliId) { current ->
          current.copy(
            isTestingPrompt = false,
            lastTestSummary = msg,
            lastTestSuccess = false,
            lastError = msg,
            lastErrorKind = kind,
          )
        }
        if (!chosenModel.isNullOrBlank()) {
          keyVault.updateModelProbeResult(
            providerId = adapter.definition.providerId,
            modelId = chosenModel,
            status = ModelTestStatus.FAILED,
            message = msg,
            latencyMs = null,
            testedAtMs = System.currentTimeMillis(),
          )
        }
        Result.failure(t)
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
          else -> "${adapter.definition.displayName} is not ready."
        }
      throw CliInvocationException(
        kind =
          when {
            state?.installStatus == CliInstallStatus.PROOT_NOT_READY -> CliErrorKind.PROOT_NOT_READY
            else -> CliErrorKind.MISSING_BINARY
          },
        message = reason,
      )
    }

    val result =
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

  private fun handleAuthChunk(cliId: String, sessionSeq: Long, rawChunk: String) {
    if (rawChunk.isEmpty() || authSessionSequence.get() != sessionSeq) return
    val clean = CliCommandSafety.stripAnsi(rawChunk)
    synchronized(authTranscript) {
      if (authSessionSequence.get() != sessionSeq) return
      val vt =
        authVtEmulator
          ?: VtTerminalEmulator(
            initialCols = ProotCliProcessExecutor.DEFAULT_INTERACTIVE_COLS,
            initialRows = ProotCliProcessExecutor.DEFAULT_INTERACTIVE_ROWS,
            maxScrollback = 80,
          ).also {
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
      val sanitizedTailLines =
        renderedLines
          .takeLast(4)
          .map { line ->
            URL_REGEX.replace(line, " ")
              .replace(TIMESTAMP_REGEX, " ")
              .trim()
          }
          .filter { it.isNotEmpty() }
      val tailLower = sanitizedTailLines.joinToString(" ").lowercase(Locale.US)
      val lastNonBlankTail = sanitizedTailLines.lastOrNull().orEmpty()
      val needsInput =
        tailLower.contains("enter") ||
          tailLower.contains("select") ||
          tailLower.contains("paste") ||
          tailLower.contains("token") ||
          tailLower.contains("api key") ||
          tailLower.contains("code") ||
          tailLower.contains("?") ||
          PROMPT_COLON_SUFFIX_REGEX.containsMatchIn(lastNonBlankTail)

      _authSession.update { current ->
        current?.takeIf { it.cliId == cliId }?.copy(
          outputLines = if (renderedLines.isNotEmpty()) renderedLines else current.outputLines,
          detectedUrl = detectedUrl ?: current.detectedUrl,
          detectedCode = detectedCode ?: current.detectedCode,
          needsTextInput = needsInput,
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
    private val URL_REGEX =
      Regex("""(?:https://|http://(?:localhost|127\.0\.0\.1)(?=[:/\s]|$))[^\s\)\]>\"']*""")
    private val TIMESTAMP_REGEX = Regex("""\b\d{1,2}:\d{2}(?::\d{2})?\b""")
    private val PROMPT_COLON_SUFFIX_REGEX = Regex(""":\s*$""")
    private val DEVICE_CODE_REGEX = Regex("""\b[A-Z0-9]{4,6}-[A-Z0-9]{4,6}\b""")

    internal fun extractMeaningfulInstallError(lines: List<String>, exitCode: Int): String {
      val meaningful =
        lines
          .map { it.trim() }
          .filter { line ->
            line.isNotBlank() &&
              !line.contains("complete log of this run can be found in", ignoreCase = true) &&
              !line.contains("To see a list of supported", ignoreCase = true) &&
              !line.contains("For a full report", ignoreCase = true) &&
              !line.equals("npm error", ignoreCase = true) &&
              !line.equals("npm ERR!", ignoreCase = true) &&
              !line.all { ch -> ch in setOf('-', '\\', '|', '/', '.', ' ') }
          }
      val specificCause =
        meaningful.lastOrNull { line ->
          line.contains("EACCES", ignoreCase = true) ||
            line.contains("ENOTEMPTY", ignoreCase = true) ||
            line.contains("EAI_AGAIN", ignoreCase = true) ||
            line.contains("ENOTFOUND", ignoreCase = true) ||
            line.contains("ETIMEDOUT", ignoreCase = true) ||
            line.contains("ECONNREFUSED", ignoreCase = true) ||
            line.contains("ECONNRESET", ignoreCase = true) ||
            line.contains("EBADPLATFORM", ignoreCase = true) ||
            line.contains("Unsupported engine", ignoreCase = true) ||
            line.contains("ENOSPC", ignoreCase = true) ||
            line.contains("404", ignoreCase = true) ||
            line.contains("error while loading shared libraries", ignoreCase = true) ||
            line.contains("npm error code ", ignoreCase = true) ||
            line.contains("npm ERR! code ", ignoreCase = true)
        }
      val prioritized =
        specificCause
          ?: meaningful.lastOrNull { line ->
            line.contains("ERR!", ignoreCase = true) ||
              line.contains("npm error ", ignoreCase = true)
          }
          ?: meaningful.lastOrNull()
      return prioritized?.take(320) ?: "npm install exited with status $exitCode."
    }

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
