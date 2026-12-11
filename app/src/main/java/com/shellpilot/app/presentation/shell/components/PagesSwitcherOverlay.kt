package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.WorkspaceTab
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.ui.theme.LocalIsDarkTheme
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellPilotTheme
import com.shellpilot.app.ui.theme.ShellTheme

enum class SwitcherPageId(
  val tagSuffix: String,
  val title: String,
  val targetTab: WorkspaceTab?,
) {
  CHAT("agent", "Chat", WorkspaceTab.AGENT),
  TERMINAL("terminal", "Terminal", WorkspaceTab.TERMINAL),
  FILES("files", "Files", WorkspaceTab.FILES),
  IDE("ide", "IDE", WorkspaceTab.IDE),
  GIT("git", "Git", WorkspaceTab.GIT),
  BROWSER("browser", "Browser", WorkspaceTab.BROWSER),
  NOTES("notes", "Notes", WorkspaceTab.NOTES),
  PRIVATE_SPACE("private_space", "Private Space", null),
  TEAMS("teams", "Teams", null),
}

@Composable
fun PagesSwitcherOverlay(
  uiState: MainUiState,
  pageOrder: List<SwitcherPageId>,
  onReorderPages: (List<SwitcherPageId>) -> Unit,
  onSelectActiveTab: (WorkspaceTab) -> Unit,
  onUnavailablePageClick: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var isGridView by remember { mutableStateOf(true) }
  var draggedPage by remember { mutableStateOf<SwitcherPageId?>(null) }
  var dragAccumX by remember { mutableFloatStateOf(0f) }
  var dragAccumY by remember { mutableFloatStateOf(0f) }
  val isDark = LocalIsDarkTheme.current

  val backdropBrush =
    if (isDark) {
      Brush.verticalGradient(
        colors = listOf(Color(0xFA0B0E14), Color(0xFA111622), Color(0xFA0B0E14)),
      )
    } else {
      Brush.verticalGradient(
        colors = listOf(Color(0xFAF8FAFC), Color(0xFAF1F5F9)),
      )
    }

  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(backdropBrush)
        .statusBarsPadding()
        .navigationBarsPadding()
        .testTag("pages_switcher_overlay"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Header
      Row(
        modifier =
          Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.pages_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onBackground,
          )
          Spacer(modifier = Modifier.height(2.dp))
          Text(
            text = "${uiState.activeProject.name} · ${stringResource(R.string.pages_subtitle)}",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          IconButton(
            onClick = { isGridView = true },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("pages_view_grid_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.GridView,
              contentDescription = "Grid view",
              tint =
                if (isGridView) MaterialTheme.colorScheme.onBackground
                else ShellTheme.colors.secondaryText,
            )
          }

          IconButton(
            onClick = { isGridView = false },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("pages_view_list_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ViewList,
              contentDescription = "List view",
              tint =
                if (!isGridView) MaterialTheme.colorScheme.onBackground
                else ShellTheme.colors.secondaryText,
            )
          }

          IconButton(
            onClick = onClose,
            modifier =
              Modifier.minimumInteractiveComponentSize().testTag("pages_switcher_close_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_close_pages_switcher),
              tint = MaterialTheme.colorScheme.onBackground,
            )
          }
        }
      }

      LazyVerticalGrid(
        columns = GridCells.Fixed(if (isGridView) 2 else 1),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("pages_switcher_grid"),
      ) {
        itemsIndexed(
          items = pageOrder,
          key = { _, item -> item.name },
        ) { index, page ->
          val isDragging = draggedPage == page
          val scale by animateFloatAsState(
            targetValue = if (isDragging) 1.03f else 1f,
            label = "page_card_scale",
          )

          PagePreviewCard(
            page = page,
            uiState = uiState,
            isGridView = isGridView,
            isDragging = isDragging,
            onClick = {
              if (page.targetTab != null) {
                onSelectActiveTab(page.targetTab)
              } else {
                onUnavailablePageClick()
              }
            },
            modifier =
              Modifier.zIndex(if (isDragging) 1f else 0f)
                .graphicsLayer {
                  scaleX = scale
                  scaleY = scale
                }
                .pointerInput(page, pageOrder, isGridView) {
                  detectDragGesturesAfterLongPress(
                    onDragStart = {
                      draggedPage = page
                      dragAccumX = 0f
                      dragAccumY = 0f
                    },
                    onDragEnd = {
                      draggedPage = null
                      dragAccumX = 0f
                      dragAccumY = 0f
                    },
                    onDragCancel = {
                      draggedPage = null
                      dragAccumX = 0f
                      dragAccumY = 0f
                    },
                    onDrag = { change, dragAmount ->
                      change.consume()
                      dragAccumX += dragAmount.x
                      dragAccumY += dragAmount.y
                      val currentIndex = pageOrder.indexOf(page)
                      if (currentIndex < 0) return@detectDragGesturesAfterLongPress

                      val stepThreshold = 90f
                      var targetIndex = currentIndex
                      if (isGridView) {
                        if (dragAccumX > stepThreshold) {
                          targetIndex += 1
                          dragAccumX = 0f
                        } else if (dragAccumX < -stepThreshold) {
                          targetIndex -= 1
                          dragAccumX = 0f
                        } else if (dragAccumY > stepThreshold) {
                          targetIndex += 2
                          dragAccumY = 0f
                        } else if (dragAccumY < -stepThreshold) {
                          targetIndex -= 2
                          dragAccumY = 0f
                        }
                      } else {
                        if (dragAccumY > stepThreshold) {
                          targetIndex += 1
                          dragAccumY = 0f
                        } else if (dragAccumY < -stepThreshold) {
                          targetIndex -= 1
                          dragAccumY = 0f
                        }
                      }

                      if (targetIndex != currentIndex && targetIndex in pageOrder.indices) {
                        val updated = pageOrder.toMutableList()
                        val moved = updated.removeAt(currentIndex)
                        updated.add(targetIndex, moved)
                        onReorderPages(updated)
                      }
                    },
                  )
                },
          )
        }
      }
    }
  }
}

