package com.shellpilot.app.presentation.shell

import com.shellpilot.app.data.background.AgentBackgroundBridge
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotPackageUpdateState
import com.shellpilot.app.domain.model.SandboxAdapterKind
import com.shellpilot.app.domain.model.SandboxAuthScheme
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SandboxUsageSnapshot
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.components.CUSTOM_SANDBOX_SELECTION_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal fun MainViewModel.handleSandboxAndRuntimeEvent(event: MainUiEvent): Boolean {
  when (event) {
    is MainUiEvent.RunTerminalCommand -> {
      val project = _uiState.value.activeProject
      val cleanCmd = event.command.trim()
      if (cleanCmd.isBlank()) return true
      viewModelScopeLaunch {
        if (_uiState.value.isPtyActive) {
          sandboxTransport.sendPtyInput("$cleanCmd\n")
        } else if (cleanCmd == "clear") {
          sandboxTransport.clearTerminal()
        } else {
          val activeProvider = currentActiveSandboxProvider()
          val canUseLocalProot =
            sandboxTransport.isLocalProotReady() &&
              (activeProvider == null || activeProvider.isLocalFallback) &&
              _uiState.value.sandboxConnectionState != SandboxConnectionState.CONNECTED
          if (canUseLocalProot && isInteractiveShellOrCliCommand(cleanCmd)) {
            val started = sandboxTransport.startPtySession(project.id, project.remotePath)
            if (started.isSuccess) {
              val baseBin =
                cleanCmd.split(Regex("\\s+")).firstOrNull()?.substringAfterLast('/').orEmpty()
              if (baseBin != "bash" && baseBin != "sh") {
                sandboxTransport.sendPtyInput("$cleanCmd\r")
              }
            }
          } else {
            sandboxTransport.executeCommand(project.id, cleanCmd, project.remotePath)
          }
        }
      }
    }

    is MainUiEvent.SendTerminalRawInput -> {
      viewModelScopeLaunch { sandboxTransport.sendPtyInput(event.rawInput) }
    }

    is MainUiEvent.ResizeTerminalPty -> {
      sandboxTransport.resizePty(event.cols, event.rows)
    }

    is MainUiEvent.TogglePtySession -> {
      val project = _uiState.value.activeProject
      viewModelScopeLaunch {
        if (_uiState.value.isPtyActive) {
          sandboxTransport.stopPtySession()
        } else {
          sandboxTransport.startPtySession(project.id, project.remotePath)
        }
      }
    }

    is MainUiEvent.SendTerminalInterrupt -> {
      viewModelScopeLaunch { sandboxTransport.sendInterrupt() }
    }

    is MainUiEvent.ClearTerminal -> sandboxTransport.clearTerminal()

    is MainUiEvent.SetSandboxConfigOpen -> {
      _uiState.update { it.copy(isSandboxConfigOpen = event.open) }
    }

    is MainUiEvent.ConnectRemoteSandbox -> {
      val project = _uiState.value.activeProject
      val cleanUrl = event.endpointWss.trim()
      _uiState.update {
        it.copy(isSandboxConfigOpen = false, sandboxEndpointUrl = cleanUrl)
      }
      viewModelScopeLaunch {
        sandboxTransport.disconnect()
        userPreferencesRepository.setSandboxWssUrl(cleanUrl)
        val providedToken = event.sessionToken.trim()
        val resolvedToken =
          if (providedToken.isNotEmpty()) {
            keyVaultRepository.storeKey(SecureKeyVault.ALIAS_SANDBOX_WSS, providedToken.toCharArray())
            providedToken
          } else {
            keyVaultRepository.readSecret(SecureKeyVault.ALIAS_SANDBOX_WSS).orEmpty()
          }
        sandboxTransport
          .connectRemote(cleanUrl, resolvedToken, project.id)
          .onFailure { err ->
            _uiState.update { it.copy(vaultStatusMessage = err.message) }
          }
      }
    }

    is MainUiEvent.DisconnectSandbox -> {
      livePreviewManager.stopPreviewAsync("Disconnected sandbox")
      _uiState.update { it.copy(isSandboxConfigOpen = false, isPreviewViewerOpen = false) }
      viewModelScopeLaunch {
        sandboxTransport.disconnect()
        keyVaultRepository.setActiveSandboxProvider("docker_local")
      }
    }

    is MainUiEvent.SelectSandboxConfigProvider -> {
      _uiState.update {
        it.copy(
          selectedSandboxProviderIdForConfig = event.providerId,
          sandboxValidationMessage = null,
          sandboxValidationSuccess = null,
        )
      }
    }

    is MainUiEvent.TestSandboxProviderConnection -> {
      if (_uiState.value.isTestingSandboxConnection) return true
      _uiState.update {
        it.copy(
          isTestingSandboxConnection = true,
          sandboxValidationMessage = "Testing sandbox connection...",
          sandboxValidationSuccess = null,
        )
      }
      viewModelScopeLaunch {
        val isCustom = event.providerId == CUSTOM_SANDBOX_SELECTION_ID
        val config =
          if (isCustom) {
            SavedSandboxProviderConfig(
              providerId = CUSTOM_SANDBOX_SELECTION_ID,
              displayName = event.customName.trim().ifBlank { "Custom Sandbox" },
              slug = "custom",
              subtitle = "Custom Sandbox Endpoint",
              adapterKind = SandboxAdapterKind.CUSTOM_REST,
              authScheme = SandboxAuthScheme.BEARER,
              baseUrl = event.customBaseUrl.trim().trimEnd('/'),
              testEndpointPath = "/health",
              keystoreAlias = "byok_custom_sbx_temp",
              isCustom = true,
            )
          } else {
            _uiState.value.sandboxProviders.firstOrNull { it.providerId == event.providerId }
          }

        if (config == null) {
          _uiState.update {
            it.copy(
              isTestingSandboxConnection = false,
              sandboxValidationMessage = "Unknown sandbox provider selected.",
              sandboxValidationSuccess = false,
            )
          }
          return@viewModelScopeLaunch
        }

        if (config.isLocalFallback) {
          val isReady = sandboxTransport.isLocalProotReady()
          _uiState.update {
            it.copy(
              isTestingSandboxConnection = false,
              sandboxValidationMessage =
                if (isReady) {
                  "Ubuntu / PRoot is ready for local command execution."
                } else {
                  "Ubuntu / PRoot is not ready. Open Runtime to install or repair the Linux environment."
                },
              sandboxValidationSuccess = isReady,
            )
          }
          return@viewModelScopeLaunch
        }

        sandboxProviderClient
          .testSandboxConnection(
            provider = config,
            primaryKeyInput = event.primaryKeyInput,
            secondaryKeyInput = event.secondaryKeyInput,
            customBaseUrlOverride =
              if (config.isCustom && event.customBaseUrl.isNotBlank()) event.customBaseUrl.trim()
              else null,
          )
          .onSuccess { msg ->
            _uiState.update {
              it.copy(
                isTestingSandboxConnection = false,
                sandboxValidationMessage = msg,
                sandboxValidationSuccess = true,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                isTestingSandboxConnection = false,
                sandboxValidationMessage = err.message ?: "Sandbox connection test failed.",
                sandboxValidationSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.SaveAndActivatePreconfiguredSandbox -> {
      if ((event.primaryKey.isNotBlank() || event.secondaryKey.isNotBlank()) &&
        rejectLockedKeyAction()
      ) {
        return true
      }
      val provider =
        _uiState.value.sandboxProviders.firstOrNull { it.providerId == event.providerId } ?: return true
      viewModelScopeLaunch {
        val primaryRes =
          if (event.primaryKey.isNotBlank()) {
            keyVaultRepository.storeKey(provider.keystoreAlias, event.primaryKey.toCharArray())
          } else {
            Result.success(Unit)
          }
        if (primaryRes.isFailure) {
          _uiState.update {
            it.copy(
              sandboxValidationMessage =
                primaryRes.exceptionOrNull()?.message ?: "Failed to store sandbox key.",
              sandboxValidationSuccess = false,
            )
          }
          return@viewModelScopeLaunch
        }
        val secAlias = provider.secondaryKeystoreAlias
        if (provider.requiresSecondarySecret && secAlias != null && event.secondaryKey.isNotBlank()) {
          val secRes = keyVaultRepository.storeKey(secAlias, event.secondaryKey.toCharArray())
          if (secRes.isFailure) {
            _uiState.update {
              it.copy(
                sandboxValidationMessage =
                  secRes.exceptionOrNull()?.message ?: "Failed to store secondary secret.",
                sandboxValidationSuccess = false,
              )
            }
            return@viewModelScopeLaunch
          }
        }
        keyVaultRepository
          .setActiveSandboxProvider(provider.providerId)
          .onSuccess {
            _uiState.update {
              it.copy(
                sandboxValidationMessage = "Saved & activated ${provider.displayName}.",
                sandboxValidationSuccess = true,
                vaultStatusMessage =
                  "Active sandbox set to ${provider.displayName} (${provider.endpointTargetLabel}).",
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                sandboxValidationMessage = err.message ?: "Failed to activate sandbox.",
                sandboxValidationSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.SaveAndActivateCustomSandbox -> {
      if (event.apiKey.isNotBlank() && rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository
          .saveCustomSandboxProvider(
            providerId = event.providerId,
            displayName = event.displayName,
            baseUrl = event.baseUrl,
          )
          .onSuccess { saved ->
            val keyTrimmed = event.apiKey.trim()
            if (keyTrimmed.isNotEmpty()) {
              val storeRes =
                keyVaultRepository.storeKey(saved.keystoreAlias, keyTrimmed.toCharArray())
              if (storeRes.isFailure) {
                _uiState.update {
                  it.copy(
                    sandboxValidationMessage =
                      storeRes.exceptionOrNull()?.message ?: "Failed to store sandbox key.",
                    sandboxValidationSuccess = false,
                  )
                }
                return@onSuccess
              }
            }
            keyVaultRepository
              .setActiveSandboxProvider(saved.providerId)
              .onSuccess {
                _uiState.update {
                  it.copy(
                    selectedSandboxProviderIdForConfig = saved.providerId,
                    sandboxValidationMessage = "Saved & activated ${saved.displayName}.",
                    sandboxValidationSuccess = true,
                    vaultStatusMessage = "Active sandbox set to ${saved.displayName}.",
                  )
                }
              }
              .onFailure { err ->
                _uiState.update {
                  it.copy(
                    selectedSandboxProviderIdForConfig = saved.providerId,
                    sandboxValidationMessage = err.message ?: "Saved custom sandbox; add API key to activate.",
                    sandboxValidationSuccess = false,
                  )
                }
              }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                sandboxValidationMessage = err.message ?: "Invalid custom sandbox configuration.",
                sandboxValidationSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.ActivateSandboxProvider -> {
      viewModelScopeLaunch {
        keyVaultRepository
          .setActiveSandboxProvider(event.providerId)
          .onSuccess {
            val active =
              _uiState.value.sandboxProviders.firstOrNull { it.providerId == event.providerId }
            _uiState.update {
              it.copy(
                vaultStatusMessage =
                  "Active sandbox switched to ${active?.displayName ?: event.providerId}.",
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(vaultStatusMessage = err.message ?: "Unable to activate sandbox.")
            }
          }
      }
    }

    is MainUiEvent.RevokeSandboxProviderKey -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository.revokeKey(event.provider.keystoreAlias)
        event.provider.secondaryKeystoreAlias?.let { keyVaultRepository.revokeKey(it) }
        _uiState.update {
          it.copy(
            sandboxValidationMessage = "Revoked credentials for ${event.provider.displayName}.",
            sandboxValidationSuccess = null,
            vaultStatusMessage = "Revoked credentials for ${event.provider.displayName}.",
          )
        }
      }
    }

    is MainUiEvent.DeleteCustomSandboxProvider -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        keyVaultRepository
          .deleteCustomSandboxProvider(event.providerId)
          .onSuccess {
            _uiState.update {
              it.copy(
                selectedSandboxProviderIdForConfig = "e2b",
                sandboxValidationMessage = null,
                sandboxValidationSuccess = null,
                vaultStatusMessage = "Deleted custom sandbox provider.",
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(vaultStatusMessage = err.message ?: "Failed to delete custom sandbox.")
            }
          }
      }
    }

    is MainUiEvent.DisconnectActiveSandbox -> {
      livePreviewManager.stopPreviewAsync("Disconnected active sandbox")
      viewModelScopeLaunch {
        sandboxTransport.disconnect()
        keyVaultRepository.setActiveSandboxProvider("docker_local")
        _uiState.update {
          it.copy(
            isPreviewViewerOpen = false,
            sandboxEndpointUrl = "",
            sandboxValidationMessage = "Disconnected active sandbox.",
            sandboxValidationSuccess = null,
            vaultStatusMessage = "Disconnected active sandbox environment.",
          )
        }
        refreshSandboxUsageInternal(fetchRemote = false)
      }
    }

    is MainUiEvent.RefreshSandboxUsage -> {
      viewModelScopeLaunch { refreshSandboxUsageInternal(fetchRemote = true) }
    }

    is MainUiEvent.OpenLivePreview -> {
      livePreviewManager.touchActivity()
      val current = livePreviewManager.previewState.value
      val activeUrl = current.fullPreviewUrl.takeIf { it.isNotBlank() }
      if (activeUrl != null && current.status == LivePreviewStatus.RUNNING) {
        _uiState.update { it.copy(pendingExternalPreviewUrl = activeUrl, isPreviewViewerOpen = false) }
      } else if (current.status == LivePreviewStatus.IDLE ||
        current.status == LivePreviewStatus.PAUSED_IDLE ||
        current.projectId != _uiState.value.activeProject.id
      ) {
        val proj = _uiState.value.activeProject
        val provider = currentActiveSandboxProvider()
        viewModelScopeLaunch {
          livePreviewManager.restartPreview(proj, provider)
        }
      }
    }

    is MainUiEvent.CloseLivePreview -> {
      _uiState.update { it.copy(isPreviewViewerOpen = false) }
      livePreviewManager.touchActivity()
    }

    is MainUiEvent.StartOrResumeLivePreview -> {
      val proj = _uiState.value.activeProject
      val provider = currentActiveSandboxProvider()
      viewModelScopeLaunch {
        livePreviewManager.restartPreview(proj, provider)
      }
    }

    is MainUiEvent.RefreshLivePreview -> livePreviewManager.triggerManualReload()

    is MainUiEvent.NavigatePreviewRoute -> livePreviewManager.navigateToRouteOrUrl(event.routeOrUrl)

    is MainUiEvent.SwitchPreviewViewport -> livePreviewManager.setViewportMode(event.mode)

    is MainUiEvent.StopLivePreview -> {
      _uiState.update { it.copy(isPreviewViewerOpen = false) }
      livePreviewManager.stopPreviewAsync("Preview server stopped by operator")
    }

    is MainUiEvent.ClearPreviewConsoleLogs -> livePreviewManager.clearConsoleLogs()

    is MainUiEvent.RecordPreviewConsoleMessage -> {
      livePreviewManager.recordWebConsoleMessage(event.isError, event.message)
    }

    is MainUiEvent.AskAgentToFixPreviewError -> {
      _uiState.update {
        it.copy(
          isPreviewViewerOpen = false,
          activeTab = WorkspaceTab.AGENT,
        )
      }
      val state = _uiState.value
      orchestrator.startTask(
        project = state.activeProject,
        userPrompt = "Debug and fix this error observed in Live Preview:\n${event.errorSummary}",
        mode = state.agentMode,
        effort = state.agentEffort,
        thinkingEnabled = state.isThinkingEnabled,
        routingPreference = state.routingPreference,
      )
    }

    is MainUiEvent.SetRuntimeDiagnosticOpen -> {
      _uiState.update {
        it.copy(isRuntimeDiagnosticOpen = event.open)
      }
      if (event.open) {
        viewModelScopeLaunch {
          val refreshedEnvironment =
            withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
          _uiState.update { it.copy(prootEnvironment = refreshedEnvironment) }
        }
      }
    }

    is MainUiEvent.RefreshProotEnvironment -> {
      viewModelScopeLaunch {
        val snapshot = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
        _uiState.update { it.copy(prootEnvironment = snapshot) }
        if (cliProviderRegistry != null) {
          refreshCliProvidersInternal()
        }
      }
    }

    is MainUiEvent.CheckProotPackageUpdates -> {
      val state = _uiState.value
      when {
        !state.prootEnvironment.isRootfsReady -> {
          _uiState.update {
            it.copy(
              prootPackageUpdateState =
                ProotPackageUpdateState(
                  errorMessage = "Install Ubuntu before checking for package updates."
                )
            )
          }
        }
        state.prootPackageUpdateState.isChecking ||
          state.prootPackageUpdateState.isUpdating ||
          state.prootSetupProgress.isRunning -> Unit
        else -> {
          _uiState.update {
            it.copy(
              prootPackageUpdateState =
                it.prootPackageUpdateState.copy(isChecking = true, errorMessage = null)
            )
          }
          viewModelScopeLaunch {
            sandboxTransport.checkProotPackageUpdates().fold(
              onSuccess = { result ->
                val summary =
                  if (result.packages.isEmpty()) "Ubuntu is up to date."
                  else "${result.packages.size} package update${if (result.packages.size == 1) "" else "s"} available."
                _uiState.update {
                  it.copy(
                    prootPackageUpdateState =
                      ProotPackageUpdateState(
                        packages = result.packages,
                        downloadBytes = result.downloadBytes,
                        archiveCount = result.archiveCount,
                        checkedAtMs = System.currentTimeMillis(),
                      ),
                    activeNotification = nextNotification(summary, NotificationTone.INFO),
                  )
                }
              },
              onFailure = { error ->
                val msg = error.message ?: "Could not check Ubuntu package updates."
                _uiState.update {
                  it.copy(
                    prootPackageUpdateState =
                      ProotPackageUpdateState(
                        checkedAtMs = System.currentTimeMillis(),
                        errorMessage = msg,
                      ),
                    activeNotification = nextNotification(msg, NotificationTone.ERROR),
                  )
                }
              },
            )
          }
        }
      }
    }

    is MainUiEvent.UpdateProotPackages -> {
      val updateState = _uiState.value.prootPackageUpdateState
      when {
        updateState.packages.isEmpty() -> {
          _uiState.update {
            it.copy(
              prootPackageUpdateState =
                updateState.copy(errorMessage = "Check for updates before installing them.")
            )
          }
        }
        updateState.isChecking ||
          updateState.isUpdating ||
          _uiState.value.prootSetupProgress.isRunning -> Unit
        else -> {
          _uiState.update {
            it.copy(
              prootPackageUpdateState =
                it.prootPackageUpdateState.copy(isUpdating = true, errorMessage = null)
            )
          }
          viewModelScopeLaunch {
            sandboxTransport.updateProotPackages().fold(
              onSuccess = {
                val refreshed = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
                _uiState.update {
                  it.copy(
                    prootEnvironment = refreshed,
                    prootPackageUpdateState =
                      ProotPackageUpdateState(checkedAtMs = System.currentTimeMillis()),
                    activeNotification =
                      nextNotification(
                        "Ubuntu package updates installed and verified.",
                        NotificationTone.SUCCESS,
                      ),
                  )
                }
                if (cliProviderRegistry != null) {
                  refreshCliProvidersInternal()
                }
              },
              onFailure = { error ->
                val msg = error.message ?: "Ubuntu package updates could not be installed."
                _uiState.update {
                  it.copy(
                    prootPackageUpdateState =
                      it.prootPackageUpdateState.copy(
                        isUpdating = false,
                        errorMessage = msg,
                      ),
                    activeNotification = nextNotification(msg, NotificationTone.ERROR),
                  )
                }
              },
            )
          }
        }
      }
    }

    is MainUiEvent.InstallUbuntuBase -> {
      _uiState.update { it.copy(prootPackageUpdateState = ProotPackageUpdateState()) }
      viewModelScopeLaunch {
        val result = sandboxTransport.setupUbuntuBase(forceReinstall = event.forceReinstall)
        val snapshot = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
        val notification =
          result.fold(
            onSuccess = {
              nextNotification(
                "Ubuntu 24.04 installed. You can now install developer packages.",
                NotificationTone.SUCCESS,
              )
            },
            onFailure = { err ->
              nextNotification(
                err.message ?: "Ubuntu installation failed.",
                NotificationTone.ERROR,
              )
            },
          )
        _uiState.update {
          it.copy(
            prootEnvironment = snapshot,
            activeNotification = notification,
          )
        }
        if (cliProviderRegistry != null) {
          refreshCliProvidersInternal()
        }
      }
    }

    is MainUiEvent.InstallDeveloperPackages -> {
      viewModelScopeLaunch {
        val result = sandboxTransport.setupDeveloperPackages(forceReinstall = event.forceReinstall)
        val snapshot = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
        val notification =
          result.fold(
            onSuccess = {
              nextNotification(
                "Developer packages installed and verified (Node.js, Python 3, Git).",
                NotificationTone.SUCCESS,
              )
            },
            onFailure = { err ->
              nextNotification(
                err.message ?: "Developer package installation failed.",
                NotificationTone.ERROR,
              )
            },
          )
        _uiState.update {
          it.copy(
            prootEnvironment = snapshot,
            activeNotification = notification,
          )
        }
        if (cliProviderRegistry != null) {
          refreshCliProvidersInternal()
        }
      }
    }

    is MainUiEvent.StartProotProvisioning -> {
      _uiState.update { it.copy(prootPackageUpdateState = ProotPackageUpdateState()) }
      viewModelScopeLaunch {
        val result = sandboxTransport.setupProotEnvironment(forceReinstall = event.forceReinstall)
        val snapshot = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
        val notification =
          result.fold(
            onSuccess = {
              nextNotification(
                "Ubuntu 24.04 and developer tools are ready.",
                NotificationTone.SUCCESS,
              )
            },
            onFailure = { err ->
              nextNotification(
                err.message ?: "Ubuntu setup failed.",
                NotificationTone.ERROR,
              )
            },
          )
        _uiState.update {
          it.copy(
            prootEnvironment = snapshot,
            activeNotification = notification,
          )
        }
        if (cliProviderRegistry != null) {
          refreshCliProvidersInternal()
        }
      }
    }

    is MainUiEvent.PauseProotProvisioning -> sandboxTransport.pauseProotSetup()

    is MainUiEvent.ResumeProotProvisioning -> sandboxTransport.resumeProotSetup()

    is MainUiEvent.RunProotDiagnostic -> {
      val cmd = event.command.ifBlank { ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND }
      _uiState.update {
        it.copy(
          prootDiagnosticReport =
            it.prootDiagnosticReport.copy(
              isRunning = true,
              command = cmd,
              exitCode = null,
              stdout = "",
              stderr = "",
            )
        )
      }
      viewModelScopeLaunch {
        val res = sandboxTransport.runProotDiagnostic(cmd)
        res.fold(
          onSuccess = { exec ->
            _uiState.update {
              it.copy(
                prootDiagnosticReport =
                  ProotDiagnosticReport(
                    isRunning = false,
                    command = cmd,
                    exitCode = exec.exitCode,
                    stdout = exec.stdout,
                    stderr = exec.stderr,
                    durationMs = exec.durationMs,
                    checkedAtMs = System.currentTimeMillis(),
                  )
              )
            }
          },
          onFailure = { err ->
            _uiState.update {
              it.copy(
                prootDiagnosticReport =
                  ProotDiagnosticReport(
                    isRunning = false,
                    command = cmd,
                    exitCode = 1,
                    stdout = "",
                    stderr = err.message ?: "Diagnostic check failed.",
                    durationMs = 0L,
                    checkedAtMs = System.currentTimeMillis(),
                  )
              )
            }
          },
        )
      }
    }

    is MainUiEvent.InstallToolchainPackage -> {
      viewModelScopeLaunch {
        sandboxTransport.installToolchain(event.toolName)
        val snapshot = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
        _uiState.update { it.copy(prootEnvironment = snapshot) }
      }
    }

    is MainUiEvent.ResetRuntimePreservingProjects -> {
      viewModelScopeLaunch {
        sandboxTransport.resetRuntimeKeepingProjects()
        val snapshot = withContext(Dispatchers.IO) { sandboxTransport.refreshProotEnvironment() }
        _uiState.update { it.copy(prootEnvironment = snapshot) }
      }
    }

    is MainUiEvent.RefreshCliProviders -> {
      viewModelScopeLaunch { refreshCliProvidersInternal() }
    }

    is MainUiEvent.RefreshCliProvider -> {
      val registry = cliProviderRegistry ?: return true
      viewModelScopeLaunch { registry.refreshProvider(event.cliId) }
    }

    is MainUiEvent.InstallCliProvider -> {
      val registry = cliProviderRegistry ?: return true
      val displayName =
        registry.runtimeStates.value[event.cliId]?.definition?.displayName ?: event.cliId
      viewModelScopeLaunch {
        AgentBackgroundBridge.setCliInstallActive(displayName, getApplication())
        try {
          registry.installProvider(event.cliId)
            .onSuccess {
              val msg = "$displayName CLI installed and verified."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
              }
            }
            .onFailure { err ->
              val msg = err.message ?: "Failed to install $displayName CLI."
              _uiState.update {
                it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
              }
            }
        } catch (ce: CancellationException) {
          _uiState.update {
            it.copy(
              activeNotification =
                nextNotification("$displayName CLI installation cancelled.", NotificationTone.INFO)
            )
          }
          throw ce
        } finally {
          val remainingTitle =
            registry.runtimeStates.value.entries
              .firstOrNull { (id, state) -> id != event.cliId && state.isInstalling }
              ?.value
              ?.definition
              ?.displayName
          AgentBackgroundBridge.setCliInstallActive(remainingTitle, getApplication())
        }
      }
    }

    is MainUiEvent.CancelCliInstall -> {
      val registry = cliProviderRegistry ?: return true
      registry.cancelInstall(event.cliId)
      val remainingTitle =
        registry.runtimeStates.value.entries
          .firstOrNull { (id, state) -> id != event.cliId && state.isInstalling }
          ?.value
          ?.definition
          ?.displayName
      AgentBackgroundBridge.setCliInstallActive(remainingTitle, getApplication())
    }

    is MainUiEvent.RefreshCliProviderModels -> {
      val registry = cliProviderRegistry ?: return true
      viewModelScopeLaunch {
        registry.refreshModels(event.cliId)
          .onSuccess { models ->
            val msg = "Refreshed ${models.size} model(s) from ${event.cliId}."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Failed to refresh models."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
            }
          }
      }
    }

    is MainUiEvent.StartCliSignIn -> {
      val registry = cliProviderRegistry ?: return true
      viewModelScopeLaunch {
        registry.startInteractiveLogin(event.cliId)
          .onFailure { err ->
            val msg = err.message ?: "Could not start CLI sign-in."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
            }
          }
      }
    }

    is MainUiEvent.SendCliSignInInput -> cliProviderRegistry?.sendLoginInput(event.text)

    is MainUiEvent.SendCliRawSignInInput -> cliProviderRegistry?.sendRawLoginInput(event.raw)

    is MainUiEvent.SendCliSignInInterrupt -> cliProviderRegistry?.sendLoginInterrupt()

    is MainUiEvent.CancelCliSignIn -> cliProviderRegistry?.cancelLogin()

    is MainUiEvent.DismissCliAuthSession -> cliProviderRegistry?.dismissAuthSessionModal()

    is MainUiEvent.SignOutCliProvider -> {
      val registry = cliProviderRegistry ?: return true
      viewModelScopeLaunch {
        registry.logout(event.cliId)
          .onSuccess {
            val msg = "Signed out of ${event.cliId}."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.INFO))
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Sign-out failed."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
            }
          }
      }
    }

    is MainUiEvent.TestCliProviderPrompt -> {
      val registry = cliProviderRegistry ?: return true
      val activeProj = _uiState.value.activeProject
      viewModelScopeLaunch {
        registry.testPrompt(
          cliId = event.cliId,
          workingDir = activeProj.remotePath.ifBlank { "/root" },
        )
          .onSuccess { summary ->
            _uiState.update {
              it.copy(activeNotification = nextNotification(summary, NotificationTone.SUCCESS))
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "CLI prompt test failed."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
            }
          }
      }
    }

    is MainUiEvent.SaveCliProviderConfig -> {
      val registry = cliProviderRegistry ?: return true
      viewModelScopeLaunch {
        registry.updateConfig(event.config)
          .onSuccess { saved ->
            val msg = "Saved ${saved.cliId} CLI configuration."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.SUCCESS))
            }
          }
          .onFailure { err ->
            val msg = err.message ?: "Invalid CLI configuration."
            _uiState.update {
              it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR))
            }
          }
      }
    }

    else -> return false
  }
  return true
}

