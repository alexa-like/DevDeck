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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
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
import com.shellpilot.app.domain.model.RecentChatSummary
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.ThemeBackdrop

@Composable
fun SidebarDrawerContent(
  recentChats: List<RecentChatSummary>,
  activeProjectId: String,
  accountProfile: AccountProfile,
  onSelectChat: (projectId: String) -> Unit,
  onStartNewChat: () -> Unit,
  onOpenSettings: () -> Unit,
  onCloseDrawer: () -> Unit,
  onOpenThemes: () -> Unit = {},
  onOpenPagesSwitcher: () -> Unit = {},
  onOpenWorkspaceSwitcher: () -> Unit = onOpenSettings,
  filterTabs: List<String> = emptyList(),
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  var selectedTab by remember { mutableStateOf("All") }
  var overflowExpanded by remember { mutableStateOf(false) }

  val tabs =
    remember(filterTabs) {
      (listOf("All") + filterTabs.filter { it.isNotBlank() }).distinct()
    }
  val effectiveSelectedTab = if (selectedTab in tabs) selectedTab else "All"

  val filteredChats =
    remember(recentChats, effectiveSelectedTab) {
      if (effectiveSelectedTab == "All") {
        recentChats
      } else {
        recentChats.filter { chat ->
          chat.title.contains(effectiveSelectedTab, ignoreCase = true) ||
            chat.preview.contains(effectiveSelectedTab, ignoreCase = true) ||
            chat.projectId.contains(effectiveSelectedTab, ignoreCase = true)
        }
      }
    }

  val nowMs = remember(filteredChats) { System.currentTimeMillis() }
  val groupedChats =
    remember(filteredChats, nowMs) {
      val dayMs = 24L * 60L * 60L * 1000L
      val today = mutableListOf<RecentChatSummary>()
      val yesterday = mutableListOf<RecentChatSummary>()
      val older = mutableListOf<RecentChatSummary>()
      filteredChats.forEach { chat ->
        val age = (nowMs - chat.updatedAtMs).coerceAtLeast(0L)
        when {
          age < dayMs -> today += chat
          age < dayMs * 2L -> yesterday += chat
          else -> older += chat
        }
      }
      buildList {
        if (today.isNotEmpty()) add("Today" to today)
        if (yesterday.isNotEmpty()) add("Yesterday" to yesterday)
        if (older.isNotEmpty()) add("Older" to older)
      }
    }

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
        // Top Row: app name, + new chat, overflow menu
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
            IconButton(
              onClick = {
                onStartNewChat()
                onCloseDrawer()
              },
              modifier = Modifier.size(36.dp).testTag("sidebar_new_chat_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = stringResource(R.string.action_new_chat),
                tint = activeTheme.textPrimary,
                modifier = Modifier.size(19.dp),
              )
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

        // Horizontal filter tabs (All + active providers/workspaces)
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 14.dp, vertical = 6.dp)
              .testTag("sidebar_filter_tabs"),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          tabs.forEach { tab ->
            val selected = tab == effectiveSelectedTab
            Surface(
              onClick = { selectedTab = tab },
              shape = CircleShape,
              color = if (selected) activeTheme.accent.copy(alpha = 0.18f) else activeTheme.surface,
              border =
                BorderStroke(
                  1.dp,
                  if (selected) activeTheme.accent.copy(alpha = 0.55f) else activeTheme.border,
                ),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.testTag("sidebar_filter_tab_$tab"),
            ) {
              Text(
                text = tab,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) activeTheme.accent else activeTheme.textSecondary,
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
              )
            }
          }
        }

        HorizontalDivider(thickness = 1.dp, color = activeTheme.border.copy(alpha = 0.6f))

        // Grouped chat sections (Today, Yesterday, Older)
        LazyColumn(
          modifier = Modifier.weight(1f).fillMaxWidth().testTag("sidebar_chat_list"),
          contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 76.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          groupedChats.forEach { (sectionTitle, chats) ->
            item(key = "section_$sectionTitle", contentType = { "section_header" }) {
              Text(
                text = sectionTitle,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = activeTheme.textMuted,
                modifier =
                  Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("sidebar_section_$sectionTitle"),
              )
            }
            items(items = chats, key = { it.projectId }, contentType = { "chat_row" }) { chat ->
              val isSelected = chat.projectId == activeProjectId
              SidebarChatRow(
                chat = chat,
                isSelected = isSelected,
                relativeAge = formatRelativeAge(nowMs - chat.updatedAtMs),
                theme = activeTheme,
                onClick = {
                  onSelectChat(chat.projectId)
                  onCloseDrawer()
                },
              )
            }
          }

          if (groupedChats.isEmpty()) {
            item(key = "empty_recent_chats") {
              Text(
                text = "No matching conversations.",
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
private fun SidebarChatRow(
  chat: RecentChatSummary,
  isSelected: Boolean,
  relativeAge: String,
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
        .testTag("recent_chat_item_${chat.projectId}")
        .clickable(onClick = onClick),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.ChatBubbleOutline,
        contentDescription = null,
        tint = if (isSelected) theme.accent else theme.textMuted,
        modifier = Modifier.size(15.dp),
      )
      Text(
        text = chat.title,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (isSelected) theme.textPrimary else theme.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      Text(
        text = relativeAge,
        style = ShellCodeTextStyles.toolBadge,
        color = theme.textMuted,
        maxLines = 1,
      )
    }
  }
}

private fun formatRelativeAge(ageMs: Long): String {
  val safeMs = ageMs.coerceAtLeast(0L)
  val minutes = safeMs / 60_000L
  val hours = minutes / 60L
  val days = hours / 24L
  return when {
    minutes < 2L -> "now"
    minutes < 60L -> "${minutes}m"
    hours < 24L -> "${hours}h"
    days < 30L -> "${days}d"
    else -> "${days / 30L}mo"
  }
}
