package com.shellpilot.app.presentation.shell.components

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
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
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.ui.theme.LocalIsDarkTheme
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.ThemeBackdrop
import kotlin.math.sin

@Composable
fun AgentWorkspacePane(
  loopState: AgentLoopState,
  isAgentRunning: Boolean,
  messages: List<AgentMessage>,
  pendingApprovalCount: Int,
  llmConfig: LlmConfig,
  providerConfigs: List<SavedProviderConfig> = emptyList(),
  chatModelSelection: ChatModelSelection = ChatModelSelection.GlobalAuto,
  isActiveLlmConfigured: Boolean,
  onSubmitPrompt: (String) -> Unit,
  onAbortAgent: () -> Unit,
  onClearChat: () -> Unit,
  onOpenKeysVault: () -> Unit,
  onInspectToolCall: (AgentToolCall) -> Unit,
  onInspectPendingHitl: () -> Unit = {},
  onSelectChatModel: (ChatModelSelection) -> Unit = {},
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
  pendingExternalPreviewUrl: String? = null,
  onClearPendingExternalPreview: () -> Unit = {},
  onRegenerateReply: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  val activeTheme = ShellTheme.appTheme
  val isDark = activeTheme.mode == "dark"
  val context = LocalContext.current
  val visibleMessages =
    remember(messages) {
      messages.filterNot { it.id.startsWith("welcome-") || it.id.startsWith("ready-") }
    }
  val isEmptyChat = visibleMessages.isEmpty() && !isAgentRunning

  LaunchedEffect(pendingExternalPreviewUrl) {
    val targetUrl = pendingExternalPreviewUrl
    if (!targetUrl.isNullOrBlank()) {
      launchExternalBrowser(context, targetUrl)
      onClearPendingExternalPreview()
    }
  }

  // 60fps Scroll Optimization:
  // Animate scroll only when a NEW message is appended to avoid layout thrashing during 50ms streaming token updates.
  // During streaming, snap to bottom only if already near bottom without interrupting user reading history.
  LaunchedEffect(visibleMessages.size) {
    if (visibleMessages.isNotEmpty()) {
      listState.animateScrollToItem(visibleMessages.lastIndex)
    }
  }

  val lastBodyLength = visibleMessages.lastOrNull()?.body?.length ?: 0
  LaunchedEffect(lastBodyLength) {
    if (visibleMessages.isNotEmpty() && !listState.isScrollInProgress) {
      val isNearBottom =
        listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 >= visibleMessages.lastIndex - 1
      if (isNearBottom) {
        listState.scrollToItem(visibleMessages.lastIndex)
      }
    }
  }

  Box(modifier = modifier.fillMaxSize()) {
    ThemeBackdrop(
      scene = activeTheme.scene,
      theme = activeTheme,
      modifier = Modifier.fillMaxSize(),
    )

    Column(modifier = Modifier.fillMaxSize()) {

    if (isAlwaysAllowEnabled || isSessionAutoAllowEnabled) {
      Surface(
        color = ShellTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("auto_allow_active_banner"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text =
              if (isAlwaysAllowEnabled) "Auto-allow active: Always allow"
              else "Auto-allow active: This session",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.diffAddedText,
            modifier = Modifier.weight(1f),
          )
          TextButton(
            onClick = onDisableAutoAllow,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("disable_auto_allow_button"),
          ) {
            Text(
              text = "Turn Off",
              style = MaterialTheme.typography.labelSmall,
              color = ShellTheme.colors.dangerAccent,
            )
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    }

    if (!isActiveLlmConfigured) {
      Surface(
        color = ShellTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("agent_missing_key_banner"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            Icon(
              imageVector = Icons.Outlined.Key,
              contentDescription = null,
              tint = ShellTheme.colors.dangerAccent,
              modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            val missingKeyText =
              when (chatModelSelection) {
                is ChatModelSelection.GlobalAuto ->
                  "No BYOK API key bound. Add a provider key in Settings."
                is ChatModelSelection.ProviderAuto ->
                  "No BYOK key bound for ${chatModelSelection.providerName}."
                is ChatModelSelection.SpecificModel ->
                  "No BYOK key bound for ${chatModelSelection.providerName}."
              }
            Text(
              text = missingKeyText,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          Spacer(modifier = Modifier.width(6.dp))
          OutlinedButton(
            onClick = onOpenKeysVault,
            shape = MaterialTheme.shapes.extraSmall,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.heightIn(min = 40.dp).testTag("open_keys_from_agent_button"),
          ) {
            Text("Bind Key", style = MaterialTheme.typography.labelSmall)
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    }

    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      if (isEmptyChat && !livePreviewState.isTriggerVisible) {
        EmptyWelcomeState(
          isDark = isDark,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        LazyColumn(
          state = listState,
          modifier = Modifier.fillMaxSize().testTag("agent_message_list"),
          contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 76.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          item(key = "chat_timestamp_divider", contentType = { "timestamp_divider" }) {
            ChatTimestampDivider(
              label = "Today · Session active",
              theme = activeTheme,
            )
          }
          items(
            items = visibleMessages,
            key = { it.id },
            contentType = { "message" },
          ) { message ->
            AgentMessageBlock(
              message = message,
              theme = activeTheme,
              onInspectToolCall = onInspectToolCall,
              onRegenerateReply = { onRegenerateReply(message.id) },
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
                onOpenPreview = {
                  val targetUrl = livePreviewState.fullPreviewUrl
                  if (targetUrl.isNotBlank()) {
                    launchExternalBrowser(context, targetUrl)
                  }
                  onOpenLivePreview()
                },
                onResumePreview = onStartOrResumeLivePreview,
                onStopPreview = onStopLivePreview,
              )
            }
          }
        }
      }
    }

    ComposerModeStrip(
      agentMode = agentMode,
      onSelectAgentMode = onSelectAgentMode,
      isAutoAllowEnabled = isAlwaysAllowEnabled || isSessionAutoAllowEnabled,
      onToggleApprovalMode = { allowAll ->
        if (!allowAll) onDisableAutoAllow()
        onToggleApprovalMode(allowAll)
      },
      agentEffort = agentEffort,
      onSelectAgentEffort = onSelectAgentEffort,
      isThinkingEnabled = isThinkingEnabled,
      onToggleThinking = onToggleThinking,
      theme = activeTheme,
    )

    AgentComposerBar(
      providerConfigs = providerConfigs,
      chatModelSelection = chatModelSelection,
      onSelectChatModel = onSelectChatModel,
      isAgentRunning = isAgentRunning,
      onAbortAgent = onAbortAgent,
      onOpenSandboxSettings = onOpenSandboxSettings,
      onOpenFilesWorkspace = onOpenFilesWorkspace,
      onSubmitPrompt = onSubmitPrompt,
    )
    }
  }
}

@Composable
private fun EmptyWelcomeState(
  isDark: Boolean,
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

  Box(
    modifier = modifier.background(glowBrush).padding(horizontal = 28.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = stringResource(R.string.welcome_headline),
        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("empty_welcome_headline"),
      )
      Text(
        text = stringResource(R.string.welcome_subtitle),
        style = MaterialTheme.typography.bodyMedium,
        color = ShellTheme.colors.secondaryText,
        textAlign = TextAlign.Center,
        modifier = Modifier.testTag("empty_welcome_subtitle"),
      )
    }
  }
}

@Composable
private fun ComposerModeStrip(
  agentMode: AgentMode,
  onSelectAgentMode: (AgentMode) -> Unit,
  isAutoAllowEnabled: Boolean,
  onToggleApprovalMode: (Boolean) -> Unit,
  agentEffort: AgentEffort,
  onSelectAgentEffort: (AgentEffort) -> Unit,
  isThinkingEnabled: Boolean,
  onToggleThinking: (Boolean) -> Unit,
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
    ModeStripChip(
      label = agentMode.label,
      isHighlighted = agentMode == AgentMode.PLAN,
      theme = theme,
      testTag = "chip_agent_mode",
      onClick = {
        val next = if (agentMode == AgentMode.BUILD) AgentMode.PLAN else AgentMode.BUILD
        onSelectAgentMode(next)
      },
    )
    ModeStripChip(
      label = if (isAutoAllowEnabled) "Allow all" else "Ask",
      isHighlighted = isAutoAllowEnabled,
      theme = theme,
      testTag = "chip_approval_mode",
      onClick = { onToggleApprovalMode(!isAutoAllowEnabled) },
    )
    ModeStripChip(
      label = "Effort: ${agentEffort.label}",
      isHighlighted = agentEffort == AgentEffort.HIGH,
      theme = theme,
      testTag = "chip_effort",
      onClick = {
        val next =
          when (agentEffort) {
            AgentEffort.LOW -> AgentEffort.MEDIUM
            AgentEffort.MEDIUM -> AgentEffort.HIGH
            AgentEffort.HIGH -> AgentEffort.LOW
          }
        onSelectAgentEffort(next)
      },
    )
    ModeStripChip(
      label = "Thinking",
      isHighlighted = isThinkingEnabled,
      theme = theme,
      testTag = "chip_thinking_toggle",
      onClick = { onToggleThinking(!isThinkingEnabled) },
    )
  }
}

@Composable
private fun ModeStripChip(
  label: String,
  isHighlighted: Boolean,
  theme: AppThemeSpec,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = CircleShape,
    color = if (isHighlighted) theme.accent.copy(alpha = 0.16f) else theme.surface,
    border =
      BorderStroke(
        width = 1.dp,
        color = if (isHighlighted) theme.accent.copy(alpha = 0.6f) else theme.border,
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.testTag(testTag),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = if (isHighlighted) theme.accent else theme.textSecondary,
      fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Medium,
      modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
    )
  }
}

@Composable
private fun AgentComposerBar(
  providerConfigs: List<SavedProviderConfig>,
  chatModelSelection: ChatModelSelection,
  onSelectChatModel: (ChatModelSelection) -> Unit,
  isAgentRunning: Boolean,
  onAbortAgent: () -> Unit,
  onOpenSandboxSettings: () -> Unit,
  onOpenFilesWorkspace: () -> Unit,
  onSubmitPrompt: (String) -> Unit,
) {
  var promptText by remember { mutableStateOf("") }
  var attachMenuExpanded by remember { mutableStateOf(false) }
  val activeTheme = ShellTheme.appTheme

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .navigationBarsPadding()
        .imePadding()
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
        TextField(
          value = promptText,
          onValueChange = { promptText = it },
          placeholder = {
            Text(
              text = stringResource(R.string.prompt_hint),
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
                  onSubmitPrompt(promptText)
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
              }
            }

            ChatInputModelSelector(
              providerConfigs = providerConfigs,
              currentSelection = chatModelSelection,
              onSelectModel = onSelectChatModel,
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
                  onSubmitPrompt(promptText)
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
) {
  var expanded by remember { mutableStateOf(false) }
  val groupedProviders =
    remember(providerConfigs) {
      providerConfigs.filter { it.isKeyConfigured && it.enabledModelIds.isNotEmpty() }
    }

  Box {
    Surface(
      shape = CircleShape,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier =
        Modifier.heightIn(min = 34.dp)
          .clip(CircleShape)
          .testTag("chat_model_selector_button")
          .clickable { expanded = true },
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.AutoAwesome,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(14.dp),
        )
        Text(
          text = currentSelection.displayLabel(),
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Icon(
          imageVector = Icons.Outlined.KeyboardArrowDown,
          contentDescription = "Select chat model",
          tint = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.size(16.dp),
        )
      }
    }

    DropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
      modifier = Modifier.testTag("chat_model_dropdown"),
    ) {
      // Top-level Global Auto-Routing option
      DropdownMenuItem(
        text = {
          Column {
            Text(
              text = stringResource(R.string.label_model_auto),
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = "Route across all active providers by availability & task",
              style = MaterialTheme.typography.labelSmall,
              color = ShellTheme.colors.secondaryText,
            )
          }
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
        },
        trailingIcon = {
          if (currentSelection is ChatModelSelection.GlobalAuto) {
            Icon(
              imageVector = Icons.Outlined.Check,
              contentDescription = "Selected",
              modifier = Modifier.size(18.dp),
            )
          }
        },
        onClick = {
          onSelectModel(ChatModelSelection.GlobalAuto)
          expanded = false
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
            text = provider.displayName.uppercase(),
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
                  Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected",
                    modifier = Modifier.size(18.dp),
                  )
                }
              },
              onClick = {
                onSelectModel(
                  ChatModelSelection.ProviderAuto(
                    providerId = provider.providerId,
                    providerSlug = provider.slug,
                    providerName = provider.displayName,
                  )
                )
                expanded = false
              },
              modifier = Modifier.testTag("model_option_provider_auto_${provider.providerId}"),
            )
          }

          provider.enabledModelIds.forEach { modelId ->
            val isModelSelected =
              currentSelection is ChatModelSelection.SpecificModel &&
                currentSelection.providerId == provider.providerId &&
                currentSelection.modelId == modelId
            DropdownMenuItem(
              text = {
                Text(
                  text = modelId,
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              },
              trailingIcon = {
                if (isModelSelected) {
                  Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = "Selected",
                    modifier = Modifier.size(18.dp),
                  )
                }
              },
              onClick = {
                onSelectModel(
                  ChatModelSelection.SpecificModel(
                    providerId = provider.providerId,
                    providerName = provider.displayName,
                    modelId = modelId,
                  )
                )
                expanded = false
              },
              modifier = Modifier.testTag("model_option_${provider.providerId}_$modelId"),
            )
          }
        }
      }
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
            if (loopState is AgentLoopState.AwaitingApproval || loopState is AgentLoopState.Error) {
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

@Composable
private fun AgentMessageBlock(
  message: AgentMessage,
  theme: AppThemeSpec,
  onInspectToolCall: (AgentToolCall) -> Unit,
  onRegenerateReply: () -> Unit,
) {
  val clipboardManager = LocalClipboardManager.current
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
        SelectionContainer {
          Text(
            text = message.body,
            style = MaterialTheme.typography.bodyMedium,
            color = theme.textPrimary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
          )
        }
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

    if (message.body.isNotBlank()) {
      SelectionContainer {
        Text(
          text = message.body,
          style = MaterialTheme.typography.bodyMedium,
          color = if (isErrorMsg) theme.danger else theme.textPrimary,
        )
      }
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
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        message.toolCalls.forEach { call ->
          ToolCallSchemaRow(
            toolCall = call,
            onClick = { onInspectToolCall(call) },
          )
        }
      }
    }

    if (message.toolResults.isNotEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        message.toolResults.forEach { result ->
          ToolResultObservationRow(result = result)
        }
      }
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

@Composable
private fun ToolResultObservationRow(result: ToolExecutionResult) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        1.dp,
        if (result.success) ShellTheme.colors.border else ShellTheme.colors.dangerAccent,
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
  ) {
    SelectionContainer {
      Column(
        modifier = Modifier.padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = "OBSERVATION · ${result.toolName}",
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (result.success) ShellTheme.colors.diffAddedText else ShellTheme.colors.dangerAccent,
        )
        Text(
          text = result.summary,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = result.jsonPayload,
          style = ShellCodeTextStyles.codeSnippet,
          color = ShellTheme.colors.secondaryText,
          maxLines = 3,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun ToolCallSchemaRow(
  toolCall: AgentToolCall,
  onClick: () -> Unit,
) {
  val isPending =
    toolCall.requiresHitlApproval && toolCall.approvalStatus == ApprovalStatus.PENDING_APPROVAL
  val borderColor =
    if (isPending && toolCall.riskLevel == ToolRiskLevel.DESTRUCTIVE) {
      ShellTheme.colors.dangerAccent
    } else if (isPending) {
      MaterialTheme.colorScheme.onSurface
    } else {
      ShellTheme.colors.border
    }

  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, borderColor),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth()
        .testTag("tool_call_card_${toolCall.id}")
        .clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector =
              when (toolCall.approvalStatus) {
                ApprovalStatus.APPROVED,
                ApprovalStatus.AUTO_PERMITTED -> Icons.Outlined.CheckCircle
                ApprovalStatus.REJECTED -> Icons.Outlined.Close
                ApprovalStatus.PENDING_APPROVAL -> Icons.Outlined.Terminal
              },
            contentDescription = null,
            tint =
              if (isPending && toolCall.riskLevel == ToolRiskLevel.DESTRUCTIVE) {
                ShellTheme.colors.dangerAccent
              } else {
                MaterialTheme.colorScheme.onSurface
              },
            modifier = Modifier.size(15.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = toolCall.toolName,
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }

        ApprovalPill(
          status = toolCall.approvalStatus,
          isDestructive = toolCall.riskLevel == ToolRiskLevel.DESTRUCTIVE,
        )
      }

      Text(
        text = toolCall.schemaPayloadJson,
        style = ShellCodeTextStyles.codeSnippet,
        color = ShellTheme.colors.secondaryText,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      if (isPending) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = "Tap to review summary & accept or decline",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
  }
}

@Composable
private fun ApprovalPill(
  status: ApprovalStatus,
  isDestructive: Boolean,
) {
  val label =
    when (status) {
      ApprovalStatus.AUTO_PERMITTED -> "SAFE · AUTO"
      ApprovalStatus.PENDING_APPROVAL -> "HITL REVIEW"
      ApprovalStatus.APPROVED -> "APPROVED"
      ApprovalStatus.REJECTED -> "REJECTED"
    }
  val textColor =
    when {
      status == ApprovalStatus.PENDING_APPROVAL && isDestructive -> ShellTheme.colors.dangerAccent
      status == ApprovalStatus.REJECTED -> ShellTheme.colors.dangerAccent
      status == ApprovalStatus.APPROVED -> ShellTheme.colors.diffAddedText
      status == ApprovalStatus.PENDING_APPROVAL -> MaterialTheme.colorScheme.onSurface
      else -> ShellTheme.colors.secondaryText
    }
  Box(
    modifier =
      Modifier.background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.extraSmall)
        .padding(horizontal = 6.dp, vertical = 2.dp),
  ) {
    Text(
      text = label,
      style = ShellCodeTextStyles.toolBadge,
      color = textColor,
    )
  }
}
