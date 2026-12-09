package com.shellpilot.app.presentation.shell.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ConnectorToolSchema
import com.shellpilot.app.domain.model.ConnectorType
import com.shellpilot.app.domain.model.McpTransport
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

private val AUTH_AMBER_ACCENT = Color(0xFFD29922)

internal fun riskLevelColor(riskLevel: RiskLevel): Color =
  when (riskLevel) {
    RiskLevel.READ -> Color(0xFF3FB950)
    RiskLevel.WRITE -> AUTH_AMBER_ACCENT
    RiskLevel.NETWORK -> Color(0xFF58A6FF)
    RiskLevel.SYSTEM_EXEC -> Color(0xFFF85149)
  }

internal fun statusIndicatorColor(status: ConnectionStatus): Color =
  when (status) {
    ConnectionStatus.CONNECTED -> Color(0xFF3FB950)
    ConnectionStatus.AUTH_REQUIRED -> AUTH_AMBER_ACCENT
    ConnectionStatus.ERROR -> Color(0xFFF85149)
    ConnectionStatus.DISCONNECTED,
    ConnectionStatus.NOT_INSTALLED -> Color(0xFF8B949E)
  }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConnectorDetailSheet(
  connector: ConnectorItem,
  isWorkspaceAlwaysAllow: Boolean,
  isTesting: Boolean,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onDismiss: () -> Unit,
  onEvent: (MainUiEvent) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val envDrafts =
    remember(connector.id) {
      mutableStateMapOf<String, String>().apply {
        connector.requiredEnvKeys.forEach { req -> put(req.key, "") }
        connector.envVars.keys.forEach { key -> if (!containsKey(key)) put(key, "") }
      }
    }
  val revealedKeys = remember(connector.id) { mutableStateMapOf<String, Boolean>() }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = Modifier.testTag("connector_detail_sheet_${connector.id}"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .navigationBarsPadding()
          .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = connector.name,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "${connector.type.label} · ${connector.category} · v${connector.version} by ${connector.author}",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        }
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, statusIndicatorColor(connector.connectionStatus)),
        ) {
          Text(
            text = connector.connectionStatus.label.uppercase(),
            style = ShellCodeTextStyles.toolBadge,
            color = statusIndicatorColor(connector.connectionStatus),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
          )
        }
      }

      Text(
        text = connector.description,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      if (!connector.sourceUrl.isNullOrBlank()) {
        Text(
          text = "Endpoint / Source: ${connector.sourceUrl}",
          style = ShellCodeTextStyles.codeSnippet,
          color = ShellTheme.colors.secondaryText,
        )
      }

      if (!connector.lastError.isNullOrBlank()) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.ErrorOutline,
              contentDescription = null,
              tint = ShellTheme.colors.dangerAccent,
              modifier = Modifier.size(16.dp),
            )
            Text(
              text = connector.lastError,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.dangerAccent,
            )
          }
        }
      }

      if (connector.isInstalled &&
        (connector.type == ConnectorType.MCP_SERVER || connector.type == ConnectorType.PLUGIN)
      ) {
        Surface(
          shape = MaterialTheme.shapes.small,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
              Text(
                text = "Always allow this connector in this workspace",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  "Skip the per-call consent card in this workspace only. Global Auto-Allow never bypasses external connectors.",
                style = MaterialTheme.typography.bodySmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
            Switch(
              checked = isWorkspaceAlwaysAllow,
              onCheckedChange = { allowed ->
                onEvent(MainUiEvent.SetConnectorWorkspaceAlwaysAllow(connector.id, allowed))
              },
              modifier =
                Modifier.minimumInteractiveComponentSize()
                  .testTag("connector_workspace_trust_switch_${connector.id}"),
            )
          }
        }
      }

      if (connector.permissions.isNotEmpty()) {
        Text(
          text = "PERMISSIONS & SCOPES",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          connector.permissions.forEach { perm ->
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  modifier = Modifier.weight(1f).padding(end = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    border = BorderStroke(1.dp, riskLevelColor(perm.riskLevel)),
                    color = ShellTheme.colors.surfaceSubtle,
                  ) {
                    Text(
                      text = perm.riskLevel.name,
                      style = ShellCodeTextStyles.toolBadge,
                      color = riskLevelColor(perm.riskLevel),
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                  }
                  Text(
                    text = perm.label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                }
                Switch(
                  checked = perm.granted,
                  enabled = connector.isInstalled,
                  onCheckedChange = { granted ->
                    onEvent(
                      MainUiEvent.SetConnectorPermission(
                        connectorId = connector.id,
                        permissionId = perm.permissionId,
                        granted = granted,
                      )
                    )
                  },
                  modifier =
                    Modifier.minimumInteractiveComponentSize()
                      .testTag("connector_perm_switch_${perm.permissionId}"),
                )
              }
            }
          }
        }
      }

      val allEnvKeys =
        (connector.requiredEnvKeys.map { it.key } + connector.envVars.keys).distinct()
      if (allEnvKeys.isNotEmpty()) {
        Text(
          text = "CREDENTIALS & ENVIRONMENT (KEYSTORE)",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
        allEnvKeys.forEach { key ->
          val req = connector.requiredEnvKeys.firstOrNull { it.key == key }
          val savedMask = connector.envVars[key]
          val draft = envDrafts[key].orEmpty()
          val isSecret = req?.isSecret ?: true
          val revealed = revealedKeys[key] == true

          OutlinedTextField(
            value = draft,
            onValueChange = { next ->
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { envDrafts[key] = next }
              } else {
                envDrafts[key] = next
              }
            },
            label = {
              val suffix =
                if (!savedMask.isNullOrBlank()) " (saved: $savedMask)"
                else if (req?.required == true) " (required)"
                else ""
              Text("${req?.label ?: key}$suffix")
            },
            placeholder = { Text(req?.placeholder ?: "Enter $key") },
            singleLine = true,
            visualTransformation =
              if (!isSecret || (revealed && !isKeyActionLocked)) VisualTransformation.None
              else PasswordVisualTransformation(),
            trailingIcon = {
              if (isSecret) {
                IconButton(
                  onClick = {
                    if (isKeyActionLocked) {
                      onRequestBiometricUnlock { revealedKeys[key] = true }
                    } else {
                      revealedKeys[key] = !revealed
                    }
                  },
                  modifier = Modifier.minimumInteractiveComponentSize(),
                ) {
                  Icon(
                    imageVector =
                      if (revealed && !isKeyActionLocked) Icons.Outlined.VisibilityOff
                      else Icons.Outlined.Visibility,
                    contentDescription = "Toggle credential visibility",
                  )
                }
              }
            },
            textStyle = ShellCodeTextStyles.codeSnippet,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                unfocusedBorderColor = ShellTheme.colors.border,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .testTag("connector_detail_env_${connector.id}_$key"),
          )
        }

        Button(
          onClick = {
            val nonEmpty = envDrafts.filterValues { it.isNotBlank() }.toMap()
            val action = {
              onEvent(MainUiEvent.SaveConnectorEnvVars(connector.id, nonEmpty))
              nonEmpty.keys.forEach { k -> envDrafts[k] = "" }
            }
            if (isKeyActionLocked) {
              onRequestBiometricUnlock(action)
            } else {
              action()
            }
          },
          enabled = envDrafts.values.any { it.isNotBlank() },
          shape = MaterialTheme.shapes.small,
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("save_connector_env_${connector.id}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Lock,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text("Save Credentials to Keystore")
        }
      }

      if (connector.effectiveTools.isNotEmpty()) {
        Text(
          text = "EXPOSED TOOLS (${connector.effectiveTools.size})",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          connector.effectiveTools.forEach { tool ->
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = tool.name,
                    style = ShellCodeTextStyles.codeSnippet,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = tool.riskLevel.name,
                    style = ShellCodeTextStyles.toolBadge,
                    color = riskLevelColor(tool.riskLevel),
                  )
                }
                if (tool.description.isNotBlank()) {
                  Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
              }
            }
          }
        }
      }

      if (connector.skillMarkdownContent.isNotBlank()) {
        Text(
          text = "SKILL INSTRUCTIONS (SKILL.MD)",
          style = ShellCodeTextStyles.toolBadge,
          color = ShellTheme.colors.secondaryText,
        )
        Surface(
          shape = MaterialTheme.shapes.small,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = connector.skillMarkdownContent.take(2400),
            style = ShellCodeTextStyles.codeSnippet,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      HorizontalDivider(color = ShellTheme.colors.border)

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (connector.isInstalled) {
          OutlinedButton(
            onClick = { onEvent(MainUiEvent.TestConnectorConnection(connector.id)) },
            enabled = !isTesting,
            shape = MaterialTheme.shapes.small,
            modifier =
              Modifier.weight(1f)
                .heightIn(min = 48.dp)
                .testTag("detail_test_connector_${connector.id}"),
          ) {
            if (isTesting) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Test")
            }
          }
          OutlinedButton(
            onClick = { onEvent(MainUiEvent.UninstallConnector(connector.id)) },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier =
              Modifier.weight(1f)
                .heightIn(min = 48.dp)
                .testTag("detail_uninstall_connector_${connector.id}"),
          ) {
            Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_uninstall_connector))
          }
        } else {
          Button(
            onClick = { onEvent(MainUiEvent.InstallConnector(connector.id)) },
            shape = MaterialTheme.shapes.small,
            modifier =
              Modifier.weight(1f)
                .heightIn(min = 48.dp)
                .testTag("detail_install_connector_${connector.id}"),
          ) {
            Text(stringResource(R.string.action_install_connector))
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddCustomConnectorSheet(
  discoveredMcpTools: List<ConnectorToolSchema>,
  isDiscoveringMcpTools: Boolean,
  mcpDiscoveryStatus: String?,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onDismiss: () -> Unit,
  onEvent: (MainUiEvent) -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var selectedTab by remember { mutableIntStateOf(0) }

  // Custom Skill form state
  var skillName by remember { mutableStateOf("") }
  var skillDesc by remember { mutableStateOf("") }
  var skillUrl by remember { mutableStateOf("") }
  var skillMarkdown by remember { mutableStateOf("") }

  // Custom MCP form state
  var mcpName by remember { mutableStateOf("") }
  var mcpDesc by remember { mutableStateOf("") }
  var mcpTransport by remember { mutableStateOf(McpTransport.SSE_HTTP) }
  var mcpUrl by remember { mutableStateOf("") }
  var mcpCommand by remember { mutableStateOf("") }
  var mcpArgs by remember { mutableStateOf("") }
  var mcpEnvInput by remember { mutableStateOf("") }

  // Custom Plugin form state
  var pluginManifest by remember {
    mutableStateOf(
      """
      {
        "name": "Custom Workflow Plugin",
        "description": "Bundled MCP tools + domain skill instructions",
        "category": "Custom Plugins",
        "entrypointType": "MCP_BUNDLE",
        "transport": "SSE_HTTP",
        "url": "https://mcp.example.com/sse"
      }
      """.trimIndent()
    )
  }
  var pluginSkillMd by remember { mutableStateOf("") }

  val readTextFromUri: (Uri) -> String? = { uri ->
    runCatching {
      context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
        it.readText()
      }
    }.getOrNull()
  }

  val skillFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        readTextFromUri(uri)?.let { text ->
          skillMarkdown = text
          if (skillName.isBlank()) {
            skillName =
              text.lineSequence()
                .firstOrNull { it.trim().startsWith("#") }
                ?.trim()
                ?.trimStart('#')
                ?.trim()
                .orEmpty()
          }
        }
      }
    }

  val pluginManifestPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        readTextFromUri(uri)?.let { pluginManifest = it }
      }
    }

  val pluginSkillPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) {
        readTextFromUri(uri)?.let { pluginSkillMd = it }
      }
    }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    modifier = Modifier.testTag("add_custom_connector_sheet"),
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .navigationBarsPadding()
          .padding(horizontal = 16.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = "Add Custom Connector",
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )

      PrimaryTabRow(selectedTabIndex = selectedTab) {
        Tab(
          selected = selectedTab == 0,
          onClick = { selectedTab = 0 },
          text = { Text("Skill") },
          icon = { Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp)) },
          modifier = Modifier.testTag("add_custom_tab_skill"),
        )
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          text = { Text("MCP Server") },
          icon = { Icon(Icons.Outlined.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) },
          modifier = Modifier.testTag("add_custom_tab_mcp"),
        )
        Tab(
          selected = selectedTab == 2,
          onClick = { selectedTab = 2 },
          text = { Text("Plugin") },
          icon = { Icon(Icons.Outlined.Extension, contentDescription = null, modifier = Modifier.size(16.dp)) },
          modifier = Modifier.testTag("add_custom_tab_plugin"),
        )
      }

      when (selectedTab) {
        0 -> {
          OutlinedTextField(
            value = skillName,
            onValueChange = { skillName = it },
            label = { Text("Skill Name") },
            placeholder = { Text("e.g., Strict Rust Async Review") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_skill_name_input"),
          )
          OutlinedTextField(
            value = skillDesc,
            onValueChange = { skillDesc = it },
            label = { Text("Short Description (for auto-matching)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_skill_desc_input"),
          )
          OutlinedTextField(
            value = skillUrl,
            onValueChange = { skillUrl = it },
            label = { Text("GitHub SKILL.md URL (optional)") },
            placeholder = { Text("https://raw.githubusercontent.com/.../SKILL.md") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_skill_url_input"),
          )
          OutlinedButton(
            onClick = { skillFilePicker.launch(arrayOf("text/markdown", "text/plain", "*/*")) },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("import_skill_file_button"),
          ) {
            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Import Local .md File")
          }
          OutlinedTextField(
            value = skillMarkdown,
            onValueChange = { skillMarkdown = it },
            label = { Text("Markdown Instructions (or leave blank to fetch URL)") },
            minLines = 4,
            maxLines = 8,
            textStyle = ShellCodeTextStyles.codeSnippet,
            modifier = Modifier.fillMaxWidth().testTag("custom_skill_markdown_input"),
          )
          Button(
            onClick = {
              onEvent(
                MainUiEvent.InstallCustomSkill(
                  name = skillName,
                  description = skillDesc,
                  category = "Custom Skills",
                  markdownContent = skillMarkdown,
                  sourceUrl = skillUrl.takeIf { it.isNotBlank() },
                )
              )
            },
            enabled = skillName.isNotBlank() && (skillMarkdown.isNotBlank() || skillUrl.isNotBlank()),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("submit_custom_skill_button"),
          ) {
            Text("Install Custom Skill")
          }
        }

        1 -> {
          OutlinedTextField(
            value = mcpName,
            onValueChange = { mcpName = it },
            label = { Text("MCP Server Name") },
            placeholder = { Text("e.g., Linear MCP or Postgres MCP") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_mcp_name_input"),
          )
          OutlinedTextField(
            value = mcpDesc,
            onValueChange = { mcpDesc = it },
            label = { Text("Description (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("custom_mcp_desc_input"),
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = mcpTransport == McpTransport.SSE_HTTP,
              onClick = { mcpTransport = McpTransport.SSE_HTTP },
              label = { Text("HTTP / SSE") },
              leadingIcon = { Icon(Icons.Outlined.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("custom_mcp_transport_sse"),
            )
            FilterChip(
              selected = mcpTransport == McpTransport.STDIO,
              onClick = { mcpTransport = McpTransport.STDIO },
              label = { Text("stdio / Local") },
              leadingIcon = { Icon(Icons.Outlined.Terminal, contentDescription = null, modifier = Modifier.size(16.dp)) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("custom_mcp_transport_stdio"),
            )
          }

          if (mcpTransport == McpTransport.SSE_HTTP) {
            OutlinedTextField(
              value = mcpUrl,
              onValueChange = { mcpUrl = it },
              label = { Text("MCP Server URL") },
              placeholder = { Text("https://mcp.example.com/sse") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("custom_mcp_url_input"),
            )
          } else {
            OutlinedTextField(
              value = mcpCommand,
              onValueChange = { mcpCommand = it },
              label = { Text("Command (or leave empty and use tcp://host:port)") },
              placeholder = { Text("npx") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("custom_mcp_command_input"),
            )
            OutlinedTextField(
              value = mcpArgs,
              onValueChange = { mcpArgs = it },
              label = { Text("Arguments (space-separated) or tcp://127.0.0.1:9876") },
              placeholder = { Text("-y @modelcontextprotocol/server-sqlite ./db.sqlite") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth().testTag("custom_mcp_args_input"),
            )
          }

          OutlinedTextField(
            value = mcpEnvInput,
            onValueChange = { next ->
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { mcpEnvInput = next }
              } else {
                mcpEnvInput = next
              }
            },
            label = { Text("Environment Variables (KEY=VALUE, one per line)") },
            placeholder = { Text("API_TOKEN=secret_value") },
            minLines = 2,
            maxLines = 4,
            textStyle = ShellCodeTextStyles.codeSnippet,
            modifier = Modifier.fillMaxWidth().testTag("custom_mcp_env_input"),
          )

          val parsedEnv = remember(mcpEnvInput) { parseEnvLines(mcpEnvInput) }
          val parsedArgs = remember(mcpArgs) {
            mcpArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() && !it.startsWith("tcp://") }
          }
          val tcpUrlOverride = remember(mcpArgs, mcpUrl) {
            when {
              mcpUrl.startsWith("tcp://") -> mcpUrl.trim()
              mcpArgs.trim().startsWith("tcp://") -> mcpArgs.trim()
              else -> mcpUrl.trim().takeIf { it.isNotBlank() }
            }
          }

          OutlinedButton(
            onClick = {
              val action = {
                onEvent(
                  MainUiEvent.DiscoverCustomMcpTools(
                    transport = mcpTransport,
                    url = tcpUrlOverride,
                    command = mcpCommand.takeIf { it.isNotBlank() },
                    args = parsedArgs,
                    envVars = parsedEnv,
                  )
                )
              }
              if (parsedEnv.isNotEmpty() && isKeyActionLocked) {
                onRequestBiometricUnlock(action)
              } else {
                action()
              }
            },
            enabled = !isDiscoveringMcpTools &&
              (mcpUrl.isNotBlank() || mcpCommand.isNotBlank() || mcpArgs.trim().startsWith("tcp://")),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("discover_custom_mcp_button"),
          ) {
            if (isDiscoveringMcpTools) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Handshaking...")
            } else {
              Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(R.string.action_discover_tools))
            }
          }

          if (!mcpDiscoveryStatus.isNullOrBlank()) {
            Surface(
              shape = MaterialTheme.shapes.small,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.fillMaxWidth().testTag("mcp_discovery_result_card"),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Text(
                  text = mcpDiscoveryStatus,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                discoveredMcpTools.take(8).forEach { tool ->
                  Text(
                    text = "• ${tool.name} (${tool.riskLevel.name}): ${tool.description.take(80)}",
                    style = ShellCodeTextStyles.codeSnippet,
                    color = ShellTheme.colors.diffAddedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          }

          Button(
            onClick = {
              val action = {
                onEvent(
                  MainUiEvent.InstallCustomMcpServer(
                    name = mcpName,
                    description = mcpDesc,
                    transport = mcpTransport,
                    url = tcpUrlOverride,
                    command = mcpCommand.takeIf { it.isNotBlank() },
                    args = parsedArgs,
                    envVars = parsedEnv,
                    discoveredTools = discoveredMcpTools,
                  )
                )
              }
              if (parsedEnv.isNotEmpty() && isKeyActionLocked) {
                onRequestBiometricUnlock(action)
              } else {
                action()
              }
            },
            enabled = mcpName.isNotBlank() &&
              (mcpUrl.isNotBlank() || mcpCommand.isNotBlank() || mcpArgs.trim().startsWith("tcp://")),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("submit_custom_mcp_button"),
          ) {
            Text("Save MCP Server")
          }
        }

        else -> {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { pluginManifestPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("import_plugin_json_button"),
            ) {
              Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("plugin.json")
            }
            OutlinedButton(
              onClick = { pluginSkillPicker.launch(arrayOf("text/markdown", "text/plain", "*/*")) },
              shape = MaterialTheme.shapes.small,
              modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("import_plugin_skill_button"),
            ) {
              Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("SKILL.md")
            }
          }

          OutlinedTextField(
            value = pluginManifest,
            onValueChange = { pluginManifest = it },
            label = { Text("plugin.json Manifest") },
            minLines = 5,
            maxLines = 9,
            textStyle = ShellCodeTextStyles.codeSnippet,
            modifier = Modifier.fillMaxWidth().testTag("custom_plugin_manifest_input"),
          )

          OutlinedTextField(
            value = pluginSkillMd,
            onValueChange = { pluginSkillMd = it },
            label = { Text("Bundled SKILL.md (optional)") },
            minLines = 3,
            maxLines = 6,
            textStyle = ShellCodeTextStyles.codeSnippet,
            modifier = Modifier.fillMaxWidth().testTag("custom_plugin_skill_input"),
          )

          Button(
            onClick = {
              onEvent(
                MainUiEvent.InstallCustomPlugin(
                  manifestJson = pluginManifest,
                  skillMarkdownOverride = pluginSkillMd.takeIf { it.isNotBlank() },
                )
              )
            },
            enabled = pluginManifest.isNotBlank(),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("submit_custom_plugin_button"),
          ) {
            Text("Install Plugin")
          }
        }
      }
    }
  }
}

private fun parseEnvLines(raw: String): Map<String, String> {
  val result = linkedMapOf<String, String>()
  raw.lineSequence().forEach { line ->
    val clean = line.trim()
    if (clean.isEmpty() || clean.startsWith("#")) return@forEach
    val eq = clean.indexOf('=')
    if (eq <= 0) return@forEach
    val key = clean.substring(0, eq).trim()
    val value = clean.substring(eq + 1).trim()
    if (key.isNotEmpty()) {
      result[key] = value
    }
  }
  return result
}
