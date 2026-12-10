package com.shellpilot.app.presentation.shell

import android.util.Log
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.GitSyncAction
import com.shellpilot.app.domain.model.NoteStylePreset
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RecentEditorFile
import com.shellpilot.app.domain.model.WorkspaceFilePreview
import com.shellpilot.app.domain.model.WorkspaceNote
import com.shellpilot.app.domain.model.WorkspaceTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock

internal fun MainViewModel.handleWorkspaceAndGitEvent(event: MainUiEvent): Boolean {
  when (event) {
    is MainUiEvent.SelectProject -> {
      hasUserSelectedProject = true
      switchToProject(event.project)
    }

    is MainUiEvent.SelectChat -> {
      switchToChat(event.chatId)
    }

    is MainUiEvent.CreateProject -> {
      hasUserSelectedProject = true
      viewModelScopeLaunch {
        startupReady.await()
        workspaceRepository
          .createProject(event.name, event.branch, event.sandboxImage)
          .onSuccess { created ->
            _uiState.update { it.copy(activeTab = WorkspaceTab.AGENT) }
            switchToProject(created)
          }
          .onFailure { err ->
            _uiState.update { it.copy(fileActionError = err.message) }
          }
      }
    }

    is MainUiEvent.RenameProject -> {
      viewModelScopeLaunch {
        startupReady.await()
        workspaceRepository
          .renameProject(event.projectId, event.newName)
          .onFailure { err ->
            _uiState.update { it.copy(fileActionError = err.message) }
          }
      }
    }

    is MainUiEvent.DeleteProject -> {
      val currentActiveId = _uiState.value.activeProject.id
      viewModelScopeLaunch {
        startupReady.await()
        workspaceRepository
          .deleteProject(event.projectId)
          .onSuccess {
            if (event.projectId == currentActiveId) {
              val fallback = workspaceRepository.observeProjects().first().firstOrNull()
              if (fallback != null) {
                switchToProject(fallback)
              }
            }
          }
          .onFailure { err ->
            _uiState.update { it.copy(fileActionError = err.message) }
          }
      }
    }

    is MainUiEvent.ClearConversation -> {
      orchestrator.resetSessionAutoAllow()
      livePreviewManager.stopPreviewAsync("Cleared chat conversation")
      val projectId = _uiState.value.activeProject.id
      loadedMessagesChatId = null
      _uiState.update {
        it.copy(selectedToolForApproval = null, isPreviewViewerOpen = false)
      }
      viewModelScopeLaunch {
        startupReady.await()
        val selectedState =
          _uiState.first {
            it.activeChatId != null || it.activeProject.id != projectId
          }
        if (selectedState.activeProject.id != projectId) return@viewModelScopeLaunch
        val project = selectedState.activeProject
        val activeChatId = selectedState.activeChatId ?: return@viewModelScopeLaunch
        userPreferencesRepository.clearClaudeSessionId(activeChatId)
        val fresh =
          persistMessagesMutex.withLock {
            workspaceRepository.clearChatMessages(
              workspaceId = project.id,
              chatId = activeChatId,
              workspaceName = project.name,
            ).also {
              persistedMessagesChatId = activeChatId
              persistedMessagesSnapshot = it
            }
          }
        activeProjectIdFlow.value = project.id
        activeChatIdFlow.value = activeChatId
        orchestrator.replaceMessages(fresh)
        loadedMessagesChatId = activeChatId
        refreshChatsInternal(project.id)
        refreshRecentChatsInternal(_uiState.value.projects)
      }
    }

    is MainUiEvent.StartNewChat -> {
      hasUserSelectedProject = true
      viewModelScopeLaunch {
        startupReady.await()
        val project = _uiState.value.activeProject
        workspaceRepository
          .createChat(project.id, project.name)
          .onSuccess { chat ->
            _uiState.update {
              it.copy(
                activeTab = WorkspaceTab.AGENT,
                isSettingsOpen = false,
                isPreviewViewerOpen = false,
                chats = listOf(chat) + it.chats.filterNot { existing -> existing.id == chat.id },
              )
            }
            switchToChat(chat.id)
          }
          .onFailure { err ->
            _uiState.update { it.copy(fileActionError = err.message) }
          }
      }
    }

    is MainUiEvent.ToggleDirectory -> {
      _uiState.update { state ->
        val next =
          if (event.path in state.expandedDirectories) {
            state.expandedDirectories - event.path
          } else {
            state.expandedDirectories + event.path
          }
        state.copy(expandedDirectories = next)
      }
    }

    is MainUiEvent.SetCurrentDirectory -> {
      val normalized = normalizeRelativeDir(event.path)
      _uiState.update { it.copy(currentDirectory = normalized, fileActionError = null) }
    }

    is MainUiEvent.NavigateDirectoryUp -> {
      _uiState.update { state ->
        val parent =
          if ('/' in state.currentDirectory) state.currentDirectory.substringBeforeLast('/')
          else ""
        state.copy(currentDirectory = parent, fileActionError = null)
      }
    }

    is MainUiEvent.OpenFilePreview -> {
      val projectId = _uiState.value.activeProject.id
      viewModelScopeLaunch {
        openFileIntoEditorInternal(projectId = projectId, relativePath = event.node.path)
      }
    }

    is MainUiEvent.CloseFilePreview -> {
      _uiState.update { it.copy(selectedFilePreview = null) }
    }

    is MainUiEvent.CreateWorkspaceFile -> saveFileInternal(event.relativePath, event.content)

    is MainUiEvent.SaveWorkspaceFile -> saveFileInternal(event.relativePath, event.content)

    is MainUiEvent.CreateWorkspaceDir -> {
      val projectId = _uiState.value.activeProject.id
      val normalizedDir = normalizeRelativeDir(event.relativePath)
      viewModelScopeLaunch {
        fileRepository
          .createDir(projectId, normalizedDir)
          .onSuccess {
            val ancestorDirs = collectAncestorDirs(normalizedDir)
            _uiState.update { state ->
              state.copy(
                fileActionError = null,
                expandedDirectories = state.expandedDirectories + ancestorDirs,
                explicitFolders = state.explicitFolders + ancestorDirs,
              )
            }
          }
          .onFailure { error ->
            _uiState.update {
              it.copy(
                fileActionError = error.message,
                activeNotification = nextNotification(error.message, NotificationTone.ERROR) ?: it.activeNotification,
              )
            }
          }
      }
    }

    is MainUiEvent.RenameWorkspaceFile -> {
      val projectId = _uiState.value.activeProject.id
      val oldPath = normalizeRelativeDir(event.oldRelativePath)
      val newPath = normalizeRelativeDir(event.newRelativePath)
      viewModelScopeLaunch {
        fileRepository
          .renameFile(projectId, oldPath, newPath)
          .onSuccess {
            _uiState.update { state ->
              val updatedPreview =
                if (state.selectedFilePreview?.path == oldPath) {
                  state.selectedFilePreview.copy(path = newPath)
                } else {
                  state.selectedFilePreview
                }
              val updatedExplicit =
                state.explicitFolders
                  .map { folder ->
                    when {
                      folder == oldPath -> newPath
                      folder.startsWith("$oldPath/") ->
                        "$newPath/${folder.removePrefix("$oldPath/")}"
                      else -> folder
                    }
                  }
                  .toSet()
              val updatedCwd =
                when {
                  state.currentDirectory == oldPath -> newPath
                  state.currentDirectory.startsWith("$oldPath/") ->
                    "$newPath/${state.currentDirectory.removePrefix("$oldPath/")}"
                  else -> state.currentDirectory
                }
              state.copy(
                selectedFilePreview = updatedPreview,
                explicitFolders = updatedExplicit,
                currentDirectory = updatedCwd,
                fileActionError = null,
              )
            }
            workspaceRepository.renameRecentEditorFile(projectId, oldPath, newPath)
            refreshGitStatusInternal(projectId)
            livePreviewManager.onWorkspaceFilesChangedAsync(
              _uiState.value.activeProject,
              listOf(oldPath, newPath),
            )
          }
          .onFailure { error ->
            _uiState.update { it.copy(fileActionError = error.message) }
          }
      }
    }

    is MainUiEvent.DeleteWorkspaceFile -> {
      val projectId = _uiState.value.activeProject.id
      val deletedPath = normalizeRelativeDir(event.relativePath)
      viewModelScopeLaunch {
        fileRepository
          .deleteFile(projectId, deletedPath)
          .onSuccess {
            _uiState.update { state ->
              val clearedPreview =
                if (state.selectedFilePreview?.path == deletedPath) null
                else state.selectedFilePreview
              val updatedExplicit =
                state.explicitFolders
                  .filterNot { it == deletedPath || it.startsWith("$deletedPath/") }
                  .toSet()
              val updatedCwd =
                if (
                  state.currentDirectory == deletedPath ||
                    state.currentDirectory.startsWith("$deletedPath/")
                ) {
                  if ('/' in deletedPath) deletedPath.substringBeforeLast('/') else ""
                } else {
                  state.currentDirectory
                }
              state.copy(
                selectedFilePreview = clearedPreview,
                explicitFolders = updatedExplicit,
                currentDirectory = updatedCwd,
                fileActionError = null,
              )
            }
            workspaceRepository.removeRecentEditorFile(projectId, deletedPath)
            refreshGitStatusInternal(projectId)
            livePreviewManager.onWorkspaceFilesChangedAsync(
              _uiState.value.activeProject,
              listOf(deletedPath),
            )
          }
          .onFailure { error ->
            _uiState.update {
              it.copy(
                fileActionError = error.message,
                activeNotification = nextNotification(error.message, NotificationTone.ERROR) ?: it.activeNotification,
              )
            }
          }
      }
    }

    is MainUiEvent.ClearFileActionError -> {
      _uiState.update { it.copy(fileActionError = null) }
    }

    is MainUiEvent.OpenIdeFile -> {
      val projectId = _uiState.value.activeProject.id
      _uiState.update { it.copy(activeTab = WorkspaceTab.IDE) }
      viewModelScopeLaunch {
        openFileIntoEditorInternal(projectId = projectId, relativePath = event.relativePath)
      }
    }

    is MainUiEvent.SelectNote -> {
      _uiState.update { it.copy(selectedNoteId = event.noteId) }
    }

    is MainUiEvent.CreateWorkspaceNote -> {
      val now = System.currentTimeMillis()
      val note =
        WorkspaceNote(
          id = "note-${java.util.UUID.randomUUID().toString().take(8)}",
          projectId = _uiState.value.activeProject.id,
          title = event.title.trim().ifEmpty { "Untitled Note" },
          topic = event.topic.trim().ifEmpty { "General" },
          content = "",
          isReadOnly = false,
          isPinned = false,
          stylePreset = NoteStylePreset.STANDARD,
          createdAtMs = now,
          updatedAtMs = now,
        )
      _uiState.update { state ->
        state.copy(
          notes = listOf(note) + state.notes,
          selectedNoteId = note.id,
        )
      }
      viewModelScopeLaunch { workspaceRepository.upsertNote(note) }
    }

    is MainUiEvent.SaveWorkspaceNote -> {
      val existing = _uiState.value.notes.firstOrNull { it.id == event.note.id }
      if (existing != null && existing.isReadOnly && event.note.isReadOnly) {
        val onlyPinChanged = existing.copy(isPinned = event.note.isPinned) == event.note
        if (!onlyPinChanged) return true
      }
      val updated = event.note.copy(updatedAtMs = System.currentTimeMillis())
      _uiState.update { state ->
        val nextList =
          if (state.notes.any { it.id == updated.id }) {
            state.notes.map { if (it.id == updated.id) updated else it }
          } else {
            listOf(updated) + state.notes
          }.sortedWith(compareByDescending<WorkspaceNote> { it.isPinned }.thenByDescending { it.updatedAtMs })
        state.copy(notes = nextList, selectedNoteId = updated.id)
      }
      viewModelScopeLaunch { workspaceRepository.upsertNote(updated) }
    }

    is MainUiEvent.ToggleNoteReadOnly -> {
      val target = _uiState.value.notes.firstOrNull { it.id == event.noteId } ?: return true
      val toggled = target.copy(isReadOnly = !target.isReadOnly, updatedAtMs = System.currentTimeMillis())
      _uiState.update { state ->
        state.copy(notes = state.notes.map { if (it.id == toggled.id) toggled else it })
      }
      viewModelScopeLaunch { workspaceRepository.upsertNote(toggled) }
    }

    is MainUiEvent.ToggleNotePinned -> {
      val target = _uiState.value.notes.firstOrNull { it.id == event.noteId } ?: return true
      val toggled = target.copy(isPinned = !target.isPinned, updatedAtMs = System.currentTimeMillis())
      _uiState.update { state ->
        val next =
          state.notes
            .map { if (it.id == toggled.id) toggled else it }
            .sortedWith(compareByDescending<WorkspaceNote> { it.isPinned }.thenByDescending { it.updatedAtMs })
        state.copy(notes = next)
      }
      viewModelScopeLaunch { workspaceRepository.upsertNote(toggled) }
    }

    is MainUiEvent.DeleteWorkspaceNote -> {
      _uiState.update { state ->
        val remaining = state.notes.filterNot { it.id == event.noteId }
        val nextSelection =
          if (state.selectedNoteId == event.noteId) null else state.selectedNoteId
        state.copy(notes = remaining, selectedNoteId = nextSelection)
      }
      viewModelScopeLaunch { workspaceRepository.deleteNote(event.noteId) }
    }

    is MainUiEvent.SignInWithGitHub -> gitHubAuthPort.signInWithGitHub()

    is MainUiEvent.CancelGitHubSignIn -> gitHubAuthPort.cancelSignIn()

    is MainUiEvent.SignOutGitHub -> {
      if (rejectLockedKeyAction()) return true
      viewModelScopeLaunch {
        gitHubAuthPort.signOut()
        _uiState.update {
          it.copy(
            gitHubRepos = emptyList(),
            vaultStatusMessage = "Signed out of GitHub and revoked OAuth token.",
          )
        }
      }
    }

    is MainUiEvent.RefreshGitHubRepos -> viewModelScopeLaunch { refreshGitHubReposInternal() }

    is MainUiEvent.SetGitRepoSheetOpen -> {
      _uiState.update { it.copy(isGitRepoSheetOpen = event.open) }
      if (event.open && _uiState.value.gitHubRepos.isEmpty()) {
        viewModelScopeLaunch { refreshGitHubReposInternal() }
      }
    }

    is MainUiEvent.PullGitHubRepo -> {
      val projectId = _uiState.value.activeProject.id
      _uiState.update {
        it.copy(
          isGitRepoSheetOpen = false,
          gitSyncState = it.gitSyncState.copy(isSyncing = true),
        )
      }
      viewModelScopeLaunch {
        gitSyncPort
          .pullRepositoryIntoWorkspace(projectId, event.repoFullName, event.branch)
          .onSuccess { fileCount ->
            refreshGitStatusInternal(projectId)
            livePreviewManager.onWorkspaceFilesChangedAsync(
              _uiState.value.activeProject,
              listOf(event.repoFullName),
            )
            _uiState.update {
              it.copy(
                gitSyncState = it.gitSyncState.copy(isSyncing = false),
                vaultStatusMessage = "Pulled $fileCount files from ${event.repoFullName}@${event.branch}.",
              )
            }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                gitSyncState = it.gitSyncState.copy(isSyncing = false),
                vaultStatusMessage = "GitHub pull failed: ${err.message}",
              )
            }
          }
      }
    }

    is MainUiEvent.RefreshGitStatus -> {
      viewModelScopeLaunch { refreshGitStatusInternal(_uiState.value.activeProject.id) }
    }

    is MainUiEvent.RequestGitPushApproval -> {
      val state = _uiState.value
      val boundRepo = state.gitSyncState.boundRepoFullName
      if (boundRepo.isNullOrBlank()) {
        _uiState.update {
          it.copy(vaultStatusMessage = "Pull/bind a GitHub repository before pushing changes.")
        }
        return true
      }
      val changed = (state.gitSyncState.modifiedFiles + state.gitSyncState.addedFiles).distinct()
      val gitPushCall =
        AgentToolCall.GitSync(
          id = "git-push-${System.currentTimeMillis()}",
          action = GitSyncAction.PUSH,
          repoFullName = boundRepo,
          branch = state.gitSyncState.branch,
          commitMessage = event.commitMessage.ifBlank { "Update ${state.activeProject.name} via ShellPilot" },
          changedFiles = changed,
          diffSummary = "${changed.size} file(s) staged for commit & push to $boundRepo@${state.gitSyncState.branch}",
        )
      orchestrator.requestHitlToolExecution(state.activeProject, gitPushCall)
    }

    is MainUiEvent.SetBranchPrSheetOpen -> {
      _uiState.update { it.copy(isBranchPrSheetOpen = event.open) }
      if (event.open && _uiState.value.gitSyncState.boundRepoFullName != null) {
        viewModelScopeLaunch { refreshBranchesAndPullsInternal() }
      }
    }

    is MainUiEvent.RefreshBranchesAndPulls -> viewModelScopeLaunch { refreshBranchesAndPullsInternal() }

    is MainUiEvent.CreateGitBranch -> {
      viewModelScopeLaunch {
        val repo = _uiState.value.gitSyncState.boundRepoFullName
        if (repo.isNullOrBlank()) {
          _uiState.update { it.copy(vaultStatusMessage = "No GitHub repository bound.") }
          return@viewModelScopeLaunch
        }
        _uiState.update { it.copy(gitSyncState = it.gitSyncState.copy(isLoadingBranches = true)) }
        gitSyncPort.createBranch(repo, event.newBranchName, event.sourceBranch)
          .onSuccess { branch ->
            _uiState.update { it.copy(vaultStatusMessage = "Branch '${branch.name}' created.") }
            refreshBranchesAndPullsInternal()
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                gitSyncState = it.gitSyncState.copy(isLoadingBranches = false),
                vaultStatusMessage = "Create branch failed: ${err.message}",
              )
            }
          }
      }
    }

    is MainUiEvent.SwitchGitBranch -> {
      val projectId = _uiState.value.activeProject.id
      val repo = _uiState.value.gitSyncState.boundRepoFullName
      if (repo.isNullOrBlank()) {
        _uiState.update { it.copy(vaultStatusMessage = "No GitHub repository bound.") }
        return true
      }
      _uiState.update { it.copy(gitSyncState = it.gitSyncState.copy(isSyncing = true)) }
      viewModelScopeLaunch {
        gitSyncPort.pullRepositoryIntoWorkspace(projectId, repo, event.targetBranch)
          .onSuccess { fileCount ->
            _uiState.update { current ->
              current.copy(
                activeProject = current.activeProject.copy(branch = event.targetBranch),
                gitSyncState = current.gitSyncState.copy(
                  isSyncing = false,
                  branch = event.targetBranch,
                ),
                vaultStatusMessage = "Switched to branch '${event.targetBranch}' ($fileCount files loaded).",
              )
            }
            refreshGitStatusInternal(projectId)
            refreshBranchesAndPullsInternal()
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                gitSyncState = it.gitSyncState.copy(isSyncing = false),
                vaultStatusMessage = "Switch branch failed: ${err.message}",
              )
            }
          }
      }
    }

    is MainUiEvent.CreateGitPullRequest -> {
      viewModelScopeLaunch {
        val repo = _uiState.value.gitSyncState.boundRepoFullName
        if (repo.isNullOrBlank()) {
          _uiState.update { it.copy(vaultStatusMessage = "No GitHub repository bound.") }
          return@viewModelScopeLaunch
        }
        _uiState.update { it.copy(gitSyncState = it.gitSyncState.copy(isLoadingPulls = true)) }
        gitSyncPort.createPullRequest(
          repoFullName = repo,
          title = event.title,
          body = event.body,
          headBranch = event.headBranch,
          baseBranch = event.baseBranch,
          isDraft = event.isDraft,
        )
          .onSuccess { pr ->
            _uiState.update {
              it.copy(
                vaultStatusMessage = "Opened Pull Request #${pr.number}: ${pr.title}",
                lastAiPrDraft = null,
              )
            }
            refreshBranchesAndPullsInternal()
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                gitSyncState = it.gitSyncState.copy(isLoadingPulls = false),
                vaultStatusMessage = "Create PR failed: ${err.message}",
              )
            }
          }
      }
    }

    is MainUiEvent.DraftPrWithAi -> {
      viewModelScopeLaunch { draftPrWithAiInternal(event.headBranch, event.baseBranch) }
    }

    else -> return false
  }
  return true
}

