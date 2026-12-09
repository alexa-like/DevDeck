package com.shellpilot.app.presentation.shell.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import com.shellpilot.app.R
import com.shellpilot.app.data.security.BiometricUnlockHelper
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun KeysVaultPane(
  keySlots: List<ProviderKeySlot>,
  providerConfigs: List<SavedProviderConfig>,
  selectedProviderIdForConfig: String,
  isTestingProviderKey: Boolean,
  keyValidationMessage: String?,
  keyValidationSuccess: Boolean?,
  isFetchingModels: Boolean,
  testingModelIds: Set<String>,
  isBiometricLockEnabled: Boolean,
  isVaultUnlocked: Boolean,
  isMarketTelemetryEnabled: Boolean,
  vaultStatusMessage: String?,
  gitHubAuthState: GitHubAuthState,
  gitSyncState: GitWorkspaceSyncState,
  onSelectSlot: (ProviderKeySlot) -> Unit,
  onSelectConfigProvider: (String) -> Unit,
  onTestProviderKey: (
    protocol: LlmProviderType,
    baseUrl: String,
    apiKeyInput: String,
    existingAlias: String?,
    fallbackModel: String,
  ) -> Unit,
  onSavePreconfiguredKey: (providerId: String, apiKey: String) -> Unit,
  onSaveCustomProvider: (
    providerId: String?,
    name: String,
    baseUrl: String,
    protocol: LlmProviderType,
    apiKey: String,
  ) -> Unit,
  onRevokeProviderKey: (alias: String) -> Unit,
  onDeleteCustomProvider: (providerId: String) -> Unit,
  onFetchModels: (providerId: String) -> Unit,
  onTestSingleModel: (providerId: String, modelId: String) -> Unit,
  onSaveEnabledModels: (providerId: String, enabledModelIds: List<String>) -> Unit,
  onSetBiometricLockEnabled: (Boolean) -> Unit,
  onSetVaultUnlocked: (Boolean) -> Unit,
  onSetMarketTelemetryEnabled: (Boolean) -> Unit,
  onClearStatusMessage: () -> Unit,
  onVaultStatusMessage: (String) -> Unit,
  onSignInGitHub: () -> Unit,
  onCancelGitHubSignIn: () -> Unit,
  onSignOutGitHub: () -> Unit,
  onOpenRepoPicker: () -> Unit,
  onRequestGitPush: (commitMessage: String) -> Unit,
  onOpenBranchPrSheet: () -> Unit = {},
  isAlwaysAllowEnabled: Boolean = false,
  onSetAlwaysAllow: (Boolean) -> Unit = {},
  sandboxProviders: List<SavedSandboxProviderConfig> = emptyList(),
  activeSandboxProviderId: String = "docker_local",
  selectedSandboxProviderId: String = "e2b",
  isTestingSandboxConnection: Boolean = false,
  sandboxValidationMessage: String? = null,
  sandboxValidationSuccess: Boolean? = null,
  onSelectSandboxConfigProvider: (String) -> Unit = {},
  onTestSandboxConnection: (
    providerId: String,
    primaryKeyInput: String,
    secondaryKeyInput: String,
    customName: String,
    customBaseUrl: String,
  ) -> Unit = { _, _, _, _, _ -> },
  onSaveAndActivatePreconfiguredSandbox: (
    providerId: String,
    primaryKey: String,
    secondaryKey: String,
  ) -> Unit = { _, _, _ -> },
  onSaveAndActivateCustomSandbox: (
    providerId: String?,
    displayName: String,
    baseUrl: String,
    apiKey: String,
  ) -> Unit = { _, _, _, _ -> },
  onActivateSandboxProvider: (String) -> Unit = {},
  onRevokeSandboxKey: (SavedSandboxProviderConfig) -> Unit = {},
  onDeleteCustomSandbox: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val activity = remember(context) { context.findFragmentActivity() }

  var commitMessageInput by remember { mutableStateOf("Sync workspace changes from ShellPilot") }

  Column(modifier = modifier.fillMaxSize()) {
    Surface(
      color = ShellTheme.colors.surfaceSubtle,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.Security,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "BYOK KEYSTORE VAULT",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = if (isVaultUnlocked) "AES256-GCM" else "LOCKED",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (isVaultUnlocked) ShellTheme.colors.secondaryText
              else ShellTheme.colors.dangerAccent,
          )
          if (isBiometricLockEnabled) {
            IconButton(
              onClick = {
                if (isVaultUnlocked) {
                  onSetVaultUnlocked(false)
                } else if (activity != null) {
                  BiometricUnlockHelper.promptUnlock(
                    activity = activity,
                    onSuccess = { onSetVaultUnlocked(true) },
                    onError = onVaultStatusMessage,
                  )
                } else {
                  onVaultStatusMessage("Biometric prompt requires an active FragmentActivity.")
                }
              },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("vault_lock_toggle_btn"),
            ) {
              Icon(
                imageVector = if (isVaultUnlocked) Icons.Outlined.LockOpen else Icons.Outlined.Lock,
                contentDescription = stringResource(R.string.action_unlock_vault),
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }
    }
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("byok_slots_list"),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (vaultStatusMessage != null) {
        item {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("vault_status_banner"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = vaultStatusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
              )
              IconButton(onClick = onClearStatusMessage) {
                Icon(
                  imageVector = Icons.Outlined.Close,
                  contentDescription = "Dismiss status",
                  tint = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }

      // 1. Direct GitHub OAuth & Repo Sync Card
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
          onSignOutGitHub = onSignOutGitHub,
          onOpenRepoPicker = onOpenRepoPicker,
          onRequestGitPush = { onRequestGitPush(commitMessageInput) },
          onOpenBranchPrSheet = onOpenBranchPrSheet,
        )
      }

      // 2. Multi-Provider API Key & Model Management Section
      item {
        ProviderConfigSection(
          providers = providerConfigs,
          selectedProviderId = selectedProviderIdForConfig,
          isTestingKey = isTestingProviderKey,
          keyValidationMessage = keyValidationMessage,
          keyValidationSuccess = keyValidationSuccess,
          isFetchingModels = isFetchingModels,
          testingModelIds = testingModelIds,
          onSelectProvider = onSelectConfigProvider,
          onTestProviderKey = onTestProviderKey,
          onSavePreconfiguredKey = onSavePreconfiguredKey,
          onSaveCustomProvider = onSaveCustomProvider,
          onRevokeProviderKey = onRevokeProviderKey,
          onDeleteCustomProvider = onDeleteCustomProvider,
          onFetchModels = onFetchModels,
          onTestSingleModel = onTestSingleModel,
          onSaveEnabledModels = onSaveEnabledModels,
        )
      }

      // 2b. Cloud & Local Sandbox Provider Management Section
      if (sandboxProviders.isNotEmpty()) {
        item {
          SandboxProviderSection(
            providers = sandboxProviders,
            activeSandboxProviderId = activeSandboxProviderId,
            selectedSandboxProviderId = selectedSandboxProviderId,
            isTestingConnection = isTestingSandboxConnection,
            validationMessage = sandboxValidationMessage,
            validationSuccess = sandboxValidationSuccess,
            onSelectProvider = onSelectSandboxConfigProvider,
            onTestConnection = onTestSandboxConnection,
            onSaveAndActivatePreconfigured = onSaveAndActivatePreconfiguredSandbox,
            onSaveAndActivateCustom = onSaveAndActivateCustomSandbox,
            onActivateProvider = onActivateSandboxProvider,
            onRevokeSandboxKey = onRevokeSandboxKey,
            onDeleteCustomSandbox = onDeleteCustomSandbox,
          )
        }
      }

      // 3. Biometric Vault Gate Toggle
      item {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Outlined.Fingerprint,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "Biometric Vault Gate",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Require device unlock before viewing or editing keys",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
            Switch(
              checked = isBiometricLockEnabled,
              onCheckedChange = { enable ->
                if (!enable) {
                  if (activity != null && !isVaultUnlocked) {
                    BiometricUnlockHelper.promptUnlock(
                      activity = activity,
                      onSuccess = {
                        onSetVaultUnlocked(true)
                        onSetBiometricLockEnabled(false)
                      },
                      onError = onVaultStatusMessage,
                    )
                  } else {
                    onSetBiometricLockEnabled(false)
                  }
                } else if (BiometricUnlockHelper.canAuthenticate(context)) {
                  onSetBiometricLockEnabled(true)
                } else {
                  onVaultStatusMessage(
                    "Enroll biometric or device lock screen in Android Settings first."
                  )
                }
              },
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                  checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
              modifier = Modifier.testTag("biometric_lock_toggle"),
            )
          }
        }
      }

      // 3b. Opt-in Developer Market Telemetry Strip Toggle
      item {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ShowChart,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "Developer Telemetry Strip",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Show experimental market stream monitor in top bar",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
            Switch(
              checked = isMarketTelemetryEnabled,
              onCheckedChange = onSetMarketTelemetryEnabled,
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                  checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
              modifier = Modifier.testTag("market_telemetry_toggle"),
            )
          }
        }
      }

      // 3c. Persistent Always-Allow Agent Changes Toggle
      item {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Outlined.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
              )
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "Always Allow Agent Changes",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Automatically approve agent tool actions across sessions",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
            Switch(
              checked = isAlwaysAllowEnabled,
              onCheckedChange = onSetAlwaysAllow,
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                  checkedTrackColor = MaterialTheme.colorScheme.primary,
                ),
              modifier = Modifier.testTag("always_allow_toggle"),
            )
          }
        }
      }

      // 4. Hardware-Backed Keystore BYOK Slots
      items(keySlots, key = { it.id }) { slot ->
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.fillMaxWidth()
              .testTag("key_slot_${slot.id}")
              .clickable {
                if (isBiometricLockEnabled && !isVaultUnlocked && activity != null) {
                  BiometricUnlockHelper.promptUnlock(
                    activity = activity,
                    onSuccess = {
                      onSetVaultUnlocked(true)
                      onSelectSlot(slot)
                    },
                    onError = onVaultStatusMessage,
                  )
                } else {
                  onSelectSlot(slot)
                }
              },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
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
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(12.dp))
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = slot.providerName,
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text =
                    if (slot.maskedPreview != null) {
                      "${slot.alias} · ${slot.maskedPreview}"
                    } else {
                      "${slot.alias} · ${slot.storageBackend}"
                    },
                  style = ShellCodeTextStyles.codeSnippet,
                  color = ShellTheme.colors.secondaryText,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            Spacer(modifier = Modifier.width(8.dp))
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
            ) {
              Text(
                text = if (slot.isConfigured) "BOUND" else "UNSET",
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (slot.isConfigured) ShellTheme.colors.diffAddedText
                  else ShellTheme.colors.secondaryText,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun GitHubAuthSectionCard(
  authState: GitHubAuthState,
  gitSyncState: GitWorkspaceSyncState,
  commitMessage: String,
  onCommitMessageChange: (String) -> Unit,
  onSignInGitHub: () -> Unit,
  onCancelSignIn: () -> Unit,
  onSignOutGitHub: () -> Unit,
  onOpenRepoPicker: () -> Unit,
  onRequestGitPush: () -> Unit,
  onOpenBranchPrSheet: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth(),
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
        Text(
          text = "GITHUB OAUTH & REPO SYNC",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "DIRECT GITHUB",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
      }

      when (authState) {
        is GitHubAuthState.AwaitingDeviceAuthorization -> {
          Text(
            text = "Enter this one-time code on GitHub to authorize ShellPilot:",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
          ) {
            Text(
              text = authState.userCode,
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.fillMaxWidth().padding(14.dp).testTag("github_device_user_code"),
            )
          }
          Text(
            text = "The code expires in about ${((authState.expiresInSeconds + 59) / 60)} minutes. GitHub OAuth grants the requested repo scope to repositories available to your account.",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
          val context = LocalContext.current
          Button(
            onClick = {
              context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(authState.verificationUri))
              )
            },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Open GitHub to authorize")
          }
          OutlinedButton(
            onClick = onCancelSignIn,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Cancel sign-in")
          }
        }

        is GitHubAuthState.Connected -> {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              if (!authState.profile.avatarUrl.isNullOrBlank()) {
                AsyncImage(
                  model = authState.profile.avatarUrl,
                  contentDescription = "GitHub avatar for ${authState.profile.username}",
                  contentScale = ContentScale.Crop,
                  modifier =
                    Modifier.size(38.dp)
                      .clip(CircleShape)
                      .border(1.dp, ShellTheme.colors.border, CircleShape),
                )
              } else {
                Surface(
                  shape = CircleShape,
                  color = ShellTheme.colors.surfaceSubtle,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  tonalElevation = 0.dp,
                  shadowElevation = 0.dp,
                  modifier = Modifier.size(38.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Person,
                    contentDescription = null,
                    modifier = Modifier.padding(8.dp),
                  )
                }
              }
              Spacer(modifier = Modifier.width(10.dp))
              Column {
                Text(
                  text = "@${authState.profile.username}",
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "Scopes: ${authState.profile.scopes.joinToString(", ")}",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }

            OutlinedButton(
              onClick = onSignOutGitHub,
              shape = MaterialTheme.shapes.extraSmall,
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
              colors =
                ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
              modifier = Modifier.heightIn(min = 48.dp).testTag("github_signout_button"),
            ) {
              Text(stringResource(R.string.action_sign_out_github), style = MaterialTheme.typography.labelSmall)
            }
          }

          if (gitSyncState.boundRepoFullName != null) {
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
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text =
                    "${gitSyncState.boundRepoFullName}@${gitSyncState.branch} · ${gitSyncState.modifiedFiles.size}M / ${gitSyncState.addedFiles.size}A",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                OutlinedTextField(
                  value = commitMessage,
                  onValueChange = onCommitMessageChange,
                  label = { Text("Commit message (HITL gated push)") },
                  singleLine = true,
                  textStyle = MaterialTheme.typography.bodySmall,
                  colors =
                    OutlinedTextFieldDefaults.colors(
                      focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                      unfocusedBorderColor = ShellTheme.colors.border,
                    ),
                  modifier = Modifier.fillMaxWidth().testTag("git_commit_message_input"),
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = onOpenRepoPicker,
              shape = MaterialTheme.shapes.small,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_repo_picker_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Pull")
            }

            if (gitSyncState.boundRepoFullName != null) {
              OutlinedButton(
                onClick = onOpenBranchPrSheet,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier = Modifier.weight(1.2f).heightIn(min = 48.dp).testTag("open_branches_pr_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.CallSplit,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Branches & PRs")
              }

              Button(
                onClick = onRequestGitPush,
                shape = MaterialTheme.shapes.small,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("git_push_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.CloudUpload,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Push")
              }
            }
          }
        }

        else -> {
          val notice =
            when (authState) {
              is GitHubAuthState.Unavailable -> authState.reason
              is GitHubAuthState.Error -> authState.message
              GitHubAuthState.Authenticating -> "Starting direct GitHub device sign-in..."
              GitHubAuthState.SignedOut ->
                "Sign in directly with GitHub. You will approve ShellPilot using a one-time device code."
              is GitHubAuthState.AwaitingDeviceAuthorization -> ""
              is GitHubAuthState.Connected -> ""
            }
          Text(
            text = notice,
            style = MaterialTheme.typography.bodySmall,
            color =
              if (authState is GitHubAuthState.Error) ShellTheme.colors.dangerAccent
              else ShellTheme.colors.secondaryText,
          )
          Button(
            onClick = onSignInGitHub,
            enabled =
              authState !is GitHubAuthState.Authenticating &&
                authState !is GitHubAuthState.Unavailable,
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("github_signin_button"),
          ) {
            Text(stringResource(R.string.action_continue_github))
          }
        }
      }
    }
  }
}

internal tailrec fun Context.findFragmentActivity(): FragmentActivity? =
  when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
  }
