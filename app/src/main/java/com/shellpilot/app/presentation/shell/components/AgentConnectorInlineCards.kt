package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.ConnectionStatus
import com.shellpilot.app.domain.model.ConnectorApprovalRequest
import com.shellpilot.app.domain.model.ConnectorApprovalScope
import com.shellpilot.app.domain.model.ConnectorItem
import com.shellpilot.app.domain.model.QuickSetupConnectorPrompt
import com.shellpilot.app.domain.model.RiskLevel
import com.shellpilot.app.ui.theme.AppThemeSpec
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun ConnectorPermissionInlineCard(
  request: ConnectorApprovalRequest,
  theme: AppThemeSpec,
  onDecision: (ConnectorApprovalScope) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = theme.surface,
    border = BorderStroke(1.dp, Color(0xFFD29922).copy(alpha = 0.65f)),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth().testTag("connector_permission_card_${request.connectorId}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Shield,
          contentDescription = null,
          tint = Color(0xFFD29922),
          modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "${request.connectorName} · ${request.toolName}",
            style = MaterialTheme.typography.titleSmall,
            color = theme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${request.connectorType.label} external tool requires explicit permission",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
          )
        }
      }

      if (request.declaredPermissions.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          request.declaredPermissions.forEach { perm ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = inlineConnectorRiskColor(perm.riskLevel).copy(alpha = 0.14f),
              ) {
                Text(
                  text = perm.riskLevel.label,
                  style = ShellCodeTextStyles.toolBadge,
                  color = inlineConnectorRiskColor(perm.riskLevel),
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
              }
              Text(
                text = perm.label,
                style = MaterialTheme.typography.bodySmall,
                color = theme.textSecondary,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }

      val argsPreview = request.argumentsJson.trim().ifBlank { "{}" }
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = ShellTheme.colors.surfaceSubtle,
        border = BorderStroke(1.dp, theme.border),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = if (argsPreview.length > 280) "${argsPreview.take(280)}..." else argsPreview,
          style = ShellCodeTextStyles.codeSnippet,
          color = theme.textSecondary,
          modifier = Modifier.padding(8.dp),
        )
      }

      if (request.decision == null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { onDecision(ConnectorApprovalScope.ONCE) },
              shape = RoundedCornerShape(8.dp),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor = theme.accent,
                  contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("connector_allow_once_${request.requestId}"),
            ) {
              Text(
                text = stringResource(R.string.action_connector_allow_once),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            OutlinedButton(
              onClick = { onDecision(ConnectorApprovalScope.SESSION) },
              shape = RoundedCornerShape(8.dp),
              modifier =
                Modifier.weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("connector_allow_session_${request.requestId}"),
            ) {
              Text(
                text = stringResource(R.string.action_connector_allow_session),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
          OutlinedButton(
            onClick = { onDecision(ConnectorApprovalScope.DENY) },
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, theme.danger.copy(alpha = 0.6f)),
            modifier =
              Modifier.fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("connector_deny_${request.requestId}"),
          ) {
            Text(
              text = stringResource(R.string.action_connector_deny),
              color = theme.danger,
            )
          }
        }
      } else {
        val (decisionLabel, decisionColor) =
          when (request.decision) {
            ConnectorApprovalScope.ONCE -> "Approved once" to ShellTheme.colors.diffAddedText
            ConnectorApprovalScope.SESSION ->
              "Approved for this session" to ShellTheme.colors.diffAddedText
            ConnectorApprovalScope.DENY -> "Denied by user" to theme.danger
          }
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = decisionColor.copy(alpha = 0.12f),
          modifier =
            Modifier.fillMaxWidth().testTag("connector_decision_badge_${request.requestId}"),
        ) {
          Text(
            text = decisionLabel,
            style = ShellCodeTextStyles.toolBadge,
            color = decisionColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }
    }
  }
}

