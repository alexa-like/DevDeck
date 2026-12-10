package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorFilterCategory
import com.shellpilot.app.domain.model.ConnectorHubTab
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ConnectorType
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectorsScreen(
  uiState: MainUiState,
  isKeyActionLocked: Boolean,
  onRequestBiometricUnlock: (() -> Unit) -> Unit,
  onEvent: (MainUiEvent) -> Unit,
  modifier: Modifier = Modifier,
) {
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var activeTab by rememberSaveable { mutableStateOf(ConnectorHubTab.BROWSE) }
  var activeFilter by rememberSaveable { mutableStateOf(ConnectorFilterCategory.ALL) }
  var commitMessageInput by rememberSaveable {
    mutableStateOf("Sync workspace changes from ShellPilot")
  }

  val matchesFilter: (ConnectorItem) -> Boolean = { item ->
    val matchesType =
      when (activeFilter) {
        ConnectorFilterCategory.ALL -> true
        ConnectorFilterCategory.SKILLS -> item.type == ConnectorType.SKILL
        ConnectorFilterCategory.MCP_SERVERS -> item.type == ConnectorType.MCP_SERVER
        ConnectorFilterCategory.PLUGINS -> item.type == ConnectorType.PLUGIN
      }
    val q = searchQuery.trim()
    val matchesQuery =
      q.isEmpty() ||
        item.name.contains(q, ignoreCase = true) ||
        item.description.contains(q, ignoreCase = true) ||
        item.category.contains(q, ignoreCase = true) ||
        item.author.contains(q, ignoreCase = true) ||
        item.triggerKeywords.any { it.contains(q, ignoreCase = true) }
    matchesType && matchesQuery
  }

  val browseItems = remember(uiState.connectors, searchQuery, activeFilter) {
    uiState.connectors.filter(matchesFilter)
  }
  val installedItems = remember(uiState.connectors, searchQuery, activeFilter) {
    uiState.connectors.filter { it.isInstalled && matchesFilter(it) }
  }
  val totalInstalledCount = remember(uiState.connectors) {
    uiState.connectors.count { it.isInstalled }
  }

  Column(
    modifier = modifier.fillMaxSize().testTag("settings_connectors_pane"),
  ) {
    // Top Search + Add Custom Header
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = { Text(stringResource(R.string.connectors_search_hint), maxLines = 1) },
        singleLine = true,
        leadingIcon = {
          Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp))
        },
        trailingIcon = {
          if (searchQuery.isNotEmpty()) {
            IconButton(
              onClick = { searchQuery = "" },
              modifier = Modifier.minimumInteractiveComponentSize().testTag("clear_connector_search"),
            ) {
              Icon(
                Icons.Outlined.Close,
                contentDescription = stringResource(R.string.cd_clear_connector_search),
                modifier = Modifier.size(16.dp),
              )
            }
          }
        },
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = ShellTheme.colors.border,
          ),
        modifier = Modifier.weight(1f).testTag("connectors_search_input"),
      )

      Button(
        onClick = { onEvent(MainUiEvent.SetAddCustomConnectorOpen(true)) },
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag("add_custom_connector_button"),
      ) {
        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text(stringResource(R.string.action_add_custom_connector))
      }
    }

    // Primary Browse / Installed Tabs
    PrimaryTabRow(selectedTabIndex = activeTab.ordinal) {
      Tab(
        selected = activeTab == ConnectorHubTab.BROWSE,
        onClick = { activeTab = ConnectorHubTab.BROWSE },
        text = { Text(stringResource(R.string.connectors_tab_browse)) },
        modifier = Modifier.testTag("connectors_tab_browse"),
      )
      Tab(
        selected = activeTab == ConnectorHubTab.INSTALLED,
        onClick = { activeTab = ConnectorHubTab.INSTALLED },
        text = { Text("${stringResource(R.string.connectors_tab_installed)} ($totalInstalledCount)") },
        modifier = Modifier.testTag("connectors_tab_installed"),
      )
    }

    // Horizontal Category Filter Chips
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 16.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      ConnectorFilterCategory.entries.forEach { category ->
        FilterChip(
          selected = activeFilter == category,
          onClick = { activeFilter = category },
          label = { Text(category.label) },
          modifier =
            Modifier.heightIn(min = 48.dp)
              .testTag("connectors_filter_${category.name.lowercase()}"),
        )
      }
    }

    if (!uiState.connectorStatusMessage.isNullOrBlank()) {
      Surface(
        color = ShellTheme.colors.surfaceSubtle,
        border =
          BorderStroke(
            1.dp,
            if (uiState.connectorStatusSuccess == false) ShellTheme.colors.dangerAccent
            else ShellTheme.colors.border,
          ),
        modifier =
          Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("connectors_status_banner"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector =
              if (uiState.connectorStatusSuccess == false) Icons.Outlined.ErrorOutline
              else Icons.Outlined.CheckCircle,
            contentDescription = null,
            tint =
              if (uiState.connectorStatusSuccess == false) ShellTheme.colors.dangerAccent
              else ShellTheme.colors.diffAddedText,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = uiState.connectorStatusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }
    }

    HorizontalDivider(color = ShellTheme.colors.border)

    LazyColumn(
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("connectors_list"),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (activeTab == ConnectorHubTab.BROWSE) {
        if (browseItems.isEmpty()) {
          item(key = "browse_empty") {
            ConnectorsEmptyCard(
              title = "No matching connectors",
              body = "Try another keyword or add your own Skill, MCP Server, or Plugin.",
              actionLabel = stringResource(R.string.action_add_custom_connector),
              onAction = { onEvent(MainUiEvent.SetAddCustomConnectorOpen(true)) },
            )
          }
        } else {
          items(browseItems, key = { "browse_${it.id}" }, contentType = { "browse_card" }) { item ->
            BrowseConnectorCard(
              item = item,
              isWorking = item.id in uiState.connectorTestingIds,
              onInstall = { onEvent(MainUiEvent.InstallConnector(item.id)) },
              onOpenDetail = { onEvent(MainUiEvent.OpenConnectorDetail(item.id)) },
            )
          }
        }
      } else {
        if (installedItems.isEmpty()) {
          item(key = "installed_empty") {
            ConnectorsEmptyCard(
              title = "No installed connectors match",
              body = "Install curated Skills, MCP Servers, and Plugins from Browse or add a custom endpoint.",
              actionLabel = stringResource(R.string.connectors_tab_browse),
              onAction = { activeTab = ConnectorHubTab.BROWSE },
            )
          }
        } else {
          items(installedItems, key = { "installed_${it.id}" }, contentType = { "installed_card" }) { item ->
            InstalledConnectorCard(
              item = item,
              isWorking = item.id in uiState.connectorTestingIds,
              isWorkspaceTrusted = item.id in uiState.workspaceAlwaysAllowConnectors,
              onToggleEnabled = { enabled ->
                onEvent(MainUiEvent.ToggleConnectorEnabled(item.id, enabled))
              },
              onTestConnection = { onEvent(MainUiEvent.TestConnectorConnection(item.id)) },
              onOpenPermissions = { onEvent(MainUiEvent.OpenConnectorDetail(item.id)) },
              onUninstall = { onEvent(MainUiEvent.UninstallConnector(item.id)) },
            )
          }
        }

        // Preserve Account & Workspace OAuth / PAT integrations right inside Connectors
        item(key = "legacy_integrations_header") {
          Text(
            text = "ACCOUNT & WORKSPACE INTEGRATIONS",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.secondaryText,
            modifier = Modifier.padding(top = 6.dp),
          )
        }
        item(key = "github_oauth_card") {
          GitHubAuthSectionCard(
            authState = uiState.gitHubAuthState,
            gitSyncState = uiState.gitSyncState,
            commitMessage = commitMessageInput,
            onCommitMessageChange = { commitMessageInput = it },
            onSignInGitHub = { onEvent(MainUiEvent.SignInWithGitHub) },
            onCancelSignIn = { onEvent(MainUiEvent.CancelGitHubSignIn) },
            onSignOutGitHub = {
              if (isKeyActionLocked) {
                onRequestBiometricUnlock { onEvent(MainUiEvent.SignOutGitHub) }
              } else {
                onEvent(MainUiEvent.SignOutGitHub)
              }
            },
            onOpenRepoPicker = { onEvent(MainUiEvent.SetGitRepoSheetOpen(true)) },
            onRequestGitPush = {
              onEvent(MainUiEvent.RequestGitPushApproval(commitMessageInput))
            },
            onOpenBranchPrSheet = { onEvent(MainUiEvent.SetBranchPrSheetOpen(true)) },
          )
        }
        items(
          items = uiState.externalConnectors,
          key = { "ext_${it.type.name}" },
          contentType = { "legacy_external_connector" },
        ) { ext ->
          ExternalConnectorCard(
            state = ext,
            isKeyActionLocked = isKeyActionLocked,
            onRequestBiometricUnlock = onRequestBiometricUnlock,
            onConnect = { token -> onEvent(MainUiEvent.ConnectExternalTool(ext.type, token)) },
            onDisconnect = { onEvent(MainUiEvent.DisconnectExternalTool(ext.type)) },
            isVercelOAuthEnabled = uiState.backendCapabilities.oauthEnabled,
            onStartVercelOAuth = { onEvent(MainUiEvent.StartVercelOAuthSignIn) },
            onSelectVercelTeam = { teamId -> onEvent(MainUiEvent.SelectVercelTeam(teamId)) },
          )
        }
      }
    }
  }

  val detailConnector =
    uiState.selectedConnectorDetailId?.let { id ->
      uiState.connectors.firstOrNull { it.id == id }
    }
  if (detailConnector != null) {
    ConnectorDetailSheet(
      connector = detailConnector,
      isWorkspaceAlwaysAllow = detailConnector.id in uiState.workspaceAlwaysAllowConnectors,
      isTesting = detailConnector.id in uiState.connectorTestingIds,
      isKeyActionLocked = isKeyActionLocked,
      onRequestBiometricUnlock = onRequestBiometricUnlock,
      onDismiss = { onEvent(MainUiEvent.OpenConnectorDetail(null)) },
      onEvent = onEvent,
    )
  }

  if (uiState.isAddCustomConnectorOpen) {
    AddCustomConnectorSheet(
      discoveredMcpTools = uiState.discoveredMcpPreviewTools,
      isDiscoveringMcpTools = uiState.isDiscoveringMcpTools,
      mcpDiscoveryStatus = uiState.mcpDiscoveryStatus,
      isKeyActionLocked = isKeyActionLocked,
      onRequestBiometricUnlock = onRequestBiometricUnlock,
      onDismiss = { onEvent(MainUiEvent.SetAddCustomConnectorOpen(false)) },
      onEvent = onEvent,
    )
  }
}

