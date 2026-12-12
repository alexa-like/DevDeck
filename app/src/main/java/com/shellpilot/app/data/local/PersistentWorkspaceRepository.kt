package com.shellpilot.app.data.local

import com.shellpilot.app.data.local.db.GitBaselineEntity
import com.shellpilot.app.data.local.db.MessageSerialization
import com.shellpilot.app.data.local.db.MessageSerialization.toDomain
import com.shellpilot.app.data.local.db.ProjectEntity
import com.shellpilot.app.data.local.db.RecentEditorFileEntity
import com.shellpilot.app.data.local.db.WorkspaceChatEntity
import com.shellpilot.app.data.local.db.WorkspaceDao
import com.shellpilot.app.data.local.db.WorkspaceNoteEntity
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.NoteStylePreset
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.RecentEditorFile
import com.shellpilot.app.domain.model.WorkspaceNote
import com.shellpilot.app.domain.model.WorkspaceChatSummary
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import com.shellpilot.app.domain.repository.WorkspaceShellRepository
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Room-backed persistent workspace registry and per-project conversation store.
 */
class PersistentWorkspaceRepository(
  private val workspaceDao: WorkspaceDao,
  private val fileRepository: WorkspaceFileRepository,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : WorkspaceShellRepository {

  fun observeProjects(): Flow<List<ProjectContext>> =
    workspaceDao.observeProjects().map { list -> list.map { it.toDomain() } }

  suspend fun ensureSeeded(): List<ProjectContext> =
    withContext(ioDispatcher) {
      val existing = workspaceDao.getProjectsOnce()
      if (existing.isNotEmpty()) {
        val normalized =
          existing.map { entity ->
            if (entity.remotePath.startsWith("/root/projects/")) {
              entity
            } else {
              entity.copy(remotePath = "/root/projects/${entity.id}").also { updated ->
                workspaceDao.upsertProject(updated)
              }
            }
          }
        normalized.forEach { project ->
          ensureDefaultChat(project.id)
        }
        return@withContext normalized.map { it.toDomain() }
      }
      val now = System.currentTimeMillis()
      val defaults =
        listOf(
          ProjectEntity(
            id = "proj-api",
            name = "edge-gateway-ts",
            branch = "main",
            sandboxImage = "node:22-alpine",
            remotePath = "/root/projects/proj-api",
            boundRepoFullName = null,
            createdAtMs = now,
            updatedAtMs = now,
          )
        )
      defaults.forEach { entity ->
        workspaceDao.upsertProject(entity)
        fileRepository.ensureProjectInitialized(entity.id)
        ensureDefaultChat(entity.id)
      }
      defaults.map { it.toDomain() }
    }

  suspend fun createProject(
    name: String,
    branch: String = "main",
    sandboxImage: String = "node:22-alpine",
  ): Result<ProjectContext> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Workspace name cannot be empty." }
        val cleanBranch = branch.trim().ifEmpty { "main" }
        val cleanImage = sandboxImage.trim().ifEmpty { "ubuntu:24.04" }
        val slug =
          cleanName
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-')
            .take(28)
            .ifEmpty { "workspace" }
        val id = "ws-${slug}-${UUID.randomUUID().toString().take(6)}"
        val now = System.currentTimeMillis()
        val entity =
          ProjectEntity(
            id = id,
            name = cleanName,
            branch = cleanBranch,
            sandboxImage = cleanImage,
            remotePath = "/root/projects/$id",
            boundRepoFullName = null,
            createdAtMs = now,
            updatedAtMs = now,
          )
        workspaceDao.upsertProject(entity)
        fileRepository.ensureProjectInitialized(id)
        ensureDefaultChat(id)
        entity.toDomain()
      }
    }

  suspend fun renameProject(projectId: String, newName: String): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val clean = newName.trim()
        require(clean.isNotEmpty()) { "Workspace name cannot be blank." }
        workspaceDao.renameProject(projectId, clean, System.currentTimeMillis())
      }
    }

  suspend fun deleteProject(projectId: String): Result<Unit> =
    withContext(ioDispatcher) {
      runCatching {
        val projects = workspaceDao.getProjectsOnce()
        require(projects.size > 1) { "Cannot delete the last remaining workspace." }
        workspaceDao.deleteMessagesForProject(projectId)
        workspaceDao.deleteChatsForWorkspace(projectId)
        workspaceDao.deleteBaselinesForProject(projectId)
        workspaceDao.deleteRecentEditorFilesForProject(projectId)
        workspaceDao.deleteProjectById(projectId)
        (fileRepository as? LocalWorkspaceFileRepository)?.deleteWorkspace(projectId)
        Unit
      }
    }

  fun observeRecentEditorFiles(projectId: String): Flow<List<RecentEditorFile>> =
    workspaceDao.observeRecentEditorFiles(projectId).map { list ->
      list.take(5).map { entity ->
        RecentEditorFile(
          projectId = entity.projectId,
          path = entity.path,
          openedAtMs = entity.openedAtMs,
        )
      }
    }

  suspend fun getRecentEditorFilesOnce(projectId: String): List<RecentEditorFile> =
    withContext(ioDispatcher) {
      workspaceDao.getRecentEditorFilesOnce(projectId).take(5).map { entity ->
        RecentEditorFile(
          projectId = entity.projectId,
          path = entity.path,
          openedAtMs = entity.openedAtMs,
        )
      }
    }

  suspend fun recordRecentEditorFile(
    projectId: String,
    path: String,
    openedAtMs: Long = System.currentTimeMillis(),
  ) =
    withContext(ioDispatcher) {
      val cleanPath = path.trim().replace('\\', '/').trim('/')
      if (cleanPath.isEmpty()) return@withContext
      workspaceDao.recordRecentEditorFile(
        RecentEditorFileEntity(
          projectId = projectId,
          path = cleanPath,
          openedAtMs = openedAtMs,
        )
      )
    }

  suspend fun renameRecentEditorFile(projectId: String, oldPath: String, newPath: String) =
    withContext(ioDispatcher) {
      val existing = workspaceDao.getRecentEditorFilesOnce(projectId).firstOrNull { it.path == oldPath }
      if (existing != null) {
        workspaceDao.deleteRecentEditorFile(projectId, oldPath)
        workspaceDao.recordRecentEditorFile(
          existing.copy(path = newPath)
        )
      }
    }

  suspend fun removeRecentEditorFile(projectId: String, path: String) =
    withContext(ioDispatcher) {
      workspaceDao.deleteRecentEditorFile(projectId, path)
    }

  fun observeNotes(): Flow<List<WorkspaceNote>> =
    workspaceDao.observeNotes().map { entities ->
      entities.map { entity -> entity.toNoteDomain() }
    }

  suspend fun upsertNote(note: WorkspaceNote) =
    withContext(ioDispatcher) {
      workspaceDao.upsertNote(
        WorkspaceNoteEntity(
          id = note.id,
          projectId = note.projectId,
          title = note.title,
          topic = note.topic.ifBlank { "General" },
          content = note.content,
          isReadOnly = note.isReadOnly,
          isPinned = note.isPinned,
          stylePresetName = note.stylePreset.name,
          createdAtMs = note.createdAtMs,
          updatedAtMs = note.updatedAtMs,
        )
      )
    }

  suspend fun deleteNote(noteId: String) =
    withContext(ioDispatcher) {
      workspaceDao.deleteNoteById(noteId)
    }

  private fun WorkspaceNoteEntity.toNoteDomain(): WorkspaceNote =
    WorkspaceNote(
      id = id,
      projectId = projectId,
      title = title,
      topic = topic,
      content = content,
      isReadOnly = isReadOnly,
      isPinned = isPinned,
      stylePreset = NoteStylePreset.entries.firstOrNull { it.name == stylePresetName }
        ?: NoteStylePreset.STANDARD,
      createdAtMs = createdAtMs,
      updatedAtMs = updatedAtMs,
    )

  suspend fun loadMessages(projectId: String, projectName: String): List<AgentMessage> =
    withContext(ioDispatcher) {
      loadMessagesForChat(projectId, defaultChatId(projectId), projectName)
    }

  suspend fun saveMessages(projectId: String, messages: List<AgentMessage>) =
    withContext(ioDispatcher) {
      saveChatMessages(projectId, defaultChatId(projectId), messages)
    }

  suspend fun saveMessageChanges(
    projectId: String,
    previousMessages: List<AgentMessage>,
    messages: List<AgentMessage>,
  ): Boolean =
    withContext(ioDispatcher) {
      saveChatMessageChanges(
        workspaceId = projectId,
        chatId = defaultChatId(projectId),
        previousMessages = previousMessages,
        messages = messages,
      )
    }

  suspend fun clearMessages(projectId: String, projectName: String): List<AgentMessage> =
    withContext(ioDispatcher) {
      clearChatMessages(projectId, defaultChatId(projectId), projectName)
    }

  suspend fun loadWorkspaceChats(
    workspaceId: String,
    workspaceName: String,
  ): List<WorkspaceChatSummary> =
    withContext(ioDispatcher) {
      ensureDefaultChat(workspaceId)
      workspaceDao.getChatsForWorkspaceOnce(workspaceId).map { chat ->
        chat.toSummary(workspaceName)
      }
    }

  suspend fun createChat(
    workspaceId: String,
    workspaceName: String,
  ): Result<WorkspaceChatSummary> =
    withContext(ioDispatcher) {
      runCatching {
        ensureDefaultChat(workspaceId)
        val existing = workspaceDao.getChatsForWorkspaceOnce(workspaceId)
        val now = System.currentTimeMillis()
        val chat =
          WorkspaceChatEntity(
            id = "chat-${UUID.randomUUID()}",
            workspaceId = workspaceId,
            title = "Chat ${existing.size + 1}",
            createdAtMs = now,
            updatedAtMs = now,
          )
        workspaceDao.upsertChat(chat)
        saveChatMessages(
          workspaceId = workspaceId,
          chatId = chat.id,
          messages = listOf(defaultWelcomeMessage(workspaceName).copy(id = "welcome-${chat.id}")),
        )
        chat.toSummary(workspaceName)
      }
    }

  suspend fun loadMessagesForChat(
    workspaceId: String,
    chatId: String,
    workspaceName: String,
  ): List<AgentMessage> =
    withContext(ioDispatcher) {
      val chat = workspaceDao.getChatById(chatId)
      require(chat != null && chat.workspaceId == workspaceId) {
        "Chat does not belong to the active workspace."
      }
      val saved =
        runCatching { workspaceDao.getMessagesForChatOnce(chatId).map { it.toDomain() } }
          .getOrDefault(emptyList())
      if (saved.isNotEmpty()) {
        return@withContext saved
      }
      val welcome = defaultWelcomeMessage(workspaceName).copy(id = "welcome-$chatId")
      saveChatMessages(workspaceId, chatId, listOf(welcome))
      listOf(welcome)
    }

  suspend fun saveChatMessages(
    workspaceId: String,
    chatId: String,
    messages: List<AgentMessage>,
  ) =
    withContext(ioDispatcher) {
      requireChatBelongsToWorkspace(workspaceId, chatId)
      val entities =
        messages.mapIndexed { index, message ->
          MessageSerialization.toEntity(workspaceId, chatId, index, message)
        }
      workspaceDao.replaceMessagesForChat(chatId, entities)
      workspaceDao.updateChatTimestamp(chatId, System.currentTimeMillis())
    }

  suspend fun saveChatMessageChanges(
    workspaceId: String,
    chatId: String,
    previousMessages: List<AgentMessage>,
    messages: List<AgentMessage>,
  ): Boolean =
    withContext(ioDispatcher) {
      requireChatBelongsToWorkspace(workspaceId, chatId)
      val previousById =
        previousMessages
          .mapIndexed { index, message -> message.id to (index to message) }
          .toMap()
      val currentIds = messages.mapTo(mutableSetOf()) { it.id }
      val changedEntities =
        messages.mapIndexedNotNull { index, message ->
          val previous = previousById[message.id]
          if (previous == null || previous.first != index || previous.second != message) {
            MessageSerialization.toEntity(workspaceId, chatId, index, message)
          } else {
            null
          }
        }
      val deletedIds =
        previousMessages.mapNotNull { message ->
          message.id
            .takeIf { it !in currentIds }
            ?.let { "${chatId}__$it" }
        }

      if (changedEntities.isEmpty() && deletedIds.isEmpty()) {
        return@withContext false
      }

      workspaceDao.applyMessageChanges(chatId, changedEntities, deletedIds)
      workspaceDao.updateChatTimestamp(chatId, System.currentTimeMillis())
      true
    }

  suspend fun clearChatMessages(
    workspaceId: String,
    chatId: String,
    workspaceName: String,
  ): List<AgentMessage> =
    withContext(ioDispatcher) {
      requireChatBelongsToWorkspace(workspaceId, chatId)
      val fresh =
        listOf(
          AgentMessage(
            id = "ready-${System.currentTimeMillis()}",
            isAgent = true,
            timestamp = "READY",
            body = "Conversation cleared for '$workspaceName'. Workspace files and settings remain intact.",
          )
        )
      saveChatMessages(workspaceId, chatId, fresh)
      fresh
    }

  suspend fun loadRecentChatSummaries(projects: List<ProjectContext>): List<com.shellpilot.app.domain.model.RecentChatSummary> =
    withContext(ioDispatcher) {
      val dbProjectsById =
        runCatching { workspaceDao.getProjectsOnce() }.getOrDefault(emptyList()).associateBy { it.id }
      projects
        .map { project ->
          val msgs =
            runCatching { workspaceDao.getMessagesForProjectOnce(project.id) }
              .getOrDefault(emptyList())
          val firstUserPrompt = msgs.firstOrNull { !it.isAgent }?.body?.trim()
          val lastMessage = msgs.lastOrNull()
          val updatedAtMs = dbProjectsById[project.id]?.updatedAtMs ?: 0L
          com.shellpilot.app.domain.model.RecentChatSummary(
            projectId = project.id,
            title =
              if (!firstUserPrompt.isNullOrBlank()) {
                "${project.name} · ${firstUserPrompt.take(40)}"
              } else {
                project.name
              },
            preview =
              lastMessage?.body?.replace('\n', ' ')?.trim()?.take(84)
                ?: "Workspace ready (${project.branch})",
            timestampLabel = lastMessage?.timestampLabel ?: "READY",
            messageCount = msgs.size,
            updatedAtMs = updatedAtMs,
          )
        }
        .sortedByDescending { it.updatedAtMs }
    }

  private suspend fun ensureDefaultChat(workspaceId: String) {
    val existing = workspaceDao.getChatsForWorkspaceOnce(workspaceId)
    if (existing.isEmpty()) {
      val project = workspaceDao.getProjectById(workspaceId)
      val createdAt = project?.createdAtMs ?: System.currentTimeMillis()
      workspaceDao.upsertChat(
        WorkspaceChatEntity(
          id = defaultChatId(workspaceId),
          workspaceId = workspaceId,
          title = "Chat 1",
          createdAtMs = createdAt,
          updatedAtMs = project?.updatedAtMs ?: createdAt,
        )
      )
    }
  }

  private suspend fun requireChatBelongsToWorkspace(workspaceId: String, chatId: String) {
    require(workspaceDao.getChatById(chatId)?.workspaceId == workspaceId) {
      "Chat does not belong to the active workspace."
    }
  }

  private suspend fun WorkspaceChatEntity.toSummary(workspaceName: String): WorkspaceChatSummary {
    val messages =
      runCatching { workspaceDao.getMessagesForChatOnce(id).map { it.toDomain() } }
        .getOrDefault(emptyList())
    val firstUserPrompt = messages.firstOrNull { !it.isAgent }?.body?.trim()
    val latestMessage = messages.lastOrNull()
    return WorkspaceChatSummary(
      id = id,
      workspaceId = workspaceId,
      title = firstUserPrompt?.takeIf { it.isNotBlank() }?.take(28) ?: title,
      preview =
        latestMessage?.body?.replace('\n', ' ')?.trim()?.take(84)
          ?: "New conversation in $workspaceName",
      messageCount = messages.size,
      updatedAtMs = updatedAtMs,
    )
  }

  private fun defaultChatId(workspaceId: String): String = "chat-default-$workspaceId"

  override fun getAvailableProjects(): List<ProjectContext> =
    listOf(
      ProjectContext(
        id = "proj-api",
        name = "edge-gateway-ts",
        branch = "main",
        sandboxImage = "node:22-alpine",
        remotePath = "/root/projects/proj-api",
      )
    )

  override fun getInitialMessages(): List<AgentMessage> =
    listOf(defaultWelcomeMessage("edge-gateway-ts"))

  private fun defaultWelcomeMessage(projectName: String): AgentMessage =
    AgentMessage(
      id = "welcome-ready",
      isAgent = true,
      timestamp = "READY",
      body =
        "Workspace '$projectName' loaded. Configure a BYOK LLM key or pull a GitHub repository in the Keys tab, or write and inspect files directly.",
    )
}
