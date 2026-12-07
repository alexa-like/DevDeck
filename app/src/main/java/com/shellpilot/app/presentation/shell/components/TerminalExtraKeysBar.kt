package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
  isProotReady: Boolean,
  isCliProvisioned: Boolean,
  isCommandRunning: Boolean,
  isCtrlSticky: Boolean,
  onTogglePtySession: () -> Unit,
  onToggleCtrlSticky: () -> Unit,
  onRunQuickCommand: (String) -> Unit,
  onSendRawKey: (String) -> Unit,
  onSendInterrupt: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxWidth()) {
    // Row 1: PTY shell toggle, interactive CLI quick launch, quick commands, and ^C SIGINT
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (isProotReady || isPtyActive) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color =
            if (isPtyActive) ShellTheme.colors.diffAddedBg
            else MaterialTheme.colorScheme.surface,
          border =
            BorderStroke(
              1.dp,
              if (isPtyActive) ShellTheme.colors.diffAddedText else ShellTheme.colors.border,
            ),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
              .testTag("terminal_pty_toggle_button")
              .clickable(onClick = onTogglePtySession),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = if (isPtyActive) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
              contentDescription = if (isPtyActive) "Stop interactive PTY shell" else "Start interactive PTY shell",
              tint =
                if (isPtyActive) ShellTheme.colors.diffAddedText
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = if (isPtyActive) "SHELL · PTY" else "START PTY",
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (isPtyActive) ShellTheme.colors.diffAddedText
                else MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }

      val quickCommands =
        buildList {
          add("ls")
          add("git status")
          add("npm test")
          add("pwd")
          if (isCliProvisioned) {
            add("claude")
            add("codex")
          }
        }

      quickCommands.forEach { quickCmd ->
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.defaultMinSize(minHeight = 36.dp)
              .testTag("terminal_quick_${quickCmd.replace(' ', '_')}")
              .clickable { onRunQuickCommand(quickCmd) },
        ) {
          Text(
            text = quickCmd,
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }

      if (isCommandRunning || isPtyActive) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.diffRemovedBg,
          border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier =
            Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
              .testTag("terminal_ctrl_c_button")
              .clickable(onClick = onSendInterrupt),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.Cancel,
              contentDescription = "Send Ctrl+C interrupt",
              tint = ShellTheme.colors.dangerAccent,
              modifier = Modifier.size(13.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = "^C SIGINT",
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.dangerAccent,
            )
          }
        }
      }
    }

    // Row 2: Mobile Hardware / PTY Extra Keys (visible when PTY is active or PRoot is ready)
    if (isPtyActive || isProotReady) {
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 5.dp)
            .testTag("terminal_extra_keys_row"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        ExtraKeyChip(
          label = "ESC",
          testTag = "terminal_key_esc",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\u001B") },
        )
        ExtraKeyChip(
          label = "TAB",
          testTag = "terminal_key_tab",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\t") },
        )
        ExtraKeyChip(
          label = "CTRL",
          testTag = "terminal_key_ctrl",
          active = isCtrlSticky,
          enabled = isPtyActive,
          onClick = onToggleCtrlSticky,
        )
        ExtraKeyChip(
          label = "^D",
          testTag = "terminal_key_eof",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\u0004") },
        )
        ExtraKeyChip(
          label = "↑",
          testTag = "terminal_key_up",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\u001B[A") },
        )
        ExtraKeyChip(
          label = "↓",
          testTag = "terminal_key_down",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\u001B[B") },
        )
        ExtraKeyChip(
          label = "←",
          testTag = "terminal_key_left",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\u001B[D") },
        )
        ExtraKeyChip(
          label = "→",
          testTag = "terminal_key_right",
          enabled = isPtyActive,
          onClick = { onSendRawKey("\u001B[C") },
        )
        ExtraKeyChip(
          label = "/",
          testTag = "terminal_key_slash",
          enabled = isPtyActive,
          onClick = { onSendRawKey("/") },
        )
        ExtraKeyChip(
          label = "-",
          testTag = "terminal_key_dash",
          enabled = isPtyActive,
          onClick = { onSendRawKey("-") },
        )
      }
    }
  }
}

@Composable
private fun ExtraKeyChip(
  label: String,
  testTag: String,
  active: Boolean = false,
  enabled: Boolean = true,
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
        when {
          active -> MaterialTheme.colorScheme.primary
          enabled -> ShellTheme.colors.border
          else -> ShellTheme.colors.border.copy(alpha = 0.5f)
        },
      ),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 36.dp)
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
        style = ShellCodeTextStyles.toolBadge.copy(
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
