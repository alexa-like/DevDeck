package com.shellpilot.app.data.connector

import android.content.Context
import com.shellpilot.app.data.security.SecureKeyVault
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorEnvRequirement
import com.shellpilot.app.domain.model.ConnectorHealthReport
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ConnectorPermission
import com.shellpilot.app.domain.model.ConnectorToolSchema
import com.shellpilot.app.domain.model.ConnectorType
import com.shellpilot.app.domain.model.McpTransport
import com.shellpilot.app.domain.model.PluginType
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.repository.KeyVaultRepository
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent unified registry for Skills, MCP Servers, and Plugins under `filesDir/connectors/`.
 * Secrets (API keys, tokens, passwords) are never written to plain JSON — they live exclusively in
 * [KeyVaultRepository] (`EncryptedSharedPreferences`) keyed via [SecureKeyVault.connectorEnvAlias].
 */
class ConnectorRepository(
  private val connectorsDir: File,
  private val keyVault: KeyVaultRepository,
  private val mcpClient: McpClient = McpClient(),
  private val okHttpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(6, TimeUnit.SECONDS)
      .readTimeout(12, TimeUnit.SECONDS)
      .build(),
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  constructor(
    context: Context,
    keyVault: KeyVaultRepository,
    mcpClient: McpClient = McpClient(),
    okHttpClient: OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build(),
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  ) : this(
    connectorsDir = defaultDir(context),
    keyVault = keyVault,
    mcpClient = mcpClient,
    okHttpClient = okHttpClient,
    ioDispatcher = ioDispatcher,
  )

  private val mutex = Mutex()
  private val registryFile = File(connectorsDir, "registry.json")
  private val workspaceTrustFile = File(connectorsDir, "workspace_trust.json")
  private val skillsDir = File(connectorsDir, "skills")
  private val pluginsDir = File(connectorsDir, "plugins")

  private val storedById = linkedMapOf<String, ConnectorItem>()
  private val _workspaceAlwaysAllow = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
  val workspaceAlwaysAllow: StateFlow<Map<String, Set<String>>> = _workspaceAlwaysAllow.asStateFlow()

  private val _connectors = MutableStateFlow<List<ConnectorItem>>(emptyList())
  val connectors: StateFlow<List<ConnectorItem>> = _connectors.asStateFlow()

  init {
    ensureDirectories()
    loadFromDiskSync()
  }

  private fun ensureDirectories() {
    connectorsDir.mkdirs()
    skillsDir.mkdirs()
    pluginsDir.mkdirs()
  }

  suspend fun refresh() {
    mutex.withLock {
      withContext(ioDispatcher) {
        loadFromDiskSync()
        hydrateSecretsAndPublishLocked()
      }
    }
  }

  suspend fun hydrateInitialState() {
    mutex.withLock {
      withContext(ioDispatcher) {
        hydrateSecretsAndPublishLocked()
      }
    }
  }

  suspend fun installConnector(connectorId: String): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val base =
            storedById[connectorId]
              ?: CuratedConnectorCatalog.allCurated.firstOrNull { it.id == connectorId }
              ?: throw IllegalArgumentException("Connector '$connectorId' not found in catalog.")

          var resolvedMarkdown = base.skillMarkdownContent
          if (base.type == ConnectorType.SKILL && !base.sourceUrl.isNullOrBlank()) {
            fetchMarkdownInternal(base.sourceUrl).onSuccess { downloaded ->
              if (downloaded.isNotBlank()) {
                resolvedMarkdown = downloaded
              }
            }
          }

          val grantedPermissions = base.permissions.map { it.copy(granted = true) }
          val envMap = resolveMaskedEnvMapLocked(base.id, base.requiredEnvKeys, base.envVars)
          val installedItem =
            base.copy(
              isInstalled = true,
              isEnabled = true,
              skillMarkdownContent = resolvedMarkdown,
              permissions = grantedPermissions,
              envVars = envMap,
            ).let { item ->
              item.copy(connectionStatus = computeInitialStatus(item))
            }

          persistMarkdownAndManifestLocked(installedItem)
          storedById[installedItem.id] = installedItem
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[installedItem.id] ?: installedItem
        }
      }
    }

  suspend fun installCustomSkill(
    name: String,
    description: String,
    category: String = "Engineering Workflows",
    markdownContent: String,
    sourceUrl: String? = null,
    triggerKeywords: List<String> = emptyList(),
  ): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanName = name.trim()
          require(cleanName.isNotEmpty()) { "Skill name cannot be blank." }
          val cleanUrl = sourceUrl?.trim()?.takeIf { it.isNotBlank() }
          var body = markdownContent.trim()
          if (body.isBlank() && cleanUrl != null) {
            body = fetchMarkdownInternal(cleanUrl).getOrThrow()
          }
          require(body.isNotBlank()) { "Skill Markdown content or source URL is required." }

          val id = generateUniqueId("skill", cleanName)
          val keywords =
            if (triggerKeywords.isNotEmpty()) {
              triggerKeywords.map { it.trim().lowercase(Locale.US) }.filter { it.isNotEmpty() }.distinct()
            } else {
              deriveKeywords(cleanName, description, body)
            }

          val item =
            ConnectorItem(
              id = id,
              name = cleanName,
              type = ConnectorType.SKILL,
              category = category.trim().ifBlank { "Custom Skills" },
              description = description.trim().ifBlank { extractSummaryLine(body) },
              author = "Custom",
              version = "1.0.0",
              sourceUrl = cleanUrl,
              isCurated = false,
              isInstalled = true,
              isEnabled = true,
              connectionStatus = ConnectionStatus.CONNECTED,
              skillMarkdownContent = body,
              triggerKeywords = keywords,
              autoActivate = true,
            )

          persistMarkdownAndManifestLocked(item)
          storedById[item.id] = item
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[item.id] ?: item
        }
      }
    }

  suspend fun fetchSkillMarkdownFromUrl(rawUrl: String): Result<String> =
    withContext(ioDispatcher) {
      fetchMarkdownInternal(rawUrl)
    }

  suspend fun discoverMcpToolsPreview(
    transport: McpTransport,
    url: String?,
    command: String?,
    args: List<String>,
    envVars: Map<String, String>,
  ): Result<McpHandshakeResult> =
    mcpClient.initializeAndDiscoverTools(
      transport = transport,
      url = url,
      command = command,
      args = args,
      envVars = envVars,
    )

  suspend fun installCustomMcpServer(
    name: String,
    description: String,
    category: String = "MCP Servers",
    transport: McpTransport,
    url: String?,
    command: String?,
    args: List<String>,
    envVars: Map<String, String>,
    discoveredTools: List<ConnectorToolSchema> = emptyList(),
  ): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val cleanName = name.trim()
          require(cleanName.isNotEmpty()) { "MCP Server name cannot be blank." }
          val cleanUrl = url?.trim()?.takeIf { it.isNotBlank() }
          val cleanCommand = command?.trim()?.takeIf { it.isNotBlank() }
          if (transport == McpTransport.SSE_HTTP) {
            require(!cleanUrl.isNullOrBlank()) { "HTTP/SSE URL is required." }
          } else {
            require(!cleanCommand.isNullOrBlank() || cleanUrl?.startsWith("tcp://") == true) {
              "stdio command (or tcp://host:port) is required."
            }
          }

          val id = generateUniqueId("mcp", cleanName)
          val envReqs =
            envVars.keys.map { k ->
              val isSecret = isLikelySecretKey(k)
              ConnectorEnvRequirement(
                key = k,
                label = k,
                isSecret = isSecret,
                required = true,
              )
            }

          for ((key, value) in envVars) {
            if (value.isNotBlank()) {
              val alias = SecureKeyVault.connectorEnvAlias(id, key)
              keyVault.storeKey(alias, value.toCharArray()).getOrThrow()
            }
          }

          val tools =
            if (discoveredTools.isNotEmpty()) {
              discoveredTools
            } else {
              runCatching {
                mcpClient.initializeAndDiscoverTools(
                  transport = transport,
                  url = cleanUrl,
                  command = cleanCommand,
                  args = args,
                  envVars = envVars,
                ).getOrNull()?.tools
              }.getOrNull().orEmpty()
            }

          val defaultPermissions =
            buildList {
              add(
                ConnectorPermission(
                  permissionId = "${id}_exec",
                  label =
                    if (transport == McpTransport.SSE_HTTP) "Call MCP tools over HTTPS ($cleanUrl)"
                    else "Invoke local MCP server ($cleanCommand)",
                  riskLevel = if (transport == McpTransport.SSE_HTTP) RiskLevel.NETWORK else RiskLevel.SYSTEM_EXEC,
                  granted = true,
                )
              )
              if (tools.any { it.riskLevel == RiskLevel.WRITE || it.riskLevel == RiskLevel.SYSTEM_EXEC }) {
                add(
                  ConnectorPermission(
                    permissionId = "${id}_write",
                    label = "Execute mutating MCP server tools",
                    riskLevel = RiskLevel.WRITE,
                    granted = true,
                  )
                )
              }
            }

          val maskedEnv =
            envVars.mapValues { (k, v) ->
              if (v.isBlank()) ""
              else if (isLikelySecretKey(k)) maskPreview(v) else v
            }

          val status =
            if (tools.isNotEmpty() || discoveredTools.isNotEmpty()) ConnectionStatus.CONNECTED
            else ConnectionStatus.DISCONNECTED

          val item =
            ConnectorItem(
              id = id,
              name = cleanName,
              type = ConnectorType.MCP_SERVER,
              category = category.trim().ifBlank { "Custom MCP" },
              description =
                description.trim().ifBlank {
                  "Custom ${transport.label} MCP server (${cleanUrl ?: cleanCommand})"
                },
              author = "Custom",
              version = "1.0.0",
              sourceUrl = cleanUrl,
              isCurated = false,
              isInstalled = true,
              isEnabled = true,
              connectionStatus = status,
              transport = transport,
              command = cleanCommand,
              args = args.map { it.trim() }.filter { it.isNotEmpty() },
              url = cleanUrl,
              envVars = maskedEnv,
              requiredEnvKeys = envReqs,
              discoveredTools = tools,
              permissions = defaultPermissions,
            )

          storedById[item.id] = item
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[item.id] ?: item
        }
      }
    }

  suspend fun installCustomPlugin(
    manifestJson: String,
    skillMarkdownOverride: String? = null,
  ): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val obj = JSONObject(manifestJson.trim())
          val cleanName = obj.optString("name").trim()
          require(cleanName.isNotEmpty()) { "Plugin manifest must contain a non-empty 'name'." }

          val rawId = obj.optString("id").trim()
          val id =
            if (rawId.isNotEmpty() && rawId !in storedById) sanitizeId(rawId)
            else generateUniqueId("plugin", cleanName)

          val entrypoint =
            PluginType.entries.firstOrNull {
              it.name.equals(obj.optString("entrypointType"), ignoreCase = true)
            } ?: PluginType.MCP_BUNDLE

          val transport =
            McpTransport.entries.firstOrNull {
              it.name.equals(obj.optString("transport"), ignoreCase = true)
            } ?: McpTransport.SSE_HTTP

          val toolsArr = obj.optJSONArray("bundledTools") ?: obj.optJSONArray("tools")
          val tools = parseToolsJsonArray(toolsArr)
          val perms = parsePermissionsJsonArray(obj.optJSONArray("permissions"), defaultGranted = true)
          val envReqs = parseEnvReqsJsonArray(obj.optJSONArray("requiredEnvKeys"))
          val argsList = jsonArrayToStringList(obj.optJSONArray("args"))
          val bundledSkills = jsonArrayToStringList(obj.optJSONArray("bundledSkills"))
          val keywords = jsonArrayToStringList(obj.optJSONArray("triggerKeywords"))
          val skillMd =
            skillMarkdownOverride?.trim()?.takeIf { it.isNotBlank() }
              ?: obj.optString("skillMarkdownContent").ifBlank { obj.optString("skillMarkdown") }.trim()

          val item =
            ConnectorItem(
              id = id,
              name = cleanName,
              type = ConnectorType.PLUGIN,
              category = obj.optString("category", "Custom Plugins").ifBlank { "Custom Plugins" },
              description = obj.optString("description", "Custom bundled ShellPilot plugin").trim(),
              author = obj.optString("author", "Custom").ifBlank { "Custom" },
              version = obj.optString("version", "1.0.0").ifBlank { "1.0.0" },
              sourceUrl = obj.optString("sourceUrl").takeIf { it.isNotBlank() },
              isCurated = false,
              isInstalled = true,
              isEnabled = true,
              entrypointType = entrypoint,
              transport = transport,
              url = obj.optString("url").takeIf { it.isNotBlank() },
              command = obj.optString("command").takeIf { it.isNotBlank() },
              args = argsList,
              requiredEnvKeys = envReqs,
              permissions = perms,
              bundledTools = tools,
              bundledSkills = bundledSkills,
              skillMarkdownContent = skillMd,
              triggerKeywords =
                if (keywords.isNotEmpty()) keywords else deriveKeywords(cleanName, obj.optString("description"), skillMd),
              autoActivate = obj.optBoolean("autoActivate", true),
            ).let { built ->
              built.copy(connectionStatus = computeInitialStatus(built))
            }

          persistMarkdownAndManifestLocked(item, rawManifestJson = obj.toString(2))
          storedById[item.id] = item
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[item.id] ?: item
        }
      }
    }

  suspend fun uninstallConnector(connectorId: String): Result<Unit> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val existing = storedById[connectorId]
          existing?.requiredEnvKeys?.forEach { req ->
            keyVault.revokeKey(SecureKeyVault.connectorEnvAlias(connectorId, req.key))
          }
          existing?.envVars?.keys?.forEach { key ->
            keyVault.revokeKey(SecureKeyVault.connectorEnvAlias(connectorId, key))
          }
          storedById.remove(connectorId)
          File(skillsDir, "${sanitizeId(connectorId)}.md").delete()
          File(pluginsDir, sanitizeId(connectorId)).deleteRecursively()

          val trustUpdated =
            _workspaceAlwaysAllow.value
              .mapValues { (_, ids) -> ids - connectorId }
              .filterValues { it.isNotEmpty() }
          _workspaceAlwaysAllow.value = trustUpdated
          persistWorkspaceTrustLocked()
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
        }
      }
    }

  suspend fun setConnectorEnabled(connectorId: String, enabled: Boolean): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val existing =
            storedById[connectorId]
              ?: throw IllegalArgumentException("Connector '$connectorId' is not installed.")
          val nextStatus =
            if (!enabled) ConnectionStatus.DISCONNECTED
            else computeInitialStatus(existing)
          val updated = existing.copy(isEnabled = enabled, connectionStatus = nextStatus)
          storedById[connectorId] = updated
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[connectorId] ?: updated
        }
      }
    }

  suspend fun setPermissionGranted(
    connectorId: String,
    permissionId: String,
    granted: Boolean,
  ): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val existing =
            storedById[connectorId]
              ?: throw IllegalArgumentException("Connector '$connectorId' is not installed.")
          val updated =
            existing.copy(
              permissions =
                existing.permissions.map { perm ->
                  if (perm.permissionId == permissionId) perm.copy(granted = granted) else perm
                }
            )
          storedById[connectorId] = updated
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[connectorId] ?: updated
        }
      }
    }

  suspend fun updateEnvVars(
    connectorId: String,
    envVars: Map<String, String>,
  ): Result<ConnectorItem> =
    mutex.withLock {
      withContext(ioDispatcher) {
        runCatching {
          val existing =
            storedById[connectorId]
              ?: CuratedConnectorCatalog.allCurated.firstOrNull { it.id == connectorId }?.copy(
                isInstalled = true,
                isEnabled = true,
                permissions = CuratedConnectorCatalog.allCurated.first { it.id == connectorId }.permissions.map {
                  it.copy(granted = true)
                },
              )
              ?: throw IllegalArgumentException("Unknown connector '$connectorId'.")

          for ((key, rawVal) in envVars) {
            val cleanKey = key.trim()
            if (cleanKey.isEmpty()) continue
            val alias = SecureKeyVault.connectorEnvAlias(connectorId, cleanKey)
            val cleanVal = rawVal.trim()
            if (cleanVal.isEmpty()) {
              keyVault.revokeKey(alias)
            } else {
              keyVault.storeKey(alias, cleanVal.toCharArray()).getOrThrow()
            }
          }

          val mergedReqs =
            (existing.requiredEnvKeys.map { it.key } + envVars.keys)
              .distinct()
              .map { key ->
                existing.requiredEnvKeys.firstOrNull { it.key == key }
                  ?: ConnectorEnvRequirement(
                    key = key,
                    label = key,
                    isSecret = isLikelySecretKey(key),
                    required = true,
                  )
              }

          val resolvedEnv = resolveMaskedEnvMapLocked(connectorId, mergedReqs, existing.envVars)
          val updated =
            existing.copy(
              requiredEnvKeys = mergedReqs,
              envVars = resolvedEnv,
            ).let { item ->
              item.copy(
                connectionStatus =
                  if (item.missingRequiredEnvKeys.isNotEmpty()) ConnectionStatus.AUTH_REQUIRED
                  else if (item.connectionStatus == ConnectionStatus.CONNECTED) ConnectionStatus.CONNECTED
                  else ConnectionStatus.DISCONNECTED,
                lastError = null,
              )
            }

          persistMarkdownAndManifestLocked(updated)
          storedById[connectorId] = updated
          persistRegistryLocked()
          hydrateSecretsAndPublishLocked()
          storedById[connectorId] ?: updated
        }
      }
    }

  suspend fun testConnection(connectorId: String): Result<ConnectorHealthReport> =
    withContext(ioDispatcher) {
      val snapshot =
        _connectors.value.firstOrNull { it.id == connectorId }
          ?: return@withContext Result.failure(IllegalArgumentException("Connector '$connectorId' not found."))

      if (!snapshot.isInstalled) {
        return@withContext Result.success(
          ConnectorHealthReport(
            connectorId = snapshot.id,
            name = snapshot.name,
            type = snapshot.type,
            status = ConnectionStatus.NOT_INSTALLED,
            detail = "${snapshot.name} is not installed yet.",
          )
        )
      }

      if (snapshot.type == ConnectorType.SKILL) {
        val status =
          if (!snapshot.isEnabled) ConnectionStatus.DISCONNECTED
          else if (snapshot.skillMarkdownContent.isBlank()) ConnectionStatus.ERROR
          else ConnectionStatus.CONNECTED
        val detail =
          when (status) {
            ConnectionStatus.CONNECTED ->
              "Skill active (${snapshot.skillMarkdownContent.length} chars Markdown loaded)."
            ConnectionStatus.DISCONNECTED -> "Skill is installed but currently disabled."
            else -> "Skill Markdown content is empty."
          }
        updateStoredStatus(connectorId, status, null, snapshot.discoveredTools)
        return@withContext Result.success(
          ConnectorHealthReport(
            connectorId = snapshot.id,
            name = snapshot.name,
            type = snapshot.type,
            status = status,
            detail = detail,
          )
        )
      }

      val resolvedSecrets = resolveExecutionEnvVars(snapshot)
      val missingKeys =
        snapshot.requiredEnvKeys
          .filter { it.required && resolvedSecrets[it.key].isNullOrBlank() }
          .map { it.key }
      if (missingKeys.isNotEmpty()) {
        val detail = "Missing required credentials: ${missingKeys.joinToString(", ")}"
        updateStoredStatus(connectorId, ConnectionStatus.AUTH_REQUIRED, detail, snapshot.discoveredTools)
        return@withContext Result.success(
          ConnectorHealthReport(
            connectorId = snapshot.id,
            name = snapshot.name,
            type = snapshot.type,
            status = ConnectionStatus.AUTH_REQUIRED,
            detail = detail,
            missingEnvKeys = missingKeys,
            discoveredTools = snapshot.effectiveTools,
          )
        )
      }

      val handshake =
        mcpClient.initializeAndDiscoverTools(
          transport = snapshot.transport,
          url = snapshot.url,
          command = snapshot.command,
          args = snapshot.args,
          envVars = resolvedSecrets,
        )

      return@withContext handshake.fold(
        onSuccess = { res ->
          val mergedTools =
            if (res.tools.isNotEmpty()) res.tools else snapshot.discoveredTools
          updateStoredStatus(connectorId, ConnectionStatus.CONNECTED, null, mergedTools)
          Result.success(
            ConnectorHealthReport(
              connectorId = snapshot.id,
              name = snapshot.name,
              type = snapshot.type,
              status = ConnectionStatus.CONNECTED,
              detail = "Connected to ${res.serverName} (${mergedTools.size} tool(s) ready).",
              discoveredTools = mergedTools,
            )
          )
        },
        onFailure = { err ->
          val msg = err.message ?: "Connection probe failed."
          val isAuthFailure =
            msg.contains("401") || msg.contains("403") || msg.contains("unauthorized", ignoreCase = true)
          val nextStatus =
            if (isAuthFailure) ConnectionStatus.AUTH_REQUIRED else ConnectionStatus.ERROR
          val friendlyDetail =
            if (snapshot.id.contains("blender") && msg.contains("connect", ignoreCase = true)) {
              "Blender MCP socket unreachable on localhost:9876. Open Blender with the BlenderMCP addon running and retry."
            } else {
              msg
            }
          updateStoredStatus(connectorId, nextStatus, friendlyDetail, snapshot.discoveredTools)
          Result.success(
            ConnectorHealthReport(
              connectorId = snapshot.id,
              name = snapshot.name,
              type = snapshot.type,
              status = nextStatus,
              detail = friendlyDetail,
              discoveredTools = snapshot.effectiveTools,
            )
          )
        },
      )
    }

  suspend fun setWorkspaceAlwaysAllow(
    workspaceId: String,
    connectorId: String,
    allowed: Boolean,
  ) {
    mutex.withLock {
      withContext(ioDispatcher) {
        val current = _workspaceAlwaysAllow.value.toMutableMap()
        val existingSet = current[workspaceId].orEmpty()
        val updatedSet = if (allowed) existingSet + connectorId else existingSet - connectorId
        if (updatedSet.isEmpty()) current.remove(workspaceId) else current[workspaceId] = updatedSet
        _workspaceAlwaysAllow.value = current
        persistWorkspaceTrustLocked()
      }
    }
  }

  fun isWorkspaceAlwaysAllow(workspaceId: String, connectorId: String): Boolean =
    _workspaceAlwaysAllow.value[workspaceId]?.contains(connectorId) == true

  /**
   * Matches installed & enabled skills (plus skill-bundled plugins) against a user prompt for Turn 1
   * autonomous skill injection without requiring manual `@skill` tags.
   */
  fun matchSkillsForPrompt(prompt: String, limit: Int = 2): List<ConnectorItem> {
    val clean = prompt.trim().lowercase(Locale.US)
    if (clean.isEmpty()) return emptyList()
    val promptWords =
      clean.split(Regex("[^a-z0-9_-]+")).filter { it.length >= 2 }.toSet()

    return _connectors.value
      .asSequence()
      .filter { item ->
        item.isInstalled &&
          item.isEnabled &&
          item.autoActivate &&
          item.skillMarkdownContent.isNotBlank() &&
          (item.type == ConnectorType.SKILL || item.type == ConnectorType.PLUGIN)
      }
      .map { item ->
        var score = 0
        item.triggerKeywords.forEach { keyword ->
          val kw = keyword.lowercase(Locale.US)
          if (kw.contains(' ')) {
            if (clean.contains(kw)) score += 4
          } else if (kw in promptWords || clean.contains(kw)) {
            score += 3
          }
        }
        val nameTokens = item.name.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
        nameTokens.forEach { tok ->
          if (tok in promptWords) score += 2
        }
        val descTokens =
          item.description.lowercase(Locale.US).split(Regex("[^a-z0-9]+")).filter { it.length >= 4 }
        descTokens.forEach { tok ->
          if (tok in promptWords) score += 1
        }
        item to score
      }
      .filter { (_, score) -> score > 0 }
      .sortedByDescending { (_, score) -> score }
      .take(limit)
      .map { (item, _) -> item }
      .toList()
  }

  fun installedEnabledSkills(): List<ConnectorItem> =
    _connectors.value.filter {
      it.isInstalled &&
        it.isEnabled &&
        it.skillMarkdownContent.isNotBlank() &&
        (it.type == ConnectorType.SKILL || it.type == ConnectorType.PLUGIN)
    }

  fun findInstalledSkill(skillIdOrName: String): ConnectorItem? {
    val needle = skillIdOrName.trim().lowercase(Locale.US)
    if (needle.isEmpty()) return null
    return _connectors.value.firstOrNull { item ->
      item.skillMarkdownContent.isNotBlank() &&
        (item.id.equals(needle, ignoreCase = true) ||
          item.name.equals(needle, ignoreCase = true) ||
          item.name.lowercase(Locale.US).contains(needle) ||
          needle in item.bundledSkills.map { it.lowercase(Locale.US) })
    }
  }

  fun lookupConnectors(query: String): List<ConnectorItem> {
    val clean = query.trim().lowercase(Locale.US)
    val all = _connectors.value
    if (clean.isEmpty()) return all
    val tokens = clean.split(Regex("\\s+")).filter { it.length >= 2 }

    return all
      .map { item ->
        var score = 0
        if (item.id.equals(clean, ignoreCase = true) || item.name.equals(clean, ignoreCase = true)) {
          score += 12
        }
        if (item.name.lowercase(Locale.US).contains(clean)) score += 8
        if (item.id.lowercase(Locale.US).contains(clean)) score += 6
        if (item.category.lowercase(Locale.US).contains(clean)) score += 4
        if (item.description.lowercase(Locale.US).contains(clean)) score += 3
        tokens.forEach { tok ->
          if (item.name.lowercase(Locale.US).contains(tok)) score += 3
          if (item.id.lowercase(Locale.US).contains(tok)) score += 2
          if (item.description.lowercase(Locale.US).contains(tok)) score += 1
          if (item.triggerKeywords.any { it.lowercase(Locale.US).contains(tok) }) score += 2
          if (item.effectiveTools.any { it.name.lowercase(Locale.US).contains(tok) }) score += 2
        }
        if (score > 0 && item.isInstalled) score += 2
        item to score
      }
      .filter { (_, score) -> score > 0 }
      .sortedByDescending { (_, score) -> score }
      .map { (item, _) -> item }
  }

  fun enabledExternalConnectors(): List<ConnectorItem> =
    _connectors.value.filter {
      it.isInstalled &&
        it.isEnabled &&
        (it.type == ConnectorType.MCP_SERVER || it.type == ConnectorType.PLUGIN)
    }

  fun findToolBinding(toolName: String): Pair<ConnectorItem, ConnectorToolSchema>? {
    for (connector in enabledExternalConnectors()) {
      val tool = connector.effectiveTools.firstOrNull { it.name == toolName }
      if (tool != null) return connector to tool
    }
    return null
  }

  suspend fun executeConnectorTool(
    connectorId: String,
    toolCallId: String,
    toolName: String,
    argumentsJson: String,
  ): ToolExecutionResult {
    val connector =
      _connectors.value.firstOrNull { it.id == connectorId }
        ?: return connectorError(toolCallId, toolName, "Connector '$connectorId' not found.")
    if (!connector.isInstalled || !connector.isEnabled) {
      return connectorError(
        toolCallId,
        toolName,
        "Connector '${connector.name}' is not installed or is currently disabled.",
      )
    }

    val toolSchema =
      connector.effectiveTools.firstOrNull { it.name == toolName }
        ?: return connectorError(
          toolCallId,
          toolName,
          "Tool '$toolName' is not exposed by '${connector.name}'.",
        )

    val matchingPerm =
      connector.permissions.firstOrNull { it.riskLevel == toolSchema.riskLevel }
        ?: connector.permissions.firstOrNull()
    if (matchingPerm != null && !matchingPerm.granted) {
      return connectorError(
        toolCallId,
        toolName,
        "Permission '${matchingPerm.label}' is revoked for '${connector.name}'. Grant it in Settings -> Connectors.",
      )
    }

    val resolvedSecrets = resolveExecutionEnvVars(connector)
    val missing =
      connector.requiredEnvKeys
        .filter { it.required && resolvedSecrets[it.key].isNullOrBlank() }
        .map { it.key }
    if (missing.isNotEmpty()) {
      return ToolExecutionResult(
        toolCallId = toolCallId,
        toolName = toolName,
        success = false,
        jsonPayload =
          JSONObject()
            .put("tool", toolName)
            .put("connector_id", connector.id)
            .put("status", "auth_required")
            .put("missing_env_keys", JSONArray(missing))
            .put("quick_setup_connector_id", connector.id)
            .put("error", "Missing credentials: ${missing.joinToString(", ")}")
            .toString(),
        summary = "${connector.name} requires credentials (${missing.joinToString(", ")}).",
      )
    }

    val callResult =
      mcpClient.callTool(
        transport = connector.transport,
        url = connector.url,
        command = connector.command,
        args = connector.args,
        envVars = resolvedSecrets,
        toolName = toolName,
        argumentsJson = argumentsJson,
      )

    return callResult.fold(
      onSuccess = { res ->
        updateStoredStatus(
          connectorId = connector.id,
          status = if (res.success) ConnectionStatus.CONNECTED else connector.connectionStatus,
          error = if (res.success) null else res.outputText,
          discoveredTools = connector.discoveredTools,
        )
        ToolExecutionResult(
          toolCallId = toolCallId,
          toolName = toolName,
          success = res.success,
          jsonPayload =
            JSONObject()
              .put("tool", toolName)
              .put("connector_id", connector.id)
              .put("status", if (res.success) "ok" else "error")
              .put("output", res.outputText)
              .toString(),
          summary = res.outputText.take(220),
        )
      },
      onFailure = { err ->
        val msg = err.message ?: "Connector tool call failed."
        updateStoredStatus(
          connectorId = connector.id,
          status = ConnectionStatus.ERROR,
          error = msg,
          discoveredTools = connector.discoveredTools,
        )
        connectorError(toolCallId, toolName, msg)
      },
    )
  }

  private suspend fun updateStoredStatus(
    connectorId: String,
    status: ConnectionStatus,
    error: String?,
    discoveredTools: List<ConnectorToolSchema>,
  ) {
    mutex.withLock {
      withContext(ioDispatcher) {
        val current = storedById[connectorId] ?: return@withContext
        storedById[connectorId] =
          current.copy(
            connectionStatus = status,
            lastError = error,
            discoveredTools = discoveredTools,
          )
        persistRegistryLocked()
        hydrateSecretsAndPublishLocked()
      }
    }
  }

  private fun connectorError(
    toolCallId: String,
    toolName: String,
    message: String,
  ): ToolExecutionResult =
    ToolExecutionResult(
      toolCallId = toolCallId,
      toolName = toolName,
      success = false,
      jsonPayload =
        JSONObject()
          .put("tool", toolName)
          .put("status", "error")
          .put("error", message)
          .toString(),
      summary = "$toolName failed: $message",
    )

  private fun computeInitialStatus(item: ConnectorItem): ConnectionStatus =
    when {
      !item.isInstalled -> ConnectionStatus.NOT_INSTALLED
      !item.isEnabled -> ConnectionStatus.DISCONNECTED
      item.type == ConnectorType.SKILL -> ConnectionStatus.CONNECTED
      item.missingRequiredEnvKeys.isNotEmpty() -> ConnectionStatus.AUTH_REQUIRED
      item.lastError != null -> ConnectionStatus.ERROR
      else -> ConnectionStatus.DISCONNECTED
    }

  private suspend fun resolveExecutionEnvVars(item: ConnectorItem): Map<String, String> {
    val result = linkedMapOf<String, String>()
    val allKeys = (item.requiredEnvKeys.map { it.key } + item.envVars.keys).distinct()
    for (key in allKeys) {
      val alias = SecureKeyVault.connectorEnvAlias(item.id, key)
      val vaultVal = keyVault.readSecret(alias)
      if (!vaultVal.isNullOrBlank()) {
        result[key] = vaultVal
      } else if (key == "GITHUB_PERSONAL_ACCESS_TOKEN") {
        val oauthPat = keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_PAT)
        if (!oauthPat.isNullOrBlank()) {
          result[key] = oauthPat
        }
      }
    }
    return result
  }

  private suspend fun resolveMaskedEnvMapLocked(
    connectorId: String,
    requirements: List<ConnectorEnvRequirement>,
    existingMap: Map<String, String>,
  ): Map<String, String> {
    val result = linkedMapOf<String, String>()
    val allKeys = (requirements.map { it.key } + existingMap.keys).distinct()
    for (key in allKeys) {
      val req = requirements.firstOrNull { it.key == key }
      val alias = SecureKeyVault.connectorEnvAlias(connectorId, key)
      val secret =
        keyVault.readSecret(alias)
          ?: if (key == "GITHUB_PERSONAL_ACCESS_TOKEN") {
            keyVault.readSecret(SecureKeyVault.ALIAS_GITHUB_PAT)
          } else {
            null
          }
      if (!secret.isNullOrBlank()) {
        val isSecret = req?.isSecret ?: isLikelySecretKey(key)
        result[key] = if (isSecret) maskPreview(secret) else secret
      }
    }
    return result
  }

  private suspend fun hydrateSecretsAndPublishLocked() {
    val unlocked = keyVault.observeIsVaultUnlocked().value
    val hydratedStored = linkedMapOf<String, ConnectorItem>()

    for ((id, item) in storedById) {
      val resolvedEnv = resolveMaskedEnvMapLocked(id, item.requiredEnvKeys, item.envVars)
      val displayEnv =
        if (unlocked) {
          resolvedEnv
        } else {
          resolvedEnv.mapValues { (k, v) ->
            val isSecret = item.requiredEnvKeys.firstOrNull { it.key == k }?.isSecret ?: isLikelySecretKey(k)
            if (isSecret && v.isNotBlank()) "LOCKED" else v
          }
        }
      val temp = item.copy(envVars = displayEnv)
      val nextStatus =
        when {
          !temp.isInstalled -> ConnectionStatus.NOT_INSTALLED
          !temp.isEnabled -> ConnectionStatus.DISCONNECTED
          temp.type == ConnectorType.SKILL -> ConnectionStatus.CONNECTED
          temp.missingRequiredEnvKeys.isNotEmpty() -> ConnectionStatus.AUTH_REQUIRED
          item.connectionStatus == ConnectionStatus.CONNECTED -> ConnectionStatus.CONNECTED
          item.lastError != null -> ConnectionStatus.ERROR
          else -> ConnectionStatus.DISCONNECTED
        }
      hydratedStored[id] = temp.copy(connectionStatus = nextStatus)
    }

    storedById.clear()
    storedById.putAll(hydratedStored)

    val merged =
      buildList {
        CuratedConnectorCatalog.allCurated.forEach { curated ->
          val stored = storedById[curated.id]
          if (stored != null) {
            add(stored)
          } else {
            add(curated)
          }
        }
        storedById.values
          .filter { item -> CuratedConnectorCatalog.allCurated.none { it.id == item.id } }
          .forEach { custom -> add(custom) }
      }
    _connectors.value = merged
  }

  private fun fetchMarkdownInternal(rawUrl: String): Result<String> =
    runCatching {
      val normalizedUrl = normalizeGitHubRawUrl(rawUrl.trim())
      require(
        normalizedUrl.startsWith("https://") ||
          normalizedUrl.startsWith("http://localhost") ||
          normalizedUrl.startsWith("http://127.0.0.1")
      ) {
        "Skill URL must use HTTPS (or http://localhost for local testing)."
      }
      val req =
        Request.Builder()
          .url(normalizedUrl)
          .header("User-Agent", "ShellPilot/1.0")
          .get()
          .build()
      okHttpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
          throw IllegalStateException("HTTP ${resp.code} fetching $normalizedUrl")
        }
        val body = resp.body?.string().orEmpty().trim()
        require(body.isNotBlank()) { "Downloaded skill Markdown was empty." }
        body.take(MAX_SKILL_MARKDOWN_CHARS)
      }
    }

  private fun loadFromDiskSync() {
    ensureDirectories()
    storedById.clear()

    if (registryFile.exists()) {
      runCatching {
        val arr = JSONArray(registryFile.readText(Charsets.UTF_8))
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          val parsed = parseConnectorItem(obj) ?: continue
          val skillFile = File(skillsDir, "${sanitizeId(parsed.id)}.md")
          val hydratedMd =
            if (skillFile.exists()) {
              runCatching { skillFile.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
            } else {
              parsed.skillMarkdownContent
            }
          storedById[parsed.id] = parsed.copy(skillMarkdownContent = hydratedMd)
        }
      }
    }

    val trustMap = linkedMapOf<String, Set<String>>()
    if (workspaceTrustFile.exists()) {
      runCatching {
        val root = JSONObject(workspaceTrustFile.readText(Charsets.UTF_8))
        val keys = root.keys()
        while (keys.hasNext()) {
          val wsId = keys.next()
          val arr = root.optJSONArray(wsId) ?: continue
          val ids = jsonArrayToStringList(arr).toSet()
          if (ids.isNotEmpty()) {
            trustMap[wsId] = ids
          }
        }
      }
    }
    _workspaceAlwaysAllow.value = trustMap

    val merged =
      buildList {
        CuratedConnectorCatalog.allCurated.forEach { curated ->
          add(storedById[curated.id] ?: curated)
        }
        storedById.values
          .filter { item -> CuratedConnectorCatalog.allCurated.none { it.id == item.id } }
          .forEach { custom -> add(custom) }
      }
    _connectors.value = merged
  }

  private fun persistRegistryLocked() {
    ensureDirectories()
    val arr = JSONArray()
    storedById.values.forEach { item ->
      arr.put(serializeConnectorItem(item))
    }
    registryFile.writeText(arr.toString(2), Charsets.UTF_8)
  }

  private fun persistWorkspaceTrustLocked() {
    ensureDirectories()
    val root = JSONObject()
    _workspaceAlwaysAllow.value.forEach { (wsId, ids) ->
      root.put(wsId, JSONArray(ids.toList()))
    }
    workspaceTrustFile.writeText(root.toString(2), Charsets.UTF_8)
  }

  private fun persistMarkdownAndManifestLocked(
    item: ConnectorItem,
    rawManifestJson: String? = null,
  ) {
    ensureDirectories()
    if (item.skillMarkdownContent.isNotBlank()) {
      File(skillsDir, "${sanitizeId(item.id)}.md")
        .writeText(item.skillMarkdownContent, Charsets.UTF_8)
    }
    if (item.type == ConnectorType.PLUGIN) {
      val dir = File(pluginsDir, sanitizeId(item.id)).apply { mkdirs() }
      val content = rawManifestJson ?: serializeConnectorItem(item).toString(2)
      File(dir, "plugin.json").writeText(content, Charsets.UTF_8)
    }
  }

  private fun serializeConnectorItem(item: ConnectorItem): JSONObject =
    JSONObject().apply {
      put("id", item.id)
      put("name", item.name)
      put("type", item.type.name)
      put("category", item.category)
      put("description", item.description)
      put("author", item.author)
      put("version", item.version)
      item.sourceUrl?.let { put("sourceUrl", it) }
      put("isCurated", item.isCurated)
      put("isInstalled", item.isInstalled)
      put("isEnabled", item.isEnabled)
      put("connectionStatus", item.connectionStatus.name)
      item.lastError?.let { put("lastError", it) }
      put("triggerKeywords", JSONArray(item.triggerKeywords))
      put("autoActivate", item.autoActivate)
      put("transport", item.transport.name)
      item.command?.let { put("command", it) }
      put("args", JSONArray(item.args))
      item.url?.let { put("url", it) }
      put("requiredEnvKeys", serializeEnvReqs(item.requiredEnvKeys))
      // Persist only non-secret keys + key names; raw secrets stay solely in SecureKeyVault.
      put(
        "envKeyNames",
        JSONArray((item.requiredEnvKeys.map { it.key } + item.envVars.keys).distinct()),
      )
      put("discoveredTools", serializeTools(item.discoveredTools))
      put("entrypointType", item.entrypointType.name)
      put("permissions", serializePermissions(item.permissions))
      put("bundledTools", serializeTools(item.bundledTools))
      put("bundledSkills", JSONArray(item.bundledSkills))
    }

  private fun parseConnectorItem(obj: JSONObject): ConnectorItem? {
    val id = obj.optString("id").trim()
    val name = obj.optString("name").trim()
    if (id.isEmpty() || name.isEmpty()) return null
    val type =
      ConnectorType.entries.firstOrNull { it.name == obj.optString("type") } ?: return null
    val curatedSeed = CuratedConnectorCatalog.allCurated.firstOrNull { it.id == id }
    val status =
      ConnectionStatus.entries.firstOrNull { it.name == obj.optString("connectionStatus") }
        ?: ConnectionStatus.DISCONNECTED
    val transport =
      McpTransport.entries.firstOrNull { it.name == obj.optString("transport") }
        ?: curatedSeed?.transport
        ?: McpTransport.SSE_HTTP
    val entrypoint =
      PluginType.entries.firstOrNull { it.name == obj.optString("entrypointType") }
        ?: curatedSeed?.entrypointType
        ?: PluginType.MCP_BUNDLE
    val reqs =
      parseEnvReqsJsonArray(obj.optJSONArray("requiredEnvKeys")).ifEmpty {
        curatedSeed?.requiredEnvKeys.orEmpty()
      }
    val keyNames = jsonArrayToStringList(obj.optJSONArray("envKeyNames"))
    val placeholderEnv = keyNames.associateWith { "" }

    return ConnectorItem(
      id = id,
      name = name,
      type = type,
      category = obj.optString("category", curatedSeed?.category ?: "General"),
      description = obj.optString("description", curatedSeed?.description.orEmpty()),
      author = obj.optString("author", curatedSeed?.author ?: "Custom"),
      version = obj.optString("version", curatedSeed?.version ?: "1.0.0"),
      sourceUrl =
        obj.optString("sourceUrl").takeIf { it.isNotBlank() } ?: curatedSeed?.sourceUrl,
      isCurated = obj.optBoolean("isCurated", curatedSeed != null),
      isInstalled = obj.optBoolean("isInstalled", true),
      isEnabled = obj.optBoolean("isEnabled", true),
      connectionStatus = status,
      lastError = obj.optString("lastError").takeIf { it.isNotBlank() },
      skillMarkdownContent = curatedSeed?.skillMarkdownContent.orEmpty(),
      triggerKeywords =
        jsonArrayToStringList(obj.optJSONArray("triggerKeywords")).ifEmpty {
          curatedSeed?.triggerKeywords.orEmpty()
        },
      autoActivate = obj.optBoolean("autoActivate", true),
      transport = transport,
      command = obj.optString("command").takeIf { it.isNotBlank() } ?: curatedSeed?.command,
      args =
        jsonArrayToStringList(obj.optJSONArray("args")).ifEmpty {
          curatedSeed?.args.orEmpty()
        },
      url = obj.optString("url").takeIf { it.isNotBlank() } ?: curatedSeed?.url,
      envVars = placeholderEnv,
      requiredEnvKeys = reqs,
      discoveredTools =
        parseToolsJsonArray(obj.optJSONArray("discoveredTools")).ifEmpty {
          curatedSeed?.discoveredTools.orEmpty()
        },
      entrypointType = entrypoint,
      permissions =
        parsePermissionsJsonArray(obj.optJSONArray("permissions")).ifEmpty {
          curatedSeed?.permissions.orEmpty()
        },
      bundledTools =
        parseToolsJsonArray(obj.optJSONArray("bundledTools")).ifEmpty {
          curatedSeed?.bundledTools.orEmpty()
        },
      bundledSkills =
        jsonArrayToStringList(obj.optJSONArray("bundledSkills")).ifEmpty {
          curatedSeed?.bundledSkills.orEmpty()
        },
    )
  }

  private fun serializeTools(tools: List<ConnectorToolSchema>): JSONArray =
    JSONArray().apply {
      tools.forEach { t ->
        put(
          JSONObject()
            .put("name", t.name)
            .put("description", t.description)
            .put("inputSchemaJson", t.inputSchemaJson)
            .put("riskLevel", t.riskLevel.name)
        )
      }
    }

  private fun parseToolsJsonArray(arr: JSONArray?): List<ConnectorToolSchema> {
    if (arr == null) return emptyList()
    return buildList(arr.length()) {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val name = obj.optString("name").trim()
        if (name.isEmpty()) continue
        val desc = obj.optString("description", "Tool $name")
        val inputSchema =
          obj.optJSONObject("inputSchema")?.toString()
            ?: obj.optString("inputSchemaJson").takeIf { it.isNotBlank() }
            ?: """{"type":"object","properties":{}}"""
        val risk =
          RiskLevel.entries.firstOrNull { it.name.equals(obj.optString("riskLevel"), ignoreCase = true) }
            ?: RiskLevel.WRITE
        add(
          ConnectorToolSchema(
            name = name,
            description = desc,
            inputSchemaJson = inputSchema,
            riskLevel = risk,
          )
        )
      }
    }
  }

  private fun serializePermissions(perms: List<ConnectorPermission>): JSONArray =
    JSONArray().apply {
      perms.forEach { p ->
        put(
          JSONObject()
            .put("permissionId", p.permissionId)
            .put("label", p.label)
            .put("riskLevel", p.riskLevel.name)
            .put("granted", p.granted)
        )
      }
    }

  private fun parsePermissionsJsonArray(
    arr: JSONArray?,
    defaultGranted: Boolean = false,
  ): List<ConnectorPermission> {
    if (arr == null) return emptyList()
    return buildList(arr.length()) {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val pid = obj.optString("permissionId").ifBlank { "perm_$i" }
        val label = obj.optString("label").ifBlank { pid }
        val risk =
          RiskLevel.entries.firstOrNull { it.name.equals(obj.optString("riskLevel"), ignoreCase = true) }
            ?: RiskLevel.WRITE
        val granted =
          if (obj.has("granted")) obj.optBoolean("granted") else defaultGranted
        add(ConnectorPermission(permissionId = pid, label = label, riskLevel = risk, granted = granted))
      }
    }
  }

  private fun serializeEnvReqs(reqs: List<ConnectorEnvRequirement>): JSONArray =
    JSONArray().apply {
      reqs.forEach { r ->
        put(
          JSONObject()
            .put("key", r.key)
            .put("label", r.label)
            .put("isSecret", r.isSecret)
            .put("required", r.required)
            .put("placeholder", r.placeholder)
        )
      }
    }

  private fun parseEnvReqsJsonArray(arr: JSONArray?): List<ConnectorEnvRequirement> {
    if (arr == null) return emptyList()
    return buildList(arr.length()) {
      for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val key = obj.optString("key").trim()
        if (key.isEmpty()) continue
        add(
          ConnectorEnvRequirement(
            key = key,
            label = obj.optString("label", key).ifBlank { key },
            isSecret = obj.optBoolean("isSecret", isLikelySecretKey(key)),
            required = obj.optBoolean("required", true),
            placeholder = obj.optString("placeholder", ""),
          )
        )
      }
    }
  }

  private fun jsonArrayToStringList(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return buildList(arr.length()) {
      for (i in 0 until arr.length()) {
        val v = arr.optString(i).trim()
        if (v.isNotEmpty()) add(v)
      }
    }
  }

  private fun generateUniqueId(prefix: String, name: String): String {
    val slug = sanitizeId(name).take(24).ifEmpty { prefix }
    val base = "$prefix-$slug"
    if (base !in storedById && CuratedConnectorCatalog.allCurated.none { it.id == base }) {
      return base
    }
    var idx = 2
    while ("$base-$idx" in storedById || CuratedConnectorCatalog.allCurated.any { it.id == "$base-$idx" }) {
      idx++
    }
    return "$base-$idx"
  }

  private fun sanitizeId(raw: String): String =
    raw.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "-").trim('-').ifEmpty { "connector" }

  private fun normalizeGitHubRawUrl(url: String): String {
    if (url.startsWith("https://github.com/") && url.contains("/blob/")) {
      return url
        .replaceFirst("https://github.com/", "https://raw.githubusercontent.com/")
        .replaceFirst("/blob/", "/")
    }
    return url
  }

  private fun deriveKeywords(name: String, description: String, body: String): List<String> =
    (name.lowercase(Locale.US) + " " + description.lowercase(Locale.US) + " " + body.take(240).lowercase(Locale.US))
      .split(Regex("[^a-z0-9_-]+"))
      .filter { it.length >= 4 && it !in STOPWORDS }
      .distinct()
      .take(10)

  private fun extractSummaryLine(markdown: String): String =
    markdown.lineSequence()
      .map { it.trim().removePrefix("#").trim() }
      .firstOrNull { it.isNotBlank() }
      ?.take(120)
      ?: "Custom ShellPilot skill"

  private fun isLikelySecretKey(key: String): Boolean {
    val upper = key.uppercase(Locale.US)
    return upper.contains("TOKEN") ||
      upper.contains("KEY") ||
      upper.contains("SECRET") ||
      upper.contains("PASSWORD") ||
      upper.contains("AUTH")
  }

  private fun maskPreview(secret: String): String {
    val clean = secret.trim()
    return if (clean.length <= 6) "••••••"
    else "${clean.take(3)}••••${clean.takeLast(4)}"
  }

  companion object {
    private const val MAX_SKILL_MARKDOWN_CHARS = 128_000
    private val STOPWORDS =
      setOf("with", "that", "this", "from", "when", "your", "into", "only", "must", "will", "then", "have")

    fun defaultDir(context: Context): File = File(context.filesDir, "connectors")
  }
}
