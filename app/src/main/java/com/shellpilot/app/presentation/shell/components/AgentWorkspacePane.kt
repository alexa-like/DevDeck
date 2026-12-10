package com.shellpilot.app.presentation.shell.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Preview
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.ui.theme.LocalIsDarkTheme
import com.shellpilot.app.R
import com.shellpilot.app.domain.agent.AgentCheckpointSummary
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentPermissionPolicy
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorApprovalRequest
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ExecutionPlan
import com.shellpilot.app.domain.model.ExecutionPlanStepStatus
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.QuickSetupConnectorPrompt
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.WorkspaceChatSummary
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.ThemeBackdrop
import com.shellpilot.app.ui.syntax.CodeLanguage
import com.shellpilot.app.ui.syntax.SyntaxHighlighter
import kotlin.math.sin
import kotlinx.coroutines.delay
import java.util.Locale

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
  projectName: String = "Project",
  projectBranch: String = "main",
  userName: String = "Alex",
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
  userName: String = "Alex",
  projectName: String = "Project",
  projectBranch: String = "main",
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

@Composable
private fun ComposerModeStrip(
  agentMode: AgentMode,
  onSelectAgentMode: (AgentMode) -> Unit,
  theme: AppThemeSpec,
) {
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 6.dp)
        .testTag("composer_mode_strip"),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    val isPlanMode = agentMode == AgentMode.PLAN
    Surface(
      onClick = {
        onSelectAgentMode(if (isPlanMode) AgentMode.BUILD else AgentMode.PLAN)
      },
      shape = CircleShape,
      color = if (isPlanMode) theme.accent.copy(alpha = 0.16f) else theme.surface,
      border =
        BorderStroke(
          width = 1.dp,
          color = if (isPlanMode) theme.accent.copy(alpha = 0.6f) else theme.border,
        ),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.width(86.dp).height(32.dp).testTag("chip_agent_mode"),
    ) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = agentMode.label,
          style = MaterialTheme.typography.labelSmall,
          color = if (isPlanMode) theme.accent else theme.textPrimary,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun PermissionPolicySelector(
  currentPolicy: AgentPermissionPolicy,
  onSelectPolicy: (AgentPermissionPolicy) -> Unit,
  theme: AppThemeSpec,
) {
  var expanded by remember { mutableStateOf(false) }
  val isAuto = currentPolicy != AgentPermissionPolicy.ALWAYS_ASK

  Box {
    Surface(
      onClick = { expanded = true },
      shape = CircleShape,
      color = if (isAuto) theme.accent.copy(alpha = 0.14f) else ShellTheme.colors.surfaceSubtle,
      border =
        BorderStroke(
          width = 1.dp,
          color = if (isAuto) theme.accent.copy(alpha = 0.55f) else ShellTheme.colors.border,
        ),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.heightIn(min = 34.dp).testTag("composer_permission_selector"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Shield,
          contentDescription = null,
          tint = if (isAuto) theme.accent else MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(14.dp),
        )
        Text(
          text = currentPolicy.label,
          style = ShellCodeTextStyles.toolBadge,
          color = if (isAuto) theme.accent else MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Icon(
          imageVector = Icons.Outlined.KeyboardArrowDown,
          contentDescription = "Select permission policy",
          tint = if (isAuto) theme.accent else MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(16.dp),
        )
      }
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.testTag("permission_policy_dropdown"),
    ) {
      val items =
        listOf(
          Triple(
            AgentPermissionPolicy.ALWAYS_ASK,
            "Always ask (Default)",
            "Confirm before writing files or running commands",
          ),
          Triple(
            AgentPermissionPolicy.ALLOW_SESSION,
            "Allow this session",
            "Auto-approve edits and commands until app closes",
          ),
          Triple(
            AgentPermissionPolicy.ALWAYS_ALLOW,
            "Always allow",
            "Auto-approve all agent actions globally",
          ),
        )
      items.forEach { (policy, title, subtitle) ->
        DropdownMenuItem(
          text = {
            Column {
              Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          },
          trailingIcon = {
            if (policy == currentPolicy) {
              Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Selected",
                modifier = Modifier.size(18.dp),
              )
            }
          },
          onClick = {
            onSelectPolicy(policy)
            expanded = false
          },
          modifier = Modifier.testTag("permission_option_${policy.name.lowercase()}"),
        )
      }
    }
  }
}

