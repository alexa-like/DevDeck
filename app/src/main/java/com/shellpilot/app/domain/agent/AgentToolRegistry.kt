package com.shellpilot.app.domain.agent

import com.shellpilot.app.data.connector.ConnectorRepository
import com.shellpilot.app.domain.model.AgentMode
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ConnectorToolSchema
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.domain.model.ToolExecutionResult
import com.shellpilot.app.domain.model.ToolRiskLevel
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class ToolPropertySchema(
  val type: String,
  val description: String = "",
  val enumValues: List<String> = emptyList(),
)

data class AgentToolDefinition(
  val name: String,
  val description: String,
  val properties: Map<String, String>,
  val required: List<String>,
  val riskLevel: ToolRiskLevel,
  val availableInPlanMode: Boolean = false,
  val propertySpecs: Map<String, ToolPropertySchema> =
    properties.mapValues { (_, type) -> ToolPropertySchema(type = type) },
  val allowAdditionalProperties: Boolean = false,
) {
  constructor(
    name: String,
    description: String,
    propertySpecs: Map<String, ToolPropertySchema>,
    required: List<String>,
    riskLevel: ToolRiskLevel,
    availableInPlanMode: Boolean = false,
    allowAdditionalProperties: Boolean = false,
  ) : this(
    name = name,
    description = description,
    properties = propertySpecs.mapValues { (_, spec) -> spec.type },
    required = required,
    riskLevel = riskLevel,
    availableInPlanMode = availableInPlanMode,
    propertySpecs = propertySpecs,
    allowAdditionalProperties = allowAdditionalProperties,
  )

  fun toJsonSchemaObject(uppercaseTypes: Boolean = false): JSONObject {
    val propertySchemas = JSONObject()
    properties.forEach { (propName, propType) ->
      val spec = propertySpecs[propName] ?: ToolPropertySchema(type = propType)
      val propObj =
        JSONObject().apply {
          put("type", if (uppercaseTypes) spec.type.uppercase() else spec.type)
          if (spec.description.isNotBlank()) {
            put("description", spec.description)
          }
          if (spec.enumValues.isNotEmpty()) {
            put("enum", JSONArray(spec.enumValues))
          }
        }
      propertySchemas.put(propName, propObj)
    }
    return JSONObject().apply {
      put("type", if (uppercaseTypes) "OBJECT" else "object")
      put("properties", propertySchemas)
      if (required.isNotEmpty()) put("required", JSONArray(required))
      if (!allowAdditionalProperties) {
        put("additionalProperties", false)
      }
    }
  }
}

interface AgentToolPlugin {
  val definition: AgentToolDefinition

  suspend fun execute(projectId: String, arguments: JSONObject): ToolExecutionResult
}

/**
 * Shared catalog for model-visible JSON schemas and optional typed tool plugins.
 * Built-in tool calls remain strongly typed; plugins and external connectors use [AgentToolCall.Extension].
 */
