package com.shellpilot.app.presentation.shell.components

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.ThemeBackdrop

@Composable
fun SidebarDrawerContent(
  projects: List<ProjectContext>,
  activeProjectId: String,
  accountProfile: AccountProfile,
  onSelectWorkspace: (ProjectContext) -> Unit,
  onCreateWorkspace: () -> Unit,
  onOpenSettings: () -> Unit,
  onCloseDrawer: () -> Unit,
  onOpenThemes: () -> Unit = {},
  onOpenPagesSwitcher: () -> Unit = {},
  onOpenWorkspaceSwitcher: () -> Unit = onOpenSettings,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  var overflowExpanded by remember { mutableStateOf(false) }

  Surface(
    color = Color.Transparent,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.widthIn(max = 312.dp).fillMaxHeight().testTag("sidebar_drawer"),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      ThemeBackdrop(
        scene = activeTheme.scene,
        theme = activeTheme,
        lowNoise = true,
        modifier = Modifier.fillMaxSize(),
      )
      Box(
        modifier =
          Modifier.fillMaxSize()
            .background(activeTheme.surfaceSolid.copy(alpha = 0.82f)),
      )

      Column(
        modifier =
          Modifier.fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding(),
      ) {
        // Workspace creation belongs to the sidebar; conversations are created in Agent.
        Row(
          modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = activeTheme.textPrimary,
            maxLines = 1,
          )
          Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
              onClick = {
                onCreateWorkspace()
                onCloseDrawer()
              },
              shape = CircleShape,
              color = activeTheme.accent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, activeTheme.accent.copy(alpha = 0.45f)),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.heightIn(min = 36.dp).testTag("sidebar_new_workspace_button"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Add,
                  contentDescription = null,
                  tint = activeTheme.accent,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = "New Workspace",
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = activeTheme.accent,
                  maxLines = 1,
                )
              }
            }
            Box {
              IconButton(
                onClick = { overflowExpanded = true },
                modifier = Modifier.size(36.dp).testTag("sidebar_overflow_menu_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.MoreVert,
                  contentDescription = "Drawer options",
                  tint = activeTheme.textSecondary,
                  modifier = Modifier.size(18.dp),
                )
              }
              DropdownMenu(
                expanded = overflowExpanded,
                onDismissRequest = { overflowExpanded = false },
              ) {
                DropdownMenuItem(
                  text = { Text("Themes") },
                  onClick = {
                    overflowExpanded = false
                    onCloseDrawer()
                    onOpenThemes()
                  },
                )
                DropdownMenuItem(
                  text = { Text("Pages") },
                  onClick = {
                    overflowExpanded = false
                    onCloseDrawer()
                    onOpenPagesSwitcher()
                  },
                )
                DropdownMenuItem(
                  text = { Text("Settings") },
                  onClick = {
                    overflowExpanded = false
                    onCloseDrawer()
                    onOpenSettings()
                  },
                )
              }
            }
          }
        }

        HorizontalDivider(thickness = 1.dp, color = activeTheme.border.copy(alpha = 0.6f))

        LazyColumn(
          modifier = Modifier.weight(1f).fillMaxWidth().testTag("sidebar_workspace_list"),
          contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 12.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          items(items = projects, key = { it.id }, contentType = { "workspace_row" }) { project ->
              val isSelected = project.id == activeProjectId
              SidebarWorkspaceRow(
                project = project,
                isSelected = isSelected,
                theme = activeTheme,
                onClick = {
                  onSelectWorkspace(project)
                  onCloseDrawer()
                },
              )
          }

          if (projects.isEmpty()) {
            item(key = "empty_workspaces") {
              Text(
                text = "No workspaces yet.",
                style = MaterialTheme.typography.bodySmall,
                color = activeTheme.textMuted,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
              )
            }
          }
        }

        HorizontalDivider(thickness = 1.dp, color = activeTheme.border.copy(alpha = 0.7f))

        // Bottom utility bar: Settings, Themes palette, Pages/tools grid, workspace/account switcher
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .padding(horizontal = 10.dp, vertical = 8.dp)
              .testTag("sidebar_utility_bar"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          IconButton(
            onClick = {
              onCloseDrawer()
              onOpenSettings()
            },
            modifier = Modifier.size(36.dp).testTag("sidebar_settings_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = "Settings",
              tint = activeTheme.textSecondary,
              modifier = Modifier.size(18.dp),
            )
          }

          IconButton(
            onClick = {
              onCloseDrawer()
              onOpenThemes()
            },
            modifier = Modifier.size(36.dp).testTag("sidebar_themes_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Palette,
              contentDescription = "Themes",
              tint = activeTheme.textSecondary,
              modifier = Modifier.size(18.dp),
            )
          }

          IconButton(
            onClick = {
              onCloseDrawer()
              onOpenPagesSwitcher()
            },
            modifier = Modifier.size(36.dp).testTag("sidebar_pages_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.GridView,
              contentDescription = "Pages switcher",
              tint = activeTheme.textSecondary,
              modifier = Modifier.size(18.dp),
            )
          }

          Spacer(modifier = Modifier.weight(1f))

          Surface(
            onClick = {
              onCloseDrawer()
              onOpenWorkspaceSwitcher()
            },
            shape = CircleShape,
            color = activeTheme.surface,
            border = BorderStroke(1.dp, activeTheme.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.testTag("sidebar_account_workspace_button"),
          ) {
            Row(
              modifier = Modifier.padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Box(
                modifier =
                  Modifier.size(22.dp)
                    .clip(CircleShape)
                    .background(activeTheme.accent),
                contentAlignment = Alignment.Center,
              ) {
                Text(
                  text = accountProfile.username.trim().take(1).uppercase().ifBlank { "O" },
                  style = ShellCodeTextStyles.toolBadge,
                  fontWeight = FontWeight.Bold,
                  color = activeTheme.canvas,
                )
              }
              Text(
                text = accountProfile.username.ifBlank { "Operator" },
                style = MaterialTheme.typography.labelSmall,
                color = activeTheme.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SidebarWorkspaceRow(
  project: ProjectContext,
  isSelected: Boolean,
  theme: AppThemeSpec,
  onClick: () -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = if (isSelected) theme.accent.copy(alpha = 0.14f) else Color.Transparent,
    border =
      if (isSelected) BorderStroke(1.dp, theme.accent.copy(alpha = 0.4f))
      else null,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth()
        .testTag("sidebar_workspace_item_${project.id}")
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.FolderOpen,
        contentDescription = null,
        tint = if (isSelected) theme.accent else theme.textMuted,
        modifier = Modifier.size(15.dp),
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = project.name,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
          color = if (isSelected) theme.textPrimary else theme.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = project.branch,
          style = ShellCodeTextStyles.toolBadge,
          color = theme.textMuted,
          maxLines = 1,
        )
      }
    }
  }
}
