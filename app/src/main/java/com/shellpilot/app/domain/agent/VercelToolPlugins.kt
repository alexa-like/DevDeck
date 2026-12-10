package com.shellpilot.app.domain.agent

import com.shellpilot.app.data.git.ExternalConnectorClient
import com.shellpilot.app.data.git.VercelDeploymentOutcome
import com.shellpilot.app.data.git.VercelInlineFile
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import com.shellpilot.app.domain.repository.WorkspaceFileRepository
import com.shellpilot.app.domain.security.PathSanitizer
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Registers Vercel account inspection and user-owned workspace deployment tools.
 * Deployments always run directly against api.vercel.com using the user's own encrypted
 * Keystore token, and `vercel_deploy_workspace` always requires explicit HITL approval.
 */
object VercelToolPlugins {
  const val TOOL_VERCEL_LIST_PROJECTS = "vercel_list_projects"
  const val TOOL_VERCEL_DEPLOY_WORKSPACE = "vercel_deploy_workspace"

  private const val MAX_DEPLOY_FILES = 80
  private const val MAX_TOTAL_BYTES = 4 * 1024 * 1024L
  private const val MAX_SINGLE_FILE_BYTES = 1024 * 1024L

  private val SKIPPED_SEGMENTS =
    setOf(".git", "node_modules", ".gradle", ".idea", ".vercel", "build")
  private val SKIPPED_SUFFIXES =
    listOf(".keystore", ".jks", ".pem", ".key", ".p12", ".mobileprovision")
  private val SKIPPED_FILENAMES =
    setOf(".env", "google-services.json", "local.properties", "debug.keystore", "debug.keystore.base64")

  fun createAll(
    externalConnectorClient: ExternalConnectorClient,
    fileRepository: WorkspaceFileRepository,
    connectorStateProvider: () -> ExternalConnectorState?,
    onDeployCompleted: (VercelDeploymentOutcome) -> Unit = {},
  ): List<AgentToolPlugin> =
    listOf(
      ListProjectsTool(externalConnectorClient, connectorStateProvider),
      DeployWorkspaceTool(
        externalConnectorClient = externalConnectorClient,
        fileRepository = fileRepository,
        connectorStateProvider = connectorStateProvider,
        onDeployCompleted = onDeployCompleted,
      ),
    )

