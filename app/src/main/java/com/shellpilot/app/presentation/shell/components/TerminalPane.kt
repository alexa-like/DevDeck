package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.TerminalStreamKind
import com.shellpilot.app.ui.terminal.AnsiParser
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

private val shellBannerPattern = Regex("\\[(proot|hint|sandbox)]")
private val terminalFailurePattern = Regex("(?i)\\b(error|failed|failure|exception|denied)\\b")
private val terminalAnsiPattern = Regex("\u001B\\[[0-9;?]*[A-Za-z]")

@Composable
fun TerminalPane(
  project: ProjectContext,
  commandHistory: List<String>,
  lines: List<TerminalLine>,
  onRunCommand: (String) -> Unit,
  onSendInterrupt: () -> Unit,
  isPtyActive: Boolean = false,
  onSendRawInput: (String) -> Unit = {},
  onTogglePtySession: () -> Unit = {},
  prootEnvironment: ProotEnvironmentSnapshot = ProotEnvironmentSnapshot(),
  modifier: Modifier = Modifier,
) {
  var commandText by remember(project.id) { mutableStateOf("") }
  var historyIndex by remember(commandHistory.size) { mutableIntStateOf(-1) }
  var isCtrlSticky by remember { mutableStateOf(false) }
  var ptyStartRequested by remember(project.id) { mutableStateOf(false) }
  val listState = rememberLazyListState()
  val focusRequester = remember { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current
  val isDark = ShellTheme.isDark
  val isProotReady = prootEnvironment.isRootfsReady && prootEnvironment.hasProotBinary
  val visibleLines =
    remember(lines) {
      lines.filterNot { line ->
        line.kind == TerminalStreamKind.SYSTEM &&
          shellBannerPattern.containsMatchIn(line.text.replace(terminalAnsiPattern, "")) &&
          !terminalFailurePattern.containsMatchIn(line.text)
      }
    }

  LaunchedEffect(isPtyActive) {
    if (isPtyActive) {
      ptyStartRequested = false
      if (commandText.isNotEmpty()) {
        onSendRawInput(commandText)
        commandText = ""
      }
    }
  }

  LaunchedEffect(
    visibleLines.lastOrNull()?.id,
    visibleLines.lastOrNull()?.text,
    isPtyActive,
  ) {
    val welcomeCount = if (visibleLines.isEmpty()) 1 else 0
    val lastItemIndex = visibleLines.size + welcomeCount - 1
    if (lastItemIndex >= 0) listState.animateScrollToItem(lastItemIndex)
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val cursorAlpha by
      rememberInfiniteTransition(label = "terminal_cursor")
        .animateFloat(
          initialValue = 1f,
          targetValue = 0f,
          animationSpec = infiniteRepeatable(tween(520), repeatMode = RepeatMode.Reverse),
          label = "terminal_cursor_blink",
        )
    val terminalTextStyle =
      ShellCodeTextStyles.terminalLine.copy(
        fontSize = if (maxWidth < 360.dp) 11.sp else 12.5.sp,
        lineHeight = if (maxWidth < 360.dp) 16.sp else 19.sp,
      )

    Column(modifier = Modifier.fillMaxSize()) {
      Box(
        modifier =
          Modifier.weight(1f)
            .fillMaxWidth()
            .pointerInput(isPtyActive, isProotReady, ptyStartRequested) {
              detectTapGestures(
                onTap = {
                  focusRequester.requestFocus()
                  keyboardController?.show()
                  if (isProotReady && !isPtyActive && !ptyStartRequested) {
                    ptyStartRequested = true
                    onTogglePtySession()
                  }
                }
              )
            }
            .testTag("terminal_viewport"),
      ) {
        Column(modifier = Modifier.fillMaxSize()) {
          SelectionContainer(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
              state = listState,
              modifier = Modifier.fillMaxSize().testTag("terminal_output_list"),
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
              if (visibleLines.isEmpty()) {
                item(key = "terminal_welcome") {
                  androidx.compose.material3.Text(
                    text = "Welcome to ShellPilot Terminal",
                    style = terminalTextStyle,
                    color = ShellTheme.colors.secondaryText,
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }

              items(visibleLines, key = { it.id }, contentType = { "terminal_line" }) { line ->
                val defaultColor =
                  when (line.kind) {
                    TerminalStreamKind.SYSTEM -> ShellTheme.colors.secondaryText
                    TerminalStreamKind.COMMAND -> androidx.compose.material3.MaterialTheme.colorScheme.primary
                    TerminalStreamKind.STDOUT -> androidx.compose.material3.MaterialTheme.colorScheme.onSurface
                    TerminalStreamKind.STDERR -> ShellTheme.colors.dangerAccent
                  }
                val parsed =
                  remember(line.id, line.text, isDark) {
                    AnsiParser.parse(line.text, isDarkTheme = isDark, defaultColor = defaultColor)
                  }
                val renderedText =
                  if (
                    isPtyActive &&
                      line.id == visibleLines.lastOrNull()?.id &&
                      cursorAlpha >= 0.5f
                  ) {
                    buildAnnotatedString {
                      append(parsed)
                      withStyle(
                        SpanStyle(
                          color = androidx.compose.material3.MaterialTheme.colorScheme.primary
                        )
                      ) {
                        append("▌")
                      }
                    }
                  } else {
                    parsed
                  }
                androidx.compose.material3.Text(
                  text = renderedText,
                  style = terminalTextStyle,
                  softWrap = true,
                  overflow = TextOverflow.Clip,
                  modifier =
                    Modifier.fillMaxWidth()
                      .testTag("terminal_output_${line.kind.name.lowercase()}"),
                )
              }
            }
          }

          BasicTextField(
            value = commandText,
            onValueChange = { updated ->
              if (isPtyActive) {
                val previous = commandText
                val wasCtrlSticky = isCtrlSticky
                updateTerminalInput(
                  previous = previous,
                  updated = updated,
                  isPtyActive = true,
                  isCtrlSticky = wasCtrlSticky,
                  onSendRawInput = onSendRawInput,
                  onSendInterrupt = onSendInterrupt,
                  onConsumeCtrl = { isCtrlSticky = false },
                )
                commandText = if (wasCtrlSticky) previous else updated
              } else {
                commandText = updated
              }
            },
            singleLine = true,
            textStyle =
              terminalTextStyle.copy(
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface
              ),
            cursorBrush =
              SolidColor(
                if (isPtyActive) {
                  androidx.compose.ui.graphics.Color.Transparent
                } else {
                  androidx.compose.material3.MaterialTheme.colorScheme.primary
                }
              ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions =
              KeyboardActions(
                onSend = {
                  submitTerminalInput(
                    commandText = commandText,
                    isPtyActive = isPtyActive,
                    onRunCommand = onRunCommand,
                    onSendRawInput = onSendRawInput,
                    clearInput = { commandText = "" },
                  )
                }
              ),
            modifier =
              (if (isPtyActive) Modifier.size(1.dp).alpha(0f) else Modifier.fillMaxWidth())
                .focusRequester(focusRequester)
                .testTag("terminal_inline_input"),
            decorationBox = { innerTextField ->
              if (isPtyActive) {
                innerTextField()
              } else {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  androidx.compose.material3.Text(
                    text = "user@localhost:~/${project.name}\$ ",
                    style = terminalTextStyle,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                  )
                  Box(modifier = Modifier.weight(1f)) { innerTextField() }
                }
              }
            },
          )
        }
      }

      TerminalExtraKeysBar(
        isPtyActive = isPtyActive,
        canBrowseHistory = commandHistory.isNotEmpty(),
        isCtrlSticky = isCtrlSticky,
        onToggleCtrlSticky = { isCtrlSticky = !isCtrlSticky },
        onSendRawKey = { raw ->
          when {
            !isPtyActive && raw == "\u001B[A" && commandHistory.isNotEmpty() -> {
              historyIndex =
                if (historyIndex < 0) commandHistory.lastIndex
                else (historyIndex - 1).coerceAtLeast(0)
              commandText = commandHistory[historyIndex]
            }
            !isPtyActive && raw == "\u001B[B" && historyIndex >= 0 -> {
              historyIndex += 1
              commandText =
                commandHistory.getOrNull(historyIndex).also {
                  if (it == null) historyIndex = -1
                }.orEmpty()
            }
            !isPtyActive -> Unit
            isCtrlSticky && raw.length == 1 -> {
              sendControlKey(
                raw = raw,
                onSendRawInput = onSendRawInput,
                onSendInterrupt = onSendInterrupt,
              )
              isCtrlSticky = false
            }
            else -> onSendRawInput(raw)
          }
        },
      )
    }
  }
}

private fun updateTerminalInput(
  previous: String,
  updated: String,
  isPtyActive: Boolean,
  isCtrlSticky: Boolean,
  onSendRawInput: (String) -> Unit,
  onSendInterrupt: () -> Unit,
  onConsumeCtrl: () -> Unit,
) {
  if (!isPtyActive || previous == updated) return

  val prefixLength =
    previous.indices
      .takeWhile { index -> index < updated.length && previous[index] == updated[index] }
      .count()
  var previousEnd = previous.length
  var updatedEnd = updated.length
  while (
    previousEnd > prefixLength &&
      updatedEnd > prefixLength &&
      previous[previousEnd - 1] == updated[updatedEnd - 1]
  ) {
    previousEnd -= 1
    updatedEnd -= 1
  }

  val removedCount = previousEnd - prefixLength
  val inserted = updated.substring(prefixLength, updatedEnd)
  if (isCtrlSticky && removedCount == 0 && inserted.length == 1) {
    sendControlKey(inserted, onSendRawInput, onSendInterrupt)
    onConsumeCtrl()
    return
  }

  if (removedCount > 0) onSendRawInput("\u007F".repeat(removedCount))
  if (inserted.isNotEmpty()) onSendRawInput(inserted)
}

private fun sendControlKey(
  raw: String,
  onSendRawInput: (String) -> Unit,
  onSendInterrupt: () -> Unit,
) {
  val character = raw.singleOrNull()?.lowercaseChar()
  when {
    character == 'c' -> onSendInterrupt()
    character != null && character in 'a'..'z' ->
      onSendRawInput((character.code - 'a'.code + 1).toChar().toString())
    else -> onSendRawInput(raw)
  }
}

private fun submitTerminalInput(
  commandText: String,
  isPtyActive: Boolean,
  onRunCommand: (String) -> Unit,
  onSendRawInput: (String) -> Unit,
  clearInput: () -> Unit,
) {
  if (isPtyActive) {
    onSendRawInput("\n")
  } else if (commandText.isNotBlank()) {
    onRunCommand(commandText)
  }
  clearInput()
}
