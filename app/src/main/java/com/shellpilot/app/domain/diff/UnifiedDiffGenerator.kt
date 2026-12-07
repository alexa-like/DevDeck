package com.shellpilot.app.domain.diff

import com.shellpilot.app.domain.model.DiffLine
import com.shellpilot.app.domain.model.DiffLineType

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

    var prefix = 0
    val minLen = minOf(m, n)
    while (prefix < minLen && oldLines[prefix] == newLines[prefix]) {
      prefix++
    }

    var suffix = 0
    while (
      suffix < (minLen - prefix) &&
        oldLines[m - 1 - suffix] == newLines[n - 1 - suffix]
    ) {
      suffix++
    }

    val result = ArrayList<DiffOp>(maxOf(m, n))
    for (k in 0 until prefix) {
      result.add(DiffOp.Equal(oldLines[k]))
    }

    val oldMidEnd = m - suffix
    val newMidEnd = n - suffix
    val midM = oldMidEnd - prefix
    val midN = newMidEnd - prefix

    if (midM > 0 || midN > 0) {
      val matrixCells = midM.toLong() * midN.toLong()
      if (matrixCells <= MAX_LCS_MATRIX_CELLS) {
        val dp = Array(midM + 1) { IntArray(midN + 1) }
        for (i in midM - 1 downTo 0) {
          val oldLine = oldLines[prefix + i]
          for (j in midN - 1 downTo 0) {
            dp[i][j] =
              if (oldLine == newLines[prefix + j]) {
                dp[i + 1][j + 1] + 1
              } else {
                maxOf(dp[i + 1][j], dp[i][j + 1])
              }
          }
        }

        var i = 0
        var j = 0
        while (i < midM && j < midN) {
          when {
            oldLines[prefix + i] == newLines[prefix + j] -> {
              result.add(DiffOp.Equal(oldLines[prefix + i]))
              i++
              j++
            }
            dp[i + 1][j] >= dp[i][j + 1] -> {
              result.add(DiffOp.Delete(oldLines[prefix + i]))
              i++
            }
            else -> {
              result.add(DiffOp.Insert(newLines[prefix + j]))
              j++
            }
          }
        }
        while (i < midM) {
          result.add(DiffOp.Delete(oldLines[prefix + i]))
          i++
        }
        while (j < midN) {
          result.add(DiffOp.Insert(newLines[prefix + j]))
          j++
        }
      } else {
        // Linear-space fallback for very large changed regions to avoid OOM/ANR
        for (i in prefix until oldMidEnd) {
          result.add(DiffOp.Delete(oldLines[i]))
        }
        for (j in prefix until newMidEnd) {
          result.add(DiffOp.Insert(newLines[j]))
        }
      }
    }

    for (k in (m - suffix) until m) {
      result.add(DiffOp.Equal(oldLines[k]))
    }
    return result
  }

  private const val MAX_LCS_MATRIX_CELLS = 400_000L
}