@Composable
private fun BrowseConnectorCard(
  item: ConnectorItem,
  isWorking: Boolean,
  onInstall: () -> Unit,
  onOpenDetail: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("connector_browse_card_${item.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = connectorTypeIcon(item.type),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Column {
            Text(
              text = item.name,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${item.type.label} · ${item.category} · ${item.author}",
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
        ) {
          Text(
            text = item.type.label.uppercase(),
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }

      Text(
        text = item.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (item.effectiveTools.isNotEmpty()) {
          Text(
            text = "${item.effectiveTools.size} tool(s)",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.secondaryText,
          )
        }
        if (item.requiredEnvKeys.isNotEmpty()) {
          Text(
            text = "Needs ${item.requiredEnvKeys.joinToString { it.key }}",
            style = ShellCodeTextStyles.toolBadge,
            color = riskLevelColor(RiskLevel.WRITE),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
        }
        Spacer(modifier = Modifier.weight(1f))
        OutlinedButton(
          onClick = onOpenDetail,
          shape = MaterialTheme.shapes.small,
          modifier = Modifier.heightIn(min = 48.dp).testTag("inspect_connector_${item.id}"),
        ) {
          Text("Inspect")
        }
        if (item.isInstalled) {
          OutlinedButton(
            onClick = onOpenDetail,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.diffAddedText),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.diffAddedText),
            modifier = Modifier.heightIn(min = 48.dp).testTag("installed_badge_connector_${item.id}"),
          ) {
            Text("Installed")
          }
        } else {
          Button(
            onClick = onInstall,
            enabled = !isWorking,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.heightIn(min = 48.dp).testTag("install_connector_${item.id}"),
          ) {
            if (isWorking) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Text(stringResource(R.string.action_install_connector))
            }
          }
        }
      }
    }
  }
}

