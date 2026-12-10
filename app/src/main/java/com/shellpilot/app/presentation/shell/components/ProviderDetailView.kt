package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelCategory
import com.shellpilot.app.domain.model.ModelPricingFilter
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ModelTier
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

enum class ProviderDetailTab(val label: String) {
  API_KEYS("API Keys"),
  MODELS("Models"),
}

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
  onAddManualModel: (providerId: String, modelId: String, displayName: String?) -> Unit,
  onRemoveManualModel: (providerId: String, modelId: String) -> Unit,
  onSaveEnabledModels: (providerId: String, enabledModelIds: List<String>) -> Unit,
  onStatusMessage: (String) -> Unit,
) {
  val clipboardManager = LocalClipboardManager.current
  val uriHandler = LocalUriHandler.current
  val providerKey = activeProvider?.providerId ?: CUSTOM_PROVIDER_SELECTION_ID

  var activeTab by remember(providerKey) { mutableStateOf(ProviderDetailTab.API_KEYS) }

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

  var manualModelIdInput by remember(providerKey) { mutableStateOf("") }
  var manualModelNameInput by remember(providerKey) { mutableStateOf("") }

  var modelSearchQuery by remember(providerKey) { mutableStateOf("") }
  var selectedCategory by remember(providerKey) { mutableStateOf(ModelCategory.ALL) }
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
  val effectiveProtocol =
    if (showCustomFields) customProtocol
    else activeProvider?.protocol ?: LlmProviderType.OPENAI_COMPATIBLE
  val effectiveUrl =
    if (showCustomFields) customUrlInput.trim() else activeProvider?.baseUrl.orEmpty()
  val effectiveFallbackModel =
    activeProvider?.defaultModel ?: effectiveProtocol.defaultModel

  Column(
    modifier = Modifier.fillMaxWidth().testTag("provider_detail_pane"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Header Card (Avatar + Identity + Endpoint + Portal Action)
    Surface(
      shape = MaterialTheme.shapes.small,
      color = ShellTheme.colors.surfaceSubtle,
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
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          ProviderBrandAvatar(
            providerId = activeProvider?.providerId ?: "custom",
            displayName = activeProvider?.displayName ?: "Custom Provider",
            size = 44.dp,
          )
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = activeProvider?.displayName ?: stringResource(R.string.label_custom_provider),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
            val protoBadge =
              when (effectiveProtocol) {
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
                  if (isReady) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
                ),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
            ) {
              Text(
                text =
                  when {
                    activeProvider.isKeyConfigured ->
                      "${activeProvider.apiKeys.size.coerceAtLeast(1)} KEY(S) ACTIVE"
                    !activeProvider.requiresApiKey -> "KEYLESS FREE"
                    else -> "SETUP REQUIRED"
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

        // Dedicated "Get API Key" Portal Button
        val portalUrl = activeProvider?.apiKeyPortalUrl
        if (portalUrl != null) {
          OutlinedButton(
            onClick = { uriHandler.openUri(portalUrl) },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
            modifier =
              Modifier.fillMaxWidth().testTag(
                if (activeProvider.providerId == "nvidia-nim") "nvidia_nim_get_key"
                else "provider_get_api_key_button"
              ),
          ) {
            Icon(
              imageVector = Icons.Outlined.Key,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "Get API Key (${activeProvider.displayName})",
              style = MaterialTheme.typography.labelMedium,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
              imageVector = Icons.Outlined.OpenInNew,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
            )
          }
        }

        if (!showCustomFields && activeProvider != null) {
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
                  text = "Endpoint URL (HTTPS)",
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

    // 2. Sub-Navigation (API Keys vs Models)
    Surface(
      shape = MaterialTheme.shapes.small,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth().testTag("provider_sub_nav_bar"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Surface(
          onClick = { activeTab = ProviderDetailTab.API_KEYS },
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (activeTab == ProviderDetailTab.API_KEYS) MaterialTheme.colorScheme.primary
            else Color.Transparent,
          modifier =
            Modifier.weight(1f).heightIn(min = 40.dp).testTag("provider_tab_api_keys"),
        ) {
          Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            Icon(
              imageVector = Icons.Outlined.Key,
              contentDescription = null,
              tint =
                if (activeTab == ProviderDetailTab.API_KEYS) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "API Keys",
              style = MaterialTheme.typography.labelLarge,
              color =
                if (activeTab == ProviderDetailTab.API_KEYS) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
            val count = activeProvider?.apiKeys?.size ?: 0
            if (count > 0) {
              Spacer(modifier = Modifier.width(6.dp))
              Surface(
                shape = CircleShape,
                color =
                  if (activeTab == ProviderDetailTab.API_KEYS)
                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                  else ShellTheme.colors.surfaceSubtle,
              ) {
                Text(
                  text = "$count",
                  style = ShellCodeTextStyles.toolBadge,
                  color =
                    if (activeTab == ProviderDetailTab.API_KEYS) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
              }
            }
          }
        }

        Surface(
          onClick = {
            if (!isCreatingCustom) {
              activeTab = ProviderDetailTab.MODELS
            }
          },
          enabled = !isCreatingCustom,
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (activeTab == ProviderDetailTab.MODELS) MaterialTheme.colorScheme.primary
            else Color.Transparent,
          modifier =
            Modifier.weight(1f).heightIn(min = 40.dp).testTag("provider_tab_models"),
        ) {
          Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            Icon(
              imageVector = Icons.Outlined.Hub,
              contentDescription = null,
              tint =
                if (isCreatingCustom) ShellTheme.colors.secondaryText
                else if (activeTab == ProviderDetailTab.MODELS) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "Models",
              style = MaterialTheme.typography.labelLarge,
              color =
                if (isCreatingCustom) ShellTheme.colors.secondaryText
                else if (activeTab == ProviderDetailTab.MODELS) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
            val modelCount = activeProvider?.fetchedModels?.size ?: 0
            if (modelCount > 0) {
              Spacer(modifier = Modifier.width(6.dp))
              Surface(
                shape = CircleShape,
                color =
                  if (activeTab == ProviderDetailTab.MODELS)
                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                  else ShellTheme.colors.surfaceSubtle,
              ) {
                Text(
                  text = "$modelCount",
                  style = ShellCodeTextStyles.toolBadge,
                  color =
                    if (activeTab == ProviderDetailTab.MODELS) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                )
              }
            }
          }
        }
      }
    }

    // 3. Tab Content
    when (activeTab) {
      ProviderDetailTab.API_KEYS -> {
        // Custom Provider Config Fields
        if (showCustomFields) {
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
                text = "CUSTOM ENDPOINT CONFIGURATION",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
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
                      Modifier.heightIn(min = 44.dp)
                        .testTag("custom_protocol_${proto.name.lowercase()}")
                        .clickable { customProtocol = proto },
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
            }
          }
        }

        // Keyless / Free Notice Card
        if (!showCustomFields && activeProvider?.requiresApiKey == false && activeProvider.apiKeys.isEmpty()) {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("keyless_provider_notice_card"),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "KEYLESS / FREE ACCESS READY",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.diffAddedText,
              )
              Text(
                text =
                  "${activeProvider.displayName} runs without an API key by default. You can immediately switch to the 'Models' tab to browse and test models. If you have a personal key or token for higher limits, you can add it below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        // Add API Key Box
        Surface(
          shape = MaterialTheme.shapes.small,
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("add_api_key_card"),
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
                label = { Text("Key Label (optional, e.g. Primary / Backup)") },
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
                      activeProvider?.isKeyConfigured == true && !isCreatingCustom -> "API Key"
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

              val canTestKey =
                !isTestingKey &&
                  effectiveUrl.isNotBlank() &&
                  (apiKeyInput.isNotBlank() ||
                    (!isCreatingCustom &&
                      (activeProvider?.isKeyConfigured == true || activeProvider?.requiresApiKey == false)))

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
                      if (showCustomFields) "custom_provider_save_button"
                      else "provider_save_key_button"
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

        // Saved API Keys List on the SAME page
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
                modifier = Modifier.heightIn(min = 44.dp).testTag("provider_test_all_keys_button"),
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
                  text = "MULTI-KEY ROUTING MODE",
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
      }

      ProviderDetailTab.MODELS -> {
        if (activeProvider != null) {
          // Action Card: Fetch Models
          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("provider_models_header_card"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                  text = "MODELS REPOSITORY",
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text =
                    "${activeProvider.fetchedModels.size} available · ${draftEnabledModels.size} enabled in chat",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }

              val canFetch = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured
              OutlinedButton(
                onClick = { onFetchModels(activeProvider.providerId) },
                enabled = canFetch && !isFetchingModels,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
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
          }

          if (activeProvider.providerId == "kilo-gateway-free") {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.fillMaxWidth().testTag("kilo_default_model_info_card"),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Text(
                  text = "DEFAULT ROUTE READY",
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = "Kilo Gateway uses kilo-auto/free by default—no extra model selection is required.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }

          // Add Model Manually Card
          Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("add_manual_model_card"),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "ADD MODEL MANUALLY",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  "Enter any model ID supported by ${activeProvider.displayName} (e.g. gpt-4.1-mini, sonar-pro, or claude-3-7-sonnet-latest) to test and use it directly.",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                OutlinedTextField(
                  value = manualModelIdInput,
                  onValueChange = { manualModelIdInput = it },
                  label = { Text("Model ID") },
                  placeholder = { Text("e.g. gpt-4.1-mini", style = ShellCodeTextStyles.codeSnippet) },
                  singleLine = true,
                  textStyle = ShellCodeTextStyles.codeSnippet,
                  colors =
                    OutlinedTextFieldDefaults.colors(
                      focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                      unfocusedBorderColor = ShellTheme.colors.border,
                    ),
                  modifier = Modifier.weight(1.3f).testTag("manual_model_id_input"),
                )

                OutlinedTextField(
                  value = manualModelNameInput,
                  onValueChange = { manualModelNameInput = it },
                  label = { Text("Display Name") },
                  placeholder = { Text("Optional") },
                  singleLine = true,
                  textStyle = MaterialTheme.typography.bodySmall,
                  colors =
                    OutlinedTextFieldDefaults.colors(
                      focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                      unfocusedBorderColor = ShellTheme.colors.border,
                    ),
                  modifier = Modifier.weight(1f).testTag("manual_model_name_input"),
                )
              }

              Button(
                onClick = {
                  val cleanId = manualModelIdInput.trim()
                  if (cleanId.isNotBlank()) {
                    onAddManualModel(
                      activeProvider.providerId,
                      cleanId,
                      manualModelNameInput.trim().ifEmpty { null },
                    )
                    draftEnabledModels = draftEnabledModels + cleanId
                    manualModelIdInput = ""
                    manualModelNameInput = ""
                  }
                },
                enabled = manualModelIdInput.isNotBlank(),
                shape = MaterialTheme.shapes.small,
                elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier =
                  Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("add_manual_model_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Add,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add Model to ${activeProvider.displayName}")
              }
            }
          }

          // Category Filter Pills
          val allModels = activeProvider.fetchedModels
          val categoryCounts =
            remember(allModels) {
              ModelCategory.entries.associateWith { cat ->
                when (cat) {
                  ModelCategory.ALL -> allModels.size
                  else -> allModels.count { cat in it.effectiveCategories }
                }
              }
            }

          val availableCategories =
            remember(categoryCounts) {
              ModelCategory.entries.filter { cat ->
                cat == ModelCategory.ALL || (categoryCounts[cat] ?: 0) > 0
              }
            }

          if (allModels.isNotEmpty()) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              availableCategories.forEach { category ->
                val selected = selectedCategory == category
                val count = categoryCounts[category] ?: 0
                val legacyTag =
                  when (category) {
                    ModelCategory.ALL -> "model_tier_filter_all"
                    ModelCategory.FREE -> "model_tier_filter_free"
                    ModelCategory.PAID -> "model_tier_filter_paid"
                    else -> "model_category_${category.name.lowercase()}"
                  }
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
                    Modifier.heightIn(min = 40.dp)
                      .testTag(legacyTag)
                      .clickable { selectedCategory = category },
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = "${category.label} ($count)",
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

          // Real Search Field
          if (allModels.isNotEmpty()) {
            OutlinedTextField(
              value = modelSearchQuery,
              onValueChange = { modelSearchQuery = it },
              placeholder = { Text("Search by model ID or name...", style = MaterialTheme.typography.bodySmall) },
              leadingIcon = {
                Icon(
                  imageVector = Icons.Outlined.Search,
                  contentDescription = null,
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(18.dp),
                )
              },
              trailingIcon = {
                if (modelSearchQuery.isNotEmpty()) {
                  IconButton(onClick = { modelSearchQuery = "" }) {
                    Icon(
                      imageVector = Icons.Outlined.Close,
                      contentDescription = "Clear search",
                      modifier = Modifier.size(16.dp),
                    )
                  }
                }
              },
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

          // Filtered Model Results
          val filteredModels =
            remember(allModels, selectedCategory, modelSearchQuery) {
              val q = modelSearchQuery.trim()
              allModels.filter { model ->
                val matchesCategory =
                  selectedCategory == ModelCategory.ALL || selectedCategory in model.effectiveCategories
                val matchesQuery =
                  q.isEmpty() ||
                    model.id.contains(q, ignoreCase = true) ||
                    model.displayName.contains(q, ignoreCase = true)
                matchesCategory && matchesQuery
              }
            }

          if (filteredModels.isNotEmpty()) {
            val workingModelIds =
              filteredModels.filter { it.testStatus == ModelTestStatus.PASSED }.map { it.id }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              val canTestModels = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured
              OutlinedButton(
                onClick = {
                  if (isBatchTestingModels) {
                    onStopBatchModelTesting()
                  } else {
                    onTestAllModels(activeProvider.providerId, filteredModels.map { it.id })
                  }
                },
                enabled = canTestModels && (filteredModels.isNotEmpty() || isBatchTestingModels),
                shape = MaterialTheme.shapes.small,
                border =
                  BorderStroke(
                    1.dp,
                    if (isBatchTestingModels) ShellTheme.colors.dangerAccent
                    else MaterialTheme.colorScheme.onSurface,
                  ),
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("provider_test_all_models_button"),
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
                  Text(
                    "Test All (${filteredModels.size})",
                    style = MaterialTheme.typography.labelMedium,
                  )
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
                  .heightIn(max = 380.dp)
                  .testTag("fetched_models_list"),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              items(filteredModels, key = { it.id }, contentType = { "model_item" }) { model ->
                val isChecked = model.id in draftEnabledModels
                val isTestingThis = model.id in testingModelIds
                val canTestThis = !activeProvider.requiresApiKey || activeProvider.isKeyConfigured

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
                    Modifier.fillMaxWidth().clickable {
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

                    Column(
                      modifier = Modifier.weight(1f),
                      verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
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

                        if (model.isManual) {
                          Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = ShellTheme.colors.surfaceSubtle,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                          ) {
                            Text(
                              text = "MANUAL",
                              style = ShellCodeTextStyles.toolBadge,
                              color = MaterialTheme.colorScheme.primary,
                              modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                          }
                        }

                        if (model.isAlwaysFree || model.tier != ModelTier.UNKNOWN) {
                          val badgeText =
                            when {
                              model.isAlwaysFree -> "ALWAYS FREE"
                              else -> model.tier.badge
                            }
                          val isFreeBadge = model.isAlwaysFree || model.tier == ModelTier.FREE
                          Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = ShellTheme.colors.surfaceSubtle,
                            border =
                              BorderStroke(
                                1.dp,
                                if (isFreeBadge) ShellTheme.colors.diffAddedText
                                else ShellTheme.colors.border,
                              ),
                          ) {
                            Text(
                              text = badgeText,
                              style = ShellCodeTextStyles.toolBadge,
                              color =
                                if (isFreeBadge) ShellTheme.colors.diffAddedText
                                else ShellTheme.colors.secondaryText,
                              modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                          }
                        }
                        if (model.lastLatencyMs != null) {
                          Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = ShellTheme.colors.surfaceSubtle,
                            border = BorderStroke(1.dp, ShellTheme.colors.border),
                          ) {
                            Text(
                              text = "${model.lastLatencyMs}ms",
                              style = ShellCodeTextStyles.toolBadge,
                              color = MaterialTheme.colorScheme.primary,
                              modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                          }
                        }
                      }

                      // Model categories badge row
                      val displayCats = model.effectiveCategories - ModelCategory.ALL - ModelCategory.FREE - ModelCategory.PAID
                      if (displayCats.isNotEmpty()) {
                        Row(
                          horizontalArrangement = Arrangement.spacedBy(4.dp),
                          verticalAlignment = Alignment.CenterVertically,
                        ) {
                          displayCats.take(3).forEach { cat ->
                            Text(
                              text = cat.label,
                              style = MaterialTheme.typography.labelSmall,
                              color = ShellTheme.colors.secondaryText,
                            )
                          }
                        }
                      }

                      if (model.testStatus != ModelTestStatus.UNTESTED) {
                        val statusLabel =
                          when (model.testStatus) {
                            ModelTestStatus.TESTING -> "Sending verification message..."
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
                      enabled = canTestThis && !isTestingThis,
                      shape = MaterialTheme.shapes.extraSmall,
                      border = BorderStroke(1.dp, ShellTheme.colors.border),
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                      modifier =
                        Modifier.heightIn(min = 44.dp).testTag("test_model_button_${model.id}"),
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

                    if (model.isManual) {
                      IconButton(
                        onClick = { onRemoveManualModel(activeProvider.providerId, model.id) },
                        modifier =
                          Modifier.minimumInteractiveComponentSize()
                            .testTag("remove_manual_model_button_${model.id}"),
                      ) {
                        Icon(
                          imageVector = Icons.Outlined.DeleteOutline,
                          contentDescription = "Remove manual model",
                          tint = ShellTheme.colors.dangerAccent,
                          modifier = Modifier.size(18.dp),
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
              modifier = Modifier.fillMaxWidth().testTag("empty_models_card"),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text =
                    if (activeProvider.fetchedModels.isEmpty()) {
                      if (!activeProvider.requiresApiKey) {
                        "No models loaded yet. Tap 'Fetch Models' above to query ${activeProvider.displayName}'s endpoint, or type a model ID directly in 'Add Model Manually'."
                      } else {
                        "No models loaded yet. Save an API key on the 'API Keys' tab and tap 'Fetch Models', or enter any model ID directly in 'Add Model Manually'."
                      }
                    } else {
                      "No models match category '${selectedCategory.label}' or filter '$modelSearchQuery'."
                    },
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
          }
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
            Modifier.heightIn(min = 44.dp).testTag("provider_test_saved_key_${entry.alias}"),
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
