package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

const val CUSTOM_SANDBOX_SELECTION_ID = "__custom_sandbox_new__"

@Composable
fun SandboxProviderSection(
  providers: List<SavedSandboxProviderConfig>,
  activeSandboxProviderId: String,
  selectedSandboxProviderId: String,
  isTestingConnection: Boolean,
  validationMessage: String?,
  validationSuccess: Boolean?,
  onSelectProvider: (String) -> Unit,
  onTestConnection: (
    providerId: String,
    primaryKeyInput: String,
    secondaryKeyInput: String,
    customName: String,
    customBaseUrl: String,
  ) -> Unit,
  onSaveAndActivatePreconfigured: (
    providerId: String,
    primaryKey: String,
    secondaryKey: String,
  ) -> Unit,
  onSaveAndActivateCustom: (
    providerId: String?,
    displayName: String,
    baseUrl: String,
    apiKey: String,
  ) -> Unit,
  onActivateProvider: (providerId: String) -> Unit,
  onRevokeSandboxKey: (provider: SavedSandboxProviderConfig) -> Unit,
  onDeleteCustomSandbox: (providerId: String) -> Unit,
  onDisconnectActiveSandbox: () -> Unit = {},
  isKeyActionLocked: Boolean = false,
  onRequestBiometricUnlock: (() -> Unit) -> Unit = { it() },
  modifier: Modifier = Modifier,
) {
  val isCreatingCustom = selectedSandboxProviderId == CUSTOM_SANDBOX_SELECTION_ID
  val activeConfig =
    if (isCreatingCustom) null
    else providers.firstOrNull { it.providerId == selectedSandboxProviderId } ?: providers.firstOrNull()

  var primaryKeyInput by remember(selectedSandboxProviderId) { mutableStateOf("") }
  var secondaryKeyInput by remember(selectedSandboxProviderId) { mutableStateOf("") }
  var revealPrimary by remember(selectedSandboxProviderId) { mutableStateOf(false) }
  var revealSecondary by remember(selectedSandboxProviderId) { mutableStateOf(false) }

  var customNameInput by remember(selectedSandboxProviderId, activeConfig?.displayName) {
    mutableStateOf(
      if (isCreatingCustom) ""
      else if (activeConfig?.isCustom == true) activeConfig.displayName
      else ""
    )
  }
  var customUrlInput by remember(selectedSandboxProviderId, activeConfig?.baseUrl) {
    mutableStateOf(
      if (isCreatingCustom) ""
      else if (activeConfig?.isCustom == true) activeConfig.baseUrl
      else ""
    )
  }

  val activeSandboxDisplay =
    providers.firstOrNull { it.providerId == activeSandboxProviderId }?.displayName
      ?: "Docker / Local"

  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.fillMaxWidth().testTag("sandbox_provider_section"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.Dns,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = stringResource(R.string.section_sandbox_providers),
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        Text(
          text = "ACTIVE: ${activeSandboxDisplay.uppercase()}",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.diffAddedText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      // 10 Pre-configured Sandbox Providers + Saved Custom Sandboxes + Custom Sandbox option
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("sandbox_selector_strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        providers.forEach { provider ->
          val isSelected = !isCreatingCustom && provider.providerId == activeConfig?.providerId
          val isActiveRuntime = provider.providerId == activeSandboxProviderId
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color =
              if (isSelected) MaterialTheme.colorScheme.primary
              else ShellTheme.colors.surfaceSubtle,
            border =
              BorderStroke(
                1.dp,
                when {
                  isSelected -> MaterialTheme.colorScheme.primary
                  isActiveRuntime || provider.isConfigured -> ShellTheme.colors.diffAddedText
                  else -> ShellTheme.colors.border
                },
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.heightIn(min = 48.dp)
                .testTag("sandbox_provider_chip_${provider.providerId}")
                .clickable { onSelectProvider(provider.providerId) },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = provider.displayName,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (isSelected) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurface,
              )
              if (isActiveRuntime || provider.isConfigured) {
                Icon(
                  imageVector = Icons.Outlined.CheckCircle,
                  contentDescription = if (isActiveRuntime) "Active sandbox" else "Configured",
                  tint =
                    if (isSelected) MaterialTheme.colorScheme.onPrimary
                    else ShellTheme.colors.diffAddedText,
                  modifier = Modifier.size(13.dp),
                )
              }
            }
          }
        }

        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (isCreatingCustom) MaterialTheme.colorScheme.primary
            else ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.heightIn(min = 48.dp)
              .testTag("sandbox_provider_chip_custom")
              .clickable { onSelectProvider(CUSTOM_SANDBOX_SELECTION_ID) },
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Add,
              contentDescription = null,
              tint =
                if (isCreatingCustom) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(14.dp),
            )
            Text(
              text = stringResource(R.string.label_custom_sandbox),
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (isCreatingCustom) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      val showCustomFields = isCreatingCustom || activeConfig?.isCustom == true
      if (showCustomFields) {
        OutlinedTextField(
          value = customNameInput,
          onValueChange = { customNameInput = it },
          label = { Text("Sandbox Provider Name (e.g. Internal Firecracker)") },
          singleLine = true,
          textStyle = MaterialTheme.typography.bodySmall,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("custom_sandbox_name_input"),
        )

        OutlinedTextField(
          value = customUrlInput,
          onValueChange = { customUrlInput = it },
          label = { Text("Base Endpoint URL (HTTPS or WSS)") },
          placeholder = { Text("https://sandbox.example.com", style = ShellCodeTextStyles.codeSnippet) },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("custom_sandbox_url_input"),
        )
      } else if (activeConfig != null) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = activeConfig.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              if (activeConfig.providerId == activeSandboxProviderId) {
                Text(
                  text = "ACTIVE",
                  style = ShellCodeTextStyles.toolBadge,
                  color = ShellTheme.colors.diffAddedText,
                )
              }
            }
            Text(
              text = activeConfig.subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
            )
            if (activeConfig.maskedPrimaryPreview != null) {
              Text(
                text = "${activeConfig.primaryKeyLabel}: ${activeConfig.maskedPrimaryPreview}",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.diffAddedText,
              )
            }
            if (activeConfig.maskedSecondaryPreview != null && activeConfig.secondaryKeyLabel != null) {
              Text(
                text = "${activeConfig.secondaryKeyLabel}: ${activeConfig.maskedSecondaryPreview}",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.diffAddedText,
              )
            }
          }
        }
      }

      if (isKeyActionLocked && (showCustomFields || activeConfig?.isLocalFallback != true)) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.fillMaxWidth()
              .testTag("sandbox_biometric_gate_banner")
              .clickable { onRequestBiometricUnlock {} },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Fingerprint,
              contentDescription = null,
              tint = ShellTheme.colors.dangerAccent,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = "Vault locked · Authenticate to view, add, edit, or revoke sandbox keys",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      // Simple credential input: only API Key (+ secondary auth field if required, e.g., Modal Token Secret)
      val showKeyRow = showCustomFields || activeConfig?.isLocalFallback != true
      if (showKeyRow) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          val primaryLabel =
            if (showCustomFields) "API Key"
            else activeConfig?.primaryKeyLabel ?: "API Key"
          OutlinedTextField(
            value = primaryKeyInput,
            onValueChange = { next ->
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { primaryKeyInput = next }
              } else {
                primaryKeyInput = next
              }
            },
            label = {
              Text(
                if (activeConfig?.isConfigured == true && !isCreatingCustom) {
                  "$primaryLabel (saved · enter new to replace)"
                } else {
                  primaryLabel
                }
              )
            },
            singleLine = true,
            visualTransformation =
              if (revealPrimary && !isKeyActionLocked) VisualTransformation.None
              else PasswordVisualTransformation(),
            trailingIcon = {
              IconButton(
                onClick = {
                  if (isKeyActionLocked) {
                    onRequestBiometricUnlock { revealPrimary = true }
                  } else {
                    revealPrimary = !revealPrimary
                  }
                },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("sandbox_toggle_key_visibility"),
              ) {
                Icon(
                  imageVector =
                    if (revealPrimary && !isKeyActionLocked) Icons.Outlined.VisibilityOff
                    else Icons.Outlined.Visibility,
                  contentDescription = "Toggle sandbox key visibility",
                )
              }
            },
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.weight(1f).testTag("sandbox_api_key_input"),
          )

          val canTest =
            !isTestingConnection &&
              if (showCustomFields) {
                customUrlInput.isNotBlank() &&
                  (primaryKeyInput.isNotBlank() || (!isCreatingCustom && activeConfig?.isConfigured == true))
              } else {
                activeConfig != null &&
                  (primaryKeyInput.isNotBlank() || activeConfig.isConfigured)
              }

          OutlinedButton(
            onClick = {
              onTestConnection(
                if (isCreatingCustom) CUSTOM_SANDBOX_SELECTION_ID else activeConfig?.providerId.orEmpty(),
                primaryKeyInput,
                secondaryKeyInput,
                customNameInput,
                customUrlInput,
              )
            },
            enabled = canTest,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier.heightIn(min = 52.dp).testTag("sandbox_test_connection_button"),
          ) {
            if (isTestingConnection) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Text(
                text = stringResource(R.string.action_test_connection),
                style = MaterialTheme.typography.labelMedium,
              )
            }
          }
        }
      } else {
        // Docker / Local Execution requires zero cloud API keys; Test Connection still checks local runner.
        OutlinedButton(
          onClick = {
            onTestConnection(
              activeConfig.providerId,
              "",
              "",
              "",
              "",
            )
          },
          enabled = !isTestingConnection,
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sandbox_test_connection_button"),
        ) {
          if (isTestingConnection) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Text(stringResource(R.string.action_test_connection))
          }
        }
      }

      // Secondary secret field ONLY when provider requires it (e.g., Modal Token Secret)
      if (!showCustomFields && activeConfig?.requiresSecondarySecret == true) {
        OutlinedTextField(
          value = secondaryKeyInput,
          onValueChange = { next ->
            if (isKeyActionLocked) {
              onRequestBiometricUnlock { secondaryKeyInput = next }
            } else {
              secondaryKeyInput = next
            }
          },
          label = {
            val secLabel = activeConfig.secondaryKeyLabel ?: "Secondary Secret"
            Text(
              if (activeConfig.maskedSecondaryPreview != null) {
                "$secLabel (saved · enter new to replace)"
              } else {
                secLabel
              }
            )
          },
          singleLine = true,
          visualTransformation =
            if (revealSecondary && !isKeyActionLocked) VisualTransformation.None
            else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(
              onClick = {
                if (isKeyActionLocked) {
                  onRequestBiometricUnlock { revealSecondary = true }
                } else {
                  revealSecondary = !revealSecondary
                }
              },
              modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
              Icon(
                imageVector =
                  if (revealSecondary && !isKeyActionLocked) Icons.Outlined.VisibilityOff
                  else Icons.Outlined.Visibility,
                contentDescription = "Toggle secondary secret visibility",
              )
            }
          },
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("sandbox_secondary_key_input"),
        )
      }

      if (!validationMessage.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border =
            BorderStroke(
              1.dp,
              when (validationSuccess) {
                true -> ShellTheme.colors.diffAddedText
                false -> ShellTheme.colors.dangerAccent
                null -> ShellTheme.colors.border
              },
            ),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("sandbox_validation_result"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector =
                if (validationSuccess == false) Icons.Outlined.ErrorOutline
                else Icons.Outlined.CheckCircle,
              contentDescription = null,
              tint =
                when (validationSuccess) {
                  true -> ShellTheme.colors.diffAddedText
                  false -> ShellTheme.colors.dangerAccent
                  null -> MaterialTheme.colorScheme.onSurface
                },
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = validationMessage,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      // Action row: Revoke / Delete + Save & Activate / Set Active
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (
          !isCreatingCustom &&
            activeConfig != null &&
            activeConfig.isConfigured &&
            !activeConfig.isLocalFallback
        ) {
          OutlinedButton(
            onClick = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { onRevokeSandboxKey(activeConfig) }
              } else {
                onRevokeSandboxKey(activeConfig)
              }
            },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors =
              ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier = Modifier.heightIn(min = 48.dp).testTag("sandbox_revoke_button"),
          ) {
            Text("Revoke", style = MaterialTheme.typography.labelMedium)
          }
        }

        if (!isCreatingCustom && activeConfig?.isCustom == true) {
          IconButton(
            onClick = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { onDeleteCustomSandbox(activeConfig.providerId) }
              } else {
                onDeleteCustomSandbox(activeConfig.providerId)
              }
            },
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("delete_custom_sandbox_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteOutline,
              contentDescription = "Delete custom sandbox",
              tint = ShellTheme.colors.dangerAccent,
            )
          }
        }

        if (!showCustomFields && activeConfig?.isLocalFallback == true) {
          val isAlreadyActive = activeConfig.providerId == activeSandboxProviderId
          Button(
            onClick = { onActivateProvider(activeConfig.providerId) },
            enabled = !isAlreadyActive,
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sandbox_set_active_button"),
          ) {
            Text(if (isAlreadyActive) "Active Sandbox" else stringResource(R.string.action_set_active_sandbox))
          }
        } else {
          val canSaveAndActivate =
            if (showCustomFields) {
              customNameInput.isNotBlank() &&
                customUrlInput.isNotBlank() &&
                (primaryKeyInput.isNotBlank() || (!isCreatingCustom && activeConfig?.isConfigured == true))
            } else if (activeConfig != null) {
              if (activeConfig.isConfigured) {
                primaryKeyInput.isNotBlank() || secondaryKeyInput.isNotBlank()
              } else if (activeConfig.requiresSecondarySecret) {
                primaryKeyInput.isNotBlank() && secondaryKeyInput.isNotBlank()
              } else {
                primaryKeyInput.isNotBlank()
              }
            } else {
              false
            }

          if (
            !isCreatingCustom &&
              activeConfig != null &&
              activeConfig.isConfigured &&
              activeConfig.providerId != activeSandboxProviderId &&
              primaryKeyInput.isBlank() &&
              secondaryKeyInput.isBlank()
          ) {
            OutlinedButton(
              onClick = { onActivateProvider(activeConfig.providerId) },
              shape = MaterialTheme.shapes.small,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
              modifier =
                Modifier.weight(1f).heightIn(min = 48.dp).testTag("sandbox_set_active_button"),
            ) {
              Text(stringResource(R.string.action_set_active_sandbox))
            }
          }

          Button(
            onClick = {
              val performSave = {
                if (showCustomFields) {
                  onSaveAndActivateCustom(
                    if (isCreatingCustom) null else activeConfig?.providerId,
                    customNameInput,
                    customUrlInput,
                    primaryKeyInput,
                  )
                  primaryKeyInput = ""
                } else if (activeConfig != null) {
                  onSaveAndActivatePreconfigured(
                    activeConfig.providerId,
                    primaryKeyInput,
                    secondaryKeyInput,
                  )
                  primaryKeyInput = ""
                  secondaryKeyInput = ""
                }
              }
              if (isKeyActionLocked) {
                onRequestBiometricUnlock(performSave)
              } else {
                performSave()
              }
            },
            enabled = canSaveAndActivate,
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
                .testTag("sandbox_save_activate_button"),
          ) {
            Text(stringResource(R.string.action_save_and_activate))
          }
        }
      }

      if (activeSandboxProviderId != "docker_local") {
        OutlinedButton(
          onClick = onDisconnectActiveSandbox,
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
          colors =
            ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("disconnect_active_sandbox_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.LinkOff,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(stringResource(R.string.action_disconnect_sandbox))
        }
      }
    }
  }
}
