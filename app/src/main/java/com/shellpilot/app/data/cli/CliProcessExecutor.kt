package com.shellpilot.app.data.cli

import com.shellpilot.app.data.sandbox.ProotBackgroundProcess
import com.shellpilot.app.data.sandbox.ProotInteractiveSession
import com.shellpilot.app.data.sandbox.ProotProcessRunner
import com.shellpilot.app.domain.model.CliErrorKind
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

data class CliEnvironmentStatus(
  val isReady: Boolean,
  val reason: String? = null,
)

data class CliExecutionSpec(
  val command: String,
  val workingDir: String = "/root",
  val projectId: String? = null,
  val extraEnv: Map<String, String> = emptyMap(),
  val stdinText: String? = null,
  val timeoutMs: Long = 120_000L,
)

data class CliBufferedResult(
  val exitCode: Int,
  val stdout: String,
  val stderr: String,
)

interface CliInteractiveHandle {
  fun writeInput(text: String): Boolean
  fun sendInterrupt(): Boolean
  fun close()
}

class CliTimeoutException(
  val cliCommand: String,
  val timeoutMs: Long,
) : IOException("CLI process timed out after ${timeoutMs / 1000L}s")

class CliInvocationException(
  val kind: CliErrorKind,
  override val message: String,
  val exitCode: Int? = null,
  val httpStatus: Int? = null,
  cause: Throwable? = null,
) : IOException(message, cause)

interface CliProcessExecutor {
  fun checkEnvironment(): CliEnvironmentStatus

  suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult

  suspend fun runStreaming(
    spec: CliExecutionSpec,
    onLine: suspend (isStderr: Boolean, line: String) -> Unit,
  ): Int

  fun startInteractive(
    command: String,
    workingDir: String = "/root",
    extraEnv: Map<String, String> = emptyMap(),
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<CliInteractiveHandle>

  fun cancelAllActive()
}

object CliCommandSafety {
  private val FORBIDDEN_ARG_META_CHARS = setOf(';', '&', '|', '`', '>', '<', '\n', '\r', '\u0000')
  private val BLOCKED_EXTRA_FLAGS =
    setOf(
      "--agent",
      "--format",
      "-f",
      "--auto",
      "--attach",
      "--port",
      "--file",
      "--yolo",
      "--dangerously-skip-permissions",
    )

  fun shellQuote(arg: String): String = "'" + arg.replace("'", "'\"'\"'") + "'"

  fun sanitizeBinaryPath(rawPath: String): String? {
    val trimmed = rawPath.trim()
    if (trimmed.isEmpty()) return null
    require(trimmed.none { it in FORBIDDEN_ARG_META_CHARS || it == '$' }) {
      "Binary path override contains disallowed shell characters."
    }
    return trimmed
  }

  /**
   * Parses user-supplied extra CLI arguments safely without passing raw shell syntax through.
   * Rejects shell metacharacters, command substitutions, and flags that would re-enable tools or
   * alter JSON stream formatting.
   */
  fun parseExtraArgsSafely(rawArgs: String): List<String> {
    val trimmed = rawArgs.trim()
    if (trimmed.isEmpty()) return emptyList()

    val tokens = mutableListOf<String>()
    val current = StringBuilder()
    var quoteChar: Char? = null
    var tokenStarted = false

    for (ch in trimmed) {
      when {
        quoteChar != null -> {
          if (ch == quoteChar) {
            quoteChar = null
          } else {
            current.append(ch)
          }
        }
        ch == '\'' || ch == '"' -> {
          quoteChar = ch
          tokenStarted = true
        }
        ch.isWhitespace() -> {
          if (tokenStarted) {
            tokens.add(current.toString())
            current.setLength(0)
            tokenStarted = false
          }
        }
        else -> {
          current.append(ch)
          tokenStarted = true
        }
      }
    }
    require(quoteChar == null) { "Extra arguments contain an unclosed quote." }
    if (tokenStarted) {
      tokens.add(current.toString())
    }

    for (token in tokens) {
      require(token.none { it in FORBIDDEN_ARG_META_CHARS }) {
        "Extra arguments cannot contain shell control characters."
      }
      require(!token.contains("$(") && !token.contains("\${")) {
        "Extra arguments cannot contain shell substitutions."
      }
      val normalizedFlag = token.substringBefore('=').lowercase(Locale.US)
      require(normalizedFlag !in BLOCKED_EXTRA_FLAGS) {
        "Flag '$normalizedFlag' is managed by ShellPilot to preserve streaming & HITL safety."
      }
    }
    return tokens
  }

