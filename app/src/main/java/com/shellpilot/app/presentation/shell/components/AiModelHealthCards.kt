package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun RankedProviderDetailRow(
  rank: Int,
  provider: RankedProviderTelemetry,
  healthyColor: Color,
  warningColor: Color,
  dangerColor: Color,
  accentColor: Color,
  onSelectProvider: () -> Unit,
) {
  val activeTheme = ShellTheme.appTheme
  val scoreColor =
    when {
      provider.healthScore >= 80 -> healthyColor
      provider.healthScore >= 60 -> accentColor
      provider.healthScore >= 35 -> warningColor
      else -> dangerColor
    }

  Surface(
    shape = RoundedCornerShape(12.dp),
    color =
      if (provider.isActiveSelection) accentColor.copy(alpha = 0.08f)
      else activeTheme.surface,
    border =
      BorderStroke(
        1.dp,
        if (provider.isActiveSelection) accentColor.copy(alpha = 0.55f) else activeTheme.border,
      ),
    modifier = Modifier.fillMaxWidth().testTag("provider_rank_card_${provider.providerId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Surface(
        shape = CircleShape,
        color = scoreColor.copy(alpha = 0.16f),
      ) {
        Text(
          text = "#$rank",
          style = ShellCodeTextStyles.codeSnippet,
          fontWeight = FontWeight.Bold,
          color = scoreColor,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
      }

      ProviderBrandAvatar(
        providerId = provider.providerId,
        displayName = provider.displayName,
        size = 30.dp,
      )

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = provider.displayName,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = activeTheme.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Surface(
            shape = RoundedCornerShape(4.dp),
            color =
              if (provider.isKeylessOrFree) accentColor.copy(alpha = 0.14f)
              else activeTheme.surfaceSolid,
          ) {
            Text(
              text =
                when {
                  provider.protocol == LlmProviderType.CLI_BACKED -> "CLI"
                  provider.isKeylessOrFree -> "FREE"
                  else -> "BYOK"
                },
              style = MaterialTheme.typography.labelSmall,
              color = if (provider.isKeylessOrFree) accentColor else activeTheme.textSecondary,
              modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            )
          }
        }

        val detailLine =
          buildString {
            append("${provider.readyModelsCount} ok")
            if (provider.unresponsiveModelsCount > 0) {
              append(" · ${provider.unresponsiveModelsCount} offline")
            }
            provider.bestLatencyMs?.let { append(" · ${it}ms") }
            provider.successRatePercent?.let { append(" · $it% pass") }
          }
        Text(
          text = detailLine,
          style = MaterialTheme.typography.bodySmall,
          color = activeTheme.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        if (!provider.bestModelId.isNullOrBlank()) {
          Text(
            text = "Top model: ${provider.bestModelId}",
            style = ShellCodeTextStyles.codeSnippet,
            color = activeTheme.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      TextButton(
        onClick = onSelectProvider,
        modifier =
          Modifier.heightIn(min = 48.dp).testTag("use_ranked_provider_${provider.providerId}"),
      ) {
        Text(
          text = if (provider.isActiveSelection) "Active" else "Use",
          color = if (provider.isActiveSelection) accentColor else activeTheme.textPrimary,
        )
      }
    }
  }
}

@Composable
internal fun ProviderUsageRow(
  provider: RankedProviderTelemetry,
  healthyColor: Color,
  warningColor: Color,
  dangerColor: Color,
  accentColor: Color,
) {
  val activeTheme = ShellTheme.appTheme
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = activeTheme.surface,
    border = BorderStroke(1.dp, activeTheme.border),
    modifier = Modifier.fillMaxWidth().testTag("provider_usage_row_${provider.providerId}"),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = provider.displayName,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Medium,
          color = activeTheme.textPrimary,
        )
        Text(
          text = "${AiTelemetryAnalyzer.formatCompactTokens(provider.totalTokens)} tok",
          style = ShellCodeTextStyles.codeSnippet,
          fontWeight = FontWeight.SemiBold,
          color = accentColor,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text =
            "OK ${provider.requestsSucceeded} · 429 ${provider.requestsRateLimited} · Err ${
              (provider.requestsFailed - provider.requestsRateLimited).coerceAtLeast(0)
            }",
          style = ShellCodeTextStyles.codeSnippet,
          color =
            when {
              provider.requestsFailed > provider.requestsSucceeded -> dangerColor
              provider.requestsRateLimited > 0 -> warningColor
              else -> healthyColor
            },
        )
        Text(
          text =
            "In ${AiTelemetryAnalyzer.formatCompactTokens(provider.inputTokens)} / Out ${
              AiTelemetryAnalyzer.formatCompactTokens(provider.outputTokens)
            }",
          style = MaterialTheme.typography.labelSmall,
          color = activeTheme.textSecondary,
        )
      }
    }
  }
}

