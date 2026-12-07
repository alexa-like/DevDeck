package com.shellpilot.app.presentation.shell

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.MarketTelemetrySnapshot
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.components.AgentWorkspacePane
import com.shellpilot.app.presentation.shell.components.DiffApprovalSheet
import com.shellpilot.app.presentation.shell.components.FileExplorerPane
import com.shellpilot.app.presentation.shell.components.GitHubBranchPrSheet
import com.shellpilot.app.presentation.shell.components.GitHubRepoPickerSheet
import com.shellpilot.app.presentation.shell.components.KeySlotEditorSheet
import com.shellpilot.app.presentation.shell.components.LivePreviewModalDialog
import com.shellpilot.app.presentation.shell.components.LivePreviewPaneContent
import com.shellpilot.app.presentation.shell.components.MarketTelemetrySheet
import com.shellpilot.app.presentation.shell.components.ProjectSwitcherSheet
import com.shellpilot.app.presentation.shell.components.SandboxConnectionSheet
import com.shellpilot.app.presentation.shell.components.SettingsScreen
import com.shellpilot.app.presentation.shell.components.SidebarDrawerContent
import com.shellpilot.app.presentation.shell.components.TerminalPane
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
  uiState: MainUiState,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDarkActive =
    when (uiState.themeMode) {
      ThemeMode.SYSTEM -> isSystemInDarkTheme()
      ThemeMode.DARK -> true
      ThemeMode.LIGHT -> false
    }

  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val scope = rememberCoroutineScope()

  BackHandler(enabled = drawerState.isOpen && !uiState.isSettingsOpen) {
    scope.launch { drawerState.close() }
  }

  BackHandler(enabled = uiState.isPreviewViewerOpen && !uiState.isSettingsOpen) {
    onEvent(MainUiEvent.CloseLivePreview)
  }

  BackHandler(enabled = !drawerState.isOpen && !uiState.isSettingsOpen && !uiState.isPreviewViewerOpen && uiState.activeTab != WorkspaceTab.AGENT) {
    onEvent(MainUiEvent.SelectTab(WorkspaceTab.AGENT))
  }

  val openFirstPendingApproval = {
    val firstPending =
      uiState.messages
        .flatMap { it.toolCalls }
        .firstOrNull {
          it.requiresHitlApproval && it.approvalStatus == ApprovalStatus.PENDING_APPROVAL
        }
    if (firstPending != null) {
      onEvent(MainUiEvent.OpenToolApproval(firstPending))
    }
  }

  ModalNavigationDrawer(
    drawerState = drawerState,
    gesturesEnabled = !uiState.isSettingsOpen,
    drawerContent = {
      SidebarDrawerContent(
        recentChats = uiState.recentChats,
        activeProjectId = uiState.activeProject.id,
        accountProfile = uiState.accountProfile,
        onSelectChat = { projectId ->
          val target = uiState.projects.firstOrNull { it.id == projectId }
          if (target != null) {
            onEvent(MainUiEvent.SelectProject(target))
            onEvent(MainUiEvent.SelectTab(WorkspaceTab.AGENT))
          }
          scope.launch { drawerState.close() }
        },
        onStartNewChat = {
          onEvent(MainUiEvent.StartNewChat)
          scope.launch { drawerState.close() }
        },
        onOpenSettings = {
          scope.launch { drawerState.close() }
          onEvent(MainUiEvent.OpenSettings(null))
        },
        onCloseDrawer = { scope.launch { drawerState.close() } },
      )
    },
    modifier = modifier.fillMaxSize(),
  ) {
    if (uiState.isSettingsOpen) {
      SettingsScreen(
        uiState = uiState,
        onEvent = onEvent,
      )
    } else {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 600.dp
        val isSplitPreviewSupported = maxWidth >= 840.dp
        val showSplitPreview = isSplitPreviewSupported && uiState.isPreviewViewerOpen

        Scaffold(
          modifier = Modifier.fillMaxSize(),
          containerColor = MaterialTheme.colorScheme.background,
          contentColor = MaterialTheme.colorScheme.onBackground,
          contentWindowInsets = WindowInsets(0, 0, 0, 0),
          topBar = {
            ShellTopBar(
              uiState = uiState,
              isDarkActive = isDarkActive,
              onOpenDrawer = { scope.launch { drawerState.open() } },
              onOpenProjectSwitcher = { onEvent(MainUiEvent.SetProjectSwitcherOpen(true)) },
              onToggleTheme = { onEvent(MainUiEvent.ToggleTheme(currentlyDark = isDarkActive)) },
              onOpenMarketSheet = { onEvent(MainUiEvent.SetMarketSheetOpen(true)) },
              onOpenPendingApproval = openFirstPendingApproval,
              onOpenBranchPrSheet = { onEvent(MainUiEvent.SetBranchPrSheetOpen(true)) },
            )
          },
          bottomBar = {
            if (!isWideLayout) {
              ShellBottomBar(
                activeTab = uiState.activeTab,
                onSelectTab = { onEvent(MainUiEvent.SelectTab(it)) },
              )
            }
          },
        ) { innerPadding ->
          Row(
            modifier =
              Modifier.fillMaxSize()
                .padding(innerPadding)
                .then(if (isWideLayout) Modifier.navigationBarsPadding() else Modifier),
          ) {
            if (isWideLayout) {
              ShellNavigationRail(
                activeTab = uiState.activeTab,
                onSelectTab = { onEvent(MainUiEvent.SelectTab(it)) },
              )
              VerticalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
            }

            Box(
              modifier = Modifier.weight(1f).fillMaxSize(),
              contentAlignment = Alignment.TopCenter,
            ) {
              Box(
                modifier =
                  Modifier.fillMaxSize()
                    .widthIn(max = if (isWideLayout) 1040.dp else 760.dp),
              ) {
                Crossfade(
                  targetState = uiState.activeTab,
                  animationSpec = tween(durationMillis = 160),
                  label = "workspace_tab_transition",
                ) { tab ->
                  when (tab) {
                    WorkspaceTab.AGENT ->
                      AgentWorkspacePane(
                        loopState = uiState.loopState,
                        isAgentRunning = uiState.isAgentRunning,
                        messages = uiState.messages,
                        pendingApprovalCount = uiState.pendingApprovalCount,
                        llmConfig = uiState.llmConfig,
                        providerConfigs = uiState.providerConfigs,
                        chatModelSelection = uiState.chatModelSelection,
                        isActiveLlmConfigured = uiState.isActiveLlmConfigured,
                        onSubmitPrompt = { prompt -> onEvent(MainUiEvent.SubmitAgentPrompt(prompt)) },
                        onAbortAgent = { onEvent(MainUiEvent.AbortAgent) },
                        onClearChat = { onEvent(MainUiEvent.ClearConversation) },
                        onOpenKeysVault = {
                          onEvent(MainUiEvent.OpenSettings(SettingsSection.PROVIDERS))
                        },
                        onInspectToolCall = { toolCall ->
                          onEvent(MainUiEvent.OpenToolApproval(toolCall))
                        },
                        onInspectPendingHitl = openFirstPendingApproval,
                        onSelectChatModel = { selection ->
                          onEvent(MainUiEvent.SelectChatModel(selection))
                        },
                        sandboxProviders = uiState.sandboxProviders,
                        activeSandboxProviderId = uiState.activeSandboxProviderId,
                        onSelectSandboxProvider = { providerId ->
                          onEvent(MainUiEvent.ActivateSandboxProvider(providerId))
                        },
                        isSessionAutoAllowEnabled = uiState.isSessionAutoAllowEnabled,
                        isAlwaysAllowEnabled = uiState.isAlwaysAllowEnabled,
                        onDisableAutoAllow = {
                          if (uiState.isSessionAutoAllowEnabled) {
                            onEvent(MainUiEvent.SetSessionAutoAllow(false))
                          }
                          if (uiState.isAlwaysAllowEnabled) {
                            onEvent(MainUiEvent.SetAlwaysAllow(false))
                          }
                        },
                        chatBubbleStyle = uiState.chatBubbleStyle,
                        onOpenSandboxSettings = {
                          onEvent(MainUiEvent.OpenSettings(SettingsSection.SANDBOX))
                        },
                        livePreviewState = uiState.livePreviewState,
                        onOpenLivePreview = { onEvent(MainUiEvent.OpenLivePreview) },
                        onStartOrResumeLivePreview = {
                          onEvent(MainUiEvent.StartOrResumeLivePreview)
                        },
                        onStopLivePreview = { onEvent(MainUiEvent.StopLivePreview) },
                      )

                    WorkspaceTab.FILES ->
                      FileExplorerPane(
                        project = uiState.activeProject,
                        nodes = uiState.fileNodes,
                        expandedDirectories = uiState.expandedDirectories,
                        selectedPreview = uiState.selectedFilePreview,
                        fileActionError = uiState.fileActionError,
                        onToggleDirectory = { path -> onEvent(MainUiEvent.ToggleDirectory(path)) },
                        onSelectFile = { node -> onEvent(MainUiEvent.OpenFilePreview(node)) },
                        onClosePreview = { onEvent(MainUiEvent.CloseFilePreview) },
                        onCreateFile = { path, content ->
                          onEvent(MainUiEvent.CreateWorkspaceFile(path, content))
                        },
                        onSaveFile = { path, content ->
                          onEvent(MainUiEvent.SaveWorkspaceFile(path, content))
                        },
                        onCreateDir = { path -> onEvent(MainUiEvent.CreateWorkspaceDir(path)) },
                        onDeleteFile = { path -> onEvent(MainUiEvent.DeleteWorkspaceFile(path)) },
                        onClearError = { onEvent(MainUiEvent.ClearFileActionError) },
                      )

                    WorkspaceTab.TERMINAL ->
                      TerminalPane(
                        project = uiState.activeProject,
                        connectionState = uiState.sandboxConnectionState,
                        lastExitCode = uiState.lastExitCode,
                        commandHistory = uiState.commandHistory,
                        isCommandRunning = uiState.isTerminalCommandRunning,
                        isPtyActive = uiState.isPtyActive,
                        lines = uiState.terminalLines,
                        onRunCommand = { cmd -> onEvent(MainUiEvent.RunTerminalCommand(cmd)) },
                        onSendRawInput = { raw -> onEvent(MainUiEvent.SendTerminalRawInput(raw)) },
                        onTogglePtySession = { onEvent(MainUiEvent.TogglePtySession) },
                        onSendInterrupt = { onEvent(MainUiEvent.SendTerminalInterrupt) },
                        onClearTerminal = { onEvent(MainUiEvent.ClearTerminal) },
                        onOpenSandboxConfig = { onEvent(MainUiEvent.SetSandboxConfigOpen(true)) },
                        prootEnvironment = uiState.prootEnvironment,
                        prootSetupProgress = uiState.prootSetupProgress,
                        prootDiagnosticReport = uiState.prootDiagnosticReport,
                        isRuntimeDiagnosticOpen = uiState.isRuntimeDiagnosticOpen,
                        onToggleRuntimeDiagnostic = { open ->
                          onEvent(MainUiEvent.SetRuntimeDiagnosticOpen(open))
                        },
                        onRefreshProotEnvironment = {
                          onEvent(MainUiEvent.RefreshProotEnvironment)
                        },
                        onStartProotProvisioning = { force ->
                          onEvent(MainUiEvent.StartProotProvisioning(force))
                        },
                        onRunProotDiagnostic = { onEvent(MainUiEvent.RunProotDiagnostic()) },
                      )
                  }
                }
              }
            }

            if (showSplitPreview) {
              VerticalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
              Box(
                modifier = Modifier.weight(1f).fillMaxSize().testTag("split_live_preview_pane"),
              ) {
                LivePreviewPaneContent(
                  previewState = uiState.livePreviewState,
                  onRefresh = { onEvent(MainUiEvent.RefreshLivePreview) },
                  onNavigateRoute = { onEvent(MainUiEvent.NavigatePreviewRoute(it)) },
                  onSelectViewport = { onEvent(MainUiEvent.SwitchPreviewViewport(it)) },
                  onStopPreview = { onEvent(MainUiEvent.StopLivePreview) },
                  onResumePreview = { onEvent(MainUiEvent.StartOrResumeLivePreview) },
                  onClearLogs = { onEvent(MainUiEvent.ClearPreviewConsoleLogs) },
                  onWebConsoleMessage = { isErr, msg ->
                    onEvent(MainUiEvent.RecordPreviewConsoleMessage(isErr, msg))
                  },
                  onAskAgentToFix = { err ->
                    onEvent(MainUiEvent.AskAgentToFixPreviewError(err))
                  },
                  onClose = { onEvent(MainUiEvent.CloseLivePreview) },
                )
              }
            }
          }
        }

        if (uiState.isPreviewViewerOpen && !showSplitPreview) {
          LivePreviewModalDialog(
            previewState = uiState.livePreviewState,
            onRefresh = { onEvent(MainUiEvent.RefreshLivePreview) },
            onNavigateRoute = { onEvent(MainUiEvent.NavigatePreviewRoute(it)) },
            onSelectViewport = { onEvent(MainUiEvent.SwitchPreviewViewport(it)) },
            onStopPreview = { onEvent(MainUiEvent.StopLivePreview) },
            onResumePreview = { onEvent(MainUiEvent.StartOrResumeLivePreview) },
            onClearLogs = { onEvent(MainUiEvent.ClearPreviewConsoleLogs) },
            onWebConsoleMessage = { isErr, msg ->
              onEvent(MainUiEvent.RecordPreviewConsoleMessage(isErr, msg))
            },
            onAskAgentToFix = { err ->
              onEvent(MainUiEvent.AskAgentToFixPreviewError(err))
            },
            onDismiss = { onEvent(MainUiEvent.CloseLivePreview) },
          )
        }
      }
    }
  }

  if (uiState.isProjectSwitcherOpen) {
    ProjectSwitcherSheet(
      projects = uiState.projects,
      activeProject = uiState.activeProject,
      onSelectProject = { project -> onEvent(MainUiEvent.SelectProject(project)) },
      onCreateProject = { name, branch, image ->
        onEvent(MainUiEvent.CreateProject(name, branch, image))
      },
      onRenameProject = { id, newName -> onEvent(MainUiEvent.RenameProject(id, newName)) },
      onDeleteProject = { id -> onEvent(MainUiEvent.DeleteProject(id)) },
      onDismiss = { onEvent(MainUiEvent.SetProjectSwitcherOpen(false)) },
    )
  }

  if (uiState.isSandboxConfigOpen) {
    SandboxConnectionSheet(
      currentState = uiState.sandboxConnectionState,
      initialEndpointUrl = uiState.sandboxEndpointUrl,
      hasBoundSandboxToken = uiState.hasBoundSandboxToken,
      onConnectRemote = { url, token ->
        onEvent(MainUiEvent.ConnectRemoteSandbox(url, token))
      },
      onUseSimulated = { onEvent(MainUiEvent.SwitchToSimulatedSandbox) },
      onDisconnect = { onEvent(MainUiEvent.DisconnectSandbox) },
      onDismiss = { onEvent(MainUiEvent.SetSandboxConfigOpen(false)) },
    )
  }

  if (uiState.isMarketSheetOpen) {
    MarketTelemetrySheet(
      snapshot = uiState.marketTelemetry,
      onStartReplay = { onEvent(MainUiEvent.StartMarketReplay) },
      onPauseStream = { onEvent(MainUiEvent.PauseMarketStream) },
      onInjectBurst = { onEvent(MainUiEvent.InjectMarketBurst(500)) },
      onDismiss = { onEvent(MainUiEvent.SetMarketSheetOpen(false)) },
    )
  }

  val pendingTool = uiState.selectedToolForApproval
  if (pendingTool != null) {
    DiffApprovalSheet(
      toolCall = pendingTool,
      onResolveDecision = { decision ->
        onEvent(MainUiEvent.SubmitHitlDecision(toolCallId = pendingTool.id, decision = decision))
      },
      onDismiss = { onEvent(MainUiEvent.OpenToolApproval(null)) },
    )
  }

  val selectedSlot = uiState.selectedKeySlot
  if (selectedSlot != null) {
    KeySlotEditorSheet(
      slot = selectedSlot,
      onSaveKey = { alias, secret -> onEvent(MainUiEvent.StoreByokKey(alias, secret)) },
      onRevokeKey = { alias -> onEvent(MainUiEvent.RevokeByokKey(alias)) },
      onDismiss = { onEvent(MainUiEvent.SelectKeySlot(null)) },
    )
  }

  if (uiState.isGitRepoSheetOpen) {
    GitHubRepoPickerSheet(
      repos = uiState.gitHubRepos,
      isLoading = uiState.isLoadingRepos,
      onRefresh = { onEvent(MainUiEvent.RefreshGitHubRepos) },
      onPullRepo = { repo, branch -> onEvent(MainUiEvent.PullGitHubRepo(repo, branch)) },
      onDismiss = { onEvent(MainUiEvent.SetGitRepoSheetOpen(false)) },
    )
  }

  if (uiState.isBranchPrSheetOpen) {
    GitHubBranchPrSheet(
      gitSyncState = uiState.gitSyncState,
      isDraftingPrWithAi = uiState.isDraftingPrWithAi,
      lastAiPrDraft = uiState.lastAiPrDraft,
      onRefresh = { onEvent(MainUiEvent.RefreshBranchesAndPulls) },
      onCreateBranch = { newBranch, source ->
        onEvent(MainUiEvent.CreateGitBranch(newBranch, source))
      },
      onSwitchBranch = { branch ->
        onEvent(MainUiEvent.SwitchGitBranch(branch))
      },
      onCreatePullRequest = { title, body, head, base, isDraft ->
        onEvent(MainUiEvent.CreateGitPullRequest(title, body, head, base, isDraft))
      },
      onDraftPrWithAi = { head, base ->
        onEvent(MainUiEvent.DraftPrWithAi(head, base))
      },
      onDismiss = { onEvent(MainUiEvent.SetBranchPrSheetOpen(false)) },
    )
  }
}

