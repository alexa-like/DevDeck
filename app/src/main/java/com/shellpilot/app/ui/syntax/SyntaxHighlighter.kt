package com.shellpilot.app.ui.syntax

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.shellpilot.app.ui.theme.DarkPrimaryText
import com.shellpilot.app.ui.theme.DarkSecondaryText
import com.shellpilot.app.ui.theme.LightPrimaryText
import com.shellpilot.app.ui.theme.LightSecondaryText
import com.shellpilot.app.ui.theme.ThemeSyntaxColors

enum class CodeLanguage {
  KOTLIN,
  PYTHON,
  TYPESCRIPT,
  RUST,
  JSON,
  BASH,
  PLAIN,
  ;

  companion object {
    fun fromPath(path: String): CodeLanguage {
      val name = path.substringAfterLast('/').lowercase()
      return when {
        name.endsWith(".kt") || name.endsWith(".kts") -> KOTLIN
        name.endsWith(".py") -> PYTHON
        name.endsWith(".ts") ||
          name.endsWith(".tsx") ||
          name.endsWith(".js") ||
          name.endsWith(".jsx") -> TYPESCRIPT
        name.endsWith(".rs") -> RUST
        name.endsWith(".json") -> JSON
        name.endsWith(".sh") || name.endsWith(".bash") || name == "dockerfile" -> BASH
        else -> PLAIN
      }
    }
  }
}

/**
 * Lightweight, high-contrast syntax highlighter tailored for both pure white (#FFFFFF)
 * and deep black (#0A0A0A) surfaces using monochrome weights/italics and restrained contrast tones.
 */
object SyntaxHighlighter {

  private data class Palette(
    val plain: Color,
    val keyword: Color,
    val type: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val punctuation: Color,
  )

  private val lightPalette =
    Palette(
      plain = LightPrimaryText,
      keyword = Color(0xFF000000),
      type = Color(0xFF1E3A8A),
      string = Color(0xFF15803D),
      comment = LightSecondaryText,
      number = Color(0xFF7C2D12),
      punctuation = Color(0xFF525252),
    )

  private val darkPalette =
    Palette(
      plain = DarkPrimaryText,
      keyword = Color(0xFFFFFFFF),
      type = Color(0xFF93C5FD),
      string = Color(0xFF4ADE80),
      comment = DarkSecondaryText,
      number = Color(0xFFFDBA74),
      punctuation = Color(0xFFA3A3A3),
    )

  fun highlight(
    code: String,
    language: CodeLanguage,
    isDarkTheme: Boolean,
    syntaxColors: ThemeSyntaxColors? = null,
    textPrimary: Color? = null,
    textMuted: Color? = null,
  ): AnnotatedString {
    val basePalette = if (isDarkTheme) darkPalette else lightPalette
    val palette =
      if (syntaxColors != null) {
        basePalette.copy(
          plain = textPrimary ?: basePalette.plain,
          keyword = syntaxColors.keyword,
          string = syntaxColors.string,
          number = syntaxColors.fn,
          type = syntaxColors.type,
          comment = textMuted ?: basePalette.comment,
        )
      } else {
        basePalette
      }
    if (language == CodeLanguage.PLAIN) {
      return AnnotatedString(code, spanStyle = SpanStyle(color = palette.plain))
    }

    val keywords = keywordsFor(language)
    val commentPrefix =
      when (language) {
        CodeLanguage.PYTHON,
        CodeLanguage.BASH -> "#"
        CodeLanguage.JSON -> null
        else -> "//"
      }

    return buildAnnotatedString {
      val lines = code.split("\n")
      lines.forEachIndexed { lineIdx, line ->
        highlightLine(
          builder = this,
          line = line,
          language = language,
          keywords = keywords,
          commentPrefix = commentPrefix,
          palette = palette,
        )
        if (lineIdx < lines.lastIndex) append("\n")
      }
    }
  }

