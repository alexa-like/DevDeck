package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.shellpilot.app.R
import com.shellpilot.app.data.security.BiometricUnlockHelper
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.ChatBubbleStyle
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.ThemeMode
import com.shellpilot.app.domain.model.UiAccentPreset
import com.shellpilot.app.domain.model.UiFontScale
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun AccountSettingsPane(
  profile: AccountProfile,
  gitHubAuthState: GitHubAuthState,
  onSaveProfile: (AccountProfile) -> Unit,
) {
  var usernameDraft by remember(profile.username) { mutableStateOf(profile.username) }
  var bioDraft by remember(profile.bio) { mutableStateOf(profile.bio) }
  var avatarPresetDraft by remember(profile.avatarPreset) { mutableIntStateOf(profile.avatarPreset) }
  val avatarLabels = listOf("OP", "DV", "SH", "AI", "HX", "NX")

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_account_pane"),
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
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primary,
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.size(56.dp).testTag("account_avatar_preview"),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = avatarLabels.getOrElse(avatarPresetDraft) { "OP" },
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = usernameDraft.ifBlank { "Operator" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (gitHubAuthState is GitHubAuthState.Connected) {
                    "Linked GitHub: @${gitHubAuthState.profile.username}"
                  } else {
                    "Local Operator Profile"
                  },
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            avatarLabels.forEachIndexed { idx, tag ->
              val selected = idx == avatarPresetDraft
              Surface(
                shape = CircleShape,
                color =
                  if (selected) MaterialTheme.colorScheme.primary
                  else ShellTheme.colors.surfaceSubtle,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier =
                  Modifier.size(48.dp)
                    .testTag("account_avatar_option_$idx")
                    .clickable { avatarPresetDraft = idx },
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.Center,
                ) {
                  Text(
                    text = tag,
                    style = ShellCodeTextStyles.toolBadge,
                    color =
                      if (selected) MaterialTheme.colorScheme.onPrimary
                      else MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }

          OutlinedTextField(
            value = usernameDraft,
            onValueChange = { usernameDraft = it },
            label = { Text("Username") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("account_username_input"),
          )

          OutlinedTextField(
            value = bioDraft,
            onValueChange = { bioDraft = it },
            label = { Text("Bio") },
            minLines = 2,
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodySmall,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("account_bio_input"),
          )

          Button(
            onClick = {
              onSaveProfile(
                AccountProfile(
                  username = usernameDraft.trim().ifBlank { "Operator" },
                  bio = bioDraft.trim(),
                  avatarPreset = avatarPresetDraft,
                )
              )
            },
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save_account_button"),
          ) {
            Text("Save Profile")
          }
        }
      }
    }
  }
}

@Composable
internal fun AppearanceSettingsPane(
  themeMode: ThemeMode,
  accentPreset: UiAccentPreset,
  fontScale: UiFontScale,
  chatBubbleStyle: ChatBubbleStyle,
  isMarketTelemetryEnabled: Boolean,
  onSelectThemeMode: (ThemeMode) -> Unit,
  onSelectAccentPreset: (UiAccentPreset) -> Unit,
  onSelectFontScale: (UiFontScale) -> Unit,
  onSelectChatBubbleStyle: (ChatBubbleStyle) -> Unit,
  onSetMarketTelemetryEnabled: (Boolean) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_appearance_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      AppearanceOptionGroup(
        title = "THEME MODE",
        options = ThemeMode.entries.map { it to when (it) {
          ThemeMode.SYSTEM -> "System Default"
          ThemeMode.LIGHT -> "Light"
          ThemeMode.DARK -> "Dark"
        } },
        selected = themeMode,
        tagPrefix = "appearance_theme",
        onSelect = onSelectThemeMode,
      )
    }

    item {
      AppearanceOptionGroup(
        title = "ACCENT COLOR",
        options = UiAccentPreset.entries.map { it to it.label },
        selected = accentPreset,
        tagPrefix = "appearance_accent",
        onSelect = onSelectAccentPreset,
      )
    }

    item {
      AppearanceOptionGroup(
        title = "FONT SIZE",
        options = UiFontScale.entries.map { it to it.label },
        selected = fontScale,
        tagPrefix = "appearance_font",
        onSelect = onSelectFontScale,
      )
    }

    item {
      AppearanceOptionGroup(
        title = "CHAT BUBBLE STYLE",
        options = ChatBubbleStyle.entries.map { it to it.label },
        selected = chatBubbleStyle,
        tagPrefix = "appearance_bubble",
        onSelect = onSelectChatBubbleStyle,
      )
    }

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
  }
}

