package com.shellpilot.app.presentation.shell.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CliAuthSessionState
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderRuntimeState
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.presentation.shell.NotificationTone
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun CliProvidersPane(
  uiState: MainUiState,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  val runtimeStates =
    remember(uiState.cliProviderStates) {
      CliProviderCatalog.DEFAULT_DEFINITIONS.associate { definition ->
        definition.cliId to
          (uiState.cliProviderStates[definition.cliId] ?: CliProviderRuntimeState(definition = definition))
      }
    }
  val needsProotBanner =
    !uiState.prootEnvironment.isRootfsReady ||
      runtimeStates.values.any { it.installStatus == CliInstallStatus.PROOT_NOT_READY }

  Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("cli_providers_pane"),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      item {
        CliHeaderCard(
          isRefreshing = uiState.isRefreshingCliProviders,
          onRefreshAll = { onEvent(MainUiEvent.RefreshCliProviders) },
        )
      }

      if (needsProotBanner) {
        item {
          CliProotBannerCard(
            isReady = uiState.prootEnvironment.isRootfsReady,
            onOpenSandbox = { onEvent(MainUiEvent.SelectSettingsSection(com.shellpilot.app.domain.model.SettingsSection.SANDBOX)) },
          )
        }
      }

      items(CliProviderCatalog.DEFAULT_DEFINITIONS, key = { it.cliId }) { definition ->
        val runtimeState = runtimeStates[definition.cliId] ?: CliProviderRuntimeState(definition = definition)
        when (definition.cliId) {
          "claude" ->
            AnthropicCliControlPanel(
              state = runtimeState,
              activeSelection = uiState.chatModelSelection,
              onEvent = onEvent,
            )
          "codex" ->
            OpenAiCliControlPanel(
              state = runtimeState,
              activeSelection = uiState.chatModelSelection,
              onEvent = onEvent,
            )
          "antigravity" ->
            AntigravityCliControlCard(
              state = runtimeState,
              activeSelection = uiState.chatModelSelection,
              onEvent = onEvent,
            )
          else ->
            CliProviderCard(
              state = runtimeState,
              activeSelection = uiState.chatModelSelection,
              onEvent = onEvent,
            )
        }
      }
    }

    val authSession = uiState.cliAuthSession
    if (authSession != null) {
      CliAuthSessionDialog(
        session = authSession,
        onSendInput = { input -> onEvent(MainUiEvent.SendCliSignInInput(input)) },
        onSendRawInput = { raw -> onEvent(MainUiEvent.SendCliRawSignInInput(raw)) },
        onSendInterrupt = { onEvent(MainUiEvent.SendCliSignInInterrupt) },
        onCancel = { onEvent(MainUiEvent.CancelCliSignIn) },
        onDismiss = { onEvent(MainUiEvent.DismissCliAuthSession) },
        onNotify = { msg -> onEvent(MainUiEvent.ShowNotification(msg, NotificationTone.INFO)) },
      )
    }
  }
}

@Composable
internal fun CliInstallSizeEstimate(
  state: CliProviderRuntimeState,
  cliId: String,
) {
  if (
    state.definition.npmPackageName.isBlank() ||
      state.isInstalling ||
      (state.installStatus != CliInstallStatus.MISSING && state.installStatus != CliInstallStatus.ERROR)
  ) return

  val estimate = state.installDownloadEstimateBytes
  val text =
    when {
      state.isCheckingInstallSize -> "Checking package download size…"
      estimate != null -> {
        val qualifier = if (state.installDownloadEstimateIsComplete) "" else " (dependencies may add more)"
        "Estimated download: about ${formatCliMegabytes(estimate)} MB$qualifier"
      }
      !state.installDownloadEstimateError.isNullOrBlank() -> "Download size estimate unavailable"
      else -> null
    } ?: return

  Text(
    text = text,
    style = MaterialTheme.typography.bodySmall,
    color = ShellTheme.colors.secondaryText,
    modifier = Modifier.testTag("cli_install_size_$cliId"),
  )
}

