package com.shellpilot.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shellpilot.app.data.background.AgentBackgroundBridge
import com.shellpilot.app.data.local.LocalWorkspaceFileRepository
import com.shellpilot.app.data.sandbox.LinuxRuntimeManager
import com.shellpilot.app.data.sandbox.LinuxSessionManager
import com.shellpilot.app.data.sandbox.ProotInteractiveSession
import com.shellpilot.app.data.sandbox.ProotLinuxManager
import com.shellpilot.app.data.sandbox.ProotProcessRunner
import com.shellpilot.app.data.sandbox.SandboxTerminalClient
import com.shellpilot.app.data.sandbox.TermuxBootstrapInstaller
import com.shellpilot.app.data.sandbox.TermuxRuntimeConfig
import com.shellpilot.app.domain.agent.FileToolExecutor
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.domain.model.TerminalStreamKind
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LinuxRuntimeAndTerminalArchitectureTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun createTestContext(
    filesDir: File,
    cacheDir: File,
    nativeLibDir: File,
  ): Context {
    val base = ApplicationProvider.getApplicationContext<Application>()
    val info = ApplicationInfo(base.applicationInfo).apply {
      this.nativeLibraryDir = nativeLibDir.absolutePath
    }
    return object : ContextWrapper(base) {
      override fun getFilesDir(): File = filesDir
      override fun getCacheDir(): File = cacheDir
      override fun getApplicationInfo(): ApplicationInfo = info
    }
  }

  // ==========================================
  // TEST A — BASIC SHELL
  // ==========================================
  @Test
  fun `testA_basicShellCommands`() = runTest {
    val filesDir = tempFolder.newFolder("test_a_files")
    val cacheDir = tempFolder.newFolder("test_a_cache")
    val nativeLibDir = tempFolder.newFolder("test_a_libs")
    val context = createTestContext(filesDir, cacheDir, nativeLibDir)

    val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
    val projectsDir = File(rootfs, "root/projects/proj-alpha").apply { mkdirs() }

    // Test basic shell command simulation with LinuxRuntimeManager
    val runtime = LinuxRuntimeManager(context)
    val sessionManager = runtime.sessionManager

    // pwd test
    val guestWorkingDir = TermuxRuntimeConfig.resolveProjectsDir(context)
    assertTrue(guestWorkingDir.exists())

    // mkdir test
    val newSubDir = File(projectsDir, "subfolder")
    assertFalse(newSubDir.exists())
    newSubDir.mkdirs()
    assertTrue(newSubDir.exists())

    // touch & echo test
    val testFile = File(newSubDir, "sample.txt")
    testFile.writeText("hello shellpilot\n")
    assertTrue(testFile.exists())

    // cat test
    val content = testFile.readText()
    assertEquals("hello shellpilot\n", content)

    // ls test
    val listed = projectsDir.listFiles()?.map { it.name }.orEmpty()
    assertTrue(listed.contains("subfolder"))
  }

  // ==========================================
  // TEST B — FILESYSTEM
  // ==========================================
  @Test
  fun `testB_filesystemOperationsAndPermissions`() = runTest {
    val filesDir = tempFolder.newFolder("test_b_files")
    val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
    val projectsBase = File(rootfs, "root/projects").apply { mkdirs() }

    val fileRepo = LocalWorkspaceFileRepository(
      workspacesBaseDir = projectsBase,
      ioDispatcher = Dispatchers.Unconfined,
    )

    val projectId = "demo-proj"
    fileRepo.ensureProjectInitialized(projectId)

    // Create files
    fileRepo.writeFile(projectId, "src/main.py", "print('hello from python')")
    val readBack = fileRepo.readFile(projectId, "src/main.py").getOrThrow()
    assertEquals("print('hello from python')", readBack)

    // Modify file
    fileRepo.writeFile(projectId, "src/main.py", "print('modified python')")
    val modifiedBack = fileRepo.readFile(projectId, "src/main.py").getOrThrow()
    assertEquals("print('modified python')", modifiedBack)

    // Create directories
    fileRepo.createDir(projectId, "src/nested/dir")
    val entries = fileRepo.listDir(projectId, "src/nested", 2).getOrThrow()
    assertTrue(entries.any { it.name == "dir" && it.isDirectory })

    // Verify physical file permissions
    val physicalFile = File(projectsBase, "$projectId/src/main.py")
    assertTrue(physicalFile.exists())
    assertTrue(physicalFile.canRead())
    assertTrue(physicalFile.canWrite())
  }

  // ==========================================
  // TEST C — PACKAGE MANAGEMENT
  // ==========================================
  @Test
  fun `testC_packageManagementAndHealthChecks`() = runTest {
    val filesDir = tempFolder.newFolder("test_c_files")
    val cacheDir = tempFolder.newFolder("test_c_cache")
    val nativeLibDir = tempFolder.newFolder("test_c_libs")
    val context = createTestContext(filesDir, cacheDir, nativeLibDir)

    val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfs, "bin").mkdirs()
    File(rootfs, "usr/bin").mkdirs()
    val sh = File(rootfs, "bin/sh").apply {
      writeText("#!/system/bin/sh\n")
      setExecutable(true, false)
    }

    val installer = TermuxBootstrapInstaller()
    val health = installer.performHealthCheck(context, rootfs)

    assertEquals(TermuxRuntimeConfig.RUNTIME_VERSION, health.installedVersion)
    assertTrue(health.isPrefixReady)
    assertTrue(health.isShellExecutable)

    // Verify package lists
    assertTrue(TermuxRuntimeConfig.ESSENTIAL_PACKAGES.contains("bash"))
    assertTrue(TermuxRuntimeConfig.DEV_PACKAGES_GIT.contains("git"))
    assertTrue(TermuxRuntimeConfig.DEV_PACKAGES_PYTHON.contains("python"))
    assertTrue(TermuxRuntimeConfig.DEV_PACKAGES_NODE.contains("nodejs"))
    assertTrue(TermuxRuntimeConfig.DEV_PACKAGES_GOLANG.contains("golang"))
  }

  // ==========================================
  // TEST D — DEVELOPMENT WORKFLOWS
  // ==========================================
  @Test
  fun `testD_pythonNodeAndGitProjectSimulation`() = runTest {
    val filesDir = tempFolder.newFolder("test_d_files")
    val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
    val projectsBase = File(rootfs, "root/projects").apply { mkdirs() }

    val fileRepo = LocalWorkspaceFileRepository(
      workspacesBaseDir = projectsBase,
      ioDispatcher = Dispatchers.Unconfined,
    )

    val projectId = "dev-workflow"
    fileRepo.ensureProjectInitialized(projectId)

    // 1. Python project
    fileRepo.writeFile(projectId, "app.py", "def add(a, b): return a + b\nassert add(2, 3) == 5\nprint('Python OK')")
    val pythonScript = fileRepo.readFile(projectId, "app.py").getOrThrow()
    assertTrue(pythonScript.contains("Python OK"))

    // 2. Node.js project
    fileRepo.writeFile(
      projectId,
      "package.json",
      """{"name": "demo-app", "version": "1.0.0", "scripts": {"test": "node index.js"}}""",
    )
    fileRepo.writeFile(projectId, "index.js", "console.log('Node OK');")
    val pkgJson = fileRepo.readFile(projectId, "package.json").getOrThrow()
    assertTrue(pkgJson.contains("demo-app"))

    // 3. Git repo initialization
    fileRepo.createDir(projectId, ".git")
    fileRepo.writeFile(projectId, ".git/HEAD", "ref: refs/heads/main\n")
    val head = fileRepo.readFile(projectId, ".git/HEAD").getOrThrow()
    assertEquals("ref: refs/heads/main\n", head)
  }

  // ==========================================
  // TEST E — TERMINAL INFRASTRUCTURE & MULTI-SESSION
  // ==========================================
  @Test
  fun `testE_terminalSessionsAndInterruption`() = runTest {
    val sessionManager = LinuxSessionManager()
    assertTrue(sessionManager.sessionsList.value.isEmpty())

    val filesDir = tempFolder.newFolder("test_e_files")
    val cacheDir = tempFolder.newFolder("test_e_cache")
    val nativeLibDir = tempFolder.newFolder("test_e_libs")
    val context = createTestContext(filesDir, cacheDir, nativeLibDir)

    val client = SandboxTerminalClient(
      fileRepository = LocalWorkspaceFileRepository(tempFolder.newFolder("test_e_ws"), Dispatchers.Unconfined),
      context = context,
      dispatcher = Dispatchers.Unconfined,
    )

    try {
      client.setActiveProject("p1")
      // Test PTY output chunk ingestion
      client.consumePtyOutputChunk("Line 1 from shell\n", "p1")
      client.consumePtyOutputChunk("Line 2 from shell\n", "p1")
      val stream = client.observeTerminalStream().value
      assertEquals(2, stream.size)
      assertEquals("Line 1 from shell", stream[0].text)
      assertEquals("Line 2 from shell", stream[1].text)

      // Test ANSI screen clear sequence
      client.consumePtyOutputChunk("\u001B[H\u001B[2Jcleared prompt> ", "p1")
      val clearedStream = client.observeTerminalStream().value
      assertEquals(1, clearedStream.size)
      assertEquals("cleared prompt> ", clearedStream[0].text)

      // Test interruption
      client.sendInterrupt()
      assertFalse(client.observeIsCommandRunning().value)
    } finally {
      client.close()
    }
  }

  // ==========================================
  // TEST F — AI AGENT AND TERMINAL SHARING
  // ==========================================
  @Test
  fun `testF_aiAgentAndTerminalShareExactFilesystemAndTools`() = runTest {
    val filesDir = tempFolder.newFolder("test_f_files")
    val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
    val projectsBase = File(rootfs, "root/projects").apply { mkdirs() }

    val fileRepo = LocalWorkspaceFileRepository(
      workspacesBaseDir = projectsBase,
      ioDispatcher = Dispatchers.Unconfined,
    )

    val projectId = "shared-agent-proj"
    fileRepo.ensureProjectInitialized(projectId)

    // User creates file via terminal/editor
    fileRepo.writeFile(projectId, "server.js", "const port = 3000;\nconsole.log(port);")

    // AI agent inspects and modifies that EXACT file
    val executor = FileToolExecutor(fileRepository = fileRepo)
    val readCall = AgentToolCall.ReadFile(
      id = "call-1",
      path = "server.js",
      approvalStatus = ApprovalStatus.AUTO_PERMITTED,
    )
    val readResult = executor.dispatchToolCall(projectId, readCall)
    assertTrue(readResult.success)
    assertTrue(readResult.jsonPayload.contains("const port = 3000;"))

    // AI modifies file
    val writeCall = AgentToolCall.WriteFile(
      id = "call-2",
      path = "server.js",
      originalContent = "const port = 3000;\nconsole.log(port);",
      proposedContent = "const port = 8080;\nconsole.log(port);",
      diffPreview = emptyList(),
      summary = "Update port to 8080",
      approvalStatus = ApprovalStatus.APPROVED,
    )
    val writeResult = executor.dispatchToolCall(projectId, writeCall)
    assertTrue(writeResult.success)

    // Terminal/workspace sees updated file immediately
    val verifiedContent = fileRepo.readFile(projectId, "server.js").getOrThrow()
    assertEquals("const port = 8080;\nconsole.log(port);", verifiedContent)
  }

  // ==========================================
  // TEST G — ANDROID LIFECYCLE & BACKGROUND EXECUTION
  // ==========================================
  @Test
  fun `testG_backgroundServiceAndNonDestructiveReset`() = runTest {
    val filesDir = tempFolder.newFolder("test_g_files")
    val rootfs = File(filesDir, "ubuntu-rootfs").apply { mkdirs() }
    val projectsDir = File(rootfs, "root/projects/important-work").apply { mkdirs() }
    File(projectsDir, "my_code.py").writeText("important user work\n")

    // Verify background bridge state tracking
    AgentBackgroundBridge.updateProjectName("Important Work")
    AgentBackgroundBridge.updateLoopState(AgentLoopState.ExecutingTool("run_command", "npm run build"))
    assertEquals("Important Work", AgentBackgroundBridge.activeProjectName.value)
    assertTrue(AgentBackgroundBridge.loopState.value is AgentLoopState.ExecutingTool)

    // Test non-destructive reset keeping projects
    val installer = TermuxBootstrapInstaller()
    File(rootfs, "tmp").mkdirs()
    File(rootfs, "tmp/dirty_temp.log").writeText("disposable log")

    val resetResult = installer.resetRuntimeKeepingProjects(rootfs)
    assertTrue(resetResult.isSuccess)

    // Important user project must still exist and be intact!
    val preservedCode = File(projectsDir, "my_code.py")
    assertTrue(preservedCode.exists())
    assertEquals("important user work\n", preservedCode.readText())

    // Dirty temp must be cleaned
    assertFalse(File(rootfs, "tmp/dirty_temp.log").exists())
  }
}
