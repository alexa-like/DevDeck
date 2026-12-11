package com.shellpilot.app.presentation.shell.components

import android.app.Activity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.shellpilot.app.R
import com.shellpilot.app.data.auth.VercelOAuthPkce
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ExternalConnectorType
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.ProotPackageUpdateState
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.SandboxUsageSnapshot
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun SandboxSettingsDetailPane(
  sandboxProviders: List<SavedSandboxProviderConfig>,
  activeSandboxProviderId: String,
  selectedSandboxProviderId: String,
  isTestingSandboxConnection: Boolean,
  sandboxValidationMessage: String?,
  sandboxValidationSuccess: Boolean?,
  sandboxConnectionState: SandboxConnectionState,
  sandboxEndpointUrl: String,
  sandboxUsage: SandboxUsageSnapshot?,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onSelectProvider: (String) -> Unit,
  onTestConnection: (String, String, String, String, String) -> Unit,
  onSaveAndActivatePreconfigured: (String, String, String) -> Unit,
  onSaveAndActivateCustom: (String?, String, String, String) -> Unit,
  onActivateProvider: (String) -> Unit,
  onRevokeSandboxKey: (SavedSandboxProviderConfig) -> Unit,
  onDeleteCustomSandbox: (String) -> Unit,
  onDisconnectActiveSandbox: () -> Unit,
  onRefreshUsage: () -> Unit,
  onOpenWssBridgeSheet: () -> Unit,
  prootEnvironment: ProotEnvironmentSnapshot = ProotEnvironmentSnapshot(),
  prootSetupProgress: ProotSetupProgress = ProotSetupProgress(),
  prootPackageUpdateState: ProotPackageUpdateState = ProotPackageUpdateState(),
  prootDiagnosticReport: ProotDiagnosticReport = ProotDiagnosticReport(),
  isRuntimeDiagnosticOpen: Boolean = false,
  onRuntimeDiagnosticsOpenChanged: (Boolean) -> Unit = {},
  onRefreshProotEnvironment: () -> Unit = {},
  onStartProotProvisioning: (Boolean) -> Unit = {},
  onInstallUbuntuBase: (Boolean) -> Unit = {},
  onInstallDeveloperPackages: (Boolean) -> Unit = {},
  onCheckProotPackageUpdates: () -> Unit = {},
  onUpdateProotPackages: () -> Unit = {},
  onPauseProotSetup: () -> Unit = {},
  onResumeProotSetup: () -> Unit = {},
  onRunProotDiagnostic: () -> Unit = {},
) {
  if (isRuntimeDiagnosticOpen) {
    Column(modifier = Modifier.fillMaxSize()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "Ubuntu Runtime Setup",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        OutlinedButton(
          onClick = { onRuntimeDiagnosticsOpenChanged(false) },
          modifier = Modifier.testTag("close_runtime_diagnostics_from_settings"),
        ) {
          Text("Back to Sandbox")
        }
      }
      LinuxRuntimeDiagnosticPane(
        environment = prootEnvironment,
        setupProgress = prootSetupProgress,
        packageUpdateState = prootPackageUpdateState,
        diagnosticReport = prootDiagnosticReport,
        onRefreshEnvironment = onRefreshProotEnvironment,
        onStartProvisioning = onStartProotProvisioning,
        onStartUbuntuInstall = onInstallUbuntuBase,
        onStartPackageInstall = onInstallDeveloperPackages,
        onCheckPackageUpdates = onCheckProotPackageUpdates,
        onUpdatePackages = onUpdateProotPackages,
        onPauseSetup = onPauseProotSetup,
        onResumeSetup = onResumeProotSetup,
        onRunDiagnostic = onRunProotDiagnostic,
        modifier = Modifier.weight(1f).fillMaxWidth(),
      )
    }
    return
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_sandbox_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("settings_proot_runtime_card"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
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
            ) {
              Icon(
                imageVector = Icons.Outlined.Memory,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(16.dp),
              )
              Text(
                text = "ON-DEVICE UBUNTU RUNTIME (PROOT)",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Text(
              text =
                when {
                  prootEnvironment.isRootfsReady && prootEnvironment.areDevPackagesReady -> "ALL TOOLS READY"
                  prootEnvironment.isRootfsReady -> "UBUNTU READY"
                  prootEnvironment.areNativeBinariesPresent -> "BINARIES READY"
                  else -> "NEEDS BINARIES"
                },
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (prootEnvironment.isRootfsReady && prootEnvironment.areDevPackagesReady) {
                  ShellTheme.colors.diffAddedText
                } else {
                  ShellTheme.colors.secondaryText
                },
            )
          }
          Text(
            text =
              "Ubuntu 24.04: ${if (prootEnvironment.isRootfsReady) "Ready" else "Not installed"} · " +
                "Dev Packages: ${if (prootEnvironment.areDevPackagesReady) "Ready" else "Not installed"}",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
          OutlinedButton(
            onClick = { onRuntimeDiagnosticsOpenChanged(true) },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("open_runtime_diagnostics_from_settings"),
          ) {
            Text("Open Runtime Setup & Diagnostics")
          }
        }
      }
    }

    item {
      SandboxProviderSection(
        providers = sandboxProviders,
        activeSandboxProviderId = activeSandboxProviderId,
        selectedSandboxProviderId = selectedSandboxProviderId,
        isTestingConnection = isTestingSandboxConnection,
        validationMessage = sandboxValidationMessage,
        validationSuccess = sandboxValidationSuccess,
        onSelectProvider = onSelectProvider,
        onTestConnection = onTestConnection,
        onSaveAndActivatePreconfigured = onSaveAndActivatePreconfigured,
        onSaveAndActivateCustom = onSaveAndActivateCustom,
        onActivateProvider = onActivateProvider,
        onRevokeSandboxKey = onRevokeSandboxKey,
        onDeleteCustomSandbox = onDeleteCustomSandbox,
        onDisconnectActiveSandbox = onDisconnectActiveSandbox,
        isKeyActionLocked = isKeyActionLocked,
        onRequestBiometricUnlock = onRequestBiometricUnlock,
      )
    }

    // Usage & Limits Tracker Card
    item {
      SandboxUsageLimitsCard(
        activeProvider =
          sandboxProviders.firstOrNull { it.providerId == activeSandboxProviderId },
        usage = sandboxUsage,
        connectionState = sandboxConnectionState,
        endpointUrl = sandboxEndpointUrl,
        onRefreshUsage = onRefreshUsage,
        onDisconnectActiveSandbox = onDisconnectActiveSandbox,
        onOpenWssBridgeSheet = onOpenWssBridgeSheet,
      )
    }
  }
}

