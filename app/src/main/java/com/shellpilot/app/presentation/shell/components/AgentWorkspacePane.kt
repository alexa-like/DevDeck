package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.ui.theme.LocalIsDarkTheme
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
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
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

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
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()
  val isDark = LocalIsDarkTheme.current
  val isEmptyChat =
    messages.isEmpty() ||
      messages.all { it.id.startsWith("welcome-") || it.id.startsWith("ready-") }

  // 60fps Scroll Optimization:
  // Animate scroll only when a NEW message is appended to avoid layout thrashing during 50ms streaming token updates.
  // During streaming, snap to bottom only if already near bottom without interrupting user reading history.
  LaunchedEffect(messages.size) {
    if (messages.isNotEmpty()) {
      listState.animateScrollToItem(messages.lastIndex)
    }
  }

  val lastBodyLength = messages.lastOrNull()?.body?.length ?: 0
  LaunchedEffect(lastBodyLength) {
    if (messages.isNotEmpty() && !listState.isScrollInProgress) {
      val isNearBottom =
        listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 >= messages.lastIndex - 1
      if (isNearBottom) {
        listState.scrollToItem(messages.lastIndex)
      }
    }
  }

  val ambientBackgroundBrush =
    if (isDark) {
      Brush.verticalGradient(
        colors = listOf(Color(0xFF0F1117), Color(0xFF121722), Color(0xFF0F1117)),
      )
    } else {
      Brush.verticalGradient(
        colors = listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.background),
      )
    }

  Column(modifier = modifier.fillMaxSize().background(ambientBackgroundBrush)) {
    val showStatusHeader =
      !isEmptyChat ||
        isAgentRunning ||
        pendingApprovalCount > 0 ||
        livePreviewState.isTriggerVisible

    if (showStatusHeader) {
      AgentStatusHeader(
        loopState = loopState,
        isAgentRunning = isAgentRunning,
        pendingApprovalCount = pendingApprovalCount,
        llmConfig = llmConfig,
        chatModelSelection = chatModelSelection,
        isActiveLlmConfigured = isActiveLlmConfigured,
        livePreviewState = livePreviewState,
        onOpenLivePreview = {
          if (livePreviewState.isTriggerVisible) {
            onOpenLivePreview()
          } else {
            onStartOrResumeLivePreview()
            onOpenLivePreview()
          }
        },
        onAbortAgent = onAbortAgent,
        onClearChat = onClearChat,
        onInspectPendingHitl = onInspectPendingHitl,
      )
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    }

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
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          items(
            items = messages,
            key = { it.id },
            contentType = { "message" },
          ) { message ->
            AgentMessageBlock(
              message = message,
              chatBubbleStyle = chatBubbleStyle,
              onInspectToolCall = onInspectToolCall,
            )
          }
          if (livePreviewState.isTriggerVisible) {
            item(key = "live_preview_chat_card", contentType = { "preview_card" }) {
              LivePreviewChatCard(
                previewState = livePreviewState,
                onOpenPreview = onOpenLivePreview,
                onResumePreview = onStartOrResumeLivePreview,
                onStopPreview = onStopLivePreview,
              )
            }
          }
        }
      }
    }

    if (!isAgentRunning) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        val quickPrompts =
          listOf(
            "Inspect workspace & summarize files",
            "Audit code for security",
            "Review tests & propose fixes",
          )
        quickPrompts.forEachIndexed { idx, preset ->
          Surface(
            shape = CircleShape,
            color = ShellTheme.colors.surfaceSubtle.copy(alpha = 0.85f),
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.testTag("quick_prompt_$idx").clickable { onSubmitPrompt(preset) },
          ) {
            Text(
              text = preset,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
          }
        }
      }
    }

    AgentComposerBar(
      providerConfigs = providerConfigs,
      chatModelSelection = chatModelSelection,
      onSelectChatModel = onSelectChatModel,
      sandboxProviders = sandboxProviders,
      activeSandboxProviderId = activeSandboxProviderId,
      onSelectSandboxProvider = onSelectSandboxProvider,
      onOpenSandboxSettings = onOpenSandboxSettings,
      onOpenFilesWorkspace = onOpenFilesWorkspace,
      onSubmitPrompt = onSubmitPrompt,
    )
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
private fun AgentComposerBar(
  providerConfigs: List<SavedProviderConfig>,
  chatModelSelection: ChatModelSelection,
  onSelectChatModel: (ChatModelSelection) -> Unit,
  sandboxProviders: List<SavedSandboxProviderConfig>,
  activeSandboxProviderId: String,
  onSelectSandboxProvider: (String) -> Unit,
  onOpenSandboxSettings: () -> Unit,
  onOpenFilesWorkspace: () -> Unit,
  onSubmitPrompt: (String) -> Unit,
) {
  var promptText by remember { mutableStateOf("") }
  var attachMenuExpanded by remember { mutableStateOf(false) }

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .navigationBarsPadding()
        .imePadding()
        .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(24.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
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
            if (sandboxProviders.isNotEmpty()) {
              ChatInputSandboxSelector(
                sandboxProviders = sandboxProviders,
                activeSandboxProviderId = activeSandboxProviderId,
                onSelectSandbox = onSelectSandboxProvider,
                onOpenManageSandboxes = onOpenSandboxSettings,
              )
            }
          }

          Spacer(modifier = Modifier.width(8.dp))

          val canSend = promptText.isNotBlank()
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
              if (canSend) MaterialTheme.colorScheme.primary
              else ShellTheme.colors.surfaceSubtle,
            border =
              if (canSend) null
              else BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.size(38.dp).testTag("agent_send_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.Send,
                contentDescription = stringResource(R.string.cd_send_prompt),
                tint =
                  if (canSend) MaterialTheme.colorScheme.onPrimary
                  else ShellTheme.colors.secondaryText,
                modifier = Modifier.size(18.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ChatInputSandboxSelector(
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
  onOpenPreview: () -> Unit,
  onResumePreview: () -> Unit,
  onStopPreview: () -> Unit,
) {
  val isRunning = previewState.status == LivePreviewStatus.RUNNING
  val isPaused = previewState.status == LivePreviewStatus.PAUSED_IDLE
  val isError = previewState.status == LivePreviewStatus.ERROR

  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        1.dp,
        when {
          isError -> ShellTheme.colors.dangerAccent
          isRunning -> ShellTheme.colors.diffAddedText
          else -> ShellTheme.colors.border
        },
      ),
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
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Outlined.Preview,
            contentDescription = null,
            tint =
              if (isRunning) ShellTheme.colors.diffAddedText
              else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = previewState.detectedSpec?.runtimeKind?.badgeLabel ?: "PROJECT PREVIEW",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (isRunning) ShellTheme.colors.diffAddedText
              else MaterialTheme.colorScheme.onSurface,
          )
        }

        Text(
          text = previewState.sandboxProviderName,
          style = ShellCodeTextStyles.codeSnippet,
          color = ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Text(
        text =
          previewState.detectedSpec?.frameworkSummary
            ?: previewState.statusDetail.ifBlank { "Live Project Preview" },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )

      Text(
        text =
          when {
            isRunning && previewState.fullPreviewUrl.isNotBlank() ->
              "${previewState.fullPreviewUrl} · ${previewState.statusDetail}"
            isPaused -> "Paused automatically after inactivity · tap Resume to restart"
            isError -> previewState.lastError ?: "Preview encountered an error"
            else -> previewState.statusDetail.ifBlank { "Preparing sandbox preview..." }
          },
        style = ShellCodeTextStyles.codeSnippet,
        color = if (isError) ShellTheme.colors.dangerAccent else ShellTheme.colors.secondaryText,
        maxLines = 2,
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
          shape = MaterialTheme.shapes.extraSmall,
          modifier =
            Modifier.weight(1f)
              .heightIn(min = 44.dp)
              .testTag("open_live_preview_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Preview,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (isPaused) stringResource(R.string.action_resume_preview)
              else stringResource(R.string.action_live_preview),
            style = MaterialTheme.typography.labelMedium,
          )
        }

        if (isRunning ||
          previewState.status == LivePreviewStatus.STARTING ||
          previewState.status == LivePreviewStatus.INSTALLING
        ) {
          OutlinedButton(
            onClick = onStopPreview,
            shape = MaterialTheme.shapes.extraSmall,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.heightIn(min = 44.dp).testTag("stop_live_preview_button"),
          ) {
            Text(
              text = stringResource(R.string.action_stop_preview),
              style = MaterialTheme.typography.labelMedium,
              color = ShellTheme.colors.dangerAccent,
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
  chatBubbleStyle: ChatBubbleStyle = ChatBubbleStyle.CARD,
  onInspectToolCall: (AgentToolCall) -> Unit,
) {
  val bubbleShape =
    when (chatBubbleStyle) {
      ChatBubbleStyle.CARD -> MaterialTheme.shapes.small
      ChatBubbleStyle.COMPACT -> MaterialTheme.shapes.extraSmall
      ChatBubbleStyle.BUBBLE ->
        RoundedCornerShape(
          topStart = if (message.isAgent) 4.dp else 14.dp,
          topEnd = if (message.isAgent) 14.dp else 4.dp,
          bottomStart = 14.dp,
          bottomEnd = 14.dp,
        )
    }
  val containerColor =
    when (chatBubbleStyle) {
      ChatBubbleStyle.CARD ->
        if (message.isAgent) MaterialTheme.colorScheme.surface else ShellTheme.colors.surfaceSubtle
      ChatBubbleStyle.COMPACT ->
        if (message.isAgent) Color.Transparent else ShellTheme.colors.surfaceSubtle
      ChatBubbleStyle.BUBBLE ->
        if (message.isAgent) ShellTheme.colors.surfaceSubtle
        else MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    }
  val borderStroke =
    when (chatBubbleStyle) {
      ChatBubbleStyle.CARD -> BorderStroke(1.dp, ShellTheme.colors.border)
      ChatBubbleStyle.COMPACT -> null
      ChatBubbleStyle.BUBBLE ->
        BorderStroke(
          1.dp,
          if (message.isAgent) ShellTheme.colors.border
          else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        )
    }

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(if (chatBubbleStyle == ChatBubbleStyle.COMPACT) 3.dp else 6.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = if (message.isAgent) "AGENT // ORCHESTRATOR" else "OPERATOR",
        style = ShellCodeTextStyles.toolBadge,
        color = ShellTheme.colors.secondaryText,
      )
      Text(
        text = if (message.timestamp == "STREAMING") "STREAMING ●" else message.timestamp,
        style = MaterialTheme.typography.labelSmall,
        color =
          if (message.timestamp == "STREAMING") ShellTheme.colors.diffAddedText
          else ShellTheme.colors.secondaryText,
      )
    }

    Surface(
      shape = bubbleShape,
      color = containerColor,
      border = borderStroke,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(if (chatBubbleStyle == ChatBubbleStyle.COMPACT) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        SelectionContainer {
          Text(
            text = message.body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }

        if (message.toolCalls.isNotEmpty()) {
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
