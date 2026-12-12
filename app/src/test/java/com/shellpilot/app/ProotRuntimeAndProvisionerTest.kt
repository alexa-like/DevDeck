package com.shellpilot.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shellpilot.app.data.sandbox.UbuntuProvisioner
import com.shellpilot.app.data.sandbox.ProotLinuxManager
import com.shellpilot.app.data.sandbox.TarGzExtractor
import com.shellpilot.app.domain.model.CommandExecutionResult
import com.shellpilot.app.domain.model.ProotDiagnosticReport
import com.shellpilot.app.domain.model.ProotEnvironmentSnapshot
import com.shellpilot.app.domain.model.ProotPackageUpdateState
import com.shellpilot.app.domain.model.ProotProvisionStage
import com.shellpilot.app.domain.model.ProotSetupProgress
import com.shellpilot.app.domain.model.ProotSetupTarget
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.presentation.shell.components.LinuxRuntimeDiagnosticPane
import com.shellpilot.app.ui.theme.ShellPilotTheme
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

  private fun successfulAptOutput(command: String): String =
    when (command) {
      UbuntuProvisioner.APT_PRINT_URIS_COMMAND ->
        "'https://packages.example/curl.deb' curl.deb 1024 MD5Sum:abc"
      UbuntuProvisioner.APT_VERIFY_COMMAND ->
        listOf(
          "installed curl",
          "installed git",
          "installed ca-certificates",
          "installed build-essential",
          "installed python3",
          "installed python3-pip",
          "installed nodejs",
          "installed npm",
        ).joinToString("\n")
      else -> ""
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

  private fun checksumResponse(fileName: String, archive: ByteArray): MockResponse {
    val digest =
      MessageDigest.getInstance("SHA-256")
        .digest(archive)
        .joinToString(separator = "") { byte -> "%02x".format(byte) }
    return MockResponse()
      .setResponseCode(200)
      .setBody("$digest  $fileName\n")
  }

  private fun buildTruncatedTarGzWithValidHeader(): ByteArray {
    val source =
      buildTarGzBytes(
        listOf(Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493))
      )
    val rawTar = GZIPInputStream(ByteArrayInputStream(source)).use { it.readBytes() }
    val header = rawTar.copyOfRange(0, 512)

    fun writeOctal(value: Long, offset: Int, width: Int) {
      val bytes = value.toString(8).padStart(width - 1, '0').toByteArray(Charsets.US_ASCII)
      System.arraycopy(bytes, 0, header, offset, bytes.size)
      header[offset + width - 1] = 0
    }

    writeOctal(64, 124, 12)
    for (index in 148 until 156) header[index] = ' '.code.toByte()
    val checksum = header.sumOf { it.toInt() and 0xFF }
    val checksumBytes = checksum.toString(8).padStart(6, '0').toByteArray(Charsets.US_ASCII)
    System.arraycopy(checksumBytes, 0, header, 148, checksumBytes.size)
    header[154] = 0
    header[155] = ' '.code.toByte()

    val truncatedTar = ByteArrayOutputStream().apply {
      write(header)
      write("#!/".toByteArray())
    }
    return ByteArrayOutputStream().also { out ->
      GZIPOutputStream(out).use { it.write(truncatedTar.toByteArray()) }
    }.toByteArray()
  }

  private fun buildTarGzWithInvalidHeaderChecksum(): ByteArray {
    val source =
      buildTarGzBytes(
        listOf(Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493))
      )
    val rawTar = GZIPInputStream(ByteArrayInputStream(source)).use { it.readBytes() }
    rawTar[0] = 'x'.code.toByte()
    return ByteArrayOutputStream().also { out ->
      GZIPOutputStream(out).use { it.write(rawTar) }
    }.toByteArray()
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
    assertEquals(
      File(nativeLib, "libproot-loader.so").absolutePath.replace('\\', '/'),
      missingSnap.prootLoaderPath.replace('\\', '/'),
    )
    assertEquals(cache.absolutePath, missingSnap.prootTmpDirPath)

    // Create libproot.so & libproot-loader.so in nativeLibraryDir
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("elf-loader")

    val presentSnap = manager.refreshEnvironmentSnapshot()
    assertTrue(presentSnap.hasProotBinary)
    assertTrue(presentSnap.hasProotLoaderBinary)
    assertTrue(presentSnap.areNativeBinariesPresent)

    val rootfs = File(files, "ubuntu-rootfs")
    rootfs.deleteRecursively()
    assertTrue(runCatching { manager.buildProcessBuilder("uname -a", "/root/projects") }.isFailure)
    rootfs.mkdirs()
    File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfs, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }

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
  fun `tarGzExtractor rejects truncated payload even with valid header checksum`() {
    val dest = tempFolder.newFolder("rootfs_truncated")
    val truncated = buildTruncatedTarGzWithValidHeader()

    val failure =
      runCatching { TarGzExtractor.extract(ByteArrayInputStream(truncated), dest) }
        .exceptionOrNull()

    assertTrue(failure is IllegalStateException)
    assertTrue(failure?.message.orEmpty().contains("Truncated tar entry payload"))
  }

  @Test
  fun `tarGzExtractor rejects invalid header checksum`() {
    val dest = tempFolder.newFolder("rootfs_bad_checksum")
    val malformed = buildTarGzWithInvalidHeaderChecksum()

    val failure =
      runCatching { TarGzExtractor.extract(ByteArrayInputStream(malformed), dest) }
        .exceptionOrNull()

    assertTrue(failure is IllegalStateException)
    assertTrue(failure?.message.orEmpty().contains("Tar header checksum mismatch"))
  }

  @Test
  fun `apt plan parser reports only exact archive sizes and handles get output`() {
    val provisioner = UbuntuProvisioner()
    val plan =
      provisioner.parseAptDownloadPlan(
        """
        'https://packages.example/a.deb' a.deb 1024 MD5Sum:abc
        'https://packages.example/b.deb' b.deb 2048 MD5Sum:def
        Reading package lists...
        """.trimIndent()
      )

    assertEquals(3072L to 2, plan)
    assertEquals(1024L, provisioner.parseAptGetSizeBytes("Get:1 package a [1 kB]"))
    assertEquals(
      setOf("curl", "python3"),
      provisioner.parseVerifiedPackages("installed curl\ninstalled python3:arm64\nunpacked git"),
    )
    assertEquals(
      listOf("curl", "git"),
      provisioner.parseUpgradablePackages(
        "Listing... Done\ncurl/noble-updates 8.5 arm64 [upgradable from: 8.4]\ngit/noble-updates 2.43 arm64 [upgradable from: 2.42]"
      ),
    )
    assertTrue(UbuntuProvisioner.APT_UPDATE_COMMAND.contains("DPkg::Lock::Timeout=180"))
    assertTrue(UbuntuProvisioner.APT_DOWNLOAD_COMMAND.contains("--download-only"))
    assertTrue(UbuntuProvisioner.APT_CONFIGURE_COMMAND.contains("--no-download"))
    assertTrue(UbuntuProvisioner.APT_DOWNLOAD_UPGRADES_COMMAND.contains("upgrade"))
    assertTrue(UbuntuProvisioner.APT_DOWNLOAD_UPGRADES_COMMAND.contains("--download-only"))
    assertTrue(UbuntuProvisioner.APT_INSTALL_UPGRADES_COMMAND.contains("--no-download"))
    assertFalse(UbuntuProvisioner.APT_INSTALL_UPGRADES_COMMAND.contains("dist-upgrade"))
  }

  @Test
  fun `installed Ubuntu updates are checked estimated downloaded and verified through apt`() = runTest {
    val files = tempFolder.newFolder("files_ubuntu_updates")
    val rootfsDir = File(files, "ubuntu-rootfs")
    File(rootfsDir, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfsDir, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    val provisioner = UbuntuProvisioner()
    val commands = mutableListOf<String>()
    val runInProot: suspend (String, String, Long, (Boolean, String) -> Unit) -> CommandExecutionResult =
      { command, _, _, onLine ->
        commands += command
        val stdout =
          when (command) {
            UbuntuProvisioner.APT_LIST_UPGRADABLE_COMMAND ->
              "Listing... Done\ncurl/noble-updates 8.5 arm64 [upgradable from: 8.4]"
            UbuntuProvisioner.APT_PRINT_UPGRADES_COMMAND ->
              "'https://packages.example/curl.deb' curl.deb 2048 MD5Sum:abc"
            UbuntuProvisioner.APT_VERIFY_UPGRADES_COMMAND ->
              "Reading package lists...\nBuilding dependency tree...\nReading state information..."
            else -> ""
          }
        if (command == UbuntuProvisioner.APT_DOWNLOAD_UPGRADES_COMMAND) {
          onLine(false, "Get:1 package curl [2 kB]")
        }
        CommandExecutionResult(
          command = command,
          exitCode = 0,
          stdout = stdout,
          stderr = "",
          durationMs = 10L,
          sandboxMode = SandboxConnectionState.LOCAL_PROOT,
        )
      }

    val checked =
      provisioner.checkPackageUpdates(
        rootfsDir = rootfsDir,
        hasProotBinaries = true,
        runInProot = runInProot,
      )
    assertTrue(checked.isSuccess)
    assertEquals(listOf("curl"), checked.getOrThrow().packages)
    assertEquals(2048L, checked.getOrThrow().downloadBytes)
    assertEquals(1, checked.getOrThrow().archiveCount)
    assertEquals(
      listOf(
        UbuntuProvisioner.APT_UPDATE_COMMAND,
        UbuntuProvisioner.APT_LIST_UPGRADABLE_COMMAND,
        UbuntuProvisioner.APT_PRINT_UPGRADES_COMMAND,
      ),
      commands,
    )

    commands.clear()
    val updated =
      provisioner.updatePackages(
        rootfsDir = rootfsDir,
        hasProotBinaries = true,
        runInProot = runInProot,
      )
    assertTrue(updated.isSuccess)
    assertEquals(
      listOf(
        UbuntuProvisioner.APT_DOWNLOAD_UPGRADES_COMMAND,
        UbuntuProvisioner.APT_INSTALL_UPGRADES_COMMAND,
        UbuntuProvisioner.APT_VERIFY_UPGRADES_COMMAND,
      ),
      commands,
    )
    assertEquals(ProotProvisionStage.READY, provisioner.progress.value.stage)
    assertEquals("Ubuntu packages are up to date.", provisioner.progress.value.statusMessage)
  }

  @Test
  fun `ubuntu provisioning reports a busy apt lock without recommending lock deletion`() = runTest {
    val files = tempFolder.newFolder("files_apt_lock")
    val cache = tempFolder.newFolder("cache_apt_lock")
    val rootfsDir = File(files, "ubuntu-rootfs")
    File(rootfsDir, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfsDir, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    val provisioner = UbuntuProvisioner()

    val result =
      provisioner.provisionEnvironment(
        rootfsDir = rootfsDir,
        cacheDir = cache,
        hasProotBinaries = true,
      ) { command, _, _, _ ->
        CommandExecutionResult(
          command = command,
          exitCode = 100,
          stdout = "",
          stderr = "Could not get lock /var/lib/dpkg/lock-frontend.",
          durationMs = 10L,
          sandboxMode = SandboxConnectionState.CONNECTED,
        )
      }

    assertTrue(result.isFailure)
    assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Do not delete lock files"))
    assertEquals(ProotProvisionStage.ERROR, provisioner.progress.value.stage)
  }

  @Test
  fun `pause request waits for the current package step and resumes at a safe boundary`() = runBlocking {
    val files = tempFolder.newFolder("files_apt_pause")
    val cache = tempFolder.newFolder("cache_apt_pause")
    val rootfsDir = File(files, "ubuntu-rootfs")
    File(rootfsDir, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfsDir, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    val updateStarted = CompletableDeferred<Unit>()
    val finishUpdate = CompletableDeferred<Unit>()
    val provisioner = UbuntuProvisioner()

    val setup =
      async {
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
        ) { command, _, _, _ ->
          if (command == UbuntuProvisioner.APT_UPDATE_COMMAND) {
            updateStarted.complete(Unit)
            finishUpdate.await()
          }
          CommandExecutionResult(
            command = command,
            exitCode = 0,
            stdout = successfulAptOutput(command),
            stderr = "",
            durationMs = 10L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }
      }

    withTimeout(5_000L) { updateStarted.await() }
    provisioner.pauseSetup()
    finishUpdate.complete(Unit)
    withTimeout(5_000L) {
      while (!provisioner.progress.value.isPaused) delay(10L)
    }
    assertEquals(ProotProvisionStage.PAUSED, provisioner.progress.value.stage)
    provisioner.resumeSetup()

    assertTrue(withTimeout(5_000L) { setup.await() }.isSuccess)
    assertEquals(ProotProvisionStage.READY, provisioner.progress.value.stage)
  }

  @Test
  fun `ubuntuProvisioner downloads rootfs and installs general developer tools`() = runTest {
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
    server.enqueue(checksumResponse("ubuntu-base-24.04-arm64.tar.gz", rootfsTarGz))
    server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(rootfsTarGz)))
    server.start()

    try {
      val provisioner =
        UbuntuProvisioner(rootfsUrls = listOf(server.url("/ubuntu-base-24.04-arm64.tar.gz").toString()))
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
          when (cmd) {
            UbuntuProvisioner.APT_PRINT_URIS_COMMAND ->
              onLine(false, "'https://packages.example/curl.deb' curl.deb 1024 MD5Sum:abc")
            UbuntuProvisioner.APT_DOWNLOAD_COMMAND -> onLine(false, "Get:1 package curl [1 kB]")
          }
          CommandExecutionResult(
            command = cmd,
            exitCode = 0,
            stdout =
              when (cmd) {
                UbuntuProvisioner.APT_PRINT_URIS_COMMAND ->
                  "'https://packages.example/curl.deb' curl.deb 1024 MD5Sum:abc"
                UbuntuProvisioner.APT_VERIFY_COMMAND ->
                  listOf(
                  "installed curl",
                  "installed git",
                  "installed ca-certificates",
                  "installed build-essential",
                  "installed python3",
                  "installed python3-pip",
                  "installed nodejs",
                  "installed npm",
                ).joinToString("\n")
                else -> ""
              },
            stderr = "",
            durationMs = 10L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(res.isSuccess)
      assertEquals(5, executedCommands.size)
      assertEquals(
        listOf(
          UbuntuProvisioner.APT_UPDATE_COMMAND,
          UbuntuProvisioner.APT_PRINT_URIS_COMMAND,
          UbuntuProvisioner.APT_DOWNLOAD_COMMAND,
          UbuntuProvisioner.APT_CONFIGURE_COMMAND,
          UbuntuProvisioner.APT_VERIFY_COMMAND,
        ),
        executedCommands.map { it.substringAfter("::") },
      )
      assertTrue(executedCommands.all { it.contains("DPkg::Lock::Timeout=180") || it.contains("dpkg-query") })
      assertTrue(File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
      assertTrue(File(rootfsDir, "etc/resolv.conf").readText().contains("8.8.8.8"))
      assertTrue(File(rootfsDir, "etc/apt/apt.conf.d/99proot").exists())
      assertTrue(File(rootfsDir, "etc/dpkg/dpkg.cfg.d/01_nodoc").exists())
      assertTrue(File(rootfsDir, "usr/sbin/policy-rc.d").exists())
      assertFalse(File(rootfsDir, "usr/local/share/shellpilot-verify-clis.cjs").exists())
      assertFalse(executedCommands.any { it.contains("@anthropic-ai/claude-code") || it.contains("@openai/codex") })
      assertTrue(File(rootfsDir, "root/projects").exists())

      val snap = manager.refreshEnvironmentSnapshot()
      assertTrue(snap.isRootfsReady)
      assertEquals(ProotProvisionStage.READY, manager.setupProgress.value.stage)
      assertEquals(1.0f, manager.setupProgress.value.progressFraction, 0.001f)
      assertEquals(1024L, manager.setupProgress.value.packageDownloadBytes)
      assertEquals(1, manager.setupProgress.value.packageArchiveCount)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `ubuntuProvisioner resumes a matching partial download and verifies checksum`() = runTest {
    val files = tempFolder.newFolder("files_resume_download")
    val cache = tempFolder.newFolder("cache_resume_download")
    val rootfsDir = File(files, "ubuntu-rootfs")
    val archive =
      buildTarGzBytes(
        listOf(
          Triple("bin/", ByteArray(0), 493),
          Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493),
          Triple("usr/bin/", ByteArray(0), 493),
          Triple("usr/bin/apt-get", "#!/bin/sh\n".toByteArray(), 493),
        )
      )
    val archiveUrl = "ubuntu-base-24.04-arm64.tar.gz"
    val resumeOffset = archive.size / 2
    val partialFile = File(cache, "$archiveUrl.part").apply {
      parentFile?.mkdirs()
      writeBytes(archive.copyOfRange(0, resumeOffset))
    }
    val digest =
      MessageDigest.getInstance("SHA-256")
        .digest(archive)
        .joinToString(separator = "") { byte -> "%02x".format(byte) }
    val server = MockWebServer()
    server.enqueue(checksumResponse(archiveUrl, archive))
    server.enqueue(
      MockResponse()
        .setResponseCode(206)
        .setHeader("ETag", "\"rootfs-v1\"")
        .setHeader("Content-Range", "bytes $resumeOffset-${archive.lastIndex}/${archive.size}")
        .setBody(okio.Buffer().write(archive, resumeOffset, archive.size - resumeOffset))
    )
    server.start()

    try {
      File(cache, "$archiveUrl.part.properties").outputStream().use { output ->
        Properties().apply {
          setProperty("url", server.url("/$archiveUrl").toString())
          setProperty("sha256", digest)
          setProperty("etag", "\"rootfs-v1\"")
        }.store(output, null)
      }
      val provisioner = UbuntuProvisioner(rootfsUrls = listOf(server.url("/$archiveUrl").toString()))
      val result =
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
          forceReinstall = true,
        ) { command, _, _, _ ->
          CommandExecutionResult(
            command = command,
            exitCode = 0,
            stdout = successfulAptOutput(command),
            stderr = "",
            durationMs = 1L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(result.isSuccess)
      server.takeRequest()
      val downloadRequest = server.takeRequest()
      assertEquals("bytes=$resumeOffset-", downloadRequest.getHeader("Range"))
      assertEquals("\"rootfs-v1\"", downloadRequest.getHeader("If-Range"))
      assertFalse(partialFile.exists())
      assertTrue(File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `ubuntuProvisioner rejects checksum mismatch without replacing current rootfs`() = runTest {
    val files = tempFolder.newFolder("files_checksum_mismatch")
    val cache = tempFolder.newFolder("cache_checksum_mismatch")
    val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).writeText("existing-ready\n")
    File(rootfsDir, "existing-runtime-file").writeText("preserve")
    val archive =
      buildTarGzBytes(
        listOf(
          Triple("bin/", ByteArray(0), 493),
          Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493),
          Triple("usr/bin/", ByteArray(0), 493),
          Triple("usr/bin/apt-get", "#!/bin/sh\n".toByteArray(), 493),
        )
      )
    val archiveName = "ubuntu-base.tar.gz"
    val server = MockWebServer()
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("${"0".repeat(64)}  $archiveName\n")
    )
    server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(archive)))
    server.start()

    try {
      val provisioner =
        UbuntuProvisioner(rootfsUrls = listOf(server.url("/$archiveName").toString()))
      val result =
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
          forceReinstall = true,
        ) { command, _, _, _ ->
          CommandExecutionResult(
            command = command,
            exitCode = 0,
            stdout = "",
            stderr = "",
            durationMs = 1L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(result.isFailure)
      assertTrue(File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
      assertEquals("preserve", File(rootfsDir, "existing-runtime-file").readText())
      assertFalse(File(files, "ubuntu-rootfs.provisioning").exists())
      assertFalse(File(cache, "ubuntu-base-24.04-arm64.tar.gz.part").exists())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `force reinstall replaces rootfs while preserving project files`() = runTest {
    val files = tempFolder.newFolder("files_force_reinstall")
    val cache = tempFolder.newFolder("cache_force_reinstall")
    val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).writeText("old\n")
    File(rootfsDir, "old-rootfs-file").writeText("remove this")
    File(rootfsDir, "root/projects/proj-api/README.md").apply {
      parentFile?.mkdirs()
      writeText("keep this project")
    }

    val archive =
      buildTarGzBytes(
        listOf(
          Triple("bin/", ByteArray(0), 493),
          Triple("bin/sh", "#!/bin/sh\n".toByteArray(), 493),
          Triple("usr/bin/", ByteArray(0), 493),
          Triple("usr/bin/apt-get", "#!/bin/sh\n".toByteArray(), 493),
        )
      )
    val server = MockWebServer()
    server.enqueue(checksumResponse("ubuntu-base.tar.gz", archive))
    server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(archive)))
    server.start()

    try {
      val provisioner =
        UbuntuProvisioner(rootfsUrls = listOf(server.url("/ubuntu-base.tar.gz").toString()))
      val result =
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
          forceReinstall = true,
        ) { command, _, _, _ ->
          CommandExecutionResult(
            command = command,
            exitCode = 0,
            stdout = successfulAptOutput(command),
            stderr = "",
            durationMs = 1L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(result.isSuccess)
      assertTrue(File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
      assertFalse(File(rootfsDir, "old-rootfs-file").exists())
      assertEquals("keep this project", File(rootfsDir, "root/projects/proj-api/README.md").readText())
      assertFalse(File(files, "ubuntu-rootfs.previous").exists())
      assertFalse(File(files, "ubuntu-rootfs.provisioning").exists())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `failed rootfs reinstall keeps existing runtime and removes staging directory`() = runTest {
    val files = tempFolder.newFolder("files_failed_reinstall")
    val cache = tempFolder.newFolder("cache_failed_reinstall")
    val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).writeText("old-ready\n")
    File(rootfsDir, "old-rootfs-file").writeText("keep old runtime")

    val server = MockWebServer()
    server.enqueue(checksumResponse("broken.tar.gz", "not a gzip archive".toByteArray()))
    server.enqueue(MockResponse().setResponseCode(200).setBody("not a gzip archive"))
    server.start()

    try {
      val provisioner =
        UbuntuProvisioner(rootfsUrls = listOf(server.url("/broken.tar.gz").toString()))
      val result =
        provisioner.provisionEnvironment(
          rootfsDir = rootfsDir,
          cacheDir = cache,
          hasProotBinaries = true,
          forceReinstall = true,
        ) { command, _, _, _ ->
          CommandExecutionResult(
            command = command,
            exitCode = 0,
            stdout = "",
            stderr = "",
            durationMs = 1L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(result.isFailure)
      assertTrue(File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
      assertEquals("keep old runtime", File(rootfsDir, "old-rootfs-file").readText())
      assertFalse(File(files, "ubuntu-rootfs.provisioning").exists())
      assertFalse(File(cache, "ubuntu-base-24.04-arm64.tar.gz").exists())
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `proot manager restores interrupted rootfs swap before initializing directories`() {
    val files = tempFolder.newFolder("files_swap_recovery")
    val cache = tempFolder.newFolder("cache_swap_recovery")
    val nativeLib = tempFolder.newFolder("native_swap_recovery")
    val backupDir = File(files, "ubuntu-rootfs.previous").apply { mkdirs() }
    File(backupDir, UbuntuProvisioner.MARKER_ROOTFS_READY).writeText("previous ready\n")
    File(backupDir, "bin/sh").apply {
      parentFile?.mkdirs()
      writeText("#!/bin/sh\n")
    }
    File(backupDir, "root/projects/proj-api/README.md").apply {
      parentFile?.mkdirs()
      writeText("backup project version")
    }
    File(files, "ubuntu-rootfs/root/projects/proj-api/README.md").apply {
      parentFile?.mkdirs()
      writeText("preserve this additional project version")
    }
    File(files, "ubuntu-rootfs/root/projects/proj-api/src/main.kt").apply {
      parentFile?.mkdirs()
      writeText("preserve new file")
    }
    File(files, "ubuntu-rootfs.provisioning/incomplete").apply {
      parentFile?.mkdirs()
      writeText("partial rootfs")
    }

    ProotLinuxManager(createTestContext(files, cache, nativeLib), UbuntuProvisioner())

    val restoredRootfs = File(files, "ubuntu-rootfs")
    assertTrue(File(restoredRootfs, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
    assertTrue(File(restoredRootfs, "bin/sh").exists())
    assertEquals(
      "backup project version",
      File(restoredRootfs, "root/projects/proj-api/README.md").readText(),
    )
    assertEquals(
      "preserve new file",
      File(restoredRootfs, "root/projects/proj-api/src/main.kt").readText(),
    )
    assertFalse(backupDir.exists())
    assertFalse(File(files, "ubuntu-rootfs.provisioning").exists())
  }

  @Test
  fun `proot manager does not trust ready marker without required rootfs files`() {
    val files = tempFolder.newFolder("files_marker_only_rootfs")
    val cache = tempFolder.newFolder("cache_marker_only_rootfs")
    val nativeLib = tempFolder.newFolder("native_marker_only_rootfs")
    File(File(files, "ubuntu-rootfs"), UbuntuProvisioner.MARKER_ROOTFS_READY).apply {
      parentFile?.mkdirs()
      writeText("ready\n")
    }

    val manager = ProotLinuxManager(createTestContext(files, cache, nativeLib))

    assertFalse(manager.isRootfsReady())
  }

  @Test
  fun `ubuntu baseline replaces dangling resolv conf symlink`() {
    val rootfs = tempFolder.newFolder("rootfs_dangling_resolv")
    val resolv = File(rootfs, "etc/resolv.conf").apply { parentFile?.mkdirs() }
    val createdSymlink =
      runCatching {
        java.nio.file.Files.createSymbolicLink(
          resolv.toPath(),
          java.nio.file.Paths.get("missing-resolv-target"),
        )
      }.isSuccess

    UbuntuProvisioner().ensureRootfsBaselineConfig(rootfs)

    assertTrue(resolv.isFile)
    if (createdSymlink) assertFalse(java.nio.file.Files.isSymbolicLink(resolv.toPath()))
    assertTrue(resolv.readText().contains("nameserver 8.8.8.8"))
  }

  @Test
  fun `ubuntu baseline replaces loopback resolv conf and writes resilient npmrc`() {
    val rootfs = tempFolder.newFolder("rootfs_loopback_resolv")
    val resolv = File(rootfs, "etc/resolv.conf").apply {
      parentFile?.mkdirs()
      writeText("# systemd stub\nnameserver 127.0.0.53\noptions edns0 trust-ad\n")
    }

    UbuntuProvisioner().ensureRootfsBaselineConfig(rootfs, repairNpmPermissions = false)

    val resolvText = resolv.readText()
    assertTrue(resolvText.contains("nameserver 8.8.8.8"))
    assertTrue(resolvText.contains("nameserver 1.1.1.1"))
    assertFalse(resolvText.contains("127.0.0.53"))

    val npmrcText = File(rootfs, "root/.npmrc").readText()
    assertTrue(npmrcText.contains("prefix=/root/.npm-global"))
    assertTrue(npmrcText.contains("fetch-retries=3"))
    assertTrue(npmrcText.contains("fetch-timeout=30000"))
    assertTrue(npmrcText.contains("maxsockets=4"))
    assertTrue(npmrcText.contains("audit=false"))
  }

  @Test
  fun `default runtime diagnostic checks general developer tools only`() {
    val command = ProotDiagnosticReport.DEFAULT_DIAGNOSTIC_COMMAND
    assertTrue(command.contains("node -v"))
    assertTrue(command.contains("python3 --version"))
    assertFalse(command.contains("claude"))
    assertFalse(command.contains("codex"))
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
      .performScrollToNode(hasTestTag("ubuntu_provisioner_card"))
    composeRule.onNodeWithTag("install_ubuntu_button").performScrollTo().performClick()
    assertTrue(provisionedClicked)

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("proot_diagnostic_card"))
    composeRule.onNodeWithTag("run_runtime_diagnostic_button").performScrollTo().performClick()
    assertTrue(diagnosticClicked)
  }

  @Test
  fun `installed Ubuntu exposes explicit update check and install actions`() {
    var checkClicked = false
    var updateClicked = false
    composeRule.setContent {
      ShellPilotTheme {
        LinuxRuntimeDiagnosticPane(
          environment = ProotEnvironmentSnapshot(isRootfsReady = true),
          setupProgress =
            ProotSetupProgress(
              stage = ProotProvisionStage.READY,
              progressFraction = 1f,
              statusMessage = "Ubuntu ready.",
            ),
          packageUpdateState =
            ProotPackageUpdateState(
              packages = listOf("curl", "git"),
              downloadBytes = 1024L * 1024L,
              archiveCount = 2,
              checkedAtMs = 1L,
            ),
          diagnosticReport = ProotDiagnosticReport(),
          onRefreshEnvironment = {},
          onStartProvisioning = {},
          onCheckPackageUpdates = { checkClicked = true },
          onUpdatePackages = { updateClicked = true },
          onRunDiagnostic = {},
        )
      }
    }

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("ubuntu_provisioner_card"))
    composeRule.onNodeWithTag("ubuntu_update_status").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("2 package updates available.").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("ubuntu_update_package_list").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Ubuntu already installed").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("check_ubuntu_updates_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("install_ubuntu_updates_button").performScrollTo().performClick()
    assertTrue(checkClicked)
    assertTrue(updateClicked)
  }

  @Test
  fun `runtimeDiagnosticPane exposes safe pause and resume controls while provisioning`() {
    var pauseClicked = false
    var resumeClicked = false
    val currentProgress = mutableStateOf(ProotSetupProgress(isRunning = true))

    composeRule.setContent {
      ShellPilotTheme {
        LinuxRuntimeDiagnosticPane(
          environment = ProotEnvironmentSnapshot(isRootfsReady = false),
          setupProgress = currentProgress.value,
          diagnosticReport = ProotDiagnosticReport(),
          onRefreshEnvironment = {},
          onStartProvisioning = {},
          onPauseSetup = { pauseClicked = true },
          onResumeSetup = { resumeClicked = true },
          onRunDiagnostic = {},
        )
      }
    }

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("ubuntu_provisioner_card"))
    composeRule.onNodeWithTag("pause_resume_proot_setup_button").performScrollTo().performClick()
    assertTrue(pauseClicked)

    composeRule.runOnUiThread {
      currentProgress.value =
        currentProgress.value.copy(stage = ProotProvisionStage.PAUSED, isPaused = true)
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Resume").performScrollTo().performClick()
    assertTrue(resumeClicked)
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
  fun `ubuntuProvisioner resolves latest rootfs dynamically from index before downloading`() = runTest {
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
    server.enqueue(checksumResponse("ubuntu-base-24.04.5-base-arm64.tar.gz", rootfsTarGz))
    server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(rootfsTarGz)))
    server.start()

    try {
      val indexUrl = server.url("/ubuntu-base/releases/noble/release/").toString()
      val provisioner = UbuntuProvisioner()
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
            stdout = successfulAptOutput(cmd),
            stderr = "",
            durationMs = 5L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }

      assertTrue(res.isSuccess)
      assertEquals("/ubuntu-base/releases/noble/release/", server.takeRequest().path)
      assertEquals("/ubuntu-base/releases/noble/release/SHA256SUMS", server.takeRequest().path)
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
  fun `ubuntu provisioning does not depend on separately installed AI CLIs`() = runTest {
    val files = tempFolder.newFolder("files_no_ai_cli_dependency")
    val cache = tempFolder.newFolder("cache_no_ai_cli_dependency")
    val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfsDir, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfsDir, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    listOf("git", "curl", "python3", "node", "npm").forEach {
      File(rootfsDir, "usr/bin/$it").writeText("#!/bin/sh\n")
    }
    File(rootfsDir, "usr/local/bin/claude").apply { parentFile?.mkdirs(); writeText("user-installed CLI") }
    File(rootfsDir, "usr/local/bin/codex").writeText("user-installed CLI")

    val executedCommands = mutableListOf<String>()
    val result =
      UbuntuProvisioner().provisionEnvironment(
        rootfsDir = rootfsDir,
        cacheDir = cache,
        hasProotBinaries = true,
      ) { command, _, _, _ ->
        executedCommands += command
        CommandExecutionResult(
          command = command,
          exitCode = 0,
          stdout = "ok",
          stderr = "",
          durationMs = 1L,
          sandboxMode = SandboxConnectionState.CONNECTED,
        )
      }

    assertTrue(result.isSuccess)
    assertTrue(executedCommands.isEmpty())
    assertEquals("user-installed CLI", File(rootfsDir, "usr/local/bin/claude").readText())
    assertEquals("user-installed CLI", File(rootfsDir, "usr/local/bin/codex").readText())
    assertFalse(File(rootfsDir, "usr/local/share/shellpilot-verify-clis.cjs").exists())
  }

  @Test
  fun `prootLinuxManager maps workspace paths to root projects and builds interactive PTY builder`() {
    val files = tempFolder.newFolder("files_pty")
    val cache = tempFolder.newFolder("cache_pty")
    val nativeLib = tempFolder.newFolder("native_pty")
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("loader")

    val rootfs = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfs, "bin/bash").writeText("#!/bin/sh\n")
    File(rootfs, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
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
    val ptyScript = File(rootfs, UbuntuProvisioner.PTY_BRIDGE_SCRIPT_GUEST_PATH.removePrefix("/"))
    assertTrue(ptyScript.exists())
    assertTrue(ptyScript.canExecute())
    assertTrue(ptyScript.readText().contains("pty.openpty()"))

    val cmd = pb.command()
    assertTrue(cmd.contains("/root/projects/proj-api"))
    assertTrue(cmd.contains("/usr/bin/python3"))
    assertTrue(cmd.contains(UbuntuProvisioner.PTY_BRIDGE_SCRIPT_GUEST_PATH))
    assertTrue(cmd.contains("/bin/bash"))
    assertTrue(cmd.contains("TERM=xterm-256color"))
    assertTrue(cmd.contains("COLUMNS=96"))
    assertTrue(cmd.contains("LINES=32"))
    assertTrue(cmd.any { it.startsWith("PATH=/root/projects/proj-api/node_modules/.bin:") })
    assertTrue(cmd.any { it.startsWith("NODE_PATH=/root/projects/proj-api/node_modules:") })
    assertTrue(cmd.contains("npm_config_prefix=/root/.npm-global"))
    assertTrue(cmd.contains("npm_config_cache=/root/.npm"))
    assertTrue(cmd.contains("npm_config_userconfig=/root/.npmrc"))
    assertTrue(File(rootfs, "root/.npm/_logs").isDirectory)
    assertTrue(File(rootfs, "root/.npm-global/bin").isDirectory)
    assertTrue(File(rootfs, "root/.npm-global/lib/node_modules").isDirectory)
    assertTrue(File(rootfs, "root/.npmrc").readText().contains("prefix=/root/.npm-global"))
    assertTrue(File(rootfs, "etc/npmrc").readText().contains("prefix=/root/.npm-global"))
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
        )
      try {
        // Simulate external Linux tool creating a file on disk inside /root/projects/<id>
        val diskRoot = repo.projectRootDir("proj-api")!!
        diskRoot.mkdirs()
        File(diskRoot, "generated_by_pty.txt").writeText("hello from ubuntu")

        client.consumePtyOutputChunk("\u001B[?25l\u001B]0;title\u0007\u001B[32mDownloading 50%\rDownloading 100%\u001B[0m\n", "proj-api")
        client.consumePtyOutputChunk("ab\u0008c", "proj-api")

        val lines = client.observeTerminalStream().value
        assertTrue(
          lines.any {
            it.text == "\u001B[32mDownloading 50%\rDownloading 100%\u001B[0m" ||
              it.text == "Downloading 100%\u001B[0m" ||
              it.text == "\u001B[32mDownloading 100%\u001B[0m"
          }
        )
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
  fun `terminalPane renders compact extra keys and dispatches raw input events`() {
    val rawInputs = mutableListOf<String>()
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
          commandHistory = listOf("ls"),
          lines = emptyList(),
          onRunCommand = {},
          onSendInterrupt = { interrupted = true },
          isPtyActive = true,
          onSendRawInput = { rawInputs.add(it) },
          prootEnvironment =
            ProotEnvironmentSnapshot(
              hasProotBinary = true,
              hasProotLoaderBinary = true,
              isRootfsReady = true,
            ),
        )
      }
    }

    composeRule.onNodeWithTag("terminal_viewport").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_welcome_title").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_welcome_subtitle").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_extra_keys_container").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_extra_keys_row").assertIsDisplayed()
    composeRule.onAllNodesWithTag("sandbox_status_button").assertCountEquals(0)
    composeRule.onAllNodesWithTag("terminal_runtime_diagnostic_button").assertCountEquals(0)
    composeRule.onNodeWithTag("terminal_pty_toggle_button").assertDoesNotExist()
    composeRule.onNodeWithTag("terminal_copy_button").assertDoesNotExist()
    composeRule.onNodeWithTag("terminal_clear_button").assertDoesNotExist()
    composeRule.onNodeWithTag("terminal_quick_pwd").assertDoesNotExist()
    composeRule.onNodeWithTag("terminal_ctrl_c_button").assertDoesNotExist()
    composeRule.onNodeWithTag("terminal_key_esc").performClick()
    composeRule.onNodeWithTag("terminal_key_tab").performClick()
    composeRule.onNodeWithTag("terminal_key_eof").performClick()
    assertEquals(listOf("\u001B", "\t", "\u0004"), rawInputs)

    composeRule.onNodeWithTag("terminal_key_ctrl").performClick()
    composeRule.onNodeWithTag("terminal_inline_input").performTextInput("c")
    assertTrue(interrupted)
  }

  @Test
  fun `terminalPane runs commands from the inline prompt and starts PTY when tapped`() {
    val commands = mutableListOf<String>()
    var toggledPty = false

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
          commandHistory = emptyList(),
          lines = emptyList(),
          onRunCommand = { commands.add(it) },
          onSendInterrupt = {},
          prootEnvironment =
            ProotEnvironmentSnapshot(
              hasProotBinary = true,
              hasProotLoaderBinary = true,
              isRootfsReady = true,
            ),
          onTogglePtySession = { toggledPty = true },
        )
      }
    }

    composeRule.onNodeWithTag("terminal_welcome_title").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_welcome_subtitle").assertIsDisplayed()
    composeRule.onNodeWithTag("terminal_inline_input").performTextInput("pwd")
    composeRule.onNodeWithTag("terminal_inline_input").performImeAction()
    assertEquals(listOf("pwd"), commands)

    composeRule.onNodeWithTag("terminal_viewport").performClick()
    assertTrue(toggledPty)
  }

  @Test
  fun `installUbuntuBase provisions Ubuntu rootfs independently without installing apt packages`() =
    runTest {
      val files = tempFolder.newFolder("files_ubuntu_only")
      val cache = tempFolder.newFolder("cache_ubuntu_only")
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
      server.enqueue(checksumResponse("ubuntu-base.tar.gz", rootfsTarGz))
      server.enqueue(MockResponse().setResponseCode(200).setBody(okio.Buffer().write(rootfsTarGz)))
      server.start()

      try {
        val provisioner =
          UbuntuProvisioner(rootfsUrls = listOf(server.url("/ubuntu-base.tar.gz").toString()))
        val observedStatuses = mutableListOf<String>()
        val collectJob =
          launch {
            provisioner.progress.collect { observedStatuses += it.statusMessage }
          }
        val commands = mutableListOf<String>()

        val result =
          provisioner.installUbuntuBase(
            rootfsDir = rootfsDir,
            cacheDir = cache,
            hasProotBinaries = true,
            forceReinstall = true,
          ) { cmd, _, _, _ ->
            commands += cmd
            CommandExecutionResult(
              command = cmd,
              exitCode = 0,
              stdout = "aarch64",
              stderr = "",
              durationMs = 2L,
              sandboxMode = SandboxConnectionState.CONNECTED,
            )
          }
        collectJob.cancel()

        assertTrue(result.isSuccess)
        assertEquals(listOf("uname -m"), commands)
        assertTrue(File(rootfsDir, "dev/shm").isDirectory)
        assertTrue(File(rootfsDir, UbuntuProvisioner.MARKER_ROOTFS_READY).exists())
        assertEquals(ProotSetupTarget.UBUNTU, provisioner.progress.value.activeTarget)
        assertEquals(ProotProvisionStage.READY, provisioner.progress.value.stage)
        assertEquals("Install complete", provisioner.progress.value.statusMessage)
      } finally {
        server.shutdown()
      }
    }

  @Test
  fun `installDeveloperPackages emits clean package messages and checks tool versions`() =
    runTest {
      val files = tempFolder.newFolder("files_packages_only")
      val rootfsDir = File(files, "ubuntu-rootfs").apply { mkdirs() }
      File(rootfsDir, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
      File(rootfsDir, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }

      val provisioner = UbuntuProvisioner()
      val statusHistory = java.util.Collections.synchronizedList(mutableListOf<String>())
      val collectJob =
        launch(kotlinx.coroutines.Dispatchers.Unconfined) {
          provisioner.progress.collect { statusHistory += it.statusMessage }
        }
      val executedCommands = mutableListOf<String>()

      val result =
        provisioner.installDeveloperPackages(
          rootfsDir = rootfsDir,
          hasProotBinaries = true,
          forceReinstall = false,
        ) { cmd, _, _, onLine ->
          executedCommands += cmd
          when (cmd) {
            UbuntuProvisioner.APT_DOWNLOAD_COMMAND -> {
              onLine(false, "Get:1 http://ports.ubuntu.com noble/main arm64 nodejs arm64 [30.0 MB]")
              onLine(false, "Get:2 http://ports.ubuntu.com noble/main arm64 python3 arm64 [5.0 MB]")
            }
            UbuntuProvisioner.APT_CONFIGURE_COMMAND -> {
              onLine(false, "Unpacking nodejs (20.11.0-1) ...")
              onLine(false, "Setting up nodejs (20.11.0-1) ...")
              onLine(false, "Unpacking python3 (3.12.3-0ubuntu2) ...")
              onLine(false, "Setting up python3 (3.12.3-0ubuntu2) ...")
            }
            UbuntuProvisioner.TOOL_VERSION_CHECK_COMMAND -> {
              onLine(false, "v20.11.0")
              onLine(false, "10.2.4")
              onLine(false, "Python 3.12.3")
              onLine(false, "git version 2.43.0")
            }
          }
          CommandExecutionResult(
            command = cmd,
            exitCode = 0,
            stdout =
              if (cmd == UbuntuProvisioner.TOOL_VERSION_CHECK_COMMAND) "v20.11.0\n10.2.4\nPython 3.12.3\ngit version 2.43.0"
              else successfulAptOutput(cmd),
            stderr = "",
            durationMs = 5L,
            sandboxMode = SandboxConnectionState.CONNECTED,
          )
        }
      collectJob.cancel()

      assertTrue(result.isSuccess)
      assertTrue(executedCommands.contains(UbuntuProvisioner.APT_UPDATE_COMMAND))
      assertTrue(executedCommands.contains(UbuntuProvisioner.APT_CONFIGURE_COMMAND))
      assertTrue(executedCommands.contains(UbuntuProvisioner.TOOL_VERSION_CHECK_COMMAND))
      assertTrue(statusHistory.any { it.contains("Downloading Node.js") })
      assertTrue(statusHistory.contains("Installing Node.js..."))
      assertTrue(statusHistory.contains("Setting up Node.js..."))
      assertTrue(statusHistory.contains("Installing Python 3..."))
      assertTrue(statusHistory.contains("Setting up Python 3..."))
      assertTrue(statusHistory.any { it.startsWith("Checking Node.js version") })
      assertTrue(statusHistory.any { it.startsWith("Checking Python 3 version") })
      assertEquals(ProotSetupTarget.PACKAGES, provisioner.progress.value.activeTarget)
      assertEquals("Install complete", provisioner.progress.value.statusMessage)
    }

  @Test
  fun `apt commands safely repair interrupted dpkg without deleting lock files`() {
    listOf(
      UbuntuProvisioner.APT_UPDATE_COMMAND,
      UbuntuProvisioner.APT_PRINT_URIS_COMMAND,
      UbuntuProvisioner.APT_DOWNLOAD_COMMAND,
      UbuntuProvisioner.APT_CONFIGURE_COMMAND,
    ).forEach { command ->
      assertTrue(command.contains("dpkg --configure -a --force-confdef --force-confold"))
      assertTrue(command.contains("DPkg::Lock::Timeout=180"))
      assertFalse(command.contains("rm -f /var/lib/dpkg/lock"))
    }
  }

  @Test
  fun `prootLinuxManager snapshot tracks individual dev packages cleanly`() {
    val files = tempFolder.newFolder("files_pkg_snap")
    val cache = tempFolder.newFolder("cache_pkg_snap")
    val nativeLib = tempFolder.newFolder("native_pkg_snap")
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("loader")

    val rootfs = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfs, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }

    val manager = ProotLinuxManager(createTestContext(files, cache, nativeLib))
    val baseOnlySnap = manager.refreshEnvironmentSnapshot()
    assertTrue(baseOnlySnap.isRootfsReady)
    assertFalse(baseOnlySnap.areDevPackagesReady)
    assertFalse(baseOnlySnap.hasNode)
    assertFalse(baseOnlySnap.hasPython3)
    assertTrue(File(rootfs, "dev/shm").isDirectory)

    listOf("git", "curl", "python3", "node", "npm", "gcc").forEach { tool ->
      File(rootfs, "usr/bin/$tool").writeText("#!/bin/sh\n")
    }
    val readySnap = manager.refreshEnvironmentSnapshot()
    assertTrue(readySnap.areDevPackagesReady)
    assertTrue(readySnap.hasGit)
    assertTrue(readySnap.hasCurl)
    assertTrue(readySnap.hasPython3)
    assertTrue(readySnap.hasNode)
    assertTrue(readySnap.hasNpm)
    assertTrue(readySnap.hasBuildTools)

    val pbCmd = manager.buildProcessBuilder("echo ok", "/root/projects").command()
    if (!File("/dev/shm").exists()) {
      assertFalse(pbCmd.contains("/dev/shm"))
    }
  }

  @Test
  fun `runtimeDiagnosticPane separates Ubuntu and Packages cards, hides raw logs, and enables Install Packages when Ubuntu is ready`() {
    var ubuntuInstallClicked = false
    var packageInstallClicked = false
    val progressState =
      mutableStateOf(
        ProotSetupProgress(
          stage = ProotProvisionStage.CONFIGURING_PACKAGES,
          activeTarget = ProotSetupTarget.PACKAGES,
          progressFraction = 0.55f,
          statusMessage = "Installing Node.js...",
          logLines = listOf("[apt] raw_internal_apt_log_should_not_appear"),
          isRunning = true,
        )
      )

    composeRule.setContent {
      ShellPilotTheme {
        LinuxRuntimeDiagnosticPane(
          environment =
            ProotEnvironmentSnapshot(
              hasProotBinary = true,
              hasProotLoaderBinary = true,
              isRootfsReady = true,
              areDevPackagesReady = false,
            ),
          setupProgress = progressState.value,
          diagnosticReport = ProotDiagnosticReport(),
          onRefreshEnvironment = {},
          onStartProvisioning = {},
          onStartUbuntuInstall = { ubuntuInstallClicked = true },
          onStartPackageInstall = { packageInstallClicked = true },
          onRunDiagnostic = {},
        )
      }
    }

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("ubuntu_base_card"))
    composeRule.onNodeWithTag("ubuntu_base_card").assertIsDisplayed()
    composeRule.onNodeWithText("Ubuntu already installed").performScrollTo().assertIsDisplayed()

    composeRule
      .onNodeWithTag("linux_runtime_diagnostic_pane")
      .performScrollToNode(hasTestTag("ubuntu_packages_card"))
    composeRule.onNodeWithTag("ubuntu_packages_card").assertIsDisplayed()
    composeRule.onNodeWithText("Installing Node.js...").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("[apt] raw_internal_apt_log_should_not_appear").assertDoesNotExist()

    composeRule.runOnUiThread {
      progressState.value = ProotSetupProgress()
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("install_packages_button").performScrollTo().assertIsEnabled().performClick()
    assertTrue(packageInstallClicked)
    assertFalse(ubuntuInstallClicked)
  }

  @Test
  fun `prootLinuxManager injects ipv4first NODE_OPTIONS and baseline npmrc sets bounded network timeouts`() {
    val files = tempFolder.newFolder("files_npmrc")
    val cache = tempFolder.newFolder("cache_npmrc")
    val nativeLib = tempFolder.newFolder("native_npmrc")
    File(nativeLib, "libproot.so").writeText("elf")
    File(nativeLib, "libproot-loader.so").writeText("loader")

    val rootfs = File(files, "ubuntu-rootfs").apply { mkdirs() }
    File(rootfs, "bin/sh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
    File(rootfs, "usr/bin/apt-get").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }

    val manager = ProotLinuxManager(createTestContext(files, cache, nativeLib))
    val pb = manager.buildProcessBuilder("npm --version", "/root/projects")
    assertEquals("--dns-result-order=ipv4first", pb.environment()["NODE_OPTIONS"])

    val npmrc = File(rootfs, "root/.npmrc").readText()
    assertTrue(npmrc.contains("fetch-retries=3"))
    assertTrue(npmrc.contains("fetch-timeout=30000"))
    assertTrue(npmrc.contains("maxsockets=4"))

    val envFile = File(rootfs, "etc/environment").readText()
    assertTrue(envFile.contains("NODE_OPTIONS=--dns-result-order=ipv4first"))
  }
}