@Composable
private fun ShellTopBar(
  uiState: MainUiState,
  isDarkActive: Boolean,
  onOpenDrawer: () -> Unit,
  onOpenProjectSwitcher: () -> Unit,
  onToggleTheme: () -> Unit,
  onOpenMarketSheet: () -> Unit,
  onOpenPendingApproval: () -> Unit,
  onOpenBranchPrSheet: () -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 50.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier.weight(1f),
        ) {
          IconButton(
            onClick = onOpenDrawer,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("sidebar_menu_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Menu,
              contentDescription = stringResource(R.string.cd_open_drawer),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }

          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.weight(1f, fill = false)
                .minimumInteractiveComponentSize()
                .testTag("project_switcher_button")
                .clickable(onClick = onOpenProjectSwitcher),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                  text = uiState.activeProject.name,
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = uiState.activeProject.branch,
                  style = ShellCodeTextStyles.toolBadge,
                  color = ShellTheme.colors.secondaryText,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Spacer(modifier = Modifier.width(4.dp))
              Icon(
                imageVector = Icons.Outlined.KeyboardArrowDown,
                contentDescription = stringResource(R.string.cd_switch_project),
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp),
              )
            }
          }
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          if (uiState.gitSyncState.boundRepoFullName != null) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .testTag("top_bar_branch_button")
                  .clickable(onClick = onOpenBranchPrSheet),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.CallSplit,
                  contentDescription = "Manage branches and pull requests",
                  tint = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = uiState.gitSyncState.branch,
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }

          if (uiState.pendingApprovalCount > 0) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .testTag("pending_approvals_button")
                  .clickable(onClick = onOpenPendingApproval),
            ) {
              Text(
                text = "${uiState.pendingApprovalCount} HITL",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.dangerAccent,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
              )
            }
          }

          IconButton(
            onClick = onToggleTheme,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("theme_toggle_button"),
          ) {
            Icon(
              imageVector =
                if (isDarkActive) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
              contentDescription = stringResource(R.string.cd_toggle_theme),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      if (uiState.isMarketTelemetryEnabled) {
        MarketTelemetryStrip(
          snapshot = uiState.marketTelemetry,
          onClick = onOpenMarketSheet,
        )
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      }
    }
  }
}