@Composable
internal fun CliInstallProgressSection(
  state: CliProviderRuntimeState,
  cliId: String,
) {
  if (state.isInstalling) {
    val progress = state.installDownloadProgress
    val totalBytes = progress?.totalBytes?.takeIf { it > 0L }
    val fraction =
      if (progress != null && totalBytes != null) {
        (progress.downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
      } else {
        null
      }
    if (fraction != null) {
      LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier.fillMaxWidth().testTag("cli_install_progress_$cliId"),
      )
    } else {
      LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth().testTag("cli_install_progress_$cliId"),
      )
    }

    val status =
      if (progress == null) {
        "Installing in Ubuntu…"
      } else if (totalBytes != null) {
        val percent = (progress.downloadedBytes * 100L / totalBytes).toInt().coerceIn(0, 100)
        "Downloading ${progress.packageName}: ${formatCliMegabytes(progress.downloadedBytes)} / " +
          "${formatCliMegabytes(totalBytes)} MB ($percent%)"
      } else {
        "Downloading ${progress.packageName}: ${formatCliMegabytes(progress.downloadedBytes)} MB"
      }
    Text(
      text = status,
      style = ShellCodeTextStyles.codeSnippet,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.testTag("cli_install_progress_label_$cliId"),
    )
  }

  if (
    !state.isInstalling &&
      state.installLogLines.isNotEmpty() &&
      (state.installStatus == CliInstallStatus.ERROR || !state.lastError.isNullOrBlank())
  ) {
    Surface(
      shape = MaterialTheme.shapes.extraSmall,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      modifier = Modifier.fillMaxWidth().testTag("cli_install_log_$cliId"),
    ) {
      Text(
        text = state.installLogLines.takeLast(8).joinToString("\n"),
        style = ShellCodeTextStyles.codeSnippet,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(10.dp),
      )
    }
  }
}

private fun formatCliMegabytes(bytes: Long): String =
  String.format(java.util.Locale.US, "%.1f", bytes / (1024.0 * 1024.0))

@Composable
private fun CliHeaderCard(
  isRefreshing: Boolean,
  onRefreshAll: () -> Unit,
) {
  Card(
    modifier = Modifier.fillMaxWidth().testTag("cli_providers_header_card"),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, ShellTheme.colors.border),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Outlined.Terminal,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
          )
          Text(
            text = stringResource(R.string.cli_providers_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        OutlinedButton(
          onClick = onRefreshAll,
          enabled = !isRefreshing,
          modifier = Modifier.heightIn(min = 48.dp).testTag("cli_refresh_all_button"),
        ) {
          if (isRefreshing) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
          }
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.cli_action_recheck))
        }
      }
      Text(
        text = stringResource(R.string.cli_providers_subtitle),
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )
      Surface(
        shape = MaterialTheme.shapes.small,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Outlined.Security,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = stringResource(R.string.cli_tools_disabled_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
  }
}