@Composable
private fun SandboxUsageLimitsCard(
  activeProvider: SavedSandboxProviderConfig?,
  usage: SandboxUsageSnapshot?,
  connectionState: SandboxConnectionState,
  endpointUrl: String,
  onRefreshUsage: () -> Unit,
  onDisconnectActiveSandbox: () -> Unit,
  onOpenWssBridgeSheet: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("sandbox_usage_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Analytics,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = stringResource(R.string.section_usage_limits),
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        OutlinedButton(
          onClick = onRefreshUsage,
          enabled = usage?.isLoading != true,
          shape = MaterialTheme.shapes.extraSmall,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          modifier = Modifier.heightIn(min = 48.dp).testTag("refresh_sandbox_usage_button"),
        ) {
          if (usage?.isLoading == true) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Refresh", style = MaterialTheme.typography.labelSmall)
          }
        }
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      val providerLabel = activeProvider?.displayName ?: "Ubuntu on device (PRoot)"
      UsageMetricRow("Active Provider", "$providerLabel (${connectionState.name})")
      if (endpointUrl.isNotBlank() && connectionState == SandboxConnectionState.CONNECTED) {
        UsageMetricRow("WSS Endpoint", endpointUrl)
      }
      UsageMetricRow(
        "Session Usage",
        "${usage?.activeSessionCommands ?: 0} cmds · ${usage?.sessionDurationMs ?: 0L} ms",
      )
      UsageMetricRow(
        "Remaining Credits",
        usage?.remainingCreditsLabel ?: "Not exposed by provider API",
      )
      UsageMetricRow(
        "Rate Limits",
        usage?.rateLimitLabel ?: "No rate-limit headers reported yet",
      )
      if (usage?.activeSandboxesCount != null) {
        UsageMetricRow("Active Cloud Sandboxes", "${usage.activeSandboxesCount}")
      }
      Text(
        text = usage?.lastCheckedStatus ?: "Tap Refresh to query live provider headers & quota.",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = onOpenWssBridgeSheet,
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_wss_bridge_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Cloud,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("WSS Bridge", style = MaterialTheme.typography.labelMedium)
        }

        if (activeProvider?.isLocalFallback == false ||
          connectionState == SandboxConnectionState.CONNECTED
        ) {
          OutlinedButton(
            onClick = onDisconnectActiveSandbox,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors =
              ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier =
              Modifier.weight(1f)
                .heightIn(min = 48.dp)
                .testTag("usage_disconnect_sandbox_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.LinkOff,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Disconnect", style = MaterialTheme.typography.labelMedium)
          }
        }
      }
    }
  }
}

