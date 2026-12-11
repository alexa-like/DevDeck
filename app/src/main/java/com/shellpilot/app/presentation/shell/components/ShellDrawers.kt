package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.GitHubRepoSummary
import com.shellpilot.app.domain.model.MarketStreamMode
import com.shellpilot.app.domain.model.MarketTelemetrySnapshot
import com.shellpilot.app.domain.model.ProjectContext
import com.shellpilot.app.domain.model.ProviderKeySlot
import com.shellpilot.app.domain.model.SandboxConnectionState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSwitcherSheet(
  projects: List<ProjectContext>,
  activeProject: ProjectContext,
  onSelectProject: (ProjectContext) -> Unit,
  onCreateProject: (name: String, branch: String, sandboxImage: String) -> Unit,
  onRenameProject: (projectId: String, newName: String) -> Unit,
  onDeleteProject: (projectId: String) -> Unit,
  allowCreateProject: Boolean = true,
  onOpenGitHubHub: (() -> Unit)? = null,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var showCreateForm by remember(allowCreateProject) { mutableStateOf(false) }
  var newName by remember { mutableStateOf("") }
  var newBranch by remember { mutableStateOf("main") }
  var newImage by remember { mutableStateOf("node:22-alpine") }
  var renamingProjectId by remember { mutableStateOf<String?>(null) }
  var renameDraft by remember { mutableStateOf("") }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState())
          .padding(bottom = 16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "WORKSPACES (${projects.size})",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (onOpenGitHubHub != null) {
            OutlinedButton(
              onClick = {
                onDismiss()
                onOpenGitHubHub()
              },
              shape = MaterialTheme.shapes.extraSmall,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              modifier = Modifier.heightIn(min = 48.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.CloudDownload,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text("GitHub", style = MaterialTheme.typography.labelSmall)
            }
          }
          if (allowCreateProject) {
            Button(
              onClick = {
                onCreateProject("", "main", "node:22-alpine")
                onDismiss()
              },
              shape = MaterialTheme.shapes.extraSmall,
              modifier =
                Modifier.heightIn(min = 48.dp).testTag("toggle_create_project_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(4.dp))
              Text("New Workspace", style = MaterialTheme.typography.labelSmall)
            }
          }
          IconButton(onClick = onDismiss) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_close_sheet),
            )
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (allowCreateProject && showCreateForm) {
          Surface(
            shape = MaterialTheme.shapes.small,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text(
                text = "CREATE WORKSPACE",
                style = ShellCodeTextStyles.toolBadge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              OutlinedTextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("Workspace Name (e.g. billing-service)") },
                singleLine = true,
                textStyle = ShellCodeTextStyles.codeSnippet,
                modifier = Modifier.fillMaxWidth().testTag("create_project_name_input"),
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedTextField(
                  value = newBranch,
                  onValueChange = { newBranch = it },
                  label = { Text("Branch") },
                  singleLine = true,
                  textStyle = ShellCodeTextStyles.codeSnippet,
                  modifier = Modifier.weight(0.8f).testTag("create_project_branch_input"),
                )
                OutlinedTextField(
                  value = newImage,
                  onValueChange = { newImage = it },
                  label = { Text("Container Image") },
                  singleLine = true,
                  textStyle = ShellCodeTextStyles.codeSnippet,
                  modifier = Modifier.weight(1.2f).testTag("create_project_image_input"),
                )
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = { showCreateForm = false },
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                  Text("Cancel")
                }
                Button(
                  onClick = {
                    val clean = newName.trim()
                    if (clean.isNotEmpty()) {
                      onCreateProject(
                        clean,
                        newBranch.trim().ifEmpty { "main" },
                        newImage.trim().ifEmpty { "node:22-alpine" },
                      )
                      newName = ""
                      showCreateForm = false
                    }
                  },
                  enabled = newName.isNotBlank(),
                  shape = MaterialTheme.shapes.small,
                  elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                  colors =
                    ButtonDefaults.buttonColors(
                      containerColor = MaterialTheme.colorScheme.primary,
                      contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                  modifier =
                    Modifier.weight(1f)
                      .heightIn(min = 48.dp)
                      .testTag("create_project_confirm_button"),
                ) {
                  Text("Create")
                }
              }
            }
          }
        }

        projects.forEach { project ->
          val isActive = project.id == activeProject.id
          val isRenaming = renamingProjectId == project.id
          Surface(
            shape = MaterialTheme.shapes.small,
            color =
              if (isActive) ShellTheme.colors.surfaceSubtle
              else MaterialTheme.colorScheme.surface,
            border =
              BorderStroke(
                1.dp,
                if (isActive) MaterialTheme.colorScheme.onSurface else ShellTheme.colors.border,
              ),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 56.dp)
                .testTag("project_option_${project.id}")
                .clickable(enabled = !isRenaming) { onSelectProject(project) },
          ) {
            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(
                  modifier = Modifier.weight(1f),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = project.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "${project.branch} · ${project.sandboxImage}",
                    style = ShellCodeTextStyles.codeSnippet,
                    color = ShellTheme.colors.secondaryText,
                  )
                  if (!project.boundRepoFullName.isNullOrBlank()) {
                    Text(
                      text = "GitHub: ${project.boundRepoFullName}",
                      style = ShellCodeTextStyles.toolBadge,
                      color = ShellTheme.colors.diffAddedText,
                    )
                  }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                  if (isActive) {
                    Icon(
                      imageVector = Icons.Outlined.Check,
                      contentDescription = "Active workspace",
                      tint = MaterialTheme.colorScheme.onSurface,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  IconButton(
                    onClick = {
                      renamingProjectId = project.id
                      renameDraft = project.name
                    },
                    modifier =
                      Modifier.minimumInteractiveComponentSize()
                        .testTag("rename_project_${project.id}"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.Edit,
                      contentDescription = "Rename ${project.name}",
                      tint = ShellTheme.colors.secondaryText,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  if (projects.size > 1) {
                    IconButton(
                      onClick = { onDeleteProject(project.id) },
                      modifier =
                        Modifier.minimumInteractiveComponentSize()
                          .testTag("delete_project_${project.id}"),
                    ) {
                      Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete ${project.name}",
                        tint = ShellTheme.colors.dangerAccent,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                  }
                }
              }

              if (isRenaming) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    label = { Text("New workspace name") },
                    singleLine = true,
                    textStyle = ShellCodeTextStyles.codeSnippet,
                    modifier = Modifier.weight(1f).testTag("rename_project_input"),
                  )
                  Button(
                    onClick = {
                      val clean = renameDraft.trim()
                      if (clean.isNotEmpty()) {
                        onRenameProject(project.id, clean)
                        renamingProjectId = null
                      }
                    },
                    enabled = renameDraft.isNotBlank(),
                    shape = MaterialTheme.shapes.extraSmall,
                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
                    colors =
                      ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                      ),
                    modifier =
                      Modifier.heightIn(min = 48.dp).testTag("rename_project_confirm_button"),
                  ) {
                    Text("Save")
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SandboxConnectionSheet(
  currentState: SandboxConnectionState,
  initialEndpointUrl: String,
  hasBoundSandboxToken: Boolean = false,
  onConnectRemote: (endpointWss: String, token: String) -> Unit,
  onDisconnect: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var endpointUrl by remember(initialEndpointUrl) {
    mutableStateOf(
      initialEndpointUrl.ifBlank { "wss://sandbox.shellpilot.internal/v1/exec" }
    )
  }
  var sessionToken by remember { mutableStateOf("") }
  var revealToken by remember { mutableStateOf(false) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "SANDBOX BRIDGE · ${currentState.name}",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.cd_close_sheet),
          )
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        OutlinedTextField(
          value = endpointUrl,
          onValueChange = { endpointUrl = it },
          label = { Text("Remote WSS Container Endpoint") },
          singleLine = true,
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("sandbox_wss_input"),
        )
        OutlinedTextField(
          value = sessionToken,
          onValueChange = { sessionToken = it },
          label = {
            Text(
              if (hasBoundSandboxToken) "Session Bearer Token (leave blank to use Vault secret)"
              else "Session Bearer Token (saved in Keystore Vault)"
            )
          },
          singleLine = true,
          visualTransformation =
            if (revealToken) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(onClick = { revealToken = !revealToken }) {
              Icon(
                imageVector =
                  if (revealToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                contentDescription = "Toggle token visibility",
              )
            }
          },
          textStyle = ShellCodeTextStyles.codeSnippet,
          colors =
            OutlinedTextFieldDefaults.colors(
              focusedBorderColor = MaterialTheme.colorScheme.onSurface,
              unfocusedBorderColor = ShellTheme.colors.border,
            ),
          modifier = Modifier.fillMaxWidth().testTag("sandbox_token_input"),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = { onConnectRemote(endpointUrl, sessionToken) },
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sandbox_connect_btn"),
          ) {
            Text("Connect WSS")
          }
        }

        if (currentState != SandboxConnectionState.DISCONNECTED) {
          OutlinedButton(
            onClick = onDisconnect,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors =
              ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
          ) {
            Text("Disconnect Sandbox")
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketTelemetrySheet(
  snapshot: MarketTelemetrySnapshot,
  onStartReplay: () -> Unit,
  onPauseStream: () -> Unit,
  onInjectBurst: () -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "MARKET STREAM ENGINE · ${snapshot.mode.name}",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              "Ingested: ${snapshot.totalIngested} · Conflated/Dropped: ${snapshot.droppedOrConflated} · ${snapshot.ticksPerSecond} ticks/s",
            style = MaterialTheme.typography.labelSmall,
            color = ShellTheme.colors.secondaryText,
          )
        }
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.cd_close_sheet),
          )
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        snapshot.latestBySymbol.values.forEach { tick ->
          Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = ShellTheme.colors.surfaceSubtle,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column {
                Text(
                  text = tick.symbol,
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                  text = "seq #${tick.sequence} · spread ${String.format(Locale.US, "%.2f", tick.spreadBps)} bps",
                  style = MaterialTheme.typography.labelSmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
              Text(
                text = String.format(Locale.US, "%.2f", tick.price),
                style = ShellCodeTextStyles.terminalLine,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = {
              if (snapshot.mode == MarketStreamMode.PAUSED) onStartReplay() else onPauseStream()
            },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.border),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
          ) {
            Text(if (snapshot.mode == MarketStreamMode.PAUSED) "Resume Replay" else "Pause Stream")
          }
          Button(
            onClick = onInjectBurst,
            shape = MaterialTheme.shapes.small,
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
            colors =
              ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
              ),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("market_burst_btn"),
          ) {
            Text("Burst 500 Ticks")
          }
        }
      }
    }
  }
}



