package com.shellpilot.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shellpilot.app.data.sandbox.CliProvisioner
import com.shellpilot.app.data.sandbox.ProotLinuxManager
import com.shellpilot.app.data.sandbox.TarGzExtractor
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.presentation.shell.components.LinuxRuntimeDiagnosticPane
import com.shellpilot.app.ui.theme.ShellPilotTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ProotRuntimeAndProvisionerTest {

  @get:Rule val composeRule = createComposeRule()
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

  private fun buildTarGzBytes(entries: List<Triple<String, ByteArray, Int>>): ByteArray {
    val tarStream = ByteArrayOutputStream()
    for ((name, data, mode) in entries) {
      val header = ByteArray(512)
      val nameBytes = name.toByteArray(Charsets.UTF_8)
      System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))

      fun writeOctal(value: Long, offset: Int, width: Int) {
        val str = value.toString(8).padStart(width - 1, '0')
        val bytes = str.toByteArray(Charsets.US_ASCII)
        System.arraycopy(bytes, 0, header, offset, bytes.size)
        header[offset + width - 1] = 0
      }

      val isDir = name.endsWith("/")
      writeOctal(mode.toLong(), 100, 8)
      writeOctal(0L, 108, 8)
      writeOctal(0L, 116, 8)
      writeOctal(if (isDir) 0L else data.size.toLong(), 124, 12)
      writeOctal(0L, 136, 12)
      // Checksum field filled with spaces for calculation
      for (i in 148 until 156) header[i] = ' '.code.toByte()
      header[156] = if (isDir) '5'.code.toByte() else '0'.code.toByte()
      val magic = "ustar\u000000".toByteArray(Charsets.US_ASCII)
      System.arraycopy(magic, 0, header, 257, magic.size)

      val sum = header.sumOf { (it.toInt() and 0xFF) }
      val chkStr = sum.toString(8).padStart(6, '0')
      System.arraycopy(chkStr.toByteArray(Charsets.US_ASCII), 0, header, 148, 6)
      header[154] = 0
      header[155] = ' '.code.toByte()

      tarStream.write(header)
      if (!isDir && data.isNotEmpty()) {
        tarStream.write(data)
        val pad = (512 - (data.size % 512)) % 512
        if (pad > 0) tarStream.write(ByteArray(pad))
      }
    }
    tarStream.write(ByteArray(1024))
    val gzOut = ByteArrayOutputStream()
    GZIPOutputStream(gzOut).use { it.write(tarStream.toByteArray()) }
    return gzOut.toByteArray()
  }

  @Test
  fun `prootLinuxManager detects missing jniLibs and resolves PROOT_LOADER and PROOT_TMP_DIR`() {
    val files = tempFolder.newFolder("files")
    val cache = tempFolder.newFolder("cache")
    val nativeLib = tempFolder.newFolder("nativeLib")

    val ctx = createTestContext(files, cache, nativeLib)
    val manager = ProotLinuxManager(ctx)

    val missingSnap = manager.refreshEnvironmentSnapshot()
    assertFalse(missingSnap.hasProotBinary)
    assertFalse(missingSnap.hasProotLoaderBinary)
    assertFalse(missingSnap.areNativeBinariesPresent)
    assertEquals(File(nativeLib, "libproot-loader.so").absolutePath, missingSnap.prootLoaderPath)
    assertEquals(cache.absolutePath, missingSnap.prootTmpDirPath)

    // Create libproot.so & libproot-loader.so in nativeLibraryDir
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("elf-loader")

    val presentSnap = manager.refreshEnvironmentSnapshot()
    assertTrue(presentSnap.hasProotBinary)
    assertTrue(presentSnap.hasProotLoaderBinary)
    assertTrue(presentSnap.areNativeBinariesPresent)

    val pb = manager.buildProcessBuilder("uname -a", "/root/projects")
    val cmd = pb.command()
    assertEquals(File(nativeLib, "libproot.so").absolutePath, cmd[0])
    assertTrue(cmd.contains("--link2symlink"))
    assertTrue(cmd.contains("-r"))
    assertTrue(cmd.contains(File(files, "ubuntu-rootfs").absolutePath))
    assertTrue(cmd.contains("-w"))
    assertTrue(cmd.contains("/root/projects"))
    assertTrue(cmd.contains("UV_USE_IO_URING=0"))
    assertEquals("0", pb.environment()["UV_USE_IO_URING"])
    assertEquals(File(nativeLib, "libproot-loader.so").absolutePath, pb.environment()["PROOT_LOADER"])
    assertEquals(cache.absolutePath, pb.environment()["PROOT_TMP_DIR"])
  }

  @Test
  fun `tarGzExtractor extracts files and blocks zip slip traversal`() {
    val dest = tempFolder.newFolder("rootfs_extract")
    val archive =
      buildTarGzBytes(
        listOf(
          Triple("bin/", ByteArray(0), 493), // 0755
          Triple("bin/hello.sh", "#!/bin/sh\necho ok\n".toByteArray(), 493),
          Triple("etc/os-release", "Ubuntu 24.04\n".toByteArray(), 420),
        )
      )

    val stats = TarGzExtractor.extract(ByteArrayInputStream(archive), dest)
    assertEquals(2, stats.filesExtracted)
    assertEquals(1, stats.directoriesCreated)
    val script = File(dest, "bin/hello.sh")
    assertTrue(script.exists())
    assertTrue(script.canExecute())
    assertEquals("Ubuntu 24.04\n", File(dest, "etc/os-release").readText())

    val traversalArchive =
      buildTarGzBytes(
        listOf(Triple("../evil.txt", "bad".toByteArray(), 420))
      )
    var blocked = false
    try {
      TarGzExtractor.extract(ByteArrayInputStream(traversalArchive), dest)
    } catch (_: SecurityException) {
      blocked = true
    }
    assertTrue(blocked)
  }

  @Test
  fun `cliProvisioner downloads extracts and executes apt and npm cli installs`() = runTest {
    val files = tempFolder.newFolder("files_prov")
    val cache = tempFolder.newFolder("cache_prov")
    val nativeLib = tempFolder.newFolder("native_prov")
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("loader")

    val rootfsTarGz =
      buildTarGzBytes(
        listOf(
          Triple("bin/", ByteArray(0), 493),
          Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493),
          Triple("usr/bin/", ByteArray(0), 493),
          Triple("usr/bin/apt-get", "#!/bin/sh\n".toByteArray(), 493),
        )
      )

    val server = MockWebServer()
    server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(rootfsTarGz)))
    server.start()

    try {
      val provisioner =
        CliProvisioner(rootfsUrls = listOf(server.url("/ubuntu-base-24.04-arm64.tar.gz").toString()))
      val ctx = createTestContext(files, cache, nativeLib)
      val manager = ProotLinuxManager(ctx, provisioner)
      val executedCommands = mutableListOf<String>()

      val rootfsDir = File(files, "ubuntu-rootfs")
      val res =
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
          forceReinstall = true,
        ) { cmd, cwd, _, onLine ->
          executedCommands.add("$cwd::$cmd")
          onLine(false, "ok: $cmd")
          CommandExecutionResult(
            command = cmd,
            exitCode = 0,
            stdout = "ok",
            stderr = "",
            durationMs = 10L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(res.isSuccess)
      assertEquals(2, executedCommands.size)
      assertTrue(executedCommands[0].contains("apt-get install -y curl git ca-certificates build-essential python3 python3-pip nodejs npm"))
      assertTrue(executedCommands[1].contains("npm install -g @anthropic-ai/claude-code @openai/codex"))
      assertTrue(executedCommands[1].contains("UV_USE_IO_URING=0"))
      assertTrue(File(rootfsDir, CliProvisioner.MARKER_ROOTFS_READY).exists())
      assertTrue(File(rootfsDir, CliProvisioner.MARKER_CLI_READY).exists())
      assertTrue(File(rootfsDir, "etc/resolv.conf").readText().contains("8.8.8.8"))
      assertTrue(File(rootfsDir, "etc/apt/apt.conf.d/99proot").exists())
      assertTrue(File(rootfsDir, "etc/dpkg/dpkg.cfg.d/01_nodoc").exists())
      assertTrue(File(rootfsDir, "usr/sbin/policy-rc.d").exists())
      assertTrue(File(rootfsDir, "etc/environment").readText().contains("UV_USE_IO_URING=0"))
      assertTrue(File(rootfsDir, "etc/profile.d/proot-node.sh").readText().contains("UV_USE_IO_URING=0"))
      assertTrue(File(rootfsDir, "usr/local/lib/node_modules").exists())
      assertTrue(File(rootfsDir, "root/.npm/_logs").exists())
      assertTrue(File(rootfsDir, "root/.npmrc").exists())
      assertTrue(File(rootfsDir, "root/projects").exists())

      val snap = manager.refreshEnvironmentSnapshot()
      assertTrue(snap.isRootfsReady)
      assertTrue(snap.isCliProvisioned)
      assertEquals(ProotProvisionStage.READY, manager.setupProgress.value.stage)
      assertEquals(1.0f, manager.setupProgress.value.progressFraction, 0.001f)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `runtimeDiagnosticPane displays binary warnings setup controls and diagnostic trigger`() {
    var provisionedClicked = false
    var diagnosticClicked = false

    composeRule.setContent {
      ShellPilotTheme {
        LinuxRuntimeDiagnosticPane(
          environment =
            ProotEnvironmentSnapshot(
              hasProotBinary = false,
              hasProotLoaderBinary = false,
              prootLoaderPath = "/data/app/lib/arm64/libproot-loader.so",
              prootTmpDirPath = "/data/user/0/app/cache",
              isRootfsReady = false,
              isCliProvisioned = false,
            ),
          setupProgress = ProotSetupProgress(),
          diagnosticReport = ProotDiagnosticReport(),
          onRefreshEnvironment = {},
          onStartProvisioning = { provisionedClicked = true },
          onRunDiagnostic = { diagnosticClicked = true },
        )
      }
    }

    composeRule.onNodeWithTag("proot_env_status_card").assertIsDisplayed()
    composeRule.onNodeWithText("PROOT_LOADER=/data/app/lib/arm64/libproot-loader.so").assertIsDisplayed()
    composeRule.onNodeWithTag("missing_jni_libs_banner").performScrollTo().assertIsDisplayed()

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("cli_provisioner_card"))
    composeRule.onNodeWithTag("install_ubuntu_clis_button").performScrollTo().performClick()
    assertTrue(provisionedClicked)

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("proot_diagnostic_card"))
    composeRule.onNodeWithTag("run_runtime_diagnostic_button").performScrollTo().performClick()
    assertTrue(diagnosticClicked)
  }

  @Test
  fun `resolveUbuntuArm64RootfsUrls matches latest tarball from directory HTML and provides 24_04_5 fallback`() {
    val server = MockWebServer()
    val indexHtml =
      """
      <html><body>
        <a href="ubuntu-base-24.04-base-arm64.tar.gz">ubuntu-base-24.04-base-arm64.tar.gz</a>
        <a href="ubuntu-base-24.04.3-base-arm64.tar.gz">ubuntu-base-24.04.3-base-arm64.tar.gz</a>
        <a href="ubuntu-base-24.04.5-base-arm64.tar.gz">ubuntu-base-24.04.5-base-arm64.tar.gz</a>
        <a href="ubuntu-base-24.04.10-base-arm64.tar.gz">ubuntu-base-24.04.10-base-arm64.tar.gz</a>
        <a href="ubuntu-base-24.04.5-base-amd64.tar.gz">ubuntu-base-24.04.5-base-amd64.tar.gz</a>
      </body></html>
      """.trimIndent()
    server.enqueue(MockResponse().setResponseCode(200).setBody(indexHtml))
    server.enqueue(MockResponse().setResponseCode(404))
    server.start()

    try {
      val indexUrl = server.url("/ubuntu-base/releases/noble/release/").toString()
      val client = OkHttpClient()

      val resolved =
        ProotLinuxManager.resolveUbuntuArm64RootfsUrls(
          okHttpClient = client,
          releaseIndexUrl = indexUrl,
        )
      assertEquals(
        listOf(
          "${indexUrl}ubuntu-base-24.04.10-base-arm64.tar.gz",
          "${indexUrl}ubuntu-base-24.04.5-base-arm64.tar.gz",
          "${indexUrl}ubuntu-base-24.04.3-base-arm64.tar.gz",
          "${indexUrl}ubuntu-base-24.04-base-arm64.tar.gz",
          ProotLinuxManager.FALLBACK_UBUNTU_ARM64_URL,
        ),
        resolved,
      )

      val fallbackOnly =
        ProotLinuxManager.resolveUbuntuArm64RootfsUrls(
          okHttpClient = client,
          releaseIndexUrl = indexUrl,
        )
      assertEquals(listOf(ProotLinuxManager.FALLBACK_UBUNTU_ARM64_URL), fallbackOnly)
      assertEquals(
        "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
        ProotLinuxManager.FALLBACK_UBUNTU_ARM64_URL,
      )
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `cliProvisioner resolves latest rootfs dynamically from index before downloading`() = runTest {
    val files = tempFolder.newFolder("files_dyn")
    val cache = tempFolder.newFolder("cache_dyn")
    val rootfsDir = File(files, "ubuntu-rootfs")

    val rootfsTarGz =
      buildTarGzBytes(
        listOf(
          Triple("bin/", ByteArray(0), 493),
          Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493),
          Triple("usr/bin/", ByteArray(0), 493),
          Triple("usr/bin/apt-get", "#!/bin/sh\n".toByteArray(), 493),
        )
      )

    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""<a href="ubuntu-base-24.04.5-base-arm64.tar.gz">latest</a>""")
    )
    server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(rootfsTarGz)))
    server.start()

    try {
      val indexUrl = server.url("/ubuntu-base/releases/noble/release/").toString()
      val provisioner = CliProvisioner()
      val res =
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
          forceReinstall = true,
          resolveRootfsUrls = { client, onLog ->
            ProotLinuxManager.resolveUbuntuArm64RootfsUrls(
              okHttpClient = client,
              releaseIndexUrl = indexUrl,
              fallbackUrl = server.url("/fallback.tar.gz").toString(),
              onLog = onLog,
            )
          },
        ) { cmd, _, _, _ ->
          CommandExecutionResult(
            command = cmd,
            exitCode = 0,
            stdout = "ok",
            stderr = "",
            durationMs = 5L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(res.isSuccess)
      assertEquals("/ubuntu-base/releases/noble/release/", server.takeRequest().path)
      assertEquals(
        "/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
        server.takeRequest().path,
      )
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `ensureProotRuntimeLibs safely replaces broken symlink and provisions libtalloc_so_2`() {
    val files = tempFolder.newFolder("files_symlink_test")
    val cache = tempFolder.newFolder("cache_symlink_test")
    val nativeLib = tempFolder.newFolder("native_symlink_test")

    // Create libtalloc.so in nativeLib
    val tallocContent = "ELF_TALLOC_VERSION_2_CONTENT"
    File(nativeLib, "libtalloc.so").writeText(tallocContent)
    File(nativeLib, "libandroid-shmem.so").writeText("SHMEM_CONTENT")
    File(nativeLib, "libproot.so").writeText("PROOT_CONTENT")
    File(nativeLib, "libproot-loader.so").writeText("LOADER_CONTENT")

    val ctx = createTestContext(files, cache, nativeLib)
    val manager = ProotLinuxManager(ctx)

    val prootLibDir = File(files, "proot-lib").also { it.mkdirs() }
    val brokenLink = File(prootLibDir, "libtalloc.so.2")

    // Simulate broken symlink pointing to an obsolete / deleted APK path
    runCatching {
      android.system.Os.symlink("/data/app/~~obsolete_apk_path/libtalloc.so", brokenLink.absolutePath)
    }

    // Call ensureProotRuntimeLibs
    val ok = manager.ensureProotRuntimeLibs()
    assertTrue("ensureProotRuntimeLibs should succeed", ok)

    // The broken symlink must be removed and replaced by a real file
    assertTrue(brokenLink.exists())
    assertEquals(tallocContent, brokenLink.readText())

    val tallocSo = File(prootLibDir, "libtalloc.so")
    assertTrue(tallocSo.exists())
    assertEquals(tallocContent, tallocSo.readText())

    val shmem = File(prootLibDir, "libandroid-shmem.so")
    assertTrue(shmem.exists())
    assertEquals("SHMEM_CONTENT", shmem.readText())

    // Also verify deleteFileOrSymlink directly
    val testSymlink = File(prootLibDir, "test_broken_link")
    runCatching {
      android.system.Os.symlink("/nonexistent/target", testSymlink.absolutePath)
    }
    manager.deleteFileOrSymlink(testSymlink)
    assertFalse(testSymlink.exists())
  }

  @Test
  fun `cliProvisioner configures optional optionalDeps postinstall script and repairs stubbed claude`() = runTest {
    val files = tempFolder.newFolder("files_stub_repair")
    val cache = tempFolder.newFolder("cache_stub_repair")
    val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }

    // Simulate an existing rootfs where apt tools & marker exist, but claude was left as the 393-byte stub
    File(rootfsDir, CliProvisioner.MARKER_ROOTFS_READY).writeText("extracted\n")
    File(rootfsDir, CliProvisioner.MARKER_CLI_READY).writeText("old_broken_run\n")
    File(rootfsDir, "usr/bin").mkdirs()
    listOf("git", "curl", "python3", "node", "npm").forEach {
      File(rootfsDir, "usr/bin/$it").writeText("#!/bin/sh\n")
    }
    val claudePkgBin = File(rootfsDir, "usr/local/lib/node_modules/@anthropic-ai/claude-code/bin").apply { mkdirs() }
    val stubFile = File(claudePkgBin, "claude.exe")
    stubFile.writeText("echo \"Error: claude native binary not installed.\" >&2\nexit 1\n")

    // Also simulate a legacy broken host-path symlink in /usr/local/bin/codex
    val localBinDir = File(rootfsDir, "root/projects/node_modules/.bin").apply { mkdirs() }
    val localCodexBin = File(localBinDir, "codex").apply { writeText("#!/usr/bin/env node\n") }
    val usrLocalBin = File(rootfsDir, "usr/local/bin").apply { mkdirs() }
    val legacyHostSymlink = File(usrLocalBin, "codex")
    runCatching {
      android.system.Os.symlink(localCodexBin.absolutePath, legacyHostSymlink.absolutePath)
    }

    val provisioner = CliProvisioner()
    assertTrue(provisioner.hasBrokenCliStub(rootfsDir))

    val executedCommands = mutableListOf<String>()
    val res =
      provisioner.provisionEnvironment(
        rootfsDir = rootfsDir,
        cacheDir = cache,
        hasProotBinaries = true,
        forceReinstall = false,
      ) { cmd, _, _, _ ->
        executedCommands.add(cmd)
        // Simulate verify script replacing stub with real ELF binary (>65KB) and codex vendor dir
        val elfPayload = ByteArray(70_000).also {
          it[0] = 0x7f
          it[1] = 'E'.code.toByte()
          it[2] = 'L'.code.toByte()
          it[3] = 'F'.code.toByte()
        }
        stubFile.writeBytes(elfPayload)
        File(rootfsDir, "usr/local/lib/node_modules/@openai/codex/bin").mkdirs()
        File(rootfsDir, "usr/local/lib/node_modules/@openai/codex-linux-arm64/vendor/aarch64-unknown-linux-musl/bin").mkdirs()
        CommandExecutionResult(
          command = cmd,
          exitCode = 0,
          stdout = "Verified claude: 2.1.337",
          stderr = "",
          durationMs = 10L,
          sandboxMode = SandboxConnectionState.CONNECTED,
        )
      }

    assertTrue(res.isSuccess)
    // Apt was skipped because apt tools were already present; only CLI install/repair ran
    assertEquals(1, executedCommands.size)
    val npmCmd = executedCommands[0]
    assertTrue(npmCmd.contains("--include=optional"))
    assertTrue(npmCmd.contains("--foreground-scripts"))
    assertTrue(npmCmd.contains("unset npm_config_omit npm_config_ignore_scripts"))
    assertTrue(npmCmd.contains(CliProvisioner.VERIFY_CLIS_SCRIPT_GUEST_PATH))

    val npmrc = File(rootfsDir, "etc/npmrc").readText()
    assertTrue(npmrc.contains("foreground-scripts=true"))
    assertTrue(npmrc.contains("ignore-scripts=false"))
    assertTrue(npmrc.contains("include=optional"))

    val verifyScript = File(rootfsDir, CliProvisioner.VERIFY_CLIS_SCRIPT_GUEST_PATH.removePrefix("/"))
    assertTrue(verifyScript.exists())
    assertTrue(verifyScript.canExecute())

    // Legacy host symlink must have been rewritten to guest path (no host tempFolder path)
    if (java.nio.file.Files.isSymbolicLink(legacyHostSymlink.toPath())) {
      val target = java.nio.file.Files.readSymbolicLink(legacyHostSymlink.toPath()).toString()
      assertEquals("/root/projects/node_modules/.bin/codex", target)
    }

    assertFalse(provisioner.hasBrokenCliStub(rootfsDir))
    assertTrue(provisioner.hasNativeCliBinariesOnDisk(rootfsDir))
  }

  @Test
  fun `cliProvisioner refuses to mark ready when npm exits nonzero with only claude stub`() = runTest {
    val files = tempFolder.newFolder("files_stub_fail")
    val cache = tempFolder.newFolder("cache_stub_fail")
    val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }

    File(rootfsDir, CliProvisioner.MARKER_ROOTFS_READY).writeText("extracted\n")
    File(rootfsDir, "usr/bin").mkdirs()
    listOf("git", "curl", "python3", "node", "npm").forEach {
      File(rootfsDir, "usr/bin/$it").writeText("#!/bin/sh\n")
    }

    val provisioner = CliProvisioner()
    val res =
      provisioner.provisionEnvironment(
        rootfsDir = rootfsDir,
        cacheDir = cache,
        hasProotBinaries = true,
        forceReinstall = false,
      ) { cmd, _, _, _ ->
        val claudePkgBin = File(rootfsDir, "usr/local/lib/node_modules/@anthropic-ai/claude-code/bin").apply { mkdirs() }
        File(claudePkgBin, "claude.exe").writeText("echo \"Error: claude native binary not installed.\" >&2\nexit 1\n")
        File(rootfsDir, "usr/local/bin").mkdirs()
        File(rootfsDir, "usr/local/bin/claude").writeText("stub symlink placeholder")
        CommandExecutionResult(
          command = cmd,
          exitCode = 1,
          stdout = "",
          stderr = "claude --version failed",
          durationMs = 10L,
          sandboxMode = SandboxConnectionState.CONNECTED,
        )
      }

    assertTrue(res.isFailure)
    assertFalse(File(rootfsDir, CliProvisioner.MARKER_CLI_READY).exists())
  }

  @Test
  fun `prootLinuxManager maps workspace paths to root projects and builds interactive PTY builder`() {
    val files = tempFolder.newFolder("files_pty")
    val cache = tempFolder.newFolder("cache_pty")
    val nativeLib = tempFolder.newFolder("native_pty")
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("loader")

    val rootfs = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfs, "bin").mkdirs()
    File(rootfs, "bin/bash").writeText("#!/bin/sh\n")
    File(rootfs, "usr/bin").mkdirs()
    File(rootfs, "usr/bin/python3").writeText("#!/bin/sh\n")

    val ctx = createTestContext(files, cache, nativeLib)
    val manager = ProotLinuxManager(ctx)

    // Mapping check
    assertEquals(
      "/root/projects/proj-api",
      manager.resolveGuestWorkingDir("/workspace/edge-gateway-ts", "proj-api"),
    )
    assertTrue(File(rootfs, "root/projects/proj-api").isDirectory)

    // Interactive PTY builder installs shellpilot-pty.py and configures PTY args + project env
    val pb =
      manager.buildInteractiveShellProcessBuilder(
        workingDir = "/workspace/edge-gateway-ts",
        projectId = "proj-api",
        cols = 96,
        rows = 32,
      )
    val ptyScript = File(rootfs, CliProvisioner.PTY_BRIDGE_SCRIPT_GUEST_PATH.removePrefix("/"))
    assertTrue(ptyScript.exists())
    assertTrue(ptyScript.canExecute())
    assertTrue(ptyScript.readText().contains("pty.openpty()"))

    val cmd = pb.command()
    assertTrue(cmd.contains("/root/projects/proj-api"))
    assertTrue(cmd.contains("/usr/bin/python3"))
    assertTrue(cmd.contains(CliProvisioner.PTY_BRIDGE_SCRIPT_GUEST_PATH))
    assertTrue(cmd.contains("/bin/bash"))
    assertTrue(cmd.contains("TERM=xterm-256color"))
    assertTrue(cmd.contains("COLUMNS=96"))
    assertTrue(cmd.contains("LINES=32"))
    assertTrue(cmd.any { it.startsWith("PATH=/root/projects/proj-api/node_modules/.bin:") })
    assertTrue(cmd.any { it.startsWith("NODE_PATH=/root/projects/proj-api/node_modules:") })
  }

  @Test
  fun `sandboxTerminalClient consumes PTY output with ANSI colors CR overwrite backspace and file refresh`() =
    runTest {
      val repo =
        com.shellpilot.app.data.local.LocalWorkspaceFileRepository(
          workspacesBaseDir = tempFolder.newFolder("pty_repo"),
          ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
        )
      val client =
        com.shellpilot.app.data.sandbox.SandboxTerminalClient(
          fileRepository = repo,
          simulatedChunkDelayMs = 0L,
        )
      try {
        // Simulate external Linux tool creating a file on disk inside /root/projects/<id>
        val diskRoot = repo.projectRootDir("proj-api")!!
        diskRoot.mkdirs()
        File(diskRoot, "generated_by_pty.txt").writeText("hello from ubuntu")

        client.consumePtyOutputChunk("\u001B[?25l\u001B]0;title\u0007\u001B[32mDownloading 50%\rDownloading 100%\u001B[0m\n", "proj-api")
        client.consumePtyOutputChunk("ab\u0008c", "proj-api")

        val lines = client.observeTerminalStream().value
        assertTrue(lines.any { it.text == "\u001B[32mDownloading 50%\rDownloading 100%\u001B[0m" || it.text == "Downloading 100%\u001B[0m" })
        assertTrue(lines.any { it.text == "ac" })

        repo.refreshFileTree("proj-api")
        val listed = repo.listDir("proj-api", ".").getOrThrow()
        assertTrue(listed.any { it.path == "generated_by_pty.txt" })
      } finally {
        client.close()
      }
    }

  @Test
  fun `localWorkspaceFileRepository prunes heavy dirs and migrates legacy workspace without overwriting`() =
    runTest {
      val legacyDir = tempFolder.newFolder("legacy_ws")
      val prootProjectsDir = tempFolder.newFolder("proot_projects_ws")

      // Legacy project files
      File(legacyDir, "proj-custom/src").mkdirs()
      File(legacyDir, "proj-custom/src/App.tsx").writeText("export const legacy = true;")
      File(legacyDir, "proj-custom/README.md").writeText("legacy readme")

      // Newer file already present inside PRoot projects dir must NOT be overwritten
      File(prootProjectsDir, "proj-custom").mkdirs()
      File(prootProjectsDir, "proj-custom/README.md").writeText("proot newer readme")

      // Heavy directories created by npm/git inside PRoot must be pruned from file tree
      File(prootProjectsDir, "proj-custom/node_modules/pkg").mkdirs()
      File(prootProjectsDir, "proj-custom/node_modules/pkg/index.js").writeText("heavy")
      File(prootProjectsDir, "proj-custom/.git/objects").mkdirs()
      File(prootProjectsDir, "proj-custom/.git/objects/pack").writeText("blob")

      val repo =
        com.shellpilot.app.data.local.LocalWorkspaceFileRepository(
          workspacesBaseDir = prootProjectsDir,
          ioDispatcher = kotlinx.coroutines.Dispatchers.Unconfined,
          legacyMigrationSourceDir = legacyDir,
        )
      repo.ensureProjectInitialized("proj-custom")

      // Migrated missing file, preserved existing PRoot file
      assertEquals("export const legacy = true;", repo.readFile("proj-custom", "src/App.tsx").getOrThrow())
      assertEquals("proot newer readme", repo.readFile("proj-custom", "README.md").getOrThrow())

      // node_modules and .git are excluded from file tree
      val tree = repo.listDir("proj-custom", ".").getOrThrow()
      assertFalse(tree.any { it.path.contains("node_modules") || it.path.contains(".git") })
      assertTrue(tree.any { it.path == "src/App.tsx" })
    }

  @Test
  fun `terminalPane renders PTY toggle and extra keys and dispatches raw input events`() {
    var toggledPty = false
    val rawInputs = mutableListOf<String>()
    val commands = mutableListOf<String>()
    var interrupted = false

    composeRule.setContent {
      ShellPilotTheme(darkTheme = true) {
        com.shellpilot.app.presentation.shell.components.TerminalPane(
          project =
            com.shellpilot.app.domain.model.ProjectContext(
              id = "proj-api",
              name = "edge-gateway-ts",
              branch = "main",
              sandboxImage = "ubuntu:24.04",
              remotePath = "/root/projects/proj-api",
            ),
          connectionState = SandboxConnectionState.SIMULATED,
          lastExitCode = 0,
          commandHistory = listOf("ls"),
          isCommandRunning = false,
          lines = emptyList(),
          onRunCommand = { commands.add(it) },
          onSendInterrupt = { interrupted = true },
          onClearTerminal = {},
          onOpenSandboxConfig = {},
          isPtyActive = true,
          onSendRawInput = { rawInputs.add(it) },
          onTogglePtySession = { toggledPty = true },
          prootEnvironment =
            ProotEnvironmentSnapshot(
              hasProotBinary = true,
              hasProotLoaderBinary = true,
              isRootfsReady = true,
              isCliProvisioned = true,
            ),
        )
      }
    }

    composeRule.onNodeWithTag("terminal_pty_toggle_button").assertIsDisplayed().performClick()
    assertTrue(toggledPty)

    composeRule.onNodeWithTag("terminal_extra_keys_row").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_key_esc").performClick()
    composeRule.onNodeWithTag("terminal_key_tab").performClick()
    composeRule.onNodeWithTag("terminal_key_eof").performClick()
    assertEquals(listOf("\u001B", "\t", "\u0004"), rawInputs)

    composeRule.onNodeWithTag("terminal_quick_claude").performScrollTo().performClick()
    assertTrue(commands.contains("claude"))

    composeRule.onNodeWithTag("terminal_ctrl_c_button").performScrollTo().performClick()
    assertTrue(interrupted)
  }
}
