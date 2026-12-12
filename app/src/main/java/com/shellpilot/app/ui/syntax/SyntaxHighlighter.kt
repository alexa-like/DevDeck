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
    if (language == CodeLanguage.PLAIN || code.length > MAX_HIGHLIGHT_CHARS) {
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
      pushStyle(SpanStyle(color = palette.plain))
      var start = 0
      val totalLen = code.length
      while (start <= totalLen) {
        val nlIdx = code.indexOf('\n', startIndex = start)
        val end = if (nlIdx >= 0) nlIdx else totalLen
        if (end > start) {
          highlightLineSlice(
            builder = this,
            code = code,
            start = start,
            end = end,
            language = language,
            keywords = keywords,
            commentPrefix = commentPrefix,
            palette = palette,
          )
        }
        if (nlIdx < 0) break
        append('\n')
        start = nlIdx + 1
      }
      pop()
    }
  }

  private const val MAX_HIGHLIGHT_CHARS = 80_000

  private fun highlightLineSlice(
    builder: AnnotatedString.Builder,
    code: String,
    start: Int,
    end: Int,
    language: CodeLanguage,
    keywords: Set<String>,
    commentPrefix: String?,
    palette: Palette,
  ) {
    var i = start
    while (i < end) {
      val ch = code[i]

      if (commentPrefix != null && code.startsWith(commentPrefix, startIndex = i)) {
        builder.pushStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic))
        builder.append(code, i, end)
        builder.pop()
        return
      }

      if (ch == '"' || ch == '\'' || (language == CodeLanguage.TYPESCRIPT && ch == '`')) {
        val quote = ch
        var tokenEnd = i + 1
        while (tokenEnd < end) {
          if (code[tokenEnd] == '\\' && tokenEnd + 1 < end) {
            tokenEnd += 2
          } else if (code[tokenEnd] == quote) {
            tokenEnd++
            break
          } else {
            tokenEnd++
          }
        }
        var isJsonKey = false
        if (language == CodeLanguage.JSON) {
          var k = tokenEnd
          while (k < end && code[k].isWhitespace()) k++
          isJsonKey = k < end && code[k] == ':'
        }
        val style =
          if (isJsonKey) {
            SpanStyle(color = palette.type, fontWeight = FontWeight.SemiBold)
          } else {
            SpanStyle(color = palette.string)
          }
        builder.pushStyle(style)
        builder.append(code, i, tokenEnd)
        builder.pop()
        i = tokenEnd
        continue
      }

      if (ch.isDigit()) {
        var tokenEnd = i + 1
        while (tokenEnd < end && (code[tokenEnd].isDigit() || code[tokenEnd] == '.' || code[tokenEnd] == '_')) {
          tokenEnd++
        }
        builder.pushStyle(SpanStyle(color = palette.number))
        builder.append(code, i, tokenEnd)
        builder.pop()
        i = tokenEnd
        continue
      }

      if (ch.isLetter() || ch == '_' || ch == '@') {
        var tokenEnd = i + 1
        while (tokenEnd < end && (code[tokenEnd].isLetterOrDigit() || code[tokenEnd] == '_')) {
          tokenEnd++
        }
        val word = code.substring(i, tokenEnd)
        when {
          word in keywords -> {
            builder.pushStyle(SpanStyle(color = palette.keyword, fontWeight = FontWeight.Bold))
            builder.append(word)
            builder.pop()
          }
          word.startsWith("@") -> {
            builder.pushStyle(SpanStyle(color = palette.type, fontStyle = FontStyle.Italic))
            builder.append(word)
            builder.pop()
          }
          word.first().isUpperCase() && word.any { it.isLowerCase() } -> {
            builder.pushStyle(SpanStyle(color = palette.type, fontWeight = FontWeight.Medium))
            builder.append(word)
            builder.pop()
          }
          else -> builder.append(word)
        }
        i = tokenEnd
        continue
      }

      if (ch in PUNCTUATION_CHARS) {
        var tokenEnd = i + 1
        while (tokenEnd < end && code[tokenEnd] in PUNCTUATION_CHARS) {
          tokenEnd++
        }
        builder.pushStyle(SpanStyle(color = palette.punctuation))
        builder.append(code, i, tokenEnd)
        builder.pop()
        i = tokenEnd
        continue
      }

      var plainEnd = i + 1
      while (
        plainEnd < end &&
          !code[plainEnd].isLetterOrDigit() &&
          code[plainEnd] != '_' &&
          code[plainEnd] != '@' &&
          code[plainEnd] != '"' &&
          code[plainEnd] != '\'' &&
          !(language == CodeLanguage.TYPESCRIPT && code[plainEnd] == '`') &&
          code[plainEnd] !in PUNCTUATION_CHARS &&
          !(commentPrefix != null && code.startsWith(commentPrefix, startIndex = plainEnd))
      ) {
        plainEnd++
      }
      builder.append(code, i, plainEnd)
      i = plainEnd
    }
  }

  private const val PUNCTUATION_CHARS = "{}()[].,:;+-*/=<>!&|"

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
