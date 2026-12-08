package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SubdirectoryArrowLeft
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.ThemeBackdrop

@Composable
fun FileExplorerPane(
  project: ProjectContext,
  nodes: List<FileNode>,
  currentDirectory: String = "",
  explicitFolders: Set<String> = emptySet(),
  selectedPreview: WorkspaceFilePreview? = null,
  fileActionError: String? = null,
  onNavigateDirectory: (String) -> Unit = {},
  onNavigateUp: () -> Unit = {},
  onSelectFile: (FileNode) -> Unit,
  onClosePreview: () -> Unit = {},
  onCreateFile: (relativePath: String, content: String) -> Unit,
  onSaveFile: (relativePath: String, content: String) -> Unit = { _, _ -> },
  onCreateDir: (relativePath: String) -> Unit,
  onRenameFile: (oldRelativePath: String, newRelativePath: String) -> Unit = { _, _ -> },
  onDeleteFile: (relativePath: String) -> Unit = {},
  onClearError: () -> Unit = {},
  showCreateFileDialog: Boolean = false,
  onOpenCreateFileDialog: () -> Unit = {},
  onDismissCreateFileDialog: () -> Unit = {},
  showCreateDirDialog: Boolean = false,
  onOpenCreateDirDialog: () -> Unit = {},
  onDismissCreateDirDialog: () -> Unit = {},
  showTopHeaderBar: Boolean = false,
  modifier: Modifier = Modifier,
) {
  var localCreateFileDialog by remember { mutableStateOf(false) }
  var localCreateDirDialog by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }

  val effectiveCreateFileOpen = showCreateFileDialog || localCreateFileDialog
  val effectiveCreateDirOpen = showCreateDirDialog || localCreateDirDialog
  val openCreateFile = {
    if (showTopHeaderBar) localCreateFileDialog = true else onOpenCreateFileDialog()
  }
  val openCreateDir = {
    if (showTopHeaderBar) localCreateDirDialog = true else onOpenCreateDirDialog()
  }
  val dismissCreateFile = {
    localCreateFileDialog = false
    onDismissCreateFileDialog()
  }
  val dismissCreateDir = {
    localCreateDirDialog = false
    onDismissCreateDirDialog()
  }

  val normalizedCwd =
    remember(currentDirectory) {
      currentDirectory.trim().replace('\\', '/').trim('/').let { if (it == ".") "" else it }
    }

  val allWorkspaceNodes =
    remember(nodes, explicitFolders) {
      val byPath = linkedMapOf<String, FileNode>()
      nodes.forEach { node -> byPath[node.path] = node }
      explicitFolders.forEach { rawFolder ->
        val clean = rawFolder.trim().replace('\\', '/').trim('/')
        if (clean.isNotEmpty()) {
          val parts = clean.split('/').filter { it.isNotBlank() }
          for (i in 1..parts.size) {
            val ancestor = parts.take(i).joinToString("/")
            if (ancestor !in byPath) {
              byPath[ancestor] =
                FileNode(
                  path = ancestor,
                  name = parts[i - 1],
                  isDirectory = true,
                  depth = i - 1,
                  statusBadge = "A",
                  isExpanded = false,
                )
            }
          }
        }
      }
      byPath.values.toList()
    }

  val currentChildren =
    remember(allWorkspaceNodes, normalizedCwd) {
      val direct =
        if (normalizedCwd.isEmpty()) {
          allWorkspaceNodes.filter { !it.path.contains('/') }
        } else {
          val prefix = "$normalizedCwd/"
          allWorkspaceNodes.filter { node ->
            node.path.startsWith(prefix) && !node.path.removePrefix(prefix).contains('/')
          }
        }
      direct.sortedWith(compareBy<FileNode> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

  val autocompleteResults =
    remember(allWorkspaceNodes, searchQuery) {
      val query = searchQuery.trim()
      if (query.isEmpty()) {
        emptyList()
      } else {
        allWorkspaceNodes
          .mapNotNull { node ->
            val rank =
              when {
                node.name.equals(query, ignoreCase = true) -> 0
                node.name.startsWith(query, ignoreCase = true) -> 1
                node.name.contains(query, ignoreCase = true) -> 2
                node.path.contains(query, ignoreCase = true) -> 3
                else -> null
              }
            if (rank != null) rank to node else null
          }
          .sortedWith(
            compareBy<Pair<Int, FileNode>> { it.first }
              .thenBy { !it.second.isDirectory }
              .thenBy { it.second.path.length }
              .thenBy { it.second.path.lowercase() }
          )
          .map { it.second }
          .take(10)
      }
    }

  val activeTheme = ShellTheme.appTheme
  Box(modifier = modifier.fillMaxSize()) {
    ThemeBackdrop(
      scene = activeTheme.scene,
      theme = activeTheme,
      lowNoise = true,
      modifier = Modifier.fillMaxSize(),
    )
    Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
    if (showTopHeaderBar) {
      FilesBreadcrumbHeader(
        currentDirectory = normalizedCwd,
        onNavigateUp = onNavigateUp,
        onNavigateDirectory = onNavigateDirectory,
        onOpenCreateFile = openCreateFile,
        onOpenCreateDir = openCreateDir,
      )
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    }

    if (fileActionError != null) {
      Surface(
        color = ShellTheme.colors.diffRemovedBg,
        border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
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

    if (allWorkspaceNodes.isNotEmpty()) {
      CompactWorkspaceSearchBar(
        query = searchQuery,
        onQueryChange = { searchQuery = it },
        onClear = { searchQuery = "" },
      )

      if (autocompleteResults.isNotEmpty()) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = activeTheme.surfaceSolid.copy(alpha = 0.96f),
          border = BorderStroke(1.dp, activeTheme.border),
          tonalElevation = 0.dp,
          shadowElevation = 4.dp,
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 12.dp)
              .padding(bottom = 6.dp)
              .heightIn(max = 260.dp)
              .testTag("file_search_autocomplete"),
        ) {
          LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
            items(
              items = autocompleteResults,
              key = { "ac_${it.path}" },
            ) { match ->
              Row(
                modifier =
                  Modifier.fillMaxWidth()
                    .clickable {
                      searchQuery = ""
                      if (match.isDirectory) {
                        onNavigateDirectory(match.path)
                      } else {
                        onSelectFile(match)
                      }
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("autocomplete_item_${match.path}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Icon(
                  imageVector =
                    if (match.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                  contentDescription = null,
                  tint =
                    if (match.isDirectory) MaterialTheme.colorScheme.primary
                    else ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = match.name,
                    style =
                      ShellCodeTextStyles.codeSnippet.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = match.path,
                    style = MaterialTheme.typography.labelSmall,
                    color = ShellTheme.colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
              HorizontalDivider(
                thickness = 1.dp,
                color = ShellTheme.colors.border.copy(alpha = 0.4f),
              )
            }
          }
        }
      } else if (searchQuery.trim().isNotEmpty()) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = activeTheme.surfaceSolid.copy(alpha = 0.96f),
          border = BorderStroke(1.dp, activeTheme.border),
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 12.dp)
              .padding(bottom = 6.dp)
              .testTag("file_search_autocomplete_empty"),
        ) {
          Text(
            text = "No matching files or folders",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
    }

    if (allWorkspaceNodes.isEmpty() && normalizedCwd.isEmpty()) {
      EmptyFilesWorkspaceState(
        projectName = project.name,
        title = "Workspace is empty",
        subtitle = "Create a file or folder to get started, or ask the agent to generate files.",
        onCreateFile = openCreateFile,
        onCreateDir = openCreateDir,
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("files_empty_workspace_state"),
      )
    } else {
      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("file_explorer_list"),
        contentPadding = PaddingValues(top = 4.dp, bottom = 76.dp),
      ) {
        if (normalizedCwd.isNotEmpty()) {
          item(key = "__parent_up__", contentType = { "parent_up" }) {
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(min = 46.dp)
                  .clickable(onClick = onNavigateUp)
                  .padding(horizontal = 16.dp, vertical = 8.dp)
                  .testTag("file_parent_up_row"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.SubdirectoryArrowLeft,
                contentDescription = "Go up one folder",
                tint = ShellTheme.colors.secondaryText,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = "..",
                style = ShellCodeTextStyles.codeSnippet.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Parent folder",
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
            HorizontalDivider(
              thickness = 1.dp,
              color = ShellTheme.colors.border.copy(alpha = 0.5f),
            )
          }
        }

        if (currentChildren.isEmpty()) {
          item(key = "__empty_folder__", contentType = { "empty_folder" }) {
            EmptyFilesWorkspaceState(
              projectName = normalizedCwd,
              title = "This folder is empty",
              subtitle = "Add a file or subfolder inside '${normalizedCwd.substringAfterLast('/')}'.",
              onCreateFile = openCreateFile,
              onCreateDir = openCreateDir,
              modifier =
                Modifier.fillMaxWidth()
                  .padding(vertical = 48.dp)
                  .testTag("files_empty_folder_state"),
            )
          }
        } else {
          items(
            items = currentChildren,
            key = { it.path },
            contentType = { "file_node" },
          ) { node ->
            val isSelected = selectedPreview?.path == node.path
            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .testTag("file_node_${node.name}")
                  .clickable {
                    if (node.isDirectory) {
                      onNavigateDirectory(node.path)
                    } else {
                      onSelectFile(node)
                    }
                  }
                  .padding(horizontal = 16.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector =
                  if (node.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                contentDescription = null,
                tint =
                  when {
                    node.isDirectory -> activeTheme.folder
                    isSelected -> activeTheme.textPrimary
                    else -> ShellTheme.colors.secondaryText
                  },
                modifier = Modifier.size(20.dp),
              )

              Spacer(modifier = Modifier.width(12.dp))
              Text(
                text = node.name,
                style =
                  ShellCodeTextStyles.codeSnippet.copy(
                    fontWeight = if (node.isDirectory) FontWeight.Medium else FontWeight.Normal,
                  ),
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

              if (node.isDirectory) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                  contentDescription = null,
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(18.dp),
                )
              }
            }
            HorizontalDivider(
              thickness = 1.dp,
              color = ShellTheme.colors.border.copy(alpha = 0.45f),
            )
          }
        }
      }
    }
  }

  if (effectiveCreateFileOpen) {
    CreateNodeDialog(
      title = "Create File",
      cwd = normalizedCwd,
      pathHint = "index.ts",
      includeContentField = true,
      onConfirm = { inputPath, content ->
        dismissCreateFile()
        val resolved = resolveRelativeToCwd(normalizedCwd, inputPath)
        onCreateFile(resolved, content)
      },
      onDismiss = dismissCreateFile,
    )
  }

  if (effectiveCreateDirOpen) {
    CreateNodeDialog(
      title = "Create Folder",
      cwd = normalizedCwd,
      pathHint = "components",
      includeContentField = false,
      onConfirm = { inputPath, _ ->
        dismissCreateDir()
        val resolved = resolveRelativeToCwd(normalizedCwd, inputPath)
        onCreateDir(resolved)
      },
      onDismiss = dismissCreateDir,
    )
  }
  }
}

@Composable
fun FilesBreadcrumbHeader(
  currentDirectory: String,
  onNavigateUp: () -> Unit,
  onNavigateDirectory: (String) -> Unit,
  onOpenCreateFile: () -> Unit,
  onOpenCreateDir: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val segments =
    remember(currentDirectory) {
      currentDirectory.trim().trim('/').split('/').filter { it.isNotBlank() }
    }

  Row(
    modifier = modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(
      modifier = Modifier.weight(1f),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(
        onClick = onNavigateUp,
        enabled = segments.isNotEmpty(),
        modifier = Modifier.size(36.dp).testTag("files_back_button"),
      ) {
        Icon(
          imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
          contentDescription = "Navigate up",
          tint =
            if (segments.isNotEmpty()) MaterialTheme.colorScheme.onSurface
            else ShellTheme.colors.secondaryText.copy(alpha = 0.4f),
          modifier = Modifier.size(18.dp),
        )
      }

      Row(
        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          onClick = { onNavigateDirectory("") },
          shape = RoundedCornerShape(6.dp),
          color =
            if (segments.isEmpty()) ShellTheme.colors.surfaceSubtle
            else MaterialTheme.colorScheme.background,
          modifier = Modifier.testTag("breadcrumb_root"),
        ) {
          Text(
            text = "root",
            style = ShellCodeTextStyles.toolBadge,
            color =
              if (segments.isEmpty()) MaterialTheme.colorScheme.onSurface
              else ShellTheme.colors.secondaryText,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
          )
        }

        segments.forEachIndexed { idx, segment ->
          Text(
            text = "/",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.secondaryText,
            modifier = Modifier.padding(horizontal = 2.dp),
          )
          val targetPath = segments.take(idx + 1).joinToString("/")
          val isLast = idx == segments.lastIndex
          Surface(
            onClick = { onNavigateDirectory(targetPath) },
            shape = RoundedCornerShape(6.dp),
            color =
              if (isLast) ShellTheme.colors.surfaceSubtle
              else MaterialTheme.colorScheme.background,
            modifier = Modifier.testTag("breadcrumb_$targetPath"),
          ) {
            Text(
              text = segment,
              style = ShellCodeTextStyles.toolBadge,
              color =
                if (isLast) MaterialTheme.colorScheme.onSurface
                else ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            )
          }
        }
      }
    }

    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Surface(
        onClick = onOpenCreateFile,
        shape = CircleShape,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.heightIn(min = 32.dp).testTag("new_file_button"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = "New File",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = "File",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      Surface(
        onClick = onOpenCreateDir,
        shape = CircleShape,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.heightIn(min = 32.dp).testTag("new_dir_button"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.CreateNewFolder,
            contentDescription = "New Folder",
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = "Folder",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }
  }
}

@Composable
private fun CompactWorkspaceSearchBar(
  query: String,
  onQueryChange: (String) -> Unit,
  onClear: () -> Unit,
) {
  Box(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
  ) {
    Surface(
      shape = RoundedCornerShape(10.dp),
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      tonalElevation = 0.dp,
      shadowElevation = 0.dp,
      modifier = Modifier.fillMaxWidth().height(38.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Search,
          contentDescription = null,
          tint = ShellTheme.colors.secondaryText,
          modifier = Modifier.size(16.dp),
        )
        Box(
          modifier = Modifier.weight(1f),
          contentAlignment = Alignment.CenterStart,
        ) {
          if (query.isEmpty()) {
            Text(
              text = "Search files & folders...",
              style = ShellCodeTextStyles.codeSnippet,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle =
              ShellCodeTextStyles.codeSnippet.copy(
                color = MaterialTheme.colorScheme.onSurface,
              ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().testTag("file_search_input"),
          )
        }
        if (query.isNotEmpty()) {
          IconButton(
            onClick = onClear,
            modifier = Modifier.size(28.dp).testTag("clear_file_search_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Clear file search",
              tint = ShellTheme.colors.secondaryText,
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun EmptyFilesWorkspaceState(
  projectName: String,
  title: String,
  subtitle: String,
  onCreateFile: () -> Unit,
  onCreateDir: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.padding(horizontal = 28.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center,
  ) {
    Surface(
      shape = CircleShape,
      color = ShellTheme.colors.surfaceSubtle,
      border = BorderStroke(1.dp, ShellTheme.colors.border),
      modifier = Modifier.size(52.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = Icons.Outlined.FolderOpen,
          contentDescription = null,
          tint = ShellTheme.colors.secondaryText,
          modifier = Modifier.size(24.dp),
        )
      }
    }
    Spacer(modifier = Modifier.height(14.dp))
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = subtitle,
      style = MaterialTheme.typography.bodySmall,
      color = ShellTheme.colors.secondaryText,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(18.dp))
    Row(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      OutlinedButton(
        onClick = onCreateFile,
        shape = CircleShape,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = Modifier.testTag("empty_state_new_file_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.Add,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("+ File", style = MaterialTheme.typography.labelMedium)
      }
      OutlinedButton(
        onClick = onCreateDir,
        shape = CircleShape,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        modifier = Modifier.testTag("empty_state_new_dir_button"),
      ) {
        Icon(
          imageVector = Icons.Outlined.CreateNewFolder,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text("+ Folder", style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}

@Composable
private fun CreateNodeDialog(
  title: String,
  cwd: String,
  pathHint: String,
  includeContentField: Boolean,
  onConfirm: (path: String, content: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var path by remember { mutableStateOf("") }
  var content by remember { mutableStateOf("") }
  val locationLabel = if (cwd.isEmpty()) "root/" else "root/$cwd/"

  Dialog(
    onDismissRequest = onDismiss,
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
          text = title,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "In: $locationLabel",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
        OutlinedTextField(
          value = path,
          onValueChange = { path = it },
          label = { Text("Name or relative path") },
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
            label = { Text("Initial content (optional)") },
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
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          TextButton(onClick = onDismiss) {
            Text("Cancel", color = ShellTheme.colors.secondaryText)
          }
          Spacer(modifier = Modifier.width(8.dp))
          TextButton(
            onClick = { onConfirm(path, content) },
            enabled = path.isNotBlank(),
            modifier = Modifier.testTag("create_node_confirm_button"),
          ) {
            Text("Create", color = MaterialTheme.colorScheme.onSurface)
          }
        }
      }
    }
  }
}

internal fun resolveRelativeToCwd(cwd: String, inputPath: String): String {
  val cleanInput = inputPath.trim().replace('\\', '/').trim('/')
  val cleanCwd = cwd.trim().replace('\\', '/').trim('/')
  return when {
    cleanCwd.isEmpty() -> cleanInput
    cleanInput.isEmpty() -> cleanCwd
    else -> "$cleanCwd/$cleanInput"
  }
}
