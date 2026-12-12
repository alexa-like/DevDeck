package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Commit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.shellpilot.app.domain.model.GitCommitSummary
import com.shellpilot.app.domain.model.GitFileChange
import com.shellpilot.app.domain.model.GitFileChangeStatus
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun GitWorkspacePane(
  project: ProjectContext,
  gitSyncState: GitWorkspaceSyncState,
  gitHubAuthState: GitHubAuthState,
  onRefreshStatus: () -> Unit,
  onInitRepo: (defaultBranch: String) -> Unit,
  onConfigureRemote: (remoteUrl: String) -> Unit,
  onSelectDiff: (path: String, staged: Boolean) -> Unit,
  onClearDiff: () -> Unit,
  onStageFile: (path: String) -> Unit,
  onStageAll: () -> Unit,
  onUnstageFile: (path: String) -> Unit,
  onDiscardFile: (path: String) -> Unit,
  onCommitChanges: (message: String, pushAfterCommit: Boolean) -> Unit,
  onPullChanges: () -> Unit,
  onPushChanges: () -> Unit,
  onFetchRemote: () -> Unit,
  onCheckoutBranch: (branchName: String, createIfMissing: Boolean) -> Unit,
  onOpenGitHubRepoPicker: () -> Unit,
  onOpenBranchPrSheet: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var commitMessage by remember(project.id) { mutableStateOf("") }
  var selectedSection by remember(project.id) { mutableIntStateOf(0) } // 0 = Changes, 1 = Commits
  var showRemoteDialog by remember(project.id) { mutableStateOf(false) }
  var showBranchDialog by remember(project.id) { mutableStateOf(false) }
  var discardTargetPath by remember(project.id) { mutableStateOf<String?>(null) }

  val stagedChanges = remember(gitSyncState.changes) { gitSyncState.changes.filter { it.staged } }
  val unstagedChanges = remember(gitSyncState.changes) { gitSyncState.changes.filter { it.unstaged } }
  val hasRemoteOrBinding = !gitSyncState.remoteUrl.isNullOrBlank() || !gitSyncState.boundRepoFullName.isNullOrBlank()

  Surface(
    color = MaterialTheme.colorScheme.background,
    modifier = modifier.fillMaxSize().navigationBarsPadding().testTag("git_workspace_pane"),
  ) {
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      // Repository overview & remote sync controls
      item(key = "git_overview_card") {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${project.name} · Git",
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = MaterialTheme.colorScheme.onSurface,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = gitSyncState.remoteUrl ?: gitSyncState.boundRepoFullName ?: project.remotePath,
                  style = ShellCodeTextStyles.codeSnippet,
                  color = ShellTheme.colors.secondaryText,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }

              if (gitSyncState.isSyncing) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
              } else {
                IconButton(
                  onClick = onRefreshStatus,
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("git_refresh_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Refresh Git status",
                    tint = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }

            // Branch + Remote pills
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier =
                  Modifier.clip(CircleShape)
                    .clickable(enabled = gitSyncState.isGitRepoInitialized || !gitSyncState.boundRepoFullName.isNullOrBlank()) {
                      if (gitSyncState.isGitRepoInitialized) showBranchDialog = true
                      else onOpenBranchPrSheet()
                    }
                    .testTag("git_branch_chip"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                  Icon(
                    imageVector = Icons.AutoMirrored.Outlined.CallSplit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text =
                      buildString {
                        append(gitSyncState.branch)
                        if (gitSyncState.aheadCount > 0) append(" ↑${gitSyncState.aheadCount}")
                        if (gitSyncState.behindCount > 0) append(" ↓${gitSyncState.behindCount}")
                      },
                    style = ShellCodeTextStyles.toolBadge,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }

              Surface(
                shape = CircleShape,
                color = ShellTheme.colors.surfaceSubtle,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier =
                  Modifier.clip(CircleShape)
                    .clickable(enabled = gitSyncState.isGitRepoInitialized && gitSyncState.isLocalGitAvailable) {
                      showRemoteDialog = true
                    }
                    .testTag("git_configure_remote_button"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text = if (gitSyncState.remoteUrl != null) "Origin" else "Set Remote",
                    style = ShellCodeTextStyles.toolBadge,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }

              Surface(
                shape = CircleShape,
                color = ShellTheme.colors.surfaceSubtle,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier =
                  Modifier.clip(CircleShape)
                    .clickable(onClick = onOpenGitHubRepoPicker)
                    .testTag("git_pick_github_repo_button"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text =
                      if (gitHubAuthState is GitHubAuthState.Connected) "GitHub Repo"
                      else "Connect Repo",
                    style = ShellCodeTextStyles.toolBadge,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
              }
            }

            // Remote sync actions: Pull / Fetch / Push / PRs
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              OutlinedButton(
                onClick = onPullChanges,
                enabled = !gitSyncState.isSyncing && hasRemoteOrBinding,
                modifier = Modifier.heightIn(min = 48.dp).testTag("git_pull_button"),
              ) {
                Icon(Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Pull")
              }

              OutlinedButton(
                onClick = onFetchRemote,
                enabled = !gitSyncState.isSyncing && !gitSyncState.remoteUrl.isNullOrBlank(),
                modifier = Modifier.heightIn(min = 48.dp).testTag("git_fetch_button"),
              ) {
                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Fetch")
              }

              Button(
                onClick = onPushChanges,
                enabled = !gitSyncState.isSyncing && hasRemoteOrBinding,
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier = Modifier.heightIn(min = 48.dp).testTag("git_push_button"),
              ) {
                Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Push")
              }

              if (!gitSyncState.boundRepoFullName.isNullOrBlank()) {
                OutlinedButton(
                  onClick = onOpenBranchPrSheet,
                  enabled = !gitSyncState.isSyncing,
                  modifier = Modifier.heightIn(min = 48.dp).testTag("git_branches_prs_button"),
                ) {
                  Text("PRs")
                }
              }
            }

            gitSyncState.lastSyncMessage?.takeIf { it.isNotBlank() }?.let { statusMsg ->
              Text(
                text = statusMsg,
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
            gitSyncState.lastOperationError?.takeIf { it.isNotBlank() }?.let { errMsg ->
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = ShellTheme.colors.dangerAccent.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth().testTag("git_error_banner"),
              ) {
                Text(
                  text = errMsg,
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.dangerAccent,
                  modifier = Modifier.padding(10.dp),
                )
              }
            }
          }
        }
      }

      // Initialize prompt when repository isn't initialized yet
      if (!gitSyncState.isGitRepoInitialized) {
        item(key = "git_init_card") {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.fillMaxWidth().testTag("git_init_card"),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = "Initialize Project Git Repository",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (gitSyncState.isLocalGitAvailable) {
                    "Initialize a dedicated .git repository in ${project.remotePath} to track commits, inspect diffs, switch branches, and push/pull independently of other workspaces."
                  } else {
                    "Install Ubuntu PRoot in Settings -> Sandbox to unlock local git init, staging, diffs, and branch commands, or connect a GitHub repository directly."
                  },
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = { onInitRepo(project.branch.ifBlank { "main" }) },
                  enabled = gitSyncState.isLocalGitAvailable && !gitSyncState.isSyncing,
                  modifier = Modifier.heightIn(min = 48.dp).testTag("git_init_repo_button"),
                ) {
                  Text("Initialize Git")
                }
                OutlinedButton(
                  onClick = onOpenGitHubRepoPicker,
                  modifier = Modifier.heightIn(min = 48.dp),
                ) {
                  Text("Pull GitHub Repo")
                }
              }
            }
          }
        }
      }

      // Commit composer card
      if (gitSyncState.isGitRepoInitialized && gitSyncState.changes.isNotEmpty()) {
        item(key = "git_commit_card") {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedTextField(
                value = commitMessage,
                onValueChange = { commitMessage = it },
                label = { Text("Commit message") },
                placeholder = { Text("Describe changes for ${project.name}...") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().testTag("git_commit_message_input"),
              )
              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = onStageAll,
                  enabled = !gitSyncState.isSyncing && unstagedChanges.isNotEmpty(),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("git_stage_all_button"),
                ) {
                  Text("Stage All")
                }
                Button(
                  onClick = {
                    val msg = commitMessage.trim()
                    if (msg.isNotEmpty()) {
                      onCommitChanges(msg, false)
                      commitMessage = ""
                    }
                  },
                  enabled = !gitSyncState.isSyncing && commitMessage.isNotBlank(),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("git_commit_button"),
                ) {
                  Icon(Icons.Outlined.Commit, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Commit")
                }
                if (hasRemoteOrBinding) {
                  OutlinedButton(
                    onClick = {
                      val msg = commitMessage.trim()
                      if (msg.isNotEmpty()) {
                        onCommitChanges(msg, true)
                        commitMessage = ""
                      }
                    },
                    enabled = !gitSyncState.isSyncing && commitMessage.isNotBlank(),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("git_commit_push_button"),
                  ) {
                    Text("Commit & Push")
                  }
                }
              }
            }
          }
        }
      }

      // Section selector (Changes / Commits)
      item(key = "git_section_tabs") {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          GitSectionChip(
            label = "Changes (${gitSyncState.changes.size})",
            selected = selectedSection == 0,
            onClick = { selectedSection = 0 },
            modifier = Modifier.weight(1f).testTag("git_tab_changes"),
          )
          GitSectionChip(
            label = "Commits (${gitSyncState.commits.size})",
            selected = selectedSection == 1,
            onClick = { selectedSection = 1 },
            modifier = Modifier.weight(1f).testTag("git_tab_commits"),
          )
        }
      }

      // Selected file diff viewer
      if (gitSyncState.selectedDiffPath != null) {
        item(key = "git_diff_viewer") {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("git_diff_viewer"),
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = "Diff · ${gitSyncState.selectedDiffPath}",
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.primary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                IconButton(
                  onClick = onClearDiff,
                  modifier = Modifier.minimumInteractiveComponentSize().testTag("git_close_diff_button"),
                ) {
                  Icon(Icons.Outlined.Close, contentDescription = "Close diff")
                }
              }
              HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
              Spacer(modifier = Modifier.height(8.dp))
              if (gitSyncState.isLoadingDiff) {
                Text(
                  text = "Loading diff...",
                  style = ShellCodeTextStyles.codeSnippet,
                  color = ShellTheme.colors.secondaryText,
                )
              } else {
                val diffText = gitSyncState.selectedDiffText.orEmpty()
                val addedColor = ShellTheme.colors.diffAddedText
                val removedColor = ShellTheme.colors.dangerAccent
                val hunkColor = MaterialTheme.colorScheme.primary
                val plainColor = MaterialTheme.colorScheme.onSurface
                val annotatedDiff =
                  remember(diffText, addedColor, removedColor, hunkColor, plainColor) {
                    buildAnnotatedString {
                      val lines = diffText.lineSequence().take(180).toList()
                      lines.forEachIndexed { idx, line ->
                        val lineColor =
                          when {
                            line.startsWith("+") && !line.startsWith("+++") -> addedColor
                            line.startsWith("-") && !line.startsWith("---") -> removedColor
                            line.startsWith("@@") -> hunkColor
                            else -> plainColor
                          }
                        val bgColor =
                          when {
                            line.startsWith("+") && !line.startsWith("+++") ->
                              addedColor.copy(alpha = 0.08f)
                            line.startsWith("-") && !line.startsWith("---") ->
                              removedColor.copy(alpha = 0.08f)
                            else -> Color.Unspecified
                          }
                        withStyle(SpanStyle(color = lineColor, background = bgColor)) {
                          append(line.ifEmpty { " " })
                        }
                        if (idx < lines.lastIndex) {
                          append('\n')
                        }
                      }
                    }
                  }
                Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                  Text(
                    text = annotatedDiff,
                    style = ShellCodeTextStyles.codeSnippet,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                  )
                }
              }
            }
          }
        }
      }

      if (selectedSection == 0) {
        if (gitSyncState.changes.isEmpty()) {
          item(key = "git_clean_empty_state") {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.fillMaxWidth().testTag("git_clean_state"),
            ) {
              Text(
                text = "Working tree clean in ${project.name}. Edits made by the agent, editor, or terminal will appear here.",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
                modifier = Modifier.padding(14.dp),
              )
            }
          }
        } else {
          if (stagedChanges.isNotEmpty()) {
            item(key = "staged_header") {
              Text(
                text = "STAGED CHANGES (${stagedChanges.size})",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.diffAddedText,
              )
            }
            items(stagedChanges, key = { "staged_${it.path}" }) { change ->
              GitFileChangeRow(
                change = change,
                canStageUnstage = gitSyncState.isGitRepoInitialized && gitSyncState.isLocalGitAvailable,
                isStagedRow = true,
                onSelectDiff = { onSelectDiff(change.path, true) },
                onToggleStage = { onUnstageFile(change.path) },
                onDiscard = { discardTargetPath = change.path },
              )
            }
          }

          if (unstagedChanges.isNotEmpty()) {
            item(key = "unstaged_header") {
              Text(
                text = "CHANGES (${unstagedChanges.size})",
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.secondaryText,
              )
            }
            items(unstagedChanges, key = { "unstaged_${it.path}" }) { change ->
              GitFileChangeRow(
                change = change,
                canStageUnstage = gitSyncState.isGitRepoInitialized && gitSyncState.isLocalGitAvailable,
                isStagedRow = false,
                onSelectDiff = { onSelectDiff(change.path, false) },
                onToggleStage = { onStageFile(change.path) },
                onDiscard = { discardTargetPath = change.path },
              )
            }
          }
        }
      } else {
        if (gitSyncState.commits.isEmpty()) {
          item(key = "git_no_commits_state") {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Outlined.History, contentDescription = null, tint = ShellTheme.colors.secondaryText)
                Text(
                  text = "No commits recorded in this workspace yet.",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            }
          }
        } else {
          items(gitSyncState.commits, key = { it.hash }) { commit ->
            GitCommitRow(commit = commit)
          }
        }
      }
    }
  }

  if (showRemoteDialog) {
    var remoteUrlInput by remember(gitSyncState.remoteUrl) {
      mutableStateOf(gitSyncState.remoteUrl.orEmpty())
    }
    AlertDialog(
      onDismissRequest = { showRemoteDialog = false },
      title = { Text("Configure Origin Remote") },
      text = {
        OutlinedTextField(
          value = remoteUrlInput,
          onValueChange = { remoteUrlInput = it },
          label = { Text("Repository URL") },
          placeholder = { Text("https://github.com/owner/repo.git") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("git_remote_url_input"),
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onConfigureRemote(remoteUrlInput.trim())
            showRemoteDialog = false
          },
          enabled = remoteUrlInput.trim().isNotEmpty(),
          modifier = Modifier.testTag("git_save_remote_button"),
        ) {
          Text("Save Remote")
        }
      },
      dismissButton = {
        TextButton(onClick = { showRemoteDialog = false }) { Text("Cancel") }
      },
    )
  }

  if (showBranchDialog) {
    var newBranchInput by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showBranchDialog = false },
      title = { Text("Switch or Create Branch") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = newBranchInput,
            onValueChange = { newBranchInput = it },
            label = { Text("New branch name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("git_new_branch_input"),
          )
          gitSyncState.localBranches.forEach { branchName ->
            val isCurrent = branchName == gitSyncState.branch
            Surface(
              shape = RoundedCornerShape(10.dp),
              color =
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                else ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier =
                Modifier.fillMaxWidth().clickable {
                  showBranchDialog = false
                  if (!isCurrent) onCheckoutBranch(branchName, false)
                },
            ) {
              Text(
                text = if (isCurrent) "$branchName (current)" else branchName,
                style = ShellCodeTextStyles.codeSnippet,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            val clean = newBranchInput.trim()
            if (clean.isNotEmpty()) {
              onCheckoutBranch(clean, true)
              showBranchDialog = false
            }
          },
          enabled = newBranchInput.isNotBlank(),
          modifier = Modifier.testTag("git_create_branch_button"),
        ) {
          Text("Create & Switch")
        }
      },
      dismissButton = {
        TextButton(onClick = { showBranchDialog = false }) { Text("Close") }
      },
    )
  }

  discardTargetPath?.let { targetPath ->
    AlertDialog(
      onDismissRequest = { discardTargetPath = null },
      title = { Text("Discard Changes?") },
      text = { Text("Discard local modifications in $targetPath? This cannot be undone.") },
      confirmButton = {
        Button(
          onClick = {
            onDiscardFile(targetPath)
            discardTargetPath = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = ShellTheme.colors.dangerAccent),
        ) {
          Text("Discard")
        }
      },
      dismissButton = {
        TextButton(onClick = { discardTargetPath = null }) { Text("Cancel") }
      },
    )
  }
}

