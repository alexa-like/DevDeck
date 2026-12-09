package com.shellpilot.app.domain.agent

import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class AgentToolDefinition(
  val name: String,
  val description: String,
  val properties: Map<String, String>,
  val required: List<String>,
  val riskLevel: ToolRiskLevel,
  val availableInPlanMode: Boolean = false,
) {
  fun toJsonSchemaObject(uppercaseTypes: Boolean = false): JSONObject {
    val propertySchemas = JSONObject()
    properties.forEach { (name, type) ->
      propertySchemas.put(
        name,
        JSONObject().put("type", if (uppercaseTypes) type.uppercase() else type),
      )
    }
    return JSONObject().apply {
      put("type", if (uppercaseTypes) "OBJECT" else "object")
      put("properties", propertySchemas)
      if (required.isNotEmpty()) put("required", JSONArray(required))
    }
  }
}

interface AgentToolPlugin {
  val definition: AgentToolDefinition

  suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult
}

/**
 * Shared catalog for model-visible JSON schemas and optional typed tool plugins.
 * Built-in tool calls remain strongly typed; plugins use [AgentToolCall.Extension].
 */
class AgentToolRegistry(plugins: Iterable<AgentToolPlugin> = emptyList()) {
  private val pluginByName = linkedMapOf<String, AgentToolPlugin>()

  init {
    plugins.forEach(::register)
  }

  @Synchronized
  fun register(plugin: AgentToolPlugin) {
    val definition = plugin.definition
    require(TOOL_NAME_PATTERN.matches(definition.name)) {
      "Invalid tool name '${definition.name}'."
    }
    require(definition.properties.keys.containsAll(definition.required)) {
      "Required parameters must be declared in the tool schema."
    }
    require(definition.properties.values.all { it in SUPPORTED_JSON_TYPES }) {
      "Tool schemas may use only supported JSON parameter types."
    }
    require(definition.name !in builtInDefinitions.map { it.name }) {
      "A plugin cannot override built-in tool '${definition.name}'."
    }
    require(definition.name !in pluginByName) {
      "Tool '${definition.name}' is already registered."
    }
    pluginByName[definition.name] = plugin
  }

  @Synchronized
  fun definitionsFor(mode: AgentMode): List<AgentToolDefinition> =
    (builtInDefinitions + pluginByName.values.map { it.definition })
      .filter {
        mode != AgentMode.PLAN ||
          (it.availableInPlanMode && it.riskLevel == ToolRiskLevel.READ_ONLY) ||
          it.name == "write_file" ||
          it.name == "git_sync"
      }

  @Synchronized
  fun definition(name: String): AgentToolDefinition? =
    builtInDefinitions.firstOrNull { it.name == name } ?: pluginByName[name]?.definition

  suspend fun execute(projectId: String, call: AgentToolCall.Extension): ToolExecutionResult {
    val plugin =
      synchronized(this) { pluginByName[call.toolName] }
        ?: return failure(call, "Tool is not registered.")
    val definition = plugin.definition
    if (definition.riskLevel != call.riskLevel) {
      return failure(call, "Tool risk classification changed; request a new approval.")
    }
    if (definition.riskLevel != ToolRiskLevel.READ_ONLY &&
      call.approvalStatus != ApprovalStatus.APPROVED
    ) {
      return failure(call, "HITL_APPROVAL_REQUIRED")
    }
    if (definition.riskLevel == ToolRiskLevel.READ_ONLY &&
      call.approvalStatus !in setOf(ApprovalStatus.AUTO_PERMITTED, ApprovalStatus.APPROVED)
    ) {
      return failure(call, "Read-only tool has an invalid approval state.")
    }

    return try {
      val arguments = validateArguments(definition, call.argumentsJson)
      plugin.execute(projectId, arguments).copy(toolCallId = call.id, toolName = call.toolName)
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      failure(call, error.message ?: "Tool execution failed.")
    }
  }