internal fun MainViewModel.switchToProject(project: ProjectContext) {
  orchestrator.resetSessionAutoAllow()
  livePreviewManager.stopPreviewAsync("Switched project to ${project.name}")
  loadedMessagesChatId = null
  activeChatIdFlow.value = null
  _uiState.update {
    it.copy(
      activeProject = project,
      chats = emptyList(),
      activeChatId = null,
      messages = emptyList(),
      isProjectSwitcherOpen = false,
      isPreviewViewerOpen = false,
      expandedDirectories = emptySet(),
      currentDirectory = "",
      explicitFolders = emptySet(),
      selectedFilePreview = null,
      selectedToolForApproval = null,
      fileActionError = null,
    )
  }
  activeSelectionJob?.cancel()
  activeSelectionJob = viewModelScopeLaunch {
    if (_uiState.value.isPtyActive) {
      sandboxTransport.stopPtySession()
    }
    startupReady.await()
    if (_uiState.value.activeProject.id != project.id) return@viewModelScopeLaunch
    userPreferencesRepository.setActiveProjectId(project.id)
    fileRepository.ensureProjectInitialized(project.id)
    val chats = workspaceRepository.loadWorkspaceChats(project.id, project.name)
    val savedChatId = userPreferencesRepository.preferencesFlow.first().activeChatId
    val activeChat = chats.firstOrNull { it.id == savedChatId } ?: chats.first()
    val msgs =
      workspaceRepository.loadMessagesForChat(
        workspaceId = project.id,
        chatId = activeChat.id,
        workspaceName = project.name,
      )
    if (_uiState.value.activeProject.id != project.id) return@viewModelScopeLaunch
    persistMessagesMutex.withLock {
      persistedMessagesChatId = activeChat.id
      persistedMessagesSnapshot = msgs
    }
    activeProjectIdFlow.value = project.id
    activeChatIdFlow.value = activeChat.id
    userPreferencesRepository.setActiveChatId(activeChat.id)
    orchestrator.replaceMessages(msgs)
    loadedMessagesChatId = activeChat.id
    _uiState.update { state ->
      if (state.activeProject.id == project.id) {
        state.copy(chats = chats, activeChatId = activeChat.id)
      } else {
        state
      }
    }
    refreshGitStatusInternal(project.id)
    refreshRecentChatsInternal(_uiState.value.projects)
  }
}