  private class ListProjectsTool(
    private val externalConnectorClient: ExternalConnectorClient,
    private val connectorStateProvider: () -> ExternalConnectorState?,
  ) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = TOOL_VERCEL_LIST_PROJECTS,
        description =
          "List projects in the user's connected Vercel Personal (Hobby) or Team account.",
        propertySpecs =
          mapOf(
            "team_id" to
              ToolPropertySchema(
                "string",
                "Optional Vercel team ID override; omit to use the selected account scope.",
              ),
          ),
        required = emptyList(),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val connector = connectorStateProvider()
      if (connector == null || !connector.isConfigured) {
        return errorResult(
          definition.name,
          "Vercel is not connected. Ask the user to connect Vercel in Settings -> Connectors or the Connectors hub.",
        )
      }
      val teamId =
        arguments.optString("team_id", "").trim().ifEmpty { connector.selectedTeamId }
      return externalConnectorClient.listVercelProjects(teamId = teamId).fold(
        onSuccess = { projects ->
          val scopeLabel =
            if (teamId.isNullOrBlank()) {
              "Personal (Hobby)"
            } else {
              connector.availableTeams.firstOrNull { it.id == teamId }?.slug?.let { "Team @$it" }
                ?: "Team ($teamId)"
            }
          val items =
            JSONArray().apply {
              projects.forEach { p ->
                put(
                  JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    p.framework?.let { put("framework", it) }
                    p.latestUrl?.let { put("latestUrl", it) }
                  }
                )
              }
            }
          val payload =
            JSONObject()
              .put("tool", definition.name)
              .put("status", "ok")
              .put("account", connector.connectedHandle ?: "connected")
              .put("scope", scopeLabel)
              .put("count", projects.size)
              .put("projects", items)
              .toString()
          ToolExecutionResult(
            toolCallId = "",
            toolName = definition.name,
            success = true,
            jsonPayload = payload,
            summary = "Listed ${projects.size} Vercel project(s) under $scopeLabel.",
          )
        },
        onFailure = { err -> errorResult(definition.name, err.message ?: "Unable to list Vercel projects.") },
      )
    }
  }

  private class DeployWorkspaceTool(
    private val externalConnectorClient: ExternalConnectorClient,
    private val fileRepository: WorkspaceFileRepository,
    private val connectorStateProvider: () -> ExternalConnectorState?,
    private val onDeployCompleted: (VercelDeploymentOutcome) -> Unit,
  ) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = TOOL_VERCEL_DEPLOY_WORKSPACE,
        description =
          "Deploy workspace files directly to the user's connected Vercel Personal (Hobby) or Team cloud account. Always requires explicit per-deployment confirmation showing the target account and scope.",
        propertySpecs =
          mapOf(
            "project_name" to
              ToolPropertySchema(
                "string",
                "Target Vercel project name (lowercase letters, digits, '.', '_', '-').",
              ),
            "target" to
              ToolPropertySchema(
                type = "string",
                description = "Deployment environment: preview or production.",
                enumValues = listOf("preview", "production"),
              ),
            "root_dir" to
              ToolPropertySchema(
                "string",
                "Workspace-relative directory to upload ('.' for project root).",
              ),
            "framework" to
              ToolPropertySchema(
                "string",
                "Optional Vercel framework preset (e.g. nextjs, vite, create-react-app, static).",
              ),
          ),
        required = listOf("project_name"),
        riskLevel = ToolRiskLevel.DESTRUCTIVE,
        availableInPlanMode = false,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val connector = connectorStateProvider()
      if (connector == null || !connector.isConfigured) {
        return errorResult(
          definition.name,
          "Vercel is not connected. Connect a Personal (Hobby) or Team token in Connectors first.",
        )
      }
      val projectName = arguments.optString("project_name", "").trim()
      val targetEnv =
        arguments.optString("target", "preview").trim().lowercase(Locale.US).let {
          if (it == "production") "production" else "preview"
        }
      val rawRoot = arguments.optString("root_dir", ".").trim().ifEmpty { "." }
      val normalizedRoot =
        rawRoot.replace('\\', '/').trim('/').let { if (it == ".") "" else it }
      val framework = arguments.optString("framework", "").trim().takeIf { it.isNotEmpty() }

      val dirScope = if (normalizedRoot.isEmpty()) "." else normalizedRoot
      val listedNodes =
        fileRepository.listDir(projectId, dirScope, depth = 6).getOrElse { err ->
          return errorResult(
            definition.name,
            "Failed to inspect workspace directory '$dirScope': ${err.message ?: "unknown error"}",
          )
        }

      val candidates =
        listedNodes
          .filter { !it.isDirectory }
          .map { it.path.replace('\\', '/').trimStart('/') }
          .filterNot(::isExcludedDeployPath)
          .distinct()

      if (candidates.isEmpty()) {
        return errorResult(
          definition.name,
          "No deployable files found under '$dirScope'.",
        )
      }
      if (candidates.size > MAX_DEPLOY_FILES) {
        return errorResult(
          definition.name,
          "Directory contains ${candidates.size} files, exceeding the $MAX_DEPLOY_FILES-file direct deploy limit. Specify a build output 'root_dir' such as 'dist' or 'out'.",
        )
      }

      val projectRootDir = fileRepository.projectRootDir(projectId)
      val sanitizer = projectRootDir?.let { PathSanitizer(it) }
      var totalBytes = 0L
      val inlineFiles = ArrayList<VercelInlineFile>(candidates.size)

      for (workspaceRelPath in candidates) {
        val bytes =
          if (sanitizer != null) {
            val file = runCatching { sanitizer.resolveSafe(workspaceRelPath) }.getOrNull()
            if (file == null || !file.isFile) continue
            if (file.length() > MAX_SINGLE_FILE_BYTES) {
              return errorResult(
                definition.name,
                "File '$workspaceRelPath' exceeds ${MAX_SINGLE_FILE_BYTES / 1024} KB direct upload limit.",
              )
            }
            file.readBytes()
          } else {
            val content =
              fileRepository.readFile(projectId, workspaceRelPath).getOrElse { err ->
                return errorResult(
                  definition.name,
                  "Unable to read '$workspaceRelPath': ${err.message ?: "read failed"}",
                )
              }
            content.toByteArray(Charsets.UTF_8)
          }

        totalBytes += bytes.size.toLong()
        if (totalBytes > MAX_TOTAL_BYTES) {
          return errorResult(
            definition.name,
            "Total upload payload exceeds ${MAX_TOTAL_BYTES / (1024 * 1024)} MB direct deployment limit.",
          )
        }

        val deployRelativePath =
          if (normalizedRoot.isEmpty()) {
            workspaceRelPath
          } else {
            workspaceRelPath.removePrefix("$normalizedRoot/").ifEmpty { workspaceRelPath }
          }
        inlineFiles.add(
          VercelInlineFile(
            relativePath = deployRelativePath,
            contentBytes = bytes,
          )
        )
      }

      if (inlineFiles.isEmpty()) {
        return errorResult(definition.name, "No readable files matched for deployment.")
      }

      return externalConnectorClient
        .deployWorkspaceToVercel(
          projectName = projectName,
          targetEnvironment = targetEnv,
          files = inlineFiles,
          teamId = connector.selectedTeamId,
          framework = framework,
        )
        .fold(
          onSuccess = { outcome ->
            onDeployCompleted(outcome)
            val scopeLabel =
              if (outcome.teamId.isNullOrBlank()) "Personal (Hobby)" else "Team (${outcome.teamId})"
            val payload =
              JSONObject().apply {
                put("tool", definition.name)
                put("status", "ok")
                put("deploymentId", outcome.deploymentId)
                put("url", outcome.url)
                outcome.inspectorUrl?.let { put("inspectorUrl", it) }
                put("readyState", outcome.readyState)
                put("projectName", outcome.projectName)
                put("target", outcome.targetEnvironment)
                put("scope", scopeLabel)
                put("fileCount", inlineFiles.size)
              }.toString()
            ToolExecutionResult(
              toolCallId = "",
              toolName = definition.name,
              success = true,
              jsonPayload = payload,
              summary =
                "Deployed ${inlineFiles.size} file(s) to ${outcome.url} (${outcome.readyState}, $scopeLabel).",
            )
          },
          onFailure = { err ->
            errorResult(definition.name, err.message ?: "Vercel deployment failed.")
          },
        )
    }
  }

  internal fun isExcludedDeployPath(relativePath: String): Boolean {
    val clean = relativePath.replace('\\', '/').trimStart('/')
    if (clean.isEmpty()) return true
    val segments = clean.split('/').filter { it.isNotEmpty() }
    if (segments.any { it.lowercase(Locale.US) in SKIPPED_SEGMENTS }) return true
    val fileName = segments.lastOrNull()?.lowercase(Locale.US).orEmpty()
    if (fileName in SKIPPED_FILENAMES) return true
    if (fileName.startsWith(".env.")) return true
    if (SKIPPED_SUFFIXES.any { fileName.endsWith(it) }) return true
    return false
  }

  private fun errorResult(toolName: String, message: String) =
    ToolExecutionResult(
      toolCallId = "",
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
}
