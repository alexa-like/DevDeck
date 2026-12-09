package com.shellpilot.app.domain.agent

import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import org.json.JSONArray
import org.json.JSONObject

/**
 * Safe, read-only meta-tools enabling autonomous skill loading and implicit connector discovery.
 */
object ConnectorToolPlugins {

  const val TOOL_CONNECTOR_LOOKUP = "connector_lookup"
  const val TOOL_CONNECTOR_HEALTH_CHECK = "connector_health_check"
  const val TOOL_LOAD_SKILL = "load_skill"

  fun createAll(connectorRepository: ConnectorRepository): List<AgentToolPlugin> =
    listOf(
      ConnectorLookupPlugin(connectorRepository),
      ConnectorHealthCheckPlugin(connectorRepository),
      LoadSkillPlugin(connectorRepository),
    )

  private class ConnectorLookupPlugin(
    private val connectorRepository: ConnectorRepository,
  ) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = TOOL_CONNECTOR_LOOKUP,
        description =
          "Search available Skills, MCP Servers, and Plugins (both installed and catalog) by name or capability (e.g. 'github', 'supabase', 'blender', 'sqlite') to inspect status, missing credentials, and exposed tools.",
        propertySpecs =
          mapOf(
            "query" to
              ToolPropertySchema(
                type = "string",
                description = "Connector name, capability, or keyword (e.g. 'github', 'blender', 'supabase').",
              )
          ),
        required = listOf("query"),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val query = arguments.optString("query").trim()
      val matches = connectorRepository.lookupConnectors(query)
      val arr =
        JSONArray().apply {
          matches.take(8).forEach { item -> put(serializeLookupItem(item)) }
        }
      val quickSetupTarget =
        matches.firstOrNull {
          !it.isInstalled || it.connectionStatus == ConnectionStatus.AUTH_REQUIRED
        }
      val payload =
        JSONObject()
          .put("tool", TOOL_CONNECTOR_LOOKUP)
          .put("status", "ok")
          .put("query", query)
          .put("count", matches.size)
          .put("matches", arr)
          .apply {
            if (quickSetupTarget != null) {
              put("quick_setup_connector_id", quickSetupTarget.id)
            }
          }
          .toString()

      val summary =
        if (matches.isEmpty()) {
          "No curated or custom connectors matched '$query'."
        } else {
          val top = matches.first()
          "Found ${matches.size} connector(s) for '$query' (top: ${top.name} · ${top.connectionStatus.label})."
        }