internal fun MainViewModel.switchToChat(chatId: String) {
  val project = _uiState.value.activeProject
  if (_uiState.value.activeChatId == chatId) return
  if (_uiState.value.isAgentRunning) orchestrator.abort()
  orchestrator.resetSessionAutoAllow()
  loadedMessagesChatId = null
  activeChatIdFlow.value = null
  orchestrator.replaceMessages(emptyList())
  _uiState.update {
    it.copy(
      activeChatId = chatId,
      messages = emptyList(),
      selectedToolForApproval = null,
      isPreviewViewerOpen = false,
    )
  }

  activeSelectionJob?.cancel()
  activeSelectionJob = viewModelScopeLaunch {
    startupReady.await()
    val chats = workspaceRepository.loadWorkspaceChats(project.id, project.name)
    val selectedChat = chats.firstOrNull { it.id == chatId }
    if (selectedChat == null) {
      _uiState.update { it.copy(fileActionError = "The selected chat is no longer available.") }
      return@viewModelScopeLaunch
    }
    val messages =
      workspaceRepository.loadMessagesForChat(
        workspaceId = project.id,
        chatId = selectedChat.id,
        workspaceName = project.name,
      )
    if (
      _uiState.value.activeProject.id != project.id ||
        _uiState.value.activeChatId != selectedChat.id
    ) {
      return@viewModelScopeLaunch
    }
    persistMessagesMutex.withLock {
      persistedMessagesChatId = selectedChat.id
      persistedMessagesSnapshot = messages
    }
    userPreferencesRepository.setActiveChatId(selectedChat.id)
    activeChatIdFlow.value = selectedChat.id
    orchestrator.replaceMessages(messages)
    loadedMessagesChatId = selectedChat.id
    _uiState.update { state ->
      if (state.activeProject.id == project.id) {
        state.copy(chats = chats, activeChatId = selectedChat.id)
      } else {
        state
      }
    }
  }
}

