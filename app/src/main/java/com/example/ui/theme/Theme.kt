package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class ShellExtendedColors(
  val border: Color,
  val surfaceSubtle: Color,
  val secondaryText: Color,
  val diffAddedBg: Color,
  val diffAddedText: Color,
  val diffRemovedBg: Color,
  val diffRemovedText: Color,
  val dangerAccent: Color,
  val hairlineWidth: Dp = 1.dp,
  val zeroElevation: Dp = 0.dp,
)

private val LightExtendedColors =
  ShellExtendedColors(
    border = LightBorder,
    surfaceSubtle = LightSurfaceSubtle,
    secondaryText = LightSecondaryText,
    diffAddedBg = LightDiffAddedBg,
    diffAddedText = LightDiffAddedText,
    diffRemovedBg = LightDiffRemovedBg,
    diffRemovedText = LightDiffRemovedText,
    dangerAccent = LightDangerAccent,
  )

private val DarkExtendedColors =
  ShellExtendedColors(
    border = DarkBorder,
    surfaceSubtle = DarkSurfaceSubtle,
    secondaryText = DarkSecondaryText,
    diffAddedBg = DarkDiffAddedBg,
    diffAddedText = DarkDiffAddedText,
    diffRemovedBg = DarkDiffRemovedBg,
    diffRemovedText = DarkDiffRemovedText,
    dangerAccent = DarkDangerAccent,
  )

val LocalShellColors = staticCompositionLocalOf { LightExtendedColors }
val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val ShellLightColorScheme =
  lightColorScheme(
    primary = LightInvertedSurface,
    onPrimary = LightInvertedText,
    primaryContainer = LightSurfaceSubtle,
    onPrimaryContainer = LightPrimaryText,
    secondary = LightSecondaryText,
    onSecondary = LightInvertedText,
    secondaryContainer = LightSurfaceSubtle,
    onSecondaryContainer = LightPrimaryText,
    tertiary = LightPrimaryText,
    onTertiary = LightInvertedText,
    background = LightBackground,
    onBackground = LightPrimaryText,
    surface = LightSurface,
    onSurface = LightPrimaryText,
    surfaceVariant = LightSurfaceSubtle,
    onSurfaceVariant = LightSecondaryText,
    surfaceContainerLowest = LightBackground,
    surfaceContainerLow = LightSurfaceSubtle,
    surfaceContainer = LightSurfaceSubtle,
    surfaceContainerHigh = LightSurfaceSubtle,
    surfaceContainerHighest = LightSurfaceSubtle,
    surfaceTint = Color.Transparent,
    outline = LightBorder,
    outlineVariant = LightBorder,
    error = LightDangerAccent,
    onError = LightInvertedText,
  )

private val ShellDarkColorScheme =
  darkColorScheme(
    primary = DarkInvertedSurface,
    onPrimary = DarkInvertedText,
    primaryContainer = DarkSurfaceSubtle,
    onPrimaryContainer = DarkPrimaryText,
    secondary = DarkSecondaryText,
    onSecondary = DarkInvertedText,
    secondaryContainer = DarkSurfaceSubtle,
    onSecondaryContainer = DarkPrimaryText,
    tertiary = DarkPrimaryText,
    onTertiary = DarkInvertedText,
    background = DarkBackground,
    onBackground = DarkPrimaryText,
    surface = DarkSurface,
    onSurface = DarkPrimaryText,
    surfaceVariant = DarkSurfaceSubtle,
    onSurfaceVariant = DarkSecondaryText,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurfaceSubtle,
    surfaceContainer = DarkSurfaceSubtle,
    surfaceContainerHigh = DarkSurfaceSubtle,
    surfaceContainerHighest = DarkSurfaceSubtle,
    surfaceTint = Color.Transparent,
    outline = DarkBorder,
    outlineVariant = DarkBorder,
    error = DarkDangerAccent,
    onError = DarkInvertedText,
  )

@Composable
fun ShellPilotTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) ShellDarkColorScheme else ShellLightColorScheme
  val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window
      if (window != null) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !darkTheme
        controller.isAppearanceLightNavigationBars = !darkTheme
      }
    }
  }

  CompositionLocalProvider(
    LocalShellColors provides extendedColors,
    LocalIsDarkTheme provides darkTheme,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = ShellPilotTypography,
      shapes = ShellPilotShapes,
      content = content,
    )
  }
}

object ShellTheme {
  val colors: ShellExtendedColors
    @Composable get() = LocalShellColors.current
  val isDark: Boolean
    @Composable get() = LocalIsDarkTheme.current
}
