package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.TerminalLine
import com.shellpilot.app.domain.model.TerminalStreamKind
import com.shellpilot.app.ui.terminal.AnsiParser
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

private val shellBannerPattern = Regex("\\[(proot|hint|sandbox|pty)]")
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
  onResizePty: (cols: Int, rows: Int) -> Unit = { _, _ -> },
  prootEnvironment: ProotEnvironmentSnapshot = ProotEnvironmentSnapshot(),
  modifier: Modifier = Modifier,
) {
  var commandText by remember(project.id) { mutableStateOf("") }
  var ptyInputValue by remember(project.id) {
    mutableStateOf(TextFieldValue(PTY_INPUT_SENTINEL, TextRange(1)))
  }
  var historyIndex by remember(project.id, commandHistory.size) { mutableIntStateOf(-1) }
  var isCtrlSticky by remember(project.id) { mutableStateOf(false) }
  var ptyStartRequested by remember(project.id) { mutableStateOf(false) }
  var hasTappedTerminal by remember(project.id) { mutableStateOf(false) }
  val listState = remember(project.id) { LazyListState() }
  val focusRequester = remember(project.id) { FocusRequester() }
  val keyboardController = LocalSoftwareKeyboardController.current
  val isDark = ShellTheme.isDark
  val isProotReady = prootEnvironment.isRootfsReady && prootEnvironment.hasProotBinary
  val appName = stringResource(R.string.app_name)
  val density = LocalDensity.current
  val imeBottomPx = WindowInsets.ime.getBottom(density)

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
      if (hasTappedTerminal) {
        runCatching { focusRequester.requestFocus() }
        keyboardController?.show()
      }
    }
  }

  val showInlinePromptRow = !isPtyActive || visibleLines.isEmpty()

  val lastVisibleLineId = visibleLines.lastOrNull()?.id

  LaunchedEffect(
    lastVisibleLineId,
    visibleLines.lastOrNull()?.text,
    visibleLines.size,
    showInlinePromptRow,
    imeBottomPx,
  ) {
    val welcomeCount = 1
    val promptCount = if (showInlinePromptRow) 1 else 0
    val lastItemIndex = welcomeCount + visibleLines.size + promptCount - 1
    if (lastItemIndex >= 0 && !listState.isScrollInProgress) {
      if (isPtyActive) {
        listState.scrollToItem(lastItemIndex)
      } else {
        listState.animateScrollToItem(lastItemIndex)
      }
    }
  }

  BoxWithConstraints(
    modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
  ) {
    val cursorAlpha by
      rememberInfiniteTransition(label = "terminal_cursor")
        .animateFloat(
          initialValue = 1f,
          targetValue = 0f,
          animationSpec = infiniteRepeatable(tween(520), repeatMode = RepeatMode.Reverse),
          label = "terminal_cursor_blink",
        )
    val isPtyCursorVisible by remember { derivedStateOf { cursorAlpha >= 0.5f } }
    val terminalTextStyle =
      ShellCodeTextStyles.terminalLine.copy(
        fontSize = if (maxWidth < 360.dp) 11.5.sp else 13.sp,
        lineHeight = if (maxWidth < 360.dp) 17.sp else 20.sp,
      )
    val textMeasurer = rememberTextMeasurer()
    val glyphMetrics =
      remember(terminalTextStyle) {
        textMeasurer.measure("MMMMMMMMMM", style = terminalTextStyle)
      }
    val cellWidthPx = (glyphMetrics.size.width / 10f).coerceAtLeast(1f)
    val lineHeightPx =
      with(density) { terminalTextStyle.lineHeight.toPx() }.coerceAtLeast(1f)
    val usableWidthPx = with(density) { (maxWidth - 28.dp).toPx() }.coerceAtLeast(cellWidthPx)
    val usableHeightPx =
      with(density) { (maxHeight - 80.dp).toPx() }.coerceAtLeast(lineHeightPx * 8)
    val measuredCols = (usableWidthPx / cellWidthPx).toInt().coerceIn(28, 220)
    val measuredRows = (usableHeightPx / lineHeightPx).toInt().coerceIn(10, 96)

    LaunchedEffect(measuredCols, measuredRows, isPtyActive) {
      onResizePty(measuredCols, measuredRows)
    }

    Column(modifier = Modifier.fillMaxSize()) {
      Box(
        modifier =
          Modifier.weight(1f)
            .fillMaxWidth()
            .pointerInput(isPtyActive, isProotReady, ptyStartRequested) {
              detectTapGestures(
                onTap = {
                  hasTappedTerminal = true
                  runCatching { focusRequester.requestFocus() }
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
        SelectionContainer(modifier = Modifier.fillMaxSize()) {
          LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().testTag("terminal_output_list"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
          ) {
            item(key = "terminal_welcome") {
              Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Text(
                  text = "Welcome to $appName Terminal",
                  style = terminalTextStyle.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.fillMaxWidth().testTag("terminal_welcome_title"),
                )
                Text(
                  text = "$appName · ${project.name} (${project.remotePath})",
                  style = terminalTextStyle,
                  color = ShellTheme.colors.secondaryText,
                  modifier = Modifier.fillMaxWidth().testTag("terminal_welcome_subtitle"),
                )
                Spacer(modifier = Modifier.height(4.dp))
              }
            }

            items(visibleLines, key = { it.id }, contentType = { "terminal_line" }) { line ->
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
              if (isPtyActive && line.id == lastVisibleLineId) {
                TerminalActiveLastLine(
                  parsed = parsed,
                  isCursorVisible = { isPtyCursorVisible },
                  textStyle = terminalTextStyle,
                  cursorColor = MaterialTheme.colorScheme.primary,
                  tag = "terminal_output_${line.kind.name.lowercase()}",
                )
              } else {
                Text(
                  text = parsed,
                  style = terminalTextStyle,
                  softWrap = true,
                  overflow = TextOverflow.Clip,
                  modifier =
                    Modifier.fillMaxWidth()
                      .testTag("terminal_output_${line.kind.name.lowercase()}"),
                )
              }
            }

            if (showInlinePromptRow) {
              item(key = "terminal_inline_prompt_row") {
                if (!isPtyActive) {
                  BasicTextField(
                    value = commandText,
                    onValueChange = { updated ->
                      if (isCtrlSticky && updated.length > commandText.length) {
                        val added = updated.removePrefix(commandText).take(1)
                        if (added.equals("c", ignoreCase = true)) {
                          commandText = ""
                          isCtrlSticky = false
                          onSendInterrupt()
                          return@BasicTextField
                        } else if (added.equals("l", ignoreCase = true)) {
                          commandText = ""
                          isCtrlSticky = false
                          onRunCommand("clear")
                          return@BasicTextField
                        }
                        isCtrlSticky = false
                      }
                      commandText = updated
                    },
                    singleLine = true,
                    textStyle =
                      terminalTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(Color.Transparent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions =
                      KeyboardActions(
                        onSend = {
                          submitTerminalInput(
                            commandText = commandText,
                            isPtyActive = false,
                            onRunCommand = onRunCommand,
                            onSendRawInput = onSendRawInput,
                            clearInput = { commandText = "" },
                          )
                        }
                      ),
                    modifier =
                      Modifier.fillMaxWidth()
                        .padding(top = 2.dp)
                        .focusRequester(focusRequester)
                        .testTag("terminal_inline_input"),
                    decorationBox = { innerTextField ->
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                      ) {
                        Text(
                          text = "${project.name}> ",
                          style = terminalTextStyle.copy(fontWeight = FontWeight.SemiBold),
                          color = MaterialTheme.colorScheme.primary,
                          maxLines = 1,
                          overflow = TextOverflow.Clip,
                        )
                        Box(
                          modifier = Modifier.weight(1f, fill = false).widthIn(min = 1.dp),
                          contentAlignment = Alignment.CenterStart,
                        ) {
                          innerTextField()
                        }
                        Box(
                          modifier =
                            Modifier.padding(start = 1.dp)
                              .size(width = 8.dp, height = 16.dp)
                              .graphicsLayer { alpha = cursorAlpha }
                              .background(MaterialTheme.colorScheme.primary)
                              .testTag("terminal_blinking_cursor"),
                        )
                      }
                    },
                  )
                } else {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = "${project.name}> ",
                      style = terminalTextStyle.copy(fontWeight = FontWeight.SemiBold),
                      color = MaterialTheme.colorScheme.primary,
                      maxLines = 1,
                      overflow = TextOverflow.Clip,
                    )
                    Box(
                      modifier =
                        Modifier.padding(start = 1.dp)
                          .size(width = 8.dp, height = 16.dp)
                          .graphicsLayer { alpha = cursorAlpha }
                          .background(MaterialTheme.colorScheme.primary)
                          .testTag("terminal_blinking_cursor"),
                    )
                  }
                }
              }
            }
          }
        }
      }

      if (isPtyActive) {
        BasicTextField(
          value = ptyInputValue,
          onValueChange = { updated ->
            val previousText = ptyInputValue.text
            val updatedText = updated.text
            val wasCtrlSticky = isCtrlSticky
            updateTerminalInput(
              previous = previousText,
              updated = updatedText,
              isPtyActive = true,
              isCtrlSticky = wasCtrlSticky,
              onSendRawInput = onSendRawInput,
              onSendInterrupt = onSendInterrupt,
              onConsumeCtrl = { isCtrlSticky = false },
            )
            ptyInputValue =
              if (wasCtrlSticky || updatedText.isEmpty()) {
                TextFieldValue(PTY_INPUT_SENTINEL, TextRange(1))
              } else {
                updated
              }
          },
          singleLine = true,
          textStyle = terminalTextStyle.copy(color = MaterialTheme.colorScheme.onSurface),
          cursorBrush = SolidColor(Color.Transparent),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
          keyboardActions =
            KeyboardActions(
              onSend = {
                submitTerminalInput(
                  commandText = "",
                  isPtyActive = true,
                  onRunCommand = onRunCommand,
                  onSendRawInput = onSendRawInput,
                  clearInput = {
                    ptyInputValue = TextFieldValue(PTY_INPUT_SENTINEL, TextRange(1))
                  },
                )
              }
            ),
          modifier =
            Modifier.size(1.dp)
              .alpha(0f)
              .focusRequester(focusRequester)
              .testTag("terminal_inline_input"),
        )
      }

      Surface(
        color = ShellTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier =
          Modifier.fillMaxWidth()
            .windowInsetsPadding(
              WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)
            )
            .testTag("terminal_extra_keys_container"),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          TerminalExtraKeysBar(
            isPtyActive = isPtyActive,
            canBrowseHistory = commandHistory.isNotEmpty(),
            isCtrlSticky = isCtrlSticky,
            onToggleCtrlSticky = { isCtrlSticky = !isCtrlSticky },
            onSendRawKey = { raw ->
              when {
                raw == "\u0003" -> {
                  isCtrlSticky = false
                  if (!isPtyActive) {
                    commandText = ""
                  }
                  onSendInterrupt()
                }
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
                !isPtyActive && raw == "\u001B" -> {
                  isCtrlSticky = false
                }
                !isPtyActive && raw == "\t" -> {
                  runCatching { focusRequester.requestFocus() }
                  keyboardController?.show()
                  if (isProotReady && !ptyStartRequested) {
                    ptyStartRequested = true
                    onTogglePtySession()
                  }
                }
                !isPtyActive && raw.length == 1 && raw[0].code >= 32 -> {
                  commandText += raw
                  runCatching { focusRequester.requestFocus() }
                  keyboardController?.show()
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

private const val PTY_INPUT_SENTINEL = " "

private fun submitTerminalInput(
  commandText: String,
  isPtyActive: Boolean,
  onRunCommand: (String) -> Unit,
  onSendRawInput: (String) -> Unit,
  clearInput: () -> Unit,
) {
  if (isPtyActive) {
    onSendRawInput("\r")
  } else if (commandText.isNotBlank()) {
    onRunCommand(commandText)
  }
  clearInput()
}

@Composable
private fun TerminalActiveLastLine(
  parsed: androidx.compose.ui.text.AnnotatedString,
  isCursorVisible: () -> Boolean,
  textStyle: androidx.compose.ui.text.TextStyle,
  cursorColor: Color,
  tag: String,
) {
  val cursorOn = isCursorVisible()
  val renderedText =
    remember(parsed, cursorOn, cursorColor) {
      if (cursorOn) {
        buildAnnotatedString {
          append(parsed)
          withStyle(SpanStyle(color = cursorColor)) { append("▌") }
        }
      } else {
        parsed
      }
    }
  Text(
    text = renderedText,
    style = textStyle,
    softWrap = true,
    overflow = TextOverflow.Clip,
    modifier = Modifier.fillMaxWidth().testTag(tag),
  )
}