internal suspend fun MainViewModel.openFileIntoEditorInternal(projectId: String, relativePath: String) {
  val cleanPath = normalizeRelativeDir(relativePath)
  if (cleanPath.isEmpty()) return
  fileRepository
    .readFile(projectId, cleanPath)
    .onSuccess { content ->
      val now = System.currentTimeMillis()
      _uiState.update { state ->
        val updatedRecent =
          (listOf(RecentEditorFile(projectId = projectId, path = cleanPath, openedAtMs = now)) +
            state.recentIdeFiles.filterNot { it.path == cleanPath }).take(5)
        state.copy(
          selectedFilePreview =
            WorkspaceFilePreview(
              path = cleanPath,
              content = content,
              byteCount = content.length,
            ),
          recentIdeFiles = updatedRecent,
          fileActionError = null,
        )
      }
      workspaceRepository.recordRecentEditorFile(projectId, cleanPath, now)
    }
    .onFailure { error ->
      _uiState.update { it.copy(fileActionError = error.message) }
    }
}

internal suspend fun MainViewModel.openMostRecentIdeFileIfNeeded() {
  val state = _uiState.value
  val projectId = state.activeProject.id
  val currentOpen = state.selectedFilePreview
  val recentList =
    state.recentIdeFiles.ifEmpty { workspaceRepository.getRecentEditorFilesOnce(projectId) }
  if (currentOpen != null) {
    workspaceRepository.recordRecentEditorFile(projectId, currentOpen.path)
    return
  }
  for (candidate in recentList) {
    val readRes = fileRepository.readFile(projectId, candidate.path)
    if (readRes.isSuccess) {
      val content = readRes.getOrThrow()
      _uiState.update { cur ->
        cur.copy(
          selectedFilePreview =
            WorkspaceFilePreview(
              path = candidate.path,
              content = content,
              byteCount = content.length,
            ),
          recentIdeFiles = recentList.take(5),
          fileActionError = null,
        )
      }
      return
    } else {
      workspaceRepository.removeRecentEditorFile(projectId, candidate.path)
    }
  }
}

