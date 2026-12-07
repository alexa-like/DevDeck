package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.ui.syntax.CodeLanguage
import com.shellpilot.app.ui.syntax.SyntaxHighlighter
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun FileExplorerPane(
  project: ProjectContext,
  nodes: List<FileNode>,
  expandedDirectories: Set<String>,
  selectedPreview: WorkspaceFilePreview?,
  fileActionError: String?,
  onToggleDirectory: (String) -> Unit,
  onSelectFile: (FileNode) -> Unit,
  onClosePreview: () -> Unit,
  onCreateFile: (relativePath: String, content: String) -> Unit,
  onSaveFile: (relativePath: String, content: String) -> Unit,
  onCreateDir: (relativePath: String) -> Unit,
  onDeleteFile: (relativePath: String) -> Unit,
  onClearError: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var showCreateFileDialog by remember { mutableStateOf(false) }
  var showCreateDirDialog by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var pendingDeletePath by remember { mutableStateOf<String?>(null) }

  val visibleNodes =
    remember(nodes, expandedDirectories, searchQuery) {
      val trimmedQuery = searchQuery.trim()
      if (trimmedQuery.isNotEmpty()) {
        nodes.filter { node ->
          node.path.contains(trimmedQuery, ignoreCase = true) ||
            node.name.contains(trimmedQuery, ignoreCase = true)
        }
      } else {
        nodes.filter { node ->
          val segments = node.path.split("/")
          if (segments.size <= 1) return@filter true
          val parentPaths =
            (1 until segments.size).map { idx -> segments.take(idx).joinToString("/") }
          parentPaths.all { it in expandedDirectories }
        }
      }
    }

  Column(modifier = modifier.fillMaxSize()) {
    Surface(
      color = ShellTheme.colors.surfaceSubtle,
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = project.remotePath,
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = { showCreateFileDialog = true },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("new_file_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Add,
              contentDescription = "Create workspace file",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
          IconButton(
            onClick = { showCreateDirDialog = true },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("new_dir_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.CreateNewFolder,
              contentDescription = "Create workspace folder",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    if (fileActionError != null) {
      Surface(
        color = ShellTheme.colors.diffRemovedBg,
        border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().padding(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = fileActionError,
            style = ShellCodeTextStyles.codeSnippet,
            color = ShellTheme.colors.dangerAccent,
            modifier = Modifier.weight(1f),
          )
          IconButton(onClick = onClearError) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Dismiss error",
              tint = ShellTheme.colors.dangerAccent,
            )
          }
        }
      }
    }

    if (nodes.isNotEmpty()) {
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = {
          Text(
            text = "Filter files...",
            style = ShellCodeTextStyles.codeSnippet,
            color = ShellTheme.colors.secondaryText,
          )
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = ShellTheme.colors.secondaryText,
            modifier = Modifier.size(18.dp),
          )
        },
        trailingIcon = {
          if (searchQuery.isNotEmpty()) {
            IconButton(
              onClick = { searchQuery = "" },
              modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Clear file filter",
                tint = ShellTheme.colors.secondaryText,
              )
            }
          }
        },
        singleLine = true,
        textStyle = ShellCodeTextStyles.codeSnippet,
        shape = MaterialTheme.shapes.small,
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = ShellTheme.colors.border,
            focusedContainerColor = ShellTheme.colors.surfaceSubtle,
            unfocusedContainerColor = ShellTheme.colors.surfaceSubtle,
          ),
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("file_search_input"),
      )
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    }

    LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("file_explorer_list"),
      contentPadding = PaddingValues(vertical = 4.dp),
    ) {
      items(visibleNodes, key = { it.path }, contentType = { "file_node" }) { node ->
        val isExpanded = node.path in expandedDirectories
        val isSelected = selectedPreview?.path == node.path
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 44.dp)
              .testTag("file_node_${node.name}")
              .clickable {
                if (node.isDirectory) onToggleDirectory(node.path) else onSelectFile(node)
              }
              .padding(
                start = (14 + node.depth * 14).dp,
                end = 12.dp,
                top = 5.dp,
                bottom = 5.dp,
              ),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (node.isDirectory) {
            Icon(
              imageVector =
                if (isExpanded) Icons.Outlined.KeyboardArrowDown
                else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
              contentDescription = null,
              tint = ShellTheme.colors.secondaryText,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
              imageVector =
                if (isExpanded) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(18.dp),
            )
          } else {
            Spacer(modifier = Modifier.width(22.dp))
            Icon(
              imageVector = Icons.Outlined.Description,
              contentDescription = null,
              tint =
                if (isSelected) MaterialTheme.colorScheme.onSurface
                else ShellTheme.colors.secondaryText,
              modifier = Modifier.size(18.dp),
            )
          }

          Spacer(modifier = Modifier.width(10.dp))
          Text(
            text = node.name,
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )

          if (node.statusBadge != null) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              color = ShellTheme.colors.surfaceSubtle,
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
            ) {
              Text(
                text = node.statusBadge,
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              )
            }
          }
        }
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border.copy(alpha = 0.5f))
      }
    }

    if (selectedPreview != null) {
      val language = remember(selectedPreview.path) { CodeLanguage.fromPath(selectedPreview.path) }
      val isDark = ShellTheme.isDark
      val highlighted =
        remember(selectedPreview.content, language, isDark) {
          SyntaxHighlighter.highlight(selectedPreview.content, language, isDark)
        }
      var isEditing by remember(selectedPreview.path) { mutableStateOf(false) }
      var editorText by remember(selectedPreview.path, selectedPreview.content) {
        mutableStateOf(selectedPreview.content)
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      Surface(
        color = ShellTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(max = if (isEditing) 340.dp else 260.dp)
            .testTag("file_code_preview"),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = selectedPreview.path,
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text =
                  if (isEditing) "EDITING · ${editorText.length} chars"
                  else "${language.name} · ${selectedPreview.byteCount} bytes",
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              if (isEditing) {
                IconButton(
                  onClick = {
                    onSaveFile(selectedPreview.path, editorText)
                    isEditing = false
                  },
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("save_selected_file_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Save,
                    contentDescription = "Save file",
                    tint = ShellTheme.colors.diffAddedText,
                  )
                }
                IconButton(
                  onClick = {
                    editorText = selectedPreview.content
                    isEditing = false
                  },
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("cancel_edit_file_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Cancel editing",
                    tint = MaterialTheme.colorScheme.onSurface,
                  )
                }
              } else {
                IconButton(
                  onClick = {
                    editorText = selectedPreview.content
                    isEditing = true
                  },
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("edit_selected_file_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit file",
                    tint = MaterialTheme.colorScheme.onSurface,
                  )
                }
                IconButton(
                  onClick = { pendingDeletePath = selectedPreview.path },
                  modifier =
                    Modifier.minimumInteractiveComponentSize().testTag("delete_selected_file_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete file",
                    tint = ShellTheme.colors.dangerAccent,
                  )
                }
                IconButton(
                  onClick = onClosePreview,
                  modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Close preview",
                    tint = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }
          }
          HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
          if (isEditing) {
            OutlinedTextField(
              value = editorText,
              onValueChange = { editorText = it },
              textStyle = ShellCodeTextStyles.codeSnippet,
              minLines = 6,
              maxLines = 12,
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                  unfocusedBorderColor = ShellTheme.colors.border,
                  focusedContainerColor = MaterialTheme.colorScheme.surface,
                  unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                ),
              modifier =
                Modifier.fillMaxWidth()
                  .padding(10.dp)
                  .testTag("inline_file_editor_input"),
            )
          } else {
            SelectionContainer {
              Text(
                text = highlighted,
                style = ShellCodeTextStyles.codeSnippet,
                modifier =
                  Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .horizontalScroll(rememberScrollState())
                    .padding(14.dp),
              )
            }
          }
        }
      }
    }
  }

  if (showCreateFileDialog) {
    CreateNodeDialog(
      title = "Create Workspace File",
      pathHint = "server/src/new_module.ts",
      includeContentField = true,
      onConfirm = { path, content ->
        showCreateFileDialog = false
        onCreateFile(path, content)
      },
      onDismiss = { showCreateFileDialog = false },
    )
  }

  if (showCreateDirDialog) {
    CreateNodeDialog(
      title = "Create Workspace Directory",
      pathHint = "scripts/ci",
      includeContentField = false,
      onConfirm = { path, _ ->
        showCreateDirDialog = false
        onCreateDir(path)
      },
      onDismiss = { showCreateDirDialog = false },
    )
  }

  val deleteTarget = pendingDeletePath
  if (deleteTarget != null) {
    AlertDialog(
      onDismissRequest = { pendingDeletePath = null },
      containerColor = MaterialTheme.colorScheme.surface,
      tonalElevation = 0.dp,
      title = {
        Text(
          text = "Delete File?",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
      },
      text = {
        Text(
          text = "Permanently remove '$deleteTarget' from this workspace?",
          style = MaterialTheme.typography.bodyMedium,
          color = ShellTheme.colors.secondaryText,
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            pendingDeletePath = null
            onDeleteFile(deleteTarget)
          },
          modifier = Modifier.testTag("confirm_delete_file_button"),
        ) {
          Text("Delete", color = ShellTheme.colors.dangerAccent)
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDeletePath = null }) {
          Text("Cancel", color = ShellTheme.colors.secondaryText)
        }
      },
    )
  }
}

@Composable
private fun CreateNodeDialog(
  title: String,
  pathHint: String,
  includeContentField: Boolean,
  onConfirm: (path: String, content: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var path by remember { mutableStateOf("") }
  var content by remember { mutableStateOf("// Created via ShellPilot\n") }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = MaterialTheme.colorScheme.surface,
    tonalElevation = 0.dp,
    title = {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = path,
          onValueChange = { path = it },
          label = { Text("Relative path (sanitized)") },
          placeholder = { Text(pathHint, style = ShellCodeTextStyles.codeSnippet) },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("create_node_path_input"),
        )
        if (includeContentField) {
          OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("Initial content") },
            minLines = 3,
            maxLines = 6,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("create_node_content_input"),
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = { onConfirm(path, content) },
        enabled = path.isNotBlank(),
        modifier = Modifier.testTag("create_node_confirm_button"),
      ) {
        Text("Create", color = MaterialTheme.colorScheme.onSurface)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel", color = ShellTheme.colors.secondaryText)
      }
    },
  )
}