@Composable
private fun CliProotBannerCard(
  isReady: Boolean,
  onOpenSandbox: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
    modifier = Modifier.fillMaxWidth().testTag("cli_proot_banner"),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Outlined.Warning,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.error,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = if (isReady) "PRoot CLI bridge unavailable" else "Ubuntu PRoot Linux required",
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
      Text(
        text = "OpenCode and Kilo CLIs execute inside DevDeck's Ubuntu PRoot sandbox so credentials and CLI binaries stay isolated from Android.",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )
      OutlinedButton(
        onClick = onOpenSandbox,
        modifier = Modifier.heightIn(min = 48.dp).testTag("cli_open_sandbox_setup_button"),
      ) {
        Text(stringResource(R.string.cli_action_open_sandbox_setup))
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CliProviderCard(
  state: CliProviderRuntimeState,
  activeSelection: ChatModelSelection,
  onEvent: (MainUiEvent) -> Unit,
) {
  val def = state.definition
  val cliId = def.cliId
  var configExpanded by remember(cliId) { mutableStateOf(false) }
  var modelsExpanded by remember(cliId) { mutableStateOf(false) }

  var defaultModelDraft by remember(cliId, state.config.defaultModel) {
    mutableStateOf(state.config.defaultModel)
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

  Card(
    modifier = Modifier.fillMaxWidth().testTag("cli_provider_card_$cliId"),
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border =
      BorderStroke(
        1.dp,
        if (state.isReady) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
      ),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          ProviderBrandAvatar(
            providerId = def.providerId,
            displayName = def.displayName,
            size = 40.dp,
          )
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = def.displayName,
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                buildString {
                  append(state.version?.let { "v$it" } ?: def.installHint)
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

        if (state.isReady) {
          Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = "${def.displayName} ready",
            tint = ShellTheme.colors.diffAddedText,
            modifier = Modifier.size(18.dp),
          )
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        StatusBadge(
          text = state.installStatus.label,
          isPositive = state.installStatus == CliInstallStatus.INSTALLED,
          tag = "cli_install_status_$cliId",
        )
        StatusBadge(
          text = state.authStatus.label,
          isPositive = state.authStatus == CliAuthStatus.SIGNED_IN,
          tag = "cli_auth_status_$cliId",
        )
        StatusBadge(
          text = "${state.discoveredModels.size} MODELS",
          isPositive = state.discoveredModels.isNotEmpty(),
          tag = "cli_models_count_$cliId",
        )
      }

      Text(
        text =
          state.authDetail?.takeIf { it.isNotBlank() }
            ?: "Auth store: ${def.authStoreHint}",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )

      if (!state.lastError.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
          modifier = Modifier.fillMaxWidth().testTag("cli_error_$cliId"),
        ) {
          Text(
            text = "${state.lastErrorKind.name}: ${state.lastError.take(500)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      if (!state.lastTestSummary.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border =
            BorderStroke(
              1.dp,
              if (state.lastTestSuccess == true) ShellTheme.colors.diffAddedText
              else MaterialTheme.colorScheme.error,
            ),
          modifier = Modifier.fillMaxWidth().testTag("cli_test_result_$cliId"),
        ) {
          Text(
            text = state.lastTestSummary,
            style = MaterialTheme.typography.bodySmall,
            color =
              if (state.lastTestSuccess == true) ShellTheme.colors.diffAddedText
              else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      CliInstallProgressSection(state = state, cliId = cliId)

      CliInstallSizeEstimate(state = state, cliId = cliId)
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (
          (def.npmPackageName.isNotBlank() || def.installHint.startsWith("pip")) &&
            (state.installStatus == CliInstallStatus.MISSING ||
              state.installStatus == CliInstallStatus.ERROR ||
              state.isInstalling)
        ) {
          Button(
            onClick = { onEvent(MainUiEvent.InstallCliProvider(cliId)) },
            enabled = !state.isInstalling && !state.isChecking && !state.isCheckingInstallSize,
            modifier = Modifier.heightIn(min = 48.dp).testTag("cli_install_$cliId"),
          ) {
            if (state.isInstalling) {
              CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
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
            enabled =
              state.installStatus == CliInstallStatus.INSTALLED &&
                !state.isChecking &&
                !state.isLoggingIn &&
                !state.isInstalling,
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

        OutlinedButton(
          onClick = { onEvent(MainUiEvent.TestCliProviderPrompt(cliId)) },
          enabled = state.isReady && !state.isTestingPrompt && !state.isInstalling,
          modifier = Modifier.heightIn(min = 48.dp).testTag("cli_test_prompt_$cliId"),
        ) {
          if (state.isTestingPrompt) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
          }
          Text(stringResource(R.string.cli_action_test_prompt))
        }
      }

      if (state.discoveredModels.isNotEmpty()) {
        HorizontalDivider(color = ShellTheme.colors.border)
        TextButton(
          onClick = { modelsExpanded = !modelsExpanded },
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cli_models_toggle_$cliId"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Discovered Models (${state.discoveredModels.size})",
              style = MaterialTheme.typography.labelLarge,
            )
            Icon(
              imageVector = if (modelsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
              contentDescription = null,
            )
          }
        }

        if (modelsExpanded) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.discoveredModels.take(15).forEach { model ->
              val isSelectedInChat =
                activeSelection is ChatModelSelection.SpecificModel &&
                  activeSelection.providerId == def.providerId &&
                  activeSelection.modelId == model.id
              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = ShellTheme.colors.surfaceSubtle,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      text = model.id,
                      style = ShellCodeTextStyles.codeSnippet,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text =
                        buildString {
                          append(if (model.effectiveIsAlwaysFree) "FREE" else "CLI Account")
                          model.contextWindowTokens?.let { ctx -> append(" · ${ctx / 1000}k ctx") }
                          append(" · Text-only")
                        },
                      style = MaterialTheme.typography.labelSmall,
                      color = ShellTheme.colors.secondaryText,
                    )
                  }
                  TextButton(
                    onClick = {
                      defaultModelDraft = model.id
                      onEvent(
                        MainUiEvent.SaveCliProviderConfig(
                          state.config.copy(defaultModel = model.id)
                        )
                      )
                      if (state.isReady) {
                        onEvent(
                          MainUiEvent.SelectChatModel(
                            ChatModelSelection.SpecificModel(
                              providerId = def.providerId,
                              providerName = def.displayName,
                              modelId = model.id,
                            )
                          )
                        )
                      }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                  ) {
                    Text(
                      when {
                        isSelectedInChat -> "Active"
                        state.isReady -> "Use"
                        else -> "Default"
                      }
                    )
                  }
                }
              }
            }
          }
        }
      }

      HorizontalDivider(color = ShellTheme.colors.border)

      TextButton(
        onClick = { configExpanded = !configExpanded },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cli_config_toggle_$cliId"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "CLI Flags & Configuration",
            style = MaterialTheme.typography.labelLarge,
          )
          Icon(
            imageVector = if (configExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
          )
        }
      }

      if (configExpanded) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          OutlinedTextField(
            value = defaultModelDraft,
            onValueChange = { defaultModelDraft = it },
            label = { Text("Default Model (-m provider/model)") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("cli_default_model_input_$cliId"),
          )

          if (state.discoveredModels.isNotEmpty()) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              state.discoveredModels.take(6).forEach { model ->
                FilterChip(
                  selected = defaultModelDraft == model.id,
                  onClick = { defaultModelDraft = model.id },
                  label = { Text(model.id, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
              }
            }
          }

          OutlinedTextField(
            value = binaryOverrideDraft,
            onValueChange = { binaryOverrideDraft = it },
            label = { Text("Binary Path Override (inside PRoot)") },
            placeholder = { Text(def.binaryName) },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("cli_binary_override_input_$cliId"),
          )

          OutlinedTextField(
            value = extraArgsDraft,
            onValueChange = { extraArgsDraft = it },
            label = { Text("Extra Run Args (--flag value)") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("cli_extra_args_input_$cliId"),
          )

          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf("--print-logs", "--verbose", "--stream", "--pure").forEach { flag ->
              FilterChip(
                selected = extraArgsDraft.contains(flag),
                onClick = {
                  extraArgsDraft =
                    if (extraArgsDraft.contains(flag)) {
                      extraArgsDraft.replace(flag, "").trim()
                    } else {
                      if (extraArgsDraft.isBlank()) flag else "$extraArgsDraft $flag"
                    }
                },
                label = { Text(flag) },
              )
            }
          }

          OutlinedTextField(
            value = timeoutDraft,
            onValueChange = { timeoutDraft = it.filter { ch -> ch.isDigit() } },
            label = { Text("Timeout (seconds, 15–600)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("cli_timeout_input_$cliId"),
          )

          Button(
            onClick = {
              val parsedTimeout =
                timeoutDraft.toIntOrNull()?.coerceIn(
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
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cli_save_config_$cliId"),
          ) {
            Text(stringResource(R.string.cli_action_save_config))
          }
        }
      }
    }
  }
}

@Composable
private fun StatusBadge(
  text: String,
  isPositive: Boolean,
  tag: String,
) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = ShellTheme.colors.surfaceSubtle,
    border =
      BorderStroke(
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
private fun CliAuthSessionDialog(
  session: CliAuthSessionState,
  onSendInput: (String) -> Unit,
  onSendRawInput: (String) -> Unit,
  onSendInterrupt: () -> Unit,
  onCancel: () -> Unit,
  onDismiss: () -> Unit,
  onNotify: (String) -> Unit,
) {
  val context = LocalContext.current
  val clipboardManager = LocalClipboardManager.current
  var inputDraft by remember(session.cliId) { mutableStateOf("") }

  Dialog(
    onDismissRequest = { if (!session.isActive) onDismiss() },
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      shape = MaterialTheme.shapes.medium,
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      shadowElevation = 8.dp,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag("cli_auth_dialog"),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Terminal,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
          )
          Text(
            text = "${session.displayName} Sign-In",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          if (session.isActive) {
            StatusBadge(
              text = "ACTIVE",
              isPositive = true,
              tag = "cli_auth_active_badge",
            )
          }
        }

        Text(
          text = session.statusMessage,
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )

        val url = session.detectedUrl
        if (!url.isNullOrBlank()) {
          OutlinedButton(
            onClick = {
              try {
                CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url))
              } catch (_: ActivityNotFoundException) {
                runCatching {
                  context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure {
                  onNotify("Open URL manually: $url")
                }
              }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cli_auth_open_url"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = url, maxLines = 1, overflow = TextOverflow.Ellipsis)
          }
        }

        val code = session.detectedCode
        if (!code.isNullOrBlank()) {
          OutlinedButton(
            onClick = {
              clipboardManager.setText(AnnotatedString(code))
              onNotify("Copied device code: $code")
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cli_auth_copy_code"),
          ) {
            Icon(
              imageVector = Icons.Outlined.ContentCopy,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Copy Code: $code")
          }
        }

        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(144.dp)
              .clip(MaterialTheme.shapes.extraSmall)
              .background(ShellTheme.colors.surfaceSubtle)
              .border(1.dp, ShellTheme.colors.border, MaterialTheme.shapes.extraSmall),
        ) {
          Column(
            modifier =
              Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(8.dp)
                .testTag("cli_auth_transcript"),
          ) {
            val lines =
              if (session.outputLines.isEmpty()) listOf("Waiting for CLI output...")
              else session.outputLines.takeLast(40)
            Text(
              text = lines.joinToString("\n"),
              style = ShellCodeTextStyles.codeSnippet,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        if (session.isActive) {
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            CliAuthKeyChip("↑", "cli_auth_key_up") { onSendRawInput("\u001B[A") }
            CliAuthKeyChip("↓", "cli_auth_key_down") { onSendRawInput("\u001B[B") }
            CliAuthKeyChip("Enter", "cli_auth_key_enter") { onSendRawInput("\r") }
            CliAuthKeyChip("Space", "cli_auth_key_space") { onSendRawInput(" ") }
            CliAuthKeyChip("Tab", "cli_auth_key_tab") { onSendRawInput("\t") }
            CliAuthKeyChip("Esc", "cli_auth_key_esc") { onSendRawInput("\u001B") }
            CliAuthKeyChip("^C", "cli_auth_key_ctrl_c") { onSendInterrupt() }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedTextField(
              value = inputDraft,
              onValueChange = { inputDraft = it },
              placeholder = { Text("Enter choice, code, or API key") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
              keyboardActions =
                KeyboardActions(
                  onSend = {
                    val toSend = inputDraft
                    inputDraft = ""
                    onSendInput(toSend)
                  }
                ),
              textStyle = ShellCodeTextStyles.codeSnippet,
              modifier = Modifier.weight(1f).testTag("cli_auth_input"),
            )
            Button(
              onClick = {
                val toSend = inputDraft
                inputDraft = ""
                onSendInput(toSend)
              },
              modifier = Modifier.heightIn(min = 48.dp).testTag("cli_auth_send_button"),
            ) {
              Text("Send")
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          if (session.isActive) {
            TextButton(
              onClick = onCancel,
              modifier = Modifier.heightIn(min = 48.dp).testTag("cli_auth_cancel_button"),
            ) {
              Text("Cancel Sign-In")
            }
          } else {
            TextButton(
              onClick = onDismiss,
              modifier = Modifier.heightIn(min = 48.dp).testTag("cli_auth_done_button"),
            ) {
              Text("Done")
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CliAuthKeyChip(
  label: String,
  tag: String,
  onClick: () -> Unit,
) {
  OutlinedButton(
    onClick = onClick,
    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
    modifier = Modifier.heightIn(min = 40.dp).testTag(tag),
  ) {
    Text(
      text = label,
      style = ShellCodeTextStyles.toolBadge,
    )
  }
}