  private fun highlightLine(
    builder: AnnotatedString.Builder,
    line: String,
    language: CodeLanguage,
    keywords: Set<String>,
    commentPrefix: String?,
    palette: Palette,
  ) {
    var i = 0
    val len = line.length
    while (i < len) {
      val ch = line[i]

      if (commentPrefix != null && line.startsWith(commentPrefix, startIndex = i)) {
        val rest = line.substring(i)
        builder.pushStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
        builder.append(rest)
        builder.pop()
        return
      }

      if (ch == '"' || ch == '\'' || (language == CodeLanguage.TYPESCRIPT && ch == '`')) {
        val quote = ch
        var end = i + 1
        while (end < len) {
          if (line[end] == '\\' && end + 1 < len) {
            end += 2
          } else if (line[end] == quote) {
            end++
            break
          } else {
            end++
          }
        }
        val token = line.substring(i, end)
        val isJsonKey =
          language == CodeLanguage.JSON &&
            line.substring(end).trimStart().startsWith(":")
        val style =
          if (isJsonKey) {
            SpanStyle(color = palette.type, fontWeight = FontWeight.SemiBold)
          } else {
            SpanStyle(color = palette.string)
          }
        builder.pushStyle(style)
        builder.append(token)
        builder.pop()
        i = end
        continue
      }

      if (ch.isDigit()) {
        var end = i + 1
        while (end < len && (line[end].isDigit() || line[end] == '.' || line[end] == '_')) {
          end++
        }
        builder.pushStyle(SpanStyle(color = palette.number))
        builder.append(line.substring(i, end))
        builder.pop()
        i = end
        continue
      }

      if (ch.isLetter() || ch == '_' || ch == '@') {
        var end = i + 1
        while (end < len && (line[end].isLetterOrDigit() || line[end] == '_')) {
          end++
        }
        val word = line.substring(i, end)
        val style =
          when {
            word in keywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.Bold)
            word.startsWith("@") -> SpanStyle(color = palette.type, fontStyle = FontStyle.Italic)
            word.first().isUpperCase() && word.any { it.isLowerCase() } ->
              SpanStyle(color = palette.type, fontWeight = FontWeight.Medium)
            else -> SpanStyle(color = palette.plain)
          }
        builder.pushStyle(style)
        builder.append(word)
        builder.pop()
        i = end
        continue
      }

      if (ch in "{}()[].,:;+-*/=<>!&|") {
        builder.pushStyle(SpanStyle(color = palette.punctuation))
        builder.append(ch)
        builder.pop()
        i++
        continue
      }

      builder.pushStyle(SpanStyle(color = palette.plain))
      builder.append(ch)
      builder.pop()
      i++
    }
  }

  private fun keywordsFor(language: CodeLanguage): Set<String> =
    when (language) {
      CodeLanguage.KOTLIN ->
        setOf(
          "package", "import", "class", "interface", "object", "data", "sealed", "enum",
          "fun", "val", "var", "return", "if", "else", "when", "for", "while", "try",
          "catch", "throw", "suspend", "private", "override", "true", "false", "null",
        )
      CodeLanguage.PYTHON ->
        setOf(
          "def", "class", "import", "from", "as", "return", "if", "elif", "else", "for",
          "while", "in", "try", "except", "raise", "with", "async", "await", "True",
          "False", "None", "pass",
        )
      CodeLanguage.TYPESCRIPT ->
        setOf(
          "import", "export", "from", "const", "let", "var", "function", "async", "await",
          "return", "if", "else", "try", "catch", "throw", "new", "class", "interface",
          "type", "true", "false", "null", "undefined",
        )
      CodeLanguage.RUST ->
        setOf(
          "use", "mod", "pub", "fn", "let", "mut", "struct", "enum", "impl", "trait",
          "match", "if", "else", "for", "while", "loop", "return", "async", "await",
          "true", "false", "Some", "None", "Ok", "Err",
        )
      CodeLanguage.JSON -> setOf("true", "false", "null")
      CodeLanguage.BASH ->
        setOf(
          "if", "then", "else", "fi", "for", "do", "done", "export", "set", "echo",
          "exit", "cd", "FROM", "RUN", "WORKDIR", "COPY", "CMD", "ENV", "USER",
        )
      CodeLanguage.PLAIN -> emptySet()
    }
}
