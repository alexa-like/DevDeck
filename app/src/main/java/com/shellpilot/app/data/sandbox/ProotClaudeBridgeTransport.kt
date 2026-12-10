package com.shellpilot.app.data.sandbox

import android.content.Context
import com.shellpilot.app.domain.agent.ClaudeBridgePaths
import com.shellpilot.app.domain.agent.ClaudeBridgeProcessHandle
import com.shellpilot.app.domain.agent.ClaudeBridgeTransport
import com.shellpilot.app.domain.agent.EphemeralGuestSecretFile
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Installs and runs the bundled `@anthropic-ai/claude-agent-sdk` Node.js bridge
 * inside ShellPilot's Ubuntu 24.04 ARM64 PRoot rootfs.
 */
class ProotClaudeBridgeTransport(
  context: Context,
  private val sandboxTerminalClient: SandboxTerminalClient,
) : ClaudeBridgeTransport {

  private val appContext = context.applicationContext
  private val installMutex = Mutex()

  private fun prootRunnerOrNull(): ProotProcessRunner? =
    sandboxTerminalClient.prootProcessRunnerOrNull()

  override fun isRuntimeReady(): Boolean =
    sandboxTerminalClient.isLocalProotReady() && prootRunnerOrNull()?.isReadyForExecution() == true

  override fun guestWorkspacePath(projectId: String): String {
    val cleanId = projectId.trim().ifEmpty { "default" }
    return "/root/projects/$cleanId"
  }

  override suspend fun ensureBridgeInstalled(
    onProgressLine: (String) -> Unit,
  ): Result<ClaudeBridgePaths> =
    installMutex.withLock {
      withContext(Dispatchers.IO) {
        runCatching {
          val runner =
            prootRunnerOrNull()
              ?: throw IllegalStateException(
                "Ubuntu / PRoot runtime is unavailable. Open Settings -> Runtime to provision Ubuntu."
              )
          if (!runner.isReadyForExecution()) {
            throw IllegalStateException(
              "Ubuntu / PRoot is not provisioned yet. Install Ubuntu and dev tools in Settings -> Runtime before running Claude Agent SDK."
            )
          }
          val rootfs =
            runner.rootfsDir()
              ?: throw IllegalStateException("Ubuntu rootfs directory could not be resolved.")
          val nodeCandidates =
            listOf(
              File(rootfs, "usr/bin/node"),
              File(rootfs, "usr/bin/nodejs"),
              File(rootfs, "usr/local/bin/node"),
            )
          var nodeExists =
            nodeCandidates.any { it.exists() || Files.isSymbolicLink(it.toPath()) }
          if (!nodeExists) {
            val probeResult =
              runner.linuxManager.executeCommand(
                command = "command -v node >/dev/null 2>&1 || command -v nodejs >/dev/null 2>&1",
                workingDir = "/root",
                timeoutMs = 15_000L,
              )
            nodeExists = probeResult.exitCode == 0
          }
          if (!nodeExists) {
            throw IllegalStateException(
              "Node.js is not installed inside Ubuntu PRoot. Run Ubuntu Setup / Package Update in Settings -> Runtime."
            )
          }

          val hostBridgeDir = File(rootfs, "root/.shellpilot/claude-bridge").apply { mkdirs() }
          val packageJsonBytes = readAssetBytes("$ASSET_PREFIX/package.json")
          val bridgeJsBytes = readAssetBytes("$ASSET_PREFIX/bridge.mjs")
          val expectedHash = sha256Hex(packageJsonBytes + bridgeJsBytes)

          val pkgFile = File(hostBridgeDir, "package.json")
          val scriptFile = File(hostBridgeDir, "bridge.mjs")
          val markerFile = File(hostBridgeDir, ".bridge-version-sha256")
          val pkgExistedBefore = pkgFile.exists()
          val pkgText = String(packageJsonBytes, StandardCharsets.UTF_8)
          val pkgUpdated = !pkgExistedBefore || pkgFile.readText(StandardCharsets.UTF_8) != pkgText

          if (pkgUpdated) {
            pkgFile.writeBytes(packageJsonBytes)
          }
          if (!scriptFile.exists() || !markerFile.exists() || markerFile.readText().trim() != expectedHash) {
            scriptFile.writeBytes(bridgeJsBytes)
            scriptFile.setExecutable(true, false)
            markerFile.writeText(expectedHash)
          }

          val sdkPkgFile = File(hostBridgeDir, "node_modules/@anthropic-ai/claude-agent-sdk/package.json")
          val sdkInstalled = sdkPkgFile.exists()
          val sdkVersionMatches =
            sdkInstalled &&
              runCatching {
                val installedVer = org.json.JSONObject(sdkPkgFile.readText(StandardCharsets.UTF_8)).optString("version").trim()
                val desiredSpec =
                  org.json.JSONObject(pkgText)
                    .optJSONObject("dependencies")
                    ?.optString("@anthropic-ai/claude-agent-sdk")
                    ?.trim()
                    .orEmpty()
                    .trimStart('^', '~', '=', 'v')
                desiredSpec.isNotEmpty() && installedVer == desiredSpec
              }.getOrDefault(false)
          if (!sdkInstalled || (pkgUpdated && (pkgExistedBefore || !sdkVersionMatches))) {
            onProgressLine("Installing @anthropic-ai/claude-agent-sdk in Ubuntu PRoot (one-time setup)...")
            val installCmd =
              "cd $GUEST_BRIDGE_DIR && npm install --no-audit --no-fund --prefer-offline"
            val result =
              runner.linuxManager.executeCommand(
                command = installCmd,
                workingDir = GUEST_BRIDGE_DIR,
                timeoutMs = 240_000L,
                onOutputLine = { _, line ->
                  if (line.isNotBlank()) onProgressLine(line.take(160))
                },
              )
            if (result.exitCode != 0 ||
              !File(hostBridgeDir, "node_modules/@anthropic-ai/claude-agent-sdk/package.json").exists()
            ) {
              val detail =
                result.stderr.ifBlank { result.stdout }.trim().take(320)
                  .ifBlank { "exit code ${result.exitCode}" }
              throw IllegalStateException(
                "Failed to install @anthropic-ai/claude-agent-sdk in Ubuntu PRoot: $detail"
              )
            }
          }

          ClaudeBridgePaths(
            hostBridgeDir = hostBridgeDir,
            guestBridgeScriptPath = "$GUEST_BRIDGE_DIR/bridge.mjs",
          )
        }
      }
    }

  override fun startBridgeProcess(
    projectId: String,
    guestWorkingDir: String,
    onOutputLine: (isStderr: Boolean, line: String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<ClaudeBridgeProcessHandle> {
    val runner =
      prootRunnerOrNull()
        ?: return Result.failure(IllegalStateException("Ubuntu / PRoot runner unavailable."))
    val cleanProjectId = projectId.trim().ifEmpty { "default" }
    runner.rootfsDir()?.let { rootfs ->
      File(rootfs, "root/projects/$cleanProjectId").mkdirs()
    }
    val cmd = "exec node $GUEST_BRIDGE_DIR/bridge.mjs"
    return runner.startBidirectionalCommand(
      command = cmd,
      workingDir = guestWorkingDir,
      projectId = cleanProjectId,
      onOutputLine = onOutputLine,
      onExit = onExit,
    ).map { proc ->
      object : ClaudeBridgeProcessHandle {
        override val isAlive: Boolean
          get() = proc.isAlive

        override fun writeLine(line: String): Boolean = proc.writeLine(line)

        override fun stop() {
          proc.stop()
        }
      }
    }
  }

  override suspend fun writeEphemeralSecretFile(
    prefix: String,
    content: String,
  ): Result<EphemeralGuestSecretFile> =
    withContext(Dispatchers.IO) {
      runCatching {
        val runner =
          prootRunnerOrNull()
            ?: throw IllegalStateException("Ubuntu / PRoot runner unavailable.")
        val rootfs =
          runner.rootfsDir()
            ?: throw IllegalStateException("Ubuntu rootfs directory unavailable.")
        val tmpDir = File(rootfs, "tmp").apply { mkdirs() }
        val cleanPrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(20).ifEmpty { "cred" }
        val fileName = "${cleanPrefix}_${UUID.randomUUID().toString().replace("-", "").take(12)}.json"
        val hostFile = File(tmpDir, fileName)
        hostFile.writeText(content, StandardCharsets.UTF_8)
        hostFile.setReadable(false, false)
        hostFile.setReadable(true, true)
        hostFile.setWritable(false, false)
        hostFile.setWritable(true, true)
        EphemeralGuestSecretFile(
          hostFile = hostFile,
          guestPath = "/tmp/$fileName",
          cleanup = {
            runCatching {
              if (hostFile.exists()) {
                hostFile.writeText("")
                hostFile.delete()
              }
            }
          },
        )
      }
    }

  private fun readAssetBytes(assetPath: String): ByteArray =
    appContext.assets.open(assetPath).use { it.readBytes() }

  private fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
  }

  companion object {
    private const val ASSET_PREFIX = "claude-agent-bridge"
    const val GUEST_BRIDGE_DIR = "/root/.shellpilot/claude-bridge"
  }
}