internal fun MainViewModel.saveFileInternal(relativePath: String, content: String) {
  val projectId = _uiState.value.activeProject.id
  val normalizedPath = normalizeRelativeDir(relativePath)
  viewModelScopeLaunch {
    fileRepository
      .writeFile(projectId, normalizedPath, content)
      .onSuccess {
        val parentDir =
          if ('/' in normalizedPath) normalizedPath.substringBeforeLast('/') else ""
        val ancestorDirs = collectAncestorDirs(parentDir)
        val now = System.currentTimeMillis()
        _uiState.update { state ->
          val updatedRecent =
            (listOf(RecentEditorFile(projectId = projectId, path = normalizedPath, openedAtMs = now)) +
              state.recentIdeFiles.filterNot { it.path == normalizedPath }).take(5)
          state.copy(
            fileActionError = null,
            explicitFolders = state.explicitFolders + ancestorDirs,
            recentIdeFiles = updatedRecent,
            selectedFilePreview =
              WorkspaceFilePreview(
                path = normalizedPath,
                content = content,
                byteCount = content.length,
              ),
          )
        }
        workspaceRepository.recordRecentEditorFile(projectId, normalizedPath, now)
        refreshGitStatusInternal(projectId)
        livePreviewManager.onWorkspaceFilesChangedAsync(
          _uiState.value.activeProject,
          listOf(normalizedPath),
        )
      }
      .onFailure { error ->
        _uiState.update { it.copy(fileActionError = error.message) }
      }
  }
}

