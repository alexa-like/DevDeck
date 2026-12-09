package com.shellpilot.app.data.git

import com.shellpilot.app.data.local.db.GitBaselineEntity
import com.shellpilot.app.data.local.db.WorkspaceDao
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.GitHubBranch
import com.shellpilot.app.domain.model.GitHubProfile
import com.shellpilot.app.domain.model.GitHubPullRequest
import com.shellpilot.app.domain.model.GitHubRepoSummary
import com.shellpilot.app.domain.model.GitWorkspaceSyncState
import com.shellpilot.app.domain.repository.GitSyncPort
import com.shellpilot.app.domain.repository.KeyVaultRepository
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject

/**
 * Real GitHub REST API client powered by OkHttp + credentials stored strictly inside [SecureKeyVault].
 * Supports listing repositories, pulling remote trees into a path-sanitized workspace,
 * inspecting modified/added files, and committing/pushing changes when approved via HITL.
 */
class GitHubRepositoryClient(
  private val keyVault: KeyVaultRepository,
  private val fileRepository: WorkspaceFileRepository,
  private val okHttpClient: OkHttpClient = OkHttpClient(),
  private val apiBaseUrl: String = DEFAULT_GITHUB_API_URL,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val workspaceDao: WorkspaceDao? = null,
) : GitSyncPort {

  private val boundRepos = ConcurrentHashMap<String, Pair<String, String>>()
  private val baselineContents = ConcurrentHashMap<String, MutableMap<String, String>>()
  @Volatile private var accessTokenRefreshHandler: (suspend () -> Unit)? = null

  init {
    val clean = apiBaseUrl.trimEnd('/')
    val isAllowedLocalTest =
      clean.startsWith("http://localhost") || clean.startsWith("http://127.0.0.1")
    require(clean.startsWith("https://") || isAllowedLocalTest) {
      "GitHub API endpoint must use HTTPS."
    }
  }

  suspend fun fetchAuthenticatedProfile(): Result<GitHubProfile> =
    withContext(ioDispatcher) {
      runCatching {
        val token = requireToken()
        val body = executeGet("/user", token, accept = ACCEPT_JSON)
        val obj = JSONObject(body)
        GitHubProfile(
          username = obj.optString("login", "github-user"),
          displayName = obj.optString("name", "").ifBlank { null },
          avatarUrl = obj.optString("avatar_url", "").ifBlank { null },
          scopes = listOf("repo", "read:user"),
          isConnected = true,
        )
      }
    }

  override suspend fun listRepositories(): Result<List<GitHubRepoSummary>> =
    withContext(ioDispatcher) {
      runCatching {
        val token = requireToken()
        val body =
          executeGet(
            "/user/repos?sort=updated&per_page=25&affiliation=owner,collaborator,organization_member",
            token,
            accept = ACCEPT_JSON,
          )
        val arr = JSONArray(body)
        buildList(arr.length()) {
          for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            add(
              GitHubRepoSummary(
                id = item.optLong("id", i.toLong()),
                fullName = item.getString("full_name"),
                name = item.optString("name", item.getString("full_name")),
                defaultBranch = item.optString("default_branch", "main"),
                isPrivate = item.optBoolean("private", false),
                description = item.optString("description", ""),
                htmlUrl = item.optString("html_url", ""),
              )
            )
          }
        }
      }
    }

  override suspend fun pullRepositoryIntoWorkspace(
    projectId: String,
    repoFullName: String,
    branch: String,
  ): Result<Int> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanRepo = sanitizeRepoFullName(repoFullName)
        val token = requireToken()
        val encodedBranch = encodeSegment(branch)
        val treeBody =
          executeGet(
            "/repos/$cleanRepo/git/trees/$encodedBranch?recursive=1",
            token,
            accept = ACCEPT_JSON,
          )
        val treeObj = JSONObject(treeBody)
        val entries = treeObj.optJSONArray("tree") ?: JSONArray()

        val eligibleBlobs = mutableListOf<String>()
        for (i in 0 until entries.length()) {
          val entry = entries.getJSONObject(i)
          val type = entry.optString("type")
          val path = entry.optString("path")
          val size = entry.optLong("size", 0L)
          if (type == "blob" && isTextCodeFile(path) && size <= MAX_PULL_FILE_BYTES) {
            eligibleBlobs.add(path)
          }
          if (eligibleBlobs.size >= MAX_PULL_FILES) break
        }

        val snapshot = ConcurrentHashMap<String, String>()
        val existingNodes = fileRepository.listDir(projectId, ".", depth = 6).getOrNull().orEmpty()
        for (node in existingNodes) {
          if (!node.isDirectory) {
            fileRepository.readFile(projectId, node.path).getOrNull()?.let { existingContent ->
              snapshot[node.path] = existingContent
            }
          }
        }

        var writtenCount = 0
        for (path in eligibleBlobs) {
          val encodedPath = encodeRepoPath(path)
          val content =
            executeGet(
              "/repos/$cleanRepo/contents/$encodedPath?ref=$encodedBranch",
              token,
              accept = ACCEPT_RAW,
            )
          fileRepository.writeFile(projectId, path, content).getOrThrow()
          snapshot[path] = content
          writtenCount++
        }

        boundRepos[projectId] = cleanRepo to branch
        baselineContents[projectId] = snapshot
        persistRepoState(projectId, cleanRepo, branch, snapshot)
        writtenCount
      }
    }

  override suspend fun inspectWorkspaceStatus(projectId: String): Result<GitWorkspaceSyncState> =
    withContext(ioDispatcher) {
      runCatching {
        hydrateRepoStateIfNeeded(projectId)
        val nodes = fileRepository.listDir(projectId, ".", depth = 6).getOrThrow()
        val files = nodes.filter { !it.isDirectory }.map { it.path }
        val baseline = baselineContents[projectId].orEmpty()

        val modified = mutableListOf<String>()
        val added = mutableListOf<String>()

        for (path in files) {
          val content = fileRepository.readFile(projectId, path).getOrNull() ?: continue
          val prev = baseline[path]
          when {
            baseline.isEmpty() -> modified.add(path)
            prev == null -> added.add(path)
            prev != content -> modified.add(path)
          }
        }

        val binding = boundRepos[projectId]
        GitWorkspaceSyncState(
          boundRepoFullName = binding?.first,
          branch = binding?.second ?: "main",
          modifiedFiles = modified,
          addedFiles = added,
          lastSyncMessage =
            if (binding != null) "Tracking ${binding.first}@${binding.second}"
            else "No GitHub repo pulled into this workspace yet.",
        )
      }
    }

  override suspend fun commitAndPushWorkspace(
    projectId: String,
    repoFullName: String,
    branch: String,
    commitMessage: String,
  ): Result<String> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanRepo = sanitizeRepoFullName(repoFullName)
        val token = requireToken()
        val status = inspectWorkspaceStatus(projectId).getOrThrow()
        val candidateFiles = (status.modifiedFiles + status.addedFiles).distinct().take(MAX_PUSH_FILES)
        if (candidateFiles.isEmpty()) {
          return@runCatching "Workspace matches $cleanRepo@$branch; nothing to push."
        }

        val baseline = baselineContents.getOrPut(projectId) { ConcurrentHashMap() }
        var pushedCount = 0

        for (path in candidateFiles) {
          val content = fileRepository.readFile(projectId, path).getOrThrow()
          val encodedPath = encodeRepoPath(path)
          val existingSha = fetchExistingFileSha(cleanRepo, encodedPath, branch, token)

          val bodyJson =
            JSONObject().apply {
              put("message", commitMessage.ifBlank { "Update $path via ShellPilot" })
              put("content", content.encodeUtf8().base64())
              put("branch", branch)
              if (existingSha != null) {
                put("sha", existingSha)
              }
            }

          executePut("/repos/$cleanRepo/contents/$encodedPath", token, bodyJson.toString())
          baseline[path] = content
          pushedCount++
        }

        boundRepos[projectId] = cleanRepo to branch
        persistRepoState(projectId, cleanRepo, branch, baseline)
        "Pushed $pushedCount file(s) to $cleanRepo@$branch."
      }
    }

  override suspend fun listBranches(repoFullName: String): Result<List<GitHubBranch>> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanRepo = sanitizeRepoFullName(repoFullName)
        val token = requireToken()
        val body = executeGet("/repos/$cleanRepo/branches?per_page=50", token, accept = ACCEPT_JSON)
        val arr = JSONArray(body)
        buildList(arr.length()) {
          for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val name = item.getString("name")
            val commitObj = item.optJSONObject("commit")
            val sha = commitObj?.optString("sha", "").orEmpty()
            val isProtected = item.optBoolean("protected", false)
            add(
              GitHubBranch(
                name = name,
                sha = sha,
                isProtected = isProtected,
                isDefault = (name == "main" || name == "master"),
              )
            )
          }
        }
      }
    }

  override suspend fun createBranch(
    repoFullName: String,
    newBranchName: String,
    sourceBranch: String,
  ): Result<GitHubBranch> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanRepo = sanitizeRepoFullName(repoFullName)
        val token = requireToken()
        val cleanBranchName = newBranchName.trim().removePrefix("refs/heads/")
        require(cleanBranchName.isNotBlank()) { "Branch name cannot be blank." }
        require(!cleanBranchName.contains(" ")) { "Branch name cannot contain spaces." }

        val cleanSource = sourceBranch.trim().ifBlank { "main" }
        // 1. Fetch source branch SHA
        val branchInfoBody =
          executeGet("/repos/$cleanRepo/branches/${encodeSegment(cleanSource)}", token, accept = ACCEPT_JSON)
        val branchObj = JSONObject(branchInfoBody)
        val sourceSha =
          branchObj.optJSONObject("commit")?.optString("sha", "").orEmpty()
        require(sourceSha.isNotBlank()) { "Could not determine head commit SHA for '$cleanSource'." }

        // 2. Create git ref
        val refPayload =
          JSONObject().apply {
            put("ref", "refs/heads/$cleanBranchName")
            put("sha", sourceSha)
          }.toString()

        val createRefBody = executePost("/repos/$cleanRepo/git/refs", token, refPayload)
        val createdObj = JSONObject(createRefBody)
        val createdSha =
          createdObj.optJSONObject("object")?.optString("sha", sourceSha) ?: sourceSha

        GitHubBranch(
          name = cleanBranchName,
          sha = createdSha,
          isProtected = false,
          isDefault = false,
        )
      }
    }

  override suspend fun listPullRequests(
    repoFullName: String,
    state: String,
  ): Result<List<GitHubPullRequest>> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanRepo = sanitizeRepoFullName(repoFullName)
        val token = requireToken()
        val cleanState = if (state.lowercase() in setOf("open", "closed", "all")) state.lowercase() else "open"
        val body =
          executeGet(
            "/repos/$cleanRepo/pulls?state=$cleanState&sort=updated&direction=desc&per_page=30",
            token,
            accept = ACCEPT_JSON,
          )
        val arr = JSONArray(body)
        buildList(arr.length()) {
          for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val headObj = item.optJSONObject("head")
            val baseObj = item.optJSONObject("base")
            val userObj = item.optJSONObject("user")
            add(
              GitHubPullRequest(
                number = item.getInt("number"),
                title = item.optString("title", "Untitled PR"),
                body = item.optString("body", ""),
                headBranch = headObj?.optString("ref", "").orEmpty(),
                baseBranch = baseObj?.optString("ref", "main").orEmpty(),
                htmlUrl = item.optString("html_url", ""),
                state = item.optString("state", "open"),
                authorUsername = userObj?.optString("login", "").orEmpty(),
                createdAt = item.optString("created_at", ""),
                isDraft = item.optBoolean("draft", false),
              )
            )
          }
        }
      }
    }

  override suspend fun createPullRequest(
    repoFullName: String,
    title: String,
    body: String,
    headBranch: String,
    baseBranch: String,
    isDraft: Boolean,
  ): Result<GitHubPullRequest> =
    withContext(ioDispatcher) {
      runCatching {
        val cleanRepo = sanitizeRepoFullName(repoFullName)
        val token = requireToken()
        val cleanTitle = title.trim()
        require(cleanTitle.isNotBlank()) { "Pull request title cannot be blank." }
        val cleanHead = headBranch.trim()
        val cleanBase = baseBranch.trim().ifBlank { "main" }
        require(cleanHead.isNotBlank()) { "Head branch cannot be blank." }

        val payload =
          JSONObject().apply {
            put("title", cleanTitle)
            put("body", body.trim())
            put("head", cleanHead)
            put("base", cleanBase)
            put("draft", isDraft)
          }.toString()

        val respBody = executePost("/repos/$cleanRepo/pulls", token, payload)
        val item = JSONObject(respBody)
        val headObj = item.optJSONObject("head")
        val baseObj = item.optJSONObject("base")
        val userObj = item.optJSONObject("user")

        GitHubPullRequest(
          number = item.getInt("number"),
          title = item.optString("title", cleanTitle),
          body = item.optString("body", body),
          headBranch = headObj?.optString("ref", cleanHead).orEmpty(),
          baseBranch = baseObj?.optString("ref", cleanBase).orEmpty(),
          htmlUrl = item.optString("html_url", ""),
          state = item.optString("state", "open"),
          authorUsername = userObj?.optString("login", "").orEmpty(),
          createdAt = item.optString("created_at", ""),
          isDraft = item.optBoolean("draft", isDraft),
        )
      }
    }

  private suspend fun persistRepoState(
    projectId: String,
    repoFullName: String,
    branch: String,
    snapshot: Map<String, String>,
  ) {
    val dao = workspaceDao ?: return
    dao.updateRepoBinding(projectId, repoFullName, branch, System.currentTimeMillis())
    val entities =
      snapshot.entries.map { (path, content) ->
        GitBaselineEntity(projectId = projectId, relativePath = path, contentText = content)
      }
    dao.replaceBaselinesForProject(projectId, entities)
  }

  private suspend fun hydrateRepoStateIfNeeded(projectId: String) {
    val dao = workspaceDao ?: return
    if (!boundRepos.containsKey(projectId)) {
      val proj = dao.getProjectById(projectId)
      val repo = proj?.boundRepoFullName
      if (!repo.isNullOrBlank()) {
        boundRepos[projectId] = repo to proj.branch
      }
    }
    if (!baselineContents.containsKey(projectId)) {
      val rows = dao.getBaselinesForProject(projectId)
      if (rows.isNotEmpty()) {
        val restored = ConcurrentHashMap<String, String>()
        rows.forEach { restored[it.relativePath] = it.contentText }
        baselineContents[projectId] = restored
      }
    }
  }

  fun getBoundRepo(projectId: String): Pair<String, String>? = boundRepos[projectId]

  fun setAccessTokenRefreshHandler(handler: suspend () -> Unit) {
    accessTokenRefreshHandler = handler
  }

  private fun fetchExistingFileSha(
    cleanRepo: String,
    encodedPath: String,
    branch: String,
    token: String,
  ): String? {
    val request =
      baseRequest("/repos/$cleanRepo/contents/$encodedPath?ref=${encodeSegment(branch)}", token, ACCEPT_JSON)
        .get()
        .build()
    okHttpClient.newCall(request).execute().use { response ->
      if (response.code == 404) return null
      val bodyText = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IllegalStateException("GitHub lookup error ${response.code}: ${extractGitHubError(bodyText)}")
      }
      return JSONObject(bodyText).optString("sha", "").ifBlank { null }
    }
  }

  private fun executeGet(pathAndQuery: String, token: String, accept: String): String {
    val request = baseRequest(pathAndQuery, token, accept).get().build()
    okHttpClient.newCall(request).execute().use { response ->
      val bodyText = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IllegalStateException("GitHub HTTP ${response.code}: ${extractGitHubError(bodyText)}")
      }
      return bodyText
    }
  }

  private fun executePut(path: String, token: String, jsonBody: String): String {
    val mediaType = "application/json; charset=utf-8".toMediaType()
    val request =
      baseRequest(path, token, ACCEPT_JSON)
        .put(jsonBody.toRequestBody(mediaType))
        .build()
    okHttpClient.newCall(request).execute().use { response ->
      val bodyText = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IllegalStateException("GitHub push HTTP ${response.code}: ${extractGitHubError(bodyText)}")
      }
      return bodyText
    }
  }

  private fun executePost(path: String, token: String, jsonBody: String): String {
    val mediaType = "application/json; charset=utf-8".toMediaType()
    val request =
      baseRequest(path, token, ACCEPT_JSON)
        .post(jsonBody.toRequestBody(mediaType))
        .build()
    okHttpClient.newCall(request).execute().use { response ->
      val bodyText = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IllegalStateException("GitHub POST HTTP ${response.code}: ${extractGitHubError(bodyText)}")
      }
      return bodyText
    }
  }

  private fun baseRequest(pathAndQuery: String, token: String, accept: String): Request.Builder {
    val cleanBase = apiBaseUrl.trimEnd('/')
    return Request.Builder()
      .url("$cleanBase$pathAndQuery")
      .header("Authorization", "Bearer $token")
      .header("Accept", accept)
      .header("X-GitHub-Api-Version", "2022-11-28")
      .header("User-Agent", "ShellPilot-Android")
  }

  private suspend fun requireToken(): String {
    accessTokenRefreshHandler?.invoke()
    return keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_PAT)
      ?: throw IllegalStateException("GitHub credential not bound. Sign in with GitHub or store a PAT in Keys Vault.")
  }

  private fun extractGitHubError(body: String): String {
    return runCatching { JSONObject(body).optString("message", body) }
      .getOrDefault(body)
      .take(160)
  }

  private fun sanitizeRepoFullName(repoFullName: String): String {
    val trimmed = repoFullName.trim()
    require(REPO_NAME_REGEX.matches(trimmed)) {
      "Invalid GitHub repository slug '$repoFullName'. Expected 'owner/repo'."
    }
    return trimmed
  }

  private fun encodeSegment(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20")

  private fun encodeRepoPath(path: String): String =
    path.split('/').joinToString("/") { segment -> encodeSegment(segment) }

  private fun isTextCodeFile(path: String): Boolean {
    if (path.startsWith(".git/") || path.contains("node_modules/")) return false
    val lower = path.lowercase()
    return BINARY_EXTENSIONS.none { lower.endsWith(it) }
  }

  companion object {
    const val DEFAULT_GITHUB_API_URL = "https://api.github.com"
    private const val ACCEPT_JSON = "application/vnd.github+json"
    private const val ACCEPT_RAW = "application/vnd.github.raw+json"
    private const val MAX_PULL_FILES = 40
    private const val MAX_PUSH_FILES = 15
    private const val MAX_PULL_FILE_BYTES = 200_000L
    private val REPO_NAME_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val BINARY_EXTENSIONS =
      setOf(
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".jar", ".zip", ".gz",
        ".so", ".dll", ".exe", ".pdf", ".woff", ".woff2", ".ttf", ".otf",
      )
  }
}
