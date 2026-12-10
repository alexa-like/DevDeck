package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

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
internal fun ChatInputModelSelector(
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
