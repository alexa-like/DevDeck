package com.shellpilot.app.presentation.shell.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.GitHubBranch
import com.shellpilot.app.domain.model.GitHubPullRequest
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

private enum class BranchPrTab {
  BRANCHES,
  PULL_REQUESTS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubBranchPrSheet(
  gitSyncState: GitWorkspaceSyncState,
  isDraftingPrWithAi: Boolean,
  lastAiPrDraft: Pair<String, String>?,
  onRefresh: () -> Unit,
  onCreateBranch: (newBranch: String, sourceBranch: String) -> Unit,
  onSwitchBranch: (targetBranch: String) -> Unit,
  onCreatePullRequest: (title: String, body: String, headBranch: String, baseBranch: String, isDraft: Boolean) -> Unit,
  onDraftPrWithAi: (headBranch: String, baseBranch: String) -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var activeTab by remember { mutableStateOf(BranchPrTab.BRANCHES) }
  var showCreateBranchDialog by remember { mutableStateOf(false) }
  var showCreatePrDialog by remember { mutableStateOf(false) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
    modifier = modifier.testTag("branch_pr_sheet"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .padding(bottom = 16.dp),
    ) {
      // Header
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "BRANCHES & PULL REQUESTS",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "${gitSyncState.boundRepoFullName ?: "Unbound Repo"} · tracking '${gitSyncState.branch}'",
            style = ShellCodeTextStyles.codeSnippet,
            color = ShellTheme.colors.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = onRefresh,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("refresh_branches_pr_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = "Refresh branches and PRs",
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_close_sheet),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      // Tab switcher
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .border(1.dp, ShellTheme.colors.border, RoundedCornerShape(4.dp))
            .padding(2.dp),
      ) {
        val branchesSelected = activeTab == BranchPrTab.BRANCHES
        Box(
          contentAlignment = Alignment.Center,
          modifier =
            Modifier.weight(1f)
              .heightIn(min = 40.dp)
              .clip(RoundedCornerShape(3.dp))
              .background(if (branchesSelected) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.surfaceSubtle)
              .clickable { activeTab = BranchPrTab.BRANCHES }
              .testTag("branch_tab_button"),
        ) {
          Text(
            text = "Branches (${gitSyncState.branches.size})",
            style = MaterialTheme.typography.labelMedium,
            color = if (branchesSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
          )
        }

        val prSelected = activeTab == BranchPrTab.PULL_REQUESTS
        Box(
          contentAlignment = Alignment.Center,
          modifier =
            Modifier.weight(1f)
              .heightIn(min = 40.dp)
              .clip(RoundedCornerShape(3.dp))
              .background(if (prSelected) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.surfaceSubtle)
              .clickable { activeTab = BranchPrTab.PULL_REQUESTS }
              .testTag("pr_tab_button"),
        ) {
          Text(
            text = "Pull Requests (${gitSyncState.pullRequests.size})",
            style = MaterialTheme.typography.labelMedium,
            color = if (prSelected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      // Content based on tab
      when (activeTab) {
        BranchPrTab.BRANCHES -> {
          BranchesSection(
            activeBranch = gitSyncState.branch,
            branches = gitSyncState.branches,
            isLoading = gitSyncState.isLoadingBranches,
            onOpenCreateBranch = { showCreateBranchDialog = true },
            onSwitchBranch = onSwitchBranch,
          )
        }

        BranchPrTab.PULL_REQUESTS -> {
          PullRequestsSection(
            pullRequests = gitSyncState.pullRequests,
            isLoading = gitSyncState.isLoadingPulls,
            onOpenCreatePr = { showCreatePrDialog = true },
          )
        }
      }
    }
  }

  if (showCreateBranchDialog) {
    CreateBranchDialog(
      currentBranch = gitSyncState.branch,
      existingBranches = gitSyncState.branches,
      onConfirm = { newBranch, source ->
        showCreateBranchDialog = false
        onCreateBranch(newBranch, source)
      },
      onDismiss = { showCreateBranchDialog = false },
    )
  }

  if (showCreatePrDialog) {
    CreatePullRequestDialog(
      currentBranch = gitSyncState.branch,
      existingBranches = gitSyncState.branches,
      isDraftingWithAi = isDraftingPrWithAi,
      aiGeneratedDraft = lastAiPrDraft,
      onDraftWithAi = onDraftPrWithAi,
      onSubmit = { title, body, head, base, isDraft ->
        showCreatePrDialog = false
        onCreatePullRequest(title, body, head, base, isDraft)
      },
      onDismiss = { showCreatePrDialog = false },
    )
  }
}

@Composable
private fun BranchesSection(
  activeBranch: String,
  branches: List<GitHubBranch>,
  isLoading: Boolean,
  onOpenCreateBranch: () -> Unit,
  onSwitchBranch: (String) -> Unit,
) {
  Column(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "ACTIVE: $activeBranch",
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )

      Button(
        onClick = onOpenCreateBranch,
        shape = MaterialTheme.shapes.extraSmall,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        modifier = Modifier.heightIn(min = 40.dp).testTag("new_branch_button"),
      ) {
        Icon(imageVector = Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("New Branch", style = MaterialTheme.typography.labelSmall)
      }
    }

    if (isLoading) {
      Box(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
      }
    } else if (branches.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = "No remote branches loaded. Tap refresh above.",
          style = ShellCodeTextStyles.codeSnippet,
          color = ShellTheme.colors.secondaryText,
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("branches_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(branches, key = { it.name }) { branch ->
          val isActive = branch.name == activeBranch
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = if (isActive) ShellTheme.colors.surfaceSubtle else MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, if (isActive) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("branch_item_${branch.name}"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Text(
                    text = branch.name,
                    style = ShellCodeTextStyles.codeSnippet,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  if (isActive) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                      color = MaterialTheme.colorScheme.onSurface,
                      shape = RoundedCornerShape(2.dp),
                    ) {
                      Text(
                        text = "ACTIVE",
                        style = ShellCodeTextStyles.toolBadge,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                      )
                    }
                  }
                  if (branch.isProtected) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                      imageVector = Icons.Outlined.Lock,
                      contentDescription = "Protected branch",
                      tint = ShellTheme.colors.secondaryText,
                      modifier = Modifier.size(14.dp),
                    )
                  }
                }
                if (branch.sha.isNotBlank()) {
                  Text(
                    text = "commit ${branch.sha.take(7)}",
                    style = ShellCodeTextStyles.toolBadge,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
              }

              if (!isActive) {
                OutlinedButton(
                  onClick = { onSwitchBranch(branch.name) },
                  shape = MaterialTheme.shapes.extraSmall,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier = Modifier.heightIn(min = 36.dp).testTag("switch_branch_btn_${branch.name}"),
                ) {
                  Text("Switch", style = MaterialTheme.typography.labelSmall)
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PullRequestsSection(
  pullRequests: List<GitHubPullRequest>,
  isLoading: Boolean,
  onOpenCreatePr: () -> Unit,
) {
  val context = LocalContext.current

  Column(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "PULL REQUESTS (${pullRequests.size})",
        style = ShellCodeTextStyles.toolBadge,
        color = MaterialTheme.colorScheme.onSurface,
      )

      Button(
        onClick = onOpenCreatePr,
        shape = MaterialTheme.shapes.extraSmall,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        modifier = Modifier.heightIn(min = 40.dp).testTag("open_create_pr_modal_button"),
      ) {
        Icon(imageVector = Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("Open PR", style = MaterialTheme.typography.labelSmall)
      }
    }

    if (isLoading) {
      Box(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
      }
    } else if (pullRequests.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = "No open pull requests found. Tap 'Open PR' to draft one.",
          style = ShellCodeTextStyles.codeSnippet,
          color = ShellTheme.colors.secondaryText,
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxWidth().testTag("pull_requests_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(pullRequests, key = { it.number }) { pr ->
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("pr_item_${pr.number}"),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                  Text(
                    text = "#${pr.number}",
                    style = ShellCodeTextStyles.codeSnippet,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Spacer(modifier = Modifier.width(6.dp))
                  Surface(
                    color =
                      if (pr.isDraft) ShellTheme.colors.surfaceSubtle
                      else if (pr.state == "open") ShellTheme.colors.diffAddedBg
                      else ShellTheme.colors.diffRemovedBg,
                    border =
                      BorderStroke(
                        1.dp,
                        if (pr.isDraft) ShellTheme.colors.border
                        else if (pr.state == "open") ShellTheme.colors.diffAddedText
                        else ShellTheme.colors.dangerAccent,
                      ),
                    shape = RoundedCornerShape(2.dp),
                  ) {
                    Text(
                      text = if (pr.isDraft) "DRAFT" else pr.state.uppercase(),
                      style = ShellCodeTextStyles.toolBadge,
                      color =
                        if (pr.isDraft) ShellTheme.colors.secondaryText
                        else if (pr.state == "open") ShellTheme.colors.diffAddedText
                        else ShellTheme.colors.dangerAccent,
                      modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                  }
                }

                if (pr.htmlUrl.isNotBlank()) {
                  IconButton(
                    onClick = {
                      runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(pr.htmlUrl))
                        context.startActivity(intent)
                      }
                    },
                    modifier = Modifier.size(32.dp).testTag("open_pr_url_${pr.number}"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.OpenInNew,
                      contentDescription = "Open in GitHub",
                      tint = ShellTheme.colors.secondaryText,
                      modifier = Modifier.size(16.dp),
                    )
                  }
                }
              }

              Text(
                text = pr.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )

              Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                  text = pr.headBranch,
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                  imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                  contentDescription = "into",
                  tint = ShellTheme.colors.secondaryText,
                  modifier = Modifier.size(12.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = pr.baseBranch,
                  style = ShellCodeTextStyles.toolBadge,
                  color = ShellTheme.colors.secondaryText,
                )
                if (pr.authorUsername.isNotBlank()) {
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = "by @${pr.authorUsername}",
                    style = ShellCodeTextStyles.toolBadge,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
              }

              if (pr.body.isNotBlank()) {
                Text(
                  text = pr.body.take(120),
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun CreateBranchDialog(
  currentBranch: String,
  existingBranches: List<GitHubBranch>,
  onConfirm: (newBranch: String, sourceBranch: String) -> Unit,
  onDismiss: () -> Unit,
) {
  var newBranchName by remember { mutableStateOf("") }
  var sourceBranch by remember { mutableStateOf(currentBranch) }

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = MaterialTheme.shapes.small,
    containerColor = MaterialTheme.colorScheme.surface,
    title = {
      Text(
        text = "Create Git Branch",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = newBranchName,
          onValueChange = { newBranchName = it },
          label = { Text("New Branch Name") },
          placeholder = { Text("e.g. feature/jwt-guard") },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("branch_name_input"),
        )

        OutlinedTextField(
          value = sourceBranch,
          onValueChange = { sourceBranch = it },
          label = { Text("Source Branch (base)") },
          placeholder = { Text(currentBranch) },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("source_branch_input"),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(newBranchName.trim(), sourceBranch.trim()) },
        enabled = newBranchName.isNotBlank(),
        shape = MaterialTheme.shapes.extraSmall,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        modifier = Modifier.heightIn(min = 44.dp).testTag("confirm_create_branch_button"),
      ) {
        Text("Create Branch")
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.heightIn(min = 44.dp),
      ) {
        Text("Cancel", color = ShellTheme.colors.secondaryText)
      }
    },
  )
}

@Composable
private fun CreatePullRequestDialog(
  currentBranch: String,
  existingBranches: List<GitHubBranch>,
  isDraftingWithAi: Boolean,
  aiGeneratedDraft: Pair<String, String>?,
  onDraftWithAi: (headBranch: String, baseBranch: String) -> Unit,
  onSubmit: (title: String, body: String, head: String, base: String, isDraft: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var prTitle by remember { mutableStateOf(aiGeneratedDraft?.first.orEmpty()) }
  var prBody by remember { mutableStateOf(aiGeneratedDraft?.second.orEmpty()) }
  var headBranch by remember { mutableStateOf(currentBranch) }
  var baseBranch by remember { mutableStateOf("main") }
  var isDraft by remember { mutableStateOf(false) }

  // Update when AI draft completes
  LaunchedEffect(aiGeneratedDraft) {
    if (aiGeneratedDraft != null) {
      if (prTitle.isBlank()) prTitle = aiGeneratedDraft.first
      if (prBody.isBlank()) prBody = aiGeneratedDraft.second
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = MaterialTheme.shapes.small,
    containerColor = MaterialTheme.colorScheme.surface,
    title = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Open Pull Request",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )

        OutlinedButton(
          onClick = { onDraftWithAi(headBranch, baseBranch) },
          enabled = !isDraftingWithAi,
          shape = MaterialTheme.shapes.extraSmall,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.heightIn(min = 36.dp).testTag("ai_draft_pr_button"),
        ) {
          if (isDraftingWithAi) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(4.dp))
            Text("Drafting...", style = MaterialTheme.typography.labelSmall)
          } else {
            Icon(
              imageVector = Icons.Outlined.AutoAwesome,
              contentDescription = null,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text("Draft with AI", style = MaterialTheme.typography.labelSmall)
          }
        }
      }
    },
    text = {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedTextField(
            value = headBranch,
            onValueChange = { headBranch = it },
            label = { Text("Head (from)") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.weight(1f).testTag("pr_head_branch_input"),
          )

          OutlinedTextField(
            value = baseBranch,
            onValueChange = { baseBranch = it },
            label = { Text("Base (into)") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier = Modifier.weight(1f).testTag("pr_base_branch_input"),
          )
        }

        OutlinedTextField(
          value = prTitle,
          onValueChange = { prTitle = it },
          label = { Text("Pull Request Title") },
          placeholder = { Text("e.g. feat: harden JWT authentication guard") },
          singleLine = true,
          textStyle = MaterialTheme.typography.bodyMedium,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("pr_title_input"),
        )

        OutlinedTextField(
          value = prBody,
          onValueChange = { prBody = it },
          label = { Text("PR Description (Markdown)") },
          placeholder = { Text("Describe changes, security review, and tests...") },
          minLines = 4,
          maxLines = 8,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("pr_body_input"),
        )

        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clickable { isDraft = !isDraft }
              .padding(vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Box(
            modifier =
              Modifier.size(18.dp)
                .border(1.dp, if (isDraft) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.border, RoundedCornerShape(3.dp))
                .background(if (isDraft) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
          ) {
            if (isDraft) {
              Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.surface,
                modifier = Modifier.size(14.dp),
              )
            }
          }
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = "Mark as Draft (not ready for merge)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(prTitle.trim(), prBody.trim(), headBranch.trim(), baseBranch.trim(), isDraft) },
        enabled = prTitle.isNotBlank() && headBranch.isNotBlank(),
        shape = MaterialTheme.shapes.extraSmall,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors =
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
          ),
        modifier = Modifier.heightIn(min = 44.dp).testTag("submit_create_pr_button"),
      ) {
        Text("Submit PR")
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.heightIn(min = 44.dp),
      ) {
        Text("Cancel", color = ShellTheme.colors.secondaryText)
      }
    },
  )
}
