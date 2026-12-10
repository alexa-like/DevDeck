package com.shellpilot.app.presentation.shell.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisPermissionTier
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale

private data class JarvisModelOption(
  val selection: ChatModelSelection,
  val title: String,
  val subtitle: String,
)

@Composable
fun JarvisSettingsPane(
  config: JarvisConfig,
  onUpdateConfig: (JarvisConfig) -> Unit,
  modifier: Modifier = Modifier,
  providerConfigs: List<SavedProviderConfig> = emptyList(),
  isBackgroundServiceActive: Boolean = false,
  onPermissionDenied: (String) -> Unit = {},
) {
  val context = LocalContext.current
  var modelMenuExpanded by remember { mutableStateOf(false) }

  val backgroundPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
      val audioGranted =
        results[Manifest.permission.RECORD_AUDIO] == true ||
          ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
      if (audioGranted) {
        onUpdateConfig(
          config.copy(
            isEnabled = true,
            wakeWordEnabled = true,
            backgroundListeningEnabled = true,
          )
        )
      } else {
        onPermissionDenied("Microphone permission is required for background Hey Jarvis listening.")
      }
    }

  val modelOptions =
    remember(providerConfigs) {
      buildList {
        add(
          JarvisModelOption(
            selection = ChatModelSelection.GlobalAuto,
            title = "Auto (All Providers)",
            subtitle = "Routes automatically across healthy BYOK and free keyless providers by trust & latency",
          )
        )
        providerConfigs
          .filter { it.isReadyForSelection }
          .forEach { provider ->
            val badge =
              when {
                provider.protocol == LlmProviderType.CLI_BACKED -> "CLI"
                provider.requiresApiKey -> "BYOK"
                else -> "Keyless Free"
              }
            val effectiveModels =
              provider.enabledModelIds.ifEmpty {
                provider.fetchedModels.map { it.id }.ifEmpty { listOf(provider.defaultModel) }
              }
            if (provider.supportsProviderAuto || effectiveModels.size > 1) {
              add(
                JarvisModelOption(
                  selection =
                    ChatModelSelection.ProviderAuto(
                      providerId = provider.providerId,
                      providerSlug = provider.slug,
                      providerName = provider.displayName,
                    ),
                  title = "${provider.displayName} (Auto)",
                  subtitle = "$badge · Auto-select best ${provider.displayName} model",
                )
              )
            }
            effectiveModels.forEach { modelId ->
              add(
                JarvisModelOption(
                  selection =
                    ChatModelSelection.SpecificModel(
                      providerId = provider.providerId,
                      providerName = provider.displayName,
                      modelId = modelId,
                    ),
                  title = modelId,
                  subtitle = "${provider.displayName} · $badge",
                )
              )
            }
          }
      }
    }

  val activeSelection = remember(config.modelSelectionSerialized, providerConfigs) {
    config.resolveModelSelection(providerConfigs)
  }
  val activeSelectionTitle =
    when (activeSelection) {
      ChatModelSelection.GlobalAuto -> "Auto (All Providers)"
      is ChatModelSelection.ProviderAuto -> "${activeSelection.providerName} (Auto)"
      is ChatModelSelection.SpecificModel -> "${activeSelection.displayLabel()} · ${activeSelection.providerName}"
    }

  LazyColumn(
    modifier = modifier.fillMaxSize().testTag("jarvis_settings_pane"),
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
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.AutoAwesome,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = "JARVIS Assistant System",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
          Text(
            text = "Configure JARVIS AI provider routing, always-on background wake listening, voice speed, and permission tiers.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          HorizontalDivider(color = ShellTheme.colors.border)

          // JARVIS AI Provider / Model selector
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = "JARVIS AI Provider & Model", style = MaterialTheme.typography.bodyMedium)
            Text(
              text = "Defaults to Auto across all configured & free providers; override independently from main chat.",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = { modelMenuExpanded = true },
                modifier = Modifier.fillMaxWidth().testTag("jarvis_model_selector_button"),
                border = BorderStroke(1.dp, ShellTheme.colors.border),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = activeSelectionTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = "Choose JARVIS AI provider or model",
                    tint = MaterialTheme.colorScheme.primary,
                  )
                }
              }
              DropdownMenu(
                expanded = modelMenuExpanded,
                onDismissRequest = { modelMenuExpanded = false },
              ) {
                modelOptions.forEach { option ->
                  val serialized = option.selection.serialize()
                  DropdownMenuItem(
                    text = {
                      Column {
                        Text(text = option.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                          text = option.subtitle,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    },
                    onClick = {
                      modelMenuExpanded = false
                      onUpdateConfig(config.copy(modelSelectionSerialized = serialized))
                    },
                    modifier = Modifier.testTag("jarvis_model_option_$serialized"),
                  )
                }
              }
            }
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // Enable JARVIS
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Enable JARVIS Assistant", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Show floating activity HUD and conversational overlay",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = config.isEnabled,
              onCheckedChange = { enabled ->
                onUpdateConfig(
                  config.copy(
                    isEnabled = enabled,
                    backgroundListeningEnabled = if (enabled) config.backgroundListeningEnabled else false,
                  )
                )
              },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("jarvis_enable_switch"),
            )
          }

          // Wake word
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Wake Word Detection", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Extract commands prefixed with your wake phrase during voice capture",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = config.wakeWordEnabled,
              onCheckedChange = { enabled ->
                onUpdateConfig(
                  config.copy(
                    wakeWordEnabled = enabled,
                    backgroundListeningEnabled = if (enabled) config.backgroundListeningEnabled else false,
                  )
                )
              },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("jarvis_wake_word_switch"),
            )
          }

          if (config.wakeWordEnabled) {
            OutlinedTextField(
              value = config.wakeWordPhrase,
              onValueChange = { phrase -> onUpdateConfig(config.copy(wakeWordPhrase = phrase)) },
              label = { Text("Wake Phrase") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("jarvis_wake_phrase_input"),
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = MaterialTheme.colorScheme.primary,
                  unfocusedBorderColor = ShellTheme.colors.border,
                ),
            )
          }

          // Background Always-On Listening
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(text = "Background Always-On Listening", style = MaterialTheme.typography.bodyMedium)
                if (isBackgroundServiceActive || config.backgroundListeningEnabled) {
                  Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                  ) {
                    Text(
                      text = if (isBackgroundServiceActive) "LIVE" else "ARMED",
                      style = ShellCodeTextStyles.toolBadge,
                      color = MaterialTheme.colorScheme.onPrimaryContainer,
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                  }
                }
              }
              Text(
                text = "Keep listening for \"${config.wakeWordPhrase.ifBlank { "hey jarvis" }}\" when minimized or closed (microphone notification)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = config.backgroundListeningEnabled,
              onCheckedChange = { enableBg ->
                if (!enableBg) {
                  onUpdateConfig(config.copy(backgroundListeningEnabled = false))
                } else {
                  val audioGranted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                      PackageManager.PERMISSION_GRANTED
                  val needsNotificationPerm =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                      ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                      ) != PackageManager.PERMISSION_GRANTED
                  if (audioGranted && !needsNotificationPerm) {
                    onUpdateConfig(
                      config.copy(
                        isEnabled = true,
                        wakeWordEnabled = true,
                        backgroundListeningEnabled = true,
                      )
                    )
                  } else {
                    val requested =
                      buildList {
                        if (!audioGranted) add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && needsNotificationPerm) {
                          add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                      }.toTypedArray()
                    backgroundPermissionLauncher.launch(requested)
                  }
                }
              },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("jarvis_background_listening_switch"),
            )
          }

          // Voice output toggle
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Spoken Responses (TTS)", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "Speak JARVIS replies aloud automatically",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = config.voiceOutputEnabled,
              onCheckedChange = { onUpdateConfig(config.copy(voiceOutputEnabled = it)) },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("jarvis_voice_output_switch"),
            )
          }

          // Speech synthesis rate
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(text = "Voice Synthesis Speed", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = String.format(Locale.US, "%.2fx", config.speechRate),
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            Slider(
              value = config.speechRate,
              onValueChange = { rate ->
                val snapped = (kotlin.math.round(rate * 20f) / 20f).coerceIn(0.6f, 1.8f)
                onUpdateConfig(config.copy(speechRate = snapped))
              },
              valueRange = 0.6f..1.8f,
              colors =
                SliderDefaults.colors(
                  thumbColor = MaterialTheme.colorScheme.primary,
                  activeTrackColor = MaterialTheme.colorScheme.primary,
                ),
              modifier = Modifier.fillMaxWidth().testTag("jarvis_speech_rate_slider"),
            )
          }
        }
      }
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ShellTheme.colors.border),
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            text = "Permission Tiers & Auto-Execution",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )

          // Basic tier (always pre-approved)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = JarvisPermissionTier.BASIC.label, style = MaterialTheme.typography.bodyMedium)
              Text(
                text = JarvisPermissionTier.BASIC.description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Text(
                text = "ALWAYS AUTO",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // Mid tier
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Auto-Execute ${JarvisPermissionTier.MID.label} Tier", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = JarvisPermissionTier.MID.description,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = config.autoExecuteMid,
              onCheckedChange = { onUpdateConfig(config.copy(autoExecuteMid = it)) },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("jarvis_auto_mid_switch"),
            )
          }

          HorizontalDivider(color = ShellTheme.colors.border)

          // Critical tier
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(text = "Auto-Execute ${JarvisPermissionTier.CRITICAL.label} Tier", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = JarvisPermissionTier.CRITICAL.description,
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.dangerAccent,
              )
            }
            Switch(
              checked = config.autoExecuteCritical,
              onCheckedChange = { onUpdateConfig(config.copy(autoExecuteCritical = it)) },
              colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
              modifier = Modifier.testTag("jarvis_auto_critical_switch"),
            )
          }
        }
      }
    }
  }
}
