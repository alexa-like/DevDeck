package com.shellpilot.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.shellpilot.app.domain.model.ThemeMode

enum class ThemeScene(val id: String) {
  SOLID("solid"),
  NEBULA("nebula"),
  MOONLIT_LAKE("moonlit-lake"),
  FIREFLY_FOREST("firefly-forest"),
  EMBER_PEAKS("ember-peaks"),
  MOUNTAIN_MIST("mountain-mist"),
}

@Immutable
data class ThemeSyntaxColors(
  val keyword: Color,
  val string: Color,
  val fn: Color,
  val type: Color,
) {
  fun asList(): List<Color> = listOf(keyword, string, fn, type)
}

@Immutable
data class AppThemeSpec(
  val id: String,
  val name: String,
  val mode: String, // "light" | "dark"
  val scene: ThemeScene,
  val canvas: Color,
  val surface: Color,
  val surfaceSolid: Color,
  val border: Color,
  val textPrimary: Color,
  val textSecondary: Color,
  val textMuted: Color,
  val accent: Color,
  val folder: Color,
  val unsaved: Color,
  val danger: Color,
  val syntax: ThemeSyntaxColors,
  val editorBg: Color,
  val editorActiveLine: Color,
  val editorSelection: Color,
  val editorGutter: Color,
  val isDefault: Boolean = false,
) {
  val isDark: Boolean
    get() = mode == "dark"
}

const val DEFAULT_THEME_ID = "nebula"
const val DEFAULT_LIGHT_THEME_ID = "porcelain"

