package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisPermissionTier
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale

@Composable
fun JarvisSettingsPane(
  config: JarvisConfig,
  onUpdateConfig: (JarvisConfig) -> Unit,
  modifier: Modifier = Modifier,
) {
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
            text = "Configure voice interaction, speech synthesis rate, and autonomous permission execution tiers.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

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
              onCheckedChange = { onUpdateConfig(config.copy(isEnabled = it)) },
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
              onCheckedChange = { onUpdateConfig(config.copy(wakeWordEnabled = it)) },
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
