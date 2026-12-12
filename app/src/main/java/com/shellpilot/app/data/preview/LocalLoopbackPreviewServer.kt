package com.shellpilot.app.data.preview

import com.shellpilot.app.domain.model.DetectedProjectSpec
import com.shellpilot.app.domain.model.FileNode
import com.shellpilot.app.domain.model.ProjectRuntimeKind
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Lightweight on-device HTTP/1.1 preview server bound strictly to 127.0.0.1.
 * Serves real workspace static assets and live dynamic previews for frontend/backend/CLI
 * workspaces in Local/Docker fallback mode, supporting instant hot-reload tokens.
 */
class LocalLoopbackPreviewServer(
  private val fileRepository: WorkspaceFileRepository,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  private var serverSocket: ServerSocket? = null
  private var acceptJob: Job? = null
  private var scope: CoroutineScope? = null

  private val running = AtomicBoolean(false)
  private val reloadVersion = AtomicLong(1L)

  @Volatile private var activeProjectId: String? = null
  @Volatile private var activeSpec: DetectedProjectSpec? = null
  @Volatile private var latestCliOutput: List<String> = emptyList()

  val port: Int
    get() = serverSocket?.localPort ?: 0

  val baseUrl: String
    get() = if (running.get() && port > 0) "http://127.0.0.1:$port" else ""

  fun isRunning(): Boolean = running.get() && serverSocket?.isClosed == false

  fun start(
    projectId: String,
    spec: DetectedProjectSpec,
    cliOutputLines: List<String> = emptyList(),
  ): Result<String> = runCatching {
    activeProjectId = projectId
    activeSpec = spec
    latestCliOutput = cliOutputLines

    if (isRunning()) {
      reloadVersion.incrementAndGet()
      return@runCatching baseUrl
    }

    stop()

    val socket = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    serverSocket = socket
    running.set(true)
    reloadVersion.incrementAndGet()

    val serverScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    scope = serverScope
    acceptJob =
      serverScope.launch {
        while (isActive && running.get() && !socket.isClosed) {
          val client =
            try {
              socket.accept()
            } catch (_: IOException) {
              break
            }
          launch { handleClient(client) }
        }
      }

    baseUrl
  }

  private val fileCacheLock = Any()
  private var cachedFilesProjectId: String? = null
  private var cachedFilesAtMs: Long = 0L
  private var cachedProjectFiles: List<FileNode> = emptyList()

  fun notifyHotReload(
    projectId: String,
    spec: DetectedProjectSpec?,
    cliOutputLines: List<String> = emptyList(),
  ): Long {
    activeProjectId = projectId
    if (spec != null) activeSpec = spec
    if (cliOutputLines.isNotEmpty()) latestCliOutput = cliOutputLines
    synchronized(fileCacheLock) {
      cachedFilesProjectId = null
      cachedFilesAtMs = 0L
      cachedProjectFiles = emptyList()
    }
    return reloadVersion.incrementAndGet()
  }

  fun updateCliOutput(lines: List<String>) {
    latestCliOutput = lines
    reloadVersion.incrementAndGet()
  }

  fun stop() {
    running.set(false)
    acceptJob?.cancel()
    acceptJob = null
    runCatching { serverSocket?.close() }
    serverSocket = null
    scope?.cancel()
    scope = null
  }

  private fun handleClient(socket: Socket) {
    socket.use { client ->
      client.soTimeout = 4000
      val input = BufferedInputStream(client.getInputStream())
      val requestLine = readLineAscii(input) ?: return
      // Drain headers
      while (true) {
        val headerLine = readLineAscii(input) ?: break
        if (headerLine.isEmpty()) break
      }

      val parts = requestLine.split(" ")
      val rawTarget = parts.getOrNull(1)?.substringBefore('?') ?: "/"
      val cleanPath = sanitizeRequestPath(rawTarget)

      if (cleanPath == "/__shellpilot_reload_token") {
        val body = reloadVersion.get().toString().toByteArray(StandardCharsets.UTF_8)
        writeHttpResponse(client, 200, "text/plain; charset=utf-8", body)
        return
      }

      val projectId = activeProjectId
      val spec = activeSpec
      if (projectId == null || spec == null) {
        val body = "No active workspace preview.".toByteArray(StandardCharsets.UTF_8)
        writeHttpResponse(client, 404, "text/plain; charset=utf-8", body)
        return
      }

      val (status, contentType, bodyBytes) = resolveResponse(projectId, spec, cleanPath)
      writeHttpResponse(client, status, contentType, bodyBytes)
    }
  }

  private fun resolveResponse(
    projectId: String,
    spec: DetectedProjectSpec,
    cleanPath: String,
  ): Triple<Int, String, ByteArray> {
    val now = System.currentTimeMillis()
    val cachedSnapshot =
      synchronized(fileCacheLock) {
        if (cachedFilesProjectId == projectId && now - cachedFilesAtMs < 750L) {
          cachedProjectFiles
        } else {
          null
        }
      }
    val allFiles =
      cachedSnapshot
        ?: runBlocking {
          fileRepository.listDir(projectId, ".", depth = 5).getOrNull().orEmpty().filter { !it.isDirectory }
        }.also { fresh ->
          synchronized(fileCacheLock) {
            cachedProjectFiles = fresh
            cachedFilesProjectId = projectId
            cachedFilesAtMs = System.currentTimeMillis()
          }
        }

    // Direct static file match (e.g. /styles.css, /app.js, /index.html, /public/logo.svg)
    val trimmed = cleanPath.trimStart('/')
    val candidatePaths =
      buildList {
        if (trimmed.isEmpty()) {
          add("index.html")
          add("public/index.html")
          add("src/index.html")
        } else {
          add(trimmed)
          add("public/$trimmed")
          add("src/$trimmed")
          if (!trimmed.contains('.')) {
            add("$trimmed.html")
            add("$trimmed/index.html")
          }
        }
      }

    val matchedFile =
      candidatePaths.firstNotNullOfOrNull { candidate ->
        allFiles.firstOrNull { it.path.equals(candidate, ignoreCase = true) }?.path
      }

    if (matchedFile != null) {
      val fileText =
        runBlocking { fileRepository.readFile(projectId, matchedFile).getOrNull() }
      if (fileText != null) {
        val mime = guessMimeType(matchedFile)
        if (mime.startsWith("text/html") && spec.runtimeKind == ProjectRuntimeKind.STATIC_WEB) {
          val withHotReload = injectHotReloadScript(fileText)
          return Triple(200, mime, withHotReload.toByteArray(StandardCharsets.UTF_8))
        }
        return Triple(200, mime, fileText.toByteArray(StandardCharsets.UTF_8))
      }
    }

    // Backend health / API JSON route emulation in local fallback mode
    if (cleanPath == "/health" || cleanPath == "/api/health") {
      val json =
        """{"status":"ok","runtime":"${spec.runtimeKind.name}","entry":"${escapeJson(spec.entryFile)}","reloadToken":${reloadVersion.get()}}"""
      return Triple(200, "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
    }

    if (cleanPath.startsWith("/api/")) {
      val json =
        """{"ok":true,"route":"${escapeJson(cleanPath)}","runtime":"${spec.runtimeKind.name}","mode":"local_loopback_preview","reloadToken":${reloadVersion.get()}}"""
      return Triple(200, "application/json; charset=utf-8", json.toByteArray(StandardCharsets.UTF_8))
    }

    // Render live interactive workspace preview shell for React/Vite, Next.js, Node/Python APIs, or CLI scripts
    val html = buildDynamicPreviewHtml(projectId, spec, cleanPath, allFiles.map { it.path })
    return Triple(200, "text/html; charset=utf-8", html.toByteArray(StandardCharsets.UTF_8))
  }

  private fun buildDynamicPreviewHtml(
    projectId: String,
    spec: DetectedProjectSpec,
    route: String,
    files: List<String>,
  ): String {
    val entrySource =
      runBlocking {
        val sourceCandidate =
          files.firstOrNull {
            it.endsWith("App.tsx") ||
              it.endsWith("App.jsx") ||
              it.endsWith("page.tsx") ||
              it.endsWith("main.py") ||
              it.endsWith("app.py") ||
              it.endsWith("server.ts") ||
              it.endsWith("index.ts") ||
              it.endsWith("index.js")
          } ?: spec.entryFile
        fileRepository.readFile(projectId, sourceCandidate).getOrNull().orEmpty().take(3500)
      }

    val cssCandidate =
      files.firstOrNull { it.endsWith(".css", ignoreCase = true) }
    val customCss =
      if (cssCandidate != null) {
        runBlocking { fileRepository.readFile(projectId, cssCandidate).getOrNull().orEmpty().take(2000) }
      } else {
        ""
      }

    val routeLinks =
      spec.detectedRoutes.joinToString("") { r ->
        val activeClass = if (r == route) "route-pill active" else "route-pill"
        "<a class=\"$activeClass\" href=\"$r\">${escapeHtml(r)}</a>"
      }

    val cliBlock =
      if (latestCliOutput.isNotEmpty()) {
        "<section class=\"panel\"><h2>Sandbox Stream Output</h2><pre>${escapeHtml(latestCliOutput.joinToString("\n"))}</pre></section>"
      } else {
        ""
      }

    val safeSource = escapeHtml(entrySource.ifBlank { "// Workspace ready" })
    val fileBadges =
      files.take(12).joinToString("") { f -> "<span class=\"file-chip\">${escapeHtml(f)}</span>" }

    val pageTitle = "${spec.frameworkSummary} · $route"
    val rawHtml =
      """
      <!doctype html>
      <html lang="en">
      <head>
        <meta charset="utf-8" />
        <meta name="viewport" content="width=device-width, initial-scale=1.0" />
        <title>${escapeHtml(pageTitle)}</title>
        <style>
          :root { color-scheme: dark light; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; }
          body { margin: 0; padding: 16px; background: #0f1115; color: #f1f3f5; }
          .shell-card { max-width: 960px; margin: 0 auto; border: 1px solid #2b303b; border-radius: 10px; background: #161920; padding: 16px; }
          .top-row { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: 8px; border-bottom: 1px solid #2b303b; padding-bottom: 12px; }
          .badge { font-family: monospace; font-size: 11px; padding: 4px 8px; border-radius: 6px; background: #1e293b; color: #38bdf8; border: 1px solid #334155; }
          .live-dot { color: #34d399; font-family: monospace; font-size: 11px; }
          .routes { display: flex; flex-wrap: wrap; gap: 6px; margin: 12px 0; }
          .route-pill { text-decoration: none; font-family: monospace; font-size: 12px; padding: 5px 10px; border-radius: 6px; border: 1px solid #2b303b; color: #cbd5e1; background: #111318; }
          .route-pill.active { border-color: #38bdf8; color: #38bdf8; background: #0f172a; }
          .panel { margin-top: 12px; border: 1px solid #2b303b; border-radius: 8px; padding: 12px; background: #111318; }
          .panel h2 { margin: 0 0 8px 0; font-size: 13px; text-transform: uppercase; letter-spacing: 0.04em; color: #94a3b8; }
          pre { margin: 0; overflow-x: auto; font-family: monospace; font-size: 12px; line-height: 1.45; color: #e2e8f0; white-space: pre-wrap; }
          .files { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
          .file-chip { font-family: monospace; font-size: 11px; padding: 3px 7px; border-radius: 4px; background: #1e222b; color: #cbd5e1; }
          /* Workspace stylesheet preview (sanitized plain CSS if present) */
          ${customCss.replace("</style", "/* blocked */")}
        </style>
      </head>
      <body>
        <main class="shell-card">
          <div class="top-row">
            <div>
              <span class="badge">${escapeHtml(spec.runtimeKind.badgeLabel)}</span>
              <h1 style="margin:8px 0 2px 0;font-size:18px;">${escapeHtml(spec.frameworkSummary)}</h1>
              <div style="font-family:monospace;font-size:12px;color:#94a3b8;">Route: ${escapeHtml(route)} · Entry: ${escapeHtml(spec.entryFile)}</div>
            </div>
            <div class="live-dot">● LIVE · v${reloadVersion.get()}</div>
          </div>
          <nav class="routes">$routeLinks</nav>
          $cliBlock
          <section class="panel">
            <h2>Active Route Snapshot (${escapeHtml(route)})</h2>
            <pre>$safeSource</pre>
          </section>
          <section class="panel">
            <h2>Workspace Files (${files.size})</h2>
            <div class="files">$fileBadges</div>
          </section>
        </main>
      </body>
      </html>
      """.trimIndent()

    return injectHotReloadScript(rawHtml)
  }

  private fun injectHotReloadScript(html: String): String {
    val script =
      """
      <script>
      (function() {
        var current = "${reloadVersion.get()}";
        setInterval(function() {
          if (document.hidden) return;
          fetch("/__shellpilot_reload_token", { cache: "no-store" })
            .then(function(r) { return r.text(); })
            .then(function(tok) {
              if (tok && tok.trim() !== current) {
                window.location.reload();
              }
            })
            .catch(function() {});
        }, 2500);
      })();
      </script>
      """.trimIndent()
    return if (html.contains("</body>", ignoreCase = true)) {
      html.replace("</body>", "$script</body>", ignoreCase = true)
    } else {
      "$html\n$script"
    }
  }

  private fun writeHttpResponse(
    socket: Socket,
    statusCode: Int,
    contentType: String,
    body: ByteArray,
  ) {
    val reason =
      when (statusCode) {
        200 -> "OK"
        404 -> "Not Found"
        else -> "Error"
      }
    val headers =
      buildString {
        append("HTTP/1.1 $statusCode $reason\r\n")
        append("Content-Type: $contentType\r\n")
        append("Content-Length: ${body.size}\r\n")
        append("Cache-Control: no-store, max-age=0\r\n")
        append("X-Content-Type-Options: nosniff\r\n")
        append("Connection: close\r\n\r\n")
      }.toByteArray(StandardCharsets.US_ASCII)

    runCatching {
      val out = socket.getOutputStream()
      out.write(headers)
      out.write(body)
      out.flush()
    }
  }

  private fun sanitizeRequestPath(raw: String): String {
    val cleaned = raw.trim().replace('\\', '/')
    if (cleaned.isEmpty() || !cleaned.startsWith("/")) return "/"
    val normalized =
      cleaned.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/")
    return if (normalized.isEmpty()) "/" else "/$normalized"
  }

  private fun readLineAscii(input: BufferedInputStream): String? {
    val buf = ByteArrayOutputStream()
    while (true) {
      val b = input.read()
      if (b == -1) {
        return if (buf.size() == 0) null else buf.toString(StandardCharsets.UTF_8.name()).trimEnd('\r')
      }
      if (b == '\n'.code) {
        return buf.toString(StandardCharsets.UTF_8.name()).trimEnd('\r')
      }
      buf.write(b)
      if (buf.size() > 8192) break
    }
    return buf.toString(StandardCharsets.UTF_8.name()).trimEnd('\r')
  }

  private fun guessMimeType(path: String): String {
    val lower = path.lowercase()
    return when {
      lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html; charset=utf-8"
      lower.endsWith(".css") -> "text/css; charset=utf-8"
      lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript; charset=utf-8"
      lower.endsWith(".json") -> "application/json; charset=utf-8"
      lower.endsWith(".svg") -> "image/svg+xml"
      lower.endsWith(".txt") || lower.endsWith(".md") -> "text/plain; charset=utf-8"
      else -> "text/plain; charset=utf-8"
    }
  }

  private fun escapeHtml(input: String): String =
    buildString(input.length) {
      for (c in input) {
        when (c) {
          '<' -> append("&lt;")
          '>' -> append("&gt;")
          '&' -> append("&amp;")
          '"' -> append("&quot;")
          '\'' -> append("&#39;")
          else -> append(c)
        }
      }
    }

  private fun escapeJson(input: String): String =
    input.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
}
