package com.shellpilot.app.presentation.shell

import android.net.Uri
import com.shellpilot.app.BuildConfig
import com.shellpilot.app.data.backend.BackendCapabilities
import com.shellpilot.app.data.backend.BackendHealthPingResult
import com.shellpilot.app.data.jarvis.JarvisEngine
import com.shellpilot.app.data.jarvis.JarvisRuntimeBridge
import com.shellpilot.app.data.web.BraveWebSearchClient
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.browser.BrowserUrlValidator
import com.shellpilot.app.domain.browser.ValidatedBrowserTarget
import com.shellpilot.app.domain.model.BrowserState
import com.shellpilot.app.domain.model.BrowserTabState
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisState
import com.shellpilot.app.domain.model.SettingsSection
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

internal fun MainViewModel.handleConnectorsBrowserJarvisEvent(event: MainUiEvent): Boolean {
  when (event) {
    is MainUiEvent.ConnectExternalTool -> {
      if (event.tokenInput.isNotBlank() && rejectLockedKeyAction()) return true
      val connectorType = event.type
      updateConnectorState(connectorType) {
        it.copy(
          isVerifying = true,
          statusMessage = "Connecting ${connectorType.displayName}...",
          verificationSuccess = null,
        )
      }
      viewModelScopeLaunch {
        val cleanInput = event.tokenInput.trim()
        if (cleanInput.isNotEmpty()) {
          val storeRes =
            keyVaultRepository.storeKey(connectorType.keystoreAlias, cleanInput.toCharArray())
          if (storeRes.isFailure) {
            val msg = storeRes.exceptionOrNull()?.message ?: "Failed to store token."
            updateConnectorState(connectorType) {
              it.copy(
                isVerifying = false,
                statusMessage = msg,
                verificationSuccess = false,
              )
            }
            return@viewModelScopeLaunch
          }
        }

        externalConnectorClient
          .connectAndVerify(
            type = connectorType,
            tokenInput = cleanInput,
            preferredTeamId =
              if (connectorType == ExternalConnectorType.VERCEL) {
                _uiState.value.externalConnectors
                  .firstOrNull { it.type == ExternalConnectorType.VERCEL }
                  ?.selectedTeamId
              } else {
                null
              },
          )
          .onSuccess { verified ->
            val latestMasked =
              _uiState.value.keySlots
                .firstOrNull { it.alias == connectorType.keystoreAlias }
                ?.maskedPreview
            updateConnectorState(connectorType) { existing ->
              verified.copy(
                maskedTokenPreview = latestMasked ?: verified.maskedTokenPreview,
                lastDeployUrl = existing.lastDeployUrl,
              )
            }
            _uiState.update { it.copy(vaultStatusMessage = verified.statusMessage) }
          }
          .onFailure { err ->
            updateConnectorState(connectorType) {
              it.copy(
                isVerifying = false,
                statusMessage = err.message ?: "Connection failed.",
                verificationSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.DisconnectExternalTool -> {
      if (rejectLockedKeyAction()) return true
      val connectorType = event.type
      viewModelScopeLaunch {
        keyVaultRepository.revokeKey(connectorType.keystoreAlias)
        updateConnectorState(connectorType) {
          ExternalConnectorState(
            type = connectorType,
            isConfigured = false,
            statusMessage = "Disconnected ${connectorType.displayName} and revoked token.",
            verificationSuccess = null,
          )
        }
        _uiState.update {
          it.copy(vaultStatusMessage = "Disconnected ${connectorType.displayName}.")
        }
      }
    }

    is MainUiEvent.StartVercelOAuthSignIn -> {
      if (rejectLockedKeyAction()) return true
      val backendUrl = effectiveBackendUrl()
      if (backendUrl.isBlank() || !_uiState.value.backendCapabilities.oauthEnabled) {
        val msg =
          "Vercel OAuth is not configured on this backend. Create a personal token on vercel.com/account/tokens and connect it directly."
        updateConnectorState(ExternalConnectorType.VERCEL) {
          it.copy(statusMessage = msg, verificationSuccess = false)
        }
        _uiState.update {
          it.copy(
            vaultStatusMessage = msg,
            activeNotification = nextNotification(msg, NotificationTone.INFO),
          )
        }
        return true
      }
      try {
        val authUrl = vercelOAuthPkce.beginAuthorization(backendUrl)
        _uiState.update { it.copy(pendingVercelOAuthUrl = authUrl) }
      } catch (error: Exception) {
        val msg = "Could not start Vercel OAuth: ${error.message ?: "Unexpected error"}"
        updateConnectorState(ExternalConnectorType.VERCEL) {
          it.copy(statusMessage = msg, verificationSuccess = false)
        }
      }
    }

    is MainUiEvent.ClearVercelOAuthUrl -> {
      _uiState.update { it.copy(pendingVercelOAuthUrl = null) }
    }

    is MainUiEvent.VercelOAuthCallback -> {
      if (rejectLockedKeyAction()) return true
      updateConnectorState(ExternalConnectorType.VERCEL) {
        it.copy(
          isVerifying = true,
          statusMessage = "Completing Vercel OAuth sign-in...",
          verificationSuccess = null,
        )
      }
      viewModelScopeLaunch {
        try {
          val tokenResp = vercelOAuthPkce.exchangeCallback(Uri.parse(event.callbackUri))
          keyVaultRepository
            .storeKey(
              ExternalConnectorType.VERCEL.keystoreAlias,
              tokenResp.accessToken.toCharArray(),
            )
            .getOrThrow()
          val verified =
            externalConnectorClient
              .connectAndVerify(
                type = ExternalConnectorType.VERCEL,
                tokenInput = tokenResp.accessToken,
                preferredTeamId = tokenResp.teamId,
                authMode = "oauth",
              )
              .getOrThrow()
          val latestMasked =
            _uiState.value.keySlots
              .firstOrNull { it.alias == ExternalConnectorType.VERCEL.keystoreAlias }
              ?.maskedPreview
          updateConnectorState(ExternalConnectorType.VERCEL) { existing ->
            verified.copy(
              maskedTokenPreview = latestMasked ?: verified.maskedTokenPreview,
              lastDeployUrl = existing.lastDeployUrl,
            )
          }
          _uiState.update {
            it.copy(
              vaultStatusMessage = verified.statusMessage,
              activeNotification = nextNotification(verified.statusMessage, NotificationTone.SUCCESS),
            )
          }
        } catch (error: CancellationException) {
          throw error
        } catch (error: Exception) {
          val msg = "Vercel OAuth failed: ${error.message ?: "Unexpected error"}"
          updateConnectorState(ExternalConnectorType.VERCEL) {
            it.copy(isVerifying = false, statusMessage = msg, verificationSuccess = false)
          }
          _uiState.update {
            it.copy(
              vaultStatusMessage = msg,
              activeNotification = nextNotification(msg, NotificationTone.ERROR),
            )
          }
        }
      }
    }

    is MainUiEvent.SelectVercelTeam -> {
      val currentVercel =
        _uiState.value.externalConnectors.firstOrNull { it.type == ExternalConnectorType.VERCEL }
      if (currentVercel == null || !currentVercel.isConfigured) return true
      updateConnectorState(ExternalConnectorType.VERCEL) {
        it.copy(
          isVerifying = true,
          selectedTeamId = event.teamId,
          statusMessage = "Switching Vercel account scope...",
          verificationSuccess = null,
        )
      }
      viewModelScopeLaunch {
        externalConnectorClient
          .connectAndVerify(
            type = ExternalConnectorType.VERCEL,
            preferredTeamId = event.teamId,
            authMode = currentVercel.authMode,
          )
          .onSuccess { verified ->
            val latestMasked =
              _uiState.value.keySlots
                .firstOrNull { it.alias == ExternalConnectorType.VERCEL.keystoreAlias }
                ?.maskedPreview
            updateConnectorState(ExternalConnectorType.VERCEL) { existing ->
              verified.copy(
                maskedTokenPreview = latestMasked ?: verified.maskedTokenPreview,
                lastDeployUrl = existing.lastDeployUrl,
              )
            }
          }
          .onFailure { err ->
            updateConnectorState(ExternalConnectorType.VERCEL) {
              it.copy(
                isVerifying = false,
                statusMessage = err.message ?: "Could not switch Vercel scope.",
                verificationSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.SetSharedBackendUrl -> {
      val raw = event.url.trim().trimEnd('/')
      if (raw.isNotEmpty() && backendClient.normalizeValidBaseUrl(raw) == null) {
        val msg = "Backend URL must start with https:// (or http://localhost for testing)."
        _uiState.update {
          it.copy(
            backendSyncStatus = msg,
            backendHealthPing = null,
            activeNotification = nextNotification(msg, NotificationTone.ERROR),
          )
        }
        return true
      }
      _uiState.update { it.copy(sharedBackendUrl = raw, backendHealthPing = null) }
      val normalized = managedAiProxyClient.resetForUrlChange(effectiveBackendUrl(raw))
      viewModelScopeLaunch {
        userPreferencesRepository.setSharedBackendUrl(raw)
        if (normalized.isNotBlank()) {
          syncSharedBackendInternal(normalized, silent = false)
        } else {
          _uiState.update {
            it.copy(
              backendCapabilities = BackendCapabilities(),
              backendSyncStatus = "Cleared custom backend URL; using on-device defaults.",
            )
          }
        }
      }
    }

    is MainUiEvent.SyncSharedBackend -> {
      val effective = effectiveBackendUrl()
      if (effective.isBlank()) {
        _uiState.update {
          it.copy(
            backendSyncStatus =
              "No Vercel backend URL configured yet. Keyless AI still works directly from this device.",
          )
        }
        return true
      }
      viewModelScopeLaunch {
        syncSharedBackendInternal(effective, silent = false)
      }
    }

    is MainUiEvent.TestSharedBackendConnection -> {
      val rawTarget = event.urlOverride.trim().trimEnd('/').ifBlank { effectiveBackendUrl() }
      if (rawTarget.isBlank()) {
        val msg = "Configure SHELLPILOT_BACKEND_URL in your repository to connect."
        _uiState.update {
          it.copy(
            isTestingBackend = false,
            backendHealthPing = null,
            backendSyncStatus = msg,
          )
        }
        return true
      }
      val targetUrl =
        backendClient.normalizeBackendRootUrl(rawTarget)
          ?: backendClient.normalizeValidBaseUrl(rawTarget)
      if (targetUrl == null) {
        val msg = "Backend URL must start with https:// (or http://localhost for testing)."
        _uiState.update {
          it.copy(
            isTestingBackend = false,
            backendHealthPing =
              BackendHealthPingResult(
                baseUrl = rawTarget,
                ok = false,
                statusLabel = "Invalid URL · Must use HTTPS",
              ),
            backendSyncStatus = msg,
            activeNotification = nextNotification(msg, NotificationTone.ERROR),
          )
        }
        return true
      }
      _uiState.update { it.copy(isTestingBackend = true) }
      viewModelScopeLaunch {
        managedAiProxyClient.pingHealth(targetUrl)
          .onSuccess { ping ->
            _uiState.update {
              it.copy(
                isTestingBackend = false,
                backendHealthPing = ping,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                isTestingBackend = false,
                backendHealthPing =
                  BackendHealthPingResult(
                    baseUrl = targetUrl,
                    ok = false,
                    statusLabel = "Error · ${err.message ?: "Connection check failed"}",
                  ),
              )
            }
          }
      }
    }

    is MainUiEvent.VerifyBackendDeepLink -> {
      _uiState.update {
        it.copy(
          isSettingsOpen = true,
          activeSettingsSection = SettingsSection.LLM_USAGE,
        )
      }
      val target = event.url.trim().trimEnd('/').ifBlank { effectiveBackendUrl() }
      if (target.isNotBlank()) {
        onEvent(MainUiEvent.TestSharedBackendConnection(target))
        onEvent(MainUiEvent.SyncSharedBackend)
      }
    }

    is MainUiEvent.BrowserNavigate -> {
      val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
      val rawTrimmed = event.rawUrlOrQuery.trim()
      if (rawTrimmed == BrowserState.NEW_TAB_URL) {
        updateBrowserTab(targetTabId) { tab ->
          tab.copy(
            title = "New Tab",
            currentUrl = BrowserState.NEW_TAB_URL,
            pendingUrlInput = "",
            isNewTabPage = true,
            navigationError = null,
            securityWarning = null,
            reloadToken = tab.reloadToken + 1L,
          )
        }
        return true
      }
      when (val validated = BrowserUrlValidator.normalizeAddressBarInput(rawTrimmed)) {
        is ValidatedBrowserTarget.Allowed -> {
          val isBlankTab = validated.url == BrowserState.NEW_TAB_URL
          updateBrowserTab(targetTabId) { tab ->
            tab.copy(
              currentUrl = validated.url,
              pendingUrlInput = if (isBlankTab) "" else validated.url,
              title =
                when {
                  isBlankTab -> "New Tab"
                  tab.isNewTabPage -> validated.url
                  else -> tab.title
                },
              isNewTabPage = isBlankTab,
              navigationError = null,
              securityWarning = null,
              reloadToken = tab.reloadToken + 1L,
            )
          }
          _uiState.update { state ->
            state.copy(browserState = state.browserState.copy(isTabSwitcherOpen = false))
          }
        }
        is ValidatedBrowserTarget.Blocked -> {
          updateBrowserTab(targetTabId) { tab ->
            tab.copy(securityWarning = validated.reason)
          }
        }
      }
    }

    is MainUiEvent.BrowserReload -> {
      val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
      updateBrowserTab(targetTabId) { tab ->
        tab.copy(
          navigationError = null,
          reloadToken = tab.reloadToken + 1L,
        )
      }
    }

    is MainUiEvent.BrowserSetDesktopMode -> {
      val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
      updateBrowserTab(targetTabId) { tab ->
        tab.copy(
          isDesktopMode = event.enabled,
          reloadToken = tab.reloadToken + 1L,
        )
      }
    }

    is MainUiEvent.BrowserNewTab -> {
      val newTabId = "tab-${UUID.randomUUID().toString().take(8)}"
      val rawInitial = event.initialUrl?.trim()?.takeIf { it.isNotEmpty() && it != BrowserState.NEW_TAB_URL }
      val newTab =
        if (rawInitial == null) {
          BrowserTabState(id = newTabId)
        } else {
          when (val validated = BrowserUrlValidator.normalizeAddressBarInput(rawInitial)) {
            is ValidatedBrowserTarget.Allowed -> {
              val isBlankTab = validated.url == BrowserState.NEW_TAB_URL
              BrowserTabState(
                id = newTabId,
                title = if (isBlankTab) "New Tab" else validated.url,
                currentUrl = validated.url,
                pendingUrlInput = if (isBlankTab) "" else validated.url,
                isNewTabPage = isBlankTab,
                reloadToken = 1L,
              )
            }
            is ValidatedBrowserTarget.Blocked ->
              BrowserTabState(
                id = newTabId,
                securityWarning = validated.reason,
              )
          }
        }
      _uiState.update { state ->
        val currentBrowser = state.browserState
        state.copy(
          browserState =
            currentBrowser.copy(
              tabs = currentBrowser.tabs + newTab,
              activeTabId = if (event.switchToTab) newTab.id else currentBrowser.activeTabId,
              isTabSwitcherOpen = false,
            )
        )
      }
      if (event.switchToTab) {
        browserControllerService.setActiveTab(newTab.id)
      }
    }

    is MainUiEvent.BrowserSelectTab -> {
      val currentTabs = _uiState.value.browserState.tabs
      if (currentTabs.any { it.id == event.tabId }) {
        _uiState.update { state ->
          state.copy(
            browserState =
              state.browserState.copy(
                activeTabId = event.tabId,
                isTabSwitcherOpen = false,
              )
          )
        }
        browserControllerService.setActiveTab(event.tabId)
      }
    }

    is MainUiEvent.BrowserCloseTab -> {
      browserControllerService.destroyTab(event.tabId)
      var nextActiveId = BrowserState.DEFAULT_TAB_ID
      _uiState.update { state ->
        val currentBrowser = state.browserState
        val closedIdx = currentBrowser.tabs.indexOfFirst { it.id == event.tabId }
        if (closedIdx < 0) {
          nextActiveId = currentBrowser.activeTabId
          return@update state
        }
        val remaining = currentBrowser.tabs.filterNot { it.id == event.tabId }
        val nextBrowserState =
          if (remaining.isEmpty()) {
            val freshTab =
              BrowserTabState(
                id = "tab-${UUID.randomUUID().toString().take(8)}",
              )
            nextActiveId = freshTab.id
            currentBrowser.copy(
              tabs = listOf(freshTab),
              activeTabId = freshTab.id,
              isTabSwitcherOpen = false,
            )
          } else {
            val resolvedActive =
              if (currentBrowser.activeTabId == event.tabId) {
                remaining[closedIdx.coerceAtMost(remaining.lastIndex)].id
              } else {
                currentBrowser.activeTabId
              }
            nextActiveId = resolvedActive
            currentBrowser.copy(
              tabs = remaining,
              activeTabId = resolvedActive,
            )
          }
        state.copy(browserState = nextBrowserState)
      }
      browserControllerService.setActiveTab(nextActiveId)
    }

    is MainUiEvent.BrowserCloseAllTabs -> {
      _uiState.value.browserState.tabs.forEach { tab ->
        browserControllerService.destroyTab(tab.id)
      }
      val freshTab = BrowserTabState(id = "tab-${UUID.randomUUID().toString().take(8)}")
      _uiState.update { state ->
        state.copy(
          browserState =
            state.browserState.copy(
              tabs = listOf(freshTab),
              activeTabId = freshTab.id,
              isTabSwitcherOpen = false,
            )
        )
      }
      browserControllerService.setActiveTab(freshTab.id)
    }

    is MainUiEvent.BrowserSetTabSwitcherOpen -> {
      _uiState.update { state ->
        state.copy(
          browserState = state.browserState.copy(isTabSwitcherOpen = event.open)
        )
      }
    }

    is MainUiEvent.BrowserUpdateNavigationMeta -> {
      updateBrowserTab(event.tabId) { tab ->
        val incomingUrl = event.currentUrl.trim()
        val keepNewTabPage =
          tab.isNewTabPage && (incomingUrl.isBlank() || incomingUrl == BrowserState.NEW_TAB_URL)
        if (keepNewTabPage) {
          tab.copy(
            isLoading = false,
            progress = 100,
            canGoBack = false,
            canGoForward = false,
            navigationError = event.navigationError,
          )
        } else {
          val resolvedUrl = incomingUrl.ifBlank { tab.currentUrl }
          tab.copy(
            currentUrl = resolvedUrl,
            pendingUrlInput = if (resolvedUrl == BrowserState.NEW_TAB_URL) "" else resolvedUrl,
            title = event.pageTitle.ifBlank { tab.title.ifBlank { resolvedUrl } },
            isLoading = event.isLoading,
            progress = event.progress.coerceIn(0, 100),
            canGoBack = event.canGoBack,
            canGoForward = event.canGoForward,
            navigationError = event.navigationError,
            isNewTabPage = resolvedUrl == BrowserState.NEW_TAB_URL,
          )
        }
      }
    }

    is MainUiEvent.BrowserSecurityWarning -> {
      val targetTabId = event.tabId ?: _uiState.value.browserState.activeTabId
      updateBrowserTab(targetTabId) { tab ->
        tab.copy(securityWarning = event.message)
      }
    }

    is MainUiEvent.InstallConnector -> {
      _uiState.update {
        it.copy(
          connectorTestingIds = it.connectorTestingIds + event.connectorId,
          connectorStatusMessage = "Installing connector...",
          connectorStatusSuccess = null,
        )
      }
      viewModelScopeLaunch {
        connectorRepository.installConnector(event.connectorId)
          .onSuccess { item ->
            _uiState.update {
              it.copy(
                connectorTestingIds = it.connectorTestingIds - event.connectorId,
                connectorStatusMessage = "Installed ${item.name} (${item.connectionStatus.label}).",
                connectorStatusSuccess = true,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorTestingIds = it.connectorTestingIds - event.connectorId,
                connectorStatusMessage = err.message ?: "Failed to install connector.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.UninstallConnector -> {
      viewModelScopeLaunch {
        connectorRepository.uninstallConnector(event.connectorId)
          .onSuccess {
            _uiState.update { state ->
              state.copy(
                selectedConnectorDetailId =
                  if (state.selectedConnectorDetailId == event.connectorId) null
                  else state.selectedConnectorDetailId,
                connectorStatusMessage = "Connector uninstalled.",
                connectorStatusSuccess = true,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to uninstall connector.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.ToggleConnectorEnabled -> {
      viewModelScopeLaunch {
        connectorRepository.setConnectorEnabled(event.connectorId, event.enabled)
          .onSuccess { item ->
            _uiState.update {
              it.copy(
                connectorStatusMessage =
                  "${item.name} ${if (item.isEnabled) "enabled" else "disabled"}.",
                connectorStatusSuccess = true,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Could not update connector state.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.TestConnectorConnection -> {
      _uiState.update {
        it.copy(
          connectorTestingIds = it.connectorTestingIds + event.connectorId,
          connectorStatusMessage = "Testing connector health...",
          connectorStatusSuccess = null,
        )
      }
      viewModelScopeLaunch {
        connectorRepository.testConnection(event.connectorId)
          .onSuccess { report ->
            _uiState.update {
              it.copy(
                connectorTestingIds = it.connectorTestingIds - event.connectorId,
                connectorStatusMessage = "${report.name}: ${report.detail}",
                connectorStatusSuccess = report.status == ConnectionStatus.CONNECTED,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorTestingIds = it.connectorTestingIds - event.connectorId,
                connectorStatusMessage = err.message ?: "Connection check failed.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.SetConnectorPermission -> {
      viewModelScopeLaunch {
        connectorRepository.setPermissionGranted(
          connectorId = event.connectorId,
          permissionId = event.permissionId,
          granted = event.granted,
        )
      }
    }

    is MainUiEvent.SaveConnectorEnvVars -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        connectorRepository.updateEnvVars(event.connectorId, event.envVars)
          .onSuccess { item ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = "Saved credentials for ${item.name}.",
                connectorStatusSuccess = true,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to store connector credentials.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.SetConnectorWorkspaceAlwaysAllow -> {
      val projectId = _uiState.value.activeProject.id
      viewModelScopeLaunch {
        permissionGateManager.setWorkspaceTrusted(
          workspaceId = projectId,
          connectorId = event.connectorId,
          allowed = event.allowed,
        )
      }
    }

    is MainUiEvent.OpenConnectorDetail -> {
      _uiState.update { it.copy(selectedConnectorDetailId = event.connectorId) }
    }

    is MainUiEvent.SetAddCustomConnectorOpen -> {
      _uiState.update {
        it.copy(
          isAddCustomConnectorOpen = event.open,
          discoveredMcpPreviewTools = if (!event.open) emptyList() else it.discoveredMcpPreviewTools,
          mcpDiscoveryStatus = if (!event.open) null else it.mcpDiscoveryStatus,
        )
      }
    }

    is MainUiEvent.InstallCustomSkill -> {
      viewModelScopeLaunch {
        connectorRepository.installCustomSkill(
          name = event.name,
          description = event.description,
          category = event.category,
          markdownContent = event.markdownContent,
          sourceUrl = event.sourceUrl,
        ).onSuccess { item ->
          _uiState.update {
            it.copy(
              isAddCustomConnectorOpen = false,
              connectorStatusMessage = "Added custom skill '${item.name}'.",
              connectorStatusSuccess = true,
            )
          }
        }.onFailure { err ->
          _uiState.update {
            it.copy(
              connectorStatusMessage = err.message ?: "Failed to add custom skill.",
              connectorStatusSuccess = false,
            )
          }
        }
      }
    }

    is MainUiEvent.DiscoverCustomMcpTools -> {
      if (event.envVars.values.any { it.isNotBlank() } && rejectLockedKeyAction()) return true
      _uiState.update {
        it.copy(
          isDiscoveringMcpTools = true,
          mcpDiscoveryStatus = "Running MCP initialize + tools/list...",
          discoveredMcpPreviewTools = emptyList(),
        )
      }
      viewModelScopeLaunch {
        connectorRepository.discoverMcpToolsPreview(
          transport = event.transport,
          url = event.url,
          command = event.command,
          args = event.args,
          envVars = event.envVars,
        ).onSuccess { res ->
          _uiState.update {
            it.copy(
              isDiscoveringMcpTools = false,
              discoveredMcpPreviewTools = res.tools,
              mcpDiscoveryStatus = "Connected to ${res.serverName} — discovered ${res.tools.size} tool(s).",
            )
          }
        }.onFailure { err ->
          _uiState.update {
            it.copy(
              isDiscoveringMcpTools = false,
              mcpDiscoveryStatus = "Discovery failed: ${err.message ?: "Could not reach MCP server"}",
            )
          }
        }
      }
    }

    is MainUiEvent.ClearMcpDiscoveryPreview -> {
      _uiState.update {
        it.copy(
          discoveredMcpPreviewTools = emptyList(),
          mcpDiscoveryStatus = null,
        )
      }
    }

    is MainUiEvent.InstallCustomMcpServer -> {
      if (event.envVars.values.any { it.isNotBlank() } && rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        connectorRepository.installCustomMcpServer(
          name = event.name,
          description = event.description,
          transport = event.transport,
          url = event.url,
          command = event.command,
          args = event.args,
          envVars = event.envVars,
          discoveredTools = event.discoveredTools,
        ).onSuccess { item ->
          _uiState.update {
            it.copy(
              isAddCustomConnectorOpen = false,
              discoveredMcpPreviewTools = emptyList(),
              mcpDiscoveryStatus = null,
              connectorStatusMessage =
                "Added MCP server '${item.name}' (${item.effectiveTools.size} tool(s)).",
              connectorStatusSuccess = true,
            )
          }
        }.onFailure { err ->
          _uiState.update {
            it.copy(
              connectorStatusMessage = err.message ?: "Failed to add MCP server.",
              connectorStatusSuccess = false,
            )
          }
        }
      }
    }

    is MainUiEvent.InstallCustomPlugin -> {
      viewModelScopeLaunch {
        connectorRepository.installCustomPlugin(
          manifestJson = event.manifestJson,
          skillMarkdownOverride = event.skillMarkdownOverride,
        ).onSuccess { item ->
          _uiState.update {
            it.copy(
              isAddCustomConnectorOpen = false,
              connectorStatusMessage = "Added custom plugin '${item.name}'.",
              connectorStatusSuccess = true,
            )
          }
        }.onFailure { err ->
          _uiState.update {
            it.copy(
              connectorStatusMessage = err.message ?: "Failed to import plugin manifest.",
              connectorStatusSuccess = false,
            )
          }
        }
      }
    }

    is MainUiEvent.SubmitConnectorApproval -> {
      orchestrator.submitConnectorApproval(
        requestId = event.requestId,
        toolCallId = event.toolCallId,
        scope = event.scope,
      )
    }

    is MainUiEvent.QuickSetupInstallConnector -> {
      viewModelScopeLaunch {
        connectorRepository.installConnector(event.connectorId)
          .onSuccess { item ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = "Installed ${item.name}.",
                connectorStatusSuccess = true,
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to install connector.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.QuickSetupSaveConnectorEnv -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        connectorRepository.updateEnvVars(event.connectorId, event.envVars)
          .onSuccess {
            connectorRepository.testConnection(event.connectorId)
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                connectorStatusMessage = err.message ?: "Failed to save connector token.",
                connectorStatusSuccess = false,
              )
            }
          }
      }
    }

    is MainUiEvent.UpdateJarvisConfig -> {
      hasUserModifiedJarvis = true
      _uiState.update { it.copy(jarvisConfig = event.config) }
      jarvisEngineInstance?.updateConfig(event.config)
      syncJarvisBackgroundService(event.config)
      com.shellpilot.app.data.background.AgentBackgroundBridge.updateJarvisConfig(
        event.config,
        getApplication(),
      )
      viewModelScopeLaunch {
        userPreferencesRepository.setJarvisConfig(event.config)
      }
    }

    is MainUiEvent.UpdateJarvisHudPosition -> {
      hasUserModifiedJarvis = true
      val updatedConfig =
        _uiState.value.jarvisConfig.copy(
          hudXFraction = event.xFraction.coerceIn(0f, 1f),
          hudYFraction = event.yFraction.coerceIn(0f, 1f),
        )
      _uiState.update { it.copy(jarvisConfig = updatedConfig) }
      jarvisEngineInstance?.updateConfig(updatedConfig)
      com.shellpilot.app.data.background.AgentBackgroundBridge.updateJarvisConfig(
        updatedConfig,
        getApplication(),
      )
      viewModelScopeLaunch {
        userPreferencesRepository.setJarvisConfig(updatedConfig)
      }
    }

    is MainUiEvent.HandleBackgroundLaunchAction -> {
      val action = event.action
      when {
        action.openUpdates -> {
          onEvent(MainUiEvent.OpenSettings(com.shellpilot.app.domain.model.SettingsSection.UPDATES))
          if (event.triggerUpdateDownload) {
            onEvent(MainUiEvent.DownloadAppUpdate)
          }
        }
        action.openApprovals -> {
          onEvent(MainUiEvent.SelectTab(com.shellpilot.app.domain.model.WorkspaceTab.AGENT))
          val pending =
            (_uiState.value.loopState as? com.shellpilot.app.domain.model.AgentLoopState.AwaitingApproval)?.toolCall
              ?: _uiState.value.messages
                .asReversed()
                .flatMap { it.toolCalls }
                .firstOrNull {
                  it.requiresHitlApproval &&
                    it.approvalStatus == com.shellpilot.app.domain.model.ApprovalStatus.PENDING_APPROVAL
                }
          if (pending != null) {
            onEvent(MainUiEvent.OpenToolApproval(pending))
          }
        }
        action.openJarvis -> {
          onEvent(MainUiEvent.SetJarvisChatOpen(true))
          if (action.startJarvisVoice &&
            JarvisRuntimeBridge.hasRecordAudioPermission(getApplication())
          ) {
            onEvent(MainUiEvent.ToggleJarvisVoiceInput)
          }
        }
      }
    }

    is MainUiEvent.SetJarvisChatOpen -> {
      val engine = getOrCreateJarvisEngine()
      if (event.isOpen) {
        engine.clearVoiceError()
      } else {
        val keepBgListening =
          _uiState.value.jarvisConfig.backgroundListeningEnabled &&
            _uiState.value.jarvisConfig.wakeWordEnabled &&
            engine.isContinuousWakeActive.value
        if (!keepBgListening) {
          engine.stopVoiceInput()
        }
        engine.stopSpeaking()
      }
      _uiState.update {
        it.copy(
          isJarvisChatOpen = event.isOpen,
          jarvisMessages = engine.messages.value,
          jarvisVoiceError = if (event.isOpen) null else it.jarvisVoiceError,
        )
      }
    }

    is MainUiEvent.SendJarvisQuery -> {
      val query = event.query.trim()
      if (query.isEmpty()) return true
      val engine = getOrCreateJarvisEngine()
      val state = _uiState.value
      val workspaceFiles = state.fileNodes.filter { !it.isDirectory }.map { it.path }
      viewModelScopeLaunch {
        try {
          engine.processQuery(
            query = query,
            projectContext = state.activeProject,
            workspaceFiles = workspaceFiles,
            config = state.jarvisConfig,
          )
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (err: Throwable) {
          _uiState.update {
            it.copy(
              jarvisState = JarvisState.IDLE,
              jarvisVoiceError = err.localizedMessage ?: "Failed to process JARVIS query.",
            )
          }
        }
      }
    }

    is MainUiEvent.ToggleJarvisVoiceInput -> {
      val engine = getOrCreateJarvisEngine()
      if (_uiState.value.jarvisState == JarvisState.LISTENING) {
        engine.stopVoiceInput()
      } else {
        engine.startVoiceInput(_uiState.value.jarvisConfig) { spokenQuery, inputSource ->
          val currentState = _uiState.value
          val workspaceFiles = currentState.fileNodes.filter { !it.isDirectory }.map { it.path }
          viewModelScopeLaunch {
            try {
              engine.processQuery(
                query = spokenQuery,
                projectContext = currentState.activeProject,
                workspaceFiles = workspaceFiles,
                config = currentState.jarvisConfig,
                source = inputSource,
              )
            } catch (cancelled: CancellationException) {
              throw cancelled
            } catch (err: Throwable) {
              _uiState.update {
                it.copy(
                  jarvisState = JarvisState.IDLE,
                  jarvisVoiceError = err.localizedMessage ?: "Failed to process voice command.",
                )
              }
            }
          }
        }
      }
    }

    is MainUiEvent.StopJarvisVoiceInput -> jarvisEngineInstance?.stopVoiceInput()

    is MainUiEvent.ReplayJarvisMessageAudio -> {
      val engine = getOrCreateJarvisEngine()
      engine.replayMessageAudio(event.messageId, _uiState.value.jarvisConfig)
    }

    is MainUiEvent.ResolveJarvisApproval -> {
      val engine = getOrCreateJarvisEngine()
      val currentState = _uiState.value
      viewModelScopeLaunch {
        try {
          engine.resolvePendingApproval(
            messageId = event.messageId,
            projectId = currentState.activeProject.id,
            approve = event.approve,
            config = currentState.jarvisConfig,
          )
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (err: Throwable) {
          _uiState.update {
            it.copy(
              jarvisState = JarvisState.IDLE,
              jarvisVoiceError = err.localizedMessage ?: "Failed to execute approved action.",
            )
          }
        }
      }
    }

    is MainUiEvent.SetJarvisVoiceError -> {
      _uiState.update { it.copy(jarvisVoiceError = event.message) }
    }

    else -> return false
  }
  return true
}

internal fun MainViewModel.getOrCreateJarvisEngine(): JarvisEngine {
  jarvisEngineInstance?.let { return it }
  val executor =
    FileToolExecutor(
      fileRepository = fileRepository,
      sandboxTransport = sandboxTransport,
      marketStreamSource = marketStreamSource,
      gitSyncPort = gitSyncPort,
      webSearchPort = BraveWebSearchClient(keyVaultRepository),
    )
  return JarvisEngine(
    context = getApplication(),
    llmClient = llmClient,
    toolExecutor = executor,
  ).also { engine ->
    jarvisEngineInstance = engine
    engine.updateConfig(_uiState.value.jarvisConfig)
    engine.updateProviderConfigs(_uiState.value.providerConfigs)
    JarvisRuntimeBridge.attach(
      engine = engine,
      configProvider = { _uiState.value.jarvisConfig },
      onWakeQuery = { spokenQuery, inputSource ->
        val currentState = _uiState.value
        val workspaceFiles = currentState.fileNodes.filter { !it.isDirectory }.map { it.path }
        viewModelScopeLaunch {
          runCatching {
            engine.processQuery(
              query = spokenQuery,
              projectContext = currentState.activeProject,
              workspaceFiles = workspaceFiles,
              config = currentState.jarvisConfig,
              source = inputSource,
            )
          }
        }
      },
    )
    JarvisRuntimeBridge.onServiceStoppedByUser = {
      val disabled = _uiState.value.jarvisConfig.copy(backgroundListeningEnabled = false)
      _uiState.update { it.copy(jarvisConfig = disabled) }
      jarvisEngineInstance?.updateConfig(disabled)
      viewModelScopeLaunch {
        userPreferencesRepository.setJarvisConfig(disabled)
      }
    }
    engine.state
      .onEach { state ->
        _uiState.update { it.copy(jarvisState = state) }
        com.shellpilot.app.data.background.AgentBackgroundBridge.updateJarvisState(state)
      }
      .launchInScope(this)
    engine.messages
      .onEach { msgs -> _uiState.update { it.copy(jarvisMessages = msgs) } }
      .launchInScope(this)
    engine.liveTranscript
      .onEach { transcript -> _uiState.update { it.copy(jarvisLiveTranscript = transcript) } }
      .launchInScope(this)
    engine.voiceError
      .onEach { error -> _uiState.update { it.copy(jarvisVoiceError = error) } }
      .launchInScope(this)
  }
}

internal fun MainViewModel.attachBackgroundBridgeSession() {
  com.shellpilot.app.data.background.AgentBackgroundBridge.attachSession(
    orchestrator = orchestrator,
    onApproveTool = { toolCallId, allowSession ->
      onEvent(
        MainUiEvent.SubmitHitlDecision(
          toolCallId = toolCallId,
          decision =
            if (allowSession) com.shellpilot.app.domain.agent.HitlDecision.AutoAllowSession
            else com.shellpilot.app.domain.agent.HitlDecision.Approve,
        )
      )
    },
    onDeclineTool = { toolCallId ->
      onEvent(
        MainUiEvent.SubmitHitlDecision(
          toolCallId = toolCallId,
          decision = com.shellpilot.app.domain.agent.HitlDecision.Reject("Declined via JARVIS overlay"),
        )
      )
    },
    onApproveConnector = { requestId, toolCallId, allowSession ->
      onEvent(
        MainUiEvent.SubmitConnectorApproval(
          requestId = requestId,
          toolCallId = toolCallId,
          scope =
            if (allowSession) com.shellpilot.app.domain.model.ConnectorApprovalScope.SESSION
            else com.shellpilot.app.domain.model.ConnectorApprovalScope.ONCE,
        )
      )
    },
    onDeclineConnector = { requestId, toolCallId ->
      onEvent(
        MainUiEvent.SubmitConnectorApproval(
          requestId = requestId,
          toolCallId = toolCallId,
          scope = com.shellpilot.app.domain.model.ConnectorApprovalScope.DENY,
        )
      )
    },
    onRequestUpdateDownload = {
      onEvent(MainUiEvent.DownloadAppUpdate)
    },
    onPersistHudPosition = { xFrac, yFrac ->
      onEvent(MainUiEvent.UpdateJarvisHudPosition(xFrac, yFrac))
    },
    onOpenJarvisInApp = { startVoice ->
      onEvent(
        MainUiEvent.HandleBackgroundLaunchAction(
          com.shellpilot.app.data.background.PendingAppLaunchAction(
            openJarvis = true,
            startJarvisVoice = startVoice,
          )
        )
      )
    },
  )

  com.shellpilot.app.data.background.AgentBackgroundBridge.isBackgroundServiceRunning
    .onEach { running -> _uiState.update { it.copy(isAgentBackgroundServiceActive = running) } }
    .launchInScope(this)

  _uiState
    .onEach { state ->
      com.shellpilot.app.data.background.AgentBackgroundBridge.updateProjectName(
        state.activeProject.name
      )
    }
    .launchInScope(this)
}

internal fun MainViewModel.syncJarvisBackgroundService(config: JarvisConfig) {
  if (config.isEnabled && config.wakeWordEnabled && config.backgroundListeningEnabled) {
    getOrCreateJarvisEngine()
  }
  JarvisRuntimeBridge.syncServiceState(getApplication(), config)
  com.shellpilot.app.data.background.AgentBackgroundBridge.updateJarvisConfig(config, getApplication())
}

internal fun MainViewModel.effectiveBackendUrl(overrideUrl: String = _uiState.value.sharedBackendUrl): String {
  val buildConfigUrl = BuildConfig.SHELLPILOT_BACKEND_URL.trim().trimEnd('/')
  return if (buildConfigUrl.isNotBlank()) {
    buildConfigUrl
  } else {
    overrideUrl.trim().trimEnd('/')
  }
}

internal suspend fun MainViewModel.syncSharedBackendInternal(baseUrl: String, silent: Boolean) {
  if (baseUrl.isBlank()) return
  managedAiProxyClient.ensureSynced(force = true, silent = silent)
}

internal fun MainViewModel.updateConnectorState(
  type: ExternalConnectorType,
  transform: (ExternalConnectorState) -> ExternalConnectorState,
) {
  _uiState.update { state ->
    val updated =
      state.externalConnectors.map { existing ->
        if (existing.type == type) transform(existing) else existing
      }
    state.copy(externalConnectors = updated)
  }
}

internal inline fun MainViewModel.updateBrowserTab(
  tabId: String,
  crossinline transform: (BrowserTabState) -> BrowserTabState,
) {
  _uiState.update { state ->
    val currentBrowser = state.browserState
    val idx = currentBrowser.tabs.indexOfFirst { it.id == tabId }
    if (idx < 0) return@update state
    val updatedTabs =
      currentBrowser.tabs.toMutableList().apply {
        this[idx] = transform(this[idx])
      }
    state.copy(browserState = currentBrowser.copy(tabs = updatedTabs))
  }
}
