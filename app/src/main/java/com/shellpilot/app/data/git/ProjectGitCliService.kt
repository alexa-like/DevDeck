package com.shellpilot.app.data.git

import com.shellpilot.app.data.sandbox.ProotProcessRunner
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.GitCommitSummary
import com.shellpilot.app.domain.model.GitFileChange
import com.shellpilot.app.domain.model.GitFileChangeStatus
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import com.shellpilot.app.domain.security.PathSanitizer
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Executes real project-scoped Git commands inside each workspace's PRoot directory
 * (`/root/projects/<projectId>`) with strict path sanitization and zero-leak credential injection.
 */
class ProjectGitCliService(
  private val fileRepository: WorkspaceFileRepository,
  private val keyVault: KeyVaultRepository,
  private val prootProcessRunnerProvider: () -> ProotProcessRunner?,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

  fun isRepoInitializedOnDisk(projectId: String): Boolean {
    val root = fileRepository.projectRootDir(projectId) ?: return false
    return File(root, ".git").exists()
  }

  suspend fun inspectStatus(
    projectId: String,
    boundRepoFullName: String?,
    fallbackBranch: String,
  ): Result<GitWorkspaceSyncState> =
    withContext(ioDispatcher) {
      runCatching {
        val hasDotGit = isRepoInitializedOnDisk(projectId)
        val runner = prootProcessRunnerProvider()
        if (runner == null || !runner.isReadyForExecution()) {
          return@runCatching GitWorkspaceSyncState(
            boundRepoFullName = boundRepoFullName,
            branch = fallbackBranch,
            isGitRepoInitialized = hasDotGit,
            isLocalGitAvailable = false,
            lastSyncMessage =
              if (hasDotGit) "Local .git found. Install Ubuntu PRoot in Runtime to run Git CLI."
              else "Install Ubuntu PRoot or connect GitHub to track Git changes.",
          )
        }

        val combinedScript =
          """
          if ! command -v git >/dev/null 2>&1; then
            echo "__SP_NO_GIT__"
          elif [ "${'$'}(git rev-parse --is-inside-work-tree 2>/dev/null)" != "true" ]; then
            echo "__SP_NO_REPO__"
          else
            echo "__SP_STATUS__"
            git status --porcelain=v1 -b
            echo "__SP_REMOTE__"
            git remote get-url origin 2>/dev/null || true
            echo "__SP_BRANCHES__"
            git for-each-ref --format='%(refname:short)' refs/heads 2>/dev/null || true
            echo "__SP_LOG__"
            git log -n 15 --date=relative --pretty=format:%H%x09%h%x09%an%x09%ad%x09%s 2>/dev/null || true
          fi
          """.trimIndent()
        val combinedResult = runGitShell(runner, projectId, combinedScript)
        val rawOutput = combinedResult.stdout

        if (rawOutput.contains("__SP_NO_GIT__")) {
          return@runCatching GitWorkspaceSyncState(
            boundRepoFullName = boundRepoFullName,
            branch = fallbackBranch,
            isGitRepoInitialized = hasDotGit,
            isLocalGitAvailable = false,
            lastSyncMessage = "Git CLI is not installed inside Ubuntu PRoot yet.",
          )
        }

        if (rawOutput.contains("__SP_NO_REPO__") || !rawOutput.contains("__SP_STATUS__")) {
          return@runCatching GitWorkspaceSyncState(
            boundRepoFullName = boundRepoFullName,
            branch = fallbackBranch,
            isGitRepoInitialized = false,
            isLocalGitAvailable = true,
            lastSyncMessage = "Git is not initialized in this workspace yet.",
          )
        }

        val statusOut = rawOutput.substringAfter("__SP_STATUS__", "").substringBefore("__SP_REMOTE__").trim('\r', '\n')
        val remoteOut = rawOutput.substringAfter("__SP_REMOTE__", "").substringBefore("__SP_BRANCHES__").trim()
        val branchesOut = rawOutput.substringAfter("__SP_BRANCHES__", "").substringBefore("__SP_LOG__")
        val logOut = rawOutput.substringAfter("__SP_LOG__", "")

        val parsedStatus = parsePorcelainStatus(statusOut, fallbackBranch)

        val rawRemoteUrl = remoteOut.ifBlank { null }
        val sanitizedRemoteUrl = rawRemoteUrl?.let(::stripUrlCredentials)
        val inferredSlug =
          boundRepoFullName?.takeIf { it.isNotBlank() }
            ?: sanitizedRemoteUrl?.let(::extractGitHubSlug)

        val localBranches =
          branchesOut
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(parsedStatus.branch) }

        val commits = parseCommitLog(logOut)

        val modified =
          parsedStatus.changes
            .filter {
              it.status == GitFileChangeStatus.MODIFIED ||
                it.status == GitFileChangeStatus.DELETED ||
                it.status == GitFileChangeStatus.RENAMED
            }
            .map { it.path }
            .distinct()
        val added =
          parsedStatus.changes
            .filter {
              it.status == GitFileChangeStatus.ADDED || it.status == GitFileChangeStatus.UNTRACKED
            }
            .map { it.path }
            .distinct()

        val summaryMessage =
          buildString {
            append("On branch ${parsedStatus.branch}")
            if (parsedStatus.aheadCount > 0 || parsedStatus.behindCount > 0) {
              append(" (+${parsedStatus.aheadCount}/-${parsedStatus.behindCount})")
            }
            if (parsedStatus.changes.isEmpty()) {
              append(" · working tree clean")
            } else {
              append(" · ${parsedStatus.changes.size} change(s)")
            }
          }

        GitWorkspaceSyncState(
          boundRepoFullName = inferredSlug,
          branch = parsedStatus.branch,
          modifiedFiles = modified,
          addedFiles = added,
          lastSyncMessage = summaryMessage,
          isGitRepoInitialized = true,
          isLocalGitAvailable = true,
          remoteName = if (sanitizedRemoteUrl != null) "origin" else null,
          remoteUrl = sanitizedRemoteUrl,
          aheadCount = parsedStatus.aheadCount,
          behindCount = parsedStatus.behindCount,
          changes = parsedStatus.changes,
          localBranches = localBranches,
          commits = commits,
        )
      }
    }

  suspend fun initRepository(projectId: String, defaultBranch: String = "main"): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val cleanBranch = sanitizeBranchName(defaultBranch.ifBlank { "main" })
        fileRepository.ensureProjectInitialized(projectId)
        val cmd =
          "git init -b ${posixQuote(cleanBranch)} || (git init && git symbolic-ref HEAD refs/heads/${posixQuote(cleanBranch)})"
        val res = runGitShell(runner, projectId, cmd)
        requireZeroExit(res, "git init")
        ensureLocalGitIdentity(runner, projectId)
        "Initialized Git repository on branch $cleanBranch."
      }
    }

  suspend fun configureRemote(
    projectId: String,
    remoteUrl: String,
    remoteName: String = "origin",
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val cleanName = sanitizeRemoteName(remoteName)
        val cleanUrl = sanitizeRemoteUrl(remoteUrl)
        val checkExisting =
          runGitShell(runner, projectId, "git remote get-url ${posixQuote(cleanName)} >/dev/null 2>&1")
        val cmd =
          if (checkExisting.exitCode == 0) {
            "git remote set-url ${posixQuote(cleanName)} ${posixQuote(cleanUrl)}"
          } else {
            "git remote add ${posixQuote(cleanName)} ${posixQuote(cleanUrl)}"
          }
        val res = runGitShell(runner, projectId, cmd)
        requireZeroExit(res, "git remote")
        "Configured remote $cleanName -> ${stripUrlCredentials(cleanUrl)}."
      }
    }

  suspend fun stageFile(projectId: String, path: String): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val safePath = sanitizeWorkspaceRelativePath(projectId, path)
        val res = runGitShell(runner, projectId, "git add -- ${posixQuote(safePath)}")
        requireZeroExit(res, "git add")
      }
    }

  suspend fun stageAll(projectId: String): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val res = runGitShell(runner, projectId, "git add -A")
        requireZeroExit(res, "git add -A")
      }
    }

  suspend fun unstageFile(projectId: String, path: String): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val safePath = sanitizeWorkspaceRelativePath(projectId, path)
        val hasHead =
          runGitShell(runner, projectId, "git rev-parse --verify HEAD >/dev/null 2>&1").exitCode == 0
        val cmd =
          if (hasHead) {
            "git reset HEAD -- ${posixQuote(safePath)}"
          } else {
            "git rm --cached -- ${posixQuote(safePath)}"
          }
        val res = runGitShell(runner, projectId, cmd)
        requireZeroExit(res, "git unstage")
      }
    }

  suspend fun discardFileChanges(projectId: String, path: String): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val safePath = sanitizeWorkspaceRelativePath(projectId, path)
        val trackedCheck =
          runGitShell(
            runner,
            projectId,
            "git ls-files --error-unmatch -- ${posixQuote(safePath)} >/dev/null 2>&1",
          )
        if (trackedCheck.exitCode == 0) {
          val cmd = "git checkout -- ${posixQuote(safePath)}"
          val res = runGitShell(runner, projectId, cmd)
          requireZeroExit(res, "git discard")
        } else {
          fileRepository.deleteFile(projectId, safePath).getOrThrow()
        }
      }
    }

  suspend fun loadFileDiff(
    projectId: String,
    path: String,
    staged: Boolean,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val safePath = sanitizeWorkspaceRelativePath(projectId, path)
        val diffCmd =
          if (staged) {
            "git diff --cached -- ${posixQuote(safePath)}"
          } else {
            "git diff -- ${posixQuote(safePath)}"
          }
        val res = runGitShell(runner, projectId, diffCmd)
        if (res.stdout.isNotBlank()) {
          return@runCatching res.stdout
        }

        // Untracked or newly staged file without HEAD diff
        val untrackedCheck =
          runGitShell(
            runner,
            projectId,
            "git ls-files --others --exclude-standard -- ${posixQuote(safePath)}",
          )
        if (untrackedCheck.stdout.isNotBlank()) {
          val content = fileRepository.readFile(projectId, safePath).getOrDefault("")
          return@runCatching buildUntrackedUnifiedDiff(safePath, content)
        }

        // If newly added before first commit, compare index/empty
        val emptyTreeDiff =
          runGitShell(
            runner,
            projectId,
            "git diff --cached 4b825dc642cb6eb9a060e54bf8d69288fbee4904 -- ${posixQuote(safePath)} 2>/dev/null || true",
          )
        if (emptyTreeDiff.stdout.isNotBlank()) {
          return@runCatching emptyTreeDiff.stdout
        }
        "No line diff available for $safePath."
      }
    }

  suspend fun commitChanges(projectId: String, commitMessage: String): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val cleanMsg = commitMessage.trim()
        require(cleanMsg.isNotEmpty()) { "Commit message cannot be empty." }
        ensureLocalGitIdentity(runner, projectId)

        // Ensure something is staged; if only unstaged changes exist, stage all automatically
        val stagedCheck =
          runGitShell(runner, projectId, "git diff --cached --quiet")
        if (stagedCheck.exitCode == 0) {
          val addAllRes = runGitShell(runner, projectId, "git add -A")
          requireZeroExit(addAllRes, "git add -A")
        }

        val res = runGitShell(runner, projectId, "git commit -m ${posixQuote(cleanMsg)}")
        requireZeroExit(res, "git commit")
        "Committed changes: ${cleanMsg.lines().first().take(60)}"
      }
    }

  suspend fun fetchRemote(projectId: String): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val res = runAuthenticatedGitShell(runner, projectId, "git fetch --prune origin", GIT_NETWORK_TIMEOUT_MS)
        requireZeroExit(res, "git fetch")
        res.stdout.ifBlank { res.stderr }.trim().ifBlank { "Fetched latest refs from origin." }
      }
    }

  suspend fun pullChanges(projectId: String): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val status =
          parsePorcelainStatus(
            runGitShell(runner, projectId, "git status --porcelain=v1 -b").stdout,
            "main",
          )
        val branch = sanitizeBranchName(status.branch.takeIf { it != "HEAD (detached)" } ?: "main")
        val res =
          runAuthenticatedGitShell(
            runner,
            projectId,
            "git pull --ff-only origin ${posixQuote(branch)} || git pull origin ${posixQuote(branch)}",
            GIT_NETWORK_TIMEOUT_MS,
          )
        requireZeroExit(res, "git pull")
        res.stdout.ifBlank { res.stderr }.trim().ifBlank { "Pulled origin/$branch into workspace." }
      }
    }

  suspend fun pushChanges(projectId: String, branch: String? = null): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val currentBranch =
          if (!branch.isNullOrBlank()) {
            sanitizeBranchName(branch)
          } else {
            val status =
              parsePorcelainStatus(
                runGitShell(runner, projectId, "git status --porcelain=v1 -b").stdout,
                "main",
              )
            sanitizeBranchName(status.branch.takeIf { it != "HEAD (detached)" } ?: "main")
          }
        val res =
          runAuthenticatedGitShell(
            runner,
            projectId,
            "git push -u origin ${posixQuote(currentBranch)}",
            GIT_NETWORK_TIMEOUT_MS,
          )
        requireZeroExit(res, "git push")
        "Pushed branch $currentBranch to origin."
      }
    }

  suspend fun checkoutBranch(
    projectId: String,
    branchName: String,
    createIfMissing: Boolean,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        val cleanBranch = sanitizeBranchName(branchName)
        val checkLocal =
          runGitShell(
            runner,
            projectId,
            "git show-ref --verify --quiet refs/heads/${posixQuote(cleanBranch)}",
          )
        val cmd =
          if (checkLocal.exitCode == 0 || !createIfMissing) {
            "git checkout ${posixQuote(cleanBranch)}"
          } else {
            "git checkout -b ${posixQuote(cleanBranch)}"
          }
        val res = runGitShell(runner, projectId, cmd)
        requireZeroExit(res, "git checkout")
        "Switched to branch $cleanBranch."
      }
    }

  suspend fun cloneRepository(
    projectId: String,
    repoUrlOrSlug: String,
    branch: String? = null,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val runner = requireGitReadyRunner()
        ensureLocalGitIdentity(runner, projectId)
        val cleanBranch = branch?.takeIf { it.isNotBlank() }?.let(::sanitizeBranchName)
        val resolvedUrl =
          if (repoUrlOrSlug.contains("://") || repoUrlOrSlug.startsWith("git@")) {
            sanitizeRemoteUrl(repoUrlOrSlug)
          } else {
            val trimmed = repoUrlOrSlug.trim().removeSuffix(".git")
            require(trimmed.count { it == '/' } == 1) {
              "Invalid repository slug '$repoUrlOrSlug'. Format: owner/repo"
            }
            "https://github.com/$trimmed.git"
          }

        val branchFlag = cleanBranch?.let { "--branch ${posixQuote(it)}" } ?: ""
        val checkFiles =
          runGitShell(
            runner,
            projectId,
            "find . -maxdepth 1 ! -name '.' ! -name '.placeholder' ! -name '..' | head -n 5",
          )
        val hasOtherFiles = checkFiles.stdout.trim().isNotEmpty()

        if (!hasOtherFiles) {
          runGitShell(runner, projectId, "rm -f .placeholder")
          val cloneCmd = "git clone $branchFlag ${posixQuote(resolvedUrl)} ."
          val res = runAuthenticatedGitShell(runner, projectId, cloneCmd, GIT_NETWORK_TIMEOUT_MS)
          requireZeroExit(res, "git clone")
          "Cloned $resolvedUrl into workspace."
        } else {
          val initCmd =
            "git init && (git remote add origin ${posixQuote(resolvedUrl)} 2>/dev/null || git remote set-url origin ${posixQuote(resolvedUrl)})"
          val initRes = runGitShell(runner, projectId, initCmd)
          requireZeroExit(initRes, "git init/remote")
          val fetchCmd = "git fetch origin $branchFlag"
          val fetchRes = runAuthenticatedGitShell(runner, projectId, fetchCmd, GIT_NETWORK_TIMEOUT_MS)
          requireZeroExit(fetchRes, "git fetch")
          val targetBranch = cleanBranch ?: "main"
          val checkoutCmd = "git checkout -f -B ${posixQuote(targetBranch)} origin/${posixQuote(targetBranch)}"
          val checkoutRes = runGitShell(runner, projectId, checkoutCmd)
          if (checkoutRes.exitCode != 0) {
            val fallbackRes = runGitShell(runner, projectId, "git checkout -f FETCH_HEAD")
            requireZeroExit(fallbackRes, "git checkout")
          }
          "Cloned and checked out $resolvedUrl into workspace."
        }
      }
    }

  private suspend fun ensureLocalGitIdentity(runner: ProotProcessRunner, projectId: String) {
    val hasName =
      runGitShell(runner, projectId, "git config user.name >/dev/null 2>&1").exitCode == 0
    val hasEmail =
      runGitShell(runner, projectId, "git config user.email >/dev/null 2>&1").exitCode == 0
    if (!hasName) {
      runGitShell(runner, projectId, "git config user.name 'ShellPilot Operator'")
    }
    if (!hasEmail) {
      runGitShell(runner, projectId, "git config user.email 'operator@shellpilot.local'")
    }
  }

  private fun requireGitReadyRunner(): ProotProcessRunner {
    val runner =
      prootProcessRunnerProvider()
        ?: throw IllegalStateException("Ubuntu PRoot runtime is unavailable.")
    if (!runner.isReadyForExecution()) {
      throw IllegalStateException("Install Ubuntu PRoot in Settings -> Sandbox to run local Git.")
    }
    return runner
  }

  private suspend fun runAuthenticatedGitShell(
    runner: ProotProcessRunner,
    projectId: String,
    gitCommand: String,
    timeoutMs: Long,
  ): CommandExecutionResult {
    val token = keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_PAT)?.trim().orEmpty()
    if (token.isEmpty()) {
      return runGitShell(runner, projectId, gitCommand, timeoutMs = timeoutMs)
    }

    val wrappedCommand =
      buildString {
        append("ASKPASS_FILE=$(mktemp /tmp/sp_askpass.XXXXXX) && ")
        append("trap 'rm -f \"${'$'}ASKPASS_FILE\"' EXIT && ")
        append("printf '%s\\n' '#!/bin/sh' 'case \"${'$'}1\" in *Username*) echo x-access-token ;; *) echo \"${'$'}SHELLPILOT_GIT_TOKEN\" ;; esac' > \"${'$'}ASKPASS_FILE\" && ")
        append("chmod 700 \"${'$'}ASKPASS_FILE\" && ")
        append("GIT_ASKPASS=\"${'$'}ASKPASS_FILE\" GIT_TERMINAL_PROMPT=0 $gitCommand")
      }
    return runGitShell(
      runner = runner,
      projectId = projectId,
      command = wrappedCommand,
      extraEnv =
        mapOf(
          "SHELLPILOT_GIT_TOKEN" to token,
          "GIT_TERMINAL_PROMPT" to "0",
        ),
      timeoutMs = timeoutMs,
    )
  }

  private suspend fun runGitShell(
    runner: ProotProcessRunner,
    projectId: String,
    command: String,
    extraEnv: Map<String, String> = emptyMap(),
    timeoutMs: Long = GIT_LOCAL_TIMEOUT_MS,
  ): CommandExecutionResult {
    val workingDir = "/root/projects/$projectId"
    val stdout = StringBuilder()
    val stderr = StringBuilder()
    val exitDeferred = CompletableDeferred<Int>()
    val startMs = System.currentTimeMillis()

    val startRes =
      runner.startBackgroundCommand(
        command = command,
        workingDir = workingDir,
        projectId = projectId,
        extraEnv = extraEnv + mapOf("GIT_TERMINAL_PROMPT" to "0"),
        onOutputLine = { isStderr, line ->
          if (isStderr) stderr.appendLine(line) else stdout.appendLine(line)
        },
        onExit = { code ->
          if (!exitDeferred.isCompleted) {
            exitDeferred.complete(code)
          }
        },
      )

    if (startRes.isFailure) {
      val err = startRes.exceptionOrNull()
      return CommandExecutionResult(
        command = command,
        exitCode = 1,
        stdout = "",
        stderr = err?.message ?: "Failed to launch Git command",
        durationMs = System.currentTimeMillis() - startMs,
        sandboxMode = SandboxConnectionState.LOCAL_PROOT,
      )
    }

    val proc = startRes.getOrThrow()
    val exitCode =
      try {
        withTimeout(timeoutMs) { exitDeferred.await() }
      } catch (t: Throwable) {
        proc.stop()
        throw IllegalStateException("Git command timed out after ${timeoutMs / 1000}s.", t)
      }

    return CommandExecutionResult(
      command = command,
      exitCode = exitCode,
      stdout = stdout.toString(),
      stderr = stderr.toString(),
      durationMs = System.currentTimeMillis() - startMs,
      sandboxMode = SandboxConnectionState.LOCAL_PROOT,
    )
  }

  private fun requireZeroExit(res: CommandExecutionResult, opName: String) {
    if (res.exitCode != 0) {
      val detail = res.stderr.ifBlank { res.stdout }.trim().ifBlank { "exit code ${res.exitCode}" }
      throw IllegalStateException("$opName failed: $detail")
    }
  }

  private fun sanitizeWorkspaceRelativePath(projectId: String, rawPath: String): String {
    val root =
      fileRepository.projectRootDir(projectId)
        ?: throw IllegalStateException("Workspace root directory unavailable for $projectId.")
    val sanitizer = PathSanitizer(root)
    val resolved = sanitizer.resolveSafe(rawPath)
    return sanitizer.toRelativePath(resolved).also {
      require(it.isNotEmpty()) { "File path cannot point to the workspace root." }
    }
  }

  private fun sanitizeBranchName(raw: String): String {
    val cleaned = raw.trim().removePrefix("refs/heads/")
    require(BRANCH_NAME_REGEX.matches(cleaned)) { "Invalid Git branch name '$raw'." }
    require(!cleaned.contains("..") && !cleaned.contains("//") && !cleaned.startsWith("-") && !cleaned.endsWith(".lock")) {
      "Invalid Git branch name '$raw'."
    }
    return cleaned
  }

  private fun sanitizeRemoteName(raw: String): String {
    val cleaned = raw.trim()
    require(REMOTE_NAME_REGEX.matches(cleaned)) { "Invalid Git remote name '$raw'." }
    return cleaned
  }

  private fun sanitizeRemoteUrl(raw: String): String {
    val cleaned = raw.trim()
    require(cleaned.isNotEmpty() && cleaned.none { it.isWhitespace() || it.code < 32 }) {
      "Remote URL cannot contain spaces or control characters."
    }
    val allowedScheme =
      cleaned.startsWith("https://") ||
        cleaned.startsWith("http://") ||
        cleaned.startsWith("ssh://") ||
        cleaned.startsWith("git@")
    require(allowedScheme) { "Remote URL must start with https://, ssh://, or git@." }
    return cleaned
  }

  internal fun parsePorcelainStatus(output: String, fallbackBranch: String): ParsedGitStatus {
    var branch = fallbackBranch.ifBlank { "main" }
    var ahead = 0
    var behind = 0
    val changes = mutableListOf<GitFileChange>()

    for (rawLine in output.lines()) {
      if (rawLine.isBlank()) continue
      if (rawLine.startsWith("## ")) {
        val header = rawLine.removePrefix("## ").trim()
        when {
          header.startsWith("No commits yet on ") -> {
            branch = header.removePrefix("No commits yet on ").trim()
          }
          header.startsWith("HEAD (no branch)") -> {
            branch = "HEAD (detached)"
          }
          else -> {
            val branchPart = header.substringBefore("...").substringBefore(" [").trim()
            if (branchPart.isNotEmpty()) branch = branchPart
            val bracket = header.substringAfter("[", "")
            if (bracket.isNotEmpty()) {
              AHEAD_REGEX.find(bracket)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { ahead = it }
              BEHIND_REGEX.find(bracket)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { behind = it }
            }
          }
        }
        continue
      }

      if (rawLine.length < 4) continue
      val x = rawLine[0]
      val y = rawLine[1]
      val pathSpec = unquoteGitPath(rawLine.substring(3).trim())
      val normalizedPath =
        if (pathSpec.contains(" -> ")) pathSpec.substringAfterLast(" -> ").trim() else pathSpec
      if (normalizedPath.isEmpty()) continue

      if (x == '?' && y == '?') {
        changes.add(
          GitFileChange(
            path = normalizedPath,
            status = GitFileChangeStatus.UNTRACKED,
            staged = false,
            unstaged = true,
          )
        )
      } else {
        val statusChar = if (x != ' ') x else y
        val status =
          when (statusChar) {
            'A' -> GitFileChangeStatus.ADDED
            'D' -> GitFileChangeStatus.DELETED
            'R', 'C' -> GitFileChangeStatus.RENAMED
            else -> GitFileChangeStatus.MODIFIED
          }
        changes.add(
          GitFileChange(
            path = normalizedPath,
            status = status,
            staged = x != ' ',
            unstaged = y != ' ',
          )
        )
      }
    }

    return ParsedGitStatus(branch = branch, aheadCount = ahead, behindCount = behind, changes = changes)
  }

  private fun parseCommitLog(output: String): List<GitCommitSummary> =
    output
      .lines()
      .mapNotNull { line ->
        val parts = line.split('\t', limit = 5)
        if (parts.size < 5) null
        else {
          GitCommitSummary(
            hash = parts[0],
            shortHash = parts[1],
            author = parts[2],
            relativeDate = parts[3],
            message = parts[4],
          )
        }
      }

  private fun buildUntrackedUnifiedDiff(path: String, content: String): String {
    val lines = content.replace("\r\n", "\n").lines()
    val header = "--- /dev/null\n+++ b/$path\n@@ -0,0 +1,${lines.size} @@"
    val body = lines.take(200).joinToString("\n") { "+$it" }
    return "$header\n$body"
  }

  private fun unquoteGitPath(path: String): String =
    if (path.length >= 2 && path.startsWith('"') && path.endsWith('"')) {
      path.substring(1, path.length - 1).replace("\\\"", "\"")
    } else {
      path
    }

  private fun stripUrlCredentials(url: String): String =
    url.replace(Regex("^(https?://)([^/@\\s]+@)"), "$1")

  private fun extractGitHubSlug(url: String): String? {
    val httpsMatch = Regex("github\\.com[:/]([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+?)(?:\\.git)?$").find(url)
    return httpsMatch?.groupValues?.getOrNull(1)
  }

  private fun posixQuote(value: String): String =
    "'" + value.replace("'", "'\\''") + "'"

  internal data class ParsedGitStatus(
    val branch: String,
    val aheadCount: Int,
    val behindCount: Int,
    val changes: List<GitFileChange>,
  )

  companion object {
    private const val GIT_LOCAL_TIMEOUT_MS = 20_000L
    private const val GIT_NETWORK_TIMEOUT_MS = 45_000L
    private val BRANCH_NAME_REGEX = Regex("^[A-Za-z0-9._/-]{1,120}$")
    private val REMOTE_NAME_REGEX = Regex("^[A-Za-z0-9._-]{1,40}$")
    private val AHEAD_REGEX = Regex("ahead\\s+(\\d+)")
    private val BEHIND_REGEX = Regex("behind\\s+(\\d+)")
  }
}
