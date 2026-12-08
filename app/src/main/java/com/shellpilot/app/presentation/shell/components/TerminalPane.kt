package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.TerminalStreamKind
import com.shellpilot.app.ui.terminal.AnsiParser
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun TerminalPane(
  project: ProjectContext,
  commandHistory: List<String>,
  isCommandRunning: Boolean,
  lines: List<TerminalLine>,
  onRunCommand: (String) -> Unit,
  onSendInterrupt: () -> Unit,
  onClearTerminal: () -> Unit,
  isPtyActive: Boolean = false,
  onSendRawInput: (String) -> Unit = {},
  onTogglePtySession: () -> Unit = {},
  prootEnvironment: ProotEnvironmentSnapshot = ProotEnvironmentSnapshot(),
  modifier: Modifier = Modifier,
) {
  var commandText by remember { mutableStateOf("") }
  var historyIndex by remember(commandHistory.size) { mutableIntStateOf(-1) }
  var isCtrlSticky by remember { mutableStateOf(false) }
  val listState = rememberLazyListState()
  val isDark = ShellTheme.isDark
  val clipboardManager = LocalClipboardManager.current

  LaunchedEffect(lines.size) {
    if (lines.isNotEmpty()) {
      listState.animateScrollToItem(lines.lastIndex)
    }
  }

  Column(modifier = modifier.fillMaxSize()) {
    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      SelectionContainer(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
          state = listState,
          modifier =
            Modifier.fillMaxSize()
              .horizontalScroll(rememberScrollState())
              .testTag("terminal_output_list"),
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
          items(lines, key = { it.id }, contentType = { "terminal_line" }) { line ->
            val defaultColor =
              when (line.kind) {
                TerminalStreamKind.SYSTEM -> ShellTheme.colors.secondaryText
                TerminalStreamKind.COMMAND -> MaterialTheme.colorScheme.primary
                TerminalStreamKind.STDOUT -> MaterialTheme.colorScheme.onSurface
                TerminalStreamKind.STDERR -> ShellTheme.colors.dangerAccent
              }
            val parsed =
              remember(line.id, line.text, isDark) {
                AnsiParser.parse(line.text, isDarkTheme = isDark, defaultColor = defaultColor)
              }
            Text(
              text = parsed,
              style = ShellCodeTextStyles.terminalLine,
              modifier = Modifier.testTag("terminal_output_${line.kind.name.lowercase()}"),
            )
          }
        }
      }
    }

    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
      horizontalArrangement = Arrangement.End,
    ) {
      IconButton(
        onClick = {
          val plainBuffer =
            lines.joinToString("\n") { line ->
              line.text.replace(Regex("\u001B\\[[0-9;?]*[A-Za-z]"), "")
            }
          clipboardManager.setText(AnnotatedString(plainBuffer))
        },
        enabled = lines.isNotEmpty(),
        modifier = Modifier.minimumInteractiveComponentSize().testTag("terminal_copy_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.ContentCopy,
          contentDescription = "Copy terminal output",
          tint =
            if (lines.isNotEmpty()) MaterialTheme.colorScheme.onSurface
            else ShellTheme.colors.secondaryText,
        )
      }
      IconButton(
        onClick = onClearTerminal,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("terminal_clear_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.DeleteSweep,
          contentDescription = "Clear terminal buffer",
          tint = MaterialTheme.colorScheme.onSurface,
        )
      }
    }

    TerminalExtraKeysBar(
      isPtyActive = isPtyActive,
      isProotReady = prootEnvironment.isRootfsReady && prootEnvironment.hasProotBinary,
      isCommandRunning = isCommandRunning,
      isCtrlSticky = isCtrlSticky,
      onTogglePtySession = onTogglePtySession,
      onToggleCtrlSticky = { isCtrlSticky = !isCtrlSticky },
      onRunQuickCommand = onRunCommand,
      onSendRawKey = { raw ->
        if (isCtrlSticky && raw.length == 1) {
          val ch = raw[0].lowercaseChar()
          if (ch in 'a'..'z') {
            onSendRawInput(((ch.code - 'a'.code) + 1).toChar().toString())
          } else {
            onSendRawInput(raw)
          }
          isCtrlSticky = false
        } else {
          onSendRawInput(raw)
        }
      },
      onSendInterrupt = onSendInterrupt,
    )

    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      val submitInput = {
        val currentText = commandText
        if (isPtyActive && isCtrlSticky && currentText.isNotEmpty()) {
          val firstChar = currentText.trim().firstOrNull()?.lowercaseChar()
          if (firstChar != null && firstChar in 'a'..'z') {
            onSendRawInput(((firstChar.code - 'a'.code) + 1).toChar().toString())
          } else {
            onSendRawInput(currentText)
          }
          isCtrlSticky = false
          commandText = ""
          historyIndex = -1
        } else if (currentText.isNotBlank()) {
          onRunCommand(currentText)
          commandText = ""
          historyIndex = -1
        } else if (isPtyActive) {
          onSendRawInput("\n")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        IconButton(
          onClick = {
            if (isPtyActive) {
              onSendRawInput("\u001B[A")
            } else if (commandHistory.isNotEmpty()) {
              val nextIdx =
                if (historyIndex == -1) commandHistory.lastIndex
                else (historyIndex - 1).coerceAtLeast(0)
              historyIndex = nextIdx
              commandText = commandHistory[nextIdx]
            }
          },
          enabled = isPtyActive || commandHistory.isNotEmpty(),
          modifier = Modifier.minimumInteractiveComponentSize().testTag("terminal_history_up"),
        ) {
          Icon(
            imageVector = Icons.Outlined.ArrowUpward,
            contentDescription = "Previous command",
            tint =
              if (isPtyActive || commandHistory.isNotEmpty()) MaterialTheme.colorScheme.onSurface
              else ShellTheme.colors.secondaryText,
          )
        }

        IconButton(
          onClick = {
            if (isPtyActive) {
              onSendRawInput("\u001B[B")
            } else if (commandHistory.isNotEmpty() && historyIndex >= 0) {
              val nextIdx = historyIndex + 1
              if (nextIdx >= commandHistory.size) {
                historyIndex = -1
                commandText = ""
              } else {
                historyIndex = nextIdx
                commandText = commandHistory[nextIdx]
              }
            }
          },
          enabled = isPtyActive || historyIndex >= 0,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("terminal_history_down"),
        ) {
          Icon(
            imageVector = Icons.Outlined.ArrowDownward,
            contentDescription = "Next command",
            tint =
              if (isPtyActive || historyIndex >= 0) MaterialTheme.colorScheme.onSurface
              else ShellTheme.colors.secondaryText,
          )
        }

        OutlinedTextField(
          value = commandText,
          onValueChange = { updated ->
            if (isPtyActive && isCtrlSticky && updated.length > commandText.length) {
              val typed = updated.last().lowercaseChar()
              if (typed in 'a'..'z') {
                onSendRawInput(((typed.code - 'a'.code) + 1).toChar().toString())
                isCtrlSticky = false
                return@OutlinedTextField
              }
            }
            commandText = updated
          },
          placeholder = {
            Text(
              text =
                if (isPtyActive) "${project.name} (PTY stdin / Enter)$ "
                else "${project.name}$ ",
              style = ShellCodeTextStyles.terminalLine,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          },
          singleLine = true,
          textStyle = ShellCodeTextStyles.terminalLine,
          shape = MaterialTheme.shapes.small,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
              focusedContainerColor = ShellTheme.colors.surfaceSubtle,
              unfocusedContainerColor = ShellTheme.colors.surfaceSubtle,
              focusedTextColor = MaterialTheme.colorScheme.onSurface,
              unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            ),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
          keyboardActions = KeyboardActions(onSend = { submitInput() }),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("terminal_command_input"),
        )

        IconButton(
          onClick = submitInput,
          enabled = commandText.isNotBlank() || isPtyActive,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("terminal_run_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.Send,
            contentDescription = "Execute command in sandbox",
            tint =
              if (commandText.isNotBlank() || isPtyActive) MaterialTheme.colorScheme.onSurface
              else ShellTheme.colors.secondaryText,
          )
        }
      }
    }
  }
}
