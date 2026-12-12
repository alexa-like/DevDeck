package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderRuntimeState
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

/**
 * Interactive visual control panel for Anthropic Claude Code CLI with live model parameters,
 * extended thinking budget selectors, prompt mode selectors, and execution triggers.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnthropicCliControlPanel(
  state: CliProviderRuntimeState,
  activeSelection: ChatModelSelection?,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val def = state.definition
  val cliId = def.cliId
  val accentColor = Color(0xFFCC6848)
  val subtleAccent = Color(0xFFFFF8F3)

  var defaultModelDraft by remember(cliId, state.config.defaultModel) {
    mutableStateOf(state.config.defaultModel.ifBlank { "claude-3-7-sonnet-20250219" })
  }
  var binaryOverrideDraft by remember(cliId, state.config.binaryPathOverride) {
    mutableStateOf(state.config.binaryPathOverride)
  }
  var extraArgsDraft by remember(cliId, state.config.extraArgs) {
    mutableStateOf(state.config.extraArgs)
  }
  var timeoutDraft by remember(cliId, state.config.timeoutSeconds) {
    mutableStateOf(state.config.timeoutSeconds.toString())
  }
  var customPromptDraft by remember(cliId) {
    mutableStateOf("Review this workspace for performance bottlenecks and propose clean fixes.")
  }
  var panelExpanded by remember(cliId) { mutableStateOf(true) }
  var modelsExpanded by remember(cliId) { mutableStateOf(false) }

  val isSelectedInChat =
    activeSelection is ChatModelSelection.SpecificModel &&
      activeSelection.providerId == def.providerId

  Card(
    modifier = modifier.fillMaxWidth().testTag("cli_provider_card_$cliId"),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.5.dp,
      if (isSelectedInChat) accentColor else if (state.isReady) accentColor.copy(alpha = 0.6f) else ShellTheme.colors.border,
    ),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          ProviderBrandAvatar(
            providerId = def.providerId,
            displayName = def.displayName,
            size = 44.dp,
          )
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = def.displayName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (isSelectedInChat) {
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  color = accentColor.copy(alpha = 0.2f),
                  border = BorderStroke(1.dp, accentColor),
                ) {
                  Text(
                    text = "ACTIVE IN CHAT",
                    style = ShellCodeTextStyles.toolBadge,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
              }
            }
            Text(
              text = buildString {
                append(state.version?.let { "v$it" } ?: "Claude Code CLI")
                if (!state.resolvedBinaryPath.isNullOrBlank()) {
                  append(" · ${state.resolvedBinaryPath}")
                }
              },
              style = ShellCodeTextStyles.codeSnippet,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        IconButtonToggle(
          expanded = panelExpanded,
          onToggle = { panelExpanded = !panelExpanded },
          testTag = "cli_config_toggle_$cliId",
        )
      }

      // Status badges
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        PanelBadge(text = state.installStatus.label, isPositive = state.installStatus == CliInstallStatus.INSTALLED, tag = "cli_install_status_$cliId")
        PanelBadge(text = state.authStatus.label, isPositive = state.authStatus == CliAuthStatus.SIGNED_IN, tag = "cli_auth_status_$cliId")
        PanelBadge(text = "${state.discoveredModels.size} MODELS", isPositive = state.discoveredModels.isNotEmpty(), tag = "cli_models_count_$cliId")
        if (state.isReady) {
          PanelBadge(text = "HEADLESS READY (-p)", isPositive = true, tag = "cli_headless_$cliId")
        }
      }

      // Errors & Test Summaries
      StatusResultBanner(
        lastError = state.lastError,
        lastErrorKind = state.lastErrorKind.name,
        lastTestSummary = state.lastTestSummary,
        lastTestSuccess = state.lastTestSuccess,
        cliId = cliId,
      )

      // Install progress bar & logs
      InstallProgressSection(state = state, cliId = cliId)

      // Primary Action Row (Install / Sign In / Recheck)
      PrimaryActionButtonsRow(
        state = state,
        def = def,
        cliId = cliId,
        onEvent = onEvent,
      )

      AnimatedVisibility(visible = panelExpanded) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
          HorizontalDivider(color = ShellTheme.colors.border)

          // 1. Live Model Parameters
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Memory, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Model Intelligence & Reasoning",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            val claudeModels = listOf(
              "claude-3-7-sonnet-20250219" to "3.7 Sonnet (Hybrid)",
              "claude-3-5-sonnet-20241022" to "3.5 Sonnet",
              "claude-3-5-haiku-20241022" to "3.5 Haiku",
              "claude-3-opus-20240229" to "3 Opus",
            )

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              claudeModels.forEach { (modelId, label) ->
                FilterChip(
                  selected = defaultModelDraft == modelId,
                  onClick = { defaultModelDraft = modelId },
                  label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                  colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor,
                  ),
                )
              }
            }

            // Extended Thinking Controls
            val thinkingActive = extraArgsDraft.contains("--thinking") || extraArgsDraft.contains("--max-thinking-tokens")
            Row(
              modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Extended Thinking Mode",
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Allocates reasoning budget for complex architectural planning",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
              Switch(
                checked = thinkingActive,
                onCheckedChange = { enable ->
                  extraArgsDraft = if (enable) {
                    if (extraArgsDraft.isBlank()) "--thinking" else "$extraArgsDraft --thinking"
                  } else {
                    extraArgsDraft
                      .replace(Regex("""--max-thinking-tokens[= ]\d+"""), "")
                      .replace("--thinking", "")
                      .trim()
                  }
                },
                colors = SwitchDefaults.colors(checkedTrackColor = accentColor),
              )
            }

            if (thinkingActive) {
              Text(
                text = "Thinking Token Budget:",
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                listOf(4096 to "4K", 8192 to "8K", 16384 to "16K", 32768 to "32K", 64000 to "64K").forEach { (tokens, label) ->
                  val tokenArg = "--max-thinking-tokens=$tokens"
                  FilterChip(
                    selected = extraArgsDraft.contains(tokenArg),
                    onClick = {
                      val cleaned = extraArgsDraft.replace(Regex("""--max-thinking-tokens[= ]\d+"""), "").trim()
                      extraArgsDraft = "$cleaned $tokenArg".trim()
                    },
                    label = { Text(label) },
                  )
                }
              }
            }
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // 2. Prompt Mode Selectors & Flags
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Tune, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Prompt Mode Selectors & Runtime Flags",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "--output-format=json" to "JSON Stream",
                "--dangerously-skip-permissions" to "Auto-Approve",
                "--verbose" to "Verbose Logs",
                "--print" to "Print Mode",
              ).forEach { (flag, label) ->
                FilterChip(
                  selected = extraArgsDraft.contains(flag),
                  onClick = {
                    extraArgsDraft = if (extraArgsDraft.contains(flag)) {
                      extraArgsDraft.replace(flag, "").trim()
                    } else {
                      if (extraArgsDraft.isBlank()) flag else "$extraArgsDraft $flag"
                    }
                  },
                  label = { Text(label) },
                )
              }
            }

            OutlinedTextField(
              value = defaultModelDraft,
              onValueChange = { defaultModelDraft = it },
              label = { Text("Model ID Override") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_default_model_input_$cliId"),
            )

            OutlinedTextField(
              value = extraArgsDraft,
              onValueChange = { extraArgsDraft = it },
              label = { Text("Claude Run Flags") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_extra_args_input_$cliId"),
            )

            OutlinedTextField(
              value = timeoutDraft,
              onValueChange = { timeoutDraft = it.filter { ch -> ch.isDigit() } },
              label = { Text("Execution Timeout (seconds)") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_timeout_input_$cliId"),
            )
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // 3. Execution Triggers & Quick Prompts
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Terminal, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Execution Triggers & Live Turn Runner",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "Code Review" to "Review the workspace for security and performance flaws.",
                "Bug Hunter" to "Find edge cases in current branch and write tests.",
                "Architecture" to "Explain the design patterns and architecture.",
                "Optimize" to "Suggest algorithms to optimize data flow latency.",
              ).forEach { (label, prompt) ->
                OutlinedButton(
                  onClick = { customPromptDraft = prompt },
                  modifier = Modifier.heightIn(min = 36.dp),
                ) {
                  Text(label, style = MaterialTheme.typography.labelSmall)
                }
              }
            }

            OutlinedTextField(
              value = customPromptDraft,
              onValueChange = { customPromptDraft = it },
              label = { Text("Test Prompt Payload") },
              minLines = 2,
              maxLines = 4,
              textStyle = MaterialTheme.typography.bodySmall,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_custom_prompt_$cliId"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = {
                  val parsedTimeout = timeoutDraft.toIntOrNull()?.coerceIn(
                    CliProviderConfig.MIN_TIMEOUT_SECONDS,
                    CliProviderConfig.MAX_TIMEOUT_SECONDS,
                  ) ?: state.config.sanitizedTimeoutSeconds

                  onEvent(
                    MainUiEvent.SaveCliProviderConfig(
                      CliProviderConfig(
                        cliId = cliId,
                        defaultModel = defaultModelDraft.trim(),
                        binaryPathOverride = binaryOverrideDraft.trim(),
                        extraArgs = extraArgsDraft.trim(),
                        timeoutSeconds = parsedTimeout,
                      )
                    )
                  )
                  onEvent(MainUiEvent.TestCliProviderPrompt(cliId))
                },
                enabled = state.isReady && !state.isTestingPrompt && !state.isInstalling,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cli_test_prompt_$cliId"),
              ) {
                if (state.isTestingPrompt) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                  Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Execute Claude Run")
              }

              Button(
                onClick = {
                  val parsedTimeout = timeoutDraft.toIntOrNull()?.coerceIn(
                    CliProviderConfig.MIN_TIMEOUT_SECONDS,
                    CliProviderConfig.MAX_TIMEOUT_SECONDS,
                  ) ?: state.config.sanitizedTimeoutSeconds

                  onEvent(
                    MainUiEvent.SaveCliProviderConfig(
                      CliProviderConfig(
                        cliId = cliId,
                        defaultModel = defaultModelDraft.trim(),
                        binaryPathOverride = binaryOverrideDraft.trim(),
                        extraArgs = extraArgsDraft.trim(),
                        timeoutSeconds = parsedTimeout,
                      )
                    )
                  )
                  if (state.isReady) {
                    onEvent(
                      MainUiEvent.SelectChatModel(
                        ChatModelSelection.SpecificModel(
                          providerId = def.providerId,
                          providerName = def.displayName,
                          modelId = defaultModelDraft.trim(),
                        )
                      )
                    )
                  }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cli_save_config_$cliId"),
              ) {
                Text(if (isSelectedInChat) "Saved & Active" else "Save & Set Chat")
              }
            }
          }
        }
      }
    }
  }
}

/**
 * Dedicated visual GUI controls and runtime configuration toggles for OpenAI Codex CLI in ShellPilot.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OpenAiCliControlPanel(
  state: CliProviderRuntimeState,
  activeSelection: ChatModelSelection?,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val def = state.definition
  val cliId = def.cliId
  val accentColor = Color(0xFF0E7C66)

  var defaultModelDraft by remember(cliId, state.config.defaultModel) {
    mutableStateOf(state.config.defaultModel.ifBlank { "gpt-4o" })
  }
  var binaryOverrideDraft by remember(cliId, state.config.binaryPathOverride) {
    mutableStateOf(state.config.binaryPathOverride)
  }
  var extraArgsDraft by remember(cliId, state.config.extraArgs) {
    mutableStateOf(state.config.extraArgs)
  }
  var timeoutDraft by remember(cliId, state.config.timeoutSeconds) {
    mutableStateOf(state.config.timeoutSeconds.toString())
  }
  var customPromptDraft by remember(cliId) {
    mutableStateOf("Write a robust unit test verifying error propagation and cancellation.")
  }
  var panelExpanded by remember(cliId) { mutableStateOf(true) }

  val isSelectedInChat =
    activeSelection is ChatModelSelection.SpecificModel &&
      activeSelection.providerId == def.providerId

  Card(
    modifier = modifier.fillMaxWidth().testTag("cli_provider_card_$cliId"),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.5.dp,
      if (isSelectedInChat) accentColor else if (state.isReady) accentColor.copy(alpha = 0.6f) else ShellTheme.colors.border,
    ),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          ProviderBrandAvatar(
            providerId = def.providerId,
            displayName = def.displayName,
            size = 44.dp,
          )
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = def.displayName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (isSelectedInChat) {
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  color = accentColor.copy(alpha = 0.2f),
                  border = BorderStroke(1.dp, accentColor),
                ) {
                  Text(
                    text = "ACTIVE IN CHAT",
                    style = ShellCodeTextStyles.toolBadge,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
              }
            }
            Text(
              text = buildString {
                append(state.version?.let { "v$it" } ?: "OpenAI Codex CLI")
                if (!state.resolvedBinaryPath.isNullOrBlank()) {
                  append(" · ${state.resolvedBinaryPath}")
                }
              },
              style = ShellCodeTextStyles.codeSnippet,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        IconButtonToggle(
          expanded = panelExpanded,
          onToggle = { panelExpanded = !panelExpanded },
          testTag = "cli_config_toggle_$cliId",
        )
      }

      // Badges
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        PanelBadge(text = state.installStatus.label, isPositive = state.installStatus == CliInstallStatus.INSTALLED, tag = "cli_install_status_$cliId")
        PanelBadge(text = state.authStatus.label, isPositive = state.authStatus == CliAuthStatus.SIGNED_IN, tag = "cli_auth_status_$cliId")
        PanelBadge(text = "${state.discoveredModels.size} MODELS", isPositive = state.discoveredModels.isNotEmpty(), tag = "cli_models_count_$cliId")
        PanelBadge(text = "CODEX PROTOCOL", isPositive = true, tag = "cli_protocol_$cliId")
      }

      StatusResultBanner(
        lastError = state.lastError,
        lastErrorKind = state.lastErrorKind.name,
        lastTestSummary = state.lastTestSummary,
        lastTestSuccess = state.lastTestSuccess,
        cliId = cliId,
      )

      InstallProgressSection(state = state, cliId = cliId)

      PrimaryActionButtonsRow(
        state = state,
        def = def,
        cliId = cliId,
        onEvent = onEvent,
      )

      AnimatedVisibility(visible = panelExpanded) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
          HorizontalDivider(color = ShellTheme.colors.border)

          // 1. OpenAI Flagship Models & Reasoning Effort
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Memory, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "OpenAI Model & Reasoning Effort",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            val openAiModels = listOf(
              "gpt-4o" to "GPT-4o (Omni)",
              "gpt-4o-mini" to "GPT-4o Mini",
              "o3-mini" to "o3-mini (Code)",
              "o1" to "o1 (Deep)",
              "gpt-4.5-preview" to "GPT-4.5 Preview",
            )

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              openAiModels.forEach { (modelId, label) ->
                FilterChip(
                  selected = defaultModelDraft == modelId,
                  onClick = { defaultModelDraft = modelId },
                  label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                  colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor,
                  ),
                )
              }
            }

            val isReasoningModel = defaultModelDraft.startsWith("o1") || defaultModelDraft.startsWith("o3")
            if (isReasoningModel) {
              Text(
                text = "Reasoning Effort for $defaultModelDraft:",
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                listOf("low" to "Low Effort", "medium" to "Medium Effort", "high" to "High Effort").forEach { (effort, label) ->
                  val flag = "--reasoning-effort=$effort"
                  FilterChip(
                    selected = extraArgsDraft.contains(flag),
                    onClick = {
                      val cleaned = extraArgsDraft.replace(Regex("""--reasoning-effort[= ]\w+"""), "").trim()
                      extraArgsDraft = "$cleaned $flag".trim()
                    },
                    label = { Text(label) },
                  )
                }
              }
            }
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // 2. Runtime Configuration Toggles
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Tune, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Runtime Configuration Toggles",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "--format=json" to "JSON Mode",
                "--pure" to "Pure Sandbox",
                "--stream" to "Live Stream",
                "--verbose" to "Verbose Trace",
              ).forEach { (flag, label) ->
                FilterChip(
                  selected = extraArgsDraft.contains(flag),
                  onClick = {
                    extraArgsDraft = if (extraArgsDraft.contains(flag)) {
                      extraArgsDraft.replace(flag, "").trim()
                    } else {
                      if (extraArgsDraft.isBlank()) flag else "$extraArgsDraft $flag"
                    }
                  },
                  label = { Text(label) },
                )
              }
            }

            OutlinedTextField(
              value = defaultModelDraft,
              onValueChange = { defaultModelDraft = it },
              label = { Text("OpenAI Model Target") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_default_model_input_$cliId"),
            )

            OutlinedTextField(
              value = extraArgsDraft,
              onValueChange = { extraArgsDraft = it },
              label = { Text("Codex Extra Arguments") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_extra_args_input_$cliId"),
            )

            OutlinedTextField(
              value = timeoutDraft,
              onValueChange = { timeoutDraft = it.filter { ch -> ch.isDigit() } },
              label = { Text("Execution Timeout (seconds)") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_timeout_input_$cliId"),
            )
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // 3. Execution Triggers & Turn Runner
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Terminal, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Execution Triggers & Prompt Runner",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "Security Audit" to "Perform a zero-trust security audit on current files.",
                "Refactor Query" to "Refactor data queries for maximum cache efficiency.",
                "Write Docs" to "Generate comprehensive Markdown docs for the API.",
              ).forEach { (label, prompt) ->
                OutlinedButton(
                  onClick = { customPromptDraft = prompt },
                  modifier = Modifier.heightIn(min = 36.dp),
                ) {
                  Text(label, style = MaterialTheme.typography.labelSmall)
                }
              }
            }

            OutlinedTextField(
              value = customPromptDraft,
              onValueChange = { customPromptDraft = it },
              label = { Text("Codex Turn Payload") },
              minLines = 2,
              maxLines = 4,
              textStyle = MaterialTheme.typography.bodySmall,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_custom_prompt_$cliId"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = {
                  val parsedTimeout = timeoutDraft.toIntOrNull()?.coerceIn(
                    CliProviderConfig.MIN_TIMEOUT_SECONDS,
                    CliProviderConfig.MAX_TIMEOUT_SECONDS,
                  ) ?: state.config.sanitizedTimeoutSeconds

                  onEvent(
                    MainUiEvent.SaveCliProviderConfig(
                      CliProviderConfig(
                        cliId = cliId,
                        defaultModel = defaultModelDraft.trim(),
                        binaryPathOverride = binaryOverrideDraft.trim(),
                        extraArgs = extraArgsDraft.trim(),
                        timeoutSeconds = parsedTimeout,
                      )
                    )
                  )
                  onEvent(MainUiEvent.TestCliProviderPrompt(cliId))
                },
                enabled = state.isReady && !state.isTestingPrompt && !state.isInstalling,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cli_test_prompt_$cliId"),
              ) {
                if (state.isTestingPrompt) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                  Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Execute Codex Run")
              }

              Button(
                onClick = {
                  val parsedTimeout = timeoutDraft.toIntOrNull()?.coerceIn(
                    CliProviderConfig.MIN_TIMEOUT_SECONDS,
                    CliProviderConfig.MAX_TIMEOUT_SECONDS,
                  ) ?: state.config.sanitizedTimeoutSeconds

                  onEvent(
                    MainUiEvent.SaveCliProviderConfig(
                      CliProviderConfig(
                        cliId = cliId,
                        defaultModel = defaultModelDraft.trim(),
                        binaryPathOverride = binaryOverrideDraft.trim(),
                        extraArgs = extraArgsDraft.trim(),
                        timeoutSeconds = parsedTimeout,
                      )
                    )
                  )
                  if (state.isReady) {
                    onEvent(
                      MainUiEvent.SelectChatModel(
                        ChatModelSelection.SpecificModel(
                          providerId = def.providerId,
                          providerName = def.displayName,
                          modelId = defaultModelDraft.trim(),
                        )
                      )
                    )
                  }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cli_save_config_$cliId"),
              ) {
                Text(if (isSelectedInChat) "Saved & Active" else "Save & Set Chat")
              }
            }
          }
        }
      }
    }
  }
}

/**
 * Advanced interactive control card for Google Antigravity CLI with live configuration flags
 * and status indicators.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AntigravityCliControlCard(
  state: CliProviderRuntimeState,
  activeSelection: ChatModelSelection?,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val def = state.definition
  val cliId = def.cliId
  val accentColor = Color(0xFF4F8FF7)
  val deepContainer = Color(0xFF1D3557)

  var defaultModelDraft by remember(cliId, state.config.defaultModel) {
    mutableStateOf(state.config.defaultModel.ifBlank { "gemini-2.5-pro" })
  }
  var binaryOverrideDraft by remember(cliId, state.config.binaryPathOverride) {
    mutableStateOf(state.config.binaryPathOverride)
  }
  var extraArgsDraft by remember(cliId, state.config.extraArgs) {
    mutableStateOf(state.config.extraArgs)
  }
  var timeoutDraft by remember(cliId, state.config.timeoutSeconds) {
    mutableStateOf(state.config.timeoutSeconds.toString())
  }
  var customPromptDraft by remember(cliId) {
    mutableStateOf("Analyze workspace project context and output structural dependency graph.")
  }
  var panelExpanded by remember(cliId) { mutableStateOf(true) }

  val isSelectedInChat =
    activeSelection is ChatModelSelection.SpecificModel &&
      activeSelection.providerId == def.providerId

  Card(
    modifier = modifier.fillMaxWidth().testTag("cli_provider_card_$cliId"),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.5.dp,
      if (isSelectedInChat) accentColor else if (state.isReady) accentColor.copy(alpha = 0.6f) else ShellTheme.colors.border,
    ),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          ProviderBrandAvatar(
            providerId = def.providerId,
            displayName = def.displayName,
            size = 44.dp,
          )
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = def.displayName,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (isSelectedInChat) {
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  color = accentColor.copy(alpha = 0.2f),
                  border = BorderStroke(1.dp, accentColor),
                ) {
                  Text(
                    text = "ACTIVE IN CHAT",
                    style = ShellCodeTextStyles.toolBadge,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                  )
                }
              }
            }
            Text(
              text = buildString {
                append(state.version?.let { "v$it" } ?: "Google Antigravity CLI")
                if (!state.resolvedBinaryPath.isNullOrBlank()) {
                  append(" · ${state.resolvedBinaryPath}")
                }
              },
              style = ShellCodeTextStyles.codeSnippet,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        IconButtonToggle(
          expanded = panelExpanded,
          onToggle = { panelExpanded = !panelExpanded },
          testTag = "cli_config_toggle_$cliId",
        )
      }

      // Live Status Indicators
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        PanelBadge(text = state.installStatus.label, isPositive = state.installStatus == CliInstallStatus.INSTALLED, tag = "cli_install_status_$cliId")
        PanelBadge(text = state.authStatus.label, isPositive = state.authStatus == CliAuthStatus.SIGNED_IN, tag = "cli_auth_status_$cliId")
        PanelBadge(text = "${state.discoveredModels.size} GEMINI MODELS", isPositive = state.discoveredModels.isNotEmpty(), tag = "cli_models_count_$cliId")
        if (state.isReady) {
          PanelBadge(text = "AGY ENGINE ONLINE", isPositive = true, tag = "cli_engine_$cliId")
        }
      }

      StatusResultBanner(
        lastError = state.lastError,
        lastErrorKind = state.lastErrorKind.name,
        lastTestSummary = state.lastTestSummary,
        lastTestSuccess = state.lastTestSuccess,
        cliId = cliId,
      )

      InstallProgressSection(state = state, cliId = cliId)

      PrimaryActionButtonsRow(
        state = state,
        def = def,
        cliId = cliId,
        onEvent = onEvent,
      )

      AnimatedVisibility(visible = panelExpanded) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
          HorizontalDivider(color = ShellTheme.colors.border)

          // 1. Live Configuration Flags & Gemini Models
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Memory, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Gemini Models & Thinking Flags",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            val geminiModels = listOf(
              "gemini-2.5-pro" to "2.5 Pro (Multimodal Reasoning)",
              "gemini-2.5-flash" to "2.5 Flash (Frontier Speed)",
              "gemini-2.0-flash" to "2.0 Flash (Workhorse)",
              "gemini-2.0-flash-thinking-exp" to "2.0 Thinking Exp",
            )

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              geminiModels.forEach { (modelId, label) ->
                FilterChip(
                  selected = defaultModelDraft == modelId,
                  onClick = { defaultModelDraft = modelId },
                  label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                  colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.2f),
                    selectedLabelColor = accentColor,
                  ),
                )
              }
            }

            // Live Flag Toggles
            Text(
              text = "Live Configuration Flags:",
              style = MaterialTheme.typography.labelSmall,
              color = ShellTheme.colors.secondaryText,
            )

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "--thinking" to "Thinking Mode",
                "--multimodal" to "Multimodal Context",
                "--safe-mode" to "Safe Execution",
                "--format=json" to "JSON Stream",
                "--no-banner" to "Silent Banner",
                "--verbose" to "Verbose Telemetry",
              ).forEach { (flag, label) ->
                FilterChip(
                  selected = extraArgsDraft.contains(flag),
                  onClick = {
                    extraArgsDraft = if (extraArgsDraft.contains(flag)) {
                      extraArgsDraft.replace(flag, "").trim()
                    } else {
                      if (extraArgsDraft.isBlank()) flag else "$extraArgsDraft $flag"
                    }
                  },
                  label = { Text(label) },
                )
              }
            }

            OutlinedTextField(
              value = defaultModelDraft,
              onValueChange = { defaultModelDraft = it },
              label = { Text("Antigravity Model ID") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_default_model_input_$cliId"),
            )

            OutlinedTextField(
              value = extraArgsDraft,
              onValueChange = { extraArgsDraft = it },
              label = { Text("Live Antigravity Flags") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_extra_args_input_$cliId"),
            )

            OutlinedTextField(
              value = timeoutDraft,
              onValueChange = { timeoutDraft = it.filter { ch -> ch.isDigit() } },
              label = { Text("Execution Timeout (seconds)") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_timeout_input_$cliId"),
            )
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // 2. Diagnostics & Interactive Execution Triggers
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Terminal, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
              Text(
                text = "Diagnostics & Prompt Runner",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              listOf(
                "Telemetry Probe" to "Test PRoot host communication and output diagnostic telemetry.",
                "Structure Analysis" to "Analyze repository layout and detect dependency graphs.",
                "Safety Check" to "Verify sandbox boundary security and file access gates.",
              ).forEach { (label, prompt) ->
                OutlinedButton(
                  onClick = { customPromptDraft = prompt },
                  modifier = Modifier.heightIn(min = 36.dp),
                ) {
                  Text(label, style = MaterialTheme.typography.labelSmall)
                }
              }
            }

            OutlinedTextField(
              value = customPromptDraft,
              onValueChange = { customPromptDraft = it },
              label = { Text("Antigravity Diagnostic Prompt") },
              minLines = 2,
              maxLines = 4,
              textStyle = MaterialTheme.typography.bodySmall,
              colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = accentColor),
              modifier = Modifier.fillMaxWidth().testTag("cli_custom_prompt_$cliId"),
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = {
                  val parsedTimeout = timeoutDraft.toIntOrNull()?.coerceIn(
                    CliProviderConfig.MIN_TIMEOUT_SECONDS,
                    CliProviderConfig.MAX_TIMEOUT_SECONDS,
                  ) ?: state.config.sanitizedTimeoutSeconds

                  onEvent(
                    MainUiEvent.SaveCliProviderConfig(
                      CliProviderConfig(
                        cliId = cliId,
                        defaultModel = defaultModelDraft.trim(),
                        binaryPathOverride = binaryOverrideDraft.trim(),
                        extraArgs = extraArgsDraft.trim(),
                        timeoutSeconds = parsedTimeout,
                      )
                    )
                  )
                  onEvent(MainUiEvent.TestCliProviderPrompt(cliId))
                },
                enabled = state.isReady && !state.isTestingPrompt && !state.isInstalling,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1D4ED8)),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cli_test_prompt_$cliId"),
              ) {
                if (state.isTestingPrompt) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                  Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Run Antigravity Turn")
              }

              Button(
                onClick = {
                  val parsedTimeout = timeoutDraft.toIntOrNull()?.coerceIn(
                    CliProviderConfig.MIN_TIMEOUT_SECONDS,
                    CliProviderConfig.MAX_TIMEOUT_SECONDS,
                  ) ?: state.config.sanitizedTimeoutSeconds

                  onEvent(
                    MainUiEvent.SaveCliProviderConfig(
                      CliProviderConfig(
                        cliId = cliId,
                        defaultModel = defaultModelDraft.trim(),
                        binaryPathOverride = binaryOverrideDraft.trim(),
                        extraArgs = extraArgsDraft.trim(),
                        timeoutSeconds = parsedTimeout,
                      )
                    )
                  )
                  if (state.isReady) {
                    onEvent(
                      MainUiEvent.SelectChatModel(
                        ChatModelSelection.SpecificModel(
                          providerId = def.providerId,
                          providerName = def.displayName,
                          modelId = defaultModelDraft.trim(),
                        )
                      )
                    )
                  }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cli_save_config_$cliId"),
              ) {
                Text(if (isSelectedInChat) "Saved & Active" else "Save & Set Chat")
              }
            }
          }
        }
      }
    }
  }
}

// -----------------------------------------------------------------------------
// Shared internal UI helpers
// -----------------------------------------------------------------------------

@Composable
private fun IconButtonToggle(
  expanded: Boolean,
  onToggle: () -> Unit,
  testTag: String,
) {
  TextButton(
    onClick = onToggle,
    modifier = Modifier.heightIn(min = 40.dp).testTag(testTag),
  ) {
    Icon(
      imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
private fun PanelBadge(
  text: String,
  isPositive: Boolean,
  tag: String,
) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(
      1.dp,
      if (isPositive) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
    ),
    modifier = Modifier.testTag(tag),
  ) {
    Text(
      text = text.uppercase(),
      style = ShellCodeTextStyles.toolBadge,
      color = if (isPositive) ShellTheme.colors.diffAddedText else ShellTheme.colors.secondaryText,
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
    )
  }
}

@Composable
private fun StatusResultBanner(
  lastError: String?,
  lastErrorKind: String,
  lastTestSummary: String?,
  lastTestSuccess: Boolean?,
  cliId: String,
) {
  if (!lastError.isNullOrBlank()) {
    Surface(
      shape = MaterialTheme.shapes.extraSmall,
      color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
      modifier = Modifier.fillMaxWidth().testTag("cli_error_$cliId"),
    ) {
      Text(
        text = "$lastErrorKind: ${lastError.take(500)}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(10.dp),
      )
    }
  }

  if (!lastTestSummary.isNullOrBlank()) {
    Surface(
      shape = MaterialTheme.shapes.extraSmall,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(
        1.dp,
        if (lastTestSuccess == true) ShellTheme.colors.diffAddedText else MaterialTheme.colorScheme.error,
      ),
      modifier = Modifier.fillMaxWidth().testTag("cli_test_result_$cliId"),
    ) {
      Text(
        text = lastTestSummary,
        style = MaterialTheme.typography.bodySmall,
        color = if (lastTestSuccess == true) ShellTheme.colors.diffAddedText else MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(10.dp),
      )
    }
  }
}

@Composable
private fun InstallProgressSection(
  state: CliProviderRuntimeState,
  cliId: String,
) {
  if (state.isInstalling) {
    val progressFraction = remember(state.installLogLines) {
      state.installLogLines.lastOrNull()?.let { line ->
        Regex("""\((\d{1,3})%\)""").find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
          ?.coerceIn(0, 100)
          ?.div(100f)
      }
    }
    if (progressFraction != null) {
      LinearProgressIndicator(
        progress = { progressFraction },
        modifier = Modifier.fillMaxWidth().testTag("cli_install_progress_$cliId"),
      )
    } else {
      LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth().testTag("cli_install_progress_$cliId"),
      )
    }
  }

  val showInstallLogs = state.installLogLines.isNotEmpty() &&
    (state.isInstalling || state.installStatus == CliInstallStatus.ERROR || !state.lastError.isNullOrBlank())
  if (showInstallLogs) {
    Surface(
      shape = MaterialTheme.shapes.extraSmall,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      modifier = Modifier.fillMaxWidth().testTag("cli_install_log_$cliId"),
    ) {
      Text(
        text = state.installLogLines.takeLast(if (state.isInstalling) 12 else 8).joinToString("\n"),
        style = ShellCodeTextStyles.codeSnippet,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(10.dp),
      )
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrimaryActionButtonsRow(
  state: CliProviderRuntimeState,
  def: com.shellpilot.app.domain.model.CliProviderDefinition,
  cliId: String,
  onEvent: (MainUiEvent) -> Unit,
) {
  FlowRow(
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (
      (def.npmPackageName.isNotBlank() || def.installHint.startsWith("pip")) &&
      (state.installStatus == CliInstallStatus.MISSING || state.installStatus == CliInstallStatus.ERROR || state.isInstalling)
    ) {
      Button(
        onClick = { onEvent(MainUiEvent.InstallCliProvider(cliId)) },
        enabled = !state.isInstalling && !state.isChecking,
        modifier = Modifier.heightIn(min = 48.dp).testTag("cli_install_$cliId"),
      ) {
        if (state.isInstalling) {
          CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
          Spacer(modifier = Modifier.width(6.dp))
        }
        Text(stringResource(R.string.cli_action_install))
      }
      if (state.isInstalling) {
        OutlinedButton(
          onClick = { onEvent(MainUiEvent.CancelCliInstall(cliId)) },
          modifier = Modifier.heightIn(min = 48.dp).testTag("cli_cancel_install_$cliId"),
        ) {
          Text(stringResource(R.string.cli_action_cancel_install))
        }
      }
    }

    if (state.authStatus == CliAuthStatus.SIGNED_IN) {
      OutlinedButton(
        onClick = { onEvent(MainUiEvent.SignOutCliProvider(cliId)) },
        enabled = !state.isChecking && !state.isLoggingIn && !state.isInstalling,
        modifier = Modifier.heightIn(min = 48.dp).testTag("cli_sign_out_$cliId"),
      ) {
        Text(stringResource(R.string.cli_action_sign_out))
      }
    } else {
      Button(
        onClick = { onEvent(MainUiEvent.StartCliSignIn(cliId)) },
        enabled = state.installStatus == CliInstallStatus.INSTALLED && !state.isChecking && !state.isLoggingIn && !state.isInstalling,
        modifier = Modifier.heightIn(min = 48.dp).testTag("cli_sign_in_$cliId"),
      ) {
        Text(stringResource(R.string.cli_action_sign_in))
      }
    }

    OutlinedButton(
      onClick = { onEvent(MainUiEvent.RefreshCliProvider(cliId)) },
      enabled = !state.isChecking && !state.isInstalling,
      modifier = Modifier.heightIn(min = 48.dp).testTag("cli_recheck_$cliId"),
    ) {
      if (state.isChecking) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(6.dp))
      }
      Text(stringResource(R.string.cli_action_recheck))
    }

    OutlinedButton(
      onClick = { onEvent(MainUiEvent.RefreshCliProviderModels(cliId)) },
      enabled = state.installStatus == CliInstallStatus.INSTALLED && !state.isChecking && !state.isInstalling,
      modifier = Modifier.heightIn(min = 48.dp).testTag("cli_refresh_models_$cliId"),
    ) {
      Text(stringResource(R.string.cli_action_refresh_models))
    }
  }
}