@Composable
private fun GitSectionChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else ShellTheme.colors.border),
    modifier = modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick),
  ) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun GitFileChangeRow(
  change: GitFileChange,
  canStageUnstage: Boolean,
  isStagedRow: Boolean,
  onSelectDiff: () -> Unit,
  onToggleStage: () -> Unit,
  onDiscard: () -> Unit,
) {
  val statusColor =
    when (change.status) {
      GitFileChangeStatus.ADDED, GitFileChangeStatus.UNTRACKED -> ShellTheme.colors.diffAddedText
      GitFileChangeStatus.DELETED -> ShellTheme.colors.dangerAccent
      GitFileChangeStatus.MODIFIED, GitFileChangeStatus.RENAMED -> MaterialTheme.colorScheme.primary
    }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier =
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(12.dp))
        .clickable(onClick = onSelectDiff)
        .testTag("git_change_row_${change.path}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(6.dp),
        color = statusColor.copy(alpha = 0.14f),
      ) {
        Text(
          text = change.status.badge,
          style = ShellCodeTextStyles.toolBadge,
          color = statusColor,
          modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
      }
      Text(
        text = change.path,
        style = ShellCodeTextStyles.codeSnippet,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (canStageUnstage) {
        IconButton(
          onClick = onToggleStage,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("git_toggle_stage_${change.path}"),
        ) {
          Icon(
            imageVector = if (isStagedRow) Icons.Outlined.Remove else Icons.Outlined.Add,
            contentDescription = if (isStagedRow) "Unstage ${change.path}" else "Stage ${change.path}",
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
      IconButton(
        onClick = onDiscard,
        modifier = Modifier.minimumInteractiveComponentSize().testTag("git_discard_${change.path}"),
      ) {
        Icon(
          imageVector = Icons.Outlined.RestoreFromTrash,
          contentDescription = "Discard changes in ${change.path}",
          tint = ShellTheme.colors.dangerAccent,
        )
      }
    }
  }
}

@Composable
private fun GitCommitRow(commit: GitCommitSummary) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier = Modifier.fillMaxWidth().testTag("git_commit_row_${commit.shortHash}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = commit.shortHash,
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = commit.relativeDate,
          style = MaterialTheme.typography.labelSmall,
          color = ShellTheme.colors.secondaryText,
        )
      }
      Text(
        text = commit.message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = commit.author,
        style = MaterialTheme.typography.labelSmall,
        color = ShellTheme.colors.secondaryText,
      )
    }
  }
}