internal suspend fun MainViewModel.refreshCliProvidersInternal() {
  val registry = cliProviderRegistry ?: return
  if (_uiState.value.isRefreshingCliProviders) return
  _uiState.update { it.copy(isRefreshingCliProviders = true) }
  try {
    registry.refreshAll()
  } catch (ce: CancellationException) {
    throw ce
  } catch (t: Throwable) {
    val msg = (t.message?.takeIf { it.isNotBlank() } ?: "Failed to refresh CLI providers.").take(240)
    _uiState.update { it.copy(activeNotification = nextNotification(msg, NotificationTone.ERROR)) }
  } finally {
    _uiState.update { it.copy(isRefreshingCliProviders = false) }
  }
}

internal fun MainViewModel.currentActiveSandboxProvider(): SavedSandboxProviderConfig? {
  val state = _uiState.value
  return state.sandboxProviders.firstOrNull { it.providerId == state.activeSandboxProviderId }
    ?: state.sandboxProviders.firstOrNull { it.isLocalFallback }
}

internal fun MainViewModel.isInteractiveShellOrCliCommand(command: String): Boolean {
  val trimmed = command.trim()
  if (trimmed.isEmpty()) return false
  val hasChainOperators =
    trimmed.contains("&&") ||
      trimmed.contains("||") ||
      trimmed.contains(";") ||
      trimmed.contains("|") ||
      trimmed.contains(">") ||
      trimmed.contains("<")
  if (hasChainOperators) return false
  val parts = trimmed.split(Regex("\\s+"))
  if (parts.isEmpty()) return false
  val bin = parts.first().substringAfterLast('/')
  val sub = parts.getOrNull(1).orEmpty()
  val sub2 = parts.getOrNull(2).orEmpty()
  return when (bin) {
    "claude",
    "codex",
    "gemini",
    "bash",
    "sh",
    "zsh",
    "fish",
    "vim",
    "vi",
    "nvim",
    "nano",
    "htop",
    "top",
    "btop",
    "less",
    "more",
    "man",
    "tmux",
    "screen",
    "ssh",
    "sqlite3", -> true
    "opencode", "kilo" ->
      parts.size == 1 ||
        sub == "tui" ||
        (sub == "auth" && sub2 !in setOf("list", "ls", "logout"))
    "python3", "python", "node", "irb", "lua" -> parts.size == 1
    "gh" -> sub == "auth"
    "npm" -> sub in setOf("init", "login", "adduser")
    "git" -> (sub == "rebase" && "-i" in parts) || (sub == "add" && "-p" in parts)
    else -> false
  }
}