  private fun validateArguments(definition: AgentToolDefinition, rawJson: String): JSONObject {
    require(rawJson.length <= MAX_ARGUMENT_LENGTH) { "Tool arguments exceed the size limit." }
    val arguments = JSONObject(rawJson)
    val keys = arguments.keys().asSequence().toSet()
    require(definition.required.all(arguments::has)) { "Missing required tool argument." }
    require(keys.all { it in definition.properties }) { "Unknown tool argument." }
    definition.properties.forEach { (name, type) ->
      if (!arguments.has(name)) return@forEach
      val value = arguments.opt(name)
      val valid =
        when (type) {
          "string" -> value is String
          "integer" -> value is Number && value.toDouble() == value.toLong().toDouble()
          "number" -> value is Number
          "boolean" -> value is Boolean
          "object" -> value is JSONObject
          "array" -> value is JSONArray
          else -> false
        }
      require(valid) { "Invalid type for tool argument '$name'." }
    }
    return arguments
  }

  private fun failure(call: AgentToolCall.Extension, reason: String) =
    ToolExecutionResult(
      toolCallId = call.id,
      toolName = call.toolName,
      success = false,
      jsonPayload =
        JSONObject()
          .put("tool", call.toolName)
          .put("status", "error")
          .put("error", reason)
          .toString(),
      summary = "${call.toolName} failed: $reason",
    )

  companion object {
    private const val MAX_ARGUMENT_LENGTH = 64 * 1024
    private val TOOL_NAME_PATTERN = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")
    private val SUPPORTED_JSON_TYPES =
      setOf("string", "integer", "number", "boolean", "object", "array")

    private val builtInDefinitions =
      listOf(
        AgentToolDefinition(
          "list_dir",
          "List files and subdirectories inside the active workspace.",
          mapOf("path" to "string", "depth" to "integer"),
          listOf("path"),
          ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          "read_file",
          "Read a text file inside the active workspace.",
          mapOf("path" to "string", "start_line" to "integer", "end_line" to "integer"),
          listOf("path"),
          ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          "search_files",
          "Search text in files inside the active workspace and return bounded snippets.",
          mapOf("query" to "string", "path" to "string", "limit" to "integer"),
          listOf("query"),
          ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          "web_search",
          "Search the public web with Brave Search. Queries are sent to Brave; do not include secrets or private code.",
          mapOf("query" to "string", "limit" to "integer"),
          listOf("query"),
          ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          "query_market_snapshot",
          "Query current market stream telemetry.",
          mapOf("symbols_csv" to "string"),
          emptyList(),
          ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          "write_file",
          "Propose a workspace file change; requires operator approval.",
          mapOf("path" to "string", "content" to "string", "summary" to "string"),
          listOf("path", "content", "summary"),
          ToolRiskLevel.MUTATING,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          "delete_file",
          "Propose deleting a workspace file; requires operator approval.",
          mapOf("path" to "string", "reason" to "string"),
          listOf("path", "reason"),
          ToolRiskLevel.DESTRUCTIVE,
        ),
        AgentToolDefinition(
          "create_dir",
          "Propose creating a workspace directory; requires operator approval.",
          mapOf("path" to "string", "reason" to "string"),
          listOf("path", "reason"),
          ToolRiskLevel.MUTATING,
        ),
        AgentToolDefinition(
          "run_command",
          "Run a command in the configured sandbox; requires operator approval.",
          mapOf("command" to "string", "working_dir" to "string"),
          listOf("command"),
          ToolRiskLevel.DESTRUCTIVE,
        ),
        AgentToolDefinition(
          "git_sync",
          "Inspect status or propose repository sync actions; mutations require approval.",
          mapOf("action" to "string", "repo" to "string", "branch" to "string", "commit_message" to "string"),
          listOf("action"),
          ToolRiskLevel.MUTATING,
          availableInPlanMode = true,
        ),
      )
  }
}