@Composable
private fun UsageMetricRow(
  label: String,
  value: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      color = ShellTheme.colors.secondaryText,
    )
    Text(
      text = value,
      style = ShellCodeTextStyles.codeSnippet,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
internal fun ConnectorsSettingsDetailPane(
  activity: FragmentActivity?,
  gitHubAuthState: GitHubAuthState,
  gitSyncState: GitWorkspaceSyncState,
  connectors: List<ExternalConnectorState>,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onVaultStatusMessage: (String) -> Unit,
  onSignInGitHub: () -> Unit,
  onCancelGitHubSignIn: () -> Unit,
  onSignOutGitHub: () -> Unit,
  onOpenRepoPicker: () -> Unit,
  onRequestGitPush: (String) -> Unit,
  onOpenBranchPrSheet: () -> Unit,
  onConnectExternalTool: (ExternalConnectorType, String) -> Unit,
  onDisconnectExternalTool: (ExternalConnectorType) -> Unit,
) {
  var commitMessageInput by remember { mutableStateOf("Sync workspace changes from ShellPilot") }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_connectors_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      GitHubAuthSectionCard(
        authState = gitHubAuthState,
        gitSyncState = gitSyncState,
        commitMessage = commitMessageInput,
        onCommitMessageChange = { commitMessageInput = it },
        onSignInGitHub = {
          onSignInGitHub()
        },
        onCancelSignIn = onCancelGitHubSignIn,
        onSignOutGitHub = {
          if (isKeyActionLocked) {
            onRequestBiometricUnlock { onSignOutGitHub() }
          } else {
            onSignOutGitHub()
          }
        },
        onOpenRepoPicker = onOpenRepoPicker,
        onRequestGitPush = { onRequestGitPush(commitMessageInput) },
        onOpenBranchPrSheet = onOpenBranchPrSheet,
      )
    }

    items(connectors.size, key = { idx -> connectors[idx].type.name }) { idx ->
      val connector = connectors[idx]
      ExternalConnectorCard(
        state = connector,
        isKeyActionLocked = isKeyActionLocked,
        onRequestBiometricUnlock = onRequestBiometricUnlock,
        onConnect = { token -> onConnectExternalTool(connector.type, token) },
        onDisconnect = { onDisconnectExternalTool(connector.type) },
      )
    }
  }
}