internal fun MainViewModel.normalizeRelativeDir(raw: String): String =
  raw.trim().replace('\\', '/').trim('/').let { cleaned ->
    if (cleaned == ".") "" else cleaned
  }

internal fun MainViewModel.collectAncestorDirs(path: String): Set<String> {
  val clean = normalizeRelativeDir(path)
  if (clean.isEmpty()) return emptySet()
  val parts = clean.split('/').filter { it.isNotBlank() }
  val out = linkedSetOf<String>()
  for (i in 1..parts.size) {
    out.add(parts.take(i).joinToString("/"))
  }
  return out
}

internal suspend fun MainViewModel.refreshGitHubReposInternal() {
  _uiState.update { it.copy(isLoadingRepos = true) }
  gitSyncPort
    .listRepositories()
    .onSuccess { repos ->
      _uiState.update { it.copy(gitHubRepos = repos, isLoadingRepos = false) }
    }
    .onFailure { err ->
      _uiState.update {
        it.copy(
          isLoadingRepos = false,
          vaultStatusMessage = err.message ?: "Unable to fetch GitHub repositories.",
        )
      }
    }
}

internal suspend fun MainViewModel.refreshGitStatusInternal(projectId: String) {
  gitSyncPort.inspectWorkspaceStatus(projectId).onSuccess { status ->
    _uiState.update { current ->
      current.copy(
        gitSyncState = status.copy(
          branches = current.gitSyncState.branches,
          pullRequests = current.gitSyncState.pullRequests,
          isLoadingBranches = current.gitSyncState.isLoadingBranches,
          isLoadingPulls = current.gitSyncState.isLoadingPulls,
        )
      )
    }
  }
}

