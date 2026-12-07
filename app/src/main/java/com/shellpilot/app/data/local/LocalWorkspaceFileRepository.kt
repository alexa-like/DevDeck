package com.shellpilot.app.data.local

import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import com.shellpilot.app.domain.security.PathSanitizer
import com.shellpilot.app.domain.security.PathSecurityException
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Real scoped on-device project storage backed by app-private filesDir.
 * Every path is validated through [PathSanitizer] to prevent directory traversal or root escape.
 */
class LocalWorkspaceFileRepository(
  private val workspacesBaseDir: File,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val legacyMigrationSourceDir: File? = null,
) : WorkspaceFileRepository {

  private val mutex = Mutex()
  private val treeFlows = ConcurrentHashMap<String, MutableStateFlow<List<FileNode>>>()
  private val fileBadges = ConcurrentHashMap<String, MutableMap<String, String>>()

  private fun projectDir(projectId: String): File {
    if (!PROJECT_ID_REGEX.matches(projectId)) {
      throw PathSecurityException("Invalid project identifier: $projectId")
    }
    return File(workspacesBaseDir, projectId).canonicalFile
  }

  override fun projectRootDir(projectId: String): File? =
    runCatching { projectDir(projectId) }.getOrNull()

  private fun sanitizerFor(projectId: String): PathSanitizer = PathSanitizer(projectDir(projectId))

  private fun flowFor(projectId: String): MutableStateFlow<List<FileNode>> =
    treeFlows.getOrPut(projectId) { MutableStateFlow(emptyList()) }

  override fun observeFileTree(projectId: String): Flow<List<FileNode>> =
    flowFor(projectId).asStateFlow()

  override suspend fun refreshFileTree(projectId: String) {
    mutex.withLock {
      withContext(ioDispatcher) {
        if (projectDir(projectId).exists()) {
          refreshTreeLocked(projectId)
        }
      }
    }
  }

  override suspend fun ensureProjectInitialized(projectId: String) {
    mutex.withLock {
      withContext(ioDispatcher) {
        val root = projectDir(projectId)
        migrateLegacyProjectLocked(projectId, root)
        if (!root.exists()) {
          root.mkdirs()
          seedStarterFiles(projectId, root)
        } else if (root.listFiles().isNullOrEmpty()) {
          seedStarterFiles(projectId, root)
        }
        refreshTreeLocked(projectId)
      }
    }
  }

  private fun migrateLegacyProjectLocked(projectId: String, targetRoot: File) {
    val legacyBase = legacyMigrationSourceDir ?: return
    val legacyProject = File(legacyBase, projectId)
    if (!legacyProject.exists() || !legacyProject.isDirectory) return
    val targetCanonical = targetRoot.canonicalFile
    val legacyCanonical = legacyProject.canonicalFile
    if (legacyCanonical == targetCanonical) return
    if (!targetCanonical.exists()) {
      targetCanonical.mkdirs()
    }
    copyMissingFilesRecursively(source = legacyCanonical, target = targetCanonical)
  }

  private fun copyMissingFilesRecursively(source: File, target: File) {
    val entries = source.listFiles().orEmpty()
    for (entry in entries) {
      if (entry.name in IGNORED_DIR_NAMES) continue
      val dest = File(target, entry.name)
      if (entry.isDirectory) {
        if (!dest.exists()) dest.mkdirs()
        if (dest.isDirectory) {
          copyMissingFilesRecursively(entry, dest)
        }
      } else if (!dest.exists()) {
        runCatching {
          dest.parentFile?.mkdirs()
          entry.inputStream().use { input ->
            dest.outputStream().use { output -> input.copyTo(output) }
          }
        }
      }
    }
  }

  override suspend fun listDir(
    projectId: String,
    relativePath: String,
    depth: Int,
  ): Result<List<FileNode>> =
    withContext(ioDispatcher) {
      runCatching {
        ensureProjectInitialized(projectId)
        val sanitizer = sanitizerFor(projectId)
        val target =
          if (relativePath.isBlank() || relativePath == ".") {
            sanitizer.canonicalRoot
          } else {
            sanitizer.resolveSafe(relativePath)
          }
        if (!target.exists() || !target.isDirectory) {
          throw IllegalArgumentException("Directory does not exist: $relativePath")
        }
        val badges = fileBadges[projectId].orEmpty()
        val nodes = mutableListOf<FileNode>()
        collectNodes(
          root = sanitizer.canonicalRoot,
          dir = target,
          currentDepth = 0,
          maxDepth = depth.coerceAtLeast(1),
          badges = badges,
          out = nodes,
        )
        nodes
      }
    }

  override suspend fun readFile(projectId: String, relativePath: String): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        ensureProjectInitialized(projectId)
        val sanitizer = sanitizerFor(projectId)
        val target = sanitizer.resolveSafe(relativePath)
        if (!target.exists() || target.isDirectory) {
          throw IllegalArgumentException("File does not exist: $relativePath")
        }
        target.readText(Charsets.UTF_8)
      }
    }

  override suspend fun writeFile(
    projectId: String,
    relativePath: String,
    content: String,
  ): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val root = projectDir(projectId)
          if (!root.exists()) root.mkdirs()
          val sanitizer = sanitizerFor(projectId)
          val target = sanitizer.resolveSafe(relativePath)
          val existed = target.exists()
          target.parentFile?.let { parent ->
            if (!parent.exists()) parent.mkdirs()
          }
          target.writeText(content, Charsets.UTF_8)
          val normalized = sanitizer.toRelativePath(target)
          val badges = fileBadges.getOrPut(projectId) { ConcurrentHashMap() }
          badges[normalized] = if (existed) "M" else "A"
          refreshTreeLocked(projectId)
        }
      }
    }

  override suspend fun deleteFile(projectId: String, relativePath: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val sanitizer = sanitizerFor(projectId)
          val target = sanitizer.resolveSafe(relativePath)
          if (!target.exists()) {
            throw IllegalArgumentException("Target does not exist: $relativePath")
          }
          if (target == sanitizer.canonicalRoot) {
            throw PathSecurityException("Cannot delete workspace root directory.")
          }
          val normalized = sanitizer.toRelativePath(target)
          if (!target.deleteRecursively()) {
            throw IllegalStateException("Failed to delete $relativePath")
          }
          fileBadges[projectId]?.remove(normalized)
          refreshTreeLocked(projectId)
        }
      }
    }

  override suspend fun createDir(projectId: String, relativePath: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val root = projectDir(projectId)
          if (!root.exists()) root.mkdirs()
          val sanitizer = sanitizerFor(projectId)
          val target = sanitizer.resolveSafe(relativePath)
          if (target.exists() && !target.isDirectory) {
            throw IllegalStateException("A file already exists at $relativePath")
          }
          if (!target.exists() && !target.mkdirs()) {
            throw IllegalStateException("Failed to create directory $relativePath")
          }
          val normalized = sanitizer.toRelativePath(target)
          val badges = fileBadges.getOrPut(projectId) { ConcurrentHashMap() }
          badges[normalized] = "A"
          refreshTreeLocked(projectId)
        }
      }
    }

  suspend fun deleteWorkspace(projectId: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val root = projectDir(projectId)
          if (root.exists()) {
            root.deleteRecursively()
          }
          fileBadges.remove(projectId)
          treeFlows.remove(projectId)
          Unit
        }
      }
    }

  private fun refreshTreeLocked(projectId: String) {
    val root = projectDir(projectId)
    val badges = fileBadges[projectId].orEmpty()
    val nodes = mutableListOf<FileNode>()
    if (root.exists()) {
      collectNodes(
        root = root,
        dir = root,
        currentDepth = 0,
        maxDepth = 8,
        badges = badges,
        out = nodes,
      )
    }
    flowFor(projectId).value = nodes
  }

  private fun collectNodes(
    root: File,
    dir: File,
    currentDepth: Int,
    maxDepth: Int,
    badges: Map<String, String>,
    out: MutableList<FileNode>,
  ) {
    if (out.size >= MAX_TREE_NODES) return
    val children =
      dir.listFiles()
        ?.filter { child -> !(child.isDirectory && child.name in IGNORED_DIR_NAMES) }
        ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
        .orEmpty()
    val canonicalRoot = root.canonicalFile
    for (child in children) {
      if (out.size >= MAX_TREE_NODES) break
      val rel = child.canonicalFile.relativeTo(canonicalRoot).invariantSeparatorsPath
      out.add(
        FileNode(
          path = rel,
          name = child.name,
          isDirectory = child.isDirectory,
          depth = currentDepth,
          statusBadge = badges[rel],
          isExpanded = currentDepth < 3,
        )
      )
      if (child.isDirectory && currentDepth + 1 < maxDepth && out.size < MAX_TREE_NODES) {
        collectNodes(canonicalRoot, child, currentDepth + 1, maxDepth, badges, out)
      }
    }
  }

  private fun seedStarterFiles(projectId: String, root: File) {
    when (projectId) {
      "proj-cli" -> {
        writeSeed(
          root,
          "src/main.rs",
          """
          use std::env;

          fn main() {
              let port = env::var("SANDBOX_PORT").unwrap_or_else(|_| "8443".to_string());
              println!("[daemon] listening on wss://0.0.0.0:{}", port);
          }
          """.trimIndent(),
        )
        writeSeed(
          root,
          "scripts/healthcheck.sh",
          """
          #!/usr/bin/env bash
          set -euo pipefail
          echo "sandbox-daemon: ok"
          """.trimIndent(),
        )
        writeSeed(
          root,
          "Cargo.toml.json",
          """
          {
            "package": "rust-sandbox-daemon",
            "version": "0.1.0",
            "isolation": "seccomp-bpf"
          }
          """.trimIndent(),
        )
      }

      "proj-k8s" -> {
        writeSeed(
          root,
          "audit/policy_check.py",
          """
          import json

          def verify_network_policy(policy: dict) -> bool:
              # Enforce zero public egress by default
              return policy.get("egress", "deny") == "deny"

          if __name__ == "__main__":
              sample = {"egress": "deny", "namespace": "sandbox"}
              print(json.dumps({"valid": verify_network_policy(sample)}))
          """.trimIndent(),
        )
        writeSeed(
          root,
          "manifests/sandbox_policy.json",
          """
          {
            "kind": "NetworkPolicy",
            "namespace": "shellpilot-sandbox",
            "egress": "deny",
            "allowPorts": [443]
          }
          """.trimIndent(),
        )
      }

      else -> {
        if (projectId == "proj-api") {
          writeSeed(
            root,
            "server/src/auth/jwt_guard.ts",
            """
            // Edge Gateway JWT verification middleware
            export interface JwtHeader {
              alg: string;
              kid?: string;
            }

            export async function verifyBearerToken(header: JwtHeader, token: string): Promise<boolean> {
              const keyId = header.kid;
              // TODO: reject missing kid before cache lookup
              const signingKey = jwksCache.getOrDefault(keyId);
              if (!token || !signingKey) {
                return false;
              }
              return verifySignature(token, signingKey);
            }
            """.trimIndent(),
          )
          writeSeed(
            root,
            "server/src/auth/jwt_guard.test.ts",
            """
            import { verifyBearerToken } from "./jwt_guard";

            async function runTests() {
              const ok = await verifyBearerToken({ alg: "EdDSA", kid: "key-2026" }, "valid.jwt.token");
              console.log("jwt_guard_ok:", ok);
            }

            runTests();
            """.trimIndent(),
          )
          writeSeed(
            root,
            "server/src/routes/health.ts",
            """
            export function healthHandler() {
              return { status: "ok", sandbox: "isolated" };
            }
            """.trimIndent(),
          )
          writeSeed(
            root,
            "server/package.json",
            """
            {
              "name": "edge-gateway-ts",
              "version": "1.0.0",
              "scripts": {
                "test": "vitest run",
                "lint": "tsc --noEmit"
              }
            }
            """.trimIndent(),
          )
          writeSeed(
            root,
            "sandbox.Dockerfile",
            """
            FROM node:22-alpine
            WORKDIR /workspace
            COPY server/package.json ./
            USER node
            CMD ["npm", "test"]
            """.trimIndent(),
          )
        } else {
          writeSeed(
            root,
            "README.md",
            """
            # ShellPilot Workspace ($projectId)

            Use the Files tab to create or edit files, or pull a GitHub repository from the Keys tab.
            """.trimIndent(),
          )
        }
      }
    }
  }

  private fun writeSeed(root: File, relativePath: String, content: String) {
    val file = File(root, relativePath)
    file.parentFile?.mkdirs()
    file.writeText(content.trimEnd() + "\n", Charsets.UTF_8)
  }

  companion object {
    private val PROJECT_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,64}$")
    private const val MAX_TREE_NODES = 1000
    internal val IGNORED_DIR_NAMES =
      setOf(
        "node_modules",
        ".git",
        ".next",
        ".nuxt",
        "__pycache__",
        ".venv",
        "venv",
        ".gradle",
        ".cache",
        "target",
      )
  }
}
