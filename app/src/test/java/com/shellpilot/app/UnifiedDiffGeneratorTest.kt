package com.shellpilot.app

import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.DiffLineType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedDiffGeneratorTest {
  @Test
  fun `computeDiff identifies added, removed, and context lines`() {
    val oldText =
      """
      const keyId = header.kid;
      const signingKey = jwksCache.getOrDefault(keyId);
      return verify(token, signingKey);
      """.trimIndent()
    val newText =
      """
      const keyId = header.kid;
      if (!keyId) throw new Error("MISSING_KID");
      const signingKey = await jwksCache.getStrict(keyId);
      return verify(token, signingKey);
      """.trimIndent()

    val diff = UnifiedDiffGenerator.computeDiff(oldText, newText, "server/src/auth/jwt_guard.ts")
    assertEquals(1, diff.removedCount)
    assertEquals(2, diff.addedCount)
    assertTrue(diff.header.contains("--- a/server/src/auth/jwt_guard.ts"))
    assertTrue(diff.lines.any { it.type == DiffLineType.REMOVED })
    assertTrue(diff.lines.any { it.type == DiffLineType.ADDED })
  }
}
