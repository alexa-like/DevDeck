package com.shellpilot.app.presentation.shell.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.AgentMessage
import com.shellpilot.app.domain.model.AgentToolCall
import com.shellpilot.app.domain.model.ApprovalStatus
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.ExecutionPlan
import com.shellpilot.app.domain.model.ExecutionPlanStepStatus
import com.shellpilot.app.domain.model.LivePreviewState
import com.shellpilot.app.domain.model.LivePreviewStatus
import com.shellpilot.app.ui.syntax.CodeLanguage
import com.shellpilot.app.ui.syntax.SyntaxHighlighter
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale
import kotlin.math.sin
import kotlinx.coroutines.delay

@Composable
internal fun LivePreviewChatCard(
  previewState: LivePreviewState,
  theme: AppThemeSpec,
  onOpenPreview: () -> Unit,
  onResumePreview: () -> Unit,
  onStopPreview: () -> Unit,
) {
  val isRunning = previewState.status == LivePreviewStatus.RUNNING
  val isPaused = previewState.status == LivePreviewStatus.PAUSED_IDLE
  val isError = previewState.status == LivePreviewStatus.ERROR
  val statusDotColor =
    when {
      isRunning -> Color(0xFF3FB950)
      isError -> theme.danger
      isPaused -> theme.unsaved
      else -> theme.accent
    }
  val targetName =
    previewState.detectedSpec?.frameworkSummary
      ?: previewState.detectedSpec?.runtimeKind?.badgeLabel
      ?: "Live App"
  val urlOrPortText =
    when {
      previewState.fullPreviewUrl.isNotBlank() -> previewState.fullPreviewUrl
      previewState.port > 0 -> "http://127.0.0.1:${previewState.port}"
      isPaused -> "Paused · tap Resume"
      isError -> previewState.lastError ?: "Preview error"
      else -> previewState.statusDetail.ifBlank { "Starting preview server..." }
    }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = theme.surfaceSolid.copy(alpha = 0.92f),
    border = BorderStroke(1.dp, if (isError) theme.danger else theme.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = Modifier.fillMaxWidth().testTag("chat_live_preview_card"),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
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
          Box(
            modifier =
              Modifier.size(8.dp)
                .clip(CircleShape)
                .background(statusDotColor)
                .testTag("preview_status_dot"),
          )
          Text(
            text = targetName,
            style = MaterialTheme.typography.titleSmall,
            color = theme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Text(
          text =
            when (previewState.status) {
              LivePreviewStatus.RUNNING -> "Running"
              LivePreviewStatus.PAUSED_IDLE -> "Paused"
              LivePreviewStatus.ERROR -> "Error"
              LivePreviewStatus.STARTING -> "Starting"
              LivePreviewStatus.INSTALLING -> "Installing"
              LivePreviewStatus.DETECTING -> "Detecting"
              LivePreviewStatus.IDLE -> "Idle"
            },
          style = ShellCodeTextStyles.toolBadge,
          color = statusDotColor,
        )
      }

      Text(
        text = urlOrPortText,
        style = ShellCodeTextStyles.codeSnippet,
        color = if (isError) theme.danger else theme.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = {
            if (isPaused) onResumePreview()
            onOpenPreview()
          },
          shape = RoundedCornerShape(10.dp),
          colors =
            ButtonDefaults.buttonColors(
              containerColor = theme.accent,
              contentColor = theme.canvas,
            ),
          modifier =
            Modifier.weight(1f)
              .heightIn(min = 40.dp)
              .testTag("open_live_preview_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = if (isPaused) "Resume & Open in Browser" else "Open in Browser",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
          )
        }

        if (isRunning ||
          previewState.status == LivePreviewStatus.STARTING ||
          previewState.status == LivePreviewStatus.INSTALLING
        ) {
          OutlinedButton(
            onClick = onStopPreview,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.heightIn(min = 40.dp).testTag("stop_live_preview_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Stop,
              contentDescription = stringResource(R.string.action_stop_preview),
              modifier = Modifier.size(15.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
internal fun ChatTimestampDivider(
  label: String,
  theme: AppThemeSpec,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("chat_timestamp_divider"),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    WavyRule(color = theme.border, modifier = Modifier.weight(1f))
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = theme.textMuted,
      maxLines = 1,
    )
    WavyRule(color = theme.border, modifier = Modifier.weight(1f))
  }
}

@Composable
private fun WavyRule(
  color: Color,
  modifier: Modifier = Modifier,
) {
  Box(
    modifier =
      modifier.height(8.dp).drawWithCache {
        val path = Path()
        val midY = size.height / 2f
        val amplitude = 2f
        val wavelength = 16f
        var x = 0f
        path.moveTo(0f, midY)
        while (x <= size.width) {
          val y = midY + sin((x / wavelength) * 2f * Math.PI.toFloat()) * amplitude
          path.lineTo(x, y)
          x += 4f
        }
        val strokeColor = color.copy(alpha = 0.85f)
        val strokeStyle = Stroke(width = 1.1f, cap = StrokeCap.Round)
        onDrawBehind {
          drawPath(
            path = path,
            color = strokeColor,
            style = strokeStyle,
          )
        }
      },
  )
}

internal fun launchExternalBrowser(
  context: Context,
  url: String,
): Boolean =
  runCatching {
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    context.startActivity(intent)
    true
  }.getOrDefault(false)

private fun isHttpSourceUrl(url: String): Boolean {
  val uri = Uri.parse(url)
  return (uri.scheme.equals("https", ignoreCase = true) ||
    uri.scheme.equals("http", ignoreCase = true)) &&
    !uri.host.isNullOrBlank()
}

private sealed interface MessageSegment {
  data class Text(val content: String) : MessageSegment
  data class CodeBlock(val language: String, val code: String) : MessageSegment
}

private val CODE_FENCE_REGEX = Regex("```([a-zA-Z0-9_-]*)[\\r\\n]([\\s\\S]*?)(?:```|\$)")

private fun parseMessageSegments(rawText: String): List<MessageSegment> {
  val segments = mutableListOf<MessageSegment>()
  var lastIndex = 0

  for (match in CODE_FENCE_REGEX.findAll(rawText)) {
    val start = match.range.first
    if (start > lastIndex) {
      val textBefore = rawText.substring(lastIndex, start)
      if (textBefore.isNotBlank()) {
        segments.add(MessageSegment.Text(textBefore))
      }
    }
    val lang = match.groupValues.getOrNull(1)?.trim().orEmpty()
    val code = match.groupValues.getOrNull(2)?.trimEnd('\r', '\n').orEmpty()
    segments.add(MessageSegment.CodeBlock(lang, code))
    lastIndex = match.range.last + 1
  }

  if (lastIndex < rawText.length) {
    val remaining = rawText.substring(lastIndex)
    if (remaining.isNotBlank()) {
      segments.add(MessageSegment.Text(remaining))
    }
  }

  return if (segments.isEmpty()) listOf(MessageSegment.Text(rawText)) else segments
}

@Composable
private fun CodeBlockCard(
  language: String,
  code: String,
  theme: AppThemeSpec,
  isStreaming: Boolean = false,
  modifier: Modifier = Modifier,
) {
  val clipboardManager = LocalClipboardManager.current
  var isCopied by remember { mutableStateOf(false) }
  val lineCount = remember(code) { code.lines().size }
  var isExpanded by remember(code) { mutableStateOf(lineCount <= 10) }
  val isDark = theme.mode == "dark"

  val codeLang = remember(language) {
    when (language.lowercase()) {
      "kt", "kotlin" -> CodeLanguage.KOTLIN
      "py", "python" -> CodeLanguage.PYTHON
      "ts", "tsx", "js", "jsx", "typescript", "javascript" -> CodeLanguage.TYPESCRIPT
      "rs", "rust" -> CodeLanguage.RUST
      "json" -> CodeLanguage.JSON
      "sh", "bash", "shell", "zsh" -> CodeLanguage.BASH
      else -> CodeLanguage.PLAIN
    }
  }

  val highlighted = remember(code, codeLang, isDark, theme, isStreaming, isExpanded) {
    if (isStreaming || !isExpanded) {
      AnnotatedString(code)
    } else {
      SyntaxHighlighter.highlight(
        code = code,
        language = codeLang,
        isDarkTheme = isDark,
        syntaxColors = theme.syntax,
        textPrimary = theme.textPrimary,
        textMuted = theme.textMuted,
      )
    }
  }

  Surface(
    shape = RoundedCornerShape(10.dp),
    color = theme.surfaceSolid.copy(alpha = 0.88f),
    border = BorderStroke(1.dp, theme.border),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .background(ShellTheme.colors.surfaceSubtle)
            .clickable { isExpanded = !isExpanded }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = if (language.isNotBlank()) language.uppercase() else "CODE",
            style = ShellCodeTextStyles.toolBadge,
            color = theme.textSecondary,
          )
          Text(
            text = if (isExpanded) "$lineCount lines" else "$lineCount lines · Tap to expand",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
              Modifier.clickable {
                clipboardManager.setText(AnnotatedString(code))
                isCopied = true
              }.padding(4.dp),
          ) {
            Icon(
              imageVector = if (isCopied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
              contentDescription = "Copy code",
              tint = if (isCopied) theme.accent else theme.textSecondary,
              modifier = Modifier.size(14.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = if (isCopied) "Copied" else "Copy",
              style = MaterialTheme.typography.labelSmall,
              color = if (isCopied) theme.accent else theme.textSecondary,
            )
          }
          Icon(
            imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = if (isExpanded) "Collapse code" else "Expand code",
            tint = theme.textMuted,
            modifier = Modifier.size(16.dp),
          )
        }
      }
      AnimatedVisibility(visible = isExpanded) {
        Column {
          HorizontalDivider(thickness = 1.dp, color = theme.border)
          Box(
            modifier =
              Modifier.fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
          ) {
            Text(
              text = highlighted,
              style = ShellCodeTextStyles.codeSnippet,
            )
          }
        }
      }
    }
  }
}

@Composable
internal fun AgentMessageBlock(
  message: AgentMessage,
  theme: AppThemeSpec,
  loopState: AgentLoopState,
  connectors: List<ConnectorItem> = emptyList(),
  onInspectToolCall: (AgentToolCall) -> Unit,
  onRegenerateReply: () -> Unit,
  onSubmitConnectorApproval: (String, String, ConnectorApprovalScope) -> Unit = { _, _, _ -> },
  onQuickSetupInstallConnector: (String) -> Unit = {},
  onQuickSetupSaveConnectorEnv: (String, Map<String, String>) -> Unit = { _, _ -> },
  onOpenConnectorsSettings: () -> Unit = {},
) {
  val clipboardManager = LocalClipboardManager.current
  val context = LocalContext.current
  var copiedRecently by remember(message.id) { mutableStateOf(false) }

  if (!message.isAgent) {
    Box(
      modifier = Modifier.fillMaxWidth().testTag("user_message_${message.id}"),
      contentAlignment = Alignment.CenterEnd,
    ) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = theme.surface,
        border = BorderStroke(1.dp, theme.border),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.widthIn(max = 310.dp),
      ) {
        Text(
          text = message.body,
          style = MaterialTheme.typography.bodyMedium,
          color = theme.textPrimary,
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
      }
    }
    return
  }

  var thinkingExpanded by remember(message.id) { mutableStateOf(false) }
  val isStreaming = message.timestamp == "STREAMING"
  val isErrorMsg = message.timestamp == "ERR" || message.id.startsWith("err")

  Column(
    modifier = Modifier.fillMaxWidth().testTag("assistant_message_${message.id}"),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (!message.reasoning.isNullOrBlank()) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(theme.surface.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Row(
          modifier =
            Modifier.fillMaxWidth()
              .clickable { thinkingExpanded = !thinkingExpanded }
              .testTag("thinking_disclosure_${message.id}"),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(
            text = "Thinking process",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = theme.textSecondary,
          )
          if (!thinkingExpanded) {
            Text(
              text = message.reasoning.replace('\n', ' ').trim(),
              style = MaterialTheme.typography.bodySmall,
              color = theme.textMuted,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
          } else {
            Spacer(modifier = Modifier.weight(1f))
          }
          Icon(
            imageVector =
              if (thinkingExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
            contentDescription = null,
            tint = theme.textMuted,
            modifier = Modifier.size(16.dp),
          )
        }
        if (thinkingExpanded) {
          Text(
            text = message.reasoning,
            style = MaterialTheme.typography.bodySmall,
            color = theme.textSecondary,
            modifier = Modifier.testTag("thinking_content_${message.id}"),
          )
        }
      }
    }

    val isToolStatusOnly =
      message.toolCalls.isNotEmpty() &&
        message.timestamp in setOf("TOOL", "HITL", "AUTO", "PLAN", "CONNECTOR_CONSENT")
    if (message.body.isNotBlank() && !isToolStatusOnly) {
      val segments = remember(message.body) { parseMessageSegments(message.body) }
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        segments.forEach { segment ->
          when (segment) {
            is MessageSegment.Text -> {
              Text(
                text = segment.content,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isErrorMsg) theme.danger else theme.textPrimary,
              )
            }
            is MessageSegment.CodeBlock -> {
              CodeBlockCard(
                language = segment.language,
                code = segment.code,
                theme = theme,
                isStreaming = isStreaming,
              )
            }
          }
        }
      }
    }

    if (message.webSources.isNotEmpty()) {
      Row(
        modifier =
          Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("web_sources_${message.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Text(
          text = "Sources",
          style = MaterialTheme.typography.labelSmall,
          color = theme.textMuted,
        )
        message.webSources.take(5).forEachIndexed { index, source ->
          if (isHttpSourceUrl(source.url)) {
            Surface(
              onClick = { launchExternalBrowser(context, source.url) },
              shape = RoundedCornerShape(12.dp),
              color = theme.surface,
              border = BorderStroke(1.dp, theme.border),
              tonalElevation = 0.dp,
              shadowElevation = 0.dp,
              modifier =
                Modifier.widthIn(max = 190.dp)
                  .testTag("web_source_pill_${message.id}_$index"),
            ) {
              Text(
                text = "${index + 1} · ${source.title.ifBlank { source.url }.take(72)}",
                style = MaterialTheme.typography.labelSmall,
                color = theme.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
              )
            }
          }
        }
      }
    }

    if (message.timestamp == "PARTIAL" || message.timestamp == "PARTIAL_TOOL") {
      Text(
        text =
          if (message.timestamp == "PARTIAL_TOOL") {
            "Tool request stopped before completion; no action was executed."
          } else {
            "Connection interrupted; partial response retained."
          },
        style = MaterialTheme.typography.labelSmall,
        color = theme.textMuted,
        modifier = Modifier.testTag("partial_stream_status_${message.id}"),
      )
    }

    message.executionPlan?.let { plan ->
      ExecutionPlanProgress(
        plan = plan,
        messageId = message.id,
        theme = theme,
        loopState = loopState,
      )
    }

    if (isStreaming) {
      Text(
        text = "Working...",
        style = MaterialTheme.typography.labelSmall,
        color = theme.accent,
        modifier = Modifier.testTag("streaming_status_label"),
      )
    }

    if (message.toolCalls.isNotEmpty()) {
      val resultByCallId = remember(message.toolResults) { message.toolResults.associateBy { it.toolCallId } }
      val executingTool = loopState as? AgentLoopState.ExecutingTool
      Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.testTag("tool_progress_stream_${message.id}"),
      ) {
        message.toolCalls.forEach { call ->
          val result = resultByCallId[call.id]
          val isActive =
            result == null &&
              executingTool != null &&
              executingTool.toolName == call.toolName &&
              executingTool.target == call.schemaPayloadJson
          val isPending =
            call.requiresHitlApproval &&
              call.approvalStatus == ApprovalStatus.PENDING_APPROVAL &&
              (call !is AgentToolCall.Extension || call.connectorId == null)
          ToolProgressRow(
            label = progressLabel(call),
            status =
              when {
                result?.success == true -> ProgressStatus.SUCCESS
                result != null -> ProgressStatus.FAILURE
                call.requiresHitlApproval && call.approvalStatus == ApprovalStatus.PENDING_APPROVAL ->
                  ProgressStatus.WAITING
                call.approvalStatus == ApprovalStatus.REJECTED -> ProgressStatus.FAILURE
                isActive -> ProgressStatus.RUNNING
                else -> ProgressStatus.WAITING
              },
            durationMs = result?.durationMs,
            runningStartedAtMs = executingTool?.takeIf { isActive }?.startedAtMs,
            theme = theme,
            onClick = if (isPending) ({ onInspectToolCall(call) }) else null,
            testTag = "tool_progress_call_${call.id}",
          )
        }
        message.toolResults
          .filterNot { result -> message.toolCalls.any { it.id == result.toolCallId } }
          .forEach { result ->
            ToolProgressRow(
              label = "${result.toolName}: ${result.summary}",
              status = if (result.success) ProgressStatus.SUCCESS else ProgressStatus.FAILURE,
              durationMs = result.durationMs,
              theme = theme,
              testTag = "tool_progress_result_${result.toolCallId}",
            )
          }
      }
    }

    message.connectorApprovalRequest?.let { req ->
      ConnectorPermissionInlineCard(
        request = req,
        theme = theme,
        onDecision = { scope -> onSubmitConnectorApproval(req.requestId, req.toolCallId, scope) },
      )
    }

    message.quickSetupPrompt?.let { prompt ->
      QuickSetupConnectorInlineCard(
        prompt = prompt,
        liveConnector = connectors.firstOrNull { it.id == prompt.connectorId },
        theme = theme,
        onInstall = { onQuickSetupInstallConnector(prompt.connectorId) },
        onSaveEnv = { envMap -> onQuickSetupSaveConnectorEnv(prompt.connectorId, envMap) },
        onOpenConnectors = onOpenConnectorsSettings,
      )
    }

    val hasReplyMeta =
      message.totalTokens != null || message.contextPercent != null || message.latencyMs != null
    val isSubstantiveCompletedReply =
      !isStreaming &&
        message.body.isNotBlank() &&
        message.toolCalls.isEmpty() &&
        (hasReplyMeta || message.timestamp == "DONE" || message.timestamp == "LLM" || message.timestamp == "STOP")
    if (isSubstantiveCompletedReply) {
      Row(
        modifier = Modifier.fillMaxWidth().testTag("reply_actions_${message.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (hasReplyMeta) {
          val parts = buildList {
            message.totalTokens?.let { add("$it tok") }
            message.contextPercent?.let { add("$it%") }
            message.latencyMs?.let { ms ->
              val formatted = if (ms >= 1000L) String.format("%.1fs", ms / 1000.0) else "${ms}ms"
              add(formatted)
            }
          }
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = theme.surface,
            border = BorderStroke(1.dp, theme.border),
            modifier = Modifier.testTag("reply_stats_pill_${message.id}"),
          ) {
            Text(
              text = parts.joinToString(" · "),
              style = ShellCodeTextStyles.toolBadge,
              color = theme.textMuted,
              modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            )
          }
        }
        Spacer(modifier = Modifier.weight(1f))
        IconButton(
          onClick = {
            clipboardManager.setText(AnnotatedString(message.body))
            copiedRecently = true
          },
          modifier = Modifier.size(30.dp).testTag("copy_reply_${message.id}"),
        ) {
          Icon(
            imageVector =
              if (copiedRecently) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
            contentDescription = "Copy reply",
            tint = if (copiedRecently) theme.accent else theme.textMuted,
            modifier = Modifier.size(15.dp),
          )
        }
        IconButton(
          onClick = onRegenerateReply,
          modifier = Modifier.size(30.dp).testTag("regenerate_reply_${message.id}"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Refresh,
            contentDescription = "Regenerate reply",
            tint = theme.textMuted,
            modifier = Modifier.size(15.dp),
          )
        }
      }
    }
  }
}

