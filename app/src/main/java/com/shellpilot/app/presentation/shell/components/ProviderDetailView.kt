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
  onUpdateProviderEndpointUrl: (providerId: String, baseUrl: String) -> Unit = { _, _ -> },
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
  var isEditingAllowedEndpoint by remember(providerKey) { mutableStateOf(false) }
  var editableEndpointInput by remember(providerKey, activeProvider?.baseUrl) {
    mutableStateOf(activeProvider?.baseUrl.orEmpty())
  }
  val effectiveProtocol =
    if (showCustomFields) customProtocol
    else activeProvider?.protocol ?: LlmProviderType.OPENAI_COMPATIBLE
  val effectiveUrl =
    when {
      showCustomFields -> customUrlInput.trim()
      activeProvider?.allowsCustomBaseUrl == true && isEditingAllowedEndpoint ->
        editableEndpointInput.trim()
      else -> activeProvider?.baseUrl.orEmpty()
    }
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
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = protoBadge,
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
              )
              if (!isCreatingCustom && activeProvider != null) {
                ProviderCategoryBadge(category = activeProvider.freeCategory)
              }
            }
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
            onClick = { runCatching { uriHandler.openUri(portalUrl) } },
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
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Lock,
                  contentDescription =
                    if (activeProvider.allowsCustomBaseUrl) "Configurable provider endpoint"
                    else "Fixed provider endpoint",
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(15.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = activeProvider.baseUrl,
                    style = ShellCodeTextStyles.codeSnippet,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text =
                      if (activeProvider.allowsCustomBaseUrl) "Configurable Endpoint URL (HTTPS)"
                      else "Endpoint URL (HTTPS)",
                    style = MaterialTheme.typography.labelSmall,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
                if (activeProvider.allowsCustomBaseUrl) {
                  OutlinedButton(
                    onClick = { isEditingAllowedEndpoint = !isEditingAllowedEndpoint },
                    shape = MaterialTheme.shapes.extraSmall,
                    border = BorderStroke(1.dp, ShellTheme.colors.border),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier =
                      Modifier.heightIn(min = 48.dp).testTag("provider_edit_endpoint_button"),
                  ) {
                    Text(
                      text = if (isEditingAllowedEndpoint) "Cancel" else "Edit URL",
                      style = MaterialTheme.typography.labelSmall,
                    )
                  }
                }
              }

              if (activeProvider.allowsCustomBaseUrl && isEditingAllowedEndpoint) {
                OutlinedTextField(
                  value = editableEndpointInput,
                  onValueChange = { editableEndpointInput = it },
                  label = { Text("Account Endpoint URL (HTTPS)") },
                  singleLine = true,
                  textStyle = ShellCodeTextStyles.codeSnippet,
                  colors =
                    OutlinedTextFieldDefaults.colors(
                      focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                      unfocusedBorderColor = ShellTheme.colors.border,
                    ),
                  modifier = Modifier.fillMaxWidth().testTag("provider_editable_endpoint_input"),
                )
                Button(
                  onClick = {
                    onUpdateProviderEndpointUrl(activeProvider.providerId, editableEndpointInput)
                    isEditingAllowedEndpoint = false
                  },
                  enabled = editableEndpointInput.trim().startsWith("https://"),
                  shape = MaterialTheme.shapes.small,
                  elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                  modifier =
                    Modifier.fillMaxWidth()
                      .heightIn(min = 48.dp)
                      .testTag("provider_save_endpoint_button"),
                ) {
                  Text("Save Endpoint URL")
                }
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

        // How to Get API Key & Category/Rate-Limit Guide
        if (
          !showCustomFields &&
            activeProvider != null &&
            (activeProvider.howToGetApiSteps.isNotEmpty() ||
              activeProvider.freeTierSummary.isNotBlank())
        ) {
          ProviderHowToGetKeyCard(provider = activeProvider)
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
          ProviderDetailModelsTab(
            activeProvider = activeProvider,
            isFetchingModels = isFetchingModels,
            isBatchTestingModels = isBatchTestingModels,
            testingModelIds = testingModelIds,
            manualModelIdInput = manualModelIdInput,
            onManualModelIdChange = { manualModelIdInput = it },
            manualModelNameInput = manualModelNameInput,
            onManualModelNameChange = { manualModelNameInput = it },
            modelSearchQuery = modelSearchQuery,
            onModelSearchQueryChange = { modelSearchQuery = it },
            selectedCategory = selectedCategory,
            onSelectCategory = { selectedCategory = it },
            draftEnabledModels = draftEnabledModels,
            onUpdateDraftEnabledModels = { draftEnabledModels = it },
            onFetchModels = onFetchModels,
            onTestSingleModel = onTestSingleModel,
            onTestAllModels = onTestAllModels,
            onStopBatchModelTesting = onStopBatchModelTesting,
            onAddManualModel = onAddManualModel,
            onRemoveManualModel = onRemoveManualModel,
            onSaveEnabledModels = onSaveEnabledModels,
            onStatusMessage = onStatusMessage,
          )
        }
      }
    }
  }
}

