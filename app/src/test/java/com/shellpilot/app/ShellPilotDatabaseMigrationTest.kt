package com.shellpilot.app

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.local.db.MessageSerialization.toDomain
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ShellPilotDatabaseMigrationTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `migrates version 1 database to version 3 without losing projects or chat messages`() =
    runBlocking {
      val dbFile = tempFolder.newFile("legacy_v1.db")
      SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
        createV1Schema(sqlite)
        sqlite.execSQL(
          """
          INSERT INTO `projects` (`id`, `name`, `branch`, `sandboxImage`, `remotePath`, `boundRepoFullName`, `createdAtMs`, `updatedAtMs`)
          VALUES ('proj-1', 'demo-app', 'main', 'ubuntu:24.04', '/root/projects/proj-1', NULL, 1000, 2000)
          """.trimIndent()
        )
        sqlite.execSQL(
          """
          INSERT INTO `chat_messages` (`id`, `projectId`, `sequenceOrder`, `isAgent`, `timestampLabel`, `body`, `toolCallsJson`, `toolResultsJson`)
          VALUES ('proj-1__msg-1', 'proj-1', 0, 0, '10:00', 'Preserve v1 message', '[]', '[]')
          """.trimIndent()
        )
        sqlite.execSQL("PRAGMA user_version = 1")
      }

      val app = ApplicationProvider.getApplicationContext<Application>()
      val migratedDb =
        Room.databaseBuilder(app, ShellPilotDatabase::class.java, dbFile.absolutePath)
          .addMigrations(
            ShellPilotDatabase.MIGRATION_1_2,
            ShellPilotDatabase.MIGRATION_2_3,
            ShellPilotDatabase.MIGRATION_1_3,
          )
          .allowMainThreadQueries()
          .build()

      try {
        val dao = migratedDb.workspaceDao()
        val projects = dao.getProjectsOnce()
        assertEquals(1, projects.size)
        assertEquals("demo-app", projects.single().name)

        val chats = dao.getChatsForWorkspaceOnce("proj-1")
        assertEquals(1, chats.size)
        assertEquals("chat-default-proj-1", chats.single().id)

        val messages = dao.getMessagesForChatOnce("chat-default-proj-1")
        assertEquals(1, messages.size)
        assertEquals("Preserve v1 message", messages.single().body)
        assertEquals("msg-1", messages.single().toDomain().id)
      } finally {
        migratedDb.close()
      }
    }

  @Test
  fun `migrates version 2 database to version 3 preserving notes recents and chat messages`() =
    runBlocking {
      val dbFile = tempFolder.newFile("legacy_v2.db")
      SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqlite ->
        createV1Schema(sqlite)
        createV2Additions(sqlite)
        sqlite.execSQL(
          """
          INSERT INTO `projects` (`id`, `name`, `branch`, `sandboxImage`, `remotePath`, `boundRepoFullName`, `createdAtMs`, `updatedAtMs`)
          VALUES ('proj-2', 'api-service', 'main', 'node:22-alpine', '/root/projects/proj-2', NULL, 3000, 4000)
          """.trimIndent()
        )
        sqlite.execSQL(
          """
          INSERT INTO `chat_messages` (`id`, `projectId`, `sequenceOrder`, `isAgent`, `timestampLabel`, `body`, `toolCallsJson`, `toolResultsJson`)
          VALUES ('proj-2__msg-9', 'proj-2', 0, 1, '10:05', 'Preserve v2 message', '[]', '[]')
          """.trimIndent()
        )
        sqlite.execSQL(
          """
          INSERT INTO `recent_editor_files` (`projectId`, `path`, `openedAtMs`)
          VALUES ('proj-2', 'src/main.ts', 4500)
          """.trimIndent()
        )
        sqlite.execSQL(
          """
          INSERT INTO `workspace_notes` (`id`, `projectId`, `title`, `topic`, `content`, `isReadOnly`, `isPinned`, `stylePresetName`, `createdAtMs`, `updatedAtMs`)
          VALUES ('note-1', 'proj-2', 'Launch Checklist', 'Ops', 'All checks green', 0, 1, 'STANDARD', 3000, 4600)
          """.trimIndent()
        )
        sqlite.execSQL("PRAGMA user_version = 2")
      }

      val app = ApplicationProvider.getApplicationContext<Application>()
      val migratedDb =
        Room.databaseBuilder(app, ShellPilotDatabase::class.java, dbFile.absolutePath)
          .addMigrations(ShellPilotDatabase.MIGRATION_1_2, ShellPilotDatabase.MIGRATION_2_3)
          .allowMainThreadQueries()
          .build()

      try {
        val dao = migratedDb.workspaceDao()
        val messages = dao.getMessagesForChatOnce("chat-default-proj-2")
        assertEquals(1, messages.size)
        assertEquals("Preserve v2 message", messages.single().body)
        assertEquals(1, dao.getRecentEditorFilesOnce("proj-2").size)
        assertEquals("Launch Checklist", dao.getNotesOnce().single().title)
      } finally {
        migratedDb.close()
      }
    }

  private fun createV1Schema(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `projects` (
        `id` TEXT NOT NULL,
        `name` TEXT NOT NULL,
        `branch` TEXT NOT NULL,
        `sandboxImage` TEXT NOT NULL,
        `remotePath` TEXT NOT NULL,
        `boundRepoFullName` TEXT,
        `createdAtMs` INTEGER NOT NULL,
        `updatedAtMs` INTEGER NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `chat_messages` (
        `id` TEXT NOT NULL,
        `projectId` TEXT NOT NULL,
        `sequenceOrder` INTEGER NOT NULL,
        `isAgent` INTEGER NOT NULL,
        `timestampLabel` TEXT NOT NULL,
        `body` TEXT NOT NULL,
        `toolCallsJson` TEXT NOT NULL,
        `toolResultsJson` TEXT NOT NULL,
        PRIMARY KEY(`id`)
      )
      """.trimIndent()
    )
    db.execSQL(
      "CREATE INDEX IF NOT EXISTS `index_chat_messages_projectId_sequenceOrder` ON `chat_messages` (`projectId`, `sequenceOrder`)"
    )
    db.execSQL(
      """
      CREATE TABLE IF NOT EXISTS `git_baselines` (
        `projectId` TEXT NOT NULL,
        `relativePath` TEXT NOT NULL,
        `contentText` TEXT NOT NULL,
        PRIMARY KEY(`projectId`, `relativePath`)
      )
      """.trimIndent()
    )
  }

  private fun createV2Additions(db: SQLiteDatabase) {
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