@Composable
private fun AgentComposerBar(
  providerConfigs: List<SavedProviderConfig>,
  chatModelSelection: ChatModelSelection,
  onSelectChatModel: (ChatModelSelection) -> Unit,
  routingPreference: RoutingPreference,
  onSelectRoutingPreference: (RoutingPreference) -> Unit,
  isAutoPingingModels: Boolean,
  onPingAllReadyModels: () -> Unit,
  onSwitchToFastestFreeModel: () -> Unit,
  agentMode: AgentMode,
  agentEffort: AgentEffort,
  onSelectAgentEffort: (AgentEffort) -> Unit,
  permissionPolicy: AgentPermissionPolicy,
  onSelectPermissionPolicy: (AgentPermissionPolicy) -> Unit,
  isAgentRunning: Boolean,
  onAbortAgent: () -> Unit,
  onOpenSandboxSettings: () -> Unit,
  onOpenFilesWorkspace: () -> Unit,
  isSearchingWeb: Boolean,
  webSearchEnabled: Boolean,
  onToggleWebSearch: (Boolean) -> Unit,
  onSubmitPrompt: (String, Boolean) -> Unit,
) {
  var promptText by remember { mutableStateOf("") }
  var attachMenuExpanded by remember { mutableStateOf(false) }
  val activeTheme = ShellTheme.appTheme

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .windowInsetsPadding(
          WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
        )
        .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 10.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = activeTheme.surfaceSolid.copy(alpha = 0.92f),
      border = BorderStroke(1.dp, activeTheme.border),
      tonalElevation = 0.dp,
      shadowElevation = 4.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
          if (isSearchingWeb) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .padding(start = 8.dp, top = 2.dp)
                  .testTag("web_searching_indicator"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
              CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                color = activeTheme.accent,
                strokeWidth = 1.5.dp,
              )
              Text(
                text = "Searching the web...",
                style = MaterialTheme.typography.labelSmall,
                color = activeTheme.textSecondary,
              )
            }
          }
        TextField(
          value = promptText,
          onValueChange = { promptText = it },
          placeholder = {
            Text(
              text =
                if (agentMode == AgentMode.PLAN) "Plan architecture or audit codebase..."
                else stringResource(R.string.prompt_hint),
              style = MaterialTheme.typography.bodyMedium,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          singleLine = false,
          maxLines = 4,
          textStyle = MaterialTheme.typography.bodyMedium,
          colors =
            TextFieldDefaults.colors(
              focusedContainerColor = Color.Transparent,
              unfocusedContainerColor = Color.Transparent,
              focusedIndicatorColor = Color.Transparent,
              unfocusedIndicatorColor = Color.Transparent,
              focusedTextColor = MaterialTheme.colorScheme.onSurface,
              unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            ),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
          keyboardActions =
            KeyboardActions(
              onSend = {
                if (promptText.isNotBlank()) {
                  onSubmitPrompt(promptText, webSearchEnabled)
                  promptText = ""
                }
              }
            ),
          modifier = Modifier.fillMaxWidth().testTag("agent_prompt_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Surface(
              onClick = { onToggleWebSearch(!webSearchEnabled) },
              shape = CircleShape,
              color =
                if (webSearchEnabled) activeTheme.accent.copy(alpha = 0.14f)
                else ShellTheme.colors.surfaceSubtle,
              border =
                BorderStroke(
                  1.dp,
                  if (webSearchEnabled) activeTheme.accent
                  else ShellTheme.colors.border,
                ),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.height(34.dp).testTag("web_search_toggle"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Search,
                  contentDescription = null,
                  tint = if (webSearchEnabled) activeTheme.accent else activeTheme.textSecondary,
                  modifier = Modifier.size(15.dp),
                )
                Text(
                  text = "Web search",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (webSearchEnabled) activeTheme.accent else activeTheme.textSecondary,
                )
              }
            }

            Box {
              Surface(
                onClick = { attachMenuExpanded = true },
                shape = CircleShape,
                color = ShellTheme.colors.surfaceSubtle,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier = Modifier.size(34.dp).testTag("composer_attach_button"),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = stringResource(R.string.cd_attach_context),
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }

              DropdownMenu(
                expanded = attachMenuExpanded,
                onDismissRequest = { attachMenuExpanded = false },
              ) {
                DropdownMenuItem(
                  text = { Text("Browse Workspace Files") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.FolderOpen,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    attachMenuExpanded = false
                    onOpenFilesWorkspace()
                  },
                )
                DropdownMenuItem(
                  text = { Text("Sandbox & Runtime Settings") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.Settings,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    attachMenuExpanded = false
                    onOpenSandboxSettings()
                  },
                )
                DropdownMenuItem(
                  text = { Text("Agent Skills (7 installed)") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.AutoAwesome,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    attachMenuExpanded = false
                    promptText = if (promptText.isBlank()) "Apply skills to: " else "$promptText (using project skills)"
                  },
                )
              }
            }

            PermissionPolicySelector(
              currentPolicy = permissionPolicy,
              onSelectPolicy = onSelectPermissionPolicy,
              theme = activeTheme,
            )

            ChatInputModelSelector(
              providerConfigs = providerConfigs,
              currentSelection = chatModelSelection,
              onSelectModel = onSelectChatModel,
              routingPreference = routingPreference,
              onSelectRoutingPreference = onSelectRoutingPreference,
              isAutoPingingModels = isAutoPingingModels,
              onPingAllReadyModels = onPingAllReadyModels,
              onSwitchToFastestFreeModel = onSwitchToFastestFreeModel,
              agentEffort = agentEffort,
              onSelectAgentEffort = onSelectAgentEffort,
              theme = activeTheme,
            )
          }

          Spacer(modifier = Modifier.width(8.dp))

          val canSend = promptText.isNotBlank()
          if (isAgentRunning) {
            Surface(
              onClick = onAbortAgent,
              shape = CircleShape,
              color = activeTheme.danger.copy(alpha = 0.18f),
              border = BorderStroke(1.dp, activeTheme.danger),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.size(38.dp).testTag("abort_agent_button"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Outlined.Stop,
                  contentDescription = stringResource(R.string.cd_abort_agent),
                  tint = activeTheme.danger,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          } else {
            Surface(
              onClick = {
                if (canSend) {
                  onSubmitPrompt(promptText, webSearchEnabled)
                  promptText = ""
                }
              },
              enabled = canSend,
              shape = CircleShape,
              color =
                if (canSend) activeTheme.accent
                else activeTheme.surface,
              border =
                if (canSend) null
                else BorderStroke(1.dp, activeTheme.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.size(38.dp).testTag("agent_send_button"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.Send,
                  contentDescription = stringResource(R.string.cd_send_prompt),
                  tint =
                    if (canSend) activeTheme.canvas
                    else activeTheme.textMuted,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun ChatInputSandboxSelector(
  sandboxProviders: List<SavedSandboxProviderConfig>,
  activeSandboxProviderId: String,
  onSelectSandbox: (String) -> Unit,
  onOpenManageSandboxes: () -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  val activeProvider =
    remember(sandboxProviders, activeSandboxProviderId) {
      sandboxProviders.firstOrNull { it.providerId == activeSandboxProviderId }
        ?: sandboxProviders.firstOrNull { it.isLocalFallback }
    }
  val readyProviders =
    remember(sandboxProviders) {
      sandboxProviders.filter { it.isReadyToActivate }
    }

  Box {
    Surface(
      shape = CircleShape,
      color = ShellTheme.colors.surfaceSubtle,
      border =
        BorderStroke(
          1.dp,
          if (activeProvider?.isLocalFallback == false) ShellTheme.colors.diffAddedText
          else ShellTheme.colors.border,
        ),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier =
        Modifier.heightIn(min = 34.dp)
          .clip(CircleShape)
          .testTag("chat_sandbox_selector_button")
          .clickable { expanded = true },
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Dns,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(14.dp),
        )
        Text(
          text = activeProvider?.displayName ?: "Docker / Local",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Icon(
          imageVector = Icons.Outlined.KeyboardArrowDown,
          contentDescription = "Select active sandbox",
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(16.dp),
        )
      }
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.testTag("chat_sandbox_dropdown"),
    ) {
      Text(
        text = "SANDBOX ENVIRONMENT",
        style = ShellCodeTextStyles.toolBadge,
        color = ShellTheme.colors.secondaryText,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      )
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      readyProviders.forEach { provider ->
        val isActive = provider.providerId == activeSandboxProviderId
        DropdownMenuItem(
          text = {
            Column {
              Text(
                text = provider.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = provider.endpointTargetLabel,
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          },
          trailingIcon = {
            if (isActive) {
              Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "Active sandbox",
                modifier = Modifier.size(18.dp),
              )
            }
          },
          onClick = {
            onSelectSandbox(provider.providerId)
            expanded = false
          },
          modifier = Modifier.testTag("sandbox_select_option_${provider.providerId}"),
        )
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      DropdownMenuItem(
        text = {
          Text(
            text = "Manage Sandboxes...",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        },
        onClick = {
          expanded = false
          onOpenManageSandboxes()
        },
        modifier = Modifier.testTag("sandbox_selector_manage_button"),
      )
    }
  }
}

@Composable
private fun ChatInputModelSelector(
  providerConfigs: List<SavedProviderConfig>,
  currentSelection: ChatModelSelection,
  onSelectModel: (ChatModelSelection) -> Unit,
  routingPreference: RoutingPreference,
  onSelectRoutingPreference: (RoutingPreference) -> Unit,
  isAutoPingingModels: Boolean = false,
  onPingAllReadyModels: () -> Unit = {},
  onSwitchToFastestFreeModel: () -> Unit = {},
  agentEffort: AgentEffort = AgentEffort.MEDIUM,
  onSelectAgentEffort: (AgentEffort) -> Unit = {},
  theme: AppThemeSpec = ShellTheme.appTheme,
) {
  var expanded by remember { mutableStateOf(false) }
  var showEffortSubmenu by remember { mutableStateOf(false) }
  var showRoutingSubmenu by remember { mutableStateOf(false) }
  val groupedProviders =
    remember(providerConfigs, routingPreference) {
      providerConfigs
        .filter {
          it.isReadyForSelection &&
            it.enabledModelIds.isNotEmpty()
        }
        .filter { provider ->
          routingPreference != RoutingPreference.ALWAYS_FREE ||
            provider.enabledModelIds.any { provider.isAlwaysFreeModel(it) }
        }
        .sortedWith(
          compareByDescending<SavedProviderConfig> { it.providerId == "openrouter" || it.slug == "openrouter" }
            .thenBy { it.displayName }
        )
    }
  val pillLabel =
    if (routingPreference == RoutingPreference.ALWAYS_FREE && currentSelection is ChatModelSelection.GlobalAuto) {
      "Free Auto · ${agentEffort.label}"
    } else {
      "${currentSelection.displayLabel()} · ${agentEffort.label}"
    }

  Box {
    Surface(
      shape = CircleShape,
      color = ShellTheme.colors.surfaceSubtle,
      border =
        BorderStroke(
          1.dp,
          if (routingPreference == RoutingPreference.ALWAYS_FREE) theme.accent.copy(alpha = 0.65f)
          else ShellTheme.colors.border,
        ),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier =
        Modifier.heightIn(min = 34.dp)
          .clip(CircleShape)
          .testTag("chat_model_selector_button")
          .clickable {
            showEffortSubmenu = false
            showRoutingSubmenu = false
            expanded = true
          },
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.AutoAwesome,
          contentDescription = null,
          tint = if (routingPreference == RoutingPreference.ALWAYS_FREE) theme.accent else MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(14.dp),
        )
        Text(
          text = pillLabel,
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Icon(
          imageVector = Icons.Outlined.KeyboardArrowDown,
          contentDescription = "Select model, routing priority, and thinking effort",
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(16.dp),
        )
      }
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = {
        showEffortSubmenu = false
        showRoutingSubmenu = false
        expanded = false
      },
      modifier = Modifier.widthIn(min = 264.dp).testTag("chat_model_dropdown"),
    ) {
      if (showEffortSubmenu || showRoutingSubmenu) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clickable {
                showEffortSubmenu = false
                showRoutingSubmenu = false
              }
              .padding(horizontal = 12.dp, vertical = 8.dp)
              .testTag(if (showEffortSubmenu) "effort_submenu_back" else "routing_submenu_back"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
            contentDescription = "Back to models",
            tint = theme.textSecondary,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = if (showEffortSubmenu) "Thinking effort" else "Routing priority",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = theme.textPrimary,
          )
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
        if (showEffortSubmenu) {
          AgentEffort.entries.forEach { effort ->
            val isEffortSelected = effort == agentEffort
            DropdownMenuItem(
              text = {
                Text(
                  text = effort.label,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = if (isEffortSelected) FontWeight.SemiBold else FontWeight.Normal,
                  color = if (isEffortSelected) theme.accent else MaterialTheme.colorScheme.onSurface,
                )
              },
              trailingIcon = {
                if (isEffortSelected) {
                  Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected",
                    tint = theme.accent,
                    modifier = Modifier.size(18.dp),
                  )
                }
              },
              onClick = {
                onSelectAgentEffort(effort)
                showEffortSubmenu = false
                expanded = false
              },
              modifier = Modifier.testTag("effort_option_${effort.name.lowercase()}"),
            )
          }
        } else {
          RoutingPreference.entries.forEach { preference ->
            val isSelected = preference == routingPreference
            DropdownMenuItem(
              text = {
                Column {
                  Text(
                    text = preference.label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) theme.accent else MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = preference.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
              },
              trailingIcon = {
                if (isSelected) {
                  Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected",
                    tint = theme.accent,
                    modifier = Modifier.size(18.dp),
                  )
                }
              },
              onClick = {
                onSelectRoutingPreference(preference)
                showRoutingSubmenu = false
                expanded = false
              },
              modifier = Modifier.testTag("routing_preference_${preference.name.lowercase()}"),
            )
          }
        }
      } else {
        var renderedEffortTrigger = false
        val isGlobalAutoSelected = currentSelection is ChatModelSelection.GlobalAuto
        val isAlwaysFreeActive = routingPreference == RoutingPreference.ALWAYS_FREE

        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            onClick = {
              onSelectRoutingPreference(
                if (isAlwaysFreeActive) RoutingPreference.BALANCED else RoutingPreference.ALWAYS_FREE
              )
            },
            shape = CircleShape,
            color = if (isAlwaysFreeActive) theme.accent.copy(alpha = 0.16f) else ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, if (isAlwaysFreeActive) theme.accent else ShellTheme.colors.border),
            modifier = Modifier.weight(1f).testTag("always_free_mode_toggle"),
          ) {
            Text(
              text = if (isAlwaysFreeActive) "Always Free ✓" else "Always Free",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = if (isAlwaysFreeActive) theme.accent else MaterialTheme.colorScheme.onSurface,
              textAlign = TextAlign.Center,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            )
          }

          Surface(
            onClick = {
              if (!isAutoPingingModels) {
                onPingAllReadyModels()
              }
            },
            shape = CircleShape,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.testTag("chat_ping_ready_models_button"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
              horizontalArrangement = Arrangement.spacedBy(4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (isAutoPingingModels) {
                CircularProgressIndicator(modifier = Modifier.size(11.dp), strokeWidth = 1.5.dp)
                Text(
                  text = "Pinging",
                  style = MaterialTheme.typography.labelSmall,
                  color = theme.accent,
                )
              } else {
                Icon(
                  imageVector = Icons.Outlined.Refresh,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(12.dp),
                )
                Text(
                  text = "Ping Ready",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

        Text(
          text = "Model",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold,
          color = theme.textSecondary,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )

        DropdownMenuItem(
          text = {
            Column {
              Text(
                text = stringResource(R.string.label_model_auto),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Route across configured & free keyless models",
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          },
          leadingIcon = {
            Icon(
              imageVector = Icons.Outlined.AutoAwesome,
              contentDescription = null,
              tint = if (isGlobalAutoSelected) theme.accent else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(18.dp),
            )
          },
          trailingIcon = {
            if (isGlobalAutoSelected) {
              renderedEffortTrigger = true
              ModelEffortInlineTrigger(
                effortLabel = agentEffort.label,
                theme = theme,
                onClick = { showEffortSubmenu = true },
              )
            }
          },
          onClick = {
            if (isGlobalAutoSelected) {
              showEffortSubmenu = true
            } else {
              onSelectModel(ChatModelSelection.GlobalAuto)
              expanded = false
            }
          },
          modifier = Modifier.testTag("model_option_global_auto"),
        )

        if (groupedProviders.isEmpty()) {
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          DropdownMenuItem(
            text = {
              Text(
                text = "Save models in Keys tab to pin specific models",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            },
            enabled = false,
            onClick = {},
          )
        } else {
          groupedProviders.forEach { provider ->
            HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
            Text(
              text =
                if (provider.protocol == LlmProviderType.CLI_BACKED) {
                  "${provider.displayName.uppercase()} · CLI TEXT-ONLY"
                } else {
                  provider.displayName.uppercase()
                },
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.secondaryText,
              modifier =
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                  .testTag("model_group_header_${provider.providerId}"),
            )

            if (provider.supportsProviderAuto) {
              val isProviderAutoSelected =
                currentSelection is ChatModelSelection.ProviderAuto &&
                  currentSelection.providerId == provider.providerId
              DropdownMenuItem(
                text = {
                  Text(
                    text = provider.autoRouteLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                },
                trailingIcon = {
                  if (isProviderAutoSelected) {
                    renderedEffortTrigger = true
                    ModelEffortInlineTrigger(
                      effortLabel = agentEffort.label,
                      theme = theme,
                      onClick = { showEffortSubmenu = true },
                    )
                  }
                },
                onClick = {
                  if (isProviderAutoSelected) {
                    showEffortSubmenu = true
                  } else {
                    onSelectModel(
                      ChatModelSelection.ProviderAuto(
                        providerId = provider.providerId,
                        providerSlug = provider.slug,
                        providerName = provider.displayName,
                      )
                    )
                    expanded = false
                  }
                },
                modifier = Modifier.testTag("model_option_provider_auto_${provider.providerId}"),
              )
            }

            val displayedModelIds =
              remember(provider.enabledModelIds, provider.fetchedModels, routingPreference) {
                val baseIds =
                  if (routingPreference == RoutingPreference.ALWAYS_FREE) {
                    provider.enabledModelIds.filter { provider.isAlwaysFreeModel(it) }
                  } else {
                    provider.enabledModelIds
                  }
                baseIds.sortedWith(
                  compareBy<String> { modelId ->
                    when (provider.fetchedModels.firstOrNull { it.id == modelId }?.testStatus) {
                      ModelTestStatus.PASSED -> 0
                      ModelTestStatus.TESTING -> 1
                      ModelTestStatus.UNTESTED, null -> 2
                      ModelTestStatus.FAILED -> 3
                    }
                  }.thenBy { modelId ->
                    provider.fetchedModels.firstOrNull { it.id == modelId }?.lastLatencyMs ?: Long.MAX_VALUE
                  }
                )
              }

            displayedModelIds.forEach { modelId ->
              val modelInfo = provider.fetchedModels.firstOrNull { it.id == modelId }
              val isFreeModel = provider.isAlwaysFreeModel(modelId)
              val isModelSelected =
                currentSelection is ChatModelSelection.SpecificModel &&
                  currentSelection.providerId == provider.providerId &&
                  currentSelection.modelId == modelId
              DropdownMenuItem(
                text = {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    if (modelInfo != null && modelInfo.testStatus != ModelTestStatus.UNTESTED) {
                      val dotColor =
                        when (modelInfo.testStatus) {
                          ModelTestStatus.PASSED -> ShellTheme.colors.diffAddedText
                          ModelTestStatus.FAILED -> MaterialTheme.colorScheme.error
                          ModelTestStatus.TESTING -> theme.accent
                          ModelTestStatus.UNTESTED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                      Box(
                        modifier = Modifier.size(6.dp).clip(CircleShape).background(dotColor),
                      )
                    }
                    Text(
                      text = modelId.substringAfterLast('/'),
                      style = ShellCodeTextStyles.codeSnippet,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isFreeModel) {
                      Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = theme.accent.copy(alpha = 0.14f),
                      ) {
                        Text(
                          text = "FREE",
                          style = MaterialTheme.typography.labelSmall,
                          color = theme.accent,
                          modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                      }
                    }
                    val latencyMs = modelInfo?.lastLatencyMs
                    if (latencyMs != null) {
                      Text(
                        text = "${latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = ShellTheme.colors.secondaryText,
                      )
                    }
                  }
                },
                trailingIcon = {
                  if (isModelSelected) {
                    renderedEffortTrigger = true
                    ModelEffortInlineTrigger(
                      effortLabel = agentEffort.label,
                      theme = theme,
                      onClick = { showEffortSubmenu = true },
                    )
                  }
                },
                onClick = {
                  if (isModelSelected) {
                    showEffortSubmenu = true
                  } else {
                    onSelectModel(
                      ChatModelSelection.SpecificModel(
                        providerId = provider.providerId,
                        providerName = provider.displayName,
                        modelId = modelId,
                      )
                    )
                    expanded = false
                  }
                },
                modifier = Modifier.testTag("model_option_${provider.providerId}_$modelId"),
              )
            }
          }
        }

        if (!renderedEffortTrigger) {
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          DropdownMenuItem(
            text = {
              Text(
                text = "Thinking effort",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            },
            trailingIcon = {
              ModelEffortInlineTrigger(
                effortLabel = agentEffort.label,
                theme = theme,
                onClick = { showEffortSubmenu = true },
              )
            },
            onClick = { showEffortSubmenu = true },
          )
        }

        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
        DropdownMenuItem(
          text = {
            Column {
              Text(
                text = "Routing priority",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = routingPreference.label,
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          },
          onClick = { showRoutingSubmenu = true },
          modifier = Modifier.testTag("routing_preference_trigger"),
        )
      }
    }
  }
}

@Composable
private fun ModelEffortInlineTrigger(
  effortLabel: String,
  theme: AppThemeSpec,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(8.dp),
    color = theme.accent.copy(alpha = 0.14f),
    modifier = Modifier.testTag("model_effort_trigger"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = effortLabel,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = theme.accent,
      )
      Icon(
        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        contentDescription = "Select thinking effort",
        tint = theme.accent,
        modifier = Modifier.size(14.dp),
      )
    }
  }
}

@Composable
private fun AgentStatusHeader(
  loopState: AgentLoopState,
  isAgentRunning: Boolean,
  pendingApprovalCount: Int,
  llmConfig: LlmConfig,
  chatModelSelection: ChatModelSelection,
  isActiveLlmConfigured: Boolean,
  livePreviewState: LivePreviewState = LivePreviewState(),
  onOpenLivePreview: () -> Unit = {},
  onAbortAgent: () -> Unit,
  onClearChat: () -> Unit,
  onInspectPendingHitl: () -> Unit,
) {
  val statusLabel =
    when (loopState) {
      is AgentLoopState.Idle ->
        if (isActiveLlmConfigured) {
          when (chatModelSelection) {
            is ChatModelSelection.GlobalAuto -> "AUTO · MULTI-PROVIDER"
            is ChatModelSelection.ProviderAuto -> chatModelSelection.displayLabel().uppercase()
            is ChatModelSelection.SpecificModel ->
              "${chatModelSelection.providerName.uppercase()} · ${chatModelSelection.modelId}"
          }
        } else {
          "SETUP · BIND BYOK KEY"
        }
      is AgentLoopState.Thinking -> "THINKING · STEP ${loopState.step}"
      is AgentLoopState.AwaitingApproval -> "AWAITING HITL APPROVAL"
      is AgentLoopState.AwaitingConnectorApproval ->
        "AWAITING CONNECTOR CONSENT · ${loopState.request.connectorName.uppercase()}"
      is AgentLoopState.ExecutingTool -> "EXECUTING · ${loopState.toolName}"
      is AgentLoopState.Observing -> "OBSERVING · ${loopState.toolName}"
      is AgentLoopState.Completed -> "COMPLETED · ${loopState.stepsExecuted} STEPS"
      is AgentLoopState.Error -> "ERROR"
      is AgentLoopState.Aborted -> "ABORTED"
    }

  Surface(
    color = ShellTheme.colors.surfaceSubtle,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.weight(1f),
      ) {
        Icon(
          imageVector = Icons.Outlined.Shield,
          contentDescription = null,
          tint =
            if (
              loopState is AgentLoopState.AwaitingApproval ||
                loopState is AgentLoopState.AwaitingConnectorApproval ||
                loopState is AgentLoopState.Error
            ) {
              ShellTheme.colors.dangerAccent
            } else {
              MaterialTheme.colorScheme.onSurface
            },
          modifier = Modifier.size(15.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
          text = statusLabel,
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (isAgentRunning) {
        Spacer(modifier = Modifier.width(6.dp))
        Button(
          onClick = onAbortAgent,
          shape = MaterialTheme.shapes.extraSmall,
          elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = ShellTheme.colors.dangerAccent,
              contentColor = MaterialTheme.colorScheme.onError,
            ),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
          modifier = Modifier.heightIn(min = 36.dp).testTag("abort_agent_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Stop,
            contentDescription = stringResource(R.string.cd_abort_agent),
            modifier = Modifier.size(14.dp),
          )
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = stringResource(R.string.action_stop_agent),
            style = ShellCodeTextStyles.toolBadge,
          )
        }
      } else {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color =
              if (livePreviewState.isReadyOrRunning) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
              else MaterialTheme.colorScheme.surface,
            border =
              BorderStroke(
                1.dp,
                if (livePreviewState.isReadyOrRunning) ShellTheme.colors.diffAddedText
                else ShellTheme.colors.border,
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.minimumInteractiveComponentSize()
                .testTag("header_live_preview_button")
                .clickable(onClick = onOpenLivePreview),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Preview,
                contentDescription = stringResource(R.string.action_live_preview),
                tint =
                  if (livePreviewState.isReadyOrRunning) ShellTheme.colors.diffAddedText
                  else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text =
                  if (livePreviewState.isReadyOrRunning && livePreviewState.port > 0) {
                    "LIVE :${livePreviewState.port}"
                  } else {
                    "PREVIEW"
                  },
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (livePreviewState.isReadyOrRunning) ShellTheme.colors.diffAddedText
                  else MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = MaterialTheme.colorScheme.surface,
            border =
              BorderStroke(
                1.dp,
                if (pendingApprovalCount > 0) ShellTheme.colors.dangerAccent
                else ShellTheme.colors.border,
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.minimumInteractiveComponentSize()
                .testTag("header_pending_hitl_pill")
                .clickable(enabled = pendingApprovalCount > 0, onClick = onInspectPendingHitl),
          ) {
            Text(
              text = "$pendingApprovalCount PENDING",
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (pendingApprovalCount > 0) ShellTheme.colors.dangerAccent
                else ShellTheme.colors.secondaryText,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
          IconButton(
            onClick = onClearChat,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("clear_chat_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteSweep,
              contentDescription = stringResource(R.string.cd_clear_chat),
              tint = ShellTheme.colors.secondaryText,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun LivePreviewChatCard(
  previewState: LivePreviewState,
  theme: AppThemeSpec,
  onOpenPreview: () -> Unit,
  onResumePreview: () -> Unit,
  onStopPreview: () -> Unit,
) {
  val isRunning = previewState.status == LivePreviewStatus.RUNNING
  val isPaused = previewState.status == LivePreviewStatus.PAUSED_IDLE
  val isError = previewState.status == LivePreviewStatus.ERROR
  val statusDotColor =
    when {
      isRunning -> Color(0xFF3FB950)
      isError -> theme.danger
      isPaused -> theme.unsaved
      else -> theme.accent
    }
  val targetName =
    previewState.detectedSpec?.frameworkSummary
      ?: previewState.detectedSpec?.runtimeKind?.badgeLabel
      ?: "Live App"
  val urlOrPortText =
    when {
      previewState.fullPreviewUrl.isNotBlank() -> previewState.fullPreviewUrl
      previewState.port > 0 -> "http://127.0.0.1:${previewState.port}"
      isPaused -> "Paused · tap Resume"
      isError -> previewState.lastError ?: "Preview error"
      else -> previewState.statusDetail.ifBlank { "Starting preview server..." }
    }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = theme.surfaceSolid.copy(alpha = 0.92f),
    border = BorderStroke(1.dp, if (isError) theme.danger else theme.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("chat_live_preview_card"),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier =
              Modifier.size(8.dp)
                .clip(CircleShape)
                .background(statusDotColor)
                .testTag("preview_status_dot"),
          )
          Text(
            text = targetName,
            style = MaterialTheme.typography.titleSmall,
            color = theme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Text(
          text =
            when (previewState.status) {
              LivePreviewStatus.RUNNING -> "Running"
              LivePreviewStatus.PAUSED_IDLE -> "Paused"
              LivePreviewStatus.ERROR -> "Error"
              LivePreviewStatus.STARTING -> "Starting"
              LivePreviewStatus.INSTALLING -> "Installing"
              LivePreviewStatus.DETECTING -> "Detecting"
              LivePreviewStatus.IDLE -> "Idle"
            },
          style = ShellCodeTextStyles.toolBadge,
          color = statusDotColor,
        )
      }

      Text(
        text = urlOrPortText,
        style = ShellCodeTextStyles.codeSnippet,
        color = if (isError) theme.danger else theme.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = {
            if (isPaused) onResumePreview()
            onOpenPreview()
          },
          shape = RoundedCornerShape(10.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = theme.accent,
              contentColor = theme.canvas,
            ),
          modifier =
            Modifier.weight(1f)
              .heightIn(min = 40.dp)
              .testTag("open_live_preview_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = if (isPaused) "Resume & Open in Browser" else "Open in Browser",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
        }

        if (isRunning ||
          previewState.status == LivePreviewStatus.STARTING ||
          previewState.status == LivePreviewStatus.INSTALLING
        ) {
          OutlinedButton(
            onClick = onStopPreview,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.heightIn(min = 40.dp).testTag("stop_live_preview_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Stop,
              contentDescription = stringResource(R.string.action_stop_preview),
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ChatTimestampDivider(
  label: String,
  theme: AppThemeSpec,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("chat_timestamp_divider"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    WavyRule(color = theme.border, modifier = Modifier.weight(1f))
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = theme.textMuted,
      maxLines = 1,
    )
    WavyRule(color = theme.border, modifier = Modifier.weight(1f))
  }
}

@Composable
private fun WavyRule(
  color: Color,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier.height(8.dp)) {
    val path = Path()
    val midY = size.height / 2f
    val amplitude = 2f
    val wavelength = 16f
    var x = 0f
    path.moveTo(0f, midY)
    while (x <= size.width) {
      val y = midY + sin((x / wavelength) * 2f * Math.PI.toFloat()) * amplitude
      path.lineTo(x, y)
      x += 4f
    }
    drawPath(
      path = path,
      color = color.copy(alpha = 0.85f),
      style = Stroke(width = 1.1f, cap = StrokeCap.Round),
    )
  }
}

private fun launchExternalBrowser(
  context: Context,
  url: String,
): Boolean =
  runCatching {
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(intent)
    true
  }.getOrDefault(false)

private fun isHttpSourceUrl(url: String): Boolean {
  val uri = Uri.parse(url)
  return (uri.scheme.equals("https", ignoreCase = true) ||
    uri.scheme.equals("http", ignoreCase = true)) &&
    !uri.host.isNullOrBlank()
}

private sealed interface MessageSegment {
  data class Text(val content: String) : MessageSegment
  data class CodeBlock(val language: String, val code: String) : MessageSegment
}

private val CODE_FENCE_REGEX = Regex("```([a-zA-Z0-9_-]*)[\\r\\n]([\\s\\S]*?)(?:```|\$)")

private fun parseMessageSegments(rawText: String): List<MessageSegment> {
  val segments = mutableListOf<MessageSegment>()
  var lastIndex = 0

  for (match in CODE_FENCE_REGEX.findAll(rawText)) {
    val start = match.range.first
    if (start > lastIndex) {
      val textBefore = rawText.substring(lastIndex, start)
      if (textBefore.isNotBlank()) {
        segments.add(MessageSegment.Text(textBefore))
      }
    }
    val lang = match.groupValues.getOrNull(1)?.trim().orEmpty()
    val code = match.groupValues.getOrNull(2)?.trimEnd('\r', '\n').orEmpty()
    segments.add(MessageSegment.CodeBlock(lang, code))
    lastIndex = match.range.last + 1
  }

  if (lastIndex < rawText.length) {
    val remaining = rawText.substring(lastIndex)
    if (remaining.isNotBlank()) {
      segments.add(MessageSegment.Text(remaining))
    }
  }

  return if (segments.isEmpty()) listOf(MessageSegment.Text(rawText)) else segments
}

@Composable
private fun CodeBlockCard(
  language: String,
  code: String,
  theme: AppThemeSpec,
  isStreaming: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val clipboardManager = LocalClipboardManager.current
  var isCopied by remember { mutableStateOf(false) }
  val lineCount = remember(code) { code.lines().size }
  var isExpanded by remember(code) { mutableStateOf(lineCount <= 10) }
  val isDark = theme.mode == "dark"

  val codeLang = remember(language) {
    when (language.lowercase()) {
      "kt", "kotlin" -> CodeLanguage.KOTLIN
      "py", "python" -> CodeLanguage.PYTHON
      "ts", "tsx", "js", "jsx", "typescript", "javascript" -> CodeLanguage.TYPESCRIPT
      "rs", "rust" -> CodeLanguage.RUST
      "json" -> CodeLanguage.JSON
      "sh", "bash", "shell", "zsh" -> CodeLanguage.BASH
      else -> CodeLanguage.PLAIN
    }
  }

  val highlighted = remember(code, codeLang, isDark, theme, isStreaming) {
    if (isStreaming) {
      AnnotatedString(code)
    } else {
      SyntaxHighlighter.highlight(
        code = code,
        language = codeLang,
        isDarkTheme = isDark,
        syntaxColors = theme.syntax,
        textPrimary = theme.textPrimary,
        textMuted = theme.textMuted,
      )
    }
  }

  Surface(
    shape = RoundedCornerShape(10.dp),
    color = theme.surfaceSolid.copy(alpha = 0.88f),
    border = BorderStroke(1.dp, theme.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(ShellTheme.colors.surfaceSubtle)
            .clickable { isExpanded = !isExpanded }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = if (language.isNotBlank()) language.uppercase() else "CODE",
            style = ShellCodeTextStyles.toolBadge,
            color = theme.textSecondary,
          )
          Text(
            text = if (isExpanded) "$lineCount lines" else "$lineCount lines · Tap to expand",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
              Modifier.clickable {
                clipboardManager.setText(AnnotatedString(code))
                isCopied = true
              }.padding(4.dp),
          ) {
            Icon(
              imageVector = if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
              contentDescription = "Copy code",
              tint = if (isCopied) theme.accent else theme.textSecondary,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = if (isCopied) "Copied" else "Copy",
              style = MaterialTheme.typography.labelSmall,
              color = if (isCopied) theme.accent else theme.textSecondary,
            )
          }
          Icon(
            imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = if (isExpanded) "Collapse code" else "Expand code",
            tint = theme.textMuted,
            modifier = Modifier.size(16.dp),
          )
        }
      }
      AnimatedVisibility(visible = isExpanded) {
        Column {
          HorizontalDivider(thickness = 1.dp, color = theme.border)
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
          ) {
            Text(
              text = highlighted,
              style = ShellCodeTextStyles.codeSnippet,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun AgentMessageBlock(
  message: AgentMessage,
  theme: AppThemeSpec,
  loopState: AgentLoopState,
  currentTimeMs: Long,
  connectors: List<ConnectorItem> = emptyList(),
  onInspectToolCall: (AgentToolCall) -> Unit,
  onRegenerateReply: () -> Unit,
  onSubmitConnectorApproval: (String, String, ConnectorApprovalScope) -> Unit = { _, _, _ -> },
  onQuickSetupInstallConnector: (String) -> Unit = {},
  onQuickSetupSaveConnectorEnv: (String, Map<String, String>) -> Unit = { _, _ -> },
  onOpenConnectorsSettings: () -> Unit = {},
) {
  val clipboardManager = LocalClipboardManager.current
  val context = LocalContext.current
  var copiedRecently by remember(message.id) { mutableStateOf(false) }

  if (!message.isAgent) {
    Box(
      modifier = Modifier.fillMaxWidth().testTag("user_message_${message.id}"),
      contentAlignment = Alignment.CenterEnd,
    ) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = theme.surface,
        border = BorderStroke(1.dp, theme.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.widthIn(max = 310.dp),
      ) {
        Text(
          text = message.body,
          style = MaterialTheme.typography.bodyMedium,
          color = theme.textPrimary,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
      }
    }
    return
  }

  var thinkingExpanded by remember(message.id) { mutableStateOf(false) }
  val isStreaming = message.timestamp == "STREAMING"
  val isErrorMsg = message.timestamp == "ERR" || message.id.startsWith("err")

  Column(
    modifier = Modifier.fillMaxWidth().testTag("assistant_message_${message.id}"),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (!message.reasoning.isNullOrBlank()) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(theme.surface.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clickable { thinkingExpanded = !thinkingExpanded }
              .testTag("thinking_disclosure_${message.id}"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = "Thinking process",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = theme.textSecondary,
          )
          if (!thinkingExpanded) {
            Text(
              text = message.reasoning.replace('\n', ' ').trim(),
              style = MaterialTheme.typography.bodySmall,
              color = theme.textMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
          } else {
            Spacer(modifier = Modifier.weight(1f))
          }
          Icon(
            imageVector =
              if (thinkingExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
            tint = theme.textMuted,
            modifier = Modifier.size(16.dp),
          )
        }
        if (thinkingExpanded) {
          Text(
            text = message.reasoning,
            style = MaterialTheme.typography.bodySmall,
            color = theme.textSecondary,
            modifier = Modifier.testTag("thinking_content_${message.id}"),
          )
        }
      }
    }

    val isToolStatusOnly =
      message.toolCalls.isNotEmpty() &&
        message.timestamp in setOf("TOOL", "HITL", "AUTO", "PLAN", "CONNECTOR_CONSENT")
    if (message.body.isNotBlank() && !isToolStatusOnly) {
      val segments = remember(message.body) { parseMessageSegments(message.body) }
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        segments.forEach { segment ->
          when (segment) {
            is MessageSegment.Text -> {
              Text(
                text = segment.content,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isErrorMsg) theme.danger else theme.textPrimary,
              )
            }
            is MessageSegment.CodeBlock -> {
              CodeBlockCard(
                language = segment.language,
                code = segment.code,
                theme = theme,
                isStreaming = isStreaming,
              )
            }
          }
        }
      }
    }

    if (message.webSources.isNotEmpty()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("web_sources_${message.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = "Sources",
          style = MaterialTheme.typography.labelSmall,
          color = theme.textMuted,
        )
        message.webSources.take(5).forEachIndexed { index, source ->
          if (isHttpSourceUrl(source.url)) {
            Surface(
              onClick = { launchExternalBrowser(context, source.url) },
              shape = RoundedCornerShape(12.dp),
              color = theme.surface,
              border = BorderStroke(1.dp, theme.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.widthIn(max = 190.dp)
                  .testTag("web_source_pill_${message.id}_$index"),
            ) {
              Text(
                text = "${index + 1} · ${source.title.ifBlank { source.url }.take(72)}",
                style = MaterialTheme.typography.labelSmall,
                color = theme.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
              )
            }
          }
        }
      }
    }

    if (message.timestamp == "PARTIAL" || message.timestamp == "PARTIAL_TOOL") {
      Text(
        text =
          if (message.timestamp == "PARTIAL_TOOL") {
            "Tool request stopped before completion; no action was executed."
          } else {
            "Connection interrupted; partial response retained."
          },
        style = MaterialTheme.typography.labelSmall,
        color = theme.textMuted,
        modifier = Modifier.testTag("partial_stream_status_${message.id}"),
      )
    }

    message.executionPlan?.let { plan ->
      ExecutionPlanProgress(
        plan = plan,
        messageId = message.id,
        theme = theme,
        loopState = loopState,
        currentTimeMs = currentTimeMs,
      )
    }

    if (isStreaming) {
      Text(
        text = "Working...",
        style = MaterialTheme.typography.labelSmall,
        color = theme.accent,
        modifier = Modifier.testTag("streaming_status_label"),
      )
    }

    if (message.toolCalls.isNotEmpty()) {
      val resultByCallId = message.toolResults.associateBy { it.toolCallId }
      Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.testTag("tool_progress_stream_${message.id}"),
      ) {
        message.toolCalls.forEach { call ->
          val result = resultByCallId[call.id]
          val executingTool = loopState as? AgentLoopState.ExecutingTool
          val isActive =
            result == null &&
              executingTool != null &&
              executingTool.toolName == call.toolName &&
              executingTool.target == call.schemaPayloadJson
          val isPending =
            call.requiresHitlApproval &&
              call.approvalStatus == ApprovalStatus.PENDING_APPROVAL &&
              (call !is AgentToolCall.Extension || call.connectorId == null)
          ToolProgressRow(
            label = progressLabel(call),
            status =
              when {
                result?.success == true -> ProgressStatus.SUCCESS
                result != null -> ProgressStatus.FAILURE
                call.requiresHitlApproval && call.approvalStatus == ApprovalStatus.PENDING_APPROVAL ->
                  ProgressStatus.WAITING
                call.approvalStatus == ApprovalStatus.REJECTED -> ProgressStatus.FAILURE
                isActive -> ProgressStatus.RUNNING
                else -> ProgressStatus.WAITING
              },
            durationMs =
              result?.durationMs
                ?: executingTool?.takeIf { isActive }?.let {
                  (currentTimeMs - it.startedAtMs).coerceAtLeast(0L)
                },
            theme = theme,
            onClick = if (isPending) ({ onInspectToolCall(call) }) else null,
            testTag = "tool_progress_call_${call.id}",
          )
        }
        message.toolResults
          .filterNot { result -> message.toolCalls.any { it.id == result.toolCallId } }
          .forEach { result ->
            ToolProgressRow(
              label = "${result.toolName}: ${result.summary}",
              status = if (result.success) ProgressStatus.SUCCESS else ProgressStatus.FAILURE,
              durationMs = result.durationMs,
              theme = theme,
              testTag = "tool_progress_result_${result.toolCallId}",
            )
          }
      }
    }

    message.connectorApprovalRequest?.let { req ->
      ConnectorPermissionInlineCard(
        request = req,
        theme = theme,
        onDecision = { scope -> onSubmitConnectorApproval(req.requestId, req.toolCallId, scope) },
      )
    }

    message.quickSetupPrompt?.let { prompt ->
      QuickSetupConnectorInlineCard(
        prompt = prompt,
        liveConnector = connectors.firstOrNull { it.id == prompt.connectorId },
        theme = theme,
        onInstall = { onQuickSetupInstallConnector(prompt.connectorId) },
        onSaveEnv = { envMap -> onQuickSetupSaveConnectorEnv(prompt.connectorId, envMap) },
        onOpenConnectors = onOpenConnectorsSettings,
      )
    }

    val hasReplyMeta =
      message.totalTokens != null || message.contextPercent != null || message.latencyMs != null
    val isSubstantiveCompletedReply =
      !isStreaming &&
        message.body.isNotBlank() &&
        message.toolCalls.isEmpty() &&
        (hasReplyMeta || message.timestamp == "DONE" || message.timestamp == "LLM" || message.timestamp == "STOP")
    if (isSubstantiveCompletedReply) {
      Row(
        modifier = Modifier.fillMaxWidth().testTag("reply_actions_${message.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (hasReplyMeta) {
          val parts = buildList {
            message.totalTokens?.let { add("$it tok") }
            message.contextPercent?.let { add("$it%") }
            message.latencyMs?.let { ms ->
              val formatted = if (ms >= 1000L) String.format("%.1fs", ms / 1000.0) else "${ms}ms"
              add(formatted)
            }
          }
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = theme.surface,
            border = BorderStroke(1.dp, theme.border),
            modifier = Modifier.testTag("reply_stats_pill_${message.id}"),
          ) {
            Text(
              text = parts.joinToString(" · "),
              style = ShellCodeTextStyles.toolBadge,
              color = theme.textMuted,
              modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            )
          }
        }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(
          onClick = {
            clipboardManager.setText(AnnotatedString(message.body))
            copiedRecently = true
          },
          modifier = Modifier.size(30.dp).testTag("copy_reply_${message.id}"),
        ) {
          Icon(
            imageVector =
              if (copiedRecently) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
            contentDescription = "Copy reply",
            tint = if (copiedRecently) theme.accent else theme.textMuted,
            modifier = Modifier.size(15.dp),
          )
        }
        IconButton(
          onClick = onRegenerateReply,
          modifier = Modifier.size(30.dp).testTag("regenerate_reply_${message.id}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Refresh,
            contentDescription = "Regenerate reply",
            tint = theme.textMuted,
            modifier = Modifier.size(15.dp),
          )
        }
      }
    }
  }
}

private enum class ProgressStatus {
  RUNNING,
  SUCCESS,
  FAILURE,
  WAITING,
}

@Composable
private fun ExecutionPlanProgress(
  plan: ExecutionPlan,
  messageId: String,
  theme: AppThemeSpec,
  loopState: AgentLoopState,
  currentTimeMs: Long,
) {
  Column(
    modifier = Modifier.fillMaxWidth().testTag("execution_plan_progress_$messageId"),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    if (plan.goal.isNotBlank()) {
      ToolProgressRow(
        label = "Plan: ${plan.goal}",
        status =
          when {
            plan.steps.any { it.status == ExecutionPlanStepStatus.RUNNING } -> ProgressStatus.RUNNING
            plan.steps.any { it.status == ExecutionPlanStepStatus.FAILED } -> ProgressStatus.FAILURE
            plan.steps.all { it.status == ExecutionPlanStepStatus.COMPLETED } -> ProgressStatus.SUCCESS
            else -> ProgressStatus.WAITING
          },
        durationMs =
          (loopState as? AgentLoopState.ExecutingTool)
            ?.let { (currentTimeMs - it.startedAtMs).coerceAtLeast(0L) },
        theme = theme,
        testTag = "execution_plan_goal_$messageId",
      )
    }
    plan.steps.forEachIndexed { index, step ->
      ToolProgressRow(
        label = step.title.ifBlank { step.detail },
        status =
          when (step.status) {
            ExecutionPlanStepStatus.RUNNING -> ProgressStatus.RUNNING
            ExecutionPlanStepStatus.COMPLETED -> ProgressStatus.SUCCESS
            ExecutionPlanStepStatus.FAILED,
            ExecutionPlanStepStatus.BLOCKED -> ProgressStatus.FAILURE
            ExecutionPlanStepStatus.WAITING_FOR_APPROVAL,
            ExecutionPlanStepStatus.PENDING -> ProgressStatus.WAITING
          },
        durationMs =
          if (step.status == ExecutionPlanStepStatus.RUNNING) {
            (loopState as? AgentLoopState.ExecutingTool)
              ?.let { (currentTimeMs - it.startedAtMs).coerceAtLeast(0L) }
          } else {
            null
          },
        theme = theme,
        testTag = "execution_plan_step_${messageId}_$index",
      )
    }
  }
}

@Composable
private fun ToolProgressRow(
  label: String,
  status: ProgressStatus,
  durationMs: Long?,
  theme: AppThemeSpec,
  onClick: (() -> Unit)? = null,
  testTag: String,
) {
  val statusColor =
    when (status) {
      ProgressStatus.RUNNING -> theme.accent
      ProgressStatus.SUCCESS -> ShellTheme.colors.diffAddedText
      ProgressStatus.FAILURE -> theme.danger
      ProgressStatus.WAITING -> theme.textMuted
    }
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(vertical = 2.dp)
        .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    when (status) {
      ProgressStatus.RUNNING ->
        CircularProgressIndicator(
          modifier = Modifier.size(13.dp),
          color = statusColor,
          strokeWidth = 1.5.dp,
        )
      ProgressStatus.SUCCESS ->
        Icon(
          imageVector = Icons.Outlined.Check,
          contentDescription = "Completed",
          tint = statusColor,
          modifier = Modifier.size(14.dp),
        )
      ProgressStatus.FAILURE ->
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "Failed",
          tint = statusColor,
          modifier = Modifier.size(14.dp),
        )
      ProgressStatus.WAITING ->
        Box(
          modifier = Modifier.size(7.dp).background(statusColor, CircleShape),
        )
    }
    Text(
      text = label,
      style = ShellCodeTextStyles.codeSnippet,
      color = theme.textSecondary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
    if (durationMs != null) {
      Text(
        text = String.format(Locale.US, "%.1fs", durationMs / 1000.0),
        style = ShellCodeTextStyles.toolBadge,
        color = theme.textMuted,
        maxLines = 1,
      )
    }
  }
}

private fun progressLabel(toolCall: AgentToolCall): String =
  when (toolCall) {
    is AgentToolCall.ReadFile -> "Reading ${toolCall.path}"
    is AgentToolCall.WriteFile -> "Editing ${toolCall.path}"
    is AgentToolCall.PatchFile -> "Patching ${toolCall.path}"
    is AgentToolCall.DeleteFile -> "Deleting ${toolCall.path}"
    is AgentToolCall.CreateDir -> "Creating ${toolCall.path}"
    is AgentToolCall.ListDir -> "Listing ${toolCall.path}"
    is AgentToolCall.SearchFiles -> "Searching files for ${toolCall.query}"
    is AgentToolCall.WebSearch -> "Searching the web for ${toolCall.query}"
    is AgentToolCall.Extension -> "Running ${toolCall.toolName}"
    is AgentToolCall.QueryMarketSnapshot -> "Reading market data: ${toolCall.symbols.joinToString(", ")}"
    is AgentToolCall.RunCommand -> "Executing ${toolCall.command}"
    is AgentToolCall.GitSync ->
      listOfNotNull(
        "Git ${toolCall.action.name.lowercase()}",
        toolCall.repoFullName.takeIf { it.isNotBlank() },
      ).joinToString(" · ")
  }

@Composable
private fun ConnectorPermissionInlineCard(
  request: ConnectorApprovalRequest,
  theme: AppThemeSpec,
  onDecision: (ConnectorApprovalScope) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = theme.surface,
    border = BorderStroke(1.dp, Color(0xFFD29922).copy(alpha = 0.65f)),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth().testTag("connector_permission_card_${request.connectorId}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Shield,
          contentDescription = null,
          tint = Color(0xFFD29922),
          modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${request.connectorName} · ${request.toolName}",
            style = MaterialTheme.typography.titleSmall,
            color = theme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${request.connectorType.label} external tool requires explicit permission",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
          )
        }
      }

      if (request.declaredPermissions.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          request.declaredPermissions.forEach { perm ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = inlineConnectorRiskColor(perm.riskLevel).copy(alpha = 0.14f),
              ) {
                Text(
                  text = perm.riskLevel.label,
                  style = ShellCodeTextStyles.toolBadge,
                  color = inlineConnectorRiskColor(perm.riskLevel),
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }
              Text(
                text = perm.label,
                style = MaterialTheme.typography.bodySmall,
                color = theme.textSecondary,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }

      val argsPreview = request.argumentsJson.trim().ifBlank { "{}" }
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, theme.border),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = if (argsPreview.length > 280) "${argsPreview.take(280)}..." else argsPreview,
          style = ShellCodeTextStyles.codeSnippet,
          color = theme.textSecondary,
          modifier = Modifier.padding(8.dp),
        )
      }

      if (request.decision == null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { onDecision(ConnectorApprovalScope.ONCE) },
              shape = RoundedCornerShape(8.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = theme.accent,
                  contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("connector_allow_once_${request.requestId}"),
            ) {
              Text(
                text = stringResource(R.string.action_connector_allow_once),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            OutlinedButton(
              onClick = { onDecision(ConnectorApprovalScope.SESSION) },
              shape = RoundedCornerShape(8.dp),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("connector_allow_session_${request.requestId}"),
            ) {
              Text(
                text = stringResource(R.string.action_connector_allow_session),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          OutlinedButton(
            onClick = { onDecision(ConnectorApprovalScope.DENY) },
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, theme.danger.copy(alpha = 0.6f)),
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("connector_deny_${request.requestId}"),
          ) {
            Text(
              text = stringResource(R.string.action_connector_deny),
              color = theme.danger,
            )
          }
        }
      } else {
        val (decisionLabel, decisionColor) =
          when (request.decision) {
            ConnectorApprovalScope.ONCE -> "Approved once" to ShellTheme.colors.diffAddedText
            ConnectorApprovalScope.SESSION ->
              "Approved for this session" to ShellTheme.colors.diffAddedText
            ConnectorApprovalScope.DENY -> "Denied by user" to theme.danger
          }
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = decisionColor.copy(alpha = 0.12f),
          modifier =
            Modifier.fillMaxWidth().testTag("connector_decision_badge_${request.requestId}"),
        ) {
          Text(
            text = decisionLabel,
            style = ShellCodeTextStyles.toolBadge,
            color = decisionColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun QuickSetupConnectorInlineCard(
  prompt: QuickSetupConnectorPrompt,
  liveConnector: ConnectorItem?,
  theme: AppThemeSpec,
  onInstall: () -> Unit,
  onSaveEnv: (Map<String, String>) -> Unit,
  onOpenConnectors: () -> Unit,
) {
  val effectiveInstalled = liveConnector?.isInstalled ?: (prompt.status != ConnectionStatus.NOT_INSTALLED)
  val effectiveStatus = liveConnector?.connectionStatus ?: prompt.status
  val requiredKeys =
    (liveConnector?.requiredEnvKeys ?: prompt.requiredEnvKeys).ifEmpty { prompt.requiredEnvKeys }
  val missingKeys =
    if (liveConnector != null) {
      requiredKeys.filter { it.required && liveConnector.envVars[it.key].isNullOrBlank() }
    } else {
      requiredKeys.filter { it.required }
    }
  val envInputs = remember(prompt.connectorId) { mutableStateMapOf<String, String>() }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = theme.surface,
    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f)),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth().testTag("quick_setup_connector_card_${prompt.connectorId}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Dns,
          contentDescription = null,
          tint = theme.accent,
          modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Quick Setup · ${prompt.name}",
            style = MaterialTheme.typography.titleSmall,
            color = theme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${prompt.type.label} · ${effectiveStatus.label}",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
          )
        }
      }

      Text(
        text = prompt.description,
        style = MaterialTheme.typography.bodySmall,
        color = theme.textSecondary,
      )

      if (!effectiveInstalled) {
        Button(
          onClick = onInstall,
          shape = RoundedCornerShape(8.dp),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("quick_setup_install_${prompt.connectorId}"),
        ) {
          Text("Install ${prompt.name}")
        }
      } else if (
        effectiveStatus == ConnectionStatus.AUTH_REQUIRED || missingKeys.isNotEmpty()
      ) {
        val keysToPrompt = if (missingKeys.isNotEmpty()) missingKeys else requiredKeys
        keysToPrompt.forEach { req ->
          OutlinedTextField(
            value = envInputs[req.key] ?: "",
            onValueChange = { envInputs[req.key] = it },
            label = { Text(req.label) },
            placeholder = { Text(req.placeholder.ifBlank { req.key }) },
            singleLine = true,
            visualTransformation =
              if (req.isSecret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = theme.accent,
                unfocusedBorderColor = theme.border,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .testTag("quick_setup_env_${prompt.connectorId}_${req.key}"),
          )
        }
        Button(
          onClick = {
            val payload =
              keysToPrompt
                .mapNotNull { req ->
                  val v = envInputs[req.key]?.trim().orEmpty()
                  if (v.isNotEmpty()) req.key to v else null
                }
                .toMap()
            onSaveEnv(payload)
          },
          shape = RoundedCornerShape(8.dp),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("quick_setup_connect_${prompt.connectorId}"),
        ) {
          Text("Save Credentials & Connect")
        }
      } else {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = ShellTheme.colors.diffAddedText.copy(alpha = 0.12f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "${prompt.name} is ready (${effectiveStatus.label}).",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.diffAddedText,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }

      OutlinedButton(
        onClick = onOpenConnectors,
        shape = RoundedCornerShape(8.dp),
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("quick_setup_open_connectors_${prompt.connectorId}"),
      ) {
        Text("Open Connectors Hub")
      }
    }
  }
}

private fun inlineConnectorRiskColor(risk: RiskLevel): Color =
  when (risk) {
    RiskLevel.READ -> Color(0xFF3FB950)
    RiskLevel.WRITE -> Color(0xFFD29922)
    RiskLevel.NETWORK -> Color(0xFF58A6FF)
    RiskLevel.SYSTEM_EXEC -> Color(0xFFF85149)
  }
