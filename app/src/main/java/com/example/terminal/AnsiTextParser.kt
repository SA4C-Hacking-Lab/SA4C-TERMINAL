package com.example.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.ui.theme.AmberRoot
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.KaliCrimson
import com.example.ui.theme.PhosphorEmerald
import com.example.ui.theme.VioletCrate
import com.example.ui.theme.WindowsAzure

object AnsiTextParser {

  private val ansiSgrRegex = Regex("""\x1B\[([0-9;]*)m""")
  private val nonSgrControlRegex =
    Regex("""\x1B\[[0-9;?]*[A-Za-ln-z]|\x1B\][^\x07\x1B]*(?:\x07|\x1B\\)""")

  fun normalizeVt100(raw: String): String {
    val cleaned = nonSgrControlRegex.replace(raw, "")
    if (!cleaned.contains('\r')) return cleaned

    // CRLF is a line break; a bare CR rewrites only the current line.
    return cleaned
      .replace("\r\n", "\n")
      .split('\n')
      .joinToString("\n") { line -> line.substringAfterLast('\r') }
  }

  fun parse(rawInput: String, defaultColor: Color): AnnotatedString {
    val raw = normalizeVt100(rawInput)
    if (!raw.contains('\u001B')) {
      return AnnotatedString(raw)
    }
    return buildAnnotatedString {
      var cursor = 0
      var currentStyle = SpanStyle(color = defaultColor)
      for (match in ansiSgrRegex.findAll(raw)) {
        if (match.range.first > cursor) {
          pushStyle(currentStyle)
          append(raw.substring(cursor, match.range.first))
          pop()
        }
        val codes =
          match.groupValues[1]
            .split(';')
            .mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(0) }
        currentStyle = applyCodes(currentStyle, codes, defaultColor)
        cursor = match.range.last + 1
      }
      if (cursor < raw.length) {
        pushStyle(currentStyle)
        append(raw.substring(cursor))
        pop()
      }
    }
  }

  private fun applyCodes(base: SpanStyle, codes: List<Int>, defaultColor: Color): SpanStyle {
    var style = base
    var index = 0
    while (index < codes.size) {
      val code = codes[index]
      when (code) {
        38, 48 -> {
          val isBackground = code == 48
          val mode = codes.getOrNull(index + 1)
          val extendedColor = when (mode) {
            5 -> {
              val paletteIndex = codes.getOrNull(index + 2)
              if (paletteIndex != null && paletteIndex in 0..255) xtermColor(paletteIndex) else null
            }
            2 -> {
              val red = codes.getOrNull(index + 2)
              val green = codes.getOrNull(index + 3)
              val blue = codes.getOrNull(index + 4)
              if (red != null && green != null && blue != null &&
                red in 0..255 && green in 0..255 && blue in 0..255
              ) Color(red, green, blue) else null
            }
            else -> null
          }
          if (extendedColor != null) {
            style = if (isBackground) style.copy(background = extendedColor)
              else style.copy(color = extendedColor)
            index += if (mode == 5) 2 else 4
          }
        }
        else -> {
          style = when (code) {
            0 -> SpanStyle(color = defaultColor)
            1 -> style.copy(fontWeight = FontWeight.Bold)
            3 -> style.copy(fontStyle = FontStyle.Italic)
            4 -> style.copy(textDecoration = combineDecorations(style.textDecoration, TextDecoration.Underline))
            9 -> style.copy(textDecoration = combineDecorations(style.textDecoration, TextDecoration.LineThrough))
            22 -> style.copy(fontWeight = FontWeight.Normal)
            23 -> style.copy(fontStyle = FontStyle.Normal)
            24 -> style.copy(textDecoration = withoutDecoration(style.textDecoration, TextDecoration.Underline))
            29 -> style.copy(textDecoration = withoutDecoration(style.textDecoration, TextDecoration.LineThrough))
            30, 90 -> style.copy(color = ansiPaletteColor(code))
            in 31..37, in 91..97 -> style.copy(color = ansiPaletteColor(code))
            39 -> style.copy(color = defaultColor)
            in 40..47, in 100..107 -> style.copy(background = ansiPaletteColor(code - 10))
            49 -> style.copy(background = Color.Unspecified)
            else -> style
          }
        }
      }
      index++
    }
    return style
  }

  private fun combineDecorations(current: TextDecoration?, added: TextDecoration): TextDecoration {
    val decorations = mutableListOf<TextDecoration>()
    if (current != null && current != TextDecoration.None) {
      if (current.contains(TextDecoration.Underline)) decorations += TextDecoration.Underline
      if (current.contains(TextDecoration.LineThrough)) decorations += TextDecoration.LineThrough
    }
    if (added !in decorations) decorations += added
    return TextDecoration.combine(decorations)
  }

  private fun withoutDecoration(current: TextDecoration?, removed: TextDecoration): TextDecoration {
    if (current == null || current == TextDecoration.None) return TextDecoration.None
    val remaining = listOf(TextDecoration.Underline, TextDecoration.LineThrough)
      .filter { it != removed && current.contains(it) }
    return if (remaining.isEmpty()) TextDecoration.None else TextDecoration.combine(remaining)
  }

  private fun xtermColor(index: Int): Color {
    if (index < 16) {
      val ansiCode = when (index) {
        in 0..7 -> 30 + index
        else -> 90 + (index - 8)
      }
      return ansiPaletteColor(ansiCode)
    }
    if (index >= 232) {
      val gray = 8 + (index - 232) * 10
      return Color(gray, gray, gray)
    }
    val cube = index - 16
    val levels = intArrayOf(0, 95, 135, 175, 215, 255)
    return Color(
      levels[cube / 36],
      levels[(cube / 6) % 6],
      levels[cube % 6],
    )
  }

  private fun ansiPaletteColor(code: Int): Color =
    when (code) {
      30, 90 -> Color(0xFF475569)
      31, 91 -> KaliCrimson
      32, 92 -> PhosphorEmerald
      33, 93 -> AmberRoot
      34, 94 -> WindowsAzure
      35, 95 -> VioletCrate
      36, 96 -> CyberCyan
      37, 97 -> Color(0xFFF8FAFC)
      else -> Color.Unspecified
    }
}
