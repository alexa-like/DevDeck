package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ProviderFreeCategory
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.presentation.shell.ProviderViewMode
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

const val CUSTOM_PROVIDER_SELECTION_ID = "__custom_new__"

enum class ProviderDirectoryFilter(val label: String) {
  ALL("All"),
  PERMANENT_FREE("Permanent Free"),
  RENEWABLE_CREDITS("Renewable Credits"),
  ONE_TIME_TRIAL("One-Time Trial"),
  KEYLESS("Keyless"),
  ANTHROPIC("Anthropic"),
  PAID_BYOK("Paid / BYOK"),
  ;

  fun matches(provider: SavedProviderConfig): Boolean =
    when (this) {
      ALL -> true
      PERMANENT_FREE -> provider.freeCategory == ProviderFreeCategory.PERMANENT_FREE
      RENEWABLE_CREDITS -> provider.freeCategory == ProviderFreeCategory.RENEWABLE_CREDITS
      ONE_TIME_TRIAL -> provider.freeCategory == ProviderFreeCategory.ONE_TIME_TRIAL
      KEYLESS -> !provider.requiresApiKey
      ANTHROPIC -> provider.protocol == LlmProviderType.ANTHROPIC
      PAID_BYOK -> provider.freeCategory == ProviderFreeCategory.PAID_BYOK
    }
}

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
  onUpdateProviderEndpointUrl: (providerId: String, baseUrl: String) -> Unit = { _, _ -> },
  onFetchModels: (providerId: String) -> Unit,
  onTestSingleModel: (providerId: String, modelId: String) -> Unit,
  onSaveEnabledModels: (providerId: String, enabledModelIds: List<String>) -> Unit,
  isDetailOpen: Boolean = true,
  viewMode: ProviderViewMode = ProviderViewMode.LIST,
  onChangeViewMode: (ProviderViewMode) -> Unit = {},
  onOpenProviderDetail: (String) -> Unit = onSelectProvider,
  revealedKeySecretsByAlias: Map<String, String> = emptyMap(),
  testingKeyAliases: Set<String> = emptySet(),
  isBatchTestingModels: Boolean = false,
  onRequestSecretRevealAuth: (() -> Unit) -> Unit = { it() },
  onRevealProviderKey: (alias: String) -> Unit = {},
  onHideProviderKey: (alias: String) -> Unit = {},
  onAddProviderApiKey: (providerId: String, label: String, apiKey: String) -> Unit = { _, _, _ -> },
  onRevokeProviderApiKey: (providerId: String, alias: String) -> Unit = { _, alias ->
    onRevokeProviderKey(alias)
  },
  onTestSavedProviderKey: (providerId: String, alias: String) -> Unit = { _, _ -> },
  onTestAllProviderKeys: (providerId: String) -> Unit = {},
  onSetKeyRoutingMode: (providerId: String, mode: ProviderKeyRoutingMode) -> Unit = { _, _ -> },
  onTestAllModels: (providerId: String, modelIds: List<String>) -> Unit = { _, _ -> },
  onStopBatchModelTesting: () -> Unit = {},
  onAddManualModel: (providerId: String, modelId: String, displayName: String?) -> Unit = { _, _, _ -> },
  onRemoveManualModel: (providerId: String, modelId: String) -> Unit = { _, _ -> },
  onStatusMessage: (String) -> Unit = {},
  isKeyActionLocked: Boolean = false,
  onRequestBiometricUnlock: (() -> Unit) -> Unit = { it() },
  modifier: Modifier = Modifier,
) {
  val httpProviders =
    remember(providers) { providers.filter { it.protocol != LlmProviderType.CLI_BACKED } }
  val isCreatingCustom = selectedProviderId == CUSTOM_PROVIDER_SELECTION_ID
  val activeProvider =
    if (isCreatingCustom) null
    else {
      httpProviders.firstOrNull { it.providerId == selectedProviderId }
        ?: httpProviders.firstOrNull()
    }

  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.fillMaxWidth().testTag("provider_config_section"),
  ) {
    AnimatedContent(
      targetState = isDetailOpen,
      transitionSpec = { fadeIn() togetherWith fadeOut() },
      label = "provider_hub_transition",
    ) { detailVisible ->
      if (!detailVisible) {
        ProviderDirectoryView(
          providers = httpProviders,
          viewMode = viewMode,
          isKeyActionLocked = isKeyActionLocked,
          onRequestBiometricUnlock = onRequestBiometricUnlock,
          onChangeViewMode = onChangeViewMode,
          onOpenProvider = onOpenProviderDetail,
        )
      } else {
        Column(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          ProviderDetailView(
            activeProvider = activeProvider,
            isCreatingCustom = isCreatingCustom,
            isTestingKey = isTestingKey,
            keyValidationMessage = keyValidationMessage,
            keyValidationSuccess = keyValidationSuccess,
            isFetchingModels = isFetchingModels,
            isBatchTestingModels = isBatchTestingModels,
            testingModelIds = testingModelIds,
            testingKeyAliases = testingKeyAliases,
            revealedKeySecretsByAlias = revealedKeySecretsByAlias,
            isKeyActionLocked = isKeyActionLocked,
            onRequestBiometricUnlock = onRequestBiometricUnlock,
            onRequestSecretRevealAuth = onRequestSecretRevealAuth,
            onRevealProviderKey = onRevealProviderKey,
            onHideProviderKey = onHideProviderKey,
            onTestProviderKey = onTestProviderKey,
            onSavePreconfiguredKey = onSavePreconfiguredKey,
            onAddProviderApiKey = onAddProviderApiKey,
            onRevokeProviderApiKey = onRevokeProviderApiKey,
            onTestSavedProviderKey = onTestSavedProviderKey,
            onTestAllProviderKeys = onTestAllProviderKeys,
            onSetKeyRoutingMode = onSetKeyRoutingMode,
            onSaveCustomProvider = onSaveCustomProvider,
            onDeleteCustomProvider = onDeleteCustomProvider,
            onUpdateProviderEndpointUrl = onUpdateProviderEndpointUrl,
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

@Composable
private fun ProviderDirectoryView(
  providers: List<SavedProviderConfig>,
  viewMode: ProviderViewMode,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onChangeViewMode: (ProviderViewMode) -> Unit,
  onOpenProvider: (String) -> Unit,
) {
  var searchQuery by remember { mutableStateOf("") }
  var selectedFilter by remember { mutableStateOf(ProviderDirectoryFilter.ALL) }
  val filterCounts =
    remember(providers) {
      ProviderDirectoryFilter.entries.associateWith { filter ->
        providers.count { filter.matches(it) }
      }
    }
  val filteredProviders =
    remember(providers, searchQuery, selectedFilter) {
      val q = searchQuery.trim()
      providers.filter { provider ->
        val matchesCategory = selectedFilter.matches(provider)
        val matchesQuery =
          q.isEmpty() ||
            provider.displayName.contains(q, ignoreCase = true) ||
            provider.providerId.contains(q, ignoreCase = true) ||
            provider.baseUrl.contains(q, ignoreCase = true) ||
            provider.freeCategory.label.contains(q, ignoreCase = true) ||
            provider.freeTierSummary.contains(q, ignoreCase = true) ||
            provider.protocol.displayName.contains(q, ignoreCase = true)
        matchesCategory && matchesQuery
      }
    }

  Column(
    modifier = Modifier.fillMaxWidth().padding(14.dp).testTag("provider_directory_view"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Outlined.Hub,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "AI PROVIDERS",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        val readyCount = providers.count { !it.requiresApiKey || it.isKeyConfigured }
        val modelsCount = providers.sumOf { it.fetchedModels.size }
        Text(
          text = "$readyCount of ${providers.size} ready · $modelsCount models loaded",
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
        )
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (viewMode == ProviderViewMode.LIST) MaterialTheme.colorScheme.primary
            else ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
        ) {
          IconButton(
            onClick = { onChangeViewMode(ProviderViewMode.LIST) },
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("provider_view_mode_list"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ViewList,
              contentDescription = "List view",
              tint =
                if (viewMode == ProviderViewMode.LIST) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (viewMode == ProviderViewMode.GRID) MaterialTheme.colorScheme.primary
            else ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
        ) {
          IconButton(
            onClick = { onChangeViewMode(ProviderViewMode.GRID) },
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("provider_view_mode_grid"),
          ) {
            Icon(
              imageVector = Icons.Outlined.GridView,
              contentDescription = "Grid view",
              tint =
                if (viewMode == ProviderViewMode.GRID) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }

    if (providers.size > 5) {
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = {
          Text(
            "Filter by provider, category, or endpoint...",
            style = MaterialTheme.typography.bodySmall,
          )
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = ShellTheme.colors.secondaryText,
            modifier = Modifier.size(18.dp),
          )
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall,
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = ShellTheme.colors.border,
          ),
        modifier = Modifier.fillMaxWidth().testTag("provider_directory_search_input"),
      )
    }

    Row(
      modifier =
        Modifier.fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .testTag("provider_category_filter_row"),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ProviderDirectoryFilter.entries.forEach { filter ->
        val count = filterCounts[filter] ?: 0
        if (filter == ProviderDirectoryFilter.ALL || count > 0) {
          val selected = selectedFilter == filter
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color =
              if (selected) MaterialTheme.colorScheme.primary
              else ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.heightIn(min = 48.dp)
                .testTag("provider_category_filter_${filter.name.lowercase()}")
                .clickable { selectedFilter = filter },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = "${filter.label} ($count)",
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

    if (isKeyActionLocked) {
      BiometricGateBanner(onClick = { onRequestBiometricUnlock {} })
    }

    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    if (filteredProviders.isEmpty()) {
      Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("provider_directory_empty"),
      ) {
        Text(
          text = "No providers match your current search or category filter.",
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
          modifier = Modifier.padding(14.dp),
        )
      }
    } else {
      when (viewMode) {
        ProviderViewMode.LIST -> {
          Column(
            modifier = Modifier.fillMaxWidth().testTag("provider_directory_list"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            filteredProviders.forEach { provider ->
              ProviderListRowCard(
                provider = provider,
                onClick = { onOpenProvider(provider.providerId) },
              )
            }
          }
        }

        ProviderViewMode.GRID -> {
          Column(
            modifier = Modifier.fillMaxWidth().testTag("provider_directory_grid"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            filteredProviders.chunked(2).forEach { rowProviders ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                rowProviders.forEach { provider ->
                  ProviderGridCard(
                    provider = provider,
                    onClick = { onOpenProvider(provider.providerId) },
                    modifier = Modifier.weight(1f),
                  )
                }
                if (rowProviders.size == 1) {
                  Spacer(modifier = Modifier.weight(1f))
                }
              }
            }
          }
        }
      }
    }

    OutlinedButton(
      onClick = { onOpenProvider(CUSTOM_PROVIDER_SELECTION_ID) },
      shape = MaterialTheme.shapes.small,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      modifier =
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("provider_chip_custom"),
    ) {
      Icon(
        imageVector = Icons.Outlined.Add,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(
        text = stringResource(R.string.label_custom_provider),
        style = MaterialTheme.typography.labelLarge,
      )
    }
  }
}

@Composable
private fun ProviderListRowCard(
  provider: SavedProviderConfig,
  onClick: () -> Unit,
) {
  val isReady = !provider.requiresApiKey || provider.isKeyConfigured
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color =
      if (isReady) ShellTheme.colors.surfaceSubtle
      else MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        1.dp,
        if (isReady) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth()
        .heightIn(min = 56.dp)
        .testTag("provider_card_${provider.providerId}")
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      ProviderBrandAvatar(
        providerId = provider.providerId,
        displayName = provider.displayName,
        size = 40.dp,
      )

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = provider.displayName,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (!provider.requiresApiKey) {
            Text(
              text = "KEYLESS",
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.diffAddedText,
            )
          }
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ProviderCategoryBadge(category = provider.freeCategory)
          if (provider.protocol == LlmProviderType.ANTHROPIC && provider.providerId != "anthropic") {
            Text(
              text = "ANTHROPIC",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        }
        val keyLabel =
          when {
            provider.apiKeys.isNotEmpty() -> "${provider.apiKeys.size} key(s)"
            !provider.requiresApiKey -> "Keyless"
            else -> "No API key"
          }
        Text(
          text =
            "$keyLabel · ${provider.enabledModelIds.size} enabled · ${provider.fetchedModels.size} models",
          style = MaterialTheme.typography.bodySmall,
          color = ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (isReady) {
        Icon(
          imageVector = Icons.Outlined.CheckCircle,
          contentDescription = if (provider.requiresApiKey) "Configured" else "Ready",
          tint = ShellTheme.colors.diffAddedText,
          modifier = Modifier.size(16.dp),
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        contentDescription = "Open ${provider.displayName}",
        tint = ShellTheme.colors.secondaryText,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun ProviderGridCard(
  provider: SavedProviderConfig,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isReady = !provider.requiresApiKey || provider.isKeyConfigured
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color =
      if (isReady) ShellTheme.colors.surfaceSubtle
      else MaterialTheme.colorScheme.surface,
    border =
      BorderStroke(
        1.dp,
        if (isReady) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      modifier
        .heightIn(min = 108.dp)
        .testTag("provider_card_${provider.providerId}")
        .clickable(onClick = onClick),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
      ) {
        ProviderBrandAvatar(
          providerId = provider.providerId,
          displayName = provider.displayName,
          size = 36.dp,
        )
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
                provider.isKeyConfigured -> "READY"
                !provider.requiresApiKey -> "FREE"
                else -> "SETUP"
              },
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (isReady) ShellTheme.colors.diffAddedText
              else ShellTheme.colors.secondaryText,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = provider.displayName,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        ProviderCategoryBadge(category = provider.freeCategory)
        Text(
          text =
            if (!provider.requiresApiKey && provider.apiKeys.isEmpty()) {
              "Keyless · ${provider.fetchedModels.size} models"
            } else {
              "${provider.apiKeys.size} keys · ${provider.fetchedModels.size} models"
            },
          style = MaterialTheme.typography.labelSmall,
          color = ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}