      return ToolExecutionResult(
        toolCallId = "",
        toolName = TOOL_CONNECTOR_LOOKUP,
        success = true,
        jsonPayload = payload,
        summary = summary,
      )
    }
  }

  private class ConnectorHealthCheckPlugin(
    private val connectorRepository: ConnectorRepository,
  ) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = TOOL_CONNECTOR_HEALTH_CHECK,
        description =
          "Run a live health check / MCP handshake on a connector ID to verify whether it is installed, authenticated, and reachable.",
        propertySpecs =
          mapOf(
            "connector_id" to
              ToolPropertySchema(
                type = "string",
                description = "Connector ID (e.g. 'github-mcp', 'supabase-mcp', 'blender-mcp').",
              )
          ),
        required = listOf("connector_id"),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val connectorId = arguments.optString("connector_id").trim()
      val reportResult = connectorRepository.testConnection(connectorId)
      return reportResult.fold(
        onSuccess = { report ->
          val needsSetup =
            report.status == ConnectionStatus.NOT_INSTALLED ||
              report.status == ConnectionStatus.AUTH_REQUIRED
          val payload =
            JSONObject()
              .put("tool", TOOL_CONNECTOR_HEALTH_CHECK)
              .put("connector_id", report.connectorId)
              .put("name", report.name)
              .put("type", report.type.name)
              .put("connection_status", report.status.name)
              .put("detail", report.detail)
              .put("missing_env_keys", JSONArray(report.missingEnvKeys))
              .put(
                "discovered_tools",
                JSONArray(report.discoveredTools.map { it.name }),
              )
              .apply {
                if (needsSetup) {
                  put("quick_setup_connector_id", report.connectorId)
                }
              }
              .toString()
          ToolExecutionResult(
            toolCallId = "",
            toolName = TOOL_CONNECTOR_HEALTH_CHECK,
            success = report.status == ConnectionStatus.CONNECTED,
            jsonPayload = payload,
            summary = "${report.name}: ${report.status.label} — ${report.detail}",
          )
        },
        onFailure = { err ->
          ToolExecutionResult(
            toolCallId = "",
            toolName = TOOL_CONNECTOR_HEALTH_CHECK,
            success = false,
            jsonPayload =
              JSONObject()
                .put("tool", TOOL_CONNECTOR_HEALTH_CHECK)
                .put("connector_id", connectorId)
                .put("status", "error")
                .put("error", err.message ?: "Connector not found.")
                .toString(),
            summary = "Health check failed for '$connectorId': ${err.message}",
          )
        },
      )
    }
  }

  private class LoadSkillPlugin(
    private val connectorRepository: ConnectorRepository,
  ) : AgentToolPlugin {
    override val definition =
      AgentToolDefinition(
        name = TOOL_LOAD_SKILL,
        description =
          "Load the full SKILL.md engineering playbook for an installed Skill or Plugin by its ID or name.",
        propertySpecs =
          mapOf(
            "skill_id" to
              ToolPropertySchema(
                type = "string",
                description = "ID or name of the skill or plugin (e.g. 'karpathy-surgical-coding').",
              )
          ),
        required = listOf("skill_id"),
        riskLevel = ToolRiskLevel.READ_ONLY,
        availableInPlanMode = true,
      )

    override suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult {
      val skillId = arguments.optString("skill_id").trim()
      val match = connectorRepository.findInstalledSkill(skillId)
      if (match == null) {
        return ToolExecutionResult(
          toolCallId = "",
          toolName = TOOL_LOAD_SKILL,
          success = false,
          jsonPayload =
            JSONObject()
              .put("tool", TOOL_LOAD_SKILL)
              .put("skill_id", skillId)
              .put("status", "not_found")
              .toString(),
          summary = "Skill '$skillId' was not found.",
        )
      }
      if (!match.isInstalled) {
        return ToolExecutionResult(
          toolCallId = "",
          toolName = TOOL_LOAD_SKILL,
          success = false,
          jsonPayload =
            JSONObject()
              .put("tool", TOOL_LOAD_SKILL)
              .put("skill_id", match.id)
              .put("status", "not_installed")
              .put("quick_setup_connector_id", match.id)
              .toString(),
          summary = "Skill '${match.name}' is in the catalog but not installed yet.",
        )
      }
      if (!match.isEnabled) {
        return ToolExecutionResult(
          toolCallId = "",
          toolName = TOOL_LOAD_SKILL,
          success = false,
          jsonPayload =
            JSONObject()
              .put("tool", TOOL_LOAD_SKILL)
              .put("skill_id", match.id)
              .put("status", "disabled")
              .toString(),
          summary = "Skill '${match.name}' is installed but disabled.",
        )
      }

      val payload =
        JSONObject()
          .put("tool", TOOL_LOAD_SKILL)
          .put("skill_id", match.id)
          .put("name", match.name)
          .put("status", "loaded")
          .put("markdown", match.skillMarkdownContent)
          .toString()

      return ToolExecutionResult(
        toolCallId = "",
        toolName = TOOL_LOAD_SKILL,
        success = true,
        jsonPayload = payload,
        summary = "Loaded skill '${match.name}' (${match.skillMarkdownContent.length} chars).",
      )
    }
  }

  private fun serializeLookupItem(item: ConnectorItem): JSONObject =
    JSONObject().apply {
      put("id", item.id)
      put("name", item.name)
      put("type", item.type.name)
      put("category", item.category)
      put("is_installed", item.isInstalled)
      put("is_enabled", item.isEnabled)
      put("connection_status", item.connectionStatus.name)
      put("missing_env_keys", JSONArray(item.missingRequiredEnvKeys))
      put("required_env_keys", JSONArray(item.requiredEnvKeys.map { it.key }))
      put("tools", JSONArray(item.effectiveTools.map { it.name }))
      if (!item.url.isNullOrBlank()) put("url", item.url)
    }
}
