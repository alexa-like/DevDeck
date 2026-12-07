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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.LaunchedEffect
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
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

const val CUSTOM_PROVIDER_SELECTION_ID = "__custom_new__"

@Composable
fun ProviderConfigSection(
  providers: List<SavedProviderConfig>,
  selectedProviderId: String,
  isTestingKey: Boolean,
  keyValidationMessage: String?,
  keyValidationSuccess: Boolean?,
  isFetchingModels: Boolean,
  testingModelIds: Set<String>,
  onSelectProvider: (String) -> Unit,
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
  isKeyActionLocked: Boolean = false,
  onRequestBiometricUnlock: (() -> Unit) -> Unit = { it() },
  modifier: Modifier = Modifier,
) {
  val isCreatingCustom = selectedProviderId == CUSTOM_PROVIDER_SELECTION_ID
  val activeProvider =
    if (isCreatingCustom) null
    else providers.firstOrNull { it.providerId == selectedProviderId } ?: providers.firstOrNull()

  var apiKeyInput by remember(selectedProviderId) { mutableStateOf("") }
  var revealApiKey by remember(selectedProviderId) { mutableStateOf(false) }

  var customNameInput by remember(selectedProviderId, activeProvider?.displayName) {
    mutableStateOf(
      if (isCreatingCustom) "" else if (activeProvider?.isCustom == true) activeProvider.displayName else ""
    )
  }
  var customUrlInput by remember(selectedProviderId, activeProvider?.baseUrl) {
    mutableStateOf(
      if (isCreatingCustom) "" else if (activeProvider?.isCustom == true) activeProvider.baseUrl else ""
    )
  }
  var customProtocol by remember(selectedProviderId, activeProvider?.protocol) {
    mutableStateOf(
      if (isCreatingCustom) LlmProviderType.OPENAI_COMPATIBLE
      else activeProvider?.protocol ?: LlmProviderType.OPENAI_COMPATIBLE
    )
  }

  var modelSearchQuery by remember(selectedProviderId) { mutableStateOf("") }
  var draftEnabledModels by remember(selectedProviderId, activeProvider?.enabledModelIds) {
    mutableStateOf(activeProvider?.enabledModelIds?.toSet() ?: emptySet())
  }

  LaunchedEffect(activeProvider?.enabledModelIds) {
    if (activeProvider != null) {
      draftEnabledModels = activeProvider.enabledModelIds.toSet()
    }
  }

  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.fillMaxWidth().testTag("provider_config_section"),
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
            imageVector = Icons.Outlined.Hub,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "AI PROVIDERS & MODELS",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        val activeCount = providers.count { it.isKeyConfigured }
        Text(
          text = "$activeCount/${providers.size} READY",
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (activeCount > 0) ShellTheme.colors.diffAddedText
            else ShellTheme.colors.secondaryText,
        )
      }

      // Provider chip selector: 10 pre-configured + saved custom providers + Custom Provider option
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("provider_selector_strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        providers.forEach { provider ->
          val isSelected = !isCreatingCustom && provider.providerId == activeProvider?.providerId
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
                  provider.isKeyConfigured -> ShellTheme.colors.diffAddedText
                  else -> ShellTheme.colors.border
                },
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.heightIn(min = 48.dp)
                .testTag("provider_chip_${provider.providerId}")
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
              if (provider.isKeyConfigured) {
                Icon(
                  imageVector = Icons.Outlined.CheckCircle,
                  contentDescription = "Configured",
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
              .testTag("provider_chip_custom")
              .clickable { onSelectProvider(CUSTOM_PROVIDER_SELECTION_ID) },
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
              text = stringResource(R.string.label_custom_provider),
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (isCreatingCustom) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      val showCustomFields = isCreatingCustom || activeProvider?.isCustom == true
      if (showCustomFields) {
        OutlinedTextField(
          value = customNameInput,
          onValueChange = { customNameInput = it },
          label = { Text("Provider Name (e.g. Local vLLM / OpenAI Proxy)") },
          singleLine = true,
          textStyle = MaterialTheme.typography.bodySmall,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("custom_provider_name_input"),
        )

        OutlinedTextField(
          value = customUrlInput,
          onValueChange = { customUrlInput = it },
          label = { Text("Base Endpoint URL (HTTPS)") },
          placeholder = { Text("https://api.example.com/v1", style = ShellCodeTextStyles.codeSnippet) },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("custom_provider_url_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "FORMAT:",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.secondaryText,
          )
          listOf(
            LlmProviderType.OPENAI_COMPATIBLE to "OpenAI-Compatible",
            LlmProviderType.ANTHROPIC to "Anthropic",
            LlmProviderType.GEMINI to "Gemini",
          ).forEach { (proto, label) ->
            val selectedProto = customProtocol == proto
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color =
                if (selectedProto) MaterialTheme.colorScheme.primary
                else ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.heightIn(min = 40.dp)
                  .testTag("custom_protocol_${proto.name.lowercase()}")
                  .clickable { customProtocol = proto },
            ) {
              Text(
                text = label,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (selectedProto) MaterialTheme.colorScheme.onPrimary
                  else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              )
            }
          }
        }
      } else if (activeProvider != null) {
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
            Text(
              text = "${activeProvider.displayName} · Pre-configured endpoint",
              style = MaterialTheme.typography.titleSmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = activeProvider.baseUrl,
              style = ShellCodeTextStyles.codeSnippet,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (activeProvider.isKeyConfigured) {
              Text(
                text = "Key stored: ${activeProvider.maskedKeyPreview ?: "BOUND"}",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.diffAddedText,
              )
            }
          }
        }
      }

      if (isKeyActionLocked) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.fillMaxWidth()
              .testTag("provider_biometric_gate_banner")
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
              text = "Vault locked · Authenticate to view, add, edit, or revoke API keys",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }

      // API Key input + inline "Test Key" button right next to it
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = apiKeyInput,
          onValueChange = { next ->
            if (isKeyActionLocked) {
              onRequestBiometricUnlock { apiKeyInput = next }
            } else {
              apiKeyInput = next
            }
          },
          label = {
            Text(
              if (activeProvider?.isKeyConfigured == true && !isCreatingCustom) {
                "API Key (saved · enter new to replace)"
              } else {
                "API Key"
              }
            )
          },
          singleLine = true,
          visualTransformation =
            if (revealApiKey && !isKeyActionLocked) VisualTransformation.None
            else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(
              onClick = {
                if (isKeyActionLocked) {
                  onRequestBiometricUnlock { revealApiKey = true }
                } else {
                  revealApiKey = !revealApiKey
                }
              },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("provider_toggle_key_visibility"),
            ) {
              Icon(
                imageVector =
                  if (revealApiKey && !isKeyActionLocked) Icons.Outlined.VisibilityOff
                  else Icons.Outlined.Visibility,
                contentDescription = "Toggle API key visibility",
              )
            }
          },
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.weight(1f).testTag("provider_api_key_input"),
        )

        val effectiveProtocol =
          if (showCustomFields) customProtocol
          else activeProvider?.protocol ?: LlmProviderType.OPENAI_COMPATIBLE
        val effectiveUrl =
          if (showCustomFields) customUrlInput.trim()
          else activeProvider?.baseUrl.orEmpty()
        val effectiveFallbackModel =
          activeProvider?.defaultModel ?: effectiveProtocol.defaultModel
        val canTestKey =
          !isTestingKey &&
            effectiveUrl.isNotBlank() &&
            (apiKeyInput.isNotBlank() || (!isCreatingCustom && activeProvider?.isKeyConfigured == true))

        OutlinedButton(
          onClick = {
            onTestProviderKey(
              effectiveProtocol,
              effectiveUrl,
              apiKeyInput,
              if (isCreatingCustom) null else activeProvider?.keystoreAlias,
              effectiveFallbackModel,
            )
          },
          enabled = canTestKey,
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
          modifier = Modifier.heightIn(min = 52.dp).testTag("provider_test_key_button"),
        ) {
          if (isTestingKey) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Text(stringResource(R.string.action_test_key), style = MaterialTheme.typography.labelMedium)
          }
        }
      }

      if (!keyValidationMessage.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border =
            BorderStroke(
              1.dp,
              when (keyValidationSuccess) {
                true -> ShellTheme.colors.diffAddedText
                false -> ShellTheme.colors.dangerAccent
                null -> ShellTheme.colors.border
              },
            ),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("provider_key_validation_result"),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector =
                if (keyValidationSuccess == false) Icons.Outlined.ErrorOutline
                else Icons.Outlined.CheckCircle,
              contentDescription = null,
              tint =
                when (keyValidationSuccess) {
                  true -> ShellTheme.colors.diffAddedText
                  false -> ShellTheme.colors.dangerAccent
                  null -> MaterialTheme.colorScheme.onSurface
                },
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = keyValidationMessage,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      // Save Key / Save Custom Provider + Revoke / Delete row
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (!isCreatingCustom && activeProvider != null && activeProvider.isKeyConfigured) {
          OutlinedButton(
            onClick = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { onRevokeProviderKey(activeProvider.keystoreAlias) }
              } else {
                onRevokeProviderKey(activeProvider.keystoreAlias)
              }
            },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors =
              ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier = Modifier.heightIn(min = 48.dp).testTag("provider_revoke_key_button"),
          ) {
            Text("Revoke", style = MaterialTheme.typography.labelMedium)
          }
        }

        if (!isCreatingCustom && activeProvider?.isCustom == true) {
          IconButton(
            onClick = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { onDeleteCustomProvider(activeProvider.providerId) }
              } else {
                onDeleteCustomProvider(activeProvider.providerId)
              }
            },
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("delete_custom_provider_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DeleteOutline,
              contentDescription = "Delete custom provider",
              tint = ShellTheme.colors.dangerAccent,
            )
          }
        }

        val canSave =
          if (showCustomFields) {
            customNameInput.isNotBlank() &&
              customUrlInput.isNotBlank() &&
              (apiKeyInput.isNotBlank() || (!isCreatingCustom && activeProvider?.isKeyConfigured == true))
          } else {
            activeProvider != null && apiKeyInput.isNotBlank()
          }

        Button(
          onClick = {
            val performSave = {
              if (showCustomFields) {
                onSaveCustomProvider(
                  if (isCreatingCustom) null else activeProvider?.providerId,
                  customNameInput,
                  customUrlInput,
                  customProtocol,
                  apiKeyInput,
                )
                apiKeyInput = ""
              } else if (activeProvider != null) {
                onSavePreconfiguredKey(activeProvider.providerId, apiKeyInput)
                apiKeyInput = ""
              }
            }
            if (isKeyActionLocked) {
              onRequestBiometricUnlock(performSave)
            } else {
              performSave()
            }
          },
          enabled = canSave,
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
              .testTag(
                if (showCustomFields) "custom_provider_save_button" else "provider_save_key_button"
              ),
        ) {
          Text(
            text =
              if (showCustomFields) "Save Custom Provider"
              else stringResource(R.string.action_save_provider_key),
          )
        }
      }

      // Once saved, show Fetch Models + model checklist with per-model ping tests + Save Models
      if (!isCreatingCustom && activeProvider != null && activeProvider.isKeyConfigured) {
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "MODELS (${activeProvider.enabledModelIds.size} ENABLED)",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                if (activeProvider.fetchedModels.isEmpty()) {
                  "Fetch /models to pick & verify chat models"
                } else {
                  "${activeProvider.fetchedModels.size} discovered · check models & Save"
                },
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
            )
          }

          Spacer(modifier = Modifier.width(8.dp))

          OutlinedButton(
            onClick = { onFetchModels(activeProvider.providerId) },
            enabled = !isFetchingModels,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.heightIn(min = 48.dp).testTag("provider_fetch_models_button"),
          ) {
            if (isFetchingModels) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Fetching...")
            } else {
              Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.action_fetch_models))
            }
          }
        }

        if (activeProvider.fetchedModels.isNotEmpty()) {
          if (activeProvider.fetchedModels.size > 6) {
            OutlinedTextField(
              value = modelSearchQuery,
              onValueChange = { modelSearchQuery = it },
              label = { Text("Filter models...") },
              singleLine = true,
              textStyle = ShellCodeTextStyles.codeSnippet,
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                  unfocusedBorderColor = ShellTheme.colors.border,
                ),
              modifier = Modifier.fillMaxWidth().testTag("provider_model_filter_input"),
            )
          }

          val filteredModels =
            remember(activeProvider.fetchedModels, modelSearchQuery) {
              val q = modelSearchQuery.trim()
              if (q.isEmpty()) activeProvider.fetchedModels
              else {
                activeProvider.fetchedModels.filter {
                  it.id.contains(q, ignoreCase = true) ||
                    it.displayName.contains(q, ignoreCase = true)
                }
              }
            }

          LazyColumn(
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(max = 260.dp)
                .testTag("fetched_models_list"),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            items(filteredModels, key = { it.id }, contentType = { "model_item" }) { model ->
              val isChecked = model.id in draftEnabledModels
              val isTestingThis = model.id in testingModelIds

              Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color =
                  if (isChecked) ShellTheme.colors.surfaceSubtle
                  else MaterialTheme.colorScheme.surface,
                border =
                  BorderStroke(
                    1.dp,
                    if (isChecked) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.border,
                  ),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable {
                      draftEnabledModels =
                        if (isChecked) draftEnabledModels - model.id
                        else draftEnabledModels + model.id
                    },
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Checkbox(
                    checked = isChecked,
                    onCheckedChange = { checked ->
                      draftEnabledModels =
                        if (checked) draftEnabledModels + model.id
                        else draftEnabledModels - model.id
                    },
                    modifier =
                      Modifier.minimumInteractiveComponentSize()
                        .testTag("model_checkbox_${model.id}"),
                  )

                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = model.id,
                      style = ShellCodeTextStyles.codeSnippet,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    if (model.testStatus != ModelTestStatus.UNTESTED) {
                      val statusLabel =
                        when (model.testStatus) {
                          ModelTestStatus.TESTING -> "Pinging..."
                          ModelTestStatus.PASSED -> model.testMessage ?: "PASS"
                          ModelTestStatus.FAILED -> model.testMessage ?: "FAILED"
                          ModelTestStatus.UNTESTED -> ""
                        }
                      Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color =
                          when (model.testStatus) {
                            ModelTestStatus.PASSED -> ShellTheme.colors.diffAddedText
                            ModelTestStatus.FAILED -> ShellTheme.colors.dangerAccent
                            else -> ShellTheme.colors.secondaryText
                          },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                  }

                  OutlinedButton(
                    onClick = { onTestSingleModel(activeProvider.providerId, model.id) },
                    enabled = !isTestingThis,
                    shape = MaterialTheme.shapes.extraSmall,
                    border = BorderStroke(1.dp, ShellTheme.colors.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier =
                      Modifier.heightIn(min = 48.dp)
                        .testTag("test_model_button_${model.id}"),
                  ) {
                    if (isTestingThis) {
                      CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    } else {
                      Text(
                        text = stringResource(R.string.action_test_model),
                        style = MaterialTheme.typography.labelSmall,
                      )
                    }
                  }
                }
              }
            }
          }

          Button(
            onClick = {
              val orderedSelection =
                activeProvider.fetchedModels
                  .map { it.id }
                  .filter { it in draftEnabledModels }
              onSaveEnabledModels(activeProvider.providerId, orderedSelection)
            },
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
                .testTag("save_selected_models_button"),
          ) {
            Text("${stringResource(R.string.action_save_models)} (${draftEnabledModels.size})")
          }
        }
      }
    }
  }
}
