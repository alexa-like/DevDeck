package com.shellpilot.app.data.local.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "projects")
data class ProjectEntity(
  @PrimaryKey val id: String,
  val name: String,
  val branch: String,
  val sandboxImage: String,
  val remotePath: String,
  val boundRepoFullName: String? = null,
  val createdAtMs: Long,
  val updatedAtMs: Long,
)

@Entity(
  tableName = "chat_messages",
  indices = [Index(value = ["projectId", "sequenceOrder"])],
)
data class ChatMessageEntity(
  @PrimaryKey val id: String,
  val projectId: String,
  val sequenceOrder: Long,
  val isAgent: Boolean,
  val timestampLabel: String,
  val body: String,
  val toolCallsJson: String,
  val toolResultsJson: String,
)

@Entity(
  tableName = "git_baselines",
  primaryKeys = ["projectId", "relativePath"],
)
data class GitBaselineEntity(
  val projectId: String,
  val relativePath: String,
  val contentText: String,
)

@Entity(
  tableName = "recent_editor_files",
  primaryKeys = ["projectId", "path"],
  indices = [Index(value = ["projectId", "openedAtMs"])],
)
data class RecentEditorFileEntity(
  val projectId: String,
  val path: String,
  val openedAtMs: Long,
)

@Entity(
  tableName = "workspace_notes",
  indices = [Index(value = ["isPinned", "updatedAtMs"])],
)
data class WorkspaceNoteEntity(
  @PrimaryKey val id: String,
  val projectId: String,
  val title: String,
  val topic: String,
  val content: String,
  val isReadOnly: Boolean,
  val isPinned: Boolean,
  val stylePresetName: String,
  val createdAtMs: Long,
  val updatedAtMs: Long,
)

@Dao
interface WorkspaceDao {
  @Query("SELECT * FROM projects ORDER BY createdAtMs ASC")
  fun observeProjects(): Flow<List<ProjectEntity>>

  @Query("SELECT * FROM projects ORDER BY createdAtMs ASC")
  suspend fun getProjectsOnce(): List<ProjectEntity>

  @Query("SELECT * FROM projects WHERE id = :projectId LIMIT 1")
  suspend fun getProjectById(projectId: String): ProjectEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertProject(project: ProjectEntity)

  @Query("UPDATE projects SET name = :name, updatedAtMs = :updatedAtMs WHERE id = :projectId")
  suspend fun renameProject(projectId: String, name: String, updatedAtMs: Long)

  @Query(
    "UPDATE projects SET boundRepoFullName = :repoFullName, branch = :branch, updatedAtMs = :updatedAtMs WHERE id = :projectId"
  )
  suspend fun updateRepoBinding(
    projectId: String,
    repoFullName: String?,
    branch: String,
    updatedAtMs: Long,
  )

  @Query("DELETE FROM projects WHERE id = :projectId")
  suspend fun deleteProjectById(projectId: String)

  @Query("SELECT * FROM chat_messages WHERE projectId = :projectId ORDER BY sequenceOrder ASC")
  fun observeMessagesForProject(projectId: String): Flow<List<ChatMessageEntity>>

  @Query("SELECT * FROM chat_messages WHERE projectId = :projectId ORDER BY sequenceOrder ASC")
  suspend fun getMessagesForProjectOnce(projectId: String): List<ChatMessageEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertMessages(messages: List<ChatMessageEntity>)

  @Query("DELETE FROM chat_messages WHERE projectId = :projectId AND id IN (:messageIds)")
  suspend fun deleteMessagesByIds(projectId: String, messageIds: List<String>)

  @Query("DELETE FROM chat_messages WHERE projectId = :projectId")
  suspend fun deleteMessagesForProject(projectId: String)

  @Transaction
  suspend fun applyMessageChanges(
    projectId: String,
    messages: List<ChatMessageEntity>,
    deletedMessageIds: List<String>,
  ) {
    if (deletedMessageIds.isNotEmpty()) {
      deleteMessagesByIds(projectId, deletedMessageIds)
    }
    if (messages.isNotEmpty()) {
      insertMessages(messages)
    }
  }

  @Transaction
  suspend fun replaceMessagesForProject(projectId: String, messages: List<ChatMessageEntity>) {
    deleteMessagesForProject(projectId)
    if (messages.isNotEmpty()) {
      insertMessages(messages)
    }
  }

  @Query("SELECT * FROM git_baselines WHERE projectId = :projectId")
  suspend fun getBaselinesForProject(projectId: String): List<GitBaselineEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertBaselines(baselines: List<GitBaselineEntity>)

  @Query("DELETE FROM git_baselines WHERE projectId = :projectId")
  suspend fun deleteBaselinesForProject(projectId: String)

