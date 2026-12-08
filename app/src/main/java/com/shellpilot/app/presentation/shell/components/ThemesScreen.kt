package com.shellpilot.app.presentation.shell.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import com.shellpilot.app.ui.theme.THEMES
import com.shellpilot.app.ui.theme.ThemeBackdrop
import com.shellpilot.app.ui.theme.ThemeScene
import com.shellpilot.app.ui.theme.findThemeById

@Composable
fun ThemesScreen(
  activeThemeId: String,
  onPreviewTheme: (String) -> Unit,
  onDone: () -> Unit,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val activeTheme = remember(activeThemeId) { findThemeById(activeThemeId) }
  var isSearchVisible by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }

  BackHandler { onCancel() }

  val filteredThemes =
    remember(searchQuery) {
      val q = searchQuery.trim()
      if (q.isEmpty()) THEMES
      else THEMES.filter { it.name.contains(q, ignoreCase = true) || it.mode.contains(q, ignoreCase = true) }
    }
  val lightThemes = remember(filteredThemes) { filteredThemes.filter { it.mode == "light" } }
  val darkThemes = remember(filteredThemes) { filteredThemes.filter { it.mode == "dark" } }

  Box(modifier = modifier.fillMaxSize().testTag("themes_picker_screen")) {
    ThemeBackdrop(
      scene = activeTheme.scene,
      theme = activeTheme,
      lowNoise = true,
    )

    Column(
      modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
    ) {
      // Sticky Header
      Surface(
        color = activeTheme.surfaceSolid.copy(alpha = 0.92f),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.weight(1f),
            ) {
              IconButton(
                onClick = onCancel,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("themes_back_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                  contentDescription = "Cancel theme changes",
                  tint = activeTheme.textPrimary,
                )
              }
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Themes",
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = activeTheme.textPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "Tap to preview live",
                  style = MaterialTheme.typography.labelSmall,
                  color = activeTheme.textSecondary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = {
                  isSearchVisible = !isSearchVisible
                  if (!isSearchVisible) searchQuery = ""
                },
                modifier = Modifier.minimumInteractiveComponentSize().testTag("themes_search_toggle"),
              ) {
                Icon(
                  imageVector = if (isSearchVisible) Icons.Outlined.Close else Icons.Outlined.Search,
                  contentDescription = "Filter themes",
                  tint = activeTheme.textPrimary,
                )
              }

              TextButton(
                onClick = onDone,
                modifier = Modifier.testTag("themes_done_button"),
              ) {
                Text(
                  text = "Done",
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                  color = activeTheme.accent,
                )
              }
            }
          }

          if (isSearchVisible) {
            Box(
              modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = activeTheme.surfaceSolid,
                border = BorderStroke(1.dp, activeTheme.border),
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
                    tint = activeTheme.textMuted,
                    modifier = Modifier.size(16.dp),
                  )
                  Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                      Text(
                        text = "Filter themes...",
                        style = ShellCodeTextStyles.codeSnippet,
                        color = activeTheme.textMuted,
                      )
                    }
                    BasicTextField(
                      value = searchQuery,
                      onValueChange = { searchQuery = it },
                      singleLine = true,
                      textStyle = ShellCodeTextStyles.codeSnippet.copy(color = activeTheme.textPrimary),
                      cursorBrush = SolidColor(activeTheme.accent),
                      modifier = Modifier.fillMaxWidth().testTag("themes_search_input"),
                    )
                  }
                }
              }
            }
          }
          HorizontalDivider(thickness = 1.dp, color = activeTheme.border)
        }
      }

      LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 84.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.weight(1f).fillMaxWidth().testTag("themes_grid"),
      ) {
        if (lightThemes.isNotEmpty()) {
          item(span = { GridItemSpan(2) }, key = "header_light") {
            ThemeSectionTitle(title = "Light theme", color = activeTheme.textSecondary)
          }
          items(lightThemes, key = { it.id }) { theme ->
            ThemePreviewCard(
              theme = theme,
              isSelected = theme.id == activeTheme.id,
              onClick = { onPreviewTheme(theme.id) },
            )
          }
        }

        if (darkThemes.isNotEmpty()) {
          item(span = { GridItemSpan(2) }, key = "header_dark") {
            ThemeSectionTitle(
              title = "Dark theme",
              color = activeTheme.textSecondary,
              modifier = Modifier.padding(top = if (lightThemes.isNotEmpty()) 6.dp else 0.dp),
            )
          }
          items(darkThemes, key = { it.id }) { theme ->
            ThemePreviewCard(
              theme = theme,
              isSelected = theme.id == activeTheme.id,
              onClick = { onPreviewTheme(theme.id) },
            )
          }
        }

        if (lightThemes.isEmpty() && darkThemes.isEmpty()) {
          item(span = { GridItemSpan(2) }, key = "empty_themes") {
            Text(
              text = "No themes match \"$searchQuery\"",
              style = MaterialTheme.typography.bodyMedium,
              color = activeTheme.textSecondary,
              modifier = Modifier.padding(vertical = 24.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ThemeSectionTitle(
  title: String,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Text(
    text = title,
    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    color = color,
    modifier = modifier.padding(bottom = 2.dp),
  )
}

@Composable
private fun ThemePreviewCard(
  theme: AppThemeSpec,
  isSelected: Boolean,
  onClick: () -> Unit,
) {
  val shape = RoundedCornerShape(14.dp)
  val borderStroke =
    if (isSelected) BorderStroke(1.5.dp, theme.accent)
    else BorderStroke(1.dp, theme.border)

  Surface(
    shape = shape,
    color = theme.surfaceSolid,
    border = borderStroke,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth()
        .clip(shape)
        .clickable(onClick = onClick)
        .testTag("theme_card_${theme.id}"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Visual Scenic Preview Area
      Box(
        modifier = Modifier.fillMaxWidth().height(126.dp),
      ) {
        ThemeBackdrop(
          scene = theme.scene,
          theme = theme,
          lowNoise = false,
          modifier = Modifier.fillMaxSize(),
        )

        // Top-right badges: star for default, mountain for scenic
        Row(
          modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (theme.isDefault) {
            Box(
              modifier =
                Modifier.size(20.dp)
                  .clip(CircleShape)
                  .background(theme.surfaceSolid.copy(alpha = 0.85f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = "Default theme",
                tint = theme.accent,
                modifier = Modifier.size(12.dp),
              )
            }
          }
          if (theme.scene != ThemeScene.SOLID) {
            Box(
              modifier =
                Modifier.size(20.dp)
                  .clip(CircleShape)
                  .background(theme.surfaceSolid.copy(alpha = 0.85f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Outlined.Landscape,
                contentDescription = "Scenic backdrop",
                tint = theme.textPrimary,
                modifier = Modifier.size(12.dp),
              )
            }
          }
        }

        // Mini-panel inside preview area + bottom syntax dots strip
        Column(
          modifier = Modifier.fillMaxSize().padding(10.dp),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Spacer(modifier = Modifier.height(14.dp))

          // Mini-panel using theme.surface with 3 bars (textPrimary, textSecondary, accent)
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = theme.surface,
            border = BorderStroke(0.75.dp, theme.border),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
              verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
              Box(
                modifier =
                  Modifier.fillMaxWidth(0.72f)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(theme.textPrimary),
              )
              Box(
                modifier =
                  Modifier.fillMaxWidth(0.54f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(theme.textSecondary),
              )
              Box(
                modifier =
                  Modifier.fillMaxWidth(0.36f)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(theme.accent),
              )
            }
          }

          // Bottom strip: 3 small pills + 4 syntax dots
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              repeat(3) {
                Box(
                  modifier =
                    Modifier.width(14.dp)
                      .height(6.dp)
                      .clip(CircleShape)
                      .background(theme.surface),
                )
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
              theme.syntax.asList().forEach { dotColor ->
                Box(
                  modifier =
                    Modifier.size(6.dp)
                      .clip(CircleShape)
                      .background(dotColor),
                )
              }
            }
          }
        }

        // Active bottom-right check badge
        if (isSelected) {
          Box(
            modifier =
              Modifier.align(Alignment.BottomEnd)
                .padding(8.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(theme.accent)
                .border(1.dp, theme.surfaceSolid, CircleShape)
                .testTag("theme_active_check_${theme.id}"),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Filled.Check,
              contentDescription = "Active theme",
              tint = if (theme.isDark) Color(0xFF090D16) else Color.White,
              modifier = Modifier.size(12.dp),
            )
          }
        }
      }

      // Footer bar (surfaceSolid) with theme.name
      HorizontalDivider(thickness = 1.dp, color = theme.border)
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(theme.surfaceSolid)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = theme.name,
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
          color = theme.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        if (isSelected) {
          Text(
            text = "Active",
            style = ShellCodeTextStyles.toolBadge,
            color = theme.accent,
          )
        }
      }
    }
  }
}