@Composable
private fun InstalledConnectorCard(
  item: ConnectorItem,
  isWorking: Boolean,
  isWorkspaceTrusted: Boolean,
  onToggleEnabled: (Boolean) -> Unit,
  onTestConnection: () -> Unit,
  onOpenPermissions: () -> Unit,
  onUninstall: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("connector_installed_card_${item.id}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Box(
            modifier =
              Modifier.size(10.dp)
                .clip(CircleShape)
                .background(statusIndicatorColor(item.connectionStatus))
                .testTag("connector_status_dot_${item.id}")
          )
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = item.name,
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = "${item.type.label} · ${item.connectionStatus.label}",
              style = ShellCodeTextStyles.toolBadge,
              color = statusIndicatorColor(item.connectionStatus),
            )
          }
        }

        Switch(
          checked = item.isEnabled,
          onCheckedChange = onToggleEnabled,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("toggle_connector_${item.id}"),
        )
      }

      Text(
        text = item.description,
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )

      if (item.missingRequiredEnvKeys.isNotEmpty()) {
        Text(
          text = "Auth needed: missing ${item.missingRequiredEnvKeys.joinToString(", ")}",
          style = MaterialTheme.typography.labelSmall,
          color = statusIndicatorColor(ConnectionStatus.AUTH_REQUIRED),
        )
      }

      if (isWorkspaceTrusted) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Shield,
            contentDescription = null,
            tint = ShellTheme.colors.diffAddedText,
            modifier = Modifier.size(14.dp),
          )
          Text(
            text = "Trusted in active workspace",
            style = MaterialTheme.typography.labelSmall,
            color = ShellTheme.colors.diffAddedText,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = onTestConnection,
          enabled = !isWorking,
          shape = MaterialTheme.shapes.small,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("test_connector_${item.id}"),
        ) {
          if (isWorking) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.action_test_connector), maxLines = 1)
          }
        }

        OutlinedButton(
          onClick = onOpenPermissions,
          shape = MaterialTheme.shapes.small,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("permissions_connector_${item.id}"),
        ) {
          Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(stringResource(R.string.action_permissions), maxLines = 1)
        }

        IconButton(
          onClick = onUninstall,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("uninstall_connector_${item.id}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.DeleteOutline,
            contentDescription = stringResource(R.string.action_uninstall_connector),
            tint = ShellTheme.colors.dangerAccent,
          )
        }
      }
    }
  }
}

@Composable
private fun ConnectorsEmptyCard(
  title: String,
  body: String,
  actionLabel: String,
  onAction: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.small,
    color = ShellTheme.colors.surfaceSubtle,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = body,
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )
      OutlinedButton(
        onClick = onAction,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(actionLabel)
      }
    }
  }
}

private fun connectorTypeIcon(type: ConnectorType) =
  when (type) {
    ConnectorType.SKILL -> Icons.Outlined.Description
    ConnectorType.MCP_SERVER -> Icons.Outlined.Hub
    ConnectorType.PLUGIN -> Icons.Outlined.Extension
  }
