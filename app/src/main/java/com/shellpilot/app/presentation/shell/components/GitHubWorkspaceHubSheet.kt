package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shellpilot.app.domain.model.GitHubAuthState
import com.shellpilot.app.domain.model.GitHubRepoSummary
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubWorkspaceHubSheet(
  gitHubAuthState: GitHubAuthState,
  repos: List<GitHubRepoSummary>,
  isLoadingRepos: Boolean,
  isCreatingRepo: Boolean,
  isCloningRepo: Boolean,
  activeProject: ProjectContext,
  initialTab: Int = 0,
  onEvent: (MainUiEvent) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
    modifier = Modifier.testTag("github_workspace_hub_sheet"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .padding(bottom = 16.dp),
    ) {
      // Top Bar: Title & Account Chip
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Box(
            modifier =
              Modifier.size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ShellTheme.colors.surfaceSubtle),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Outlined.CloudDownload,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(20.dp),
            )
          }
          Column {
            Text(
              text = "GITHUB WORKSPACE HUB",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            val accountLabel =
              when (gitHubAuthState) {
                is GitHubAuthState.Connected -> "@${gitHubAuthState.profile.username}"
                is GitHubAuthState.Authenticating,
                is GitHubAuthState.AwaitingDeviceAuthorization -> "Connecting..."
                else -> "Not connected"
              }
            Text(
              text = accountLabel,
              style = MaterialTheme.typography.labelSmall,
              color =
                if (gitHubAuthState is GitHubAuthState.Connected) Color(0xFF10B981)
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          if (gitHubAuthState is GitHubAuthState.Connected) {
            IconButton(
              onClick = { onEvent(MainUiEvent.RefreshGitHubRepos) },
              modifier = Modifier.size(40.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = "Refresh repos",
                modifier = Modifier.size(18.dp),
              )
            }
          }
          IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(40.dp).testTag("github_hub_close_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = "Close",
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      // Tabs: Your Repos, Clone from URL, Create Repo
      SecondaryTabRow(
        selectedTabIndex = selectedTab,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
        divider = { HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border) },
      ) {
        Tab(
          selected = selectedTab == 0,
          onClick = { selectedTab = 0 },
          modifier = Modifier.testTag("github_hub_tab_repos").heightIn(min = 48.dp),
          text = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
              Text("Your Repos", style = MaterialTheme.typography.labelMedium)
            }
          },
        )
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          modifier = Modifier.testTag("github_hub_tab_clone").heightIn(min = 48.dp),
          text = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
              Text("Clone URL", style = MaterialTheme.typography.labelMedium)
            }
          },
        )
        Tab(
          selected = selectedTab == 2,
          onClick = { selectedTab = 2 },
          modifier = Modifier.testTag("github_hub_tab_create").heightIn(min = 48.dp),
          text = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Icon(imageVector = Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Text("Create Repo", style = MaterialTheme.typography.labelMedium)
            }
          },
        )
      }

      // Tab Content
      when (selectedTab) {
        0 -> {
          GitHubReposTabContent(
            gitHubAuthState = gitHubAuthState,
            repos = repos,
            isLoadingRepos = isLoadingRepos,
            isCloning = isCloningRepo,
            activeProjectName = activeProject.name,
            onClone = { repo, createNew ->
              onEvent(
                MainUiEvent.CloneGitHubRepository(
                  repoUrlOrSlug = repo.fullName,
                  branch = repo.defaultBranch,
                  createNewWorkspace = createNew,
                )
              )
            },
            onSignIn = { onEvent(MainUiEvent.SignInWithGitHub) },
          )
        }
        1 -> {
          GitHubCloneUrlTabContent(
            activeProjectName = activeProject.name,
            isCloning = isCloningRepo,
            onClone = { url, branch, createNew ->
              onEvent(
                MainUiEvent.CloneGitHubRepository(
                  repoUrlOrSlug = url,
                  branch = branch.takeIf { it.isNotBlank() },
                  createNewWorkspace = createNew,
                )
              )
            },
          )
        }
        2 -> {
          GitHubCreateRepoTabContent(
            gitHubAuthState = gitHubAuthState,
            activeProjectName = activeProject.name,
            isCreating = isCreatingRepo,
            onCreate = { name, desc, isPrivate, autoInit, createNew ->
              onEvent(
                MainUiEvent.CreateGitHubRepository(
                  name = name,
                  description = desc,
                  isPrivate = isPrivate,
                  autoInit = autoInit,
                  cloneIntoWorkspace = true,
                  createNewWorkspace = createNew,
                )
              )
            },
            onSignIn = { onEvent(MainUiEvent.SignInWithGitHub) },
          )
        }
      }
    }
  }
}