@Composable
internal fun UnresponsiveModelRow(
  entry: ModelHealthEntry,
  dangerColor: Color,
  warningColor: Color,
  onRetry: () -> Unit,
) {
  val activeTheme = ShellTheme.appTheme
  val badgeLabel =
    when {
      entry.isKeyDisabled -> "Key Rejected (${entry.httpStatus ?: 401})"
      entry.httpStatus == 429 && entry.isInCooldown -> "429 Cooldown"
      entry.httpStatus != null -> "HTTP ${entry.httpStatus}"
      entry.isInCooldown -> "Cooldown"
      else -> "Not Responding"
    }
  val badgeColor = if (entry.httpStatus == 429) warningColor else dangerColor

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = activeTheme.surface,
    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
    modifier =
      Modifier.fillMaxWidth()
        .testTag("unresponsive_model_row_${entry.providerId}_${entry.modelId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = entry.providerName,
            style = MaterialTheme.typography.labelSmall,
            color = activeTheme.textSecondary,
          )
          Surface(
            shape = RoundedCornerShape(4.dp),
            color = badgeColor.copy(alpha = 0.16f),
          ) {
            Text(
              text = badgeLabel,
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.SemiBold,
              color = badgeColor,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
          if (entry.consecutiveFailures > 1) {
            Text(
              text = "${entry.consecutiveFailures} fails",
              style = MaterialTheme.typography.labelSmall,
              color = dangerColor,
            )
          }
        }

        Text(
          text = entry.modelId,
          style = ShellCodeTextStyles.codeSnippet,
          fontWeight = FontWeight.SemiBold,
          color = activeTheme.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )

        if (!entry.reasonMessage.isNullOrBlank()) {
          Text(
            text = entry.reasonMessage,
            style = MaterialTheme.typography.bodySmall,
            color = activeTheme.textSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      OutlinedButton(
        onClick = onRetry,
        enabled = entry.canRetest && !entry.isTesting,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, activeTheme.border),
        modifier =
          Modifier.heightIn(min = 48.dp)
            .testTag("retest_model_btn_${entry.providerId}_${entry.modelId}"),
      ) {
        if (entry.isTesting) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
          Text("Retry")
        }
      }
    }
  }
}

@Composable
internal fun InventoryModelRow(
  entry: ModelHealthEntry,
  healthyColor: Color,
  warningColor: Color,
  dangerColor: Color,
  accentColor: Color,
  onTest: () -> Unit,
) {
  val activeTheme = ShellTheme.appTheme
  val dotColor =
    when (entry.status) {
      ModelAvailabilityStatus.HEALTHY -> healthyColor
      ModelAvailabilityStatus.UNRESPONSIVE ->
        if (entry.httpStatus == 429) warningColor else dangerColor
      ModelAvailabilityStatus.TESTING -> accentColor
      ModelAvailabilityStatus.UNTESTED -> activeTheme.textMuted
    }

  Surface(
    shape = RoundedCornerShape(10.dp),
    color = activeTheme.surface,
    border = BorderStroke(1.dp, activeTheme.border),
    modifier =
      Modifier.fillMaxWidth()
        .testTag("inventory_model_row_${entry.providerId}_${entry.modelId}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Box(
        modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor),
      )
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = entry.providerName,
            style = MaterialTheme.typography.labelSmall,
            color = activeTheme.textSecondary,
          )
          if (entry.isAlwaysFree) {
            Surface(
              shape = RoundedCornerShape(4.dp),
              color = accentColor.copy(alpha = 0.14f),
            ) {
              Text(
                text = "FREE",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
              )
            }
          }
          entry.latencyMs?.let { ms ->
            Text(
              text = "${ms}ms",
              style = ShellCodeTextStyles.codeSnippet,
              color = dotColor,
            )
          }
        }

        Text(
          text = entry.modelId,
          style = ShellCodeTextStyles.codeSnippet,
          color = activeTheme.textPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      TextButton(
        onClick = onTest,
        enabled = entry.canRetest && !entry.isTesting,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(
          text =
            when {
              entry.isTesting -> "Pinging…"
              !entry.canRetest -> "Needs Key"
              else -> "Test"
            }
        )
      }
    }
  }
}
