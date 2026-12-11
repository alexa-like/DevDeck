package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentPermissionPolicy
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun ComposerModeStrip(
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
internal fun PermissionPolicySelector(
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
internal fun AgentComposerBar(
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
  onOpenGitHubHub: ((Int) -> Unit)? = null,
  onCreateUntitledWorkspace: (() -> Unit)? = null,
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
                if (onOpenGitHubHub != null) {
                  DropdownMenuItem(
                    text = { Text("Clone or Create GitHub Repo") },
                    leadingIcon = {
                      Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                      )
                    },
                    onClick = {
                      attachMenuExpanded = false
                      onOpenGitHubHub(0)
                    },
                    modifier = Modifier.testTag("composer_menu_github_hub"),
                  )
                }
                if (onCreateUntitledWorkspace != null) {
                  DropdownMenuItem(
                    text = { Text("New Workspace") },
                    leadingIcon = {
                      Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                      )
                    },
                    onClick = {
                      attachMenuExpanded = false
                      onCreateUntitledWorkspace()
                    },
                    modifier = Modifier.testTag("composer_menu_new_workspace"),
                  )
                }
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
