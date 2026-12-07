package com.shellpilot.app.domain.preview

import com.shellpilot.app.domain.model.DetectedProjectSpec
import com.shellpilot.app.domain.model.PreviewOutputMode
import com.shellpilot.app.domain.model.ProjectRuntimeKind
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import org.json.JSONObject

/**
 * Inspects workspace files to classify the project runtime, dependency install command,
 * dev-server startup command, default port, and navigable routes.
 */
class ProjectDetector(
  private val fileRepository: WorkspaceFileRepository,
) {

  suspend fun detect(projectId: String): DetectedProjectSpec? {
    val nodes =
      fileRepository
        .listDir(projectId, ".", depth = 5)
        .getOrNull()
        .orEmpty()
        .filter { !it.isDirectory }

    if (nodes.isEmpty()) return null
    val paths = nodes.map { it.path }
    val pathSet = paths.toSet()

    val packageJsonPath =
      paths.firstOrNull { it.equals("package.json", ignoreCase = true) }
        ?: paths.firstOrNull { it.endsWith("/package.json", ignoreCase = true) }
    if (packageJsonPath != null) {
      val pkgContent = fileRepository.readFile(projectId, packageJsonPath).getOrNull().orEmpty()
      val pkgSpec = detectNodeOrFrontendProject(projectId, packageJsonPath, pkgContent, paths)
      if (pkgSpec != null) return pkgSpec
    }

    val htmlEntry =
      paths.firstOrNull { it.equals("index.html", ignoreCase = true) }
        ?: paths.firstOrNull { it.endsWith("/index.html", ignoreCase = true) }
        ?: paths.firstOrNull { it.endsWith(".html", ignoreCase = true) }
    if (htmlEntry != null) {
      val routes = extractRoutesFromPaths(paths, extraDefaults = listOf("/"))
      return DetectedProjectSpec(
        runtimeKind = ProjectRuntimeKind.STATIC_WEB,
        outputMode = PreviewOutputMode.WEB_URL,
        installCommand = null,
        startCommand = "python3 -m http.server 8080 --bind 0.0.0.0",
        defaultPort = 8080,
        entryFile = htmlEntry,
        detectedRoutes = routes,
        frameworkSummary = "Static HTML / CSS / JS",
      )
    }

    val requirementsPath =
      paths.firstOrNull { it.equals("requirements.txt", ignoreCase = true) }
        ?: paths.firstOrNull { it.equals("pyproject.toml", ignoreCase = true) }
    val pythonFiles = paths.filter { it.endsWith(".py", ignoreCase = true) }
    if (pythonFiles.isNotEmpty() || requirementsPath != null) {
      return detectPythonProject(projectId, requirementsPath, pythonFiles)
    }

    val cargoToml = paths.firstOrNull { it.endsWith("Cargo.toml", ignoreCase = true) }
    if (cargoToml != null) {
      val cargoContent = fileRepository.readFile(projectId, cargoToml).getOrNull().orEmpty()
      val isWeb =
        cargoContent.contains("axum") ||
          cargoContent.contains("actix-web") ||
          cargoContent.contains("rocket") ||
          cargoContent.contains("warp")
      return DetectedProjectSpec(
        runtimeKind = ProjectRuntimeKind.RUST_CLI,
        outputMode = if (isWeb) PreviewOutputMode.WEB_URL else PreviewOutputMode.CLI_STREAM,
        installCommand = "cargo fetch",
        startCommand = "cargo run",
        defaultPort = if (isWeb) 8080 else 0,
        entryFile = cargoToml,
        detectedRoutes = if (isWeb) listOf("/", "/health") else listOf("/"),
        frameworkSummary = if (isWeb) "Rust Web Service (Cargo)" else "Rust Cargo Project",
      )
    }

    val goMod = paths.firstOrNull { it.equals("go.mod", ignoreCase = true) }
    if (goMod != null) {
      val mainGo = paths.firstOrNull { it.endsWith("main.go", ignoreCase = true) } ?: goMod
      val goContent = fileRepository.readFile(projectId, mainGo).getOrNull().orEmpty()
      val isHttp = goContent.contains("net/http") || goContent.contains("gin") || goContent.contains("fiber")
      return DetectedProjectSpec(
        runtimeKind = ProjectRuntimeKind.GO_SERVICE,
        outputMode = if (isHttp) PreviewOutputMode.WEB_URL else PreviewOutputMode.CLI_STREAM,
        installCommand = "go mod download",
        startCommand = "go run .",
        defaultPort = if (isHttp) 8080 else 0,
        entryFile = mainGo,
        detectedRoutes = if (isHttp) listOf("/", "/health") else listOf("/"),
        frameworkSummary = if (isHttp) "Go HTTP Service" else "Go CLI Program",
      )
    }

    // Fallback check for standalone TS/JS files without package.json
    val tsOrJs =
      paths.firstOrNull {
        it.endsWith("index.ts", ignoreCase = true) ||
          it.endsWith("server.ts", ignoreCase = true) ||
          it.endsWith("server.js", ignoreCase = true) ||
          it.endsWith("index.js", ignoreCase = true)
      }
    if (tsOrJs != null && !pathSet.contains("package.json")) {
      val code = fileRepository.readFile(projectId, tsOrJs).getOrNull().orEmpty()
      val routes = extractRoutesFromCode(code)
      return DetectedProjectSpec(
        runtimeKind = ProjectRuntimeKind.NODE_API,
        outputMode = PreviewOutputMode.WEB_URL,
        installCommand = null,
        startCommand = "node $tsOrJs",
        defaultPort = 3000,
        entryFile = tsOrJs,
        detectedRoutes = routes,
        frameworkSummary = "Node.js Runtime",
      )
    }

    return null
  }

  private suspend fun detectNodeOrFrontendProject(
    projectId: String,
    packageJsonPath: String,
    pkgRaw: String,
    allPaths: List<String>,
  ): DetectedProjectSpec? {
    val pkgJson = runCatching { JSONObject(pkgRaw) }.getOrNull()
    val deps = pkgJson?.optJSONObject("dependencies")
    val devDeps = pkgJson?.optJSONObject("devDependencies")
    val scripts = pkgJson?.optJSONObject("scripts")

    fun hasDep(name: String): Boolean =
      (deps?.has(name) == true) || (devDeps?.has(name) == true) || pkgRaw.contains("\"$name\"")

    val hasNext =
      hasDep("next") || allPaths.any { it.contains("next.config.", ignoreCase = true) }
    val hasVite =
      hasDep("vite") || allPaths.any { it.contains("vite.config.", ignoreCase = true) }
    val hasReact = hasDep("react") || allPaths.any { it.endsWith(".tsx") || it.endsWith(".jsx") }
    val hasExpressOrBackend =
      hasDep("express") ||
        hasDep("fastify") ||
        hasDep("hono") ||
        hasDep("koa") ||
        hasDep("@nestjs/core")

    val extractedRoutes = LinkedHashSet<String>()
    extractedRoutes.add("/")
    allPaths
      .filter {
        it.endsWith(".tsx") || it.endsWith(".jsx") || it.endsWith(".ts") || it.endsWith(".js")
      }
      .take(10)
      .forEach { filePath ->
        val content = fileRepository.readFile(projectId, filePath).getOrNull().orEmpty()
        extractedRoutes.addAll(extractRoutesFromCode(content))
      }
    extractedRoutes.addAll(extractRoutesFromPaths(allPaths))

    val devScript = scripts?.optString("dev").orEmpty()
    val startScript = scripts?.optString("start").orEmpty()

    return when {
      hasNext -> {
        val port = extractPortFromScript(devScript) ?: 3000
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.NEXT_JS,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = "npm install",
          startCommand = "npx next dev -H 0.0.0.0 -p $port",
          defaultPort = port,
          entryFile = packageJsonPath,
          detectedRoutes = extractedRoutes.toList().take(8),
          frameworkSummary = "Next.js Full-Stack App",
        )
      }

      hasVite || (hasReact && !hasExpressOrBackend) -> {
        val port = extractPortFromScript(devScript) ?: 5173
        val cmd =
          if (devScript.isNotBlank()) "npm run dev -- --host 0.0.0.0 --port $port"
          else "npx vite --host 0.0.0.0 --port $port"
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.REACT_VITE,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = "npm install",
          startCommand = cmd,
          defaultPort = port,
          entryFile = packageJsonPath,
          detectedRoutes = extractedRoutes.toList().take(8),
          frameworkSummary = if (hasVite) "React + Vite App" else "React Web App",
        )
      }

      hasExpressOrBackend || startScript.isNotBlank() || devScript.isNotBlank() -> {
        val port = extractPortFromScript(devScript.ifBlank { startScript }) ?: 3000
        val cmd =
          when {
            devScript.isNotBlank() -> "npm run dev"
            startScript.isNotBlank() -> "npm start"
            else -> "node index.js"
          }
        if (!extractedRoutes.contains("/health")) extractedRoutes.add("/health")
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.NODE_API,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = "npm install",
          startCommand = cmd,
          defaultPort = port,
          entryFile = packageJsonPath,
          detectedRoutes = extractedRoutes.toList().take(8),
          frameworkSummary = "Node.js / Express Server",
        )
      }

      else ->
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.NODE_API,
          outputMode = PreviewOutputMode.CLI_STREAM,
          installCommand = "npm install",
          startCommand = "node index.js",
          defaultPort = 3000,
          entryFile = packageJsonPath,
          detectedRoutes = listOf("/"),
          frameworkSummary = "Node.js Workspace",
        )
    }
  }

  private suspend fun detectPythonProject(
    projectId: String,
    requirementsPath: String?,
    pythonFiles: List<String>,
  ): DetectedProjectSpec {
    val reqText =
      requirementsPath?.let { fileRepository.readFile(projectId, it).getOrNull() }.orEmpty()
    val preferredEntry =
      pythonFiles.firstOrNull { it.endsWith("main.py") || it.endsWith("app.py") || it.endsWith("server.py") }
        ?: pythonFiles.first()
    val entryContent = fileRepository.readFile(projectId, preferredEntry).getOrNull().orEmpty()
    val combined = "$reqText\n$entryContent".lowercase()
    val moduleName = preferredEntry.substringAfterLast('/').removeSuffix(".py")

    val installCmd =
      when {
        requirementsPath?.endsWith("requirements.txt") == true -> "pip install -r $requirementsPath"
        requirementsPath?.endsWith("pyproject.toml") == true -> "pip install -e ."
        else -> null
      }

    val routes = LinkedHashSet<String>()
    routes.add("/")
    routes.addAll(extractRoutesFromCode(entryContent))

    return when {
      combined.contains("fastapi") || combined.contains("uvicorn") -> {
        routes.add("/docs")
        routes.add("/health")
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.PYTHON_WEB,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = installCmd,
          startCommand = "uvicorn $moduleName:app --host 0.0.0.0 --port 8000 --reload",
          defaultPort = 8000,
          entryFile = preferredEntry,
          detectedRoutes = routes.toList().take(8),
          frameworkSummary = "Python FastAPI Service",
        )
      }

      combined.contains("flask") -> {
        routes.add("/health")
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.PYTHON_WEB,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = installCmd,
          startCommand = "flask --app $preferredEntry run --host 0.0.0.0 --port 5000",
          defaultPort = 5000,
          entryFile = preferredEntry,
          detectedRoutes = routes.toList().take(8),
          frameworkSummary = "Python Flask App",
        )
      }

      combined.contains("django") -> {
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.PYTHON_WEB,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = installCmd,
          startCommand = "python3 manage.py runserver 0.0.0.0:8000",
          defaultPort = 8000,
          entryFile = preferredEntry,
          detectedRoutes = routes.toList().take(8),
          frameworkSummary = "Python Django Server",
        )
      }

      combined.contains("streamlit") -> {
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.PYTHON_WEB,
          outputMode = PreviewOutputMode.WEB_URL,
          installCommand = installCmd,
          startCommand = "streamlit run $preferredEntry --server.address 0.0.0.0 --server.port 8501",
          defaultPort = 8501,
          entryFile = preferredEntry,
          detectedRoutes = listOf("/"),
          frameworkSummary = "Python Streamlit App",
        )
      }

      else ->
        DetectedProjectSpec(
          runtimeKind = ProjectRuntimeKind.PYTHON_SCRIPT,
          outputMode = PreviewOutputMode.CLI_STREAM,
          installCommand = installCmd,
          startCommand = "python3 $preferredEntry",
          defaultPort = 0,
          entryFile = preferredEntry,
          detectedRoutes = listOf("/"),
          frameworkSummary = "Python Script ($preferredEntry)",
        )
    }
  }

  private fun extractRoutesFromPaths(
    paths: List<String>,
    extraDefaults: List<String> = emptyList(),
  ): List<String> {
    val routes = LinkedHashSet<String>()
    routes.addAll(extraDefaults.ifEmpty { listOf("/") })
    for (p in paths) {
      val lower = p.lowercase()
      when {
        lower.endsWith("login.html") || lower.contains("/login/") || lower.endsWith("/login.tsx") || lower.endsWith("/login.jsx") ->
          routes.add("/login")
        lower.endsWith("dashboard.html") || lower.contains("/dashboard/") || lower.endsWith("/dashboard.tsx") || lower.endsWith("/dashboard.jsx") ->
          routes.add("/dashboard")
        lower.endsWith("settings.html") || lower.contains("/settings/") || lower.endsWith("/settings.tsx") ->
          routes.add("/settings")
      }
    }
    return routes.toList().take(8)
  }

  private fun extractRoutesFromCode(content: String): List<String> {
    if (content.isBlank()) return emptyList()
    val routes = LinkedHashSet<String>()
    val regex = Regex("""(?:path\s*[:=]\s*|get\(|post\(|route\(|to=)["'](/[a-zA-Z0-9_\-/]{1,40})["']""")
    regex.findAll(content).take(8).forEach { match ->
      val candidate = match.groupValues[1]
      if (!candidate.contains("node_modules") && candidate != "//") {
        routes.add(candidate)
      }
    }
    return routes.toList()
  }

  private fun extractPortFromScript(script: String): Int? {
    val regex = Regex("""(?:--port|-p|PORT=)\s*(\d{2,5})""")
    return regex.find(script)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 80..65535 }
  }
}