@Composable
private fun MarketTelemetryStrip(
  snapshot: MarketTelemetrySnapshot,
  onClick: () -> Unit,
) {
  val leadTick = snapshot.latestBySymbol["BTC-USD"] ?: snapshot.latestBySymbol.values.firstOrNull()
  val tickerSummary =
    if (leadTick != null) {
      "${leadTick.symbol} ${String.format(Locale.US, "%.2f", leadTick.price)}"
    } else {
      "FEED STANDBY"
    }

  Row(
    modifier =
      Modifier.fillMaxWidth()
        .clickable(onClick = onClick)
        .testTag("market_telemetry_strip")
        .padding(horizontal = 16.dp, vertical = 6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.AutoMirrored.Outlined.ShowChart,
        contentDescription = "Open market telemetry stream",
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(14.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = tickerSummary,
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }

    Text(
      text =
        "${snapshot.mode.name} · ${snapshot.totalIngested} IN / ${snapshot.droppedOrConflated} DROP",
      style = ShellCodeTextStyles.toolBadge,
      color = ShellTheme.colors.secondaryText,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
private fun ShellBottomBar(
  activeTab: WorkspaceTab,
  onSelectTab: (WorkspaceTab) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    NavigationBar(
      containerColor = MaterialTheme.colorScheme.surface,
      contentColor = MaterialTheme.colorScheme.onSurface,
      tonalElevation = 0.dp,
      windowInsets = NavigationBarDefaults.windowInsets,
      modifier = Modifier.testTag("shell_bottom_bar"),
    ) {
      WorkspaceTab.entries.forEach { tab ->
        val selected = tab == activeTab
        val icon =
          when (tab) {
            WorkspaceTab.AGENT -> if (selected) Icons.Filled.Code else Icons.Outlined.Code
            WorkspaceTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
            WorkspaceTab.TERMINAL ->
              if (selected) Icons.Filled.Terminal else Icons.Outlined.Terminal
          }
        NavigationBarItem(
          selected = selected,
          onClick = { onSelectTab(tab) },
          icon = {
            Icon(
              imageVector = icon,
              contentDescription = tab.label,
            )
          },
          label = {
            Text(
              text = tab.label,
              style = MaterialTheme.typography.labelSmall,
            )
          },
          colors =
            NavigationBarItemDefaults.colors(
              selectedIconColor = MaterialTheme.colorScheme.onPrimary,
              selectedTextColor = MaterialTheme.colorScheme.onSurface,
              indicatorColor = MaterialTheme.colorScheme.primary,
              unselectedIconColor = ShellTheme.colors.secondaryText,
              unselectedTextColor = ShellTheme.colors.secondaryText,
              disabledIconColor = Color.Transparent,
              disabledTextColor = Color.Transparent,
            ),
          modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
        )
      }
    }
  }
}

@Composable
private fun ShellNavigationRail(
  activeTab: WorkspaceTab,
  onSelectTab: (WorkspaceTab) -> Unit,
) {
  NavigationRail(
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    windowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start),
    modifier = Modifier.testTag("shell_navigation_rail"),
  ) {
    WorkspaceTab.entries.forEach { tab ->
      val selected = tab == activeTab
      val icon =
        when (tab) {
          WorkspaceTab.AGENT -> if (selected) Icons.Filled.Code else Icons.Outlined.Code
          WorkspaceTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
          WorkspaceTab.TERMINAL ->
            if (selected) Icons.Filled.Terminal else Icons.Outlined.Terminal
        }
      NavigationRailItem(
        selected = selected,
        onClick = { onSelectTab(tab) },
        icon = {
          Icon(
            imageVector = icon,
            contentDescription = tab.label,
          )
        },
        label = {
          Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall,
          )
        },
        colors =
          NavigationRailItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
            selectedTextColor = MaterialTheme.colorScheme.onSurface,
            indicatorColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = ShellTheme.colors.secondaryText,
            unselectedTextColor = ShellTheme.colors.secondaryText,
            disabledIconColor = Color.Transparent,
            disabledTextColor = Color.Transparent,
          ),
        modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}"),
      )
    }
  }
}