internal suspend fun MainViewModel.refreshBranchesAndPullsInternal() {
  val repo = _uiState.value.gitSyncState.boundRepoFullName ?: return
  _uiState.update {
    it.copy(
      gitSyncState = it.gitSyncState.copy(
        isLoadingBranches = true,
        isLoadingPulls = true,
      )
    )
  }
  val branchesResult = gitSyncPort.listBranches(repo)
  val pullsResult = gitSyncPort.listPullRequests(repo)

  _uiState.update { current ->
    current.copy(
      gitSyncState = current.gitSyncState.copy(
        branches = branchesResult.getOrDefault(current.gitSyncState.branches),
        pullRequests = pullsResult.getOrDefault(current.gitSyncState.pullRequests),
        isLoadingBranches = false,
        isLoadingPulls = false,
      ),
      vaultStatusMessage =
        if (branchesResult.isFailure) "Fetch branches: ${branchesResult.exceptionOrNull()?.message}"
        else if (pullsResult.isFailure) "Fetch PRs: ${pullsResult.exceptionOrNull()?.message}"
        else current.vaultStatusMessage,
    )
  }
}

internal suspend fun MainViewModel.draftPrWithAiInternal(headBranch: String, baseBranch: String) {
  _uiState.update { it.copy(isDraftingPrWithAi = true) }
  try {
    val state = _uiState.value
    val repoName = state.gitSyncState.boundRepoFullName ?: state.activeProject.name
    val modified = (state.gitSyncState.modifiedFiles + state.gitSyncState.addedFiles).distinct()

    val defaultTitle =
      if (modified.isNotEmpty()) "feat: update ${modified.first().substringAfterLast('/')}"
      else "feat: sync $headBranch into $baseBranch"

    val fileSamples = StringBuilder()
    for (file in modified.take(4)) {
      val content = fileRepository.readFile(state.activeProject.id, file).getOrNull()
      if (!content.isNullOrBlank()) {
        fileSamples.appendLine("### File: $file")
        fileSamples.appendLine("```")
        fileSamples.appendLine(content.take(400))
        fileSamples.appendLine("```")
      }
    }

    val prompt =
      """
      Generate a GitHub PR Title and Description for merging '$headBranch' into '$baseBranch' in '$repoName'.
      Modified files: ${modified.joinToString(", ")}
      $fileSamples
      Format your response exactly as:
      TITLE: <one-line title>
      DESCRIPTION:
      ## Summary
      - <bullet points>
      ## Testing & Verification
      - <bullet points>
      """.trimIndent()

    val result =
      llmClient.planNextTurn(
        project = state.activeProject,
        conversation =
          listOf(
            AgentMessage(
              id = "pr-ai-prompt-${System.currentTimeMillis()}",
              isAgent = false,
              timestamp = "NOW",
              body = prompt,
            )
          ),
        workspaceFiles = modified,
      )

    val text = result.getOrNull()?.assistantMessage.orEmpty()
    val title =
      if (text.contains("TITLE:")) {
        text.substringAfter("TITLE:").substringBefore("DESCRIPTION:").trim().lines().firstOrNull()?.ifBlank { defaultTitle } ?: defaultTitle
      } else {
        defaultTitle
      }
    val body =
      if (text.contains("DESCRIPTION:")) {
        text.substringAfter("DESCRIPTION:").trim()
      } else if (text.isNotBlank()) {
        text
      } else {
        """
        ## Summary
        - Merged changes from `$headBranch` into `$baseBranch`.
        - Changed files: ${modified.joinToString(", ")}

        ## Testing & Verification
        - Verified locally inside ShellPilot isolated sandbox environment.
        """.trimIndent()
      }

    _uiState.update {
      it.copy(
        isDraftingPrWithAi = false,
        lastAiPrDraft = title to body,
        vaultStatusMessage = "AI draft ready for PR review.",
      )
    }
  } catch (t: Throwable) {
    _uiState.update {
      it.copy(
        isDraftingPrWithAi = false,
        vaultStatusMessage = "AI draft failed: ${t.message}",
      )
    }
  }
}

