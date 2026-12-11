package com.shellpilot.app.presentation.shell

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.shellpilot.app.R
import com.shellpilot.app.data.browser.BrowserControllerService
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.MarketTelemetrySnapshot
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.components.AgentWorkspacePane
import com.shellpilot.app.presentation.shell.components.BrowserPane
import com.shellpilot.app.presentation.shell.components.DiffApprovalSheet
import com.shellpilot.app.presentation.shell.components.ChatInputSandboxSelector
import com.shellpilot.app.presentation.shell.components.FileEditorScreen
import com.shellpilot.app.presentation.shell.components.GitWorkspacePane
import com.shellpilot.app.presentation.shell.components.IdeWorkspacePane
import com.shellpilot.app.presentation.shell.components.NotesPane
import com.shellpilot.app.presentation.shell.components.ThemesScreen
import com.shellpilot.app.ui.theme.findThemeById
import com.shellpilot.app.presentation.shell.components.FileExplorerPane
import com.shellpilot.app.presentation.shell.components.FilesBreadcrumbHeader
import com.shellpilot.app.presentation.shell.components.GitHubBranchPrSheet
import com.shellpilot.app.presentation.shell.components.GitHubRepoPickerSheet
import com.shellpilot.app.presentation.shell.components.GitHubWorkspaceHubSheet
import com.shellpilot.app.presentation.shell.components.DraggableJarvisFloatingHud
import com.shellpilot.app.presentation.shell.components.JarvisChatOverlay
import com.shellpilot.app.presentation.shell.components.KeySlotEditorSheet
import com.shellpilot.app.presentation.shell.components.LivePreviewModalDialog
import com.shellpilot.app.presentation.shell.components.LivePreviewPaneContent
import com.shellpilot.app.presentation.shell.components.MarketTelemetrySheet
import com.shellpilot.app.presentation.shell.components.PagesSwitcherOverlay
import com.shellpilot.app.presentation.shell.components.ProjectSwitcherSheet
import com.shellpilot.app.presentation.shell.components.SandboxConnectionSheet
import com.shellpilot.app.presentation.shell.components.SettingsScreen
import com.shellpilot.app.presentation.shell.components.SidebarDrawerContent
import com.shellpilot.app.presentation.shell.components.AgentMetricsDashboardScreen
import com.shellpilot.app.presentation.shell.components.AnimatedAgentIndicator
import com.shellpilot.app.presentation.shell.components.SwitcherPageId
import com.shellpilot.app.presentation.shell.components.TerminalPane
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.presentation.shell.NotificationTone
import com.shellpilot.app.presentation.shell.components.FloatingNotificationHost
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun MainScreen(
  uiState: MainUiState,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
  browserController: BrowserControllerService? = null,
) {
  val activeThemeSpec = remember(uiState.themeId) { findThemeById(uiState.themeId) }
  ShellPilotTheme(
    activeTheme = activeThemeSpec,
    darkTheme = activeThemeSpec.mode == "dark",
    accentPreset = uiState.accentPreset,
    fontScale = uiState.fontScale,
  ) {
  val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
  val scope = rememberCoroutineScope()
  var isPagesSwitcherOpen by remember { mutableStateOf(false) }
  var allowWorkspaceCreationInSwitcher by remember { mutableStateOf(false) }
  var pageOrder by remember { mutableStateOf<List<SwitcherPageId>>(SwitcherPageId.entries.toList()) }
  var isCreateFileDialogOpen by remember { mutableStateOf(false) }
  var isCreateDirDialogOpen by remember { mutableStateOf(false) }
  val comingSoonMessage = stringResource(R.string.pages_coming_soon)
  val context = LocalContext.current

  LaunchedEffect(uiState.pendingVercelOAuthUrl) {
    val authUrl = uiState.pendingVercelOAuthUrl ?: return@LaunchedEffect
    try {
      CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(authUrl))
    } catch (_: ActivityNotFoundException) {
      onEvent(
        MainUiEvent.ShowNotification(
          "No browser available for Vercel OAuth; connect with a personal token instead.",
          NotificationTone.ERROR,
        )
      )
    } finally {
      onEvent(MainUiEvent.ClearVercelOAuthUrl)
    }
  }

  BackHandler(enabled = uiState.isAgentMetricsDashboardOpen && !uiState.isSettingsOpen) {
    onEvent(MainUiEvent.SetAgentMetricsDashboardOpen(false))
  }

  BackHandler(enabled = isPagesSwitcherOpen && !uiState.isSettingsOpen) {
    isPagesSwitcherOpen = false
  }

  BackHandler(enabled = drawerState.isOpen && !uiState.isSettingsOpen && !isPagesSwitcherOpen) {
    scope.launch { drawerState.close() }
  }

  BackHandler(enabled = uiState.isPreviewViewerOpen && !uiState.isSettingsOpen) {
    onEvent(MainUiEvent.CloseLivePreview)
  }

  BackHandler(
    enabled = uiState.isJarvisChatOpen && !uiState.isSettingsOpen && !uiState.isThemesPickerOpen
  ) {
    onEvent(MainUiEvent.SetJarvisChatOpen(false))
  }

  BackHandler(
    enabled =
      !drawerState.isOpen &&
        !isPagesSwitcherOpen &&
        !uiState.isSettingsOpen &&
        !uiState.isPreviewViewerOpen &&
        !uiState.isJarvisChatOpen &&
        uiState.activeTab == WorkspaceTab.FILES &&
        uiState.selectedFilePreview == null &&
        uiState.currentDirectory.isNotEmpty()
  ) {
    onEvent(MainUiEvent.NavigateDirectoryUp)
  }

  BackHandler(
    enabled =
      !drawerState.isOpen &&
        !isPagesSwitcherOpen &&
        !uiState.isSettingsOpen &&
        !uiState.isPreviewViewerOpen &&
        !uiState.isJarvisChatOpen &&
        (uiState.activeTab != WorkspaceTab.FILES ||
          (uiState.selectedFilePreview == null && uiState.currentDirectory.isEmpty())) &&
        uiState.activeTab != WorkspaceTab.AGENT
  ) {
    onEvent(MainUiEvent.SelectTab(WorkspaceTab.AGENT))
  }

  val openFirstPendingApproval = {
    val firstPending =
      uiState.messages
        .flatMap { it.toolCalls }
        .firstOrNull {
          it.requiresHitlApproval &&
            it.approvalStatus == ApprovalStatus.PENDING_APPROVAL &&
            (it !is AgentToolCall.Extension || it.connectorId == null)
        }
    if (firstPending != null) {
      onEvent(MainUiEvent.OpenToolApproval(firstPending))
    }
  }

  val isAgentSidebarEnabled =
    uiState.activeTab == WorkspaceTab.AGENT &&
      !uiState.isSettingsOpen &&
      !uiState.isThemesPickerOpen &&
      !uiState.isAgentMetricsDashboardOpen &&
      !isPagesSwitcherOpen &&
      !uiState.isPreviewViewerOpen &&
      !uiState.isJarvisChatOpen

  LaunchedEffect(isAgentSidebarEnabled) {
    if (!isAgentSidebarEnabled && drawerState.isOpen) {
      drawerState.close()
    }
  }

  ModalNavigationDrawer(
    drawerState = drawerState,
    gesturesEnabled = isAgentSidebarEnabled,
    drawerContent = {
      SidebarDrawerContent(
        projects = uiState.projects,
        activeProjectId = uiState.activeProject.id,
        accountProfile = uiState.accountProfile,
        onSelectWorkspace = { project ->
          onEvent(MainUiEvent.SelectProject(project))
          onEvent(MainUiEvent.SelectTab(WorkspaceTab.AGENT))
          scope.launch { drawerState.close() }
        },
        onCreateWorkspace = {
          allowWorkspaceCreationInSwitcher = true
          onEvent(MainUiEvent.SetProjectSwitcherOpen(true))
          scope.launch { drawerState.close() }
        },
        onOpenSettings = {
          scope.launch { drawerState.close() }
          onEvent(MainUiEvent.OpenSettings(null))
        },
        onCloseDrawer = { scope.launch { drawerState.close() } },
        onOpenThemes = {
          scope.launch { drawerState.close() }
          onEvent(MainUiEvent.OpenThemesPicker)
        },
        onOpenPagesSwitcher = {
          scope.launch { drawerState.close() }
          isPagesSwitcherOpen = true
        },
        onOpenWorkspaceSwitcher = {
          allowWorkspaceCreationInSwitcher = true
          scope.launch { drawerState.close() }
          onEvent(MainUiEvent.SetProjectSwitcherOpen(true))
        },
      )
    },
    modifier = modifier.fillMaxSize(),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (uiState.isSettingsOpen) {
        SettingsScreen(
          uiState = uiState,
          onEvent = onEvent,
        )
      } else if (uiState.isAgentMetricsDashboardOpen) {
        AgentMetricsDashboardScreen(
          uiState = uiState,
          onEvent = onEvent,
          onBack = { onEvent(MainUiEvent.SetAgentMetricsDashboardOpen(false)) },
        )
    } else if (uiState.isThemesPickerOpen) {
      ThemesScreen(
        activeThemeId = uiState.themeId,
        onPreviewTheme = { onEvent(MainUiEvent.PreviewTheme(it)) },
        onDone = { onEvent(MainUiEvent.CommitThemeSelection) },
        onCancel = { onEvent(MainUiEvent.CancelThemesPicker) },
      )
    } else if (uiState.activeTab == WorkspaceTab.FILES && uiState.selectedFilePreview != null) {
      FileEditorScreen(
        preview = uiState.selectedFilePreview,
        recentFiles = uiState.recentIdeFiles,
        onSelectRecentFile = { path -> onEvent(MainUiEvent.OpenIdeFile(path)) },
        onBack = { onEvent(MainUiEvent.CloseFilePreview) },
        onSaveFile = { path, content -> onEvent(MainUiEvent.SaveWorkspaceFile(path, content)) },
        onRenameFile = { oldPath, newPath ->
          onEvent(MainUiEvent.RenameWorkspaceFile(oldPath, newPath))
        },
        onDeleteFile = { path -> onEvent(MainUiEvent.DeleteWorkspaceFile(path)) },
      )
    } else {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 600.dp
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val usesStandaloneHeader =
          uiState.activeTab == WorkspaceTab.IDE ||
            uiState.activeTab == WorkspaceTab.BROWSER ||
            uiState.activeTab == WorkspaceTab.NOTES

        Scaffold(
          modifier = Modifier.fillMaxSize(),
          containerColor = MaterialTheme.colorScheme.background,
          contentColor = MaterialTheme.colorScheme.onBackground,
          contentWindowInsets = WindowInsets(0, 0, 0, 0),
          topBar = {
            if (!usesStandaloneHeader) {
              ShellTopBar(
                uiState = uiState,
                onOpenDrawer = { scope.launch { drawerState.open() } },
                onOpenProjectSwitcher = {
                  allowWorkspaceCreationInSwitcher = false
                  onEvent(MainUiEvent.SetProjectSwitcherOpen(true))
                },
                onStartNewChat = { onEvent(MainUiEvent.StartNewChat) },
                onOpenAgentDashboard = { onEvent(MainUiEvent.SetAgentMetricsDashboardOpen(true)) },
                onOpenMarketSheet = { onEvent(MainUiEvent.SetMarketSheetOpen(true)) },
                onOpenPendingApproval = openFirstPendingApproval,
                onNavigateFilesUp = { onEvent(MainUiEvent.NavigateDirectoryUp) },
                onNavigateFilesDir = { path -> onEvent(MainUiEvent.SetCurrentDirectory(path)) },
                onOpenCreateFileDialog = { isCreateFileDialogOpen = true },
                onOpenCreateDirDialog = { isCreateDirDialogOpen = true },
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
                  Modifier.fillMaxSize().then(
                    if (uiState.activeTab == WorkspaceTab.BROWSER) Modifier
                    else Modifier.widthIn(max = if (isWideLayout) 1040.dp else 760.dp)
                  ),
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
                        chats = uiState.chats,
                        activeChatId = uiState.activeChatId,
                        workspaceId = uiState.activeProject.id,
                        onSelectChat = { onEvent(MainUiEvent.SelectChat(it)) },
                        pendingApprovalCount = uiState.pendingApprovalCount,
                        llmConfig = uiState.llmConfig,
                        providerConfigs = uiState.providerConfigs,
                        chatModelSelection = uiState.chatModelSelection,
                        routingPreference = uiState.routingPreference,
                        isActiveLlmConfigured = uiState.isActiveLlmConfigured,
                        onSubmitPrompt = { prompt, webSearchEnabled ->
                          onEvent(MainUiEvent.SubmitAgentPrompt(prompt, webSearchEnabled))
                        },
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
                        onSelectRoutingPreference = { preference ->
                          onEvent(MainUiEvent.SetRoutingPreference(preference))
                        },
                        isAutoPingingModels = uiState.isAutoPingingModels,
                        onPingAllReadyModels = {
                          onEvent(MainUiEvent.PingAllReadyModels(alwaysFreeOnly = false, forceAll = true))
                        },
                        onSwitchToFastestFreeModel = {
                          onEvent(MainUiEvent.SwitchToFastestFreeModel(alwaysFreeOnly = true))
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
                        onOpenFilesWorkspace = { onEvent(MainUiEvent.SelectTab(WorkspaceTab.FILES)) },
                        agentMode = uiState.agentMode,
                        onSelectAgentMode = { onEvent(MainUiEvent.SetAgentMode(it)) },
                        agentEffort = uiState.agentEffort,
                        onSelectAgentEffort = { onEvent(MainUiEvent.SetAgentEffort(it)) },
                        isThinkingEnabled = uiState.isThinkingEnabled,
                        onToggleThinking = { onEvent(MainUiEvent.SetThinkingEnabled(it)) },
                        onToggleApprovalMode = { allowAll ->
                          onEvent(MainUiEvent.SetSessionAutoAllow(allowAll))
                        },
                        onSelectPermissionPolicy = { policy ->
                          when (policy) {
                            com.shellpilot.app.domain.model.AgentPermissionPolicy.ALWAYS_ASK -> {
                              if (uiState.isSessionAutoAllowEnabled) {
                                onEvent(MainUiEvent.SetSessionAutoAllow(false))
                              }
                              if (uiState.isAlwaysAllowEnabled) {
                                onEvent(MainUiEvent.SetAlwaysAllow(false))
                              }
                            }
                            com.shellpilot.app.domain.model.AgentPermissionPolicy.ALLOW_SESSION -> {
                              if (uiState.isAlwaysAllowEnabled) {
                                onEvent(MainUiEvent.SetAlwaysAllow(false))
                              }
                              onEvent(MainUiEvent.SetSessionAutoAllow(true))
                            }
                            com.shellpilot.app.domain.model.AgentPermissionPolicy.ALWAYS_ALLOW -> {
                              onEvent(MainUiEvent.SetAlwaysAllow(true))
                            }
                          }
                        },
                        pendingExternalPreviewUrl = uiState.pendingExternalPreviewUrl,
                        onClearPendingExternalPreview = {
                          onEvent(MainUiEvent.ClearPendingExternalPreview)
                        },
                        onRegenerateReply = { msgId ->
                          onEvent(MainUiEvent.RegenerateAgentReply(msgId))
                        },
                        latestCheckpoint = uiState.latestCheckpoint,
                        onRollbackCheckpoint = {
                          onEvent(MainUiEvent.RollbackAgentCheckpoint)
                        },
                        connectors = uiState.connectors,
                        onSubmitConnectorApproval = { requestId, toolCallId, scope ->
                          onEvent(MainUiEvent.SubmitConnectorApproval(requestId, toolCallId, scope))
                        },
                        onQuickSetupInstallConnector = { connectorId ->
                          onEvent(MainUiEvent.QuickSetupInstallConnector(connectorId))
                        },
                        onQuickSetupSaveConnectorEnv = { connectorId, envVars ->
                          onEvent(MainUiEvent.QuickSetupSaveConnectorEnv(connectorId, envVars))
                        },
                        onOpenConnectorsSettings = {
                          onEvent(MainUiEvent.OpenSettings(SettingsSection.CONNECTORS))
                        },
                        onOpenGitHubHub = { initialTab ->
                          onEvent(MainUiEvent.SetGitHubWorkspaceHubOpen(open = true, initialTab = initialTab))
                        },
                        onCreateUntitledWorkspace = {
                          onEvent(MainUiEvent.CreateUntitledWorkspace)
                        },
                        projectName = uiState.activeProject.name,
                        projectBranch = uiState.activeProject.branch,
                        userName = uiState.accountProfile.username.takeIf { it.isNotBlank() } ?: "Developer",
                      )

                    WorkspaceTab.FILES ->
                      FileExplorerPane(
                        project = uiState.activeProject,
                        nodes = uiState.fileNodes,
                        currentDirectory = uiState.currentDirectory,
                        explicitFolders = uiState.explicitFolders,
                        selectedPreview = uiState.selectedFilePreview,
                        fileActionError = uiState.fileActionError,
                        onNavigateDirectory = { path ->
                          onEvent(MainUiEvent.SetCurrentDirectory(path))
                        },
                        onNavigateUp = { onEvent(MainUiEvent.NavigateDirectoryUp) },
                        onSelectFile = { node -> onEvent(MainUiEvent.OpenFilePreview(node)) },
                        onClosePreview = { onEvent(MainUiEvent.CloseFilePreview) },
                        onCreateFile = { path, content ->
                          onEvent(MainUiEvent.CreateWorkspaceFile(path, content))
                        },
                        onSaveFile = { path, content ->
                          onEvent(MainUiEvent.SaveWorkspaceFile(path, content))
                        },
                        onCreateDir = { path -> onEvent(MainUiEvent.CreateWorkspaceDir(path)) },
                        onRenameFile = { oldPath, newPath ->
                          onEvent(MainUiEvent.RenameWorkspaceFile(oldPath, newPath))
                        },
                        onDeleteFile = { path -> onEvent(MainUiEvent.DeleteWorkspaceFile(path)) },
                        onClearError = { onEvent(MainUiEvent.ClearFileActionError) },
                        showCreateFileDialog = isCreateFileDialogOpen,
                        onOpenCreateFileDialog = { isCreateFileDialogOpen = true },
                        onDismissCreateFileDialog = { isCreateFileDialogOpen = false },
                        showCreateDirDialog = isCreateDirDialogOpen,
                        onOpenCreateDirDialog = { isCreateDirDialogOpen = true },
                        onDismissCreateDirDialog = { isCreateDirDialogOpen = false },
                        showTopHeaderBar = false,
                      )

                    WorkspaceTab.TERMINAL ->
                      TerminalPane(
                        project = uiState.activeProject,
                        commandHistory = uiState.commandHistory,
                        isPtyActive = uiState.isPtyActive,
                        lines = uiState.terminalLines,
                        onRunCommand = { cmd -> onEvent(MainUiEvent.RunTerminalCommand(cmd)) },
                        onSendRawInput = { raw -> onEvent(MainUiEvent.SendTerminalRawInput(raw)) },
                        onTogglePtySession = { onEvent(MainUiEvent.TogglePtySession) },
                        onResizePty = { cols, rows ->
                          onEvent(MainUiEvent.ResizeTerminalPty(cols, rows))
                        },
                        onSendInterrupt = { onEvent(MainUiEvent.SendTerminalInterrupt) },
                        prootEnvironment = uiState.prootEnvironment,
                      )

                    WorkspaceTab.IDE ->
                      IdeWorkspacePane(
                        project = uiState.activeProject,
                        selectedPreview = uiState.selectedFilePreview,
                        recentFiles = uiState.recentIdeFiles,
                        workspaceNodes = uiState.fileNodes,
                        onSelectFilePath = { path -> onEvent(MainUiEvent.OpenIdeFile(path)) },
                        onCloseFilePreview = { onEvent(MainUiEvent.CloseFilePreview) },
                        onOpenFilesExplorer = { onEvent(MainUiEvent.SelectTab(WorkspaceTab.FILES)) },
                        onCreateFile = { path, content ->
                          onEvent(MainUiEvent.CreateWorkspaceFile(path, content))
                        },
                        onSaveFile = { path, content ->
                          onEvent(MainUiEvent.SaveWorkspaceFile(path, content))
                        },
                        onRenameFile = { oldPath, newPath ->
                          onEvent(MainUiEvent.RenameWorkspaceFile(oldPath, newPath))
                        },
                        onDeleteFile = { path -> onEvent(MainUiEvent.DeleteWorkspaceFile(path)) },
                      )

                    WorkspaceTab.BROWSER ->
                      BrowserPane(
                        browserState = uiState.browserState,
                        activePreviewUrl = uiState.livePreviewState.fullPreviewUrl.takeIf { it.isNotBlank() },
                        onNavigate = { urlOrQuery, tabId ->
                          onEvent(MainUiEvent.BrowserNavigate(urlOrQuery, tabId))
                        },
                        onReload = { tabId -> onEvent(MainUiEvent.BrowserReload(tabId)) },
                        onToggleDesktopMode = { enabled, tabId ->
                          onEvent(MainUiEvent.BrowserSetDesktopMode(enabled, tabId))
                        },
                        onNewTab = { initialUrl, switchToTab ->
                          onEvent(MainUiEvent.BrowserNewTab(initialUrl, switchToTab))
                        },
                        onSelectTab = { tabId -> onEvent(MainUiEvent.BrowserSelectTab(tabId)) },
                        onCloseTab = { tabId -> onEvent(MainUiEvent.BrowserCloseTab(tabId)) },
                        onCloseAllTabs = { onEvent(MainUiEvent.BrowserCloseAllTabs) },
                        onSetTabSwitcherOpen = { open ->
                          onEvent(MainUiEvent.BrowserSetTabSwitcherOpen(open))
                        },
                        onNavigationMetaChanged = { tabId, currentUrl, pageTitle, isLoading, progress, canGoBack, canGoForward, navErr ->
                          onEvent(
                            MainUiEvent.BrowserUpdateNavigationMeta(
                              tabId = tabId,
                              currentUrl = currentUrl,
                              pageTitle = pageTitle,
                              isLoading = isLoading,
                              progress = progress,
                              canGoBack = canGoBack,
                              canGoForward = canGoForward,
                              navigationError = navErr,
                            )
                          )
                        },
                        onSecurityWarning = { warning, tabId ->
                          onEvent(MainUiEvent.BrowserSecurityWarning(warning, tabId))
                        },
                        browserController = browserController,
                      )

                    WorkspaceTab.GIT ->
                      GitWorkspacePane(
                        project = uiState.activeProject,
                        gitSyncState = uiState.gitSyncState,
                        gitHubAuthState = uiState.gitHubAuthState,
                        onRefreshStatus = { onEvent(MainUiEvent.RefreshGitStatus) },
                        onInitRepo = { defaultBranch ->
                          onEvent(MainUiEvent.GitInitRepository(defaultBranch))
                        },
                        onConfigureRemote = { remoteUrl ->
                          onEvent(MainUiEvent.GitConfigureRemote(remoteUrl))
                        },
                        onSelectDiff = { path, staged ->
                          onEvent(MainUiEvent.GitSelectDiffFile(path, staged))
                        },
                        onClearDiff = { onEvent(MainUiEvent.GitClearDiffSelection) },
                        onStageFile = { path -> onEvent(MainUiEvent.GitStageFile(path)) },
                        onStageAll = { onEvent(MainUiEvent.GitStageAll) },
                        onUnstageFile = { path -> onEvent(MainUiEvent.GitUnstageFile(path)) },
                        onDiscardFile = { path -> onEvent(MainUiEvent.GitDiscardFile(path)) },
                        onCommitChanges = { message, pushAfterCommit ->
                          onEvent(MainUiEvent.GitCommitChanges(message, pushAfterCommit))
                        },
                        onPullChanges = { onEvent(MainUiEvent.GitPullChanges) },
                        onPushChanges = { onEvent(MainUiEvent.GitPushChanges()) },
                        onFetchRemote = { onEvent(MainUiEvent.GitFetchRemote) },
                        onCheckoutBranch = { branchName, createIfMissing ->
                          onEvent(MainUiEvent.GitCheckoutBranch(branchName, createIfMissing))
                        },
                        onOpenGitHubRepoPicker = { onEvent(MainUiEvent.SetGitRepoSheetOpen(true)) },
                        onOpenBranchPrSheet = { onEvent(MainUiEvent.SetBranchPrSheetOpen(true)) },
                      )

                    WorkspaceTab.NOTES ->
                      NotesPane(
                        notes = uiState.notes,
                        selectedNoteId = uiState.selectedNoteId,
                        onSelectNote = { noteId -> onEvent(MainUiEvent.SelectNote(noteId)) },
                        onCreateNote = { title, topic ->
                          onEvent(MainUiEvent.CreateWorkspaceNote(title, topic))
                        },
                        onSaveNote = { updated -> onEvent(MainUiEvent.SaveWorkspaceNote(updated)) },
                        onToggleReadOnly = { noteId ->
                          onEvent(MainUiEvent.ToggleNoteReadOnly(noteId))
                        },
                        onTogglePinned = { noteId ->
                          onEvent(MainUiEvent.ToggleNotePinned(noteId))
                        },
                        onDeleteNote = { noteId ->
                          onEvent(MainUiEvent.DeleteWorkspaceNote(noteId))
                        },
                      )
                  }
                }
              }
            }
          }
        }

        if (!isPagesSwitcherOpen) {
          DraggableFloatingPagesSwitcherButton(
            activeTab = uiState.activeTab,
            hasGitChanges = uiState.gitSyncState.changes.isNotEmpty(),
            xFraction = uiState.floatingSwitcherXFraction,
            yFraction = uiState.floatingSwitcherYFraction,
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            onPositionCommitted = { xFrac, yFrac ->
              onEvent(MainUiEvent.UpdateFloatingButtonPosition(xFrac, yFrac))
            },
            onClick = { isPagesSwitcherOpen = true },
          )
        }

        if (uiState.jarvisConfig.isEnabled && !isPagesSwitcherOpen && !uiState.isJarvisChatOpen) {
          val hasJarvisBadge =
            uiState.pendingApprovalCount > 0 ||
              uiState.loopState is AgentLoopState.AwaitingConnectorApproval ||
              uiState.appUpdateState.isUpdateAvailable
          DraggableJarvisFloatingHud(
            jarvisState = uiState.jarvisState,
            xFraction = uiState.jarvisConfig.hudXFraction,
            yFraction = uiState.jarvisConfig.hudYFraction,
            containerWidthPx = containerWidthPx,
            containerHeightPx = containerHeightPx,
            onPositionCommitted = { xFrac, yFrac ->
              onEvent(MainUiEvent.UpdateJarvisHudPosition(xFrac, yFrac))
            },
            onClick = { onEvent(MainUiEvent.SetJarvisChatOpen(true)) },
            backgroundListeningEnabled =
              uiState.jarvisConfig.backgroundListeningEnabled && uiState.jarvisConfig.wakeWordEnabled,
            hasAlertBadge = hasJarvisBadge,
          )
        }

        JarvisChatOverlay(
          isOpen = uiState.isJarvisChatOpen,
          jarvisState = uiState.jarvisState,
          messages = uiState.jarvisMessages,
          voiceOutputEnabled = uiState.jarvisConfig.voiceOutputEnabled,
          liveTranscript = uiState.jarvisLiveTranscript,
          voiceError = uiState.jarvisVoiceError,
          onClose = { onEvent(MainUiEvent.SetJarvisChatOpen(false)) },
          onSendQuery = { query -> onEvent(MainUiEvent.SendJarvisQuery(query)) },
          onToggleVoiceInput = { onEvent(MainUiEvent.ToggleJarvisVoiceInput) },
          onToggleVoiceOutput = { enabled ->
            onEvent(
              MainUiEvent.UpdateJarvisConfig(
                uiState.jarvisConfig.copy(voiceOutputEnabled = enabled)
              )
            )
          },
          onReplayAudio = { messageId ->
            onEvent(MainUiEvent.ReplayJarvisMessageAudio(messageId))
          },
          onResolveApproval = { messageId, approve ->
            onEvent(MainUiEvent.ResolveJarvisApproval(messageId, approve))
          },
          onPermissionDenied = {
            onEvent(
              MainUiEvent.SetJarvisVoiceError(
                "Microphone permission is required for voice input."
              )
            )
          },
          activeModelLabel =
            uiState.jarvisConfig.resolveModelSelection(uiState.providerConfigs).displayLabel(),
          backgroundListeningEnabled =
            uiState.jarvisConfig.backgroundListeningEnabled && uiState.jarvisConfig.wakeWordEnabled,
        )

        AnimatedVisibility(
          visible = isPagesSwitcherOpen,
          enter = fadeIn(animationSpec = tween(180)),
          exit = fadeOut(animationSpec = tween(150)),
        ) {
          PagesSwitcherOverlay(
            uiState = uiState,
            pageOrder = pageOrder,
            onReorderPages = { pageOrder = it },
            onSelectActiveTab = { tab ->
              onEvent(MainUiEvent.SelectTab(tab))
              isPagesSwitcherOpen = false
            },
            onUnavailablePageClick = {
              onEvent(MainUiEvent.ShowNotification(comingSoonMessage, NotificationTone.INFO))
            },
            onClose = { isPagesSwitcherOpen = false },
          )
        }
      }
    }

    FloatingNotificationHost(
      notification = uiState.activeNotification,
      onDismiss = { onEvent(MainUiEvent.DismissNotification(it)) },
      modifier = Modifier.align(Alignment.TopCenter),
    )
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
      allowCreateProject = allowWorkspaceCreationInSwitcher,
      onOpenGitHubHub = {
        onEvent(MainUiEvent.SetGitHubWorkspaceHubOpen(open = true, initialTab = 0))
      },
      onDismiss = {
        allowWorkspaceCreationInSwitcher = false
        onEvent(MainUiEvent.SetProjectSwitcherOpen(false))
      },
    )
  }

  if (uiState.isGitHubWorkspaceHubOpen) {
    GitHubWorkspaceHubSheet(
      gitHubAuthState = uiState.gitHubAuthState,
      repos = uiState.gitHubRepos,
      isLoadingRepos = uiState.isLoadingRepos,
      isCreatingRepo = uiState.isCreatingGitHubRepo,
      isCloningRepo = uiState.isCloningRepo,
      activeProject = uiState.activeProject,
      initialTab = uiState.gitHubWorkspaceHubInitialTab,
      onEvent = onEvent,
      onDismiss = { onEvent(MainUiEvent.SetGitHubWorkspaceHubOpen(false)) },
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
      vercelConnectorState =
        uiState.externalConnectors.firstOrNull { it.type == ExternalConnectorType.VERCEL },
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
}

@Composable
private fun ShellTopBar(
  uiState: MainUiState,
  onOpenDrawer: () -> Unit,
  onOpenProjectSwitcher: () -> Unit,
  onStartNewChat: () -> Unit,
  onOpenAgentDashboard: () -> Unit,
  onOpenMarketSheet: () -> Unit,
  onOpenPendingApproval: () -> Unit,
  onNavigateFilesUp: () -> Unit,
  onNavigateFilesDir: (String) -> Unit,
  onOpenCreateFileDialog: () -> Unit,
  onOpenCreateDirDialog: () -> Unit,
) {
  val activeTheme = ShellTheme.appTheme

  Surface(
    color = activeTheme.surfaceSolid.copy(alpha = 0.88f),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
      if (uiState.activeTab == WorkspaceTab.FILES) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 52.dp)
              .padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          FilesBreadcrumbHeader(
            currentDirectory = uiState.currentDirectory,
            onNavigateUp = onNavigateFilesUp,
            onNavigateDirectory = onNavigateFilesDir,
            onOpenCreateFile = onOpenCreateFileDialog,
            onOpenCreateDir = onOpenCreateDirDialog,
            modifier = Modifier.weight(1f),
          )
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      } else {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 52.dp)
              .padding(horizontal = 8.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
          ) {
            if (uiState.activeTab == WorkspaceTab.AGENT) {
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
            }

            Surface(
              onClick = onOpenProjectSwitcher,
              shape = RoundedCornerShape(8.dp),
              color = Color.Transparent,
              modifier = Modifier.testTag("top_bar_project_switcher_button"),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
              ) {
                Text(
                  text = uiState.activeProject.name,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = activeTheme.textPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.testTag("top_bar_chat_title"),
                )
                Icon(
                  imageVector = Icons.Outlined.KeyboardArrowDown,
                  contentDescription = stringResource(R.string.cd_switch_project),
                  tint = activeTheme.textSecondary,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            if (uiState.pendingApprovalCount > 0) {
              Surface(
                shape = CircleShape,
                color = activeTheme.surface,
                border = BorderStroke(1.dp, activeTheme.danger),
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
                  color = activeTheme.danger,
                  modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                )
              }
            }

            if (uiState.activeTab == WorkspaceTab.AGENT) {
              AnimatedAgentIndicator(
                loopState = uiState.loopState,
                modifier = Modifier.padding(horizontal = 4.dp),
              )

              val hasUnresponsiveModels =
                uiState.modelHealthSnapshots.values.any {
                  it.isInCooldown || it.isKeyDisabled || it.consecutiveFailures > 0
                } ||
                  uiState.providerConfigs.any { provider ->
                    provider.fetchedModels.any { it.testStatus == ModelTestStatus.FAILED }
                  }
              IconButton(
                onClick = onOpenAgentDashboard,
                modifier =
                  Modifier.minimumInteractiveComponentSize().testTag("open_agent_dashboard_button"),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Outlined.Analytics,
                    contentDescription = stringResource(R.string.cd_ai_analytics_dashboard),
                    tint = activeTheme.textPrimary,
                  )
                  if (hasUnresponsiveModels) {
                    Box(
                      modifier =
                        Modifier.align(Alignment.TopEnd)
                          .size(7.dp)
                          .clip(CircleShape)
                          .background(activeTheme.danger)
                          .testTag("ai_dashboard_alert_dot"),
                    )
                  }
                }
              }

              IconButton(
                onClick = onStartNewChat,
                modifier =
                  Modifier.minimumInteractiveComponentSize().testTag("top_bar_new_chat_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Add,
                  contentDescription = stringResource(R.string.action_new_chat),
                  tint = activeTheme.textPrimary,
                )
              }
            }
          }
        }
      }
      if (uiState.isMarketTelemetryEnabled) {
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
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
private fun DraggableFloatingPagesSwitcherButton(
  activeTab: WorkspaceTab,
  hasGitChanges: Boolean,
  xFraction: Float,
  yFraction: Float,
  containerWidthPx: Float,
  containerHeightPx: Float,
  onPositionCommitted: (xFraction: Float, yFraction: Float) -> Unit,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  val buttonSizeDp = 48.dp
  val buttonSizePx = with(density) { buttonSizeDp.toPx() }
  val marginPx = with(density) { 12.dp.toPx() }
  val topInsetPx = WindowInsets.statusBars.getTop(density).toFloat()
  val bottomInsetPx = WindowInsets.navigationBars.getBottom(density).toFloat()

  val minX = marginPx
  val maxX = (containerWidthPx - buttonSizePx - marginPx).coerceAtLeast(minX)
  val minY = topInsetPx + marginPx
  val maxY = (containerHeightPx - bottomInsetPx - buttonSizePx - marginPx).coerceAtLeast(minY)

  var isDragging by remember { mutableStateOf(false) }
  var offsetX by remember { mutableFloatStateOf(minX + (maxX - minX) * xFraction.coerceIn(0f, 1f)) }
  var offsetY by remember { mutableFloatStateOf(minY + (maxY - minY) * yFraction.coerceIn(0f, 1f)) }

  LaunchedEffect(xFraction, yFraction, minX, maxX, minY, maxY) {
    if (!isDragging) {
      offsetX = (minX + (maxX - minX) * xFraction.coerceIn(0f, 1f)).coerceIn(minX, maxX)
      offsetY = (minY + (maxY - minY) * yFraction.coerceIn(0f, 1f)).coerceIn(minY, maxY)
    }
  }

  val cdOpenPages = stringResource(R.string.cd_open_pages_switcher)
  val activeTheme = ShellTheme.appTheme

  Surface(
    shape = RoundedCornerShape(15.dp),
    color = activeTheme.surfaceSolid.copy(alpha = 0.96f),
    border =
      BorderStroke(
        width = 1.25.dp,
        color =
          if (isDragging) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
      ),
    tonalElevation = 2.dp,
    shadowElevation = 6.dp,
    modifier =
      modifier
        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
        .size(buttonSizeDp)
        .semantics {
          contentDescription = cdOpenPages
          role = Role.Button
          onClick {
            onClick()
            true
          }
        }
        .pointerInput(minX, maxX, minY, maxY) {
          val dragThresholdPx = 6f
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var dragged = false
            var accumDistance = 0f
            while (true) {
              val event = awaitPointerEvent()
              val change = event.changes.firstOrNull() ?: break
              if (!change.pressed) {
                change.consume()
                break
              }
              val delta = change.positionChange()
              accumDistance += delta.getDistance()
              if (!dragged && accumDistance > dragThresholdPx) {
                dragged = true
                isDragging = true
              }
              if (dragged) {
                change.consume()
                offsetX = (offsetX + delta.x).coerceIn(minX, maxX)
                offsetY = (offsetY + delta.y).coerceIn(minY, maxY)
              }
            }
            if (dragged) {
              isDragging = false
              val xFrac = if (maxX > minX) (offsetX - minX) / (maxX - minX) else 1f
              val yFrac = if (maxY > minY) (offsetY - minY) / (maxY - minY) else 0.5f
              onPositionCommitted(xFrac.coerceIn(0f, 1f), yFrac.coerceIn(0f, 1f))
            } else {
              onClick()
            }
          }
        }
        .testTag("pages_switcher_fab"),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
      Box(
        modifier =
          Modifier.size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = Icons.Outlined.Layers,
          contentDescription = cdOpenPages,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(21.dp),
        )
      }
      if (hasGitChanges || activeTab != WorkspaceTab.AGENT) {
        Box(
          modifier =
            Modifier.align(Alignment.TopEnd)
              .padding(top = 6.dp, end = 6.dp)
              .size(7.dp)
              .clip(CircleShape)
              .background(
                if (hasGitChanges) ShellTheme.colors.diffAddedText
                else MaterialTheme.colorScheme.primary
              ),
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
          WorkspaceTab.AGENT ->
            if (selected) Icons.Filled.ChatBubble else Icons.AutoMirrored.Outlined.Chat
          WorkspaceTab.FILES -> if (selected) Icons.Filled.Folder else Icons.Outlined.Folder
          WorkspaceTab.TERMINAL ->
            if (selected) Icons.Filled.Terminal else Icons.Outlined.Terminal
          WorkspaceTab.IDE -> if (selected) Icons.Filled.Code else Icons.Outlined.Code
          WorkspaceTab.GIT -> Icons.AutoMirrored.Outlined.CallSplit
          WorkspaceTab.BROWSER ->
            if (selected) Icons.Filled.Language else Icons.Outlined.Language
          WorkspaceTab.NOTES ->
            if (selected) Icons.Filled.Description else Icons.Outlined.Description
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

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun MainScreenStartPreview() {
  val previewProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/proj-api",
    )
  ShellPilotTheme(darkTheme = true) {
    MainScreen(
      uiState =
        MainUiState(
          activeProject = previewProject,
          projects = listOf(previewProject),
        ),
      onEvent = {},
    )
  }
}