private enum class ProgressStatus {
  RUNNING,
  SUCCESS,
  FAILURE,
  WAITING,
}

@Composable
private fun ExecutionPlanProgress(
  plan: ExecutionPlan,
  messageId: String,
  theme: AppThemeSpec,
  loopState: AgentLoopState,
) {
  val runningStartedAtMs = (loopState as? AgentLoopState.ExecutingTool)?.startedAtMs
  val hasRunningStep = plan.steps.any { it.status == ExecutionPlanStepStatus.RUNNING }
  Column(
    modifier = Modifier.fillMaxWidth().testTag("execution_plan_progress_$messageId"),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    if (plan.goal.isNotBlank()) {
      ToolProgressRow(
        label = "Plan: ${plan.goal}",
        status =
          when {
            hasRunningStep -> ProgressStatus.RUNNING
            plan.steps.any { it.status == ExecutionPlanStepStatus.FAILED } -> ProgressStatus.FAILURE
            plan.steps.all { it.status == ExecutionPlanStepStatus.COMPLETED } -> ProgressStatus.SUCCESS
            else -> ProgressStatus.WAITING
          },
        durationMs = null,
        runningStartedAtMs = if (hasRunningStep) runningStartedAtMs else null,
        theme = theme,
        testTag = "execution_plan_goal_$messageId",
      )
    }
    plan.steps.forEachIndexed { index, step ->
      ToolProgressRow(
        label = step.title.ifBlank { step.detail },
        status =
          when (step.status) {
            ExecutionPlanStepStatus.RUNNING -> ProgressStatus.RUNNING
            ExecutionPlanStepStatus.COMPLETED -> ProgressStatus.SUCCESS
            ExecutionPlanStepStatus.FAILED,
            ExecutionPlanStepStatus.BLOCKED -> ProgressStatus.FAILURE
            ExecutionPlanStepStatus.WAITING_FOR_APPROVAL,
            ExecutionPlanStepStatus.PENDING -> ProgressStatus.WAITING
          },
        durationMs = null,
        runningStartedAtMs = if (step.status == ExecutionPlanStepStatus.RUNNING) runningStartedAtMs else null,
        theme = theme,
        testTag = "execution_plan_step_${messageId}_$index",
      )
    }
  }
}