@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeySlotEditorSheet(
  slot: ProviderKeySlot,
  onSaveKey: (alias: String, secret: String) -> Unit,
  onRevokeKey: (alias: String) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var secretInput by remember(slot.alias) { mutableStateOf("") }
  var revealInput by remember(slot.alias) { mutableStateOf(false) }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = slot.providerName,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = "${slot.alias} · ${slot.storageBackend}",
            style = ShellCodeTextStyles.codeSnippet,
            color = ShellTheme.colors.secondaryText,
          )
        }
        IconButton(onClick = onDismiss) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.cd_close_sheet),
          )
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      if (slot.isConfigured) {
        Surface(
          shape = MaterialTheme.shapes.extraSmall,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "BOUND SECRET: ${slot.maskedPreview ?: "••••••••"}",
            style = ShellCodeTextStyles.codeSnippet,
            color = ShellTheme.colors.diffAddedText,
            modifier = Modifier.padding(10.dp),
          )
        }
      }

      OutlinedTextField(
        value = secretInput,
        onValueChange = { secretInput = it },
        label = { Text("Enter API Key / Token (stored in Keystore)") },
        singleLine = true,
        visualTransformation =
          if (revealInput) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
          IconButton(onClick = { revealInput = !revealInput }) {
            Icon(
              imageVector =
                if (revealInput) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
              contentDescription = "Toggle key visibility",
            )
          }
        },
        textStyle = ShellCodeTextStyles.codeSnippet,
        colors =
          OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.onSurface,
            unfocusedBorderColor = ShellTheme.colors.border,
          ),
        modifier = Modifier.fillMaxWidth().testTag("vault_secret_input"),
      )

      Text(
        text =
          "Credentials are encrypted on-device with AES256-GCM and transmitted exclusively over HTTPS to the selected provider.",
        style = MaterialTheme.typography.bodySmall,
        color = ShellTheme.colors.secondaryText,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (slot.isConfigured) {
          OutlinedButton(
            onClick = { onRevokeKey(slot.alias) },
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            colors =
              ButtonDefaults.outlinedButtonColors(contentColor = ShellTheme.colors.dangerAccent),
            modifier =
              Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_revoke_key_button"),
          ) {
            Text(stringResource(R.string.action_revoke_key))
          }
        }
        Button(
          onClick = { onSaveKey(slot.alias, secretInput) },
          enabled = secretInput.isNotBlank(),
          shape = MaterialTheme.shapes.small,
          elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
          modifier =
            Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_save_key_button"),
        ) {
          Text(stringResource(R.string.action_save_key))
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubRepoPickerSheet(
  repos: List<GitHubRepoSummary>,
  isLoading: Boolean,
  onRefresh: () -> Unit,
  onPullRepo: (repoFullName: String, branch: String) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var manualRepo by remember { mutableStateOf("") }
  var manualBranch by remember { mutableStateOf("main") }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
  ) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .navigationBarsPadding()
          .verticalScroll(rememberScrollState())
          .padding(bottom = 16.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "PULL GITHUB REPOSITORY",
          style = ShellCodeTextStyles.toolBadge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(onClick = onRefresh) {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = "Refresh repositories",
            )
          }
          IconButton(onClick = onDismiss) {
            Icon(
              imageVector = Icons.Outlined.Close,
              contentDescription = stringResource(R.string.cd_close_sheet),
            )
          }
        }
      }
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = manualRepo,
            onValueChange = { manualRepo = it },
            label = { Text("owner/repo") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            modifier = Modifier.weight(1.4f).testTag("manual_repo_input"),
          )
          OutlinedTextField(
            value = manualBranch,
            onValueChange = { manualBranch = it },
            label = { Text("branch") },
            singleLine = true,
            textStyle = ShellCodeTextStyles.codeSnippet,
            modifier = Modifier.weight(0.8f).testTag("manual_branch_input"),
          )
        }
        Button(
          onClick = { onPullRepo(manualRepo.trim(), manualBranch.trim().ifBlank { "main" }) },
          enabled = manualRepo.contains("/"),
          shape = MaterialTheme.shapes.small,
          elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = MaterialTheme.colorScheme.primary,
              contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("manual_pull_repo_button"),
        ) {
          Text("Clone / Pull into Active Workspace")
        }

        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

        if (isLoading) {
          Text(
            text = "Loading GitHub repositories...",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        } else if (repos.isEmpty()) {
          Text(
            text = "No repositories returned yet. Tap refresh or enter owner/repo above.",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        } else {
          repos.forEach { repo ->
            Surface(
              shape = MaterialTheme.shapes.small,
              color = MaterialTheme.colorScheme.surface,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.fillMaxWidth()
                  .testTag("pull_repo_${repo.name}")
                  .clickable { onPullRepo(repo.fullName, repo.defaultBranch) },
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(
                    text = repo.fullName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text =
                      "${repo.defaultBranch} · ${if (repo.isPrivate) "PRIVATE" else "PUBLIC"}",
                    style = ShellCodeTextStyles.codeSnippet,
                    color = ShellTheme.colors.secondaryText,
                  )
                }
                Text(
                  text = "PULL",
                  style = ShellCodeTextStyles.toolBadge,
                  color = MaterialTheme.colorScheme.onSurface,
                )
              }
            }
          }
        }
      }
    }
  }
}