internal suspend fun MainViewModel.refreshSandboxUsageInternal(fetchRemote: Boolean) {
  val state = _uiState.value
  val activeProvider =
    state.sandboxProviders.firstOrNull { it.providerId == state.activeSandboxProviderId }
      ?: state.sandboxProviders.firstOrNull { it.isLocalFallback }
  val (cmdCount, durationMs) = sandboxTransport.currentSessionStats()

  if (activeProvider == null) {
    _uiState.update {
      it.copy(
        sandboxUsage =
          SandboxUsageSnapshot(
            providerId = state.activeSandboxProviderId,
            providerName = "Ubuntu on device (PRoot)",
            isSupportedByApi = false,
            activeSessionCommands = cmdCount,
            sessionDurationMs = durationMs,
            lastCheckedStatus = "Local session stats updated",
          )
      )
    }
    return
  }

  if (!fetchRemote) {
    _uiState.update { current ->
      val prev = current.sandboxUsage
      current.copy(
        sandboxUsage =
          SandboxUsageSnapshot(
            providerId = activeProvider.providerId,
            providerName = activeProvider.displayName,
            isSupportedByApi = prev?.takeIf { it.providerId == activeProvider.providerId }?.isSupportedByApi ?: false,
            remainingCreditsLabel =
              prev?.takeIf { it.providerId == activeProvider.providerId }?.remainingCreditsLabel
                ?: if (activeProvider.isLocalFallback) "Local execution (no cloud credits used)" else null,
            rateLimitLabel =
              prev?.takeIf { it.providerId == activeProvider.providerId }?.rateLimitLabel
                ?: if (activeProvider.isLocalFallback) "Unlimited local session" else null,
            activeSandboxesCount =
              prev?.takeIf { it.providerId == activeProvider.providerId }?.activeSandboxesCount,
            activeSessionCommands = cmdCount,
            sessionDurationMs = durationMs,
            lastCheckedStatus =
              prev?.takeIf { it.providerId == activeProvider.providerId }?.lastCheckedStatus
                ?: if (activeProvider.isLocalFallback) {
                  "On-device Ubuntu / PRoot"
                } else {
                  "Tap Refresh to query ${activeProvider.displayName} credits & rate limits"
                },
          )
      )
    }
    return
  }

  _uiState.update { current ->
    current.copy(
      sandboxUsage =
        (current.sandboxUsage ?: SandboxUsageSnapshot(activeProvider.providerId, activeProvider.displayName))
          .copy(
            isLoading = true,
            activeSessionCommands = cmdCount,
            sessionDurationMs = durationMs,
          )
    )
  }

  sandboxProviderClient
    .fetchUsageAndLimits(
      provider = activeProvider,
      activeSessionCommands = cmdCount,
      sessionDurationMs = durationMs,
    )
    .onSuccess { snapshot ->
      _uiState.update { it.copy(sandboxUsage = snapshot) }
    }
    .onFailure { err ->
      _uiState.update { current ->
        current.copy(
          sandboxUsage =
            SandboxUsageSnapshot(
              providerId = activeProvider.providerId,
              providerName = activeProvider.displayName,
              isSupportedByApi = false,
              activeSessionCommands = cmdCount,
              sessionDurationMs = durationMs,
              isLoading = false,
              lastCheckedStatus = "Usage check failed: ${err.message ?: "Network error"}",
            )
        )
      }
    }
}