internal suspend fun MainViewModel.refreshRecentChatsInternal(projects: List<ProjectContext>) {
  if (projects.isEmpty()) return
  try {
    val summaries = workspaceRepository.loadRecentChatSummaries(projects)
    _uiState.update { it.copy(recentChats = summaries) }
  } catch (error: CancellationException) {
    throw error
  } catch (error: Exception) {
    Log.e("MainViewModel", "Failed to load recent chat summaries.", error)
  }
}

internal suspend fun MainViewModel.refreshChatsInternal(projectId: String) {
  val state = _uiState.value
  if (state.activeProject.id != projectId) return
  val chats = workspaceRepository.loadWorkspaceChats(projectId, state.activeProject.name)
  _uiState.update { current ->
    if (current.activeProject.id == projectId) current.copy(chats = chats) else current
  }
}

internal suspend fun MainViewModel.persistMessagesSnapshot(chatId: String, messages: List<AgentMessage>) {
  if (messages.lastOrNull()?.timestamp == "STREAMING") return

  try {
    val changed =
      persistMessagesMutex.withLock {
        val projectId = _uiState.value.activeProject.id
        if (loadedMessagesChatId != chatId || activeChatIdFlow.value != chatId) {
          return@withLock false
        }
        if (persistedMessagesChatId != chatId) {
          Log.w("MainViewModel", "No message baseline for active workspace; persisting a full snapshot.")
          persistedMessagesChatId = chatId
          persistedMessagesSnapshot = emptyList()
        }
        val saved =
          workspaceRepository.saveChatMessageChanges(
            workspaceId = projectId,
            chatId = chatId,
            previousMessages = persistedMessagesSnapshot,
            messages = messages,
          )
        if (saved) persistedMessagesSnapshot = messages
        saved
      }
    if (changed) {
      refreshChatsInternal(_uiState.value.activeProject.id)
      refreshRecentChatsInternal(_uiState.value.projects)
    }
  } catch (error: CancellationException) {
    throw error
  } catch (error: Exception) {
    Log.e("MainViewModel", "Could not persist chat messages for chat $chatId.", error)
  }
}