@Composable
private fun ToolProgressRow(
  label: String,
  status: ProgressStatus,
  durationMs: Long?,
  theme: AppThemeSpec,
  runningStartedAtMs: Long? = null,
  onClick: (() -> Unit)? = null,
  testTag: String,
) {
  val statusColor =
    when (status) {
      ProgressStatus.RUNNING -> theme.accent
      ProgressStatus.SUCCESS -> ShellTheme.colors.diffAddedText
      ProgressStatus.FAILURE -> theme.danger
      ProgressStatus.WAITING -> theme.textMuted
    }
  Row(
    modifier =
      Modifier.fillMaxWidth()
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(vertical = 2.dp)
        .testTag(testTag),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    when (status) {
      ProgressStatus.RUNNING ->
        CircularProgressIndicator(
          modifier = Modifier.size(13.dp),
          color = statusColor,
          strokeWidth = 1.5.dp,
        )
      ProgressStatus.SUCCESS ->
        Icon(
          imageVector = Icons.Outlined.Check,
          contentDescription = "Completed",
          tint = statusColor,
          modifier = Modifier.size(14.dp),
        )
      ProgressStatus.FAILURE ->
        Icon(
          imageVector = Icons.Outlined.Close,
          contentDescription = "Failed",
          tint = statusColor,
          modifier = Modifier.size(14.dp),
        )
      ProgressStatus.WAITING ->
        Box(
          modifier = Modifier.size(7.dp).background(statusColor, CircleShape),
        )
    }
    Text(
      text = label,
      style = ShellCodeTextStyles.codeSnippet,
      color = theme.textSecondary,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
    if (durationMs != null) {
      Text(
        text = String.format(Locale.US, "%.1fs", durationMs / 1000.0),
        style = ShellCodeTextStyles.toolBadge,
        color = theme.textMuted,
        maxLines = 1,
      )
    } else if (runningStartedAtMs != null) {
      RunningDurationBadge(
        startedAtMs = runningStartedAtMs,
        color = theme.textMuted,
      )
    }
  }
}

@Composable
private fun RunningDurationBadge(
  startedAtMs: Long,
  color: Color,
) {
  var currentTimeMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(startedAtMs) {
    while (true) {
      delay(250)
      currentTimeMs = System.currentTimeMillis()
    }
  }
  val elapsedMs = (currentTimeMs - startedAtMs).coerceAtLeast(0L)
  Text(
    text = String.format(Locale.US, "%.1fs", elapsedMs / 1000.0),
    style = ShellCodeTextStyles.toolBadge,
    color = color,
    maxLines = 1,
  )
}

private fun progressLabel(toolCall: AgentToolCall): String =
  when (toolCall) {
    is AgentToolCall.ReadFile -> "Reading ${toolCall.path}"
    is AgentToolCall.WriteFile -> "Editing ${toolCall.path}"
    is AgentToolCall.PatchFile -> "Patching ${toolCall.path}"
    is AgentToolCall.DeleteFile -> "Deleting ${toolCall.path}"
    is AgentToolCall.CreateDir -> "Creating ${toolCall.path}"
    is AgentToolCall.ListDir -> "Listing ${toolCall.path}"
    is AgentToolCall.SearchFiles -> "Searching files for ${toolCall.query}"
    is AgentToolCall.WebSearch -> "Searching the web for ${toolCall.query}"
    is AgentToolCall.Extension -> "Running ${toolCall.toolName}"
    is AgentToolCall.QueryMarketSnapshot -> "Reading market data: ${toolCall.symbols.joinToString(", ")}"
    is AgentToolCall.RunCommand -> "Executing ${toolCall.command}"
    is AgentToolCall.GitSync ->
      listOfNotNull(
        "Git ${toolCall.action.name.lowercase()}",
        toolCall.repoFullName.takeIf { it.isNotBlank() },
      ).joinToString(" · ")
  }
