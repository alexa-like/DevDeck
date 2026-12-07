package com.example.domain.diff

import com.example.domain.model.DiffLine
import com.example.domain.model.DiffLineType

data class UnifiedDiffResult(
  val filePath: String,
  val header: String,
  val lines: List<DiffLine>,
  val addedCount: Int,
  val removedCount: Int,
) {
  val hasChanges: Boolean
    get() = addedCount > 0 || removedCount > 0
}

/**
 * Computes line-by-line Unified Diff hunks using an LCS alignment matrix.
 */
object UnifiedDiffGenerator {

  fun computeDiff(
    oldContent: String,
    newContent: String,
    filePath: String,
    contextRadius: Int = 2,
  ): UnifiedDiffResult {
    val oldLines = splitLines(oldContent)
    val newLines = splitLines(newContent)

    val ops = computeLcsOperations(oldLines, newLines)
    val allDiffLines = mutableListOf<DiffLine>()
    var oldLineNo = 1
    var newLineNo = 1
    var added = 0
    var removed = 0

    for (op in ops) {
      when (op) {
        is DiffOp.Equal -> {
          allDiffLines.add(
            DiffLine(
              lineNumber = newLineNo.toString(),
              type = DiffLineType.CONTEXT,
              content = op.text,
            )
          )
          oldLineNo++
          newLineNo++
        }
        is DiffOp.Delete -> {
          allDiffLines.add(
            DiffLine(
              lineNumber = oldLineNo.toString(),
              type = DiffLineType.REMOVED,
              content = op.text,
            )
          )
          oldLineNo++
          removed++
        }
        is DiffOp.Insert -> {
          allDiffLines.add(
            DiffLine(
              lineNumber = newLineNo.toString(),
              type = DiffLineType.ADDED,
              content = op.text,
            )
          )
          newLineNo++
          added++
        }
      }
    }

    val filteredLines = filterWithContext(allDiffLines, contextRadius)
    val header =
      "--- a/$filePath\n+++ b/$filePath\n@@ -1,${oldLines.size} +1,${newLines.size} @@"

    return UnifiedDiffResult(
      filePath = filePath,
      header = header,
      lines = filteredLines,
      addedCount = added,
      removedCount = removed,
    )
  }

  private fun splitLines(content: String): List<String> {
    if (content.isEmpty()) return emptyList()
    return content.replace("\r\n", "\n").split("\n")
  }

  private fun filterWithContext(
    allLines: List<DiffLine>,
    contextRadius: Int,
  ): List<DiffLine> {
    val changedIndices =
      allLines.indices.filter { allLines[it].type != DiffLineType.CONTEXT }
    if (changedIndices.isEmpty()) return allLines.take(8)

    val keep = BooleanArray(allLines.size)
    for (idx in changedIndices) {
      val start = maxOf(0, idx - contextRadius)
      val end = minOf(allLines.lastIndex, idx + contextRadius)
      for (i in start..end) keep[i] = true
    }

    return allLines.indices.filter { keep[it] }.map { allLines[it] }
  }

  private sealed interface DiffOp {
    data class Equal(val text: String) : DiffOp
    data class Delete(val text: String) : DiffOp
    data class Insert(val text: String) : DiffOp
  }

  private fun computeLcsOperations(
    oldLines: List<String>,
    newLines: List<String>,
  ): List<DiffOp> {
    val m = oldLines.size
    val n = newLines.size
    val dp = Array(m + 1) { IntArray(n + 1) }

    for (i in m - 1 downTo 0) {
      for (j in n - 1 downTo 0) {
        dp[i][j] =
          if (oldLines[i] == newLines[j]) {
            dp[i + 1][j + 1] + 1
          } else {
            maxOf(dp[i + 1][j], dp[i][j + 1])
          }
      }
    }

    val result = mutableListOf<DiffOp>()
    var i = 0
    var j = 0
    while (i < m && j < n) {
      when {
        oldLines[i] == newLines[j] -> {
          result.add(DiffOp.Equal(oldLines[i]))
          i++
          j++
        }
        dp[i + 1][j] >= dp[i][j + 1] -> {
          result.add(DiffOp.Delete(oldLines[i]))
          i++
        }
        else -> {
          result.add(DiffOp.Insert(newLines[j]))
          j++
        }
      }
    }
    while (i < m) {
      result.add(DiffOp.Delete(oldLines[i]))
      i++
    }
    while (j < n) {
      result.add(DiffOp.Insert(newLines[j]))
      j++
    }
    return result
  }
}
