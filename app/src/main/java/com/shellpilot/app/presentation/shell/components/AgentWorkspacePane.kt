package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.agent.AgentCheckpointSummary
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentPermissionPolicy
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.WorkspaceChatSummary
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.ThemeBackdrop
import kotlinx.coroutines.delay

@Composable
fun AgentWorkspacePane(
  loopState: AgentLoopState,
  isAgentRunning: Boolean,
  messages: List<AgentMessage>,
  chats: List<WorkspaceChatSummary> = emptyList(),
  activeChatId: String? = null,
  workspaceId: String = "",
  onSelectChat: (String) -> Unit = {},
  pendingApprovalCount: Int,
  llmConfig: LlmConfig,
  providerConfigs: List<SavedProviderConfig> = emptyList(),
  chatModelSelection: ChatModelSelection = ChatModelSelection.GlobalAuto,
  routingPreference: RoutingPreference = RoutingPreference.BALANCED,
  isActiveLlmConfigured: Boolean,
  onSubmitPrompt: (String, Boolean) -> Unit,
  onAbortAgent: () -> Unit,
  onClearChat: () -> Unit,
  onOpenKeysVault: () -> Unit,
  onInspectToolCall: (AgentToolCall) -> Unit,
  onInspectPendingHitl: () -> Unit = {},
  onSelectChatModel: (ChatModelSelection) -> Unit = {},
  onSelectRoutingPreference: (RoutingPreference) -> Unit = {},
  isAutoPingingModels: Boolean = false,
  onPingAllReadyModels: () -> Unit = {},
  onSwitchToFastestFreeModel: () -> Unit = {},
  sandboxProviders: List<SavedSandboxProviderConfig> = emptyList(),
  activeSandboxProviderId: String = "docker_local",
  onSelectSandboxProvider: (String) -> Unit = {},
  isSessionAutoAllowEnabled: Boolean = false,
  isAlwaysAllowEnabled: Boolean = false,
  onDisableAutoAllow: () -> Unit = {},
  chatBubbleStyle: ChatBubbleStyle = ChatBubbleStyle.CARD,
  onOpenSandboxSettings: () -> Unit = onOpenKeysVault,
  livePreviewState: LivePreviewState = LivePreviewState(),
  onOpenLivePreview: () -> Unit = {},
  onStartOrResumeLivePreview: () -> Unit = {},
  onStopLivePreview: () -> Unit = {},
  onOpenFilesWorkspace: () -> Unit = {},
  agentMode: AgentMode = AgentMode.BUILD,
  onSelectAgentMode: (AgentMode) -> Unit = {},
  agentEffort: AgentEffort = AgentEffort.MEDIUM,
  onSelectAgentEffort: (AgentEffort) -> Unit = {},
  isThinkingEnabled: Boolean = true,
  onToggleThinking: (Boolean) -> Unit = {},
  onToggleApprovalMode: (Boolean) -> Unit = {},
  onSelectPermissionPolicy: ((AgentPermissionPolicy) -> Unit)? = null,
  pendingExternalPreviewUrl: String? = null,
  onClearPendingExternalPreview: () -> Unit = {},
  onRegenerateReply: (String) -> Unit = {},
  latestCheckpoint: AgentCheckpointSummary? = null,
  onRollbackCheckpoint: () -> Unit = {},
  connectors: List<ConnectorItem> = emptyList(),
  onSubmitConnectorApproval: (String, String, ConnectorApprovalScope) -> Unit = { _, _, _ -> },
  onQuickSetupInstallConnector: (String) -> Unit = {},
  onQuickSetupSaveConnectorEnv: (String, Map<String, String>) -> Unit = { _, _ -> },
  onOpenConnectorsSettings: () -> Unit = {},
  onOpenGitHubHub: ((Int) -> Unit)? = null,
  onCreateUntitledWorkspace: (() -> Unit)? = null,
  projectName: String = "Project",
  projectBranch: String = "main",
  userName: String = "Developer",
  modifier: Modifier = Modifier,
) {
  val listState = remember(workspaceId, activeChatId) { LazyListState() }
  val activeTheme = ShellTheme.appTheme
  val isDark = activeTheme.mode == "dark"
  val context = LocalContext.current
  val visibleMessages =
    remember(messages) {
      messages
        .filterNot { it.id.startsWith("welcome-") || it.id.startsWith("ready-") }
        .distinctBy { it.id }
    }
  val isEmptyChat = visibleMessages.isEmpty() && !isAgentRunning
  var webSearchEnabled by remember(workspaceId) { mutableStateOf(false) }
  val isSearchingWeb =
    (loopState as? AgentLoopState.Thinking)?.detail == "Searching the web..."
  var currentTimeMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
  var wasNearBottom by remember(workspaceId, activeChatId) { mutableStateOf(true) }
  val newestMessageId = visibleMessages.lastOrNull()?.id
  val lastBodyLength = visibleMessages.lastOrNull()?.body?.length ?: 0

  LaunchedEffect(listState) {
    snapshotFlow { listState.firstVisibleItemIndex <= 1 }
      .collect { nearBottom -> wasNearBottom = nearBottom }
  }
  LaunchedEffect(loopState) {
    if (loopState is AgentLoopState.ExecutingTool) {
      while (true) {
        currentTimeMs = System.currentTimeMillis()
        delay(250)
      }
    }
  }

  LaunchedEffect(pendingExternalPreviewUrl) {
    val targetUrl = pendingExternalPreviewUrl
    if (!targetUrl.isNullOrBlank()) {
      launchExternalBrowser(context, targetUrl)
      onClearPendingExternalPreview()
    }
  }

  LaunchedEffect(newestMessageId) {
    if (newestMessageId != null && wasNearBottom && !listState.isScrollInProgress) {
      runCatching { listState.animateScrollToItem(0) }
    }
  }

  LaunchedEffect(lastBodyLength) {
    if (visibleMessages.isNotEmpty() && wasNearBottom && !listState.isScrollInProgress) {
      runCatching { listState.scrollToItem(0) }
    }
  }

  Box(modifier = modifier.fillMaxSize()) {
    ThemeBackdrop(
      scene = activeTheme.scene,
      theme = activeTheme,
      modifier = Modifier.fillMaxSize(),
    )

    Column(modifier = Modifier.fillMaxSize()) {

      if (chats.isNotEmpty()) {
        ChatSwitcherRow(
          chats = chats,
          activeChatId = activeChatId,
          onSelectChat = onSelectChat,
          theme = activeTheme,
        )
      }

      Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        if (isEmptyChat && !livePreviewState.isTriggerVisible) {
          EmptyWelcomeState(
            isDark = isDark,
            userName = userName,
            projectName = projectName,
            projectBranch = projectBranch,
            onOpenGitHubHub = onOpenGitHubHub,
            onSelectPrompt = { prompt -> onSubmitPrompt(prompt, webSearchEnabled) },
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          LazyColumn(
            state = listState,
            reverseLayout = true,
            modifier = Modifier.fillMaxSize().testTag("agent_message_list"),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 76.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            items(
              items = visibleMessages.asReversed(),
              key = { it.id },
              contentType = {
                when {
                  !it.isAgent -> "user_message"
                  it.toolCalls.isNotEmpty() || it.toolResults.isNotEmpty() -> "tool_progress"
                  else -> "assistant_message"
                }
              },
            ) { message ->
              AgentMessageBlock(
                message = message,
                theme = activeTheme,
                loopState = loopState,
                currentTimeMs = currentTimeMs,
                connectors = connectors,
                onInspectToolCall = onInspectToolCall,
                onRegenerateReply = { onRegenerateReply(message.id) },
                onSubmitConnectorApproval = onSubmitConnectorApproval,
                onQuickSetupInstallConnector = onQuickSetupInstallConnector,
                onQuickSetupSaveConnectorEnv = onQuickSetupSaveConnectorEnv,
                onOpenConnectorsSettings = onOpenConnectorsSettings,
              )
            }
            item(key = "chat_timestamp_divider", contentType = { "timestamp_divider" }) {
              ChatTimestampDivider(
                label = "Today · Session active",
                theme = activeTheme,
              )
            }
            if (isAgentRunning && visibleMessages.none { it.timestamp == "STREAMING" }) {
              item(key = "streaming_working_row", contentType = { "streaming_status" }) {
                Text(
                  text = "Working...",
                  style = MaterialTheme.typography.bodySmall,
                  color = activeTheme.accent,
                  modifier = Modifier.padding(top = 2.dp).testTag("streaming_working_indicator"),
                )
              }
            }
            if (livePreviewState.isTriggerVisible) {
              item(key = "live_preview_chat_card", contentType = { "preview_card" }) {
                LivePreviewChatCard(
                  previewState = livePreviewState,
                  theme = activeTheme,
                  onOpenPreview = { onOpenLivePreview() },
                  onResumePreview = onStartOrResumeLivePreview,
                  onStopPreview = onStopLivePreview,
                )
              }
            }
          }
        }
      }

      val currentPermissionPolicy =
        when {
          isAlwaysAllowEnabled -> AgentPermissionPolicy.ALWAYS_ALLOW
          isSessionAutoAllowEnabled -> AgentPermissionPolicy.ALLOW_SESSION
          else -> AgentPermissionPolicy.ALWAYS_ASK
        }

      if (latestCheckpoint != null && !isAgentRunning) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = activeTheme.surface,
          border = BorderStroke(1.dp, activeTheme.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 4.dp)
              .testTag("checkpoint_rollback_banner"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.History,
              contentDescription = stringResource(R.string.cd_rollback_checkpoint),
              tint = activeTheme.accent,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Checkpoint: ${latestCheckpoint.fileCount} file(s) · ${latestCheckpoint.label}",
              style = MaterialTheme.typography.labelSmall,
              color = activeTheme.textSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            TextButton(
              onClick = onRollbackCheckpoint,
              modifier = Modifier.heightIn(min = 48.dp).testTag("rollback_checkpoint_button"),
            ) {
              Text(
                text = stringResource(R.string.action_rollback_checkpoint),
                style = MaterialTheme.typography.labelMedium,
                color = activeTheme.accent,
              )
            }
          }
        }
      }

      ComposerModeStrip(
        agentMode = agentMode,
        onSelectAgentMode = onSelectAgentMode,
        theme = activeTheme,
      )

      AgentComposerBar(
        providerConfigs = providerConfigs,
        chatModelSelection = chatModelSelection,
        onSelectChatModel = onSelectChatModel,
        routingPreference = routingPreference,
        onSelectRoutingPreference = onSelectRoutingPreference,
        isAutoPingingModels = isAutoPingingModels,
        onPingAllReadyModels = onPingAllReadyModels,
        onSwitchToFastestFreeModel = onSwitchToFastestFreeModel,
        agentMode = agentMode,
        agentEffort = agentEffort,
        onSelectAgentEffort = onSelectAgentEffort,
        permissionPolicy = currentPermissionPolicy,
        onSelectPermissionPolicy = { policy ->
          if (onSelectPermissionPolicy != null) {
            onSelectPermissionPolicy(policy)
          } else {
            when (policy) {
              AgentPermissionPolicy.ALWAYS_ASK -> onDisableAutoAllow()
              AgentPermissionPolicy.ALLOW_SESSION,
              AgentPermissionPolicy.ALWAYS_ALLOW -> onToggleApprovalMode(true)
            }
          }
        },
        isAgentRunning = isAgentRunning,
        isSearchingWeb = isSearchingWeb,
        webSearchEnabled = webSearchEnabled,
        onToggleWebSearch = { webSearchEnabled = it },
        onAbortAgent = onAbortAgent,
        onOpenSandboxSettings = onOpenSandboxSettings,
        onOpenFilesWorkspace = onOpenFilesWorkspace,
        onOpenGitHubHub = onOpenGitHubHub,
        onCreateUntitledWorkspace = onCreateUntitledWorkspace,
        onSubmitPrompt = onSubmitPrompt,
      )
    }
  }
}