@Composable
internal fun QuickSetupConnectorInlineCard(
  prompt: QuickSetupConnectorPrompt,
  liveConnector: ConnectorItem?,
  theme: AppThemeSpec,
  onInstall: () -> Unit,
  onSaveEnv: (Map<String, String>) -> Unit,
  onOpenConnectors: () -> Unit,
) {
  val effectiveInstalled = liveConnector?.isInstalled ?: (prompt.status != ConnectionStatus.NOT_INSTALLED)
  val effectiveStatus = liveConnector?.connectionStatus ?: prompt.status
  val requiredKeys =
    (liveConnector?.requiredEnvKeys ?: prompt.requiredEnvKeys).ifEmpty { prompt.requiredEnvKeys }
  val missingKeys =
    if (liveConnector != null) {
      requiredKeys.filter { it.required && liveConnector.envVars[it.key].isNullOrBlank() }
    } else {
      requiredKeys.filter { it.required }
    }
  val envInputs = remember(prompt.connectorId) { mutableStateMapOf<String, String>() }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = theme.surface,
    border = BorderStroke(1.dp, theme.accent.copy(alpha = 0.5f)),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier =
      Modifier.fillMaxWidth().testTag("quick_setup_connector_card_${prompt.connectorId}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.Dns,
          contentDescription = null,
          tint = theme.accent,
          modifier = Modifier.size(18.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Quick Setup · ${prompt.name}",
            style = MaterialTheme.typography.titleSmall,
            color = theme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${prompt.type.label} · ${effectiveStatus.label}",
            style = MaterialTheme.typography.labelSmall,
            color = theme.textMuted,
          )
        }
      }

      Text(
        text = prompt.description,
        style = MaterialTheme.typography.bodySmall,
        color = theme.textSecondary,
      )

      if (!effectiveInstalled) {
        Button(
          onClick = onInstall,
          shape = RoundedCornerShape(8.dp),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("quick_setup_install_${prompt.connectorId}"),
        ) {
          Text("Install ${prompt.name}")
        }
      } else if (
        effectiveStatus == ConnectionStatus.AUTH_REQUIRED || missingKeys.isNotEmpty()
      ) {
        val keysToPrompt = if (missingKeys.isNotEmpty()) missingKeys else requiredKeys
        keysToPrompt.forEach { req ->
          OutlinedTextField(
            value = envInputs[req.key] ?: "",
            onValueChange = { envInputs[req.key] = it },
            label = { Text(req.label) },
            placeholder = { Text(req.placeholder.ifBlank { req.key }) },
            singleLine = true,
            visualTransformation =
              if (req.isSecret) PasswordVisualTransformation() else VisualTransformation.None,
            colors =
              OutlinedTextFieldDefaults.colors(
                focusedBorderColor = theme.accent,
                unfocusedBorderColor = theme.border,
              ),
            modifier =
              Modifier.fillMaxWidth()
                .testTag("quick_setup_env_${prompt.connectorId}_${req.key}"),
          )
        }
        Button(
          onClick = {
            val payload =
              keysToPrompt
                .mapNotNull { req ->
                  val v = envInputs[req.key]?.trim().orEmpty()
                  if (v.isNotEmpty()) req.key to v else null
                }
                .toMap()
            onSaveEnv(payload)
          },
          shape = RoundedCornerShape(8.dp),
          modifier =
            Modifier.fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("quick_setup_connect_${prompt.connectorId}"),
        ) {
          Text("Save Credentials & Connect")
        }
      } else {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = ShellTheme.colors.diffAddedText.copy(alpha = 0.12f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "${prompt.name} is ready (${effectiveStatus.label}).",
            style = ShellCodeTextStyles.toolBadge,
            color = ShellTheme.colors.diffAddedText,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
          )
        }
      }

      OutlinedButton(
        onClick = onOpenConnectors,
        shape = RoundedCornerShape(8.dp),
        modifier =
          Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("quick_setup_open_connectors_${prompt.connectorId}"),
      ) {
        Text("Open Connectors Hub")
      }
    }
  }
}

private fun inlineConnectorRiskColor(risk: RiskLevel): Color =
  when (risk) {
    RiskLevel.READ -> Color(0xFF3FB950)
    RiskLevel.WRITE -> Color(0xFFD29922)
    RiskLevel.NETWORK -> Color(0xFF58A6FF)
    RiskLevel.SYSTEM_EXEC -> Color(0xFFF85149)
  }