  fun stripAnsi(input: String): String =
    input
      .replace(Regex("\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)"), "")
      .replace(Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]"), "")
      .replace("\r", "")
}

/**
 * Executes CLI commands inside ShellPilot's Ubuntu PRoot runtime via streaming background
 * processes (never via `executeCommand()`'s 30s buffered path) and PTY bridges.
 */
class ProotCliProcessExecutor(
  private val prootRunner: ProotProcessRunner,
) : CliProcessExecutor {

  private val activeProcesses = Collections.synchronizedSet(mutableSetOf<ProotBackgroundProcess>())

  override fun checkEnvironment(): CliEnvironmentStatus {
    runCatching { prootRunner.initializeIfNeeded() }
    if (prootRunner.isReadyForExecution()) {
      return CliEnvironmentStatus(isReady = true)
    }
    val snapshot = prootRunner.observeEnvironment().value
    val reason =
      when {
        !snapshot.areNativeBinariesPresent ->
          "Native PRoot binaries are not present on this device."
        !snapshot.isRootfsReady ->
          "Ubuntu PRoot rootfs is not installed yet. Set it up in Sandbox settings."
        else -> "Ubuntu PRoot runtime is not ready."
      }
    return CliEnvironmentStatus(isReady = false, reason = reason)
  }

  override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
    withContext(Dispatchers.IO) {
      val stdout = StringBuilder()
      val stderr = StringBuilder()
      val exitCode =
        runStreaming(spec) { isStderr, line ->
          if (isStderr) stderr.appendLine(line) else stdout.appendLine(line)
        }
      CliBufferedResult(
        exitCode = exitCode,
        stdout = stdout.toString().trimEnd(),
        stderr = stderr.toString().trimEnd(),
      )
    }

  override suspend fun runStreaming(
    spec: CliExecutionSpec,
    onLine: suspend (isStderr: Boolean, line: String) -> Unit,
  ): Int =
    withContext(Dispatchers.IO) {
      val envStatus = checkEnvironment()
      if (!envStatus.isReady) {
        throw CliInvocationException(
          kind = CliErrorKind.PROOT_NOT_READY,
          message = envStatus.reason ?: "Ubuntu PRoot runtime is not ready.",
        )
      }

      val lineChannel = Channel<Pair<Boolean, String>>(Channel.UNLIMITED)
      val exitDeferred = CompletableDeferred<Int>()
      val handleResult =
        prootRunner.startBackgroundCommand(
          command = spec.command,
          workingDir = spec.workingDir,
          projectId = spec.projectId,
          extraEnv = spec.extraEnv,
          stdinText = spec.stdinText,
          onOutputLine = { isStderr, line ->
            lineChannel.trySend(isStderr to line)
          },
          onExit = { code ->
            exitDeferred.complete(code)
            lineChannel.close()
          },
        )
      val handle =
        handleResult.getOrElse { err ->
          lineChannel.close()
          throw CliInvocationException(
            kind = CliErrorKind.PROCESS_FAILED,
            message = err.message ?: "Failed to launch CLI process in PRoot.",
            cause = err,
          )
        }

      activeProcesses.add(handle)
      val registration =
        currentCoroutineContext()[Job]?.invokeOnCompletion {
          runCatching { exitDeferred.cancel() }
          runCatching { lineChannel.close() }
          Thread { runCatching { handle.stop() } }.apply {
            name = "ProotCliCancelCleanup"
            isDaemon = true
            start()
          }
        }

      try {
        withTimeout(spec.timeoutMs.coerceAtLeast(1_000L)) {
          for ((isStderr, line) in lineChannel) {
            currentCoroutineContext().ensureActive()
            onLine(isStderr, line)
          }
          exitDeferred.await()
        }
      } catch (timeout: TimeoutCancellationException) {
        handle.stop()
        lineChannel.close()
        throw CliTimeoutException(spec.command, spec.timeoutMs)
      } catch (ce: CancellationException) {
        handle.stop()
        lineChannel.close()
        throw ce
      } finally {
        registration?.dispose()
        activeProcesses.remove(handle)
      }
    }

  override fun startInteractive(
    command: String,
    workingDir: String,
    extraEnv: Map<String, String>,
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<CliInteractiveHandle> {
    val envStatus = checkEnvironment()
    if (!envStatus.isReady) {
      return Result.failure(
        CliInvocationException(
          kind = CliErrorKind.PROOT_NOT_READY,
          message = envStatus.reason ?: "Ubuntu PRoot runtime is not ready.",
        )
      )
    }
    return prootRunner
      .startInteractiveSession(
        workingDir = workingDir,
        cols = DEFAULT_INTERACTIVE_COLS,
        rows = DEFAULT_INTERACTIVE_ROWS,
        commandArgs = listOf("/bin/sh", "-c", command),
        extraEnv = extraEnv,
        onOutputChunk = onOutputChunk,
        onExit = onExit,
      )
      .map { session -> ProotInteractiveHandle(session) }
  }

  override fun cancelAllActive() {
    val snapshot = synchronized(activeProcesses) { activeProcesses.toList() }
    snapshot.forEach { runCatching { it.stop() } }
  }

  private class ProotInteractiveHandle(
    private val session: ProotInteractiveSession,
  ) : CliInteractiveHandle {
    override fun writeInput(text: String): Boolean = session.writeInput(text)

    override fun sendInterrupt(): Boolean = session.sendInterrupt()

    override fun close() {
      session.close()
    }
  }

  companion object {
    const val DEFAULT_INTERACTIVE_COLS = 80
    const val DEFAULT_INTERACTIVE_ROWS = 28
  }
}

/**
 * Pure JVM host process executor used for unit & real-binary CLI verification on Linux hosts.
 */
class HostCliProcessExecutor(
  private val shellBinary: String = "/bin/sh",
) : CliProcessExecutor {

  private val activeProcesses = Collections.synchronizedSet(mutableSetOf<Process>())

  override fun checkEnvironment(): CliEnvironmentStatus =
    if (File(shellBinary).canExecute()) {
      CliEnvironmentStatus(isReady = true)
    } else {
      CliEnvironmentStatus(isReady = false, reason = "Host shell $shellBinary is unavailable.")
    }

  override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult =
    withContext(Dispatchers.IO) {
      val stdout = StringBuilder()
      val stderr = StringBuilder()
      val exitCode =
        runStreaming(spec) { isStderr, line ->
          if (isStderr) stderr.appendLine(line) else stdout.appendLine(line)
        }
      CliBufferedResult(
        exitCode = exitCode,
        stdout = stdout.toString().trimEnd(),
        stderr = stderr.toString().trimEnd(),
      )
    }

  override suspend fun runStreaming(
    spec: CliExecutionSpec,
    onLine: suspend (isStderr: Boolean, line: String) -> Unit,
  ): Int =
    withContext(Dispatchers.IO) {
      val pb = ProcessBuilder(shellBinary, "-c", spec.command)
      val dir = File(spec.workingDir)
      if (dir.isDirectory) {
        pb.directory(dir)
      }
      pb.environment().putAll(spec.extraEnv)
      val process = pb.start()
      activeProcesses.add(process)

      if (spec.stdinText != null) {
        Thread {
          runCatching {
            process.outputStream.write(spec.stdinText.toByteArray(StandardCharsets.UTF_8))
            process.outputStream.flush()
            process.outputStream.close()
          }
        }.apply {
          name = "HostCliStdinWriter"
          isDaemon = true
          start()
        }
      } else {
        runCatching { process.outputStream.close() }
      }

      val lineChannel = Channel<Pair<Boolean, String>>(Channel.UNLIMITED)
      val exitDeferred = CompletableDeferred<Int>()
      val stopped = AtomicBoolean(false)

      val stdoutThread =
        Thread {
          runCatching {
            process.inputStream.bufferedReader().useLines { lines ->
              lines.forEach { line ->
                if (!stopped.get()) lineChannel.trySend(false to line)
              }
            }
          }
        }.apply {
          isDaemon = true
          start()
        }

      val stderrThread =
        Thread {
          runCatching {
            process.errorStream.bufferedReader().useLines { lines ->
              lines.forEach { line ->
                if (!stopped.get()) lineChannel.trySend(true to line)
              }
            }
          }
        }.apply {
          isDaemon = true
          start()
        }

      Thread {
        val code = runCatching { process.waitFor() }.getOrDefault(-1)
        runCatching { stdoutThread.join(2000L) }
        runCatching { stderrThread.join(2000L) }
        exitDeferred.complete(code)
        lineChannel.close()
      }.apply {
        isDaemon = true
        start()
      }

      fun stopProcess() {
        if (stopped.compareAndSet(false, true)) {
          runCatching { process.destroy() }
          runCatching {
            if (!process.waitFor(300, TimeUnit.MILLISECONDS)) {
              process.destroyForcibly()
            }
          }
        }
      }

      val registration =
        currentCoroutineContext()[Job]?.invokeOnCompletion {
          runCatching { exitDeferred.cancel() }
          runCatching { lineChannel.close() }
          Thread { runCatching { stopProcess() } }.apply {
            name = "HostCliCancelCleanup"
            isDaemon = true
            start()
          }
        }

      try {
        withTimeout(spec.timeoutMs.coerceAtLeast(1_000L)) {
          for ((isStderr, line) in lineChannel) {
            currentCoroutineContext().ensureActive()
            onLine(isStderr, line)
          }
          exitDeferred.await()
        }
      } catch (_: TimeoutCancellationException) {
        stopProcess()
        lineChannel.close()
        throw CliTimeoutException(spec.command, spec.timeoutMs)
      } catch (ce: CancellationException) {
        stopProcess()
        lineChannel.close()
        throw ce
      } finally {
        registration?.dispose()
        activeProcesses.remove(process)
      }
    }

  override fun startInteractive(
    command: String,
    workingDir: String,
    extraEnv: Map<String, String>,
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<CliInteractiveHandle> = runCatching {
    val pb = ProcessBuilder(shellBinary, "-c", command)
    val dir = File(workingDir)
    if (dir.isDirectory) {
      pb.directory(dir)
    }
    pb.redirectErrorStream(true)
    pb.environment().putAll(extraEnv)
    val process = pb.start()
    activeProcesses.add(process)
    val closed = AtomicBoolean(false)
    val writeLock = Any()

    val readerThread =
      Thread {
        try {
          val stream = process.inputStream
          val buf = ByteArray(4096)
          while (!closed.get()) {
            val n = stream.read(buf)
            if (n <= 0) break
            val chunk = String(buf, 0, n, StandardCharsets.UTF_8)
            if (chunk.isNotEmpty()) onOutputChunk(chunk)
          }
        } catch (_: Exception) {
        } finally {
          val code = runCatching { process.waitFor() }.getOrDefault(-1)
          activeProcesses.remove(process)
          onExit(code)
        }
      }.apply {
        isDaemon = true
        start()
      }

    object : CliInteractiveHandle {
      override fun writeInput(text: String): Boolean {
        if (closed.get() || !process.isAlive) return false
        return runCatching {
          synchronized(writeLock) {
            process.outputStream.write(text.toByteArray(StandardCharsets.UTF_8))
            process.outputStream.flush()
          }
          true
        }.getOrDefault(false)
      }

      override fun sendInterrupt(): Boolean = writeInput("\u0003")

      override fun close() {
        if (closed.compareAndSet(false, true)) {
          runCatching { process.outputStream.close() }
          runCatching { process.destroy() }
          runCatching {
            if (!process.waitFor(300, TimeUnit.MILLISECONDS)) {
              process.destroyForcibly()
            }
          }
          runCatching { readerThread.interrupt() }
          activeProcesses.remove(process)
        }
      }
    }
  }

  override fun cancelAllActive() {
    val snapshot = synchronized(activeProcesses) { activeProcesses.toList() }
    snapshot.forEach { proc ->
      runCatching { proc.destroy() }
      runCatching { proc.destroyForcibly() }
    }
  }
}

class UnavailableCliProcessExecutor(
  private val reason: String = "Ubuntu PRoot runtime is not available.",
) : CliProcessExecutor {
  override fun checkEnvironment(): CliEnvironmentStatus =
    CliEnvironmentStatus(isReady = false, reason = reason)

  override suspend fun runBuffered(spec: CliExecutionSpec): CliBufferedResult {
    throw CliInvocationException(CliErrorKind.PROOT_NOT_READY, reason)
  }

  override suspend fun runStreaming(
    spec: CliExecutionSpec,
    onLine: suspend (isStderr: Boolean, line: String) -> Unit,
  ): Int {
    throw CliInvocationException(CliErrorKind.PROOT_NOT_READY, reason)
  }

  override fun startInteractive(
    command: String,
    workingDir: String,
    extraEnv: Map<String, String>,
    onOutputChunk: (String) -> Unit,
    onExit: (Int) -> Unit,
  ): Result<CliInteractiveHandle> =
    Result.failure(CliInvocationException(CliErrorKind.PROOT_NOT_READY, reason))

  override fun cancelAllActive() = Unit
}