@Composable
private fun ChatSwitcherRow(
  chats: List<WorkspaceChatSummary>,
  activeChatId: String?,
  onSelectChat: (String) -> Unit,
  theme: AppThemeSpec,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 7.dp)
        .testTag("agent_chat_switcher"),
    horizontalArrangement = Arrangement.spacedBy(7.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    chats.forEach { chat ->
      val selected = chat.id == activeChatId
      Surface(
        onClick = { onSelectChat(chat.id) },
        shape = CircleShape,
        color = if (selected) theme.accent.copy(alpha = 0.16f) else Color.Transparent,
        border =
          BorderStroke(
            1.dp,
            if (selected) theme.accent.copy(alpha = 0.5f) else theme.border,
          ),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.testTag("agent_chat_tab_${chat.id}"),
      ) {
        Text(
          text = chat.title,
          style = MaterialTheme.typography.labelSmall,
          fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
          color = if (selected) theme.accent else theme.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.widthIn(max = 180.dp).padding(horizontal = 11.dp, vertical = 7.dp),
        )
      }
    }
  }
}

@Composable
private fun EmptyWelcomeState(
  isDark: Boolean,
  userName: String = "Developer",
  projectName: String = "Project",
  projectBranch: String = "main",
  onOpenGitHubHub: ((Int) -> Unit)? = null,
  onSelectPrompt: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val glowBrush =
    if (isDark) {
      Brush.radialGradient(
        colors =
          listOf(
            Color(0xFF1E293B).copy(alpha = 0.55f),
            Color(0xFF0F172A).copy(alpha = 0.18f),
            Color.Transparent,
          ),
      )
    } else {
      Brush.radialGradient(
        colors =
          listOf(
            Color(0xFFE2E8F0).copy(alpha = 0.45f),
            Color.Transparent,
          ),
      )
    }

  val quickPrompts = remember(projectName) {
    listOf(
      "Audit workspace & security",
      "Inspect project architecture",
      "Draft implementation plan",
      "Check git status & changes",
    )
  }

  Box(
    modifier =
      modifier
        .background(glowBrush)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp, vertical = 16.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
      modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
    ) {
      Text(
        text = "Welcome back, $userName!",
        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("empty_welcome_headline"),
      )
      Text(
        text = "Active in $projectName ($projectBranch) · Ready to build",
        style = MaterialTheme.typography.bodyMedium,
        color = ShellTheme.colors.secondaryText,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("empty_welcome_subtitle"),
      )

      Spacer(modifier = Modifier.height(4.dp))

      if (onOpenGitHubHub != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Surface(
            onClick = { onOpenGitHubHub(0) },
            shape = RoundedCornerShape(12.dp),
            color = ShellTheme.appTheme.surface.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, ShellTheme.appTheme.accent.copy(alpha = 0.5f)),
            modifier = Modifier.weight(1f).testTag("welcome_clone_github_button"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                tint = ShellTheme.appTheme.accent,
                modifier = Modifier.size(18.dp),
              )
              Column {
                Text(
                  text = "Clone GitHub",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = ShellTheme.appTheme.textPrimary,
                )
                Text(
                  text = "Pull remote code",
                  style = MaterialTheme.typography.labelSmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
          }

          Surface(
            onClick = { onOpenGitHubHub(2) },
            shape = RoundedCornerShape(12.dp),
            color = ShellTheme.appTheme.surface.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, ShellTheme.appTheme.border),
            modifier = Modifier.weight(1f).testTag("welcome_create_github_button"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = null,
                tint = ShellTheme.appTheme.accent,
                modifier = Modifier.size(18.dp),
              )
              Column {
                Text(
                  text = "Create Repo",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = ShellTheme.appTheme.textPrimary,
                )
                Text(
                  text = "New remote",
                  style = MaterialTheme.typography.labelSmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
          }
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        quickPrompts.forEach { prompt ->
          Surface(
            onClick = { onSelectPrompt(prompt) },
            shape = RoundedCornerShape(12.dp),
            color = ShellTheme.appTheme.surface.copy(alpha = 0.75f),
            border = BorderStroke(1.dp, ShellTheme.appTheme.border),
            modifier = Modifier.fillMaxWidth().testTag("welcome_prompt_chip_${prompt.take(8).replace(" ", "_").lowercase()}"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = prompt,
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.appTheme.textPrimary,
              )
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.Send,
                contentDescription = null,
                tint = ShellTheme.appTheme.accent,
                modifier = Modifier.size(14.dp),
              )
            }
          }
        }
      }
    }
  }
}
