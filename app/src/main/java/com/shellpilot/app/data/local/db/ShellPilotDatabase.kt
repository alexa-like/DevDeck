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
}

@Database(
  entities = [ProjectEntity::class, ChatMessageEntity::class, GitBaselineEntity::class],
  version = 1,
  exportSchema = false,
)
abstract class ShellPilotDatabase : RoomDatabase() {
  abstract fun workspaceDao(): WorkspaceDao

  companion object {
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
