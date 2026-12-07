package com.shellpilot.app.domain.security

import java.io.File
import java.nio.file.Files

class PathSecurityException(message: String) : SecurityException(message)

/**
 * Enforces strict path containment inside an active project's workspace root.
 * Blocks directory traversal (`..`), absolute system paths, null bytes, and symlinks
 * that resolve outside [workspaceRoot].
 */
class PathSanitizer(workspaceRoot: File) {
  val canonicalRoot: File = workspaceRoot.canonicalFile

  fun resolveSafe(
    rawPath: String,
    allowRootItself: Boolean = false,
  ): File {
    val trimmed = rawPath.trim()
    if (trimmed.isEmpty()) {
      if (allowRootItself) return canonicalRoot
      throw PathSecurityException("Path cannot be empty.")
    }
    if (trimmed.indexOf('\u0000') >= 0) {
      throw PathSecurityException("Null byte detected in path: $rawPath")
    }
    if (trimmed.contains("://")) {
      throw PathSecurityException("URI schemes are prohibited in workspace paths: $rawPath")
    }

    val normalizedInput = trimmed.replace('\\', '/')
    if (normalizedInput.startsWith("/")) {
      throw PathSecurityException("Absolute paths outside workspace root are blocked: $rawPath")
    }

    val segments = normalizedInput.split('/').filter { it.isNotEmpty() }
    if (segments.isEmpty()) {
      if (allowRootItself) return canonicalRoot
      throw PathSecurityException("Path resolves to empty segments: $rawPath")
    }

    for (segment in segments) {
      if (segment == "." || segment == "..") {
        throw PathSecurityException("Directory traversal segment '$segment' blocked in path: $rawPath")
      }
      if (BLOCKED_SYSTEM_SEGMENTS.contains(segment.lowercase()) && segments.first() == segment && normalizedInput.startsWith("/")) {
        throw PathSecurityException("Restricted system path blocked: $rawPath")
      }
    }

    var cursor = canonicalRoot
    for (segment in segments) {
      cursor = File(cursor, segment)
      verifyNotEscapingSymlink(cursor)
    }

    val canonicalTarget = cursor.canonicalFile
    ensureInsideRoot(canonicalTarget, rawPath)
    return canonicalTarget
  }

  fun toRelativePath(file: File): String {
    val canonicalTarget = file.canonicalFile
    ensureInsideRoot(canonicalTarget, file.path)
    if (canonicalTarget == canonicalRoot) return ""
    return canonicalTarget.relativeTo(canonicalRoot).invariantSeparatorsPath
  }

  private fun verifyNotEscapingSymlink(candidate: File) {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
      if (Files.isSymbolicLink(candidate.toPath())) {
        val linkTarget = candidate.canonicalFile
        ensureInsideRoot(linkTarget, candidate.path)
      }
    } else if (candidate.exists()) {
      val absolute = candidate.absoluteFile
      val canonical = candidate.canonicalFile
      if (absolute.path != canonical.path) {
        ensureInsideRoot(canonical, candidate.path)
      }
    }
  }

  private fun ensureInsideRoot(canonicalTarget: File, originalPath: String) {
    val rootPath = canonicalRoot.path
    val targetPath = canonicalTarget.path
    val isSame = targetPath == rootPath
    val isChild = targetPath.startsWith(rootPath + File.separator)
    if (!isSame && !isChild) {
      throw PathSecurityException(
        "Security violation: '$originalPath' escapes workspace root '$rootPath'"
      )
    }
  }

  companion object {
    private val BLOCKED_SYSTEM_SEGMENTS = setOf("etc", "system", "proc", "sys", "dev", "root")
  }
}
