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
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelPricingFilter
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

private const val NVIDIA_NIM_KEY_URL = "https://build.nvidia.com/"

@Composable
internal fun ProviderDetailView(
  activeProvider: SavedProviderConfig?,
  isCreatingCustom: Boolean,
  isTestingKey: Boolean,
  keyValidationMessage: String?,
  keyValidationSuccess: Boolean?,
  isFetchingModels: Boolean,
  isBatchTestingModels: Boolean,
  testingModelIds: Set<String>,
  testingKeyAliases: Set<String>,
  revealedKeySecretsByAlias: Map<String, String>,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onRequestSecretRevealAuth: (() -> Unit) -> Unit,
  onRevealProviderKey: (alias: String) -> Unit,
  onHideProviderKey: (alias: String) -> Unit,
  onTestProviderKey: (
    protocol: LlmProviderType,
    baseUrl: String,
    apiKeyInput: String,
    existingAlias: String?,
    fallbackModel: String,
  ) -> Unit,
  onSavePreconfiguredKey: (providerId: String, apiKey: String) -> Unit,
  onAddProviderApiKey: (providerId: String, label: String, apiKey: String) -> Unit,
  onRevokeProviderApiKey: (providerId: String, alias: String) -> Unit,
  onTestSavedProviderKey: (providerId: String, alias: String) -> Unit,
  onTestAllProviderKeys: (providerId: String) -> Unit,
  onSetKeyRoutingMode: (providerId: String, mode: ProviderKeyRoutingMode) -> Unit,
  onSaveCustomProvider: (
    providerId: String?,
    name: String,
    baseUrl: String,
    protocol: LlmProviderType,
    apiKey: String,
  ) -> Unit,
  onDeleteCustomProvider: (providerId: String) -> Unit,
  onFetchModels: (providerId: String) -> Unit,
  onTestSingleModel: (providerId: String, modelId: String) -> Unit,
  onTestAllModels: (providerId: String, modelIds: List<String>) -> Unit,
  onStopBatchModelTesting: () -> Unit,
  onSaveEnabledModels: (providerId: String, enabledModelIds: List<String>) -> Unit,
  onStatusMessage: (String) -> Unit,
) {
  val clipboardManager = LocalClipboardManager.current
  val uriHandler = LocalUriHandler.current
  val providerKey = activeProvider?.providerId ?: CUSTOM_PROVIDER_SELECTION_ID

  var apiKeyInput by remember(providerKey) { mutableStateOf("") }
  var keyLabelInput by remember(providerKey) { mutableStateOf("") }
  var revealInputKey by remember(providerKey) { mutableStateOf(false) }
  var pendingCopyAlias by remember(providerKey) { mutableStateOf<String?>(null) }

  var customNameInput by remember(providerKey, activeProvider?.displayName) {
    mutableStateOf(
      if (isCreatingCustom) ""
      else if (activeProvider?.isCustom == true) activeProvider.displayName
      else ""
    )
  }
  var customUrlInput by remember(providerKey, activeProvider?.baseUrl) {
    mutableStateOf(
      if (isCreatingCustom) ""
      else if (activeProvider?.isCustom == true) activeProvider.baseUrl
      else ""
    )
  }
  var customProtocol by remember(providerKey, activeProvider?.protocol) {
    mutableStateOf(
      if (isCreatingCustom) LlmProviderType.OPENAI_COMPATIBLE
      else activeProvider?.protocol ?: LlmProviderType.OPENAI_COMPATIBLE
    )
  }

  var modelSearchQuery by remember(providerKey) { mutableStateOf("") }
  var pricingFilter by remember(providerKey) { mutableStateOf(ModelPricingFilter.ALL) }
  var draftEnabledModels by remember(providerKey, activeProvider?.enabledModelIds) {
    mutableStateOf(activeProvider?.enabledModelIds?.toSet() ?: emptySet())
  }

  LaunchedEffect(activeProvider?.enabledModelIds) {
    if (activeProvider != null) {
      draftEnabledModels = activeProvider.enabledModelIds.toSet()
    }
  }

  LaunchedEffect(revealedKeySecretsByAlias, pendingCopyAlias) {
    val copyAlias = pendingCopyAlias ?: return@LaunchedEffect
    val secret = revealedKeySecretsByAlias[copyAlias]
    if (!secret.isNullOrBlank()) {
      clipboardManager.setText(AnnotatedString(secret))
      pendingCopyAlias = null
      onStatusMessage("API key copied to clipboard.")
    }
  }

  val showCustomFields = isCreatingCustom || activeProvider?.isCustom == true

  Column(
    modifier = Modifier.fillMaxWidth().testTag("provider_detail_pane"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Provider Header / Identity & Endpoint Card
    Surface(
      shape = MaterialTheme.shapes.small,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ProviderBrandAvatar(
            providerId = activeProvider?.providerId ?: "custom",
            displayName = activeProvider?.displayName ?: "Custom Provider",
            size = 42.dp,
          )
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = activeProvider?.displayName ?: stringResource(R.string.label_custom_provider),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            val protoBadge =
              when (if (showCustomFields) customProtocol else activeProvider?.protocol) {
                LlmProviderType.GEMINI -> "GEMINI PROTOCOL"
                LlmProviderType.ANTHROPIC -> "ANTHROPIC PROTOCOL"
                else -> "OPENAI-COMPATIBLE"
              }
            Text(
              text = protoBadge,
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.secondaryText,
            )
          }
          if (!isCreatingCustom && activeProvider != null) {
            val isReady = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = MaterialTheme.colorScheme.surface,
              border =
                BorderStroke(
                  1.dp,
                  if (isReady) ShellTheme.colors.diffAddedText
                  else ShellTheme.colors.border,
                ),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
            ) {
              Text(
                text =
                  when {
                    activeProvider.isKeyConfigured ->
                      "${activeProvider.apiKeys.size.coerceAtLeast(1)} KEY(S)"
                    !activeProvider.requiresApiKey -> "KEYLESS FREE"
                    else -> "NO KEY"
                  },
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (isReady) ShellTheme.colors.diffAddedText
                  else ShellTheme.colors.secondaryText,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
        }

        if (activeProvider?.providerId == "nvidia-nim") {
          OutlinedButton(
            onClick = { uriHandler.openUri(NVIDIA_NIM_KEY_URL) },
            modifier = Modifier.fillMaxWidth().testTag("nvidia_nim_get_key"),
          ) {
            Text("Get Free Key")
          }
        }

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
            placeholder = {
              Text("https://api.example.com/v1", style = ShellCodeTextStyles.codeSnippet)
            },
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
                  else MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier =
                  Modifier.heightIn(min = 48.dp)
                    .testTag("custom_protocol_${proto.name.lowercase()}")
                    .clickable { customProtocol = proto },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = label,
                    style = ShellCodeTextStyles.toolBadge,
                    color =
                      if (selectedProto) MaterialTheme.colorScheme.onPrimary
                      else MaterialTheme.colorScheme.onSurface,
                  )
                }

              }
            }
          }
        } else if (activeProvider != null) {
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("provider_locked_endpoint_card"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = "Fixed provider endpoint",
                tint = ShellTheme.colors.secondaryText,
                modifier = Modifier.size(15.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = activeProvider.baseUrl,
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "Pre-configured endpoint (read-only)",
                  style = MaterialTheme.typography.labelSmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
          }
        }
      }
    }

    if (isKeyActionLocked) {
      BiometricGateBanner(onClick = { onRequestBiometricUnlock {} })
    }

    // Saved Keys List & Multi-Key Routing Controls
    if (!isCreatingCustom && activeProvider != null && activeProvider.apiKeys.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "SAVED API KEYS (${activeProvider.apiKeys.size})",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        if (activeProvider.apiKeys.size > 1) {
          OutlinedButton(
            onClick = { onTestAllProviderKeys(activeProvider.providerId) },
            enabled = testingKeyAliases.isEmpty(),
            shape = MaterialTheme.shapes.extraSmall,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("provider_test_all_keys_button"),
          ) {
            if (testingKeyAliases.isNotEmpty()) {
              CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Testing Keys...", style = MaterialTheme.typography.labelSmall)
            } else {
              Text("Test All Keys", style = MaterialTheme.typography.labelSmall)
            }
          }
        }
      }

      if (activeProvider.apiKeys.size > 1) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("provider_key_routing_card"),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(
              text = "MULTI-KEY ROUTING · SHARED MODELS",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              ProviderKeyRoutingMode.entries.forEach { mode ->
                val selected = activeProvider.keyRoutingMode == mode
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  color =
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surface,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  tonalElevation = 0.dp,
                  shadowElevation = 0.dp,
                  modifier =
                    Modifier.weight(1f)
                      .heightIn(min = 48.dp)
                      .testTag("provider_routing_${mode.name.lowercase()}")
                      .clickable { onSetKeyRoutingMode(activeProvider.providerId, mode) },
                ) {
                  Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                  ) {
                    Text(
                      text = mode.label,
                      style = ShellCodeTextStyles.toolBadge,
                      color =
                        if (selected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = mode.description,
                      style = MaterialTheme.typography.labelSmall,
                      color =
                        if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                        else ShellTheme.colors.secondaryText,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
          }
        }
      }

      Column(
        modifier = Modifier.fillMaxWidth().testTag("provider_saved_keys_list"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        activeProvider.apiKeys.forEach { keyEntry ->
          SavedApiKeyCard(
            entry = keyEntry,
            revealedSecret =
              if (isKeyActionLocked) null else revealedKeySecretsByAlias[keyEntry.alias],
            isTesting = keyEntry.alias in testingKeyAliases,
            isKeyActionLocked = isKeyActionLocked,
            onToggleReveal = {
              val currentlyRevealed =
                !isKeyActionLocked && revealedKeySecretsByAlias.containsKey(keyEntry.alias)
              if (currentlyRevealed) {
                onHideProviderKey(keyEntry.alias)
              } else {
                onRequestSecretRevealAuth {
                  onRevealProviderKey(keyEntry.alias)
                }
              }
            },
            onCopy = {
              val existingSecret =
                if (isKeyActionLocked) null else revealedKeySecretsByAlias[keyEntry.alias]
              if (!existingSecret.isNullOrBlank()) {
                clipboardManager.setText(AnnotatedString(existingSecret))
                onStatusMessage("API key copied to clipboard.")
              } else {
                pendingCopyAlias = keyEntry.alias
                onRequestSecretRevealAuth {
                  onRevealProviderKey(keyEntry.alias)
                }
              }
            },
            onTest = { onTestSavedProviderKey(activeProvider.providerId, keyEntry.alias) },
            onRevoke = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock {
                  onRevokeProviderApiKey(activeProvider.providerId, keyEntry.alias)
                }
              } else {
                onRevokeProviderApiKey(activeProvider.providerId, keyEntry.alias)
              }
            },
          )
        }
      }
    }

    // Add New API Key Form
    Surface(
      shape = MaterialTheme.shapes.small,
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text =
            when {
              isCreatingCustom -> "INITIAL API KEY"
              activeProvider?.apiKeys?.isNotEmpty() == true -> "ADD ANOTHER API KEY"
              activeProvider?.requiresApiKey == false -> "ADD OPTIONAL API KEY"
              else -> "ADD API KEY"
            },
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )

        if (!showCustomFields && activeProvider != null) {
          OutlinedTextField(
            value = keyLabelInput,
            onValueChange = { keyLabelInput = it },
            label = { Text("Key Label (optional, e.g. Personal / Backup)") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("provider_key_label_input"),
          )
        }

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
                when {
                  activeProvider?.isKeyConfigured == true && !isCreatingCustom -> "New API Key"
                  activeProvider?.requiresApiKey == false && !isCreatingCustom -> "Optional API Key"
                  else -> "API Key"
                }
              )
            },
            singleLine = true,
            visualTransformation =
              if (revealInputKey && !isKeyActionLocked) VisualTransformation.None
              else PasswordVisualTransformation(),
            trailingIcon = {
              IconButton(
                onClick = {
                  if (isKeyActionLocked) {
                    onRequestBiometricUnlock { revealInputKey = true }
                  } else {
                    revealInputKey = !revealInputKey
                  }
                },
                modifier =
                  Modifier.minimumInteractiveComponentSize()
                    .testTag("provider_toggle_key_visibility"),
              ) {
                Icon(
                  imageVector =
                    if (revealInputKey && !isKeyActionLocked) Icons.Outlined.VisibilityOff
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
            if (showCustomFields) customUrlInput.trim() else activeProvider?.baseUrl.orEmpty()
          val effectiveFallbackModel =
            activeProvider?.defaultModel ?: effectiveProtocol.defaultModel
          val canTestKey =
            !isTestingKey &&
              effectiveUrl.isNotBlank() &&
              (apiKeyInput.isNotBlank() ||
                (!isCreatingCustom && activeProvider?.isKeyConfigured == true))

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
              Text(
                stringResource(R.string.action_test_key),
                style = MaterialTheme.typography.labelMedium,
              )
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

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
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
                (apiKeyInput.isNotBlank() ||
                  (!isCreatingCustom && activeProvider?.isKeyConfigured == true))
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
                  keyLabelInput = ""
                } else if (activeProvider != null) {
                  if (activeProvider.apiKeys.isEmpty()) {
                    onSavePreconfiguredKey(activeProvider.providerId, apiKeyInput)
                  } else {
                    onAddProviderApiKey(activeProvider.providerId, keyLabelInput, apiKeyInput)
                  }
                  apiKeyInput = ""
                  keyLabelInput = ""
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
            Icon(
              imageVector = Icons.Outlined.Add,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text =
                when {
                  showCustomFields -> "Save Custom Provider"
                  activeProvider?.apiKeys?.isNotEmpty() == true -> "Add API Key"
                  else -> stringResource(R.string.action_save_provider_key)
                }
            )
          }
        }
      }
    }

    // Available & Fetched Models Panel (defaults pre-populated + Free/Paid/All + Test All + Select Working)
    if (!isCreatingCustom && activeProvider != null) {
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      val canUseModelsWithoutSavedKey = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "MODELS (${draftEnabledModels.size} ENABLED)",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              when {
                activeProvider.isKeyConfigured ->
                  "${activeProvider.fetchedModels.size} available · shared across ${activeProvider.apiKeys.size.coerceAtLeast(1)} key(s)"
                !activeProvider.requiresApiKey ->
                  "${activeProvider.fetchedModels.size} available · keyless ready (optional key supported)"
                else ->
                  "${activeProvider.fetchedModels.size} defaults · add an API key to fetch or test"
              },
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        }

        Spacer(modifier = Modifier.width(8.dp))

        OutlinedButton(
          onClick = { onFetchModels(activeProvider.providerId) },
          enabled = canUseModelsWithoutSavedKey && !isFetchingModels,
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

      val allCount = activeProvider.fetchedModels.size
      val freeCount = activeProvider.fetchedModels.count { it.tier == ModelTier.FREE }
      val paidCount = activeProvider.fetchedModels.count { it.tier == ModelTier.PAID }

      if (allCount > 0) {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(
            ModelPricingFilter.ALL to "All ($allCount)",
            ModelPricingFilter.FREE to "Free ($freeCount)",
            ModelPricingFilter.PAID to "Paid ($paidCount)",
          ).forEach { (filter, label) ->
            val selected = pricingFilter == filter
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color =
                if (selected) MaterialTheme.colorScheme.primary
                else ShellTheme.colors.surfaceSubtle,
              border =
                BorderStroke(
                  1.dp,
                  if (selected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
                ),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.heightIn(min = 48.dp)
                  .testTag("model_tier_filter_${filter.name.lowercase()}")
                  .clickable { pricingFilter = filter },
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = label,
                  style = ShellCodeTextStyles.toolBadge,
                  color =
                    if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }

      if (allCount > 4) {
        OutlinedTextField(
          value = modelSearchQuery,
          onValueChange = { modelSearchQuery = it },
          label = { Text("Search models...") },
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
        remember(activeProvider.fetchedModels, modelSearchQuery, pricingFilter) {
          val q = modelSearchQuery.trim()
          activeProvider.fetchedModels.filter { model ->
            val matchesTier =
              when (pricingFilter) {
                ModelPricingFilter.ALL -> true
                ModelPricingFilter.FREE -> model.tier == ModelTier.FREE
                ModelPricingFilter.PAID -> model.tier == ModelTier.PAID
              }
            val matchesQuery =
              q.isEmpty() ||
                model.id.contains(q, ignoreCase = true) ||
                model.displayName.contains(q, ignoreCase = true)
            matchesTier && matchesQuery
          }
        }

      if (filteredModels.isNotEmpty()) {
        val workingModelIds =
          filteredModels.filter { it.testStatus == ModelTestStatus.PASSED }.map { it.id }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              if (isBatchTestingModels) {
                onStopBatchModelTesting()
              } else {
                onTestAllModels(activeProvider.providerId, filteredModels.map { it.id })
              }
            },
            enabled = canUseModelsWithoutSavedKey && (filteredModels.isNotEmpty() || isBatchTestingModels),
            shape = MaterialTheme.shapes.small,
            border =
              BorderStroke(
                1.dp,
                if (isBatchTestingModels) ShellTheme.colors.dangerAccent
                else MaterialTheme.colorScheme.onSurface,
              ),
            modifier =
              Modifier.weight(1f).heightIn(min = 48.dp).testTag("provider_test_all_models_button"),
          ) {
            if (isBatchTestingModels) {
              Icon(
                imageVector = Icons.Outlined.Stop,
                contentDescription = null,
                tint = ShellTheme.colors.dangerAccent,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Stop Testing", style = MaterialTheme.typography.labelMedium)
            } else {
              Icon(
                imageVector = Icons.Outlined.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Test All (${filteredModels.size})", style = MaterialTheme.typography.labelMedium)
            }
          }

          OutlinedButton(
            onClick = {
              draftEnabledModels = draftEnabledModels + workingModelIds
              onStatusMessage(
                "Selected ${workingModelIds.size} verified model(s). Tap Save Models to apply."
              )
            },
            enabled = workingModelIds.isNotEmpty(),
            shape = MaterialTheme.shapes.small,
            border =
              BorderStroke(
                1.dp,
                if (workingModelIds.isNotEmpty()) ShellTheme.colors.diffAddedText
                else ShellTheme.colors.border,
              ),
            modifier =
              Modifier.weight(1f)
                .heightIn(min = 48.dp)
                .testTag("provider_select_working_models_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.DoneAll,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              "Select Working (${workingModelIds.size})",
              style = MaterialTheme.typography.labelMedium,
            )
          }
        }

        LazyColumn(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(max = 300.dp)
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

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = model.id,
                      style = ShellCodeTextStyles.codeSnippet,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f, fill = false),
                    )
                    if (model.tier != ModelTier.UNKNOWN) {
                      Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = ShellTheme.colors.surfaceSubtle,
                        border =
                          BorderStroke(
                            1.dp,
                            if (model.tier == ModelTier.FREE) ShellTheme.colors.diffAddedText
                            else ShellTheme.colors.border,
                          ),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                      ) {
                        Text(
                          text = model.tier.badge,
                          style = ShellCodeTextStyles.toolBadge,
                          color =
                            if (model.tier == ModelTier.FREE) ShellTheme.colors.diffAddedText
                            else ShellTheme.colors.secondaryText,
                          modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                      }
                    }
                  }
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
                  enabled = canUseModelsWithoutSavedKey && !isTestingThis,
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
            val extraSelections =
              draftEnabledModels.filter { id -> activeProvider.fetchedModels.none { it.id == id } }
            onSaveEnabledModels(activeProvider.providerId, orderedSelection + extraSelections)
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
      } else {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text =
              if (activeProvider.fetchedModels.isEmpty()) {
                if (!activeProvider.requiresApiKey) {
                  "No models listed yet. Tap Fetch Models to load available models."
                } else {
                  "No models listed yet. Save an API key and tap Fetch Models."
                }
              } else {
                "No models match the current Free/Paid filter or search query."
              },
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
            modifier = Modifier.padding(12.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun SavedApiKeyCard(
  entry: ProviderApiKeyEntry,
  revealedSecret: String?,
  isTesting: Boolean,
  isKeyActionLocked: Boolean,
  onToggleReveal: () -> Unit,
  onCopy: () -> Unit,
  onTest: () -> Unit,
  onRevoke: () -> Unit,
) {
  val isRevealed = !revealedSecret.isNullOrBlank() && !isKeyActionLocked
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        1.dp,
        when (entry.lastTestSuccess) {
          true -> ShellTheme.colors.diffAddedText
          false -> ShellTheme.colors.dangerAccent
          null -> ShellTheme.colors.border
        },
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("provider_key_row_${entry.alias}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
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
          Text(
            text = entry.label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (entry.isPrimary) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
            ) {
              Text(
                text = "PRIMARY",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
        }

        if (entry.lastTestSuccess != null) {
          Text(
            text = if (entry.lastTestSuccess) "HEALTHY" else "FAILED",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (entry.lastTestSuccess) ShellTheme.colors.diffAddedText
              else ShellTheme.colors.dangerAccent,
          )
        }
      }

      Text(
        text =
          if (isRevealed) revealedSecret
          else entry.maskedPreview ?: "LOCKED",
        style = ShellCodeTextStyles.codeSnippet,
        color =
          if (isRevealed) MaterialTheme.colorScheme.onSurface
          else ShellTheme.colors.secondaryText,
        maxLines = if (isRevealed) 3 else 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.testTag("provider_key_secret_text_${entry.alias}"),
      )

      if (!entry.lastTestMessage.isNullOrBlank()) {
        Text(
          text = entry.lastTestMessage,
          style = MaterialTheme.typography.labelSmall,
          color =
            if (entry.lastTestSuccess == false) ShellTheme.colors.dangerAccent
            else ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        IconButton(
          onClick = onToggleReveal,
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .testTag("provider_reveal_key_${entry.alias}"),
        ) {
          Icon(
            imageVector =
              if (isRevealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = if (isRevealed) "Hide saved API key" else "Reveal saved API key",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        IconButton(
          onClick = onCopy,
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .testTag("provider_copy_key_${entry.alias}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.ContentCopy,
            contentDescription = "Copy saved API key",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }

        OutlinedButton(
          onClick = onTest,
          enabled = !isTesting,
          shape = MaterialTheme.shapes.extraSmall,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
          modifier =
            Modifier.heightIn(min = 48.dp).testTag("provider_test_saved_key_${entry.alias}"),
        ) {
          if (isTesting) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
          } else {
            Text("Test", style = MaterialTheme.typography.labelSmall)
          }
        }

        Spacer(modifier = Modifier.width(6.dp))

        IconButton(
          onClick = onRevoke,
          modifier =
            Modifier.minimumInteractiveComponentSize()
              .testTag("provider_revoke_key_${entry.alias}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = "Revoke API key",
            tint = ShellTheme.colors.dangerAccent,
          )
        }
      }
    }
  }
}

@Composable
internal fun BiometricGateBanner(onClick: () -> Unit) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth()
        .testTag("provider_biometric_gate_banner")
        .clickable(onClick = onClick),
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
