package com.shellpilot.app.domain.model

enum class ConnectorType(val label: String) {
  SKILL("Skill"),
  MCP_SERVER("MCP Server"),
  PLUGIN("Plugin"),
}

enum class ConnectionStatus(val label: String) {
  CONNECTED("Connected"),
  DISCONNECTED("Disconnected"),
  AUTH_REQUIRED("Auth Needed"),
  ERROR("Error"),
  NOT_INSTALLED("Not Installed"),
}

enum class McpTransport(val label: String) {
  STDIO("stdio"),
  SSE_HTTP("HTTP / SSE"),
}

enum class PluginType(val label: String) {
  MCP_BUNDLE("MCP Bundle"),
  LOCAL_SCRIPT("Local Script"),
  API_CONNECTOR("API Connector"),
}

enum class RiskLevel(val label: String) {
  READ("READ"),
  WRITE("WRITE"),
  NETWORK("NETWORK"),
  SYSTEM_EXEC("SYSTEM_EXEC"),
}

enum class ConnectorApprovalScope {
  ONCE,
  SESSION,
  DENY,
}

data class ConnectorPermission(
  val permissionId: String,
  val label: String,
  val riskLevel: RiskLevel,
  val granted: Boolean = false,
)

data class ConnectorToolSchema(
  val name: String,
  val description: String,
  val inputSchemaJson: String = """{"type":"object","properties":{}}""",
  val riskLevel: RiskLevel = RiskLevel.WRITE,
)

data class ConnectorEnvRequirement(
  val key: String,
  val label: String,
  val isSecret: Boolean = true,
  val required: Boolean = true,
  val placeholder: String = "",
)

data class ConnectorItem(
  val id: String,
  val name: String,
  val type: ConnectorType,
  val category: String,
  val description: String,
  val author: String,
  val version: String,
  val sourceUrl: String? = null,
  val isCurated: Boolean = false,
  val isInstalled: Boolean = false,
  val isEnabled: Boolean = false,
  val connectionStatus: ConnectionStatus = ConnectionStatus.NOT_INSTALLED,
  val lastError: String? = null,
  // SKILL properties
  val skillMarkdownContent: String = "",
  val triggerKeywords: List<String> = emptyList(),
  val autoActivate: Boolean = true,
  // MCP_SERVER properties
  val transport: McpTransport = McpTransport.SSE_HTTP,
  val command: String? = null,
  val args: List<String> = emptyList(),
  val url: String? = null,
  val envVars: Map<String, String> = emptyMap(),
  val requiredEnvKeys: List<ConnectorEnvRequirement> = emptyList(),
  val discoveredTools: List<ConnectorToolSchema> = emptyList(),
  // PLUGIN properties
  val entrypointType: PluginType = PluginType.MCP_BUNDLE,
  val permissions: List<ConnectorPermission> = emptyList(),
  val bundledTools: List<ConnectorToolSchema> = emptyList(),
  val bundledSkills: List<String> = emptyList(),
) {
  val effectiveTools: List<ConnectorToolSchema>
    get() =
      when (type) {
        ConnectorType.MCP_SERVER -> discoveredTools
        ConnectorType.PLUGIN -> (bundledTools + discoveredTools).distinctBy { it.name }
        ConnectorType.SKILL -> emptyList()
      }

  val missingRequiredEnvKeys: List<String>
    get() =
      requiredEnvKeys
        .filter { it.required && envVars[it.key].isNullOrBlank() }
        .map { it.key }
}

data class ConnectorSessionApproval(
  val connectorId: String,
  val sessionId: String,
  val workspaceId: String,
  val scope: ConnectorApprovalScope,
  val grantedAtMs: Long = System.currentTimeMillis(),
)

data class ConnectorHealthReport(
  val connectorId: String,
  val name: String,
  val type: ConnectorType,
  val status: ConnectionStatus,
  val detail: String,
  val missingEnvKeys: List<String> = emptyList(),
  val discoveredTools: List<ConnectorToolSchema> = emptyList(),
  val checkedAtMs: Long = System.currentTimeMillis(),
)

data class ConnectorApprovalRequest(
  val requestId: String,
  val toolCallId: String,
  val connectorId: String,
  val connectorName: String,
  val connectorType: ConnectorType,
  val toolName: String,
  val targetSummary: String,
  val argumentsJson: String,
  val declaredPermissions: List<ConnectorPermission> = emptyList(),
  val decision: ConnectorApprovalScope? = null,
)

data class QuickSetupConnectorPrompt(
  val connectorId: String,
  val name: String,
  val type: ConnectorType,
  val description: String,
  val status: ConnectionStatus,
  val requiredEnvKeys: List<ConnectorEnvRequirement> = emptyList(),
)

enum class ConnectorFilterCategory(val label: String) {
  ALL("All"),
  SKILLS("Skills"),
  MCP_SERVERS("MCP Servers"),
  PLUGINS("Plugins"),
}

enum class ConnectorHubTab(val label: String) {
  BROWSE("Browse"),
  INSTALLED("Installed"),
}