val THEMES: List<AppThemeSpec> =
  listOf(
    // Light Themes
    AppThemeSpec(
      id = "porcelain",
      name = "Porcelain",
      mode = "light",
      scene = ThemeScene.SOLID,
      canvas = Color(0xFFF8FAFC),
      surface = Color(0xEBFFFFFF),
      surfaceSolid = Color(0xFFFFFFFF),
      border = Color(0xFFE2E8F0),
      textPrimary = Color(0xFF0F172A),
      textSecondary = Color(0xFF475569),
      textMuted = Color(0xFF64748B),
      accent = Color(0xFF2563EB),
      folder = Color(0xFFD97706),
      unsaved = Color(0xFFEA580C),
      danger = Color(0xFFDC2626),
      syntax =
        ThemeSyntaxColors(
          keyword = Color(0xFF7C3AED),
          string = Color(0xFF15803D),
          fn = Color(0xFF2563EB),
          type = Color(0xFF0F766E),
        ),
      editorBg = Color(0xFFFFFFFF),
      editorActiveLine = Color(0xFFF1F5F9),
      editorSelection = Color(0xFFDBEAFE),
      editorGutter = Color(0xFF94A3B8),
    ),
    AppThemeSpec(
      id = "mountain-mist",
      name = "Mountain Mist",
      mode = "light",
      scene = ThemeScene.MOUNTAIN_MIST,
      canvas = Color(0xFFECF2F8),
      surface = Color(0xE0FFFFFF),
      surfaceSolid = Color(0xFFF7FAFC),
      border = Color(0xFFCBD5E1),
      textPrimary = Color(0xFF0F172A),
      textSecondary = Color(0xFF334155),
      textMuted = Color(0xFF64748B),
      accent = Color(0xFF0284C7),
      folder = Color(0xFF0D9488),
      unsaved = Color(0xFFD97706),
      danger = Color(0xFFDC2626),
      syntax =
        ThemeSyntaxColors(
          keyword = Color(0xFF0369A1),
          string = Color(0xFF047857),
          fn = Color(0xFF4F46E5),
          type = Color(0xFF0F766E),
        ),
      editorBg = Color(0xFFF8FAFC),
      editorActiveLine = Color(0xFFE2E8F0),
      editorSelection = Color(0xFFBAE6FD),
      editorGutter = Color(0xFF64748B),
    ),
    // Dark Themes
    AppThemeSpec(
      id = "nebula",
      name = "Nebula",
      mode = "dark",
      scene = ThemeScene.NEBULA,
      isDefault = true,
      canvas = Color(0xFF0B0E18),
      surface = Color(0xD1161B2E),
      surfaceSolid = Color(0xF514192B),
      border = Color(0xFF262E48),
      textPrimary = Color(0xFFF1F5F9),
      textSecondary = Color(0xFF94A3B8),
      textMuted = Color(0xFF64748B),
      accent = Color(0xFF818CF8),
      folder = Color(0xFF60A5FA),
      unsaved = Color(0xFFFBBF24),
      danger = Color(0xFFFB7185),
      syntax =
        ThemeSyntaxColors(
          keyword = Color(0xFFC084FC),
          string = Color(0xFF4ADE80),
          fn = Color(0xFF60A5FA),
          type = Color(0xFF38BDF8),
        ),
      editorBg = Color(0xFF0D111D),
      editorActiveLine = Color(0xFF182036),
      editorSelection = Color(0xFF273558),
      editorGutter = Color(0xFF52607D),
    ),
    AppThemeSpec(
      id = "moonlit-lake",
      name = "Moonlit Lake",
      mode = "dark",
      scene = ThemeScene.MOONLIT_LAKE,
      canvas = Color(0xFF08121B),
      surface = Color(0xD110202E),
      surfaceSolid = Color(0xF50F1E2B),
      border = Color(0xFF1E3448),
      textPrimary = Color(0xFFECFEFF),
      textSecondary = Color(0xFF94A3B8),
      textMuted = Color(0xFF64748B),
      accent = Color(0xFF38BDF8),
      folder = Color(0xFF2DD4BF),
      unsaved = Color(0xFFFBBF24),
      danger = Color(0xFFFB7185),
      syntax =
        ThemeSyntaxColors(
          keyword = Color(0xFF7DD3FC),
          string = Color(0xFF34D399),
          fn = Color(0xFF38BDF8),
          type = Color(0xFFA7F3D0),
        ),
      editorBg = Color(0xFF0A1520),
      editorActiveLine = Color(0xFF132638),
      editorSelection = Color(0xFF1E3F5C),
      editorGutter = Color(0xFF4E6B85),
    ),
    AppThemeSpec(
      id = "firefly-forest",
      name = "Firefly Forest",
      mode = "dark",
      scene = ThemeScene.FIREFLY_FOREST,
      canvas = Color(0xFF08130E),
      surface = Color(0xD1102219),
      surfaceSolid = Color(0xF50F2018),
      border = Color(0xFF1D3B2C),
      textPrimary = Color(0xFFECFDF5),
      textSecondary = Color(0xFFA7C4B5),
      textMuted = Color(0xFF6E8F7E),
      accent = Color(0xFF4ADE80),
      folder = Color(0xFFFACC15),
      unsaved = Color(0xFFFBBF24),
      danger = Color(0xFFFB7185),
      syntax =
        ThemeSyntaxColors(
          keyword = Color(0xFF86EFAC),
          string = Color(0xFFFDE047),
          fn = Color(0xFF34D399),
          type = Color(0xFF5EEAD4),
        ),
      editorBg = Color(0xFF0A1711),
      editorActiveLine = Color(0xFF142A1F),
      editorSelection = Color(0xFF1D4431),
      editorGutter = Color(0xFF4C7561),
    ),
    AppThemeSpec(
      id = "ember-peaks",
      name = "Ember Peaks",
      mode = "dark",
      scene = ThemeScene.EMBER_PEAKS,
      canvas = Color(0xFF140B0C),
      surface = Color(0xD1241416),
      surfaceSolid = Color(0xF5211214),
      border = Color(0xFF3D2124),
      textPrimary = Color(0xFFFFF1F2),
      textSecondary = Color(0xFFC9A7AA),
      textMuted = Color(0xFF8F6D70),
      accent = Color(0xFFFB923C),
      folder = Color(0xFFFBBF24),
      unsaved = Color(0xFFF59E0B),
      danger = Color(0xFFF43F5E),
      syntax =
        ThemeSyntaxColors(
          keyword = Color(0xFFFB7185),
          string = Color(0xFFFDBA74),
          fn = Color(0xFFFBBF24),
          type = Color(0xFFFDA4AF),
        ),
      editorBg = Color(0xFF170C0E),
      editorActiveLine = Color(0xFF281619),
      editorSelection = Color(0xFF4A2327),
      editorGutter = Color(0xFF7D5659),
    ),
  )

fun findThemeById(themeId: String?): AppThemeSpec =
  THEMES.firstOrNull { it.id == themeId } ?: THEMES.first { it.id == DEFAULT_THEME_ID }

fun resolveThemeForMode(
  themeId: String?,
  themeMode: ThemeMode,
  systemIsDark: Boolean,
): AppThemeSpec {
  val selected = findThemeById(themeId)
  val shouldBeDark =
    when (themeMode) {
      ThemeMode.SYSTEM -> systemIsDark
      ThemeMode.LIGHT -> false
      ThemeMode.DARK -> true
    }
  if (selected.isDark == shouldBeDark) return selected
  return findThemeById(if (shouldBeDark) DEFAULT_THEME_ID else DEFAULT_LIGHT_THEME_ID)
}

val LocalAppTheme = staticCompositionLocalOf { findThemeById(DEFAULT_THEME_ID) }
