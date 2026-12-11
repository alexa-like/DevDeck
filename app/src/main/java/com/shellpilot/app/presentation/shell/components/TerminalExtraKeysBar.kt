package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun TerminalExtraKeysBar(
  isPtyActive: Boolean,
  canBrowseHistory: Boolean,
  isCtrlSticky: Boolean,
  onToggleCtrlSticky: () -> Unit,
  onSendRawKey: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 8.dp, vertical = 5.dp)
        .testTag("terminal_extra_keys_row"),
    horizontalArrangement = Arrangement.spacedBy(6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    ExtraKeyChip("ESC", "terminal_key_esc", enabled = true) { onSendRawKey("\u001B") }
    ExtraKeyChip("TAB", "terminal_key_tab", enabled = true) { onSendRawKey("\t") }
    ExtraKeyChip(
      label = "CTRL",
      testTag = "terminal_key_ctrl",
      enabled = true,
      active = isCtrlSticky,
      onClick = onToggleCtrlSticky,
    )
    ExtraKeyChip("^C", "terminal_key_ctrl_c", enabled = true) { onSendRawKey("\u0003") }
    ExtraKeyChip("^D", "terminal_key_eof", enabled = true) { onSendRawKey("\u0004") }
    ExtraKeyChip("RET", "terminal_key_enter", enabled = true) { onSendRawKey("\r") }
    ExtraKeyChip("↑", "terminal_key_up", enabled = true) { onSendRawKey("\u001B[A") }
    ExtraKeyChip("↓", "terminal_key_down", enabled = true) { onSendRawKey("\u001B[B") }
    ExtraKeyChip("←", "terminal_key_left", enabled = true) { onSendRawKey("\u001B[D") }
    ExtraKeyChip("→", "terminal_key_right", enabled = true) { onSendRawKey("\u001B[C") }
    ExtraKeyChip("HOME", "terminal_key_home", enabled = true) { onSendRawKey("\u001B[H") }
    ExtraKeyChip("END", "terminal_key_end", enabled = true) { onSendRawKey("\u001B[F") }
    ExtraKeyChip("-", "terminal_key_dash", enabled = true) { onSendRawKey("-") }
    ExtraKeyChip("/", "terminal_key_slash", enabled = true) { onSendRawKey("/") }
    ExtraKeyChip("|", "terminal_key_pipe", enabled = true) { onSendRawKey("|") }
    ExtraKeyChip("~", "terminal_key_tilde", enabled = true) { onSendRawKey("~") }
  }
}

@Composable
private fun ExtraKeyChip(
  label: String,
  testTag: String,
  enabled: Boolean,
  active: Boolean = false,
  onClick: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    color =
      when {
        active -> MaterialTheme.colorScheme.primary
        enabled -> MaterialTheme.colorScheme.surface
        else -> ShellTheme.colors.surfaceSubtle
      },
    border =
      BorderStroke(
        1.dp,
        when {
          active -> MaterialTheme.colorScheme.primary
          enabled -> ShellTheme.colors.border
          else -> ShellTheme.colors.border.copy(alpha = 0.5f)
        },
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.defaultMinSize(minWidth = 40.dp, minHeight = 36.dp)
        .testTag(testTag)
        .clickable(enabled = enabled, onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      Text(
        text = label,
        style =
          ShellCodeTextStyles.toolBadge.copy(
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
          ),
        color =
          when {
            active -> MaterialTheme.colorScheme.onPrimary
            enabled -> MaterialTheme.colorScheme.onSurface
            else -> ShellTheme.colors.secondaryText
          },
      )
    }
  }
}