@Composable
private fun PagePreviewCard(
  page: SwitcherPageId,
  uiState: MainUiState,
  isGridView: Boolean,
  isDragging: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isAvailable = page.targetTab != null
  val isActive = page.targetTab != null && page.targetTab == uiState.activeTab
  val icon: ImageVector =
    when (page) {
      SwitcherPageId.CHAT -> Icons.AutoMirrored.Outlined.Chat
      SwitcherPageId.TERMINAL -> Icons.Outlined.Terminal
      SwitcherPageId.FILES -> Icons.Outlined.Folder
      SwitcherPageId.IDE -> Icons.Outlined.Code
      SwitcherPageId.GIT -> Icons.AutoMirrored.Outlined.CallSplit
      SwitcherPageId.BROWSER -> Icons.Outlined.Language
      SwitcherPageId.NOTES -> Icons.Outlined.Description
      SwitcherPageId.PRIVATE_SPACE -> Icons.Outlined.Lock
      SwitcherPageId.TEAMS -> Icons.Outlined.Groups
    }

  val borderColor =
    when {
      isDragging -> MaterialTheme.colorScheme.primary
      isActive -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
      else -> ShellTheme.colors.border
    }

  val cardHeight = if (isGridView) 132.dp else 98.dp

  Surface(
    shape = RoundedCornerShape(16.dp),
    color =
      if (isAvailable) MaterialTheme.colorScheme.surface
      else ShellTheme.colors.surfaceSubtle.copy(alpha = 0.65f),
    border = BorderStroke(if (isActive || isDragging) 1.5.dp else 1.dp, borderColor),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      modifier
        .fillMaxWidth()
        .height(cardHeight)
        .alpha(if (isAvailable) 1f else 0.56f)
        .clip(RoundedCornerShape(16.dp))
        .clickable(onClick = onClick)
        .testTag("page_card_${page.tagSuffix}"),
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(if (isGridView) 10.dp else 14.dp),
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // Card Header
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Box(
            modifier =
              Modifier.size(28.dp)
                .clip(CircleShape)
                .background(
                  if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                  else ShellTheme.colors.surfaceSubtle,
                ),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint =
                if (isActive) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.size(16.dp),
            )
          }

          Text(
            text = page.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        if (isActive) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
          ) {
            Text(
              text = "ACTIVE",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
          }
        } else if (!isAvailable) {
          Surface(
            shape = CircleShape,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
          ) {
            Text(
              text = "SOON",
              style = ShellCodeTextStyles.toolBadge,
              color = ShellTheme.colors.secondaryText,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
          }
        }
      }

      // Mini Live Preview Body
      PageCardPreviewBody(
        page = page,
        uiState = uiState,
        isGridView = isGridView,
      )
    }
  }
}

