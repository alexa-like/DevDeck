package com.shellpilot.app

import com.shellpilot.app.data.cli.CliAuthCheckResult
import com.shellpilot.app.data.cli.CliBinaryProbeResult
import com.shellpilot.app.data.cli.CliBufferedResult
import com.shellpilot.app.data.cli.CliEnvironmentStatus
import com.shellpilot.app.data.cli.CliExecutionSpec
import com.shellpilot.app.data.cli.CliInteractiveHandle
import com.shellpilot.app.data.cli.CliModelAdapter
import com.shellpilot.app.data.cli.CliPackageInstallOutcome
import com.shellpilot.app.data.cli.CliPackageInstaller
import com.shellpilot.app.data.cli.CliProcessExecutor
import com.shellpilot.app.data.cli.CliPromptTurnResult
import com.shellpilot.app.data.cli.CliProviderRegistry
import com.shellpilot.app.data.cli.CliTimeoutException
import com.shellpilot.app.domain.model.AgentEffort
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.CliAuthStatus
import com.shellpilot.app.domain.model.CliErrorKind
import com.shellpilot.app.domain.model.CliInstallStatus
import com.shellpilot.app.domain.model.CliProviderCatalog
import com.shellpilot.app.domain.model.CliProviderConfig
import com.shellpilot.app.domain.model.CliProviderDefinition
import com.shellpilot.app.domain.model.LlmConfig
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.ModelTestStatus
import com.shellpilot.app.domain.model.ProviderApiKeyEntry
import com.shellpilot.app.domain.model.ProviderKeyRoutingMode
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.ProviderModelInfo
import com.shellpilot.app.domain.model.SavedProviderConfig
import com.shellpilot.app.domain.model.SavedSandboxProviderConfig
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.LlmStreamEvent
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CliPackageInstallerTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private lateinit var server: MockWebServer

  @Before
  fun setUp() {
    server = MockWebServer()
    server.start()
  }

  @After
  fun tearDown() {
    runCatching { server.shutdown() }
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

  private fun sha512Integrity(bytes: ByteArray): String =
    "sha512-${Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(bytes))}"

  private fun sha1Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }

  private fun fakeElfHeader(tag: String): ByteArray =
    byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte()) +
      tag.toByteArray(Charsets.UTF_8)

  @Test
  fun `installPackage extracts opencode-ai and platform ELF binary atomically with integrity verification`() =
    runBlocking {
      val rootfs = tempFolder.newFolder("rootfs_opencode")
      val cache = tempFolder.newFolder("cache_opencode")

      val wrapperTgz =
        buildTarGzBytes(
          listOf(
            Triple("package/package.json", """{"name":"opencode-ai","version":"1.19.6"}""".toByteArray(), 420),
            Triple("package/bin/opencode", "#!/usr/bin/env node\n".toByteArray(), 493),
          )
        )
      val elfBytes = fakeElfHeader("opencode-arm64-elf")
      val platformTgz =
        buildTarGzBytes(
          listOf(
            Triple("package/package.json", """{"name":"opencode-linux-arm64","version":"1.19.6"}""".toByteArray(), 420),
            Triple("package/bin/opencode", elfBytes, 493),
          )
        )

      val baseUrl = server.url("").toString().trimEnd('/')
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse =
            when (request.path) {
              "/opencode-ai/latest" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "opencode-ai",
                      "version": "1.19.6",
                      "bin": {"opencode": "bin/opencode.exe"},
                      "scripts": {"postinstall": "node ./postinstall.mjs"},
                      "optionalDependencies": {
                        "opencode-linux-arm64": "1.19.6",
                        "opencode-linux-x64": "1.19.6"
                      },
                      "dist": {
                        "tarball": "$baseUrl/tarballs/opencode-ai-1.19.6.tgz",
                        "shasum": "${sha1Hex(wrapperTgz)}",
                        "integrity": "${sha512Integrity(wrapperTgz)}",
                        "size": ${wrapperTgz.size},
                        "unpackedSize": 1024
                      }
                    }
                    """.trimIndent()
                  )
              "/opencode-linux-arm64/1.19.6" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "opencode-linux-arm64",
                      "version": "1.19.6",
                      "dist": {
                        "tarball": "$baseUrl/tarballs/opencode-linux-arm64-1.19.6.tgz",
                        "shasum": "${sha1Hex(platformTgz)}",
                        "integrity": "${sha512Integrity(platformTgz)}",
                        "size": ${platformTgz.size},
                        "unpackedSize": 4096
                      }
                    }
                    """.trimIndent()
                  )
              "/tarballs/opencode-ai-1.19.6.tgz" ->
                MockResponse().setResponseCode(200).setBody(Buffer().write(wrapperTgz))
              "/tarballs/opencode-linux-arm64-1.19.6.tgz" ->
                MockResponse().setResponseCode(200).setBody(Buffer().write(platformTgz))
              else -> MockResponse().setResponseCode(404)
            }
        }

      val installer =
        CliPackageInstaller(
          rootfsDirProvider = { rootfs },
          cacheDirProvider = { cache },
          okHttpClient = OkHttpClient(),
          registryBaseUrl = baseUrl,
          supportedAbisProvider = { arrayOf("arm64-v8a") },
        )

      val estimate = installer.estimatePackageDownload("opencode-ai").getOrThrow()
      assertEquals((wrapperTgz.size + platformTgz.size).toLong(), estimate.downloadBytes)
      assertTrue(estimate.isComplete)

      val downloadProgress = mutableListOf<com.shellpilot.app.domain.model.CliPackageDownloadProgress>()
      val outcome =
        installer.installPackage(
          packageName = "opencode-ai",
          binaryName = "opencode",
          onLog = {},
          onDownloadProgress = { downloadProgress.add(it) },
        )

      assertTrue(outcome is CliPackageInstallOutcome.Installed)
      val installed = outcome as CliPackageInstallOutcome.Installed
      assertEquals("1.19.6", installed.version)
      assertEquals("/root/.npm-global/bin/opencode", installed.resolvedBinaryPath)

      val targetExe = File(rootfs, "root/.npm-global/lib/node_modules/opencode-ai/bin/opencode.exe")
      assertTrue(targetExe.isFile)
      assertTrue(targetExe.readBytes().contentEquals(elfBytes))
      assertTrue(targetExe.canExecute())

      val globalBin = File(rootfs, "root/.npm-global/bin/opencode")
      assertTrue(globalBin.exists() || Files.isSymbolicLink(globalBin.toPath()))
      assertTrue(downloadProgress.any { it.packageName == "opencode-ai" && it.downloadedBytes > 0L })
      assertTrue(
        downloadProgress.any {
          it.packageName == "opencode-ai" &&
            it.totalBytes != null &&
            it.totalBytes == (wrapperTgz.size + platformTgz.size).toLong() &&
            it.downloadedBytes == it.totalBytes
        }
      )

      val installCache = File(cache, "cli-install-cache")
      assertEquals(0, installCache.listFiles()?.size ?: 0)
    }

  @Test
  fun `installPackage wires @kilocode cli native ELF, sibling wasm assets, and posix wrapper`() =
    runBlocking {
      val rootfs = tempFolder.newFolder("rootfs_kilo")
      val cache = tempFolder.newFolder("cache_kilo")

      val wrapperTgz =
        buildTarGzBytes(
          listOf(
            Triple("package/package.json", """{"name":"@kilocode/cli","version":"7.8.40"}""".toByteArray(), 420),
            Triple("package/bin/kilo", "#!/usr/bin/env node\n".toByteArray(), 493),
          )
        )
      val kiloElf = fakeElfHeader("kilo-arm64-elf")
      val platformTgz =
        buildTarGzBytes(
          listOf(
            Triple("package/package.json", """{"name":"@kilocode/cli-linux-arm64","version":"7.8.40"}""".toByteArray(), 420),
            Triple("package/bin/kilo", kiloElf, 493),
            Triple("package/bin/tree-sitter/tree-sitter.wasm", "wasm".toByteArray(), 420),
            Triple("package/bin/console/ui.js", "console.log(1);".toByteArray(), 420),
          )
        )

      val baseUrl = server.url("").toString().trimEnd('/')
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse =
            when (request.path) {
              "/%40kilocode%2Fcli/latest", "/@kilocode%2Fcli/latest" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "@kilocode/cli",
                      "version": "7.8.40",
                      "bin": {"kilo": "bin/kilo", "kilocode": "bin/kilo"},
                      "scripts": {"postinstall": "node ./postinstall.mjs"},
                      "optionalDependencies": {
                        "@kilocode/cli-linux-arm64": "7.8.40",
                        "@kilocode/cli-linux-x64": "7.8.40"
                      },
                      "dist": {
                        "tarball": "$baseUrl/tarballs/kilo.tgz",
                        "shasum": "${sha1Hex(wrapperTgz)}",
                        "integrity": "${sha512Integrity(wrapperTgz)}"
                      }
                    }
                    """.trimIndent()
                  )
              "/%40kilocode%2Fcli-linux-arm64/7.8.40", "/@kilocode%2Fcli-linux-arm64/7.8.40" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "@kilocode/cli-linux-arm64",
                      "version": "7.8.40",
                      "dist": {
                        "tarball": "$baseUrl/tarballs/kilo-linux-arm64.tgz",
                        "shasum": "${sha1Hex(platformTgz)}",
                        "integrity": "${sha512Integrity(platformTgz)}"
                      }
                    }
                    """.trimIndent()
                  )
              "/tarballs/kilo.tgz" ->
                MockResponse().setResponseCode(200).setBody(Buffer().write(wrapperTgz))
              "/tarballs/kilo-linux-arm64.tgz" ->
                MockResponse().setResponseCode(200).setBody(Buffer().write(platformTgz))
              else -> MockResponse().setResponseCode(404)
            }
        }

      val installer =
        CliPackageInstaller(
          rootfsDirProvider = { rootfs },
          cacheDirProvider = { cache },
          okHttpClient = OkHttpClient(),
          registryBaseUrl = baseUrl,
          supportedAbisProvider = { arrayOf("arm64-v8a") },
        )

      val outcome =
        installer.installPackage(
          packageName = "@kilocode/cli",
          binaryName = "kilo",
          onLog = {},
        )

      assertTrue(outcome is CliPackageInstallOutcome.Installed)
      val pkgBin = File(rootfs, "root/.npm-global/lib/node_modules/@kilocode/cli/bin")
      val cachedElf = File(pkgBin, ".kilo")
      assertTrue(cachedElf.isFile)
      assertTrue(cachedElf.readBytes().contentEquals(kiloElf))
      assertTrue(File(pkgBin, "tree-sitter/tree-sitter.wasm").isFile)
      assertTrue(File(pkgBin, "console/ui.js").isFile)

      val kiloLauncher = File(rootfs, "root/.npm-global/bin/kilo").readText()
      val kilocodeLauncher = File(rootfs, "root/.npm-global/bin/kilocode").readText()
      assertTrue(kiloLauncher.contains("KILO_TREE_SITTER_WASM_DIR"))
      assertTrue(kiloLauncher.contains("exec \"/root/.npm-global/lib/node_modules/@kilocode/cli/bin/.kilo\""))
      assertTrue(kilocodeLauncher.contains(".kilo"))
    }

  @Test
  fun `installPackage fails on SHA-512 integrity mismatch and falls back when runtime dependencies exist`() =
    runBlocking {
      val rootfs = tempFolder.newFolder("rootfs_checks")
      val cache = tempFolder.newFolder("cache_checks")
      val tgz =
        buildTarGzBytes(
          listOf(Triple("package/package.json", """{"name":"opencode-ai","version":"1.0.0"}""".toByteArray(), 420))
        )
      val badIntegrity = sha512Integrity("tampered-payload".toByteArray())
      val baseUrl = server.url("").toString().trimEnd('/')

      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse =
            when (request.path) {
              "/opencode-ai/latest" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "opencode-ai",
                      "version": "1.0.0",
                      "bin": {"opencode": "bin/opencode"},
                      "dist": {
                        "tarball": "$baseUrl/tarballs/bad.tgz",
                        "integrity": "$badIntegrity"
                      }
                    }
                    """.trimIndent()
                  )
              "/with-deps/latest" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "with-deps",
                      "version": "1.0.0",
                      "dependencies": {"chalk": "^5.0.0"},
                      "dist": {
                        "tarball": "$baseUrl/tarballs/bad.tgz"
                      }
                    }
                    """.trimIndent()
                  )
              "/tarballs/bad.tgz" ->
                MockResponse().setResponseCode(200).setBody(Buffer().write(tgz))
              else -> MockResponse().setResponseCode(404)
            }
        }

      val installer =
        CliPackageInstaller(
          rootfsDirProvider = { rootfs },
          cacheDirProvider = { cache },
          okHttpClient = OkHttpClient(),
          registryBaseUrl = baseUrl,
        )

      val corrupted =
        runCatching { installer.installPackage("opencode-ai", "opencode") {} }.exceptionOrNull()
      assertTrue(corrupted?.message?.contains("SHA-512 mismatch") == true)
      assertFalse(File(rootfs, "root/.npm-global/bin/opencode").exists())

      val fallback = installer.installPackage("with-deps", "with-deps") {}
      assertTrue(fallback is CliPackageInstallOutcome.FallbackToNpm)
    }

  @Test
  fun `CliProviderRegistry fast-installs without PRoot npm, cancels cleanly, and flushes timeout logs`() =
    runBlocking {
      val rootfs = tempFolder.newFolder("rootfs_reg")
      val cache = tempFolder.newFolder("cache_reg")

      val wrapperTgz =
        buildTarGzBytes(
          listOf(
            Triple("package/package.json", """{"name":"opencode-ai","version":"1.2.3"}""".toByteArray(), 420),
            Triple("package/bin/opencode", "#!/bin/sh\n".toByteArray(), 493),
          )
        )
      val baseUrl = server.url("").toString().trimEnd('/')
      server.dispatcher =
        object : Dispatcher() {
          override fun dispatch(request: RecordedRequest): MockResponse =
            when (request.path) {
              "/opencode-ai/latest" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "opencode-ai",
                      "version": "1.2.3",
                      "bin": {"opencode": "bin/opencode"},
                      "dist": {
                        "tarball": "$baseUrl/tarballs/opencode.tgz",
                        "integrity": "${sha512Integrity(wrapperTgz)}"
                      }
                    }
                    """.trimIndent()
                  )
              "/tarballs/opencode.tgz" ->
                MockResponse().setResponseCode(200).setBody(Buffer().write(wrapperTgz))
              "/%40kilocode%2Fcli/latest", "/@kilocode%2Fcli/latest" ->
                MockResponse()
                  .setResponseCode(200)
                  .setBody(
                    """
                    {
                      "name": "@kilocode/cli",
                      "version": "7.8.40",
                      "dependencies": {"example": "1.0.0"},
                      "dist": {
                        "tarball": "$baseUrl/tarballs/opencode.tgz"
                      }
                    }
                    """.trimIndent()
                  )
              else -> MockResponse().setResponseCode(404)
            }
        }

      var npmFallbackCalled = false
      var simulateTimeout = false
      val streamStarted = CompletableDeferred<Unit>()
      val streamLatch = CountDownLatch(1)

      val executor =
        object : CliProcessExecutor {
          override fun checkEnvironment(): CliEnvironmentStatus = CliEnvironmentStatus(true)

          override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
            CliBufferedResult(0, "/usr/bin/npm\n", "")

          override suspend fun runStreaming(
            spec: CliExecutionSpec,
            onLine: suspend (isStderr: Boolean, line: String) -> Unit,
          ): Int {
            npmFallbackCalled = true
            onLine(false, "npm http fetch GET 200 registry.npmjs.org")
            streamStarted.complete(Unit)
            if (simulateTimeout) {
              throw CliTimeoutException(cliCommand = spec.command, timeoutMs = 600_000L)
            }
            streamLatch.await(2, TimeUnit.SECONDS)
            delay(5_000)
            return 0
          }

          override fun startInteractive(
            command: String,
            workingDir: String,
            extraEnv: Map<String, String>,
            onOutputChunk: (String) -> Unit,
            onExit: (Int) -> Unit,
          ): Result<CliInteractiveHandle> = Result.failure(UnsupportedOperationException())

          override fun cancelAllActive() = Unit
        }

      val fakeOpenCode = TestAdapter(CliProviderCatalog.OPENCODE)
      val fakeKilo = TestAdapter(CliProviderCatalog.KILO)
      val installer =
        CliPackageInstaller(
          rootfsDirProvider = { rootfs },
          cacheDirProvider = { cache },
          okHttpClient = OkHttpClient(),
          registryBaseUrl = baseUrl,
        )

      val registry =
        CliProviderRegistry(
          executor = executor,
          keyVault = NoOpVault(),
          adapters = mapOf("opencode" to fakeOpenCode, "kilo" to fakeKilo),
          ioDispatcher = Dispatchers.IO,
          packageInstaller = installer,
        )

      // 1. Fast path installs opencode-ai without touching PRoot npm
      fakeOpenCode.probe =
        CliBinaryProbeResult(
          installStatus = CliInstallStatus.INSTALLED,
          resolvedBinaryPath = "/root/.npm-global/bin/opencode",
          version = "1.2.3",
        )
      val fastRes = registry.installProvider("opencode")
      assertTrue(fastRes.isSuccess)
      assertFalse(npmFallbackCalled)
      assertEquals(CliInstallStatus.INSTALLED, registry.runtimeStates.value["opencode"]?.installStatus)

      // 2. Active npm fallback install cancels cleanly via cancelInstall
      val slowJob = async { registry.installProvider("kilo") }
      withTimeout(5_000L) { streamStarted.await() }
      registry.cancelInstall("kilo")
      streamLatch.countDown()
      val cancelErr = runCatching { withTimeout(5_000L) { slowJob.await() } }.exceptionOrNull()
      assertTrue(cancelErr is CancellationException)
      assertFalse(registry.runtimeStates.value["kilo"]!!.isInstalling)
      assertTrue(
        registry.runtimeStates.value["kilo"]!!.installLogLines.any { it.contains("cancelled", ignoreCase = true) }
      )

      // 3. Timeout preserves tail logs and marks CliErrorKind.TIMED_OUT
      simulateTimeout = true
      val timeoutRes = registry.installProvider("kilo")
      assertTrue(timeoutRes.isFailure)
      val kiloState = registry.runtimeStates.value["kilo"]!!
      assertFalse(kiloState.isInstalling)
      assertEquals(CliErrorKind.TIMED_OUT, kiloState.lastErrorKind)
      assertTrue(kiloState.lastError?.contains("npm http fetch GET 200") == true)
      assertTrue(kiloState.installLogLines.any { it.contains("npm http fetch GET 200") })
    }

  private class TestAdapter(
    override val definition: CliProviderDefinition,
  ) : CliModelAdapter {
    var probe = CliBinaryProbeResult(CliInstallStatus.MISSING, null, null)

    override suspend fun detectBinaryAndVersion(
      executor: CliProcessExecutor,
      config: CliProviderConfig,
    ): CliBinaryProbeResult = probe

    override suspend fun checkAuthStatus(
      executor: CliProcessExecutor,
      binaryPath: String,
      config: CliProviderConfig,
    ): CliAuthCheckResult = CliAuthCheckResult(CliAuthStatus.SIGNED_OUT)

    override suspend fun listModels(
      executor: CliProcessExecutor,
      binaryPath: String,
      config: CliProviderConfig,
      refresh: Boolean,
    ): Result<List<ProviderModelInfo>> = Result.success(emptyList())

    override fun buildInteractiveLoginSpec(
      binaryPath: String,
      config: CliProviderConfig,
    ): Pair<String, Map<String, String>> = "$binaryPath auth login" to emptyMap()

    override suspend fun logout(
      executor: CliProcessExecutor,
      binaryPath: String,
      knownAccounts: List<String>,
    ): Result<Unit> = Result.success(Unit)

    override suspend fun runStreamingTurn(
      executor: CliProcessExecutor,
      binaryPath: String,
      config: CliProviderConfig,
      modelId: String?,
      prompt: String,
      workingDir: String,
      projectId: String?,
      effort: AgentEffort,
      thinkingEnabled: Boolean,
      onEvent: suspend (LlmStreamEvent) -> Unit,
    ): Result<CliPromptTurnResult> = Result.success(CliPromptTurnResult(text = "OK", isComplete = true))
  }

  private class NoOpVault : KeyVaultRepository {
    override fun observeKeySlots(): Flow<List<ProviderKeySlot>> = MutableStateFlow(emptyList())
    override fun observeLlmConfig(): StateFlow<LlmConfig> = MutableStateFlow(LlmConfig())
    override fun observeBiometricLockEnabled(): StateFlow<Boolean> = MutableStateFlow(false)
    override fun observeIsVaultUnlocked(): StateFlow<Boolean> = MutableStateFlow(true)
    override fun observeProviderConfigs(): StateFlow<List<SavedProviderConfig>> = MutableStateFlow(emptyList())
    override fun observeChatModelSelection(): StateFlow<ChatModelSelection> = MutableStateFlow(ChatModelSelection.GlobalAuto)
    override fun observeSandboxProviders(): StateFlow<List<SavedSandboxProviderConfig>> = MutableStateFlow(emptyList())
    override fun observeActiveSandboxProviderId(): StateFlow<String> = MutableStateFlow("local")
    override suspend fun storeKey(alias: String, secretChars: CharArray): Result<Unit> = Result.success(Unit)
    override suspend fun revokeKey(alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun readSecret(alias: String): String? = null
    override suspend fun getMaskedPreview(alias: String): String? = null
    override suspend fun addProviderApiKey(providerId: String, label: String, secretChars: CharArray): Result<ProviderApiKeyEntry> =
      Result.failure(UnsupportedOperationException())
    override suspend fun revokeProviderApiKey(providerId: String, alias: String): Result<Unit> = Result.success(Unit)
    override suspend fun setProviderKeyRoutingMode(providerId: String, mode: ProviderKeyRoutingMode): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateKeyTestStatus(providerId: String, alias: String, success: Boolean, message: String?): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateLlmConfig(config: LlmConfig): Result<Unit> = Result.success(Unit)
    override suspend fun saveCustomProvider(
      providerId: String?,
      displayName: String,
      baseUrl: String,
      protocol: LlmProviderType,
      defaultModel: String,
    ): Result<SavedProviderConfig> = Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun updateProviderFetchedModels(providerId: String, models: List<ProviderModelInfo>): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateProviderEnabledModels(providerId: String, enabledModelIds: List<String>): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateModelTestStatus(providerId: String, modelId: String, status: ModelTestStatus, message: String?): Result<Unit> =
      Result.success(Unit)
    override suspend fun updateModelProbeResult(
      providerId: String,
      modelId: String,
      status: ModelTestStatus,
      message: String?,
      latencyMs: Long?,
      testedAtMs: Long?,
    ): Result<Unit> = Result.success(Unit)
    override suspend fun setChatModelSelection(selection: ChatModelSelection): Result<Unit> = Result.success(Unit)
    override suspend fun syncCliBackedProviders(configs: List<SavedProviderConfig>) = Unit
    override suspend fun saveCustomSandboxProvider(providerId: String?, displayName: String, baseUrl: String): Result<SavedSandboxProviderConfig> =
      Result.failure(UnsupportedOperationException())
    override suspend fun deleteCustomSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setActiveSandboxProvider(providerId: String): Result<Unit> = Result.success(Unit)
    override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
    override fun setVaultUnlocked(unlocked: Boolean) = Unit
  }
}
