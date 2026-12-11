package com.shellpilot.app.ui.terminal

import kotlin.math.max
import kotlin.math.min

/**
 * Stateful VT100/xterm cell-grid terminal emulator supporting primary + alternate screen buffers,
 * cursor movement, line/screen erasures, scroll regions, SGR styling, scrollback, and resize.
 */
class VtTerminalEmulator(
  initialCols: Int = 80,
  initialRows: Int = 28,
  private val maxScrollback: Int = 500,
  private val newlineImpliesCr: Boolean = true,
) {

  data class FeedResult(
    val screenCleared: Boolean = false,
    val completedLine: Boolean = false,
  )

  private data class Cell(
    var ch: Char = ' ',
    var fg: Int = -1,
    var bold: Boolean = false,
    var dim: Boolean = false,
    var italic: Boolean = false,
    var underline: Boolean = false,
  ) {
    fun reset() {
      ch = ' '
      fg = -1
      bold = false
      dim = false
      italic = false
      underline = false
    }

    fun hasDefaultStyle(): Boolean =
      fg == -1 && !bold && !dim && !italic && !underline

    fun sameStyle(other: Cell): Boolean =
      fg == other.fg &&
        bold == other.bold &&
        dim == other.dim &&
        italic == other.italic &&
        underline == other.underline

    fun copyFrom(other: Cell) {
      ch = other.ch
      fg = other.fg
      bold = other.bold
      dim = other.dim
      italic = other.italic
      underline = other.underline
    }
  }

  private class Row(cols: Int) {
    var cells: Array<Cell> = Array(cols) { Cell() }
    var usedLength: Int = 0

    fun resize(newCols: Int) {
      if (newCols == cells.size) return
      cells =
        Array(newCols) { idx ->
          if (idx < cells.size) cells[idx].copy() else Cell()
        }
      usedLength = min(usedLength, newCols)
    }

    fun clearRange(startCol: Int, endColExclusive: Int) {
      val s = startCol.coerceIn(0, cells.size)
      val e = endColExclusive.coerceIn(s, cells.size)
      for (i in s until e) {
        cells[i].reset()
      }
      if (e >= usedLength && s < usedLength) {
        usedLength = s
      }
      if (s == 0 && e >= cells.size) {
        usedLength = 0
      }
    }

    fun deleteChars(col: Int, count: Int) {
      val n = count.coerceAtLeast(1)
      if (col >= cells.size) return
      for (i in col until cells.size) {
        val src = i + n
        if (src < cells.size) {
          cells[i].copyFrom(cells[src])
        } else {
          cells[i].reset()
        }
      }
      usedLength = max(0, usedLength - n).coerceAtMost(cells.size)
    }

    fun insertBlankChars(col: Int, count: Int) {
      val n = count.coerceAtLeast(1)
      if (col >= cells.size) return
      for (i in cells.size - 1 downTo col) {
        val src = i - n
        if (src >= col) {
          cells[i].copyFrom(cells[src])
        } else {
          cells[i].reset()
        }
      }
      usedLength = min(cells.size, max(usedLength, col) + n)
    }

    fun toPlainString(): String {
      val end = usedLength.coerceIn(0, cells.size)
      if (end == 0) return ""
      val sb = StringBuilder(end)
      for (i in 0 until end) {
        sb.append(cells[i].ch)
      }
      return sb.toString()
    }

    fun toAnsiString(): String {
      val end = usedLength.coerceIn(0, cells.size)
      if (end == 0) return ""
      val sb = StringBuilder(end + 16)
      var activeCell: Cell? = null
      for (i in 0 until end) {
        val cell = cells[i]
        if (activeCell == null) {
          if (!cell.hasDefaultStyle()) {
            appendSgrPrefix(sb, cell)
            activeCell = cell
          }
        } else if (!activeCell.sameStyle(cell)) {
          sb.append("\u001B[0m")
          if (!cell.hasDefaultStyle()) {
            appendSgrPrefix(sb, cell)
            activeCell = cell
          } else {
            activeCell = null
          }
        }
        sb.append(cell.ch)
      }
      if (activeCell != null) {
        sb.append("\u001B[0m")
      }
      return sb.toString()
    }

    companion object {
      private fun appendSgrPrefix(sb: StringBuilder, cell: Cell) {
        val codes = mutableListOf<Int>()
        if (cell.bold) codes.add(1)
        if (cell.dim) codes.add(2)
        if (cell.italic) codes.add(3)
        if (cell.underline) codes.add(4)
        if (cell.fg != -1) codes.add(cell.fg)
        if (codes.isNotEmpty()) {
          sb.append("\u001B[")
          sb.append(codes.joinToString(";"))
          sb.append('m')
        }
      }
    }
  }

  var cols: Int = initialCols.coerceIn(20, 300)
    private set
  var rows: Int = initialRows.coerceIn(8, 120)
    private set

  var isAlternateScreen: Boolean = false
    private set

  private var primaryRows: MutableList<Row> = MutableList(rows) { Row(cols) }
  private var alternateRows: MutableList<Row> = MutableList(rows) { Row(cols) }
  private val scrollback: ArrayDeque<Row> = ArrayDeque()

  private var cursorRow: Int = 0
  private var cursorCol: Int = 0
  private var savedPrimaryRow: Int = 0
  private var savedPrimaryCol: Int = 0
  private var savedAltRow: Int = 0
  private var savedAltCol: Int = 0
  private var wrapPending: Boolean = false

  private var scrollTop: Int = 0
  private var scrollBottom: Int = rows - 1

  private var curFg: Int = -1
  private var curBold: Boolean = false
  private var curDim: Boolean = false
  private var curItalic: Boolean = false
  private var curUnderline: Boolean = false

  private val pendingEscape = StringBuilder()

  private fun activeRows(): MutableList<Row> =
    if (isAlternateScreen) alternateRows else primaryRows

  fun reset(clearScrollback: Boolean = true) {
    isAlternateScreen = false
    primaryRows = MutableList(rows) { Row(cols) }
    alternateRows = MutableList(rows) { Row(cols) }
    if (clearScrollback) scrollback.clear()
    cursorRow = 0
    cursorCol = 0
    savedPrimaryRow = 0
    savedPrimaryCol = 0
    savedAltRow = 0
    savedAltCol = 0
    wrapPending = false
    scrollTop = 0
    scrollBottom = rows - 1
    resetSgr()
    pendingEscape.setLength(0)
  }

  fun resize(newCols: Int, newRows: Int) {
    val clampedCols = newCols.coerceIn(20, 300)
    val clampedRows = newRows.coerceIn(8, 120)
    if (clampedCols == cols && clampedRows == rows) return

    primaryRows.forEach { it.resize(clampedCols) }
    alternateRows.forEach { it.resize(clampedCols) }
    scrollback.forEach { it.resize(clampedCols) }

    while (primaryRows.size < clampedRows) primaryRows.add(Row(clampedCols))
    while (primaryRows.size > clampedRows) {
      if (primaryRows.first().usedLength > 0 && !isAlternateScreen) {
        pushScrollback(primaryRows.removeAt(0))
      } else if (primaryRows.last().usedLength == 0) {
        primaryRows.removeAt(primaryRows.lastIndex)
      } else {
        pushScrollback(primaryRows.removeAt(0))
      }
    }

    while (alternateRows.size < clampedRows) alternateRows.add(Row(clampedCols))
    while (alternateRows.size > clampedRows) {
      alternateRows.removeAt(alternateRows.lastIndex)
    }

    cols = clampedCols
    rows = clampedRows
    cursorRow = cursorRow.coerceIn(0, rows - 1)
    cursorCol = cursorCol.coerceIn(0, cols - 1)
    savedPrimaryRow = savedPrimaryRow.coerceIn(0, rows - 1)
    savedPrimaryCol = savedPrimaryCol.coerceIn(0, cols - 1)
    savedAltRow = savedAltRow.coerceIn(0, rows - 1)
    savedAltCol = savedAltCol.coerceIn(0, cols - 1)
    scrollTop = 0
    scrollBottom = rows - 1
    wrapPending = false
  }

  fun isEmpty(): Boolean =
    scrollback.isEmpty() && activeRows().all { it.usedLength == 0 }

  fun feed(chunk: String): FeedResult {
    if (chunk.isEmpty()) return FeedResult()
    var screenCleared = false
    var completedLine = false

    for (ch in chunk) {
      if (pendingEscape.isNotEmpty()) {
        val result = consumeEscapeChar(ch)
        if (result.screenCleared) screenCleared = true
        if (result.completedLine) completedLine = true
        continue
      }

      when (ch) {
        '\u001B' -> {
          pendingEscape.append(ch)
        }
        '\r' -> {
          cursorCol = 0
          wrapPending = false
        }
        '\n' -> {
          if (newlineImpliesCr) cursorCol = 0
          lineFeed()
          completedLine = true
        }
        '\u000B', '\u000C' -> {
          if (newlineImpliesCr) cursorCol = 0
          lineFeed()
          completedLine = true
        }
        '\b' -> {
          wrapPending = false
          if (cursorCol > 0) cursorCol -= 1
        }
        '\t' -> {
          wrapPending = false
          val nextStop = ((cursorCol / 8) + 1) * 8
          val target = min(nextStop, cols - 1)
          while (cursorCol < target) {
            writePrintableChar(' ')
          }
        }
        '\u0007', '\u0000', '\u000E', '\u000F', '\u007F' -> Unit
        else -> {
          if (ch.code >= 32) {
            writePrintableChar(ch)
          }
        }
      }
    }

    return FeedResult(screenCleared = screenCleared, completedLine = completedLine)
  }

  private fun consumeEscapeChar(ch: Char): FeedResult {
    val len = pendingEscape.length
    if (len == 1) {
      when (ch) {
        '[', ']', '(', ')', '*', '+', '#' -> {
          pendingEscape.append(ch)
          return FeedResult()
        }
        '7' -> {
          saveCursor()
          pendingEscape.setLength(0)
          return FeedResult()
        }
        '8' -> {
          restoreCursor()
          pendingEscape.setLength(0)
          return FeedResult()
        }
        'M' -> {
          reverseIndex()
          pendingEscape.setLength(0)
          return FeedResult()
        }
        'D' -> {
          lineFeed()
          pendingEscape.setLength(0)
          return FeedResult(completedLine = true)
        }
        'E' -> {
          cursorCol = 0
          lineFeed()
          pendingEscape.setLength(0)
          return FeedResult(completedLine = true)
        }
        'c' -> {
          reset(clearScrollback = true)
          return FeedResult(screenCleared = true)
        }
        else -> {
          pendingEscape.setLength(0)
          return FeedResult()
        }
      }
    }

    val second = pendingEscape[1]
    if (second in charArrayOf('(', ')', '*', '+', '#')) {
      pendingEscape.setLength(0)
      return FeedResult()
    }

    if (second == ']') {
      // OSC sequence terminated by BEL (\u0007) or ST (\u001B\\)
      if (ch == '\u0007') {
        pendingEscape.setLength(0)
        return FeedResult()
      }
      if (ch == '\\' && pendingEscape.endsWith('\u001B')) {
        pendingEscape.setLength(0)
        return FeedResult()
      }
      pendingEscape.append(ch)
      if (pendingEscape.length > 2048) {
        pendingEscape.setLength(0)
      }
      return FeedResult()
    }

    if (second == '[') {
      if (ch == '\u001B') {
        pendingEscape.setLength(0)
        pendingEscape.append(ch)
        return FeedResult()
      }
      pendingEscape.append(ch)
      if (ch.code in 0x40..0x7E) {
        val body = pendingEscape.substring(2, pendingEscape.length - 1)
        pendingEscape.setLength(0)
        return dispatchCsi(body, ch)
      }
      if (pendingEscape.length > 128) {
        pendingEscape.setLength(0)
      }
      return FeedResult()
    }

    pendingEscape.setLength(0)
    return FeedResult()
  }

  private fun dispatchCsi(rawParams: String, cmd: Char): FeedResult {
    val isPrivate = rawParams.startsWith('?')
    val cleanParams = rawParams.removePrefix("?").removePrefix(">")
    val nums =
      if (cleanParams.isEmpty()) emptyList()
      else cleanParams.split(';').map { it.toIntOrNull() }

    fun param(index: Int, defaultVal: Int): Int =
      nums.getOrNull(index)?.takeIf { it > 0 } ?: defaultVal

    fun rawParam(index: Int, defaultVal: Int): Int =
      nums.getOrNull(index) ?: defaultVal

    if (isPrivate) {
      when (cmd) {
        'h' -> {
          if (nums.any { it == 1049 || it == 47 || it == 1047 }) {
            enterAlternateScreen(clear = nums.any { it == 1049 || it == 1047 })
          }
        }
        'l' -> {
          if (nums.any { it == 1049 || it == 47 || it == 1047 }) {
            exitAlternateScreen()
          }
        }
      }
      return FeedResult()
    }

    when (cmd) {
      'm' -> applySgr(nums)
      'A' -> {
        wrapPending = false
        cursorRow = (cursorRow - param(0, 1)).coerceAtLeast(scrollTop)
      }
      'B' -> {
        wrapPending = false
        cursorRow = (cursorRow + param(0, 1)).coerceAtMost(scrollBottom)
      }
      'C' -> {
        wrapPending = false
        cursorCol = (cursorCol + param(0, 1)).coerceAtMost(cols - 1)
      }
      'D' -> {
        wrapPending = false
        cursorCol = (cursorCol - param(0, 1)).coerceAtLeast(0)
      }
      'E' -> {
        wrapPending = false
        cursorRow = (cursorRow + param(0, 1)).coerceAtMost(scrollBottom)
        cursorCol = 0
      }
      'F' -> {
        wrapPending = false
        cursorRow = (cursorRow - param(0, 1)).coerceAtLeast(scrollTop)
        cursorCol = 0
      }
      'G', '`' -> {
        wrapPending = false
        cursorCol = (param(0, 1) - 1).coerceIn(0, cols - 1)
      }
      'd' -> {
        wrapPending = false
        cursorRow = (param(0, 1) - 1).coerceIn(0, rows - 1)
      }
      'H', 'f' -> {
        wrapPending = false
        cursorRow = (param(0, 1) - 1).coerceIn(0, rows - 1)
        cursorCol = (param(1, 1) - 1).coerceIn(0, cols - 1)
      }
      'J' -> {
        val mode = rawParam(0, 0)
        val screen = activeRows()
        when (mode) {
          0 -> {
            screen[cursorRow].clearRange(cursorCol, cols)
            for (r in cursorRow + 1 until rows) {
              screen[r].clearRange(0, cols)
            }
          }
          1 -> {
            for (r in 0 until cursorRow) {
              screen[r].clearRange(0, cols)
            }
            screen[cursorRow].clearRange(0, cursorCol + 1)
          }
          2 -> {
            screen.forEach { it.clearRange(0, cols) }
            if (!isAlternateScreen) {
              return FeedResult(screenCleared = true)
            }
          }
          3 -> {
            screen.forEach { it.clearRange(0, cols) }
            if (!isAlternateScreen) {
              scrollback.clear()
              return FeedResult(screenCleared = true)
            }
          }
        }
      }
      'K' -> {
        val mode = rawParam(0, 0)
        val row = activeRows()[cursorRow]
        when (mode) {
          0 -> row.clearRange(cursorCol, cols)
          1 -> row.clearRange(0, cursorCol + 1)
          2 -> row.clearRange(0, cols)
        }
      }
      'L' -> {
        val count = param(0, 1)
        if (cursorRow in scrollTop..scrollBottom) {
          scrollDownRegion(cursorRow, scrollBottom, count)
        }
      }
      'M' -> {
        val count = param(0, 1)
        if (cursorRow in scrollTop..scrollBottom) {
          scrollUpRegion(cursorRow, scrollBottom, count)
        }
      }
      'S' -> scrollUpRegion(scrollTop, scrollBottom, param(0, 1))
      'T' -> scrollDownRegion(scrollTop, scrollBottom, param(0, 1))
      '@' -> activeRows()[cursorRow].insertBlankChars(cursorCol, param(0, 1))
      'P' -> activeRows()[cursorRow].deleteChars(cursorCol, param(0, 1))
      'X' -> {
        val end = min(cols, cursorCol + param(0, 1))
        activeRows()[cursorRow].clearRange(cursorCol, end)
      }
      'r' -> {
        val top = (param(0, 1) - 1).coerceIn(0, rows - 1)
        val bottom = (param(1, rows) - 1).coerceIn(top, rows - 1)
        scrollTop = top
        scrollBottom = bottom
        cursorRow = 0
        cursorCol = 0
        wrapPending = false
      }
      's' -> saveCursor()
      'u' -> restoreCursor()
    }
    return FeedResult()
  }

  private fun applySgr(nums: List<Int?>) {
    if (nums.isEmpty()) {
      resetSgr()
      return
    }
    var i = 0
    while (i < nums.size) {
      val code = nums[i] ?: 0
      when (code) {
        0 -> resetSgr()
        1 -> curBold = true
        2 -> curDim = true
        3 -> curItalic = true
        4 -> curUnderline = true
        22 -> {
          curBold = false
          curDim = false
        }
        23 -> curItalic = false
        24 -> curUnderline = false
        in 30..37, in 90..97 -> curFg = code
        39 -> curFg = -1
        38 -> {
          val mode = nums.getOrNull(i + 1)
          if (mode == 5) {
            val n = nums.getOrNull(i + 2) ?: 7
            curFg = map256ToAnsiFg(n)
            i += 2
          } else if (mode == 2) {
            val r = nums.getOrNull(i + 2) ?: 255
            val g = nums.getOrNull(i + 3) ?: 255
            val b = nums.getOrNull(i + 4) ?: 255
            curFg = mapRgbToAnsiFg(r, g, b)
            i += 4
          }
        }
        48 -> {
          val mode = nums.getOrNull(i + 1)
          if (mode == 5) i += 2
          else if (mode == 2) i += 4
        }
      }
      i++
    }
  }

  private fun resetSgr() {
    curFg = -1
    curBold = false
    curDim = false
    curItalic = false
    curUnderline = false
  }

  private fun map256ToAnsiFg(n: Int): Int =
    when {
      n in 0..7 -> 30 + n
      n in 8..15 -> 90 + (n - 8)
      n in 232..255 -> if (n < 244) 30 else 37
      n in 16..231 -> {
        val c = n - 16
        val r = (c / 36) * 51
        val g = ((c / 6) % 6) * 51
        val b = (c % 6) * 51
        mapRgbToAnsiFg(r, g, b)
      }
      else -> -1
    }

  private fun mapRgbToAnsiFg(r: Int, g: Int, b: Int): Int {
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    if (maxC - minC < 32) {
      return when {
        maxC < 75 -> 90
        maxC < 170 -> 37
        else -> 97
      }
    }
    val bright = maxC > 160
    val rBit = if (r >= maxC / 2 + 24) 1 else 0
    val gBit = if (g >= maxC / 2 + 24) 2 else 0
    val bBit = if (b >= maxC / 2 + 24) 4 else 0
    return (if (bright) 90 else 30) + (rBit or gBit or bBit)
  }

  private fun writePrintableChar(ch: Char) {
    if (wrapPending) {
      cursorCol = 0
      lineFeed()
      wrapPending = false
    }
    val row = activeRows()[cursorRow]
    val cell = row.cells[cursorCol]
    cell.ch = ch
    cell.fg = curFg
    cell.bold = curBold
    cell.dim = curDim
    cell.italic = curItalic
    cell.underline = curUnderline
    if (cursorCol + 1 > row.usedLength) {
      row.usedLength = cursorCol + 1
    }
    if (cursorCol >= cols - 1) {
      wrapPending = true
    } else {
      cursorCol += 1
    }
  }

  private fun lineFeed() {
    wrapPending = false
    if (cursorRow >= scrollBottom) {
      scrollUpRegion(scrollTop, scrollBottom, 1)
    } else if (cursorRow < rows - 1) {
      cursorRow += 1
    }
  }

  private fun reverseIndex() {
    wrapPending = false
    if (cursorRow <= scrollTop) {
      scrollDownRegion(scrollTop, scrollBottom, 1)
    } else if (cursorRow > 0) {
      cursorRow -= 1
    }
  }

  private fun scrollUpRegion(top: Int, bottom: Int, count: Int) {
    val screen = activeRows()
    val safeTop = top.coerceIn(0, rows - 1)
    val safeBottom = bottom.coerceIn(safeTop, rows - 1)
    val steps = count.coerceAtLeast(1).coerceAtMost(safeBottom - safeTop + 1)
    repeat(steps) {
      val evicted = screen.removeAt(safeTop)
      if (!isAlternateScreen && safeTop == 0) {
        pushScrollback(evicted)
      }
      screen.add(safeBottom, Row(cols))
    }
  }

  private fun scrollDownRegion(top: Int, bottom: Int, count: Int) {
    val screen = activeRows()
    val safeTop = top.coerceIn(0, rows - 1)
    val safeBottom = bottom.coerceIn(safeTop, rows - 1)
    val steps = count.coerceAtLeast(1).coerceAtMost(safeBottom - safeTop + 1)
    repeat(steps) {
      screen.removeAt(safeBottom)
      screen.add(safeTop, Row(cols))
    }
  }

  private fun pushScrollback(row: Row) {
    if (maxScrollback <= 0) return
    scrollback.addLast(row)
    while (scrollback.size > maxScrollback) {
      scrollback.removeFirst()
    }
  }

  private fun enterAlternateScreen(clear: Boolean) {
    if (!isAlternateScreen) {
      savedPrimaryRow = cursorRow
      savedPrimaryCol = cursorCol
      isAlternateScreen = true
      if (clear) {
        alternateRows = MutableList(rows) { Row(cols) }
        cursorRow = 0
        cursorCol = 0
      } else {
        cursorRow = savedAltRow.coerceIn(0, rows - 1)
        cursorCol = savedAltCol.coerceIn(0, cols - 1)
      }
      scrollTop = 0
      scrollBottom = rows - 1
      wrapPending = false
    } else if (clear) {
      alternateRows.forEach { it.clearRange(0, cols) }
      cursorRow = 0
      cursorCol = 0
      wrapPending = false
    }
  }

  private fun exitAlternateScreen() {
    if (!isAlternateScreen) return
    savedAltRow = cursorRow
    savedAltCol = cursorCol
    isAlternateScreen = false
    cursorRow = savedPrimaryRow.coerceIn(0, rows - 1)
    cursorCol = savedPrimaryCol.coerceIn(0, cols - 1)
    scrollTop = 0
    scrollBottom = rows - 1
    wrapPending = false
  }

  private fun saveCursor() {
    if (isAlternateScreen) {
      savedAltRow = cursorRow
      savedAltCol = cursorCol
    } else {
      savedPrimaryRow = cursorRow
      savedPrimaryCol = cursorCol
    }
  }

  private fun restoreCursor() {
    wrapPending = false
    if (isAlternateScreen) {
      cursorRow = savedAltRow.coerceIn(0, rows - 1)
      cursorCol = savedAltCol.coerceIn(0, cols - 1)
    } else {
      cursorRow = savedPrimaryRow.coerceIn(0, rows - 1)
      cursorCol = savedPrimaryCol.coerceIn(0, cols - 1)
    }
  }

  fun toAnsiLines(): List<String> = renderLines { it.toAnsiString() }

  fun toPlainLines(): List<String> = renderLines { it.toPlainString() }

  private fun renderLines(serializer: (Row) -> String): List<String> {
    val out = mutableListOf<String>()
    if (!isAlternateScreen) {
      scrollback.forEach { out.add(serializer(it)) }
    }
    val screen = activeRows()
    var lastUsedRow = -1
    for (r in screen.indices.reversed()) {
      if (screen[r].usedLength > 0) {
        lastUsedRow = r
        break
      }
    }
    if (lastUsedRow < 0) {
      return out
    }
    for (r in 0..lastUsedRow) {
      out.add(serializer(screen[r]))
    }
    return out
  }
}
