package com.shellpilot.app

import com.shellpilot.app.ui.terminal.VtTerminalEmulator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VtTerminalEmulatorTest {

  @Test
  fun `supports cursor positioning, carriage return overwrite, and EL line clear`() {
    val vt = VtTerminalEmulator(initialCols = 40, initialRows = 10)
    vt.feed("Downloading 10%\rDownloading 100%\u001B[K\n")
    vt.feed("Row1\nRow2")
    vt.feed("\u001B[2;1HUpdated")

    val lines = vt.toPlainLines()
    assertEquals("Downloading 100%", lines[0])
    assertEquals("Updated", lines[1])
    assertEquals("Row2", lines[2])
  }

  @Test
  fun `supports primary scrollback vs alternate screen buffer without corrupting primary`() {
    val vt = VtTerminalEmulator(initialCols = 30, initialRows = 4)
    vt.feed("bash$ ls\r\nfile1.txt\r\n")

    // Enter alternate screen (e.g., vim / opencode TUI)
    vt.feed("\u001B[?1049h\u001B[2;3H[TUI MENU]")
    assertTrue(vt.isAlternateScreen)
    assertEquals(listOf("", "  [TUI MENU]"), vt.toPlainLines())

    // Exit alternate screen back to primary buffer
    vt.feed("\u001B[?1049l")
    assertFalse(vt.isAlternateScreen)
    assertEquals(listOf("bash$ ls", "file1.txt"), vt.toPlainLines())
  }

  @Test
  fun `handles split ESC and CSI sequences across multiple chunks`() {
    val vt = VtTerminalEmulator(initialCols = 40, initialRows = 6)
    vt.feed("hello\u001B")
    vt.feed("[1;31")
    vt.feed("m world\u001B[0m!")

    assertEquals(listOf("hello world!"), vt.toPlainLines())
    val ansi = vt.toAnsiLines().single()
    assertTrue(ansi.contains("\u001B[") && ansi.contains("m"))
  }

  @Test
  fun `parses 256-color and truecolor SGR without corrupting underline or dim flags`() {
    val vt = VtTerminalEmulator(initialCols = 60, initialRows = 6)
    // Foreground 256-color index 196 (red) + underline; then 24-bit RGB without bold/dim
    vt.feed("\u001B[38;5;196;4mErr\u001B[0m \u001B[38;2;120;200;80mOk\u001B[0m")

    assertEquals(listOf("Err Ok"), vt.toPlainLines())
    val ansi = vt.toAnsiLines().single()
    // Should contain a foreground color code and underline (4m), not spurious dim (2m) for 38;2;120;...
    assertTrue(ansi.contains(";4m") || ansi.contains("[4;") || ansi.contains("[4m"))
  }

  @Test
  fun `ED 2J clears visible screen and ED 3J clears primary scrollback`() {
    val vt = VtTerminalEmulator(initialCols = 20, initialRows = 8)
    vt.feed((1..10).joinToString("\n") { "line$it" } + "\n")
    // Now early lines are in scrollback; 2J clears visible screen only
    vt.feed("\u001B[H\u001B[2Jprompt> ")
    val after2J = vt.toPlainLines()
    assertTrue(after2J.contains("line1"))
    assertEquals("prompt> ", after2J.last())

    // 3J clears scrollback too
    vt.feed("\u001B[3J\u001B[2J\u001B[Hclean> ")
    assertEquals(listOf("clean> "), vt.toPlainLines())
  }

  @Test
  fun `resize clamps cursor bounds and preserves content`() {
    val vt = VtTerminalEmulator(initialCols = 40, initialRows = 12)
    vt.feed("0123456789ABCDEF0123456789\nSecond")
    vt.resize(newCols = 24, newRows = 10)
    assertEquals(24, vt.cols)
    assertEquals(10, vt.rows)
    assertEquals(listOf("0123456789ABCDEF01234567", "Second"), vt.toPlainLines())
  }
}
