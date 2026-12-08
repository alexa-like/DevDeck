package com.shellpilot.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.shellpilot.app.domain.model.UiAccentPreset
import com.shellpilot.app.domain.model.UiFontScale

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

private fun applyAccentPreset(
  base: ColorScheme,
  darkTheme: Boolean,
  preset: UiAccentPreset,
): ColorScheme =
  when (preset) {
    UiAccentPreset.MONOCHROME -> base
    UiAccentPreset.EMERALD ->
      base.copy(
        primary = if (darkTheme) Color(0xFF10B981) else Color(0xFF047857),
        onPrimary = if (darkTheme) Color(0xFF052E16) else Color(0xFFFFFFFF),
      )
    UiAccentPreset.AZURE ->
      base.copy(
        primary = if (darkTheme) Color(0xFF60A5FA) else Color(0xFF1D4ED8),
        onPrimary = if (darkTheme) Color(0xFF0B1F44) else Color(0xFFFFFFFF),
      )
    UiAccentPreset.AMBER ->
      base.copy(
        primary = if (darkTheme) Color(0xFFFBBF24) else Color(0xFFB45309),
        onPrimary = if (darkTheme) Color(0xFF2B1700) else Color(0xFFFFFFFF),
      )
    UiAccentPreset.CORAL ->
      base.copy(
        primary = if (darkTheme) Color(0xFFFB7185) else Color(0xFFBE123C),
        onPrimary = if (darkTheme) Color(0xFF3B0613) else Color(0xFFFFFFFF),
      )
  }

private fun scaleTypography(base: Typography, scale: UiFontScale): Typography {
  val m = scale.multiplier
  if (m == 1.0f) return base
  fun TextStyle.scaled() =
    copy(fontSize = fontSize * m, lineHeight = lineHeight * m)
  return base.copy(
    headlineSmall = base.headlineSmall.scaled(),
    titleMedium = base.titleMedium.scaled(),
    titleSmall = base.titleSmall.scaled(),
    bodyLarge = base.bodyLarge.scaled(),
    bodyMedium = base.bodyMedium.scaled(),
    bodySmall = base.bodySmall.scaled(),
    labelLarge = base.labelLarge.scaled(),
    labelMedium = base.labelMedium.scaled(),
    labelSmall = base.labelSmall.scaled(),
  )
}

@Composable
fun ShellPilotTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  accentPreset: UiAccentPreset = UiAccentPreset.MONOCHROME,
  fontScale: UiFontScale = UiFontScale.STANDARD,
  activeTheme: AppThemeSpec? = null,
  content: @Composable () -> Unit,
) {
  val typography = scaleTypography(ShellPilotTypography, fontScale)
  val resolvedTheme =
    activeTheme
      ?: findThemeById(if (darkTheme) DEFAULT_THEME_ID else DEFAULT_LIGHT_THEME_ID)
  val effectiveDark = resolvedTheme.isDark

  val resolvedColorScheme =
    if (activeTheme != null) {
      val base =
        if (effectiveDark) {
          ShellDarkColorScheme.copy(
            primary = resolvedTheme.accent,
            onPrimary = if (effectiveDark) Color(0xFF090D16) else Color(0xFFFFFFFF),
            background = resolvedTheme.canvas,
            onBackground = resolvedTheme.textPrimary,
            surface = resolvedTheme.surfaceSolid,
            onSurface = resolvedTheme.textPrimary,
            surfaceVariant = resolvedTheme.surface,
            onSurfaceVariant = resolvedTheme.textSecondary,
            outline = resolvedTheme.border,
            outlineVariant = resolvedTheme.border,
            error = resolvedTheme.danger,
          )
        } else {
          ShellLightColorScheme.copy(
            primary = resolvedTheme.accent,
            onPrimary = Color(0xFFFFFFFF),
            background = resolvedTheme.canvas,
            onBackground = resolvedTheme.textPrimary,
            surface = resolvedTheme.surfaceSolid,
            onSurface = resolvedTheme.textPrimary,
            surfaceVariant = resolvedTheme.surface,
            onSurfaceVariant = resolvedTheme.textSecondary,
            outline = resolvedTheme.border,
            outlineVariant = resolvedTheme.border,
            error = resolvedTheme.danger,
          )
        }
      if (accentPreset == UiAccentPreset.MONOCHROME) base
      else applyAccentPreset(base, effectiveDark, accentPreset)
    } else {
      val baseScheme = if (darkTheme) ShellDarkColorScheme else ShellLightColorScheme
      applyAccentPreset(baseScheme, darkTheme, accentPreset)
    }

  val resolvedExtendedColors =
    if (activeTheme != null) {
      val baseExt = if (effectiveDark) DarkExtendedColors else LightExtendedColors
      baseExt.copy(
        border = resolvedTheme.border,
        surfaceSubtle = resolvedTheme.surface,
        secondaryText = resolvedTheme.textSecondary,
        dangerAccent = resolvedTheme.danger,
      )
    } else {
      if (darkTheme) DarkExtendedColors else LightExtendedColors
    }

  val view = LocalView.current
  if (!view.isInEditMode) {
    SideEffect {
      val window = (view.context as? Activity)?.window
      if (window != null) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = !effectiveDark
        controller.isAppearanceLightNavigationBars = !effectiveDark
      }
    }
  }

  CompositionLocalProvider(
    LocalShellColors provides resolvedExtendedColors,
    LocalIsDarkTheme provides effectiveDark,
    LocalAppTheme provides resolvedTheme,
  ) {
    MaterialTheme(
      colorScheme = resolvedColorScheme,
      typography = typography,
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
  val appTheme: AppThemeSpec
    @Composable get() = LocalAppTheme.current
}
