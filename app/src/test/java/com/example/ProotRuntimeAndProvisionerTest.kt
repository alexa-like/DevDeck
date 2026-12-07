package com.example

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
import com.example.data.sandbox.CliProvisioner
import com.example.data.sandbox.ProotLinuxManager
import com.example.data.sandbox.TarGzExtractor
import com.example.domain.model.CommandExecutionResult
import com.example.domain.model.ProotDiagnosticReport
import com.example.domain.model.ProotEnvironmentSnapshot
import com.example.domain.model.ProotProvisionStage
import com.example.domain.model.ProotSetupProgress
import com.example.domain.model.SandboxConnectionState
import com.example.presentation.shell.components.LinuxRuntimeDiagnosticPane
import com.example.ui.theme.ShellPilotTheme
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
      assertTrue(File(rootfsDir, CliProvisioner.MARKER_ROOTFS_READY).exists())
      assertTrue(File(rootfsDir, CliProvisioner.MARKER_CLI_READY).exists())
      assertTrue(File(rootfsDir, "etc/resolv.conf").readText().contains("8.8.8.8"))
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
}