@Composable
internal fun <T : Enum<T>> AppearanceOptionGroup(
  title: String,
  options: List<Pair<T, String>>,
  selected: T,
  tagPrefix: String,
  onSelect: (T) -> Unit,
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
      Text(
        text = title,
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        options.forEach { (value, label) ->
          val isSelected = value == selected
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color =
              if (isSelected) MaterialTheme.colorScheme.primary
              else ShellTheme.colors.surfaceSubtle,
            border =
              BorderStroke(
                1.dp,
                if (isSelected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.heightIn(min = 48.dp)
                .testTag("${tagPrefix}_${value.name.lowercase()}")
                .clickable { onSelect(value) },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = label,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (isSelected) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun EnvVarsPlaceholderPane() {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_env_vars_pane"),
    contentPadding = PaddingValues(16.dp),
  ) {
    item {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("env_vars_coming_soon_card"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(24.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(32.dp),
          )
          Text(
            text = stringResource(R.string.env_vars_coming_soon_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.env_vars_coming_soon_body),
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        }
      }
    }
  }
}

@Composable
internal fun SecuritySettingsPane(
  uiState: MainUiState,
  activity: FragmentActivity?,
  isKeyActionLocked: Boolean,
  requestBiometricUnlock: (() -> Unit) -> Unit,
  onEvent: (MainUiEvent) -> Unit,
) {
  val context = LocalContext.current
  val canAuthenticateHardware = remember(context) { BiometricUnlockHelper.canAuthenticate(context) }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("settings_security_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Biometric Lock Gate Card
    item {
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
                  text = "Biometric Authentication Gate",
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text =
                    "Require Face / Fingerprint / Device PIN before viewing, adding, editing, or revoking API keys",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
            Switch(
              checked = uiState.isBiometricLockEnabled,
              onCheckedChange = { enable ->
                if (!enable) {
                  if (isKeyActionLocked) {
                    requestBiometricUnlock {
                      onEvent(MainUiEvent.SetBiometricLockEnabled(false))
                    }
                  } else {
                    onEvent(MainUiEvent.SetBiometricLockEnabled(false))
                  }
                } else if (canAuthenticateHardware) {
                  onEvent(MainUiEvent.SetBiometricLockEnabled(true))
                } else {
                  onEvent(
                    MainUiEvent.SetVaultStatusMessage(
                      "Enroll biometric or device lock screen in Android Settings first."
                    )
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

          if (uiState.isBiometricLockEnabled) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              OutlinedButton(
                onClick = {
                  if (uiState.isVaultUnlocked) {
                    onEvent(MainUiEvent.SetVaultUnlocked(false))
                  } else {
                    requestBiometricUnlock {}
                  }
                },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier =
                  Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_lock_toggle_btn"),
              ) {
                Icon(
                  imageVector =
                    if (uiState.isVaultUnlocked) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  if (uiState.isVaultUnlocked) "Lock Key Vault Now"
                  else "Unlock with Biometrics / PIN"
                )
              }
            }
          }
        }
      }
    }

    // 2. Always Allow Agent Changes Toggle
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
            checked = uiState.isAlwaysAllowEnabled,
            onCheckedChange = { enabled -> onEvent(MainUiEvent.SetAlwaysAllow(enabled)) },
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

    // 3. Hardware Keystore Vault Slots (Biometric gated when locked)
    items(uiState.keySlots, key = { it.id }, contentType = { "key_slot" }) { slot ->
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
              if (isKeyActionLocked) {
                requestBiometricUnlock { onEvent(MainUiEvent.SelectKeySlot(slot)) }
              } else {
                onEvent(MainUiEvent.SelectKeySlot(slot))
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
                  if (isKeyActionLocked && slot.isConfigured) {
                    "${slot.alias} · LOCKED (Biometric Required)"
                  } else if (slot.maskedPreview != null) {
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
          Text(
            text = if (slot.isConfigured) "BOUND" else "UNSET",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (slot.isConfigured) ShellTheme.colors.diffAddedText
              else ShellTheme.colors.secondaryText,
          )
        }
      }
    }
  }
}
