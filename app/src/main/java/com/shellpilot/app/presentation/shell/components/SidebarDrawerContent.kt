package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AccountProfile
import com.shellpilot.app.domain.model.RecentChatSummary
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun SidebarDrawerContent(
  recentChats: List<RecentChatSummary>,
  activeProjectId: String,
  accountProfile: AccountProfile,
  onSelectChat: (projectId: String) -> Unit,
  onStartNewChat: () -> Unit,
  onOpenSettings: () -> Unit,
  onCloseDrawer: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var searchQuery by remember { mutableStateOf("") }

  val filteredChats =
    remember(recentChats, searchQuery) {
      val q = searchQuery.trim()
      if (q.isEmpty()) recentChats
      else {
        recentChats.filter { chat ->
          chat.title.contains(q, ignoreCase = true) ||
            chat.preview.contains(q, ignoreCase = true)
        }
      }
    }

  ModalDrawerSheet(
    drawerContainerColor = MaterialTheme.colorScheme.surface,
    drawerContentColor = MaterialTheme.colorScheme.onSurface,
    drawerTonalElevation = 0.dp,
    modifier = modifier.widthIn(max = 312.dp).fillMaxHeight().testTag("sidebar_drawer"),
  ) {
    Column(
      modifier = Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding(),
    ) {
      // Header + New Chat button
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.History,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(17.dp),
          )
          Text(
            text = stringResource(R.string.sidebar_recent_chats),
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          OutlinedButton(
            onClick = onStartNewChat,
            shape = MaterialTheme.shapes.extraSmall,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
            modifier = Modifier.heightIn(min = 48.dp).testTag("sidebar_new_chat_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.AddComment,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.action_new_chat), style = MaterialTheme.typography.labelSmall)
          }
          IconButton(
            onClick = onCloseDrawer,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("sidebar_close_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_close_drawer),
            )
          }
        }
      }

      // Search input for Recent Chats
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = {
          Text(
            text = stringResource(R.string.sidebar_search_hint),
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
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
                contentDescription = "Clear search",
                modifier = Modifier.size(15.dp),
              )
            }
          }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall,
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = ShellTheme.colors.border,
            focusedContainerColor = ShellTheme.colors.surfaceSubtle,
            unfocusedContainerColor = ShellTheme.colors.surfaceSubtle,
          ),
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .testTag("sidebar_chat_search_input"),
      )

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      // Recent Chats History List (virtualized & optimized)
      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("sidebar_recent_chats_list"),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (filteredChats.isEmpty()) {
          item {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.ChatBubbleOutline,
                  contentDescription = null,
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(20.dp),
                )
                Text(
                  text =
                    if (searchQuery.isBlank()) "No recent chats yet"
                    else "No chats match \"$searchQuery\"",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
          }
        } else {
          items(filteredChats, key = { it.projectId }, contentType = { "recent_chat" }) { chat ->
            val isActive = chat.projectId == activeProjectId
            Surface(
              shape = MaterialTheme.shapes.small,
              color =
                if (isActive) ShellTheme.colors.surfaceSubtle
                else MaterialTheme.colorScheme.surface,
              border =
                BorderStroke(
                  1.dp,
                  if (isActive) MaterialTheme.colorScheme.primary
                  else ShellTheme.colors.border,
                ),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.fillMaxWidth()
                  .heightIn(min = 50.dp)
                  .testTag("recent_chat_item_${chat.projectId}")
                  .clickable { onSelectChat(chat.projectId) },
            ) {
              Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = chat.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = "${chat.messageCount}",
                    style = ShellCodeTextStyles.toolBadge,
                    color =
                      if (isActive) MaterialTheme.colorScheme.primary
                      else ShellTheme.colors.secondaryText,
                  )
                }
                Text(
                  text = chat.preview,
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }

      // Pinned bottom Settings button
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      Surface(
        color = ShellTheme.colors.surfaceSubtle,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 54.dp)
            .testTag("sidebar_settings_button")
            .clickable(onClick = onOpenSettings),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
          ) {
            Surface(
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primary,
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.size(32.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Text(
                  text = accountProfile.username.take(1).uppercase(),
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = stringResource(R.string.action_settings),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${accountProfile.username} · Providers, Sandbox & Security",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          Icon(
            imageVector = Icons.Outlined.Settings,
            contentDescription = stringResource(R.string.action_settings),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
          )
        }
      }
    }
  }
}
