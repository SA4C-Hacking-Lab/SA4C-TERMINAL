package com.example.terminal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.example.ui.theme.AmberRoot
import com.example.ui.theme.KaliCrimson
import com.example.ui.theme.WindowsAzure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnsiTextParserTest {
  @Test
  fun `parses standard foreground background and text attributes`() {
    val parsed = AnsiTextParser.parse("\u001B[31;44;1;3;4mA", Color.White)
    val span = parsed.spanStyles.single()

    assertEquals(0, span.start)
    assertEquals(1, span.end)
    assertEquals(KaliCrimson, span.item.color)
    assertEquals(WindowsAzure, span.item.background)
    assertEquals(FontWeight.Bold, span.item.fontWeight)
    assertEquals(FontStyle.Italic, span.item.fontStyle)
    assertEquals(TextDecoration.Underline, span.item.textDecoration)
  }

  @Test
  fun `supports individual SGR attribute resets and background reset`() {
    val parsed = AnsiTextParser.parse(
      "\u001B[31;44;1;3;4mA\u001B[22;23;24;49mB",
      Color.White,
    )
    val resetSpan = parsed.spanStyles.last()

    assertEquals(1, resetSpan.start)
    assertEquals(2, resetSpan.end)
    assertEquals(FontWeight.Normal, resetSpan.item.fontWeight)
    assertEquals(FontStyle.Normal, resetSpan.item.fontStyle)
    assertEquals(TextDecoration.None, resetSpan.item.textDecoration)
    assertEquals(Color.Unspecified, resetSpan.item.background)
    assertEquals(KaliCrimson, resetSpan.item.color)
  }

  @Test
  fun `full SGR reset restores the default foreground and clears other styling`() {
    val parsed = AnsiTextParser.parse(
      "\u001B[31;44;1mA\u001B[0mB",
      Color.White,
    )
    val resetSpan = parsed.spanStyles.last()

    assertEquals(Color.White, resetSpan.item.color)
    assertEquals(Color.Unspecified, resetSpan.item.background)
    assertTrue(resetSpan.item.fontWeight == null || resetSpan.item.fontWeight == FontWeight.Normal)
  }

  @Test
  fun `bare carriage return rewrites only its own line`() {
    assertEquals(
      "header\nlatest progress\nfooter",
      AnsiTextParser.normalizeVt100("header\nold progress\rlatest progress\nfooter"),
    )
  }

  @Test
  fun `carriage return line feed preserves normal line breaks`() {
    assertEquals(
      "first\nsecond\n",
      AnsiTextParser.normalizeVt100("first\r\nsecond\r\n"),
    )
  }

  @Test
  fun `progress updates on a single line keep the latest value`() {
    assertEquals(
      "100%",
      AnsiTextParser.normalizeVt100("10%\r50%\r100%"),
    )
  }

  @Test
  fun `supports bright foreground and background palette entries and color resets`() {
    val parsed = AnsiTextParser.parse(
      "\u001B[90;103mA\u001B[39;49mB",
      Color.White,
    )
    val spans = parsed.spanStyles

    assertEquals(2, spans.size)
    assertEquals(Color(0xFF475569), spans[0].item.color)
    assertEquals(AmberRoot, spans[0].item.background)
    assertEquals(Color.White, spans[1].item.color)
    assertEquals(Color.Unspecified, spans[1].item.background)
  }

  @Test
  fun `supports xterm 256 color foreground and background`() {
    val parsed = AnsiTextParser.parse("\u001B[38;5;196;48;5;21mX", Color.White)
    val span = parsed.spanStyles.single()

    assertEquals(Color(255, 0, 0), span.item.color)
    assertEquals(Color(0, 0, 255), span.item.background)
  }

  @Test
  fun `supports truecolor foreground and background`() {
    val parsed = AnsiTextParser.parse("\u001B[38;2;12;34;56;48;2;78;90;123mX", Color.White)
    val span = parsed.spanStyles.single()

    assertEquals(Color(12, 34, 56), span.item.color)
    assertEquals(Color(78, 90, 123), span.item.background)
  }

  @Test
  fun `supports xterm grayscale ramp`() {
    val parsed = AnsiTextParser.parse("\u001B[38;5;244mX", Color.White)
    assertEquals(Color(128, 128, 128), parsed.spanStyles.single().item.color)
  }

  @Test
  fun `supports strike through and resets it without removing underline`() {
    val parsed = AnsiTextParser.parse(
      "\u001B[4;9mA\u001B[29mB\u001B[24mC",
      Color.White,
    )
    val spans = parsed.spanStyles

    assertEquals(3, spans.size)
    assertTrue(spans[0].item.textDecoration!!.contains(TextDecoration.Underline))
    assertTrue(spans[0].item.textDecoration!!.contains(TextDecoration.LineThrough))
    assertEquals(TextDecoration.Underline, spans[1].item.textDecoration)
    assertEquals(TextDecoration.None, spans[2].item.textDecoration)
  }
}