@Composable
private fun GitHubReposTabContent(
  gitHubAuthState: GitHubAuthState,
  repos: List<GitHubRepoSummary>,
  isLoadingRepos: Boolean,
  isCloning: Boolean,
  activeProjectName: String,
  onClone: (GitHubRepoSummary, Boolean) -> Unit,
  onSignIn: () -> Unit,
) {
  if (gitHubAuthState !is GitHubAuthState.Connected) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
        modifier = Modifier.size(64.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Outlined.Folder,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp),
          )
        }
      }
      Text(
        text = "Connect Your GitHub Account",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = "Sign in with GitHub to view your public and private repositories, clone them directly into workspaces, and sync your commits.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
      )
      Button(
        onClick = onSignIn,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.heightIn(min = 48.dp).fillMaxWidth(),
      ) {
        Text("Sign In with GitHub")
      }
    }
    return
  }

  var searchQuery by remember { mutableStateOf("") }
  val filteredRepos =
    remember(repos, searchQuery) {
      if (searchQuery.isBlank()) repos
      else repos.filter { it.fullName.contains(searchQuery.trim(), ignoreCase = true) }
    }

  Column(
    modifier = Modifier.fillMaxWidth().padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    OutlinedTextField(
      value = searchQuery,
      onValueChange = { searchQuery = it },
      label = { Text("Filter your repositories...") },
      leadingIcon = {
        Icon(imageVector = Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
      },
      trailingIcon = {
        if (searchQuery.isNotEmpty()) {
          IconButton(onClick = { searchQuery = "" }) {
            Icon(imageVector = Icons.Outlined.Clear, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
          }
        }
      },
      singleLine = true,
      textStyle = ShellCodeTextStyles.codeSnippet,
      modifier = Modifier.fillMaxWidth().testTag("github_hub_repo_search_input"),
    )

    if (isLoadingRepos) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Text("Loading repositories...", style = MaterialTheme.typography.bodySmall)
      }
    } else if (filteredRepos.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = if (searchQuery.isBlank()) "No repositories found for this account." else "No repos match '$searchQuery'",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        items(filteredRepos, key = { it.id }) { repo ->
          GitHubRepoCard(
            repo = repo,
            activeProjectName = activeProjectName,
            isCloning = isCloning,
            onCloneIntoCurrent = { onClone(repo, false) },
            onCloneIntoNew = { onClone(repo, true) },
          )
        }
      }
    }
  }
}

@Composable
private fun GitHubRepoCard(
  repo: GitHubRepoSummary,
  activeProjectName: String,
  isCloning: Boolean,
  onCloneIntoCurrent: () -> Unit,
  onCloneIntoNew: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = repo.name,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
          shape = RoundedCornerShape(4.dp),
          color = if (repo.isPrivate) Color(0x22F59E0B) else Color(0x2210B981),
          border = BorderStroke(1.dp, if (repo.isPrivate) Color(0xFFF59E0B) else Color(0xFF10B981)),
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Icon(
              imageVector = if (repo.isPrivate) Icons.Outlined.Lock else Icons.Outlined.Public,
              contentDescription = null,
              modifier = Modifier.size(10.dp),
              tint = if (repo.isPrivate) Color(0xFFF59E0B) else Color(0xFF10B981),
            )
            Text(
              text = if (repo.isPrivate) "Private" else "Public",
              style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
              color = if (repo.isPrivate) Color(0xFFF59E0B) else Color(0xFF10B981),
            )
          }
        }
      }

      Text(
        text = repo.fullName,
        style = ShellCodeTextStyles.codeSnippet.copy(fontSize = 11.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (repo.description.isNotBlank()) {
        Text(
          text = repo.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = onCloneIntoCurrent,
          enabled = !isCloning,
          shape = MaterialTheme.shapes.extraSmall,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
          Text("Into Current ($activeProjectName)", style = MaterialTheme.typography.labelSmall)
        }
        Button(
          onClick = onCloneIntoNew,
          enabled = !isCloning,
          shape = MaterialTheme.shapes.extraSmall,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
          Text("New Workspace", style = MaterialTheme.typography.labelSmall)
        }
      }
    }
  }
}

