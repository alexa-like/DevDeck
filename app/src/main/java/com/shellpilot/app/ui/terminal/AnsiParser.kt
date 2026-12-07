package com.shellpilot.app.ui.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.shellpilot.app.ui.theme.DarkPrimaryText
import com.shellpilot.app.ui.theme.DarkSecondaryText
import com.shellpilot.app.ui.theme.LightPrimaryText
import com.shellpilot.app.ui.theme.LightSecondaryText

/**
 * Parses ANSI SGR escape sequences (\u001B[...m) into high-contrast Compose AnnotatedStrings
 * adapted for both Light (#FFFFFF) and Dark (#0A0A0A) surfaces.
 */
object AnsiParser {

  private val sgrOrCsiRegex = Regex("\u001B\\[([0-9;?]*)([A-Za-z])")

  private data class AnsiStyleState(
    val color: Color? = null,
    val bold: Boolean = false,
    val dim: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
  )

  fun parse(
    rawText: String,
    isDarkTheme: Boolean,
    defaultColor: Color = if (isDarkTheme) DarkPrimaryText else LightPrimaryText,
  ): AnnotatedString {
    if (!rawText.contains('\u001B')) {
      return AnnotatedString(rawText, spanStyle = SpanStyle(color = defaultColor))
    }

    var state = AnsiStyleState()
    var cursor = 0

    return buildAnnotatedString {
      for (match in sgrOrCsiRegex.findAll(rawText)) {
        if (match.range.first > cursor) {
          val segment = rawText.substring(cursor, match.range.first)
          appendStyled(segment, state, isDarkTheme, defaultColor)
        }
        val params = match.groupValues[1]
        val command = match.groupValues[2]
        if (command == "m") {
          state = applySgrCodes(state, params, isDarkTheme)
        }
        cursor = match.range.last + 1
      }
      if (cursor < rawText.length) {
        appendStyled(rawText.substring(cursor), state, isDarkTheme, defaultColor)
      }
    }
  }

  private fun AnnotatedString.Builder.appendStyled(
    text: String,
    state: AnsiStyleState,
    isDarkTheme: Boolean,
    defaultColor: Color,
  ) {
    if (text.isEmpty()) return
    val resolvedColor =
      when {
        state.color != null -> state.color
        state.dim -> if (isDarkTheme) DarkSecondaryText else LightSecondaryText
        else -> defaultColor
      }
    pushStyle(
      SpanStyle(
        color = resolvedColor,
        fontWeight = if (state.bold) FontWeight.Bold else FontWeight.Normal,
        fontStyle = if (state.italic) FontStyle.Italic else FontStyle.Normal,
        textDecoration = if (state.underline) TextDecoration.Underline else TextDecoration.None,
      )
    )
    append(text)
    pop()
  }

  private fun applySgrCodes(
    current: AnsiStyleState,
    params: String,
    isDarkTheme: Boolean,
  ): AnsiStyleState {
    val codes =
      if (params.isBlank()) listOf(0)
      else params.split(';').mapNotNull { it.toIntOrNull() }

    var next = current
    for (code in codes) {
      next =
        when (code) {
          0 -> AnsiStyleState()
          1 -> next.copy(bold = true)
          2 -> next.copy(dim = true)
          3 -> next.copy(italic = true)
          4 -> next.copy(underline = true)
          22 -> next.copy(bold = false, dim = false)
          23 -> next.copy(italic = false)
          24 -> next.copy(underline = false)
          39 -> next.copy(color = null)
          30, 90 ->
            next.copy(color = if (isDarkTheme) DarkSecondaryText else LightSecondaryText)
          31, 91 ->
            next.copy(color = if (isDarkTheme) Color(0xFFF87171) else Color(0xFFB91C1C))
          32, 92 ->
            next.copy(color = if (isDarkTheme) Color(0xFF4ADE80) else Color(0xFF15803D))
          33, 93 ->
            next.copy(color = if (isDarkTheme) Color(0xFFFBBF24) else Color(0xFFB45309))
          34, 94 ->
            next.copy(color = if (isDarkTheme) Color(0xFF60A5FA) else Color(0xFF1D4ED8))
          35, 95 ->
            next.copy(color = if (isDarkTheme) Color(0xFFC084FC) else Color(0xFF6D28D9))
          36, 96 ->
            next.copy(color = if (isDarkTheme) Color(0xFF2DD4BF) else Color(0xFF0F766E))
          37, 97 ->
            next.copy(color = if (isDarkTheme) DarkPrimaryText else LightPrimaryText)
          else -> next
        }
    }
    return next
  }
}