  @Transaction
  suspend fun replaceBaselinesForProject(projectId: String, baselines: List<GitBaselineEntity>) {
    deleteBaselinesForProject(projectId)
    if (baselines.isNotEmpty()) {
      insertBaselines(baselines)
    }
  }

  @Query("SELECT * FROM recent_editor_files WHERE projectId = :projectId ORDER BY openedAtMs DESC LIMIT 5")
  fun observeRecentEditorFiles(projectId: String): Flow<List<RecentEditorFileEntity>>

  @Query("SELECT * FROM recent_editor_files WHERE projectId = :projectId ORDER BY openedAtMs DESC LIMIT 5")
  suspend fun getRecentEditorFilesOnce(projectId: String): List<RecentEditorFileEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertRecentEditorFile(entry: RecentEditorFileEntity)

  @Query(
    "DELETE FROM recent_editor_files WHERE projectId = :projectId AND path NOT IN (SELECT path FROM recent_editor_files WHERE projectId = :projectId ORDER BY openedAtMs DESC LIMIT 5)"
  )
  suspend fun trimRecentEditorFilesToFive(projectId: String)

  @Transaction
  suspend fun recordRecentEditorFile(entry: RecentEditorFileEntity) {
    upsertRecentEditorFile(entry)
    trimRecentEditorFilesToFive(entry.projectId)
  }

  @Query("DELETE FROM recent_editor_files WHERE projectId = :projectId AND path = :path")
  suspend fun deleteRecentEditorFile(projectId: String, path: String)

  @Query("DELETE FROM recent_editor_files WHERE projectId = :projectId")
  suspend fun deleteRecentEditorFilesForProject(projectId: String)

  @Query("SELECT * FROM workspace_notes ORDER BY isPinned DESC, updatedAtMs DESC")
  fun observeNotes(): Flow<List<WorkspaceNoteEntity>>

  @Query("SELECT * FROM workspace_notes ORDER BY isPinned DESC, updatedAtMs DESC")
  suspend fun getNotesOnce(): List<WorkspaceNoteEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertNote(note: WorkspaceNoteEntity)

  @Query("DELETE FROM workspace_notes WHERE id = :noteId")
  suspend fun deleteNoteById(noteId: String)
}

@Database(
  entities = [
    ProjectEntity::class,
    ChatMessageEntity::class,
    GitBaselineEntity::class,
    RecentEditorFileEntity::class,
    WorkspaceNoteEntity::class,
  ],
  version = 2,
  exportSchema = false,
)
abstract class ShellPilotDatabase : RoomDatabase() {
  abstract fun workspaceDao(): WorkspaceDao

  companion object {
    val MIGRATION_1_2 =
      object : androidx.room.migration.Migration(1, 2) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `recent_editor_files` (
              `projectId` TEXT NOT NULL,
              `path` TEXT NOT NULL,
              `openedAtMs` INTEGER NOT NULL,
              PRIMARY KEY(`projectId`, `path`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_recent_editor_files_projectId_openedAtMs` ON `recent_editor_files` (`projectId`, `openedAtMs`)"
          )
          db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `workspace_notes` (
              `id` TEXT NOT NULL,
              `projectId` TEXT NOT NULL,
              `title` TEXT NOT NULL,
              `topic` TEXT NOT NULL,
              `content` TEXT NOT NULL,
              `isReadOnly` INTEGER NOT NULL,
              `isPinned` INTEGER NOT NULL,
              `stylePresetName` TEXT NOT NULL,
              `createdAtMs` INTEGER NOT NULL,
              `updatedAtMs` INTEGER NOT NULL,
              PRIMARY KEY(`id`)
            )
            """.trimIndent()
          )
          db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_workspace_notes_isPinned_updatedAtMs` ON `workspace_notes` (`isPinned`, `updatedAtMs`)"
          )
        }
      }

    private val instancesByPath =
      java.util.concurrent.ConcurrentHashMap<String, ShellPilotDatabase>()

    fun getInstance(context: Context): ShellPilotDatabase {
      val appContext = context.applicationContext
      val key = appContext.filesDir.canonicalPath
      return instancesByPath[key]
        ?: synchronized(instancesByPath) {
          instancesByPath.getOrPut(key) {
            Room.databaseBuilder(
              appContext,
              ShellPilotDatabase::class.java,
              "shellpilot_workspace.db",
            )
              .addMigrations(MIGRATION_1_2)
              .fallbackToDestructiveMigration(dropAllTables = true)
              .build()
          }
        }
    }

    fun createInMemory(context: Context): ShellPilotDatabase =
      Room.inMemoryDatabaseBuilder(
        context.applicationContext,
        ShellPilotDatabase::class.java,
      )
        .allowMainThreadQueries()
        .build()
  }
}
