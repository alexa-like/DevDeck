package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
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
        .height(38.dp)
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 8.dp, vertical = 3.dp)
        .testTag("terminal_extra_keys_row"),
    horizontalArrangement = Arrangement.spacedBy(5.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    ExtraKeyChip("ESC", "terminal_key_esc", isPtyActive) { onSendRawKey("\u001B") }
    ExtraKeyChip("TAB", "terminal_key_tab", isPtyActive) { onSendRawKey("\t") }
    ExtraKeyChip("CTRL", "terminal_key_ctrl", isPtyActive, isCtrlSticky, onToggleCtrlSticky)
    ExtraKeyChip("^D", "terminal_key_eof", isPtyActive) { onSendRawKey("\u0004") }
    ExtraKeyChip("↑", "terminal_key_up", isPtyActive || canBrowseHistory) {
      onSendRawKey("\u001B[A")
    }
    ExtraKeyChip("↓", "terminal_key_down", isPtyActive || canBrowseHistory) {
      onSendRawKey("\u001B[B")
    }
    ExtraKeyChip("-", "terminal_key_dash", isPtyActive) { onSendRawKey("-") }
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
        enabled -> ShellTheme.colors.surfaceSubtle
        else -> MaterialTheme.colorScheme.surface
      },
    border =
      BorderStroke(
        1.dp,
        if (enabled) ShellTheme.colors.border else ShellTheme.colors.border.copy(alpha = 0.5f),
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.defaultMinSize(minWidth = 36.dp, minHeight = 30.dp)
        .testTag(testTag)
        .clickable(enabled = enabled, onClick = onClick),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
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
