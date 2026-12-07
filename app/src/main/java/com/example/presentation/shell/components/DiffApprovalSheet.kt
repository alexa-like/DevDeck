package com.example.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.agent.HitlDecision
import com.example.domain.diff.UnifiedDiffGenerator
import com.example.domain.model.AgentToolCall
import com.example.domain.model.ApprovalStatus
import com.example.domain.model.DiffLine
import com.example.domain.model.DiffLineType
import com.example.ui.syntax.CodeLanguage
import com.example.ui.syntax.SyntaxHighlighter
import com.example.ui.theme.ShellCodeTextStyles
import com.example.ui.theme.ShellTheme

private data class DiffRenderModel(
  val filePath: String,
  val header: String,
  val lines: List<DiffLine>,
  val addedCount: Int,
  val removedCount: Int,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffApprovalSheet(
  toolCall: AgentToolCall,
  onResolveDecision: (HitlDecision) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var isEditMode by remember(toolCall.id) { mutableStateOf(false) }
  var editedContent by remember(toolCall.id) {
    mutableStateOf((toolCall as? AgentToolCall.WriteFile)?.proposedContent.orEmpty())
  }
  var showRejectFeedback by remember(toolCall.id) { mutableStateOf(false) }
  var rejectFeedback by remember(toolCall.id) { mutableStateOf("") }

  val diffModel =
    remember(toolCall, isEditMode, editedContent) {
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
            val computed =
              UnifiedDiffGenerator.computeDiff(
                oldContent = toolCall.originalContent,
                newContent = toolCall.proposedContent,
                filePath = toolCall.path,
              )
            DiffRenderModel(
              filePath = computed.filePath,
              header = computed.header,
              lines = computed.lines,
              addedCount = computed.addedCount,
              removedCount = computed.removedCount,
            )
          }
        }
        is AgentToolCall.DeleteFile -> {
          val lines = toolCall.diffPreview
          DiffRenderModel(
            filePath = toolCall.path,
            header = "--- a/${toolCall.path}\n+++ /dev/null",
            lines = lines,
            addedCount = lines.count { it.type == DiffLineType.ADDED },
            removedCount = lines.count { it.type == DiffLineType.REMOVED },
          )
        }
        else -> null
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
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "TOOL SCHEMA · ${toolCall.toolName}",
            style = ShellCodeTextStyles.toolBadge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (diffModel != null) {
                "Risk: ${toolCall.riskLevel.name} · +${diffModel.addedCount} / -${diffModel.removedCount}"
              } else {
                "Risk: ${toolCall.riskLevel.name}"
              },
            style = MaterialTheme.typography.labelSmall,
            color =
              if (toolCall.requiresHitlApproval) ShellTheme.colors.dangerAccent
              else ShellTheme.colors.secondaryText,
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

        if (toolCall is AgentToolCall.WriteFile) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = toolCall.summary,
              style = MaterialTheme.typography.bodySmall,
              color = ShellTheme.colors.secondaryText,
              modifier = Modifier.weight(1f),
            )
            if (toolCall.approvalStatus == ApprovalStatus.PENDING_APPROVAL) {
              Spacer(modifier = Modifier.width(8.dp))
              OutlinedButton(
                onClick = { isEditMode = !isEditMode },
                shape = MaterialTheme.shapes.extraSmall,
                border = BorderStroke(1.dp, ShellTheme.colors.border),
                modifier = Modifier.testTag("hitl_edit_toggle_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Edit,
                  contentDescription = null,
                  modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = if (isEditMode) "Preview Diff" else stringResource(R.string.action_edit_apply),
                  style = MaterialTheme.typography.labelSmall,
                )
              }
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

        if (diffModel != null) {
          UnifiedDiffBlock(
            filePath = diffModel.filePath,
            header = diffModel.header,
            lines = diffModel.lines,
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

        if (toolCall.requiresHitlApproval &&
          toolCall.approvalStatus == ApprovalStatus.PENDING_APPROVAL
        ) {
          if (showRejectFeedback) {
            OutlinedTextField(
              value = rejectFeedback,
              onValueChange = { rejectFeedback = it },
              label = { Text("Rejection feedback for agent (optional)") },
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

          Spacer(modifier = Modifier.height(4.dp))
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedButton(
              onClick = {
                if (!showRejectFeedback) {
                  showRejectFeedback = true
                } else {
                  onResolveDecision(HitlDecision.Reject(rejectFeedback.trim()))
                }
              },
              shape = MaterialTheme.shapes.small,
              border = BorderStroke(1.dp, ShellTheme.colors.dangerAccent),
              colors =
                ButtonDefaults.outlinedButtonColors(
                  contentColor = ShellTheme.colors.dangerAccent
                ),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("hitl_reject_button"),
            ) {
              Text(
                text =
                  if (showRejectFeedback) "Confirm Reject"
                  else stringResource(R.string.action_reject),
              )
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
                  if (isEditMode) stringResource(R.string.action_apply_edited)
                  else stringResource(R.string.action_approve),
              )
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
      HorizontalDivider(thickness = 1.dp, color = ShellTheme.colors.border)
      Column(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        lines.forEach { diff ->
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
              SyntaxHighlighter.highlight(diff.content, language, isDark)
            }

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .background(bgColor)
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
