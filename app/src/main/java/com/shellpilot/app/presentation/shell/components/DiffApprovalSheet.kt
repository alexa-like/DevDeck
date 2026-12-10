package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.agent.HitlDecision
import com.shellpilot.app.domain.agent.VercelToolPlugins
import com.shellpilot.app.domain.diff.UnifiedDiffGenerator
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.DiffLine
import com.shellpilot.app.domain.model.DiffLineType
import com.shellpilot.app.domain.model.ExternalConnectorState
import com.shellpilot.app.ui.syntax.CodeLanguage
import com.shellpilot.app.ui.syntax.SyntaxHighlighter
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val DIFF_PAGE_SIZE = 100
private const val MAX_HIGHLIGHT_LINE_LENGTH = 400

private data class DiffRenderModel(
  val filePath: String,
  val header: String,
  val lines: List<DiffLine>,
  val addedCount: Int,
  val removedCount: Int,
)

private data class PermissionSummary(
  val headline: String,
  val targetDetail: String,
  val metaBadge: String,
)

private fun buildLightweightSummary(toolCall: AgentToolCall): PermissionSummary =
  when (toolCall) {
    is AgentToolCall.WriteFile -> {
      val verb = if (toolCall.originalContent.isEmpty()) "create" else "modify"
      PermissionSummary(
        headline = "Agent wants to $verb 1 file",
        targetDetail = toolCall.summary.ifBlank { toolCall.path },
        metaBadge = "${toolCall.path} · ${toolCall.proposedContent.length} bytes",
      )
    }
    is AgentToolCall.PatchFile -> {
      PermissionSummary(
        headline = "Agent wants to patch 1 file",
        targetDetail = toolCall.summary.ifBlank { toolCall.path },
        metaBadge = "${toolCall.path} · -${toolCall.searchBlock.length}/+${toolCall.replaceBlock.length} chars",
      )
    }
    is AgentToolCall.DeleteFile ->
      PermissionSummary(
        headline = "Agent wants to delete 1 file",
        targetDetail = toolCall.reason.ifBlank { "Remove file from workspace" },
        metaBadge = toolCall.path,
      )
    is AgentToolCall.CreateDir ->
      PermissionSummary(
        headline = "Agent wants to create 1 directory",
        targetDetail = toolCall.reason.ifBlank { "Create subdirectory" },
        metaBadge = toolCall.path,
      )
    is AgentToolCall.RunCommand ->
      PermissionSummary(
        headline = "Agent wants to run command: ${toolCall.toolName}",
        targetDetail = "$ ${toolCall.command}",
        metaBadge = "Target: ${toolCall.sandboxTarget}",
      )
    is AgentToolCall.GitSync -> {
      val count = toolCall.changedFiles.size.coerceAtLeast(1)
      PermissionSummary(
        headline = "Agent wants to ${toolCall.action.name.lowercase()} $count file(s) via Git",
        targetDetail = toolCall.diffSummary.ifBlank { "${toolCall.repoFullName}@${toolCall.branch}" },
        metaBadge = "${toolCall.repoFullName}@${toolCall.branch}",
      )
    }
    else ->
      if (toolCall is AgentToolCall.Extension &&
        toolCall.toolName == VercelToolPlugins.TOOL_VERCEL_DEPLOY_WORKSPACE
      ) {
        val args = runCatching { JSONObject(toolCall.argumentsJson) }.getOrNull()
        val projectName = args?.optString("project_name").orEmpty().ifBlank { "workspace" }
        val targetEnv = args?.optString("target").orEmpty().ifBlank { "preview" }.uppercase()
        PermissionSummary(
          headline = "Confirm deployment to your Vercel account",
          targetDetail = "Deploy project '$projectName' ($targetEnv)",
          metaBadge = "Requires per-deploy confirmation",
        )
      } else {
        PermissionSummary(
          headline = "Agent wants to run ${toolCall.toolName}",
          targetDetail = "Action requires operator review",
          metaBadge = toolCall.toolName,
        )
      }
  }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffApprovalSheet(
  toolCall: AgentToolCall,
  onResolveDecision: (HitlDecision) -> Unit,
  onDismiss: () -> Unit,
  vercelConnectorState: ExternalConnectorState? = null,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var showDetails by remember(toolCall.id) { mutableStateOf(false) }
  var isEditMode by remember(toolCall.id) { mutableStateOf(false) }
  var editedContent by remember(toolCall.id) {
    mutableStateOf((toolCall as? AgentToolCall.WriteFile)?.proposedContent.orEmpty())
  }
  var showRejectFeedback by remember(toolCall.id) { mutableStateOf(false) }
  var rejectFeedback by remember(toolCall.id) { mutableStateOf("") }

  var diffModel by remember(toolCall.id) { mutableStateOf<DiffRenderModel?>(null) }
  var isLoadingDetails by remember(toolCall.id) { mutableStateOf(false) }

  // Lazy loading: only compute diff when the user explicitly clicks "Show Details"
  LaunchedEffect(showDetails, toolCall.id, isEditMode, editedContent) {
    if (!showDetails) return@LaunchedEffect
    isLoadingDetails = true
    val computed =
      withContext(Dispatchers.Default) {
        when (toolCall) {
          is AgentToolCall.WriteFile -> {
            if (isEditMode) {
              val recomputed =
                UnifiedDiffGenerator.computeDiff(
                  oldContent = toolCall.originalContent,
                  newContent = editedContent,
                  filePath = toolCall.path,
                )
              DiffRenderModel(
                filePath = recomputed.filePath,
                header = recomputed.header,
                lines = recomputed.lines,
                addedCount = recomputed.addedCount,
                removedCount = recomputed.removedCount,
              )
            } else if (toolCall.diffPreview.isNotEmpty()) {
              DiffRenderModel(
                filePath = toolCall.path,
                header = "--- a/${toolCall.path}\n+++ b/${toolCall.path}",
                lines = toolCall.diffPreview,
                addedCount = toolCall.diffPreview.count { it.type == DiffLineType.ADDED },
                removedCount = toolCall.diffPreview.count { it.type == DiffLineType.REMOVED },
              )
            } else {
              val diff =
                UnifiedDiffGenerator.computeDiff(
                  oldContent = toolCall.originalContent,
                  newContent = toolCall.proposedContent,
                  filePath = toolCall.path,
                )
              DiffRenderModel(
                filePath = diff.filePath,
                header = diff.header,
                lines = diff.lines,
                addedCount = diff.addedCount,
                removedCount = diff.removedCount,
              )
            }
          }
          is AgentToolCall.DeleteFile -> {
            if (toolCall.diffPreview.isNotEmpty()) {
              val lines = toolCall.diffPreview
              DiffRenderModel(
                filePath = toolCall.path,
                header = "--- a/${toolCall.path}\n+++ /dev/null",
                lines = lines,
                addedCount = lines.count { it.type == DiffLineType.ADDED },
                removedCount = lines.count { it.type == DiffLineType.REMOVED },
              )
            } else {
              val diff =
                UnifiedDiffGenerator.computeDiff(
                  oldContent = toolCall.originalContent,
                  newContent = "",
                  filePath = toolCall.path,
                )
              DiffRenderModel(
                filePath = toolCall.path,
                header = "--- a/${toolCall.path}\n+++ /dev/null",
                lines = diff.lines,
                addedCount = diff.addedCount,
                removedCount = diff.removedCount,
              )
            }
          }
          is AgentToolCall.PatchFile -> {
            val baseOld = toolCall.originalContent.ifEmpty { toolCall.searchBlock }
            val baseNew = toolCall.proposedContent.ifEmpty { toolCall.replaceBlock }
            val diff =
              UnifiedDiffGenerator.computeDiff(
                oldContent = baseOld,
                newContent = baseNew,
                filePath = toolCall.path,
              )
            DiffRenderModel(
              filePath = diff.filePath,
              header = diff.header,
              lines = diff.lines,
              addedCount = diff.addedCount,
              removedCount = diff.removedCount,
            )
          }
          else -> null
        }
      }
    diffModel = computed
    isLoadingDetails = false
  }

  val summary = remember(toolCall) { buildLightweightSummary(toolCall) }
  val isVercelDeploy =
    toolCall is AgentToolCall.Extension &&
      toolCall.toolName == VercelToolPlugins.TOOL_VERCEL_DEPLOY_WORKSPACE
  val vercelArgs =
    remember(toolCall.id, toolCall.schemaPayloadJson) {
      if (toolCall is AgentToolCall.Extension &&
        toolCall.toolName == VercelToolPlugins.TOOL_VERCEL_DEPLOY_WORKSPACE
      ) {
        runCatching { JSONObject(toolCall.argumentsJson) }.getOrNull()
      } else {
        null
      }
    }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    tonalElevation = 0.dp,
    dragHandle = null,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = Icons.Outlined.Shield,
            contentDescription = null,
            tint =
              if (toolCall.requiresHitlApproval) ShellTheme.colors.dangerAccent
              else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = "CHANGE PERMISSION · ${toolCall.toolName}",
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text =
                if (diffModel != null) {
                  "Risk: ${toolCall.riskLevel.name} · +${diffModel!!.addedCount} / -${diffModel!!.removedCount}"
                } else {
                  "Risk: ${toolCall.riskLevel.name}"
                },
              style = MaterialTheme.typography.labelSmall,
              color =
                if (toolCall.requiresHitlApproval) ShellTheme.colors.dangerAccent
                else ShellTheme.colors.secondaryText,
            )
          }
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
        modifier =
          Modifier.fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Lightweight default summary card (no code blocks or diffs rendered here)
        Surface(
          shape = MaterialTheme.shapes.small,
          color = ShellTheme.colors.surfaceSubtle,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          tonalElevation = 0.dp,
          shadowElevation = 0.dp,
          modifier = Modifier.fillMaxWidth().testTag("hitl_summary_card"),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text(
              text = summary.headline,
              style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = summary.targetDetail,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = summary.metaBadge,
              style = ShellCodeTextStyles.toolBadge,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        if (isVercelDeploy) {
          val deployProject = vercelArgs?.optString("project_name").orEmpty().ifBlank { "workspace" }
          val deployTarget = vercelArgs?.optString("target").orEmpty().ifBlank { "preview" }.uppercase()
          val deployRoot = vercelArgs?.optString("root_dir").orEmpty().ifBlank { "." }
          val deployFramework = vercelArgs?.optString("framework").orEmpty().trim()
          val accountLabel = vercelConnectorState?.connectedHandle ?: "Not verified yet"
          val teamId = vercelConnectorState?.selectedTeamId
          val scopeLabel =
            if (teamId.isNullOrBlank()) {
              stringResource(R.string.vercel_scope_personal)
            } else {
              "Team @${vercelConnectorState.selectedTeamSlug ?: teamId}"
            }
          Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.fillMaxWidth().testTag("vercel_deploy_confirmation_card"),
          ) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Text(
                text = stringResource(R.string.vercel_deploy_confirm_title),
                style = ShellCodeTextStyles.toolBadge,
                color = ShellTheme.colors.dangerAccent,
              )
              Text(
                text = "Account: $accountLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "Scope: $scopeLabel",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
              Text(
                text = "Project: $deployProject · Environment: $deployTarget",
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text =
                  if (deployFramework.isNotEmpty()) "Root: $deployRoot · Framework: $deployFramework"
                  else "Root: $deployRoot",
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }
        }

        // "Show Details" toggle button
        OutlinedButton(
          onClick = { showDetails = !showDetails },
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, ShellTheme.colors.border),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("hitl_show_details_toggle"),
        ) {
          Icon(
            imageVector =
              if (showDetails) Icons.Outlined.KeyboardArrowUp
              else Icons.Outlined.KeyboardArrowDown,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text =
              if (showDetails) stringResource(R.string.action_hide_details)
              else stringResource(R.string.action_show_details),
            style = MaterialTheme.typography.labelLarge,
          )
        }

        // Expanded code details (only composed and computed when showDetails == true)
        AnimatedVisibility(visible = showDetails) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Surface(
              shape = MaterialTheme.shapes.extraSmall,
              color = ShellTheme.colors.surfaceSubtle,
              border = BorderStroke(1.dp, ShellTheme.colors.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = toolCall.schemaPayloadJson,
                style = ShellCodeTextStyles.codeSnippet,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(12.dp),
              )
            }

            if (toolCall is AgentToolCall.WriteFile &&
              toolCall.approvalStatus == ApprovalStatus.PENDING_APPROVAL
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
              ) {
                OutlinedButton(
                  onClick = { isEditMode = !isEditMode },
                  shape = MaterialTheme.shapes.extraSmall,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  modifier = Modifier.heightIn(min = 48.dp).testTag("hitl_edit_toggle_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                  )
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(
                    text =
                      if (isEditMode) "Preview Diff"
                      else stringResource(R.string.action_edit_apply),
                    style = MaterialTheme.typography.labelSmall,
                  )
                }
              }

              if (isEditMode) {
                OutlinedTextField(
                  value = editedContent,
                  onValueChange = { editedContent = it },
                  label = { Text("Edit content before applying (${toolCall.path})") },
                  minLines = 6,
                  maxLines = 12,
                  textStyle = ShellCodeTextStyles.codeSnippet,
                  colors =
                    OutlinedTextFieldDefaults.colors(
                      focusedBorderColor = MaterialTheme.colorScheme.onSurface,
                      unfocusedBorderColor = ShellTheme.colors.border,
                      focusedContainerColor = ShellTheme.colors.surfaceSubtle,
                      unfocusedContainerColor = ShellTheme.colors.surfaceSubtle,
                    ),
                  modifier = Modifier.fillMaxWidth().testTag("hitl_edit_content_input"),
                )
              }
            }

            if (isLoadingDetails) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                  text = "Loading code changes...",
                  style = MaterialTheme.typography.bodySmall,
                  color = ShellTheme.colors.secondaryText,
                )
              }
            } else {
              val loadedDiff = diffModel
              if (loadedDiff != null) {
                UnifiedDiffBlock(
                  filePath = loadedDiff.filePath,
                  header = loadedDiff.header,
                  lines = loadedDiff.lines,
                )
              } else if (toolCall is AgentToolCall.CreateDir) {
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  color = ShellTheme.colors.surfaceSubtle,
                  tonalElevation = 0.dp,
                  shadowElevation = 0.dp,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text(
                    text = "+ mkdir ${toolCall.path}\n${toolCall.reason}",
                    style = ShellCodeTextStyles.codeSnippet,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                  )
                }
              } else if (toolCall is AgentToolCall.RunCommand) {
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  color = ShellTheme.colors.surfaceSubtle,
                  tonalElevation = 0.dp,
                  shadowElevation = 0.dp,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                  ) {
                    Text(
                      text = "SANDBOX EXEC TARGET: ${toolCall.sandboxTarget}",
                      style = ShellCodeTextStyles.toolBadge,
                      color = ShellTheme.colors.secondaryText,
                    )
                    Text(
                      text = "$ ${toolCall.command}",
                      style = ShellCodeTextStyles.terminalLine,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }
              } else if (toolCall is AgentToolCall.GitSync) {
                Surface(
                  shape = MaterialTheme.shapes.extraSmall,
                  border = BorderStroke(1.dp, ShellTheme.colors.border),
                  color = ShellTheme.colors.surfaceSubtle,
                  tonalElevation = 0.dp,
                  shadowElevation = 0.dp,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = "GIT SYNC · ${toolCall.action.name} · ${toolCall.repoFullName}@${toolCall.branch}",
                      style = ShellCodeTextStyles.toolBadge,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (toolCall.commitMessage.isNotBlank()) {
                      Text(
                        text = "Commit: ${toolCall.commitMessage}",
                        style = ShellCodeTextStyles.codeSnippet,
                        color = ShellTheme.colors.secondaryText,
                      )
                    }
                    if (toolCall.diffSummary.isNotBlank()) {
                      Text(
                        text = toolCall.diffSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                    if (toolCall.changedFiles.isNotEmpty()) {
                      Text(
                        text = toolCall.changedFiles.joinToString("\n") { "M $it" },
                        style = ShellCodeTextStyles.codeSnippet,
                        color = ShellTheme.colors.diffAddedText,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      if (toolCall.requiresHitlApproval &&
        toolCall.approvalStatus == ApprovalStatus.PENDING_APPROVAL
      ) {
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            TextButton(
              onClick = { showRejectFeedback = !showRejectFeedback },
              modifier = Modifier.testTag("hitl_toggle_feedback_button"),
            ) {
              Text(
                text =
                  if (showRejectFeedback) "Hide decline note"
                  else "Add decline note (optional)",
                style = MaterialTheme.typography.labelSmall,
                color = ShellTheme.colors.secondaryText,
              )
            }
          }

          if (showRejectFeedback) {
            OutlinedTextField(
              value = rejectFeedback,
              onValueChange = { rejectFeedback = it },
              label = { Text("Feedback for agent if declined (optional)") },
              placeholder = { Text("e.g. Throw custom AuthError instead") },
              singleLine = true,
              textStyle = MaterialTheme.typography.bodySmall,
              colors =
                OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = ShellTheme.colors.dangerAccent,
                  unfocusedBorderColor = ShellTheme.colors.border,
                ),
              modifier = Modifier.fillMaxWidth().testTag("hitl_reject_feedback_input"),
            )
          }

          // Primary row: Decline / Accept
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedButton(
              onClick = { onResolveDecision(HitlDecision.Reject(rejectFeedback.trim())) },
              shape = MaterialTheme.shapes.small,
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
              colors =
                ButtonDefaults.outlinedButtonColors(
                  contentColor = ShellTheme.colors.dangerAccent,
                ),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("hitl_reject_button"),
            ) {
              Text(text = stringResource(R.string.action_decline))
            }

            Button(
              onClick = {
                if (isEditMode && toolCall is AgentToolCall.WriteFile) {
                  onResolveDecision(HitlDecision.EditAndApprove(editedContent))
                } else {
                  onResolveDecision(HitlDecision.Approve)
                }
              },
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
                  .testTag(if (isEditMode) "hitl_apply_edit_button" else "hitl_approve_button"),
            ) {
              Text(
                text =
                  when {
                    isEditMode -> stringResource(R.string.action_apply_edited)
                    isVercelDeploy -> stringResource(R.string.vercel_deploy_action_approve)
                    else -> stringResource(R.string.action_accept)
                  },
              )
            }
          }

          if (!isVercelDeploy) {
            // Secondary row: Auto-allow this session / Always allow
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedButton(
                onClick = { onResolveDecision(HitlDecision.AutoAllowSession) },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("hitl_auto_allow_session_button"),
              ) {
                Text(
                  text = stringResource(R.string.action_auto_allow_session),
                  style = MaterialTheme.typography.labelMedium,
                  textAlign = TextAlign.Center,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }

              OutlinedButton(
                onClick = { onResolveDecision(HitlDecision.AlwaysAllow) },
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                modifier =
                  Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("hitl_always_allow_button"),
              ) {
                Text(
                  text = stringResource(R.string.action_always_allow),
                  style = MaterialTheme.typography.labelMedium,
                  textAlign = TextAlign.Center,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun UnifiedDiffBlock(
  filePath: String,
  header: String,
  lines: List<DiffLine>,
) {
  val language = remember(filePath) { CodeLanguage.fromPath(filePath) }
  val isDark = ShellTheme.isDark
  val horizontalScrollState = rememberScrollState()

  var currentPage by remember(filePath, lines) { mutableIntStateOf(0) }
  val totalPages = ((lines.size - 1).coerceAtLeast(0) / DIFF_PAGE_SIZE) + 1
  val safePage = currentPage.coerceIn(0, totalPages - 1)
  val pageStart = safePage * DIFF_PAGE_SIZE
  val pageEnd = minOf(lines.size, pageStart + DIFF_PAGE_SIZE)
  val pagedLines =
    remember(lines, safePage) {
      if (lines.isEmpty()) emptyList() else lines.subList(pageStart, pageEnd)
    }

  Surface(
    shape = MaterialTheme.shapes.extraSmall,
    border = BorderStroke(1.dp, ShellTheme.colors.border),
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("unified_diff_viewer"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Text(
        text = header,
        style = ShellCodeTextStyles.codeSnippet,
        color = ShellTheme.colors.secondaryText,
        modifier =
          Modifier.fillMaxWidth()
            .background(ShellTheme.colors.surfaceSubtle)
            .padding(horizontal = 10.dp, vertical = 8.dp),
      )

      if (lines.size > DIFF_PAGE_SIZE) {
        HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .background(ShellTheme.colors.surfaceSubtle)
              .padding(horizontal = 10.dp, vertical = 4.dp)
              .testTag("diff_pagination_bar"),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Lines ${pageStart + 1}–$pageEnd of ${lines.size}",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.secondaryText,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
              onClick = { currentPage = (safePage - 1).coerceAtLeast(0) },
              enabled = safePage > 0,
              shape = MaterialTheme.shapes.extraSmall,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
              modifier = Modifier.heightIn(min = 36.dp).testTag("diff_prev_page_button"),
            ) {
              Text("Prev", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
              onClick = { currentPage = (safePage + 1).coerceAtMost(totalPages - 1) },
              enabled = safePage < totalPages - 1,
              shape = MaterialTheme.shapes.extraSmall,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
              modifier = Modifier.heightIn(min = 36.dp).testTag("diff_next_page_button"),
            ) {
              Text("Next", style = MaterialTheme.typography.labelSmall)
            }
          }
        }
      }

      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)

      if (pagedLines.isEmpty()) {
        Box(
          modifier = Modifier.fillMaxWidth().padding(14.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "No line diff available.",
            style = MaterialTheme.typography.bodySmall,
            color = ShellTheme.colors.secondaryText,
          )
        }
      } else {
        // Bounded LazyColumn virtualizes diff lines safely inside the scrollable bottom sheet
        LazyColumn(
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 80.dp, max = 300.dp)
              .testTag("unified_diff_list"),
        ) {
          itemsIndexed(
            items = pagedLines,
            key = { index, diff -> "${pageStart + index}_${diff.lineNumber}_${diff.type.name}" },
            contentType = { _, diff -> diff.type.name },
          ) { _, diff ->
            val bgColor =
              when (diff.type) {
                DiffLineType.ADDED -> ShellTheme.colors.diffAddedBg
                DiffLineType.REMOVED -> ShellTheme.colors.diffRemovedBg
                DiffLineType.CONTEXT -> Color.Transparent
              }
            val gutterColor =
              when (diff.type) {
                DiffLineType.ADDED -> ShellTheme.colors.diffAddedText
                DiffLineType.REMOVED -> ShellTheme.colors.diffRemovedText
                DiffLineType.CONTEXT -> ShellTheme.colors.secondaryText
              }
            val prefix =
              when (diff.type) {
                DiffLineType.ADDED -> "+"
                DiffLineType.REMOVED -> "-"
                DiffLineType.CONTEXT -> " "
              }
            val highlightedContent =
              remember(diff.content, language, isDark) {
                if (diff.content.length <= MAX_HIGHLIGHT_LINE_LENGTH) {
                  SyntaxHighlighter.highlight(diff.content, language, isDark)
                } else {
                  AnnotatedString(diff.content.take(MAX_HIGHLIGHT_LINE_LENGTH) + " …")
                }
              }

            Row(
              modifier =
                Modifier.fillMaxWidth()
                  .background(bgColor)
                  .horizontalScroll(horizontalScrollState)
                  .padding(horizontal = 10.dp, vertical = 3.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = diff.lineNumber.padStart(3, ' '),
                style = ShellCodeTextStyles.codeSnippet,
                color = ShellTheme.colors.secondaryText,
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = prefix,
                style = ShellCodeTextStyles.codeSnippet,
                color = gutterColor,
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = highlightedContent,
                style = ShellCodeTextStyles.codeSnippet,
              )
            }
          }
        }
      }
    }
  }
}