@Composable
private fun GitHubCloneUrlTabContent(
  activeProjectName: String,
  isCloning: Boolean,
  onClone: (String, String, Boolean) -> Unit,
) {
  var urlInput by remember { mutableStateOf("") }
  var branchInput by remember { mutableStateOf("main") }
  var createNewWorkspace by remember { mutableStateOf(false) }

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = "CLONE FROM REPOSITORY URL",
      style = ShellCodeTextStyles.toolBadge,
      color = MaterialTheme.colorScheme.onSurface,
    )
    Text(
      text = "Enter a Git clone URL (HTTPS/SSH) or GitHub slug (owner/repo). You can choose to clone directly into this workspace or generate a new workspace.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    OutlinedTextField(
      value = urlInput,
      onValueChange = { urlInput = it },
      label = { Text("Repository URL or slug") },
      placeholder = { Text("https://github.com/owner/repo.git or owner/repo") },
      singleLine = true,
      textStyle = ShellCodeTextStyles.codeSnippet,
      modifier = Modifier.fillMaxWidth().testTag("github_hub_clone_url_input"),
    )

    OutlinedTextField(
      value = branchInput,
      onValueChange = { branchInput = it },
      label = { Text("Branch (optional)") },
      placeholder = { Text("main") },
      singleLine = true,
      textStyle = ShellCodeTextStyles.codeSnippet,
      modifier = Modifier.fillMaxWidth().testTag("github_hub_clone_branch_input"),
    )

    Text(
      text = "DESTINATION",
      style = ShellCodeTextStyles.toolBadge,
      color = MaterialTheme.colorScheme.onSurface,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.small,
        color =
          if (!createNewWorkspace) ShellTheme.colors.surfaceSubtle
          else MaterialTheme.colorScheme.surface,
        border =
          BorderStroke(
            1.dp,
            if (!createNewWorkspace) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
          ),
        modifier =
          Modifier.weight(1f)
            .clickable { createNewWorkspace = false }
            .padding(2.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Text(
            text = "Current Workspace",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = activeProjectName,
            style = ShellCodeTextStyles.codeSnippet.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Surface(
        shape = MaterialTheme.shapes.small,
        color =
          if (createNewWorkspace) ShellTheme.colors.surfaceSubtle
          else MaterialTheme.colorScheme.surface,
        border =
          BorderStroke(
            1.dp,
            if (createNewWorkspace) MaterialTheme.colorScheme.primary else ShellTheme.colors.border,
          ),
        modifier =
          Modifier.weight(1f)
            .clickable { createNewWorkspace = true }
            .padding(2.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Text(
            text = "New Workspace",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = "Name from repository",
            style = ShellCodeTextStyles.codeSnippet.copy(fontSize = 11.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Button(
      onClick = {
        val clean = urlInput.trim()
        if (clean.isNotBlank()) {
          onClone(clean, branchInput.trim(), createNewWorkspace)
        }
      },
      enabled = urlInput.isNotBlank() && !isCloning,
      shape = MaterialTheme.shapes.small,
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("github_hub_clone_submit_button"),
    ) {
      if (isCloning) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Cloning repository...")
      } else {
        Icon(imageVector = Icons.Outlined.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Clone Repository")
      }
    }
  }
}

@Composable
private fun GitHubCreateRepoTabContent(
  gitHubAuthState: GitHubAuthState,
  activeProjectName: String,
  isCreating: Boolean,
  onCreate: (name: String, desc: String, isPrivate: Boolean, autoInit: Boolean, createNew: Boolean) -> Unit,
  onSignIn: () -> Unit,
) {
  if (gitHubAuthState !is GitHubAuthState.Connected) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      Text(
        text = "Sign In to Create Repositories",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
      )
      Text(
        text = "Connect your GitHub account to create new remote repositories directly from ShellPilot with custom visibility and auto-initialization.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
      )
      Button(
        onClick = onSignIn,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.heightIn(min = 48.dp).fillMaxWidth(),
      ) {
        Text("Sign In with GitHub")
      }
    }
    return
  }

  var repoName by remember { mutableStateOf("") }
  var repoDesc by remember { mutableStateOf("") }
  var isPrivate by remember { mutableStateOf(false) }
  var autoInit by remember { mutableStateOf(true) }
  var createNewWorkspace by remember { mutableStateOf(false) }

  Column(
    modifier =
      Modifier.fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = "CREATE GITHUB REPOSITORY",
      style = ShellCodeTextStyles.toolBadge,
      color = MaterialTheme.colorScheme.onSurface,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = RoundedCornerShape(4.dp),
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, ShellTheme.colors.border),
      ) {
        Text(
          text = gitHubAuthState.profile.username,
          style = ShellCodeTextStyles.codeSnippet,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
        )
      }
      Text("/", style = MaterialTheme.typography.titleMedium)
      OutlinedTextField(
        value = repoName,
        onValueChange = { repoName = it },
        label = { Text("Repository Name") },
        placeholder = { Text("my-new-app") },
        singleLine = true,
        textStyle = ShellCodeTextStyles.codeSnippet,
        modifier = Modifier.weight(1f).testTag("github_hub_create_name_input"),
      )
    }

    OutlinedTextField(
      value = repoDesc,
      onValueChange = { repoDesc = it },
      label = { Text("Description (optional)") },
      placeholder = { Text("Created via ShellPilot Android") },
      singleLine = true,
      textStyle = ShellCodeTextStyles.codeSnippet,
      modifier = Modifier.fillMaxWidth().testTag("github_hub_create_desc_input"),
    )

    Text(
      text = "VISIBILITY",
      style = ShellCodeTextStyles.toolBadge,
      color = MaterialTheme.colorScheme.onSurface,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = if (!isPrivate) ShellTheme.colors.surfaceSubtle else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (!isPrivate) Color(0xFF10B981) else ShellTheme.colors.border),
        modifier =
          Modifier.weight(1f)
            .clickable { isPrivate = false }
            .padding(2.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(imageVector = Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFF10B981))
            Text("Public", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text("Anyone on the internet can see this repository.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      Surface(
        shape = MaterialTheme.shapes.small,
        color = if (isPrivate) ShellTheme.colors.surfaceSubtle else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (isPrivate) Color(0xFFF59E0B) else ShellTheme.colors.border),
        modifier =
          Modifier.weight(1f)
            .clickable { isPrivate = true }
            .padding(2.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(imageVector = Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFFF59E0B))
            Text("Private", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text("You choose who can see and commit to this repository.", style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Initialize with README", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        Text("Add a README.md file so you can immediately clone and work.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      Switch(
        checked = autoInit,
        onCheckedChange = { autoInit = it },
        colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.primary),
      )
    }

    HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

    Text(
      text = "WORKSPACE BINDING",
      style = ShellCodeTextStyles.toolBadge,
      color = MaterialTheme.colorScheme.onSurface,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.small,
        color = if (!createNewWorkspace) ShellTheme.colors.surfaceSubtle else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (!createNewWorkspace) MaterialTheme.colorScheme.primary else ShellTheme.colors.border),
        modifier =
          Modifier.weight(1f)
            .clickable { createNewWorkspace = false }
            .padding(2.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Text("Into Current ($activeProjectName)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          Text("Bind and clone into active workspace", style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      Surface(
        shape = MaterialTheme.shapes.small,
        color = if (createNewWorkspace) ShellTheme.colors.surfaceSubtle else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (createNewWorkspace) MaterialTheme.colorScheme.primary else ShellTheme.colors.border),
        modifier =
          Modifier.weight(1f)
            .clickable { createNewWorkspace = true }
            .padding(2.dp),
      ) {
        Column(modifier = Modifier.padding(10.dp)) {
          Text("New Workspace", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
          Text("Create a dedicated workspace", style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Button(
      onClick = {
        val clean = repoName.trim()
        if (clean.isNotBlank()) {
          onCreate(clean, repoDesc.trim(), isPrivate, autoInit, createNewWorkspace)
        }
      },
      enabled = repoName.isNotBlank() && !isCreating,
      shape = MaterialTheme.shapes.small,
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("github_hub_create_submit_button"),
    ) {
      if (isCreating) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
        Spacer(modifier = Modifier.width(8.dp))
        Text("Creating repository...")
      } else {
        Icon(imageVector = Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text("Create & Initialize on GitHub")
      }
    }
  }
}
