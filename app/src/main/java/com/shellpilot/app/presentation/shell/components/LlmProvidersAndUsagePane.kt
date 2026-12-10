package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.data.backend.BackendCapabilities
import com.shellpilot.app.data.backend.BackendHealthPingResult
import com.shellpilot.app.data.llm.ProviderUsageSnapshot
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale

private data class QuickSwitchModelEntry(
  val provider: SavedProviderConfig,
  val modelId: String,
  val info: ProviderModelInfo?,
  val isAlwaysFree: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LlmProvidersAndUsagePane(
  providerConfigs: List<SavedProviderConfig>,
  isTestingKey: Boolean,
  keyValidationMessage: String?,
  keyValidationSuccess: Boolean?,
  revealedKeySecretsByAlias: Map<String, String>,
  onTestProviderKey: (
    protocol: LlmProviderType,
    baseUrl: String,
    apiKeyInput: String,
    existingAlias: String?,
    fallbackModel: String,
  ) -> Unit,
  onSavePreconfiguredKey: (providerId: String, apiKey: String) -> Unit,
  onRevokeApiKey: (alias: String) -> Unit,
  onSetKeyRoutingMode: (providerId: String, mode: ProviderKeyRoutingMode) -> Unit,
  onRequestSecretRevealAuth: (() -> Unit) -> Unit,
  onRevealProviderKey: (alias: String) -> Unit,
  onHideProviderKey: (alias: String) -> Unit,
  onStatusMessage: (String) -> Unit,
  modifier: Modifier = Modifier,
  providerUsageSnapshots: Map<String, ProviderUsageSnapshot> = emptyMap(),
  sharedBackendUrl: String = "",
  effectiveBackendUrl: String = "",
  backendCapabilities: BackendCapabilities = BackendCapabilities(),
  backendSyncStatus: String? = null,
  isSyncingBackend: Boolean = false,
  isTestingBackend: Boolean = false,
  backendHealthPing: BackendHealthPingResult? = null,
  onSetSharedBackendUrl: (String) -> Unit = {},
  onSyncSharedBackend: () -> Unit = {},
  onTestSharedBackendConnection: (String) -> Unit = {},
  routingPreference: RoutingPreference = RoutingPreference.BALANCED,
  chatModelSelection: ChatModelSelection = ChatModelSelection.GlobalAuto,
  isAutoPingingModels: Boolean = false,
  lastAutoPingSummary: String? = null,
  onSelectRoutingPreference: (RoutingPreference) -> Unit = {},
  onSelectChatModel: (ChatModelSelection) -> Unit = {},
  onPingAllReadyModels: (alwaysFreeOnly: Boolean) -> Unit = {},
  onSwitchToFastestFreeModel: () -> Unit = {},
) {
  var inputValues by remember { mutableStateOf(mapOf<String, String>()) }
  val quickSwitchEntries =
    remember(providerConfigs, routingPreference) {
      providerConfigs
        .filter { it.isReadyForSelection }
        .flatMap { provider ->
          val candidateIds =
            provider.enabledModelIds
              .ifEmpty {
                provider.fetchedModels.map { it.id }.ifEmpty { listOf(provider.defaultModel) }
              }
              .distinct()
          candidateIds.map { modelId ->
            val info = provider.fetchedModels.firstOrNull { it.id == modelId }
            val isFree = provider.isAlwaysFreeModel(modelId)
            QuickSwitchModelEntry(
              provider = provider,
              modelId = modelId,
              info = info,
              isAlwaysFree = isFree,
            )
          }
        }
        .filter { entry ->
          routingPreference != RoutingPreference.ALWAYS_FREE || entry.isAlwaysFree
        }
        .sortedWith(
          compareBy<QuickSwitchModelEntry> { entry ->
            when (entry.info?.testStatus) {
              ModelTestStatus.PASSED -> 0
              ModelTestStatus.TESTING -> 1
              ModelTestStatus.UNTESTED, null -> 2
              ModelTestStatus.FAILED -> 3
            }
          }
            .thenByDescending { it.isAlwaysFree }
            .thenBy { it.info?.lastLatencyMs ?: Long.MAX_VALUE }
            .thenBy { it.provider.displayName }
            .thenBy { it.modelId }
        )
    }
  val verifiedReadyCount =
    remember(quickSwitchEntries) {
      quickSwitchEntries.count { it.info?.testStatus == ModelTestStatus.PASSED }
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("llm_providers_usage_pane"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ShellTheme.colors.border),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Outlined.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
              )
              Text(
                text = "Live Token Quotas & Usage Hub",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Surface(
              shape = MaterialTheme.shapes.small,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              Text(
                text = "Per-Device Isolated",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
          Text(
            text = "Keyless providers run directly from your device with each provider's own per-user limit. Your BYOK keys stay encrypted locally and never leave your device.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth().testTag("shared_backend_card"),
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Outlined.Cloud,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.shared_backend_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Surface(
              shape = MaterialTheme.shapes.small,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              Text(
                text = if (backendCapabilities.oauthEnabled) "OAuth Ready" else "Token + Catalog",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }

          Text(
            text = "Syncs live keyless provider catalogs and anonymous model health scores without storing AI keys or prompts.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.fillMaxWidth().testTag("shared_backend_info_surface"),
          ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = effectiveBackendUrl.ifBlank { "Configured in GitHub repository (SHELLPILOT_BACKEND_URL)" },
                  style = ShellCodeTextStyles.codeSnippet,
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                if (backendCapabilities.backendVersion != null) {
                  Spacer(modifier = Modifier.size(8.dp))
                  Text(
                    text = "v${backendCapabilities.backendVersion}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
              if (backendCapabilities.features.isNotEmpty()) {
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                  modifier = Modifier.padding(top = 2.dp),
                ) {
                  backendCapabilities.features.forEach { feature ->
                    Surface(
                      shape = MaterialTheme.shapes.extraSmall,
                      color = MaterialTheme.colorScheme.surface,
                      border = BorderStroke(1.dp, ShellTheme.colors.border),
                    ) {
                      Text(
                        text = feature,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                      )
                    }
                  }
                }
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            OutlinedButton(
              onClick = { onTestSharedBackendConnection(effectiveBackendUrl) },
              enabled = !isTestingBackend && !isSyncingBackend,
              shape = MaterialTheme.shapes.small,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("shared_backend_test_button"),
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              if (isTestingBackend) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.size(6.dp))
                Text("Pinging…")
              } else {
                Icon(
                  imageVector = Icons.Outlined.Hub,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                  text = stringResource(R.string.action_test_connection),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
            Button(
              onClick = onSyncSharedBackend,
              enabled = !isSyncingBackend,
              shape = MaterialTheme.shapes.small,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("shared_backend_sync_button"),
            ) {
              if (isSyncingBackend) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.size(6.dp))
                Text("Syncing…")
              } else {
                Icon(imageVector = Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.shared_backend_sync))
              }
            }
          }

          if (backendHealthPing != null) {
            val pingBorderColor =
              if (backendHealthPing.ok) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
              } else {
                MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
              }
            val pingBgColor =
              if (backendHealthPing.ok) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
              } else {
                MaterialTheme.colorScheme.error.copy(alpha = 0.08f)
              }
            val pingContentColor =
              if (backendHealthPing.ok) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.error
              }
            Surface(
              modifier = Modifier.fillMaxWidth().testTag("shared_backend_ping_status"),
              shape = MaterialTheme.shapes.small,
              color = pingBgColor,
              border = BorderStroke(1.dp, pingBorderColor),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  modifier = Modifier.weight(1f),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector =
                      if (backendHealthPing.ok) Icons.Outlined.CheckCircle
                      else Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = pingContentColor,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = backendHealthPing.statusLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = pingContentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
                if (backendHealthPing.latencyMs > 0L) {
                  Spacer(modifier = Modifier.size(8.dp))
                  Text(
                    text =
                      buildString {
                        append("${backendHealthPing.latencyMs} ms")
                        if (backendHealthPing.ok && backendHealthPing.trackedModels > 0) {
                          append(" · ${backendHealthPing.trackedModels} models")
                        }
                      },
                    style = ShellCodeTextStyles.codeSnippet,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }

          if (!backendSyncStatus.isNullOrBlank()) {
            Text(
              text = backendSyncStatus,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.testTag("shared_backend_status_text"),
            )
          }
        }
      }
    }

    item(key = "free_llm_manager_card") {
      Card(
        modifier = Modifier.fillMaxWidth().testTag("free_llm_manager_card"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ShellTheme.colors.border),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
              )
              Text(
                text = stringResource(R.string.free_llm_manager_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            Surface(
              shape = MaterialTheme.shapes.small,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              Text(
                text = if (isAutoPingingModels) "Pinging…" else "$verifiedReadyCount verified",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }

          Text(
            text = "Pre-pings ready free and BYOK models on-device in parallel so slow or broken endpoints are skipped before routing.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val modeOptions =
              listOf(
                Triple(RoutingPreference.ALWAYS_FREE, "Always Free", "free_manager_mode_always_free"),
                Triple(RoutingPreference.BALANCED, "Balanced", "free_manager_mode_balanced"),
                Triple(RoutingPreference.FAST, "Fast", "free_manager_mode_fast"),
              )
            modeOptions.forEach { (pref, label, tag) ->
              val selected = routingPreference == pref
              FilterChip(
                selected = selected,
                onClick = { onSelectRoutingPreference(pref) },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                  ),
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { onPingAllReadyModels(routingPreference == RoutingPreference.ALWAYS_FREE) },
              enabled = !isAutoPingingModels,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ping_all_ready_models_button"),
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              if (isAutoPingingModels) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.size(6.dp))
                Text("Pinging…")
              } else {
                Icon(imageVector = Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text(stringResource(R.string.action_ping_ready_models))
              }
            }

            Button(
              onClick = onSwitchToFastestFreeModel,
              enabled = !isAutoPingingModels,
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("switch_fastest_free_button"),
            ) {
              Icon(imageVector = Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.size(6.dp))
              Text(stringResource(R.string.action_fastest_free))
            }
          }

          if (!lastAutoPingSummary.isNullOrBlank()) {
            Surface(
              modifier = Modifier.fillMaxWidth().testTag("auto_ping_summary_banner"),
              shape = MaterialTheme.shapes.small,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Hub,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = lastAutoPingSummary,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            val isAutoSelected = chatModelSelection is ChatModelSelection.GlobalAuto
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Auto Multi-Provider Routing",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (routingPreference == RoutingPreference.ALWAYS_FREE) {
                    "Restricted to always-free & keyless models"
                  } else {
                    "Routes across verified free & BYOK models"
                  },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            TextButton(
              onClick = { onSelectChatModel(ChatModelSelection.GlobalAuto) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("free_manager_select_global_auto"),
            ) {
              Text(
                text = if (isAutoSelected) "Active" else "Use Auto",
                color = if (isAutoSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          quickSwitchEntries.take(8).forEach { entry ->
            val isSelected =
              chatModelSelection is ChatModelSelection.SpecificModel &&
                chatModelSelection.providerId == entry.provider.providerId &&
                chatModelSelection.modelId == entry.modelId
            val statusColor =
              when (entry.info?.testStatus) {
                ModelTestStatus.PASSED -> ShellTheme.colors.diffAddedText
                ModelTestStatus.FAILED -> MaterialTheme.colorScheme.error
                ModelTestStatus.TESTING -> MaterialTheme.colorScheme.primary
                ModelTestStatus.UNTESTED, null -> MaterialTheme.colorScheme.onSurfaceVariant
              }
            Surface(
              shape = MaterialTheme.shapes.small,
              color = if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else ShellTheme.colors.surfaceSubtle,
              border =
                BorderStroke(
                  1.dp,
                  if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else ShellTheme.colors.border,
                ),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  modifier = Modifier.weight(1f),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Box(
                    modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor),
                  )
                  Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                      text = entry.provider.displayName,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      text = entry.modelId,
                      style = ShellCodeTextStyles.codeSnippet,
                      color = MaterialTheme.colorScheme.onSurface,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                      horizontalArrangement = Arrangement.spacedBy(6.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      if (entry.isAlwaysFree) {
                        Surface(
                          shape = MaterialTheme.shapes.extraSmall,
                          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        ) {
                          Text(
                            text = stringResource(R.string.label_always_free),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                          )
                        }
                      }
                      val latencyMs = entry.info?.lastLatencyMs
                      if (latencyMs != null) {
                        Text(
                          text = "${latencyMs}ms",
                          style = ShellCodeTextStyles.codeSnippet,
                          color = statusColor,
                        )
                      }
                    }
                  }
                }

                TextButton(
                  onClick = {
                    onSelectChatModel(
                      ChatModelSelection.SpecificModel(
                        providerId = entry.provider.providerId,
                        providerName = entry.provider.displayName,
                        modelId = entry.modelId,
                      )
                    )
                  },
                  modifier =
                    Modifier.heightIn(min = 48.dp)
                      .testTag("quick_switch_model_${entry.provider.providerId}_${entry.modelId}"),
                ) {
                  Text(
                    text = if (isSelected) "Active" else "Use",
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }
        }
      }
    }

    items(
      providerConfigs.filter { it.protocol != LlmProviderType.CLI_BACKED },
      key = { it.providerId },
    ) { provider ->
      val currentInput = inputValues[provider.providerId] ?: ""
      val isConfigured = !provider.requiresApiKey || provider.isKeyConfigured || provider.apiKeys.isNotEmpty()
      val primaryAlias = provider.keystoreAlias
      val isRevealed = revealedKeySecretsByAlias.containsKey(primaryAlias)
      val revealedSecret = revealedKeySecretsByAlias[primaryAlias]
      val usage = providerUsageSnapshots[provider.providerId]

      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, if (isConfigured) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else ShellTheme.colors.border),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
              ProviderBrandAvatar(providerId = provider.providerId, displayName = provider.displayName, size = 32.dp)
              Column {
                Text(
                  text = provider.displayName,
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = if (provider.requiresApiKey) "Requires API Key" else "Keyless / Local",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (provider.requiresApiKey) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.tertiary,
                )
              }
            }

            Surface(
              shape = MaterialTheme.shapes.small,
              color = if (isConfigured) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else ShellTheme.colors.surfaceSubtle,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = if (isConfigured) Icons.Outlined.CheckCircle else Icons.Outlined.Warning,
                  contentDescription = null,
                  tint = if (isConfigured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = if (isConfigured) "Connected" else "Not Configured",
                  style = MaterialTheme.typography.labelSmall,
                  color = if (isConfigured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // Real per-device session usage & provider-limit telemetry
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text =
                if (provider.requiresApiKey) "Device Usage Status"
                else "Free · Provider-End Limit (Direct On-Device)",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val totalTokens = (usage?.estimatedInputTokens ?: 0) + (usage?.estimatedOutputTokens ?: 0)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text =
                  "Requests: ${usage?.requestsSucceeded ?: 0} ok · ${usage?.requestsRateLimited ?: 0} 429",
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Tokens: ${formatCompactTokens(totalTokens)} used",
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }

          if (provider.requiresApiKey) {
            OutlinedTextField(
              value = if (isRevealed) (revealedSecret ?: currentInput) else currentInput,
              onValueChange = { newVal ->
                inputValues = inputValues + (provider.providerId to newVal)
              },
              label = { Text("API Key (${provider.displayName})") },
              placeholder = { Text(provider.maskedKeyPreview ?: "Enter API key...") },
              singleLine = true,
              visualTransformation = if (isRevealed) VisualTransformation.None else PasswordVisualTransformation(),
              modifier = Modifier.fillMaxWidth().testTag("api_key_input_${provider.providerId}"),
              colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
              trailingIcon = {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                  if (isConfigured) {
                    IconButton(
                      onClick = {
                        if (isRevealed) {
                          onHideProviderKey(primaryAlias)
                        } else {
                          onRequestSecretRevealAuth { onRevealProviderKey(primaryAlias) }
                        }
                      }
                    ) {
                      Icon(
                        imageVector = if (isRevealed) Icons.Outlined.Lock else Icons.Outlined.Key,
                        contentDescription = "Reveal Key",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = {
                  val keyToSave = currentInput.ifBlank { revealedSecret.orEmpty() }
                  if (keyToSave.isNotBlank()) {
                    onSavePreconfiguredKey(provider.providerId, keyToSave)
                    inputValues = inputValues - provider.providerId
                    onStatusMessage("Saved ${provider.displayName} API key securely.")
                  } else {
                    onStatusMessage("Enter an API key to save.")
                  }
                },
                modifier = Modifier.weight(1f).testTag("save_key_btn_${provider.providerId}"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
              ) {
                Icon(imageVector = Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Store Securely")
              }

              OutlinedButton(
                onClick = {
                  val testKey = currentInput.ifBlank { revealedSecret ?: provider.maskedKeyPreview.orEmpty() }
                  onTestProviderKey(
                    provider.protocol,
                    provider.baseUrl,
                    testKey,
                    primaryAlias,
                    provider.defaultModel,
                  )
                },
                modifier = Modifier.weight(1f).testTag("test_key_btn_${provider.providerId}"),
                border = BorderStroke(1.dp, ShellTheme.colors.border),
              ) {
                Icon(imageVector = Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Test Connection")
              }
            }
          }

          // Routing Mode / Fallback configuration
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Automatic Fallback Rotation",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Switch automatically on 429 rate limit or timeout errors",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = provider.keyRoutingMode == ProviderKeyRoutingMode.FAILOVER,
              onCheckedChange = { checked ->
                val newMode = if (checked) ProviderKeyRoutingMode.FAILOVER else ProviderKeyRoutingMode.ROUND_ROBIN
                onSetKeyRoutingMode(provider.providerId, newMode)
              },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("fallback_switch_${provider.providerId}"),
            )
          }
        }
      }
    }
  }
}

private fun formatCompactTokens(tokens: Int): String =
  when {
    tokens >= 1_000_000 -> String.format(Locale.US, "%.1fM", tokens / 1_000_000.0)
    tokens >= 1_000 -> String.format(Locale.US, "%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
  }
