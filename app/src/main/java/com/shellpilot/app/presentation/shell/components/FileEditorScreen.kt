package com.shellpilot.app.presentation.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.WrapText
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shellpilot.app.domain.model.RecentEditorFile
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.ui.syntax.CodeLanguage
import com.shellpilot.app.ui.syntax.SyntaxHighlighter
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun FileEditorScreen(
  preview: WorkspaceFilePreview,
  onBack: () -> Unit,
  onSaveFile: (relativePath: String, content: String) -> Unit,
  onRenameFile: (oldRelativePath: String, newRelativePath: String) -> Unit,
  onDeleteFile: (relativePath: String) -> Unit,
  recentFiles: List<RecentEditorFile> = emptyList(),
  onSelectRecentFile: (String) -> Unit = {},
  applyWindowInsets: Boolean = true,
  modifier: Modifier = Modifier,
) {
  var editorValue by remember(preview.path) {
    mutableStateOf(TextFieldValue(text = preview.content))
  }
  var savedSnapshot by remember(preview.path, preview.content) {
    mutableStateOf(preview.content)
  }
  // Keep editor synced when an external save finishes with the same content
  val hasUnsavedChanges = editorValue.text != savedSnapshot
  val undoStack = remember(preview.path) { mutableStateListOf<TextFieldValue>() }
  var wordWrap by remember { mutableStateOf(false) }
  var showMoreMenu by remember { mutableStateOf(false) }
  var showDiscardDialog by remember { mutableStateOf(false) }
  var showRenameDialog by remember { mutableStateOf(false) }
  var showDeleteDialog by remember { mutableStateOf(false) }
  var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

  val language = remember(preview.path) { CodeLanguage.fromPath(preview.path) }
  val isDark = ShellTheme.isDark
  val activeTheme = ShellTheme.appTheme
  val fileName = preview.path.substringAfterLast('/')
  val parentDir = if ('/' in preview.path) preview.path.substringBeforeLast('/') else ""

  val activeLineIndex =
    remember(editorValue.text, editorValue.selection.start) {
      val cursor = editorValue.selection.start.coerceIn(0, editorValue.text.length)
      editorValue.text.substring(0, cursor).count { it == '\n' }
    }

  val syntaxTransformation =
    remember(language, isDark, activeTheme.id) {
      var cachedRawText: String? = null
      var cachedTransformed: TransformedText? = null
      VisualTransformation { text ->
        val raw = text.text
        val hit = cachedTransformed
        if (raw == cachedRawText && hit != null) {
          hit
        } else {
          val built =
            TransformedText(
              text =
                SyntaxHighlighter.highlight(
                  code = raw,
                  language = language,
                  isDarkTheme = isDark,
                  syntaxColors = activeTheme.syntax,
                  textPrimary = activeTheme.textPrimary,
                  textMuted = activeTheme.textMuted,
                ),
              offsetMapping = OffsetMapping.Identity,
            )
          cachedRawText = raw
          cachedTransformed = built
          built
        }
      }
    }

  val requestBack = {
    if (hasUnsavedChanges) {
      showDiscardDialog = true
    } else {
      onBack()
    }
  }

  BackHandler(enabled = !showDiscardDialog && !showRenameDialog && !showDeleteDialog) {
    requestBack()
  }

  fun applyEdit(newValue: TextFieldValue) {
    if (newValue.text != editorValue.text) {
      undoStack.add(editorValue)
      if (undoStack.size > 60) {
        undoStack.removeAt(0)
      }
    }
    editorValue = newValue
  }

  fun insertSnippet(snippet: String, cursorOffsetFromInsertStart: Int = snippet.length) {
    val text = editorValue.text
    val start = editorValue.selection.min.coerceIn(0, text.length)
    val end = editorValue.selection.max.coerceIn(0, text.length)
    val updated = text.substring(0, start) + snippet + text.substring(end)
    val newCursor = (start + cursorOffsetFromInsertStart).coerceIn(0, updated.length)
    applyEdit(TextFieldValue(text = updated, selection = TextRange(newCursor)))
  }

  fun insertPaired(open: String, close: String) {
    val text = editorValue.text
    val start = editorValue.selection.min.coerceIn(0, text.length)
    val end = editorValue.selection.max.coerceIn(0, text.length)
    val selected = text.substring(start, end)
    val inserted = open + selected + close
    val updated = text.substring(0, start) + inserted + text.substring(end)
    val newCursor =
      if (selected.isEmpty()) start + open.length else start + inserted.length
    applyEdit(TextFieldValue(text = updated, selection = TextRange(newCursor)))
  }

  val verticalScroll = rememberScrollState()
  val horizontalScroll = rememberScrollState()
  val activeLineBgColor = activeTheme.editorActiveLine

  Surface(
    color = activeTheme.editorBg,
    modifier =
      modifier
        .fillMaxSize()
        .then(
          if (applyWindowInsets) {
            Modifier.statusBarsPadding().navigationBarsPadding().imePadding()
          } else {
            Modifier.imePadding()
          }
        )
        .testTag("file_editor_screen"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // IDE Editor Header
      Surface(
        color = activeTheme.surfaceSolid,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
          ) {
            IconButton(
              onClick = requestBack,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("editor_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "Back to folder",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }

            Column(modifier = Modifier.weight(1f)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text(
                  text = fileName,
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f, fill = false),
                )
                if (hasUnsavedChanges) {
                  Surface(
                    shape = CircleShape,
                    color = activeTheme.unsaved.copy(alpha = 0.16f),
                    modifier = Modifier.testTag("editor_unsaved_indicator"),
                  ) {
                    Text(
                      text = "● Unsaved",
                      style = ShellCodeTextStyles.toolBadge,
                      color = activeTheme.unsaved,
                      modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                  }
                }
              }
              Text(
                text =
                  (if (parentDir.isEmpty()) "root" else "root/$parentDir") +
                    " · ${language.name} · ${editorValue.text.length} chars",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Surface(
              onClick = {
                onSaveFile(preview.path, editorValue.text)
                savedSnapshot = editorValue.text
              },
              shape = CircleShape,
              color =
                if (hasUnsavedChanges) MaterialTheme.colorScheme.primary
                else ShellTheme.colors.surfaceSubtle,
              border =
                if (hasUnsavedChanges) null
                else BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.heightIn(min = 36.dp).testTag("save_selected_file_button"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Save,
                  contentDescription = "Save file",
                  tint =
                    if (hasUnsavedChanges) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "Save",
                  style = MaterialTheme.typography.labelMedium,
                  color =
                    if (hasUnsavedChanges) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurface,
                )
              }
            }

            IconButton(
              onClick = { wordWrap = !wordWrap },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("editor_wrap_toggle"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.WrapText,
                contentDescription = if (wordWrap) "Disable word wrap" else "Enable word wrap",
                tint =
                  if (wordWrap) MaterialTheme.colorScheme.primary
                  else ShellTheme.colors.secondaryText,
              )
            }

            Box {
              IconButton(
                onClick = { showMoreMenu = true },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("editor_more_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.MoreVert,
                  contentDescription = "File actions",
                  tint = MaterialTheme.colorScheme.onSurface,
                )
              }

              DropdownMenu(
                expanded = showMoreMenu,
                onDismissRequest = { showMoreMenu = false },
              ) {
                DropdownMenuItem(
                  text = { Text("Rename") },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.DriveFileRenameOutline,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    showRenameDialog = true
                  },
                  modifier = Modifier.testTag("editor_rename_button"),
                )
                DropdownMenuItem(
                  text = { Text("Delete", color = ShellTheme.colors.dangerAccent) },
                  leadingIcon = {
                    Icon(
                      imageVector = Icons.Outlined.DeleteOutline,
                      contentDescription = null,
                      tint = ShellTheme.colors.dangerAccent,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  onClick = {
                    showMoreMenu = false
                    showDeleteDialog = true
                  },
                  modifier = Modifier.testTag("delete_selected_file_button"),
                )
              }
            }
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      if (recentFiles.isNotEmpty()) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(activeTheme.surfaceSolid.copy(alpha = 0.72f))
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 10.dp, vertical = 6.dp)
              .testTag("ide_recent_files_bar"),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          recentFiles.take(5).forEach { recent ->
            val isSelected = recent.path == preview.path
            Surface(
              onClick = {
                if (!isSelected) {
                  onSelectRecentFile(recent.path)
                }
              },
              shape = RoundedCornerShape(8.dp),
              color =
                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                else ShellTheme.colors.surfaceSubtle,
              border =
                BorderStroke(
                  1.dp,
                  if (isSelected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
                ),
              modifier = Modifier.heightIn(min = 32.dp).testTag("ide_recent_file_${recent.path}"),
            ) {
              Text(
                text = recent.fileName,
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (isSelected) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      }

      // Code Editor Area with Line Numbers & Syntax Highlighting
      val lineCount = remember(editorValue.text) { editorValue.text.count { it == '\n' } + 1 }
      val gutterDigits = remember(lineCount) { lineCount.toString().length.coerceAtLeast(2) }
      val gutterMutedColor = activeTheme.textMuted.copy(alpha = 0.72f)
      val gutterActiveColor = activeTheme.textPrimary
      val gutterText =
        remember(lineCount, activeLineIndex, gutterActiveColor, gutterMutedColor) {
          androidx.compose.ui.text.buildAnnotatedString {
            for (idx in 0 until lineCount) {
              val style =
                if (idx == activeLineIndex) {
                  androidx.compose.ui.text.SpanStyle(
                    color = gutterActiveColor,
                    fontWeight = FontWeight.SemiBold,
                  )
                } else {
                  androidx.compose.ui.text.SpanStyle(
                    color = gutterMutedColor,
                    fontWeight = FontWeight.Normal,
                  )
                }
              pushStyle(style)
              append((idx + 1).toString())
              pop()
              if (idx < lineCount - 1) append('\n')
            }
          }
        }

      Box(
        modifier =
          Modifier.weight(1f)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(verticalScroll),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
          verticalAlignment = Alignment.Top,
        ) {
          // Line numbers gutter
          Column(
            modifier =
              Modifier.widthIn(min = (gutterDigits * 10 + 18).dp)
                .background(activeTheme.editorGutter)
                .padding(start = 8.dp, end = 8.dp)
                .testTag("editor_line_numbers"),
            horizontalAlignment = Alignment.End,
          ) {
            Text(
              text = gutterText,
              style = ShellCodeTextStyles.codeSnippet,
              textAlign = TextAlign.End,
            )
          }

          VerticalDivider(
            thickness = 1.dp,
            color = ShellTheme.colors.border.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxHeight(),
          )

          // Code text field
          Box(
            modifier =
              Modifier.weight(1f)
                .then(if (!wordWrap) Modifier.horizontalScroll(horizontalScroll) else Modifier)
                .padding(horizontal = 10.dp),
          ) {
            BasicTextField(
              value = editorValue,
              onValueChange = { applyEdit(it) },
              textStyle =
                ShellCodeTextStyles.codeSnippet.copy(
                  color = MaterialTheme.colorScheme.onSurface,
                ),
              cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
              visualTransformation = syntaxTransformation,
              onTextLayout = { layout -> textLayoutResult = layout },
              modifier =
                Modifier.fillMaxWidth()
                  .then(if (!wordWrap) Modifier.widthIn(min = 320.dp) else Modifier)
                  .drawBehind {
                    val layout = textLayoutResult ?: return@drawBehind
                    val lineIdx = activeLineIndex.coerceIn(0, (layout.lineCount - 1).coerceAtLeast(0))
                    if (lineIdx < layout.lineCount) {
                      val top = layout.getLineTop(lineIdx)
                      val bottom = layout.getLineBottom(lineIdx)
                      drawRect(
                        color = activeLineBgColor,
                        topLeft = Offset(0f, top),
                        size = Size(size.width, bottom - top),
                      )
                    }
                  }
                  .testTag("inline_file_editor_input"),
            )
          }
        }
      }

      // Compact Symbol Bar above keyboard
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().testTag("editor_symbol_bar"),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 10.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          EditorSymbolChip(
            label = "Tab",
            tag = "editor_symbol_tab",
            onClick = { insertSnippet("  ") },
          )
          EditorSymbolChip(
            label = "{ }",
            tag = "editor_symbol_braces",
            onClick = { insertPaired("{", "}") },
          )
          EditorSymbolChip(
            label = "( )",
            tag = "editor_symbol_parens",
            onClick = { insertPaired("(", ")") },
          )
          EditorSymbolChip(
            label = "=>",
            tag = "editor_symbol_arrow",
            onClick = { insertSnippet(" => ") },
          )
          EditorSymbolChip(
            label = ";",
            tag = "editor_symbol_semicolon",
            onClick = { insertSnippet(";") },
          )
          Spacer(modifier = Modifier.width(4.dp))
          Surface(
            onClick = {
              if (undoStack.isNotEmpty()) {
                editorValue = undoStack.removeAt(undoStack.lastIndex)
              }
            },
            enabled = undoStack.isNotEmpty(),
            shape = RoundedCornerShape(8.dp),
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.heightIn(min = 34.dp).testTag("editor_symbol_undo"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Outlined.Undo,
                contentDescription = "Undo",
                tint =
                  if (undoStack.isNotEmpty()) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.45f),
                modifier = Modifier.size(15.dp),
              )
              Text(
                text = "Undo",
                style = ShellCodeTextStyles.toolBadge,
                color =
                  if (undoStack.isNotEmpty()) MaterialTheme.colorScheme.onSurface
                  else ShellTheme.colors.secondaryText.copy(alpha = 0.45f),
              )
            }
          }
        }
      }
    }
  }

  if (showDiscardDialog) {
    Dialog(
      onDismissRequest = { showDiscardDialog = false },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag("discard_changes_dialog"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Discard unsaved changes?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "You have unsaved edits in '$fileName'. Discard them and return to the folder?",
            style = MaterialTheme.typography.bodyMedium,
            color = ShellTheme.colors.secondaryText,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(
              onClick = { showDiscardDialog = false },
              modifier = Modifier.testTag("keep_editing_button"),
            ) {
              Text("Keep Editing", color = MaterialTheme.colorScheme.onSurface)
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
              onClick = {
                showDiscardDialog = false
                onBack()
              },
              modifier = Modifier.testTag("discard_changes_button"),
            ) {
              Text("Discard", color = ShellTheme.colors.dangerAccent)
            }
          }
        }
      }
    }
  }

  if (showRenameDialog) {
    var newName by remember(preview.path) { mutableStateOf(fileName) }
    Dialog(
      onDismissRequest = { showRenameDialog = false },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).testTag("rename_file_dialog"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Rename File",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          OutlinedTextField(
            value = newName,
            onValueChange = { newName = it },
            label = { Text("New file name") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("rename_file_input"),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = { showRenameDialog = false }) {
              Text("Cancel", color = ShellTheme.colors.secondaryText)
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
              onClick = {
                val trimmed = newName.trim().trim('/')
                if (trimmed.isNotEmpty()) {
                  val targetPath =
                    if ('/' in trimmed || parentDir.isEmpty()) trimmed else "$parentDir/$trimmed"
                  showRenameDialog = false
                  onRenameFile(preview.path, targetPath)
                }
              },
              enabled = newName.isNotBlank(),
              modifier = Modifier.testTag("confirm_rename_file_button"),
            ) {
              Text("Rename", color = MaterialTheme.colorScheme.onSurface)
            }
          }
        }
      }
    }
  }

  if (showDeleteDialog) {
    Dialog(
      onDismissRequest = { showDeleteDialog = false },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Delete File?",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "Permanently remove '${preview.path}' from this workspace?",
            style = MaterialTheme.typography.bodyMedium,
            color = ShellTheme.colors.secondaryText,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            TextButton(onClick = { showDeleteDialog = false }) {
              Text("Cancel", color = ShellTheme.colors.secondaryText)
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
              onClick = {
                showDeleteDialog = false
                onDeleteFile(preview.path)
              },
              modifier = Modifier.testTag("confirm_delete_file_button"),
            ) {
              Text("Delete", color = ShellTheme.colors.dangerAccent)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun EditorSymbolChip(
  label: String,
  tag: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(8.dp),
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.heightIn(min = 34.dp).testTag(tag),
  ) {
    Box(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = label,
        style = ShellCodeTextStyles.codeSnippet.copy(fontWeight = FontWeight.Medium),
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}