@Composable
private fun PageCardPreviewBody(
  page: SwitcherPageId,
  uiState: MainUiState,
  isGridView: Boolean,
) {
  when (page) {
    SwitcherPageId.CHAT -> {
      val realMessages =
        uiState.messages.filterNot {
          it.id.startsWith("welcome-") || it.id.startsWith("ready-")
        }
      val previewLine =
        realMessages.lastOrNull()?.body?.replace('\n', ' ')?.trim()
          ?: "How can I help you today?"
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "${uiState.activeProject.name} / ${uiState.activeProject.branch}",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = previewLine,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (isGridView) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          )
        }
      }
    }

    SwitcherPageId.TERMINAL -> {
      val sessionLabel =
        when {
          uiState.isPtyActive -> "PTY Session Active"
          uiState.prootEnvironment.isRootfsReady -> "Ubuntu PRoot Ready"
          else -> uiState.sandboxConnectionState.name
        }
      val lastLine =
        uiState.terminalLines.lastOrNull()?.text?.trim()?.ifBlank { "$ ready" } ?: "$ ready"
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = sessionLabel,
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (uiState.isPtyActive || uiState.prootEnvironment.isRootfsReady) {
              ShellTheme.colors.diffAddedText
            } else {
              ShellTheme.colors.secondaryText
            },
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = lastLine,
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (isGridView) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          )
        }
      }
    }

    SwitcherPageId.FILES -> {
      val topNames =
        uiState.fileNodes
          .take(3)
          .joinToString(", ") { it.name }
          .ifBlank { "Workspace files" }
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = uiState.activeProject.name,
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.diffAddedText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text =
              if (uiState.fileNodes.isNotEmpty()) "${uiState.fileNodes.size} items · $topNames"
              else "Open directory explorer",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (isGridView) 2 else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
          )
        }
      }
    }

    SwitcherPageId.IDE -> {
      val latest = uiState.recentIdeFiles.firstOrNull()
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text =
            if (uiState.recentIdeFiles.isNotEmpty()) "${uiState.recentIdeFiles.size}/5 recent files"
            else "Code Editor",
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (latest != null) ShellTheme.colors.diffAddedText
            else ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = latest?.path ?: "Open file in syntax editor",
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          )
        }
      }
    }

    SwitcherPageId.GIT -> {
      val git = uiState.gitSyncState
      val statusLabel =
        if (git.isGitRepoInitialized) {
          "${git.branch} · ${git.changes.size} change(s)"
        } else {
          git.boundRepoFullName ?: "${uiState.activeProject.name} · Git"
        }
      val detailLine =
        git.changes.firstOrNull()?.path
          ?: git.commits.firstOrNull()?.message
          ?: if (git.isGitRepoInitialized) "Clean working tree" else "Initialize or pull repo"
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = statusLabel,
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (git.changes.isNotEmpty()) MaterialTheme.colorScheme.primary
            else ShellTheme.colors.diffAddedText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = detailLine,
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          )
        }
      }
    }

    SwitcherPageId.BROWSER -> {
      val tabCount = uiState.browserState.tabs.size
      val tabLabel = uiState.browserState.pageTitle.ifBlank { "New Tab" }
      val urlLabel =
        if (uiState.browserState.isNewTabPage) "Search or enter URL"
        else uiState.browserState.currentUrl
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "Shared · $tabCount ${if (tabCount == 1) "tab" else "tabs"} · $tabLabel",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = urlLabel,
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          )
        }
      }
    }

    SwitcherPageId.NOTES -> {
      val latestNote = uiState.notes.firstOrNull()
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text =
            if (latestNote != null) "Shared · ${uiState.notes.size} notes · ${latestNote.topic}"
            else "Shared Notepad",
          style = ShellCodeTextStyles.toolBadge,
          color =
            if (latestNote != null) MaterialTheme.colorScheme.primary
            else ShellTheme.colors.secondaryText,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = ShellTheme.colors.surfaceSubtle,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = latestNote?.title?.ifBlank { "Untitled Note" } ?: "Write formatted notes & topics",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
          )
        }
      }
    }

    SwitcherPageId.PRIVATE_SPACE,
    SwitcherPageId.TEAMS -> {
      Text(
        text =
          if (page == SwitcherPageId.PRIVATE_SPACE) "Encrypted isolated vault"
          else "Shared sessions & review",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Preview(showBackground = true, widthDp = 412, heightDp = 915)
@Composable
private fun PagesSwitcherOverlayPreview() {
  val previewProject =
    ProjectContext(
      id = "proj-api",
      name = "edge-gateway-ts",
      branch = "main",
      sandboxImage = "ubuntu:24.04",
      remotePath = "/root/projects/proj-api",
    )
  ShellPilotTheme(darkTheme = true) {
    PagesSwitcherOverlay(
      uiState =
        MainUiState(
          activeProject = previewProject,
          projects = listOf(previewProject),
        ),
      pageOrder = SwitcherPageId.entries.toList(),
      onReorderPages = {},
      onSelectActiveTab = {},
      onUnavailablePageClick = {},
      onClose = {},
    )
  }
}