@Composable
internal fun ExternalConnectorCard(
  state: ExternalConnectorState,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onConnect: (token: String) -> Unit,
  onDisconnect: () -> Unit,
  isVercelOAuthEnabled: Boolean = false,
  onStartVercelOAuth: (() -> Unit)? = null,
  onSelectVercelTeam: ((String?) -> Unit)? = null,
) {
  var tokenInput by remember(state.type) { mutableStateOf("") }
  var revealToken by remember(state.type) { mutableStateOf(false) }
  val uriHandler = LocalUriHandler.current
  val isVercel = state.type == ExternalConnectorType.VERCEL

  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("connector_card_${state.type.name.lowercase()}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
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
          Icon(
            imageVector = Icons.Outlined.Hub,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
          )
          Column {
            Text(
              text = state.type.displayName,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = state.type.subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
            )
          }
        }
        Text(
          text = if (state.isConfigured) "CONNECTED" else "DISCONNECTED",
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (state.isConfigured) ShellTheme.colors.diffAddedText
            else ShellTheme.colors.secondaryText,
        )
      }

      if (isVercel) {
        Text(
          text = stringResource(R.string.vercel_non_team_hint),
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              runCatching { uriHandler.openUri(VercelOAuthPkce.TOKEN_PORTAL_URL) }
            },
            shape = MaterialTheme.shapes.small,
            modifier =
              Modifier.weight(1f)
                .heightIn(min = 48.dp)
                .testTag("vercel_get_token_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Key,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.vercel_get_token))
          }
          if (isVercelOAuthEnabled && onStartVercelOAuth != null) {
            Button(
              onClick = {
                if (isKeyActionLocked) {
                  onRequestBiometricUnlock { onStartVercelOAuth() }
                } else {
                  onStartVercelOAuth()
                }
              },
              enabled = !state.isVerifying,
              shape = MaterialTheme.shapes.small,
              elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("vercel_oauth_signin_button"),
            ) {
              Text(stringResource(R.string.vercel_continue_oauth))
            }
          }
        }
      }

      if (state.connectedHandle != null || state.projectsSummary != null || state.maskedTokenPreview != null) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            state.connectedHandle?.let { handle ->
              Text(
                text = "Account: $handle",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            if (isVercel && state.isConfigured) {
              val activeScopeLabel =
                if (state.selectedTeamId.isNullOrBlank()) stringResource(R.string.vercel_scope_personal)
                else "Team @${state.selectedTeamSlug ?: state.selectedTeamId}"
              Text(
                text = "Scope: $activeScopeLabel",
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("vercel_active_scope_label"),
              )
              if (state.availableTeams.isNotEmpty() && onSelectVercelTeam != null) {
                Row(
                  modifier =
                    Modifier.fillMaxWidth()
                      .horizontalScroll(rememberScrollState()),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  FilterChip(
                    selected = state.selectedTeamId == null,
                    enabled = !state.isVerifying,
                    onClick = { onSelectVercelTeam(null) },
                    label = { Text(stringResource(R.string.vercel_scope_personal)) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("vercel_scope_personal_chip"),
                  )
                  state.availableTeams.forEach { team ->
                    FilterChip(
                      selected = state.selectedTeamId == team.id,
                      enabled = !state.isVerifying,
                      onClick = { onSelectVercelTeam(team.id) },
                      label = { Text("@${team.slug}") },
                      modifier =
                        Modifier.heightIn(min = 48.dp)
                          .testTag("vercel_scope_team_${team.slug}"),
                    )
                  }
                }
              }
            }
            state.projectsSummary?.let { projects ->
              Text(
                text = projects,
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
            }
            state.maskedTokenPreview?.let { masked ->
              Text(
                text = "Token: $masked",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.diffAddedText,
              )
            }
            state.lastDeployUrl?.let { deployUrl ->
              TextButton(
                onClick = { runCatching { uriHandler.openUri(deployUrl) } },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = 48.dp).testTag("vercel_last_deploy_link"),
              ) {
                Text(
                  text = "Latest deploy: $deployUrl",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
      }

      OutlinedTextField(
        value = tokenInput,
        onValueChange = { next ->
          if (isKeyActionLocked) {
            onRequestBiometricUnlock { tokenInput = next }
          } else {
            tokenInput = next
          }
        },
        label = {
          Text(
            if (state.isConfigured) "${state.type.displayName} Token (saved · enter new to replace)"
            else "${state.type.displayName} Access Token"
          )
        },
        singleLine = true,
        visualTransformation =
          if (revealToken && !isKeyActionLocked) VisualTransformation.None
          else PasswordVisualTransformation(),
        trailingIcon = {
          IconButton(
            onClick = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { revealToken = true }
              } else {
                revealToken = !revealToken
              }
            },
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector =
                if (revealToken && !isKeyActionLocked) Icons.Outlined.VisibilityOff
                else Icons.Outlined.Visibility,
              contentDescription = "Toggle connector token visibility",
            )
          }
        },
        textStyle = ShellCodeTextStyles.codeSnippet,
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = ShellTheme.colors.border,
          ),
        modifier =
          Modifier.fillMaxWidth()
            .testTag("connector_token_input_${state.type.name.lowercase()}"),
      )

      if (!state.statusMessage.isNullOrBlank()) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector =
              if (state.verificationSuccess == false) Icons.Outlined.ErrorOutline
              else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint =
              if (state.verificationSuccess == false) ShellTheme.colors.dangerAccent
              else ShellTheme.colors.diffAddedText,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = state.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (state.isConfigured) {
          OutlinedButton(
            onClick = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { onDisconnect() }
              } else {
                onDisconnect()
              }
            },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors =
              ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier =
              Modifier.heightIn(min = 48.dp)
                .testTag("connector_disconnect_${state.type.name.lowercase()}"),
          ) {
            Text("Disconnect")
          }
        }
        Button(
          onClick = {
            val action = {
              onConnect(tokenInput)
              tokenInput = ""
            }
            if (isKeyActionLocked) {
              onRequestBiometricUnlock(action)
            } else {
              action()
            }
          },
          enabled = !state.isVerifying && (tokenInput.isNotBlank() || state.isConfigured),
          shape = MaterialTheme.shapes.small,
          elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
          modifier =
            Modifier.weight(1f)
              .heightIn(min = 48.dp)
              .testTag("connector_connect_${state.type.name.lowercase()}"),
        ) {
          if (state.isVerifying) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Text(if (state.isConfigured && tokenInput.isBlank()) "Verify Connection" else "Connect")
          }
        }
      }
    }
  }
}
