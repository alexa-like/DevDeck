package com.shellpilot.app

import android.app.Application
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.local.PersistentWorkspaceRepository
import com.shellpilot.app.data.local.db.ShellPilotDatabase
import com.shellpilot.app.domain.browser.BrowserUrlValidator
import com.shellpilot.app.domain.browser.ValidatedBrowserTarget
import com.shellpilot.app.presentation.shell.components.NoteFormattingHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@OptIn(ExperimentalCoroutinesApi::class)
class WorkspacePagesFeatureTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `browser url validator normalizes domains search queries and blocks unsafe schemes`() {
    // 1. Bare domain normalizes to https://
    val aistudio = BrowserUrlValidator.normalizeAddressBarInput("aistudio.google.com")
    assertTrue(aistudio is ValidatedBrowserTarget.Allowed)
    assertEquals("https://aistudio.google.com", (aistudio as ValidatedBrowserTarget.Allowed).url)

    // 2. Localhost normalizes to http://
    val local = BrowserUrlValidator.normalizeAddressBarInput("localhost:8000")
    assertTrue(local is ValidatedBrowserTarget.Allowed)
    assertEquals("http://localhost:8000", (local as ValidatedBrowserTarget.Allowed).url)

    // 3. Search query encodes to Google search URL
    val search = BrowserUrlValidator.normalizeAddressBarInput("jetpack compose layout")
    assertTrue(search is ValidatedBrowserTarget.Allowed)
    assertTrue((search as ValidatedBrowserTarget.Allowed).url.contains("google.com/search?q=jetpack"))

    // 4. Unsafe schemes (javascript:, file:, content:) are blocked
    val jsBlock = BrowserUrlValidator.validateNavigationUrl("javascript:alert(1)")
    assertTrue(jsBlock is ValidatedBrowserTarget.Blocked)

    val fileBlock = BrowserUrlValidator.validateNavigationUrl("file:///etc/passwd")
    assertTrue(fileBlock is ValidatedBrowserTarget.Blocked)
  }

  @Test
  fun `note formatting helper wraps selections and prefixes lines correctly`() {
    val initial = TextFieldValue(text = "Hello world", selection = androidx.compose.ui.text.TextRange(6, 11))
    val boldResult = NoteFormattingHelper.wrapSelection(initial, "**", "**", "bold")
    assertEquals("**world**", boldResult.text.substring(6))

    val lineInitial = TextFieldValue(text = "Bullet item", selection = androidx.compose.ui.text.TextRange(0, 0))
    val listResult = NoteFormattingHelper.prefixCurrentLine(lineInitial, "- ")
    assertEquals("- Bullet item", listResult.text)
  }

  @Test
  fun `persistent workspace repository manages recent editor files capped at five and notes crud`() =
    runBlocking {
      val app = ApplicationProvider.getApplicationContext<Application>()
      val db = ShellPilotDatabase.createInMemory(app)
      val fileRepo = LocalWorkspaceFileRepository(tempFolder.newFolder("notes_ws"), Dispatchers.Unconfined)
      val wsRepo = PersistentWorkspaceRepository(db.workspaceDao(), fileRepo, Dispatchers.Unconfined)

      val projectId = "proj-notes"

      // 1. Record 7 recent files -> capped at newest 5
      for (i in 1..7) {
        wsRepo.recordRecentEditorFile(projectId, "src/file$i.ts", 1000L * i)
      }
      val recents = wsRepo.getRecentEditorFilesOnce(projectId)
      assertEquals(5, recents.size)
      assertEquals("src/file7.ts", recents[0].path)
      assertEquals("src/file3.ts", recents[4].path)

      // 2. Notes CRUD & Pinning
      val note =
        com.shellpilot.app.domain.model.WorkspaceNote(
          id = "note-1",
          projectId = projectId,
          title = "Architecture Spec",
          topic = "Architecture",
          content = "Clean MVVM + Room persistence",
          isReadOnly = false,
          isPinned = true,
          stylePreset = com.shellpilot.app.domain.model.NoteStylePreset.EDITORIAL,
          createdAtMs = 100L,
          updatedAtMs = 200L,
        )
      wsRepo.upsertNote(note)

      val fetchedNotes = wsRepo.observeNotes().first()
      assertEquals(1, fetchedNotes.size)
      assertEquals("Architecture Spec", fetchedNotes[0].title)
      assertTrue(fetchedNotes[0].isPinned)
      assertEquals(com.shellpilot.app.domain.model.NoteStylePreset.EDITORIAL, fetchedNotes[0].stylePreset)

      wsRepo.deleteNote("note-1")
      val emptyNotes = wsRepo.observeNotes().first()
      assertEquals(0, emptyNotes.size)
    }
}
