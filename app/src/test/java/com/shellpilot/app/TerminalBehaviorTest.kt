package com.shellpilot.app

import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.model.SandboxAdapterKind
import com.shellpilot.app.domain.model.SandboxAuthScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TerminalBehaviorTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `sandboxTerminalClient starts completely clean with no auto-executed commands or banners`() =
    runTest {
      val repo =
        LocalWorkspaceFileRepository(
          workspacesBaseDir = tempFolder.newFolder("term_clean_ws"),
          ioDispatcher = Dispatchers.Unconfined,
        )
      val client = SandboxTerminalClient(fileRepository = repo, dispatcher = Dispatchers.Unconfined)
      try {
        assertTrue(client.observeTerminalStream().value.isEmpty())
        assertTrue(client.observeCommandHistory().value.isEmpty())

        // Initial default local provider binding should not pollute the terminal output buffer
        client.setActiveSandboxProvider(
          SavedSandboxProviderConfig(
            providerId = "docker_local",
            displayName = "Ubuntu / PRoot",
            slug = "ubuntu-proot",
            subtitle = "On-device Linux",
            adapterKind = SandboxAdapterKind.DOCKER_LOCAL,
            authScheme = SandboxAuthScheme.NONE_LOCAL,
            baseUrl = "",
            testEndpointPath = "",
            keystoreAlias = "",
            isLocalFallback = true,
            isConfigured = true,
          )
        )
        assertTrue(client.observeTerminalStream().value.isEmpty())
      } finally {
        client.close()
      }
    }

  @Test
  fun `consumePtyOutputChunk clears previous terminal lines on ANSI screen clear sequences`() =
    runTest {
      val repo =
        LocalWorkspaceFileRepository(
          workspacesBaseDir = tempFolder.newFolder("term_clear_ws"),
          ioDispatcher = Dispatchers.Unconfined,
        )
      val client = SandboxTerminalClient(fileRepository = repo, dispatcher = Dispatchers.Unconfined)
      try {
        client.consumePtyOutputChunk("old output line 1\nold output line 2\n", "proj-api")
        assertEquals(2, client.observeTerminalStream().value.size)

        client.consumePtyOutputChunk("\u001B[H\u001B[2Jproj-api> ", "proj-api")
        val linesAfterClear = client.observeTerminalStream().value
        assertEquals(1, linesAfterClear.size)
        assertEquals("proj-api> ", linesAfterClear.first().text)
      } finally {
        client.close()
      }
    }

  @Test
  fun `resizePty clamps bounds and sendPtyInput records CR-terminated commands in history`() =
    runTest {
      val repo =
        LocalWorkspaceFileRepository(
          workspacesBaseDir = tempFolder.newFolder("term_pty_hist_ws"),
          ioDispatcher = Dispatchers.Unconfined,
        )
      val client = SandboxTerminalClient(fileRepository = repo, dispatcher = Dispatchers.Unconfined)
      try {
        client.setActiveProject("proj-pty")
        client.resizePty(cols = 64, rows = 20)
        // Wide line wraps at 64 cols rather than 80
        client.consumePtyOutputChunk("a".repeat(70), "proj-pty")
        val lines = client.observeTerminalStream().value
        assertEquals(2, lines.size)
        assertEquals(64, lines[0].text.length)
        assertEquals(6, lines[1].text.length)

        assertTrue(client.sendPtyInput("ls -la\r").isFailure)
        client.recordPtySubmittedInputIfCommand("ls -la\r", "proj-pty")
        assertEquals(listOf("ls -la"), client.observeCommandHistory().value)
      } finally {
        client.close()
      }
    }
}
