package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RecentEditorFile
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun IdeWorkspacePane(
  project: ProjectContext,
  selectedPreview: WorkspaceFilePreview?,
  recentFiles: List<RecentEditorFile>,
  workspaceNodes: List<FileNode>,
  onOpenDrawer: () -> Unit,
  onSelectFilePath: (String) -> Unit,
  onCloseFilePreview: () -> Unit,
  onOpenFilesExplorer: () -> Unit,
  onCreateFile: (relativePath: String, content: String) -> Unit,
  onSaveFile: (relativePath: String, content: String) -> Unit,
  onRenameFile: (oldPath: String, newPath: String) -> Unit,
  onDeleteFile: (relativePath: String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var isCreateDialogOpen by remember { mutableStateOf(false) }

  if (selectedPreview != null) {
    FileEditorScreen(
      preview = selectedPreview,
      recentFiles = recentFiles,
      onSelectRecentFile = onSelectFilePath,
      onBack = onCloseFilePreview,
      onSaveFile = onSaveFile,
      onRenameFile = onRenameFile,
      onDeleteFile = onDeleteFile,
      applyWindowInsets = true,
      modifier = modifier.testTag("ide_workspace_pane"),
    )
    return
  }

  val fileItems = remember(workspaceNodes) { workspaceNodes.filter { !it.isDirectory } }
  val activeTheme = ShellTheme.appTheme

  Surface(
    color = MaterialTheme.colorScheme.background,
    modifier =
      modifier
        .fillMaxSize()
        .statusBarsPadding()
        .navigationBarsPadding()
        .testTag("ide_workspace_pane"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Top IDE Header
      Surface(
        color = activeTheme.surfaceSolid,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 52.dp)
              .padding(horizontal = 8.dp, vertical = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
          ) {
            IconButton(
              onClick = onOpenDrawer,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("ide_drawer_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Menu,
                contentDescription = stringResource(R.string.cd_open_drawer),
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "IDE · ${project.name}",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text =
                  if (recentFiles.isNotEmpty()) "${recentFiles.size}/5 recent files saved"
                  else "Pick a file or create one to start editing",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }

          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            OutlinedButton(
              onClick = onOpenFilesExplorer,
              shape = CircleShape,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              modifier = Modifier.heightIn(min = 40.dp).testTag("ide_browse_files_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Files", style = MaterialTheme.typography.labelMedium)
            }

            IconButton(
              onClick = { isCreateDialogOpen = true },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("ide_new_file_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = "New IDE file",
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      if (recentFiles.isEmpty() && fileItems.isEmpty()) {
        Box(
          modifier = Modifier.weight(1f).fillMaxWidth().padding(28.dp),
          contentAlignment = Alignment.Center,
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              shape = CircleShape,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.size(56.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Outlined.Code,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(26.dp),
                )
              }
            }
            Text(
              text = "No files open in IDE",
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                "Any file you open from Files stays pinned here (last 5 opened) so returning to IDE resumes your work automatically.",
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Button(
                onClick = { isCreateDialogOpen = true },
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("ide_empty_new_file_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Add,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("New File")
              }
              OutlinedButton(
                onClick = onOpenFilesExplorer,
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp),
              ) {
                Text("Open Files")
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.weight(1f).fillMaxWidth(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (recentFiles.isNotEmpty()) {
            item(key = "header_recent") {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.History,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "RECENT FILES (LAST ${recentFiles.size} / 5)",
                  style = ShellCodeTextStyles.toolBadge,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }

            items(items = recentFiles, key = { "rec_${it.path}" }) { recent ->
              IdeFileLaunchRow(
                path = recent.path,
                badge = "RECENT",
                onClick = { onSelectFilePath(recent.path) },
                testTag = "ide_launcher_recent_${recent.path}",
              )
            }
          }

          if (fileItems.isNotEmpty()) {
            item(key = "header_workspace") {
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = "WORKSPACE FILES (${fileItems.size})",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
              )
            }

            items(items = fileItems, key = { "ws_${it.path}" }) { node ->
              IdeFileLaunchRow(
                path = node.path,
                badge = node.statusBadge,
                onClick = { onSelectFilePath(node.path) },
                testTag = "ide_launcher_file_${node.path}",
              )
            }
          }
        }
      }
    }
  }

  if (isCreateDialogOpen) {
    var pathInput by remember { mutableStateOf("") }
    var contentInput by remember { mutableStateOf("") }
    Dialog(
      onDismissRequest = { isCreateDialogOpen = false },
      properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(20.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Create Workspace File",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          OutlinedTextField(
            value = pathInput,
            onValueChange = { pathInput = it },
            label = { Text("Relative file path") },
            placeholder = { Text("src/index.ts", style = ShellCodeTextStyles.codeSnippet) },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("ide_create_path_input"),
          )
          OutlinedTextField(
            value = contentInput,
            onValueChange = { contentInput = it },
            label = { Text("Initial code (optional)") },
            minLines = 3,
            maxLines = 6,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.fillMaxWidth().testTag("ide_create_content_input"),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            TextButton(onClick = { isCreateDialogOpen = false }) {
              Text("Cancel", color = ShellTheme.colors.secondaryText)
            }
            Spacer(modifier = Modifier.width(8.dp))
            TextButton(
              onClick = {
                val clean = pathInput.trim().trim('/')
                if (clean.isNotEmpty()) {
                  isCreateDialogOpen = false
                  onCreateFile(clean, contentInput)
                }
              },
              enabled = pathInput.isNotBlank(),
              modifier = Modifier.testTag("ide_create_confirm_button"),
            ) {
              Text("Create", color = MaterialTheme.colorScheme.onSurface)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun IdeFileLaunchRow(
  path: String,
  badge: String?,
  onClick: () -> Unit,
  testTag: String,
) {
  val fileName = path.substringAfterLast('/')
  val parent = if ('/' in path) path.substringBeforeLast('/') else "root"
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier =
      Modifier.fillMaxWidth()
        .heightIn(min = 52.dp)
        .clickable(onClick = onClick)
        .testTag(testTag),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.Description,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = fileName,
          style = ShellCodeTextStyles.codeSnippet.copy(fontWeight = FontWeight.SemiBold),
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = parent,
          style = MaterialTheme.typography.labelSmall,
          color = ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      if (!badge.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
        ) {
          Text(
            text = badge,
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }
    }
  }
}