class AgentToolRegistry(
  plugins: Iterable<AgentToolPlugin> = emptyList(),
  private val connectorRepository: ConnectorRepository? = null,
) {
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
    (builtInDefinitions + pluginByName.values.map { it.definition } + dynamicConnectorDefinitions())
      .filter {
        if (mode == AgentMode.PLAN) {
          it.name !in PLAN_EXCLUDED_MUTATING_TOOLS &&
            ((it.availableInPlanMode && it.riskLevel == ToolRiskLevel.READ_ONLY) ||
              it.name == "git_sync")
        } else {
          true
        }
      }

  @Synchronized
  fun definition(name: String): AgentToolDefinition? =
    builtInDefinitions.firstOrNull { it.name == name }
      ?: pluginByName[name]?.definition
      ?: dynamicConnectorDefinitions().firstOrNull { it.name == name }

  fun findConnectorToolBinding(toolName: String): Pair<ConnectorItem, ConnectorToolSchema>? =
    connectorRepository?.findToolBinding(toolName)

  suspend fun execute(projectId: String, call: AgentToolCall.Extension): ToolExecutionResult {
    val plugin = synchronized(this) { pluginByName[call.toolName] }
    if (plugin != null) {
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

    val connectorBinding = connectorRepository?.findToolBinding(call.toolName)
      ?: return failure(call, "Tool is not registered.")
    val (connector, schema) = connectorBinding
    if (call.approvalStatus != ApprovalStatus.APPROVED) {
      return failure(call, "CONNECTOR_CONSENT_REQUIRED")
    }
    val definition = toAgentToolDefinition(connector, schema)

    return try {
      validateArguments(definition, call.argumentsJson)
      connectorRepository
        .executeConnectorTool(
          connectorId = connector.id,
          toolCallId = call.id,
          toolName = call.toolName,
          argumentsJson = call.argumentsJson,
        )
        .copy(toolCallId = call.id, toolName = call.toolName)
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      failure(call, error.message ?: "Connector tool execution failed.")
    }
  }

  private fun dynamicConnectorDefinitions(): List<AgentToolDefinition> {
    val repo = connectorRepository ?: return emptyList()
    val reservedNames =
      builtInDefinitions.mapTo(mutableSetOf()) { it.name }.apply {
        addAll(pluginByName.keys)
      }
    val seenNames = mutableSetOf<String>()
    val result = mutableListOf<AgentToolDefinition>()
    for (connector in repo.enabledExternalConnectors()) {
      for (tool in connector.effectiveTools) {
        if (!TOOL_NAME_PATTERN.matches(tool.name)) continue
        if (tool.name in reservedNames || !seenNames.add(tool.name)) continue
        result.add(toAgentToolDefinition(connector, tool))
      }
    }
    return result
  }

  private fun toAgentToolDefinition(
    connector: ConnectorItem,
    schema: ConnectorToolSchema,
  ): AgentToolDefinition {
    val schemaObj = runCatching { JSONObject(schema.inputSchemaJson) }.getOrNull() ?: JSONObject()
    val propsObj = schemaObj.optJSONObject("properties") ?: JSONObject()
    val parsedSpecs = linkedMapOf<String, ToolPropertySchema>()
    val propKeys = propsObj.keys()
    while (propKeys.hasNext()) {
      val key = propKeys.next()
      val propDef = propsObj.optJSONObject(key) ?: continue
      val rawType = propDef.optString("type", "string").lowercase()
      val cleanType = if (rawType in SUPPORTED_JSON_TYPES) rawType else "string"
      val enumArr = propDef.optJSONArray("enum")
      val enumVals =
        buildList {
          if (enumArr != null) {
            for (i in 0 until enumArr.length()) {
              val v = enumArr.optString(i).trim()
              if (v.isNotEmpty()) add(v)
            }
          }
        }
      parsedSpecs[key] =
        ToolPropertySchema(
          type = cleanType,
          description = propDef.optString("description", ""),
          enumValues = enumVals,
        )
    }
    val requiredArr = schemaObj.optJSONArray("required")
    val requiredList =
      buildList {
        if (requiredArr != null) {
          for (i in 0 until requiredArr.length()) {
            val r = requiredArr.optString(i).trim()
            if (r.isNotEmpty() && r in parsedSpecs) add(r)
          }
        }
      }
    val mappedRisk =
      when (schema.riskLevel) {
        RiskLevel.READ -> ToolRiskLevel.READ_ONLY
        RiskLevel.WRITE,
        RiskLevel.NETWORK -> ToolRiskLevel.MUTATING
        RiskLevel.SYSTEM_EXEC -> ToolRiskLevel.DESTRUCTIVE
      }
    val allowAdditional = parsedSpecs.isEmpty() || schemaObj.optBoolean("additionalProperties", false)
    val prefix = "[Connector: ${connector.name}] "
    val desc =
      if (schema.description.isBlank()) "${prefix}${schema.name}"
      else if (schema.description.startsWith("[Connector:")) schema.description
      else "$prefix${schema.description}"

    return AgentToolDefinition(
      name = schema.name,
      description = desc,
      propertySpecs = parsedSpecs,
      required = requiredList,
      riskLevel = mappedRisk,
      availableInPlanMode = schema.riskLevel == RiskLevel.READ,
      allowAdditionalProperties = allowAdditional,
    )
  }

  private fun validateArguments(definition: AgentToolDefinition, rawJson: String): JSONObject {
    require(rawJson.length <= MAX_ARGUMENT_LENGTH) { "Tool arguments exceed the size limit." }
    val arguments = JSONObject(rawJson)
    val keys = arguments.keys().asSequence().toSet()
    require(definition.required.all(arguments::has)) { "Missing required tool argument." }
    if (!definition.allowAdditionalProperties) {
      require(keys.all { it in definition.properties }) { "Unknown tool argument." }
    }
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
      val enumValues = definition.propertySpecs[name]?.enumValues.orEmpty()
      if (enumValues.isNotEmpty() && value is String) {
        require(enumValues.any { it.equals(value.trim(), ignoreCase = true) }) {
          "Invalid enum value '$value' for '$name'. Allowed: ${enumValues.joinToString(", ")}."
        }
      }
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
    private val PLAN_EXCLUDED_MUTATING_TOOLS = setOf("write_file", "patch_file")

    private val builtInDefinitions =
      listOf(
        AgentToolDefinition(
          name = "list_dir",
          description = "List files and subdirectories inside the active workspace.",
          propertySpecs =
            mapOf(
              "path" to ToolPropertySchema("string", "Workspace-relative directory path ('.' for root)."),
              "depth" to ToolPropertySchema("integer", "Maximum recursion depth (1 to 6)."),
            ),
          required = listOf("path"),
          riskLevel = ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          name = "read_file",
          description = "Read a text file inside the active workspace.",
          propertySpecs =
            mapOf(
              "path" to ToolPropertySchema("string", "Workspace-relative file path to read."),
              "start_line" to ToolPropertySchema("integer", "Optional 1-indexed inclusive start line."),
              "end_line" to ToolPropertySchema("integer", "Optional 1-indexed inclusive end line."),
            ),
          required = listOf("path"),
          riskLevel = ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          name = "search_files",
          description = "Search text in files inside the active workspace and return bounded snippets.",
          propertySpecs =
            mapOf(
              "query" to ToolPropertySchema("string", "Case-insensitive search substring (2 to 200 chars)."),
              "path" to ToolPropertySchema("string", "Optional directory scope inside the workspace."),
              "limit" to ToolPropertySchema("integer", "Maximum number of matching lines to return (1 to 20)."),
            ),
          required = listOf("query"),
          riskLevel = ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          name = "web_search",
          description = "Search the public web with Brave Search. Queries are sent to Brave; do not include secrets or private code.",
          propertySpecs =
            mapOf(
              "query" to ToolPropertySchema("string", "Public search query with zero secrets or private code."),
              "limit" to ToolPropertySchema("integer", "Maximum web results to retrieve (1 to 10)."),
            ),
          required = listOf("query"),
          riskLevel = ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          name = "query_market_snapshot",
          description = "Query current market stream telemetry.",
          propertySpecs =
            mapOf(
              "symbols_csv" to ToolPropertySchema("string", "Comma-separated ticker symbols, e.g. 'BTC-USD,ETH-USD'."),
            ),
          required = emptyList(),
          riskLevel = ToolRiskLevel.READ_ONLY,
          availableInPlanMode = true,
        ),
        AgentToolDefinition(
          name = "write_file",
          description = "Create a new workspace file or overwrite an entire file; requires operator approval. Prefer patch_file for surgical edits to existing files.",
          propertySpecs =
            mapOf(
              "path" to ToolPropertySchema("string", "Workspace-relative file path to create or replace."),
              "content" to ToolPropertySchema("string", "Complete UTF-8 file contents to write."),
              "summary" to ToolPropertySchema("string", "Concise summary explaining the file change."),
            ),
          required = listOf("path", "content", "summary"),
          riskLevel = ToolRiskLevel.MUTATING,
          availableInPlanMode = false,
        ),
        AgentToolDefinition(
          name = "patch_file",
          description = "Apply a targeted search-and-replace patch to an existing workspace file using an exact unique search_block; requires operator approval.",
          propertySpecs =
            mapOf(
              "path" to ToolPropertySchema("string", "Workspace-relative path of an existing file to patch."),
              "search_block" to ToolPropertySchema("string", "Exact verbatim snippet in the file that matches uniquely once."),
              "replace_block" to ToolPropertySchema("string", "Replacement text for search_block."),
              "summary" to ToolPropertySchema("string", "Concise summary explaining the targeted edit."),
            ),
          required = listOf("path", "search_block", "replace_block", "summary"),
          riskLevel = ToolRiskLevel.MUTATING,
          availableInPlanMode = false,
        ),
        AgentToolDefinition(
          name = "delete_file",
          description = "Propose deleting a workspace file; requires operator approval.",
          propertySpecs =
            mapOf(
              "path" to ToolPropertySchema("string", "Workspace-relative file path to delete."),
              "reason" to ToolPropertySchema("string", "Justification for deleting the file."),
            ),
          required = listOf("path", "reason"),
          riskLevel = ToolRiskLevel.DESTRUCTIVE,
        ),
        AgentToolDefinition(
          name = "create_dir",
          description = "Propose creating a workspace directory; requires operator approval.",
          propertySpecs =
            mapOf(
              "path" to ToolPropertySchema("string", "Workspace-relative directory path to create."),
              "reason" to ToolPropertySchema("string", "Justification for creating the directory."),
            ),
          required = listOf("path", "reason"),
          riskLevel = ToolRiskLevel.MUTATING,
        ),
        AgentToolDefinition(
          name = "run_command",
          description = "Run a command in the configured sandbox; requires operator approval.",
          propertySpecs =
            mapOf(
              "command" to ToolPropertySchema("string", "Shell command to execute inside the sandbox workspace."),
              "working_dir" to ToolPropertySchema("string", "Working directory inside the sandbox."),
            ),
          required = listOf("command"),
          riskLevel = ToolRiskLevel.DESTRUCTIVE,
        ),
        AgentToolDefinition(
          name = "git_sync",
          description = "Inspect status or propose repository sync actions; mutations require approval.",
          propertySpecs =
            mapOf(
              "action" to
                ToolPropertySchema(
                  type = "string",
                  description = "Git operation to perform.",
                  enumValues = listOf("status", "pull", "commit", "push"),
                ),
              "repo" to ToolPropertySchema("string", "Optional GitHub owner/repo full name."),
              "branch" to ToolPropertySchema("string", "Target Git branch name."),
              "commit_message" to ToolPropertySchema("string", "Commit message when committing/pushing."),
            ),
          required = listOf("action"),
          riskLevel = ToolRiskLevel.MUTATING,
          availableInPlanMode = true,
        ),
      )
  }
}
