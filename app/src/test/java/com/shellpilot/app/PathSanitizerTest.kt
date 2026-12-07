package com.shellpilot.app

import com.shellpilot.app.domain.security.PathSanitizer
import com.shellpilot.app.domain.security.PathSecurityException
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PathSanitizerTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `resolveSafe permits nested relative workspace paths`() {
    val root = tempFolder.newFolder("proj")
    val sanitizer = PathSanitizer(root)
    val resolved = sanitizer.resolveSafe("server/src/auth/jwt_guard.ts")
    assertTrue(resolved.path.startsWith(root.canonicalPath))
    assertEquals("server/src/auth/jwt_guard.ts", sanitizer.toRelativePath(resolved))
  }

  @Test(expected = PathSecurityException::class)
  fun `resolveSafe blocks dot-dot traversal`() {
    val root = tempFolder.newFolder("proj")
    val sanitizer = PathSanitizer(root)
    sanitizer.resolveSafe("../secrets.txt")
  }

  @Test(expected = PathSecurityException::class)
  fun `resolveSafe blocks absolute system paths`() {
    val root = tempFolder.newFolder("proj")
    val sanitizer = PathSanitizer(root)
    sanitizer.resolveSafe("/etc/passwd")
  }

  @Test(expected = PathSecurityException::class)
  fun `resolveSafe blocks symlinks escaping workspace root`() {
    val root = tempFolder.newFolder("proj")
    val outside = tempFolder.newFile("outside_secret.txt")
    val link = File(root, "escape_link.txt")
    Files.createSymbolicLink(link.toPath(), outside.toPath())

    val sanitizer = PathSanitizer(root)
    sanitizer.resolveSafe("escape_link.txt")
  }
}
