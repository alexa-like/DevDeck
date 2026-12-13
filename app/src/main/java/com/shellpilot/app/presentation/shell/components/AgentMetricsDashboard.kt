package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.ChatModelSelection
import com.shellpilot.app.domain.model.LlmProviderType
import com.shellpilot.app.domain.model.RoutingPreference
import com.shellpilot.app.domain.model.SettingsSection
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme
import java.util.Locale

private enum class ModelCatalogFilter {
  UNRESPONSIVE,
  HEALTHY,
  UNTESTED,
}

@Composable
fun AnimatedAgentIndicator(
  loopState: AgentLoopState,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  val healthyColor = ShellTheme.colors.diffAddedText
  val (dotColor, label) =
    when (loopState) {
      is AgentLoopState.Idle -> activeTheme.textSecondary to "Ready"
      is AgentLoopState.Thinking -> activeTheme.accent to thinkingActivityLabel(loopState.detail)
      is AgentLoopState.ExecutingTool -> healthyColor to executingActivityLabel(loopState.toolName)
      is AgentLoopState.Observing -> MaterialTheme.colorScheme.tertiary to "Checking results"
      is AgentLoopState.AwaitingApproval -> activeTheme.unsaved to "Needs your approval"
      is AgentLoopState.AwaitingConnectorApproval -> activeTheme.unsaved to "Connector approval"
      is AgentLoopState.Completed -> healthyColor to "Completed"
      is AgentLoopState.Aborted -> activeTheme.textMuted to "Stopped"
      is AgentLoopState.Error -> activeTheme.danger to "Needs attention"
    }

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = dotColor.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f)),
    modifier = modifier.testTag("animated_agent_indicator"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
      Box(
        modifier =
          Modifier.size(8.dp)
            .clip(CircleShape)
            .background(dotColor)
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        color = dotColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 148.dp).testTag("agent_activity_label"),
      )
    }
  }
}

internal fun thinkingActivityLabel(detail: String): String {
  val normalizedDetail = detail.trim().lowercase(Locale.ROOT)
  return when {
    "web search unavailable" in normalizedDetail -> "Continuing without web sources"
    "searching the web" in normalizedDetail -> "Searching the web"
    "scanning project tree" in normalizedDetail || "inspecting " in normalizedDetail ->
      "Inspecting workspace"
    "streaming plan" in normalizedDetail -> "Planning response"
    "preparing" in normalizedDetail &&
      ("schema" in normalizedDetail || "approval" in normalizedDetail) ->
      "Preparing tool approval"
    "revising patch" in normalizedDetail -> "Updating changes"
    "connected to " in normalizedDetail -> "Connecting to AI provider"
    "routing agent request" in normalizedDetail -> "Preparing your request"
    else -> "Thinking"
  }
}

internal fun executingActivityLabel(toolName: String): String {
  val normalizedName = toolName.substringAfterLast("__").trim().lowercase(Locale.ROOT)
  return when (normalizedName) {
    "read_file", "list_dir", "search_files", "glob", "grep" -> "Inspecting workspace"
    "write_file", "patch_file", "delete_file", "create_dir" -> "Updating files"
    "run_command", "bash" -> "Running command"
    "web_search" -> "Searching the web"
    "git_sync" -> "Working with Git"
    else -> conciseActivityLabel("Using ${normalizedName.replace('_', ' ').ifBlank { "tool" }}")
  }
}

private fun conciseActivityLabel(label: String): String =
  if (label.length <= MAX_ACTIVITY_LABEL_LENGTH) {
    label
  } else {
    "${label.take(MAX_ACTIVITY_LABEL_LENGTH - 1).trimEnd()}…"
  }

private const val MAX_ACTIVITY_LABEL_LENGTH = 36

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentMetricsDashboardScreen(
  uiState: MainUiState,
  onEvent: (MainUiEvent) -> Unit,
  onBack: () -> Unit,
) {
  val activeTheme = ShellTheme.appTheme
  val healthyColor = ShellTheme.colors.diffAddedText
  val warningColor = activeTheme.unsaved
  val dangerColor = activeTheme.danger
  val accentColor = activeTheme.accent

  val summary =
    remember(
      uiState.providerConfigs,
      uiState.providerUsageSnapshots,
      uiState.modelHealthSnapshots,
      uiState.messages,
      uiState.testingModelIds,
      uiState.chatModelSelection,
    ) {
      AiTelemetryAnalyzer.build(uiState)
    }

  var selectedModelFilter by remember { mutableStateOf(ModelCatalogFilter.HEALTHY) }
  val topReadyProviders =
    remember(summary.rankedProviders) {
      summary.rankedProviders.filter { it.isReady }.take(6)
    }

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(activeTheme.canvas)
        .statusBarsPadding()
        .navigationBarsPadding(),
    contentAlignment = Alignment.TopCenter,
  ) {
    Column(
      modifier =
        Modifier.fillMaxSize()
          .widthIn(max = 880.dp)
          .verticalScroll(rememberScrollState())
          .padding(16.dp)
          .testTag("ai_telemetry_dashboard_screen"),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Top header with back, title, and Ping Ready action
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          modifier = Modifier.weight(1f),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          IconButton(
            onClick = onBack,
            modifier = Modifier.minimumInteractiveComponentSize().testTag("dashboard_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
              contentDescription = stringResource(R.string.cd_navigate_back),
              tint = activeTheme.textPrimary,
            )
          }
          Column {
            Text(
              text = stringResource(R.string.ai_dashboard_title),
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = activeTheme.textPrimary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = stringResource(R.string.ai_dashboard_subtitle),
              style = MaterialTheme.typography.bodySmall,
              color = activeTheme.textSecondary,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }

        OutlinedButton(
          onClick = {
            onEvent(
              MainUiEvent.PingAllReadyModels(
                alwaysFreeOnly = uiState.routingPreference == RoutingPreference.ALWAYS_FREE,
                forceAll = true,
              )
            )
          },
          enabled = !uiState.isAutoPingingModels,
          shape = MaterialTheme.shapes.small,
          border = BorderStroke(1.dp, activeTheme.border),
          modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_ping_all_button"),
        ) {
          if (uiState.isAutoPingingModels) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(6.dp))
            Text("Pinging…")
          } else {
            Icon(
              imageVector = Icons.Outlined.Refresh,
              contentDescription = null,
              modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Ping Ready")
          }
        }
      }

      if (!uiState.lastAutoPingSummary.isNullOrBlank()) {
        Surface(
          modifier = Modifier.fillMaxWidth().testTag("dashboard_ping_summary_banner"),
          shape = MaterialTheme.shapes.medium,
          color = activeTheme.surfaceSolid,
          border = BorderStroke(1.dp, activeTheme.border),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.Hub,
              contentDescription = null,
              tint = accentColor,
              modifier = Modifier.size(18.dp),
            )
            Text(
              text = uiState.lastAutoPingSummary,
              style = MaterialTheme.typography.bodySmall,
              color = activeTheme.textPrimary,
            )
          }
        }
      }

      // 2x2 KPI Summary Strip
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        val best = summary.bestProvider
        KpiMetricCard(
          title = "Best Provider",
          value = best?.displayName ?: "None ready",
          subtitle =
            when {
              best?.bestLatencyMs != null ->
                "${best.healthScore}/100 · ${best.bestLatencyMs}ms fastest"
              best != null ->
                "${best.readyModelsCount} healthy · ${best.healthScore}/100 score"
              else -> "Configure or ping a provider"
            },
          icon = Icons.Outlined.AutoAwesome,
          accentColor = accentColor,
          modifier = Modifier.weight(1f).testTag("kpi_best_provider_card"),
        )

        val displayTokens =
          if (summary.totalTokens > 0) summary.totalTokens else summary.chatSessionTokens
        KpiMetricCard(
          title = "Total AI Usage",
          value = "${AiTelemetryAnalyzer.formatCompactTokens(displayTokens)} tok",
          subtitle =
            if (summary.totalRequests > 0) {
              "${summary.succeededRequests} ok · ${summary.totalRequests} reqs"
            } else if (summary.chatSessionTokens > 0) {
              "Active chat token total"
            } else {
              "No live requests yet"
            },
          icon = Icons.Outlined.Analytics,
          accentColor = healthyColor,
          modifier = Modifier.weight(1f).testTag("kpi_usage_card"),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        KpiMetricCard(
          title = "Response Rate",
          value = summary.overallSuccessRatePercent?.let { "$it%" } ?: "—",
          subtitle =
            buildString {
              if (summary.avgLatencyMs != null) {
                append("Avg ${summary.avgLatencyMs}ms")
              } else {
                append("No latency samples")
              }
              if (summary.rateLimitedRequests > 0) {
                append(" · ${summary.rateLimitedRequests}×429")
              }
            },
          icon = Icons.AutoMirrored.Outlined.ShowChart,
          accentColor =
            if ((summary.overallSuccessRatePercent ?: 100) < 70) warningColor else healthyColor,
          modifier = Modifier.weight(1f).testTag("kpi_success_rate_card"),
        )

        KpiMetricCard(
          title = "Not Responding",
          value = "${summary.unresponsiveModels.size}",
          subtitle =
            if (summary.unresponsiveModels.isEmpty()) {
              "${summary.healthyModels.size} healthy models verified"
            } else {
              "Tap Retry below to re-check"
            },
          icon =
            if (summary.unresponsiveModels.isEmpty()) Icons.Outlined.CheckCircle
            else Icons.Outlined.ErrorOutline,
          accentColor = if (summary.unresponsiveModels.isEmpty()) healthyColor else dangerColor,
          modifier = Modifier.weight(1f).testTag("kpi_unresponsive_card"),
        )
      }

      // Graph 1: Best Providers Score & Latency Comparison Chart
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
        border = BorderStroke(1.dp, activeTheme.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Best Providers Graph",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = activeTheme.textPrimary,
              )
              Text(
                text = "Composite health score (0–100) from response rate, speed & active errors",
                style = MaterialTheme.typography.bodySmall,
                color = activeTheme.textSecondary,
              )
            }
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = activeTheme.surface,
              border = BorderStroke(1.dp, activeTheme.border),
            ) {
              Text(
                text = "${summary.totalProvidersConfigured} ready",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }

          if (topReadyProviders.isEmpty()) {
            EmptyChartPlaceholder(
              message = "No ready AI providers configured yet. Open Keys or ping keyless models.",
              actionLabel = "Open Providers",
              onAction = { onEvent(MainUiEvent.OpenSettings(SettingsSection.PROVIDERS)) },
              testTag = "best_providers_empty_state",
            )
          } else {
            ProviderScoreBarGraph(
              providers = topReadyProviders,
              healthyColor = healthyColor,
              warningColor = warningColor,
              dangerColor = dangerColor,
              accentColor = accentColor,
              gridColor = activeTheme.border,
              modifier = Modifier.fillMaxWidth().testTag("best_providers_chart"),
            )

            // Legend
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              ChartLegendDot(color = healthyColor, label = "80–100 Healthy")
              ChartLegendDot(color = accentColor, label = "60–79 Good")
              ChartLegendDot(color = warningColor, label = "35–59 Degraded / 429")
              ChartLegendDot(color = dangerColor, label = "<35 Failing")
            }

            HorizontalDivider(color = activeTheme.border)

            // Ranked provider detail rows
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              topReadyProviders.forEachIndexed { idx, provider ->
                RankedProviderDetailRow(
                  rank = idx + 1,
                  provider = provider,
                  healthyColor = healthyColor,
                  warningColor = warningColor,
                  dangerColor = dangerColor,
                  accentColor = accentColor,
                  onSelectProvider = {
                    onEvent(
                      MainUiEvent.SelectChatModel(
                        if (!provider.bestModelId.isNullOrBlank()) {
                          ChatModelSelection.SpecificModel(
                            providerId = provider.providerId,
                            providerName = provider.displayName,
                            modelId = provider.bestModelId,
                          )
                        } else {
                          ChatModelSelection.ProviderAuto(
                            providerId = provider.providerId,
                            providerSlug = provider.slug,
                            providerName = provider.displayName,
                          )
                        }
                      )
                    )
                  },
                )
              }
            }
          }
        }
      }

      // Graph 2: AI Usage & Request Health Breakdown
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
        border = BorderStroke(1.dp, activeTheme.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Provider Usage & Request Breakdown",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = activeTheme.textPrimary,
          )
          Text(
            text = "Live requests succeeded vs HTTP 429 rate limits vs failed + token volume",
            style = MaterialTheme.typography.bodySmall,
            color = activeTheme.textSecondary,
          )

          if (summary.providersWithUsage.isEmpty()) {
            EmptyChartPlaceholder(
              message = "No live AI requests or probes recorded in this session yet.",
              actionLabel = "Ping All Ready Models",
              onAction = {
                onEvent(MainUiEvent.PingAllReadyModels(alwaysFreeOnly = false, forceAll = true))
              },
              testTag = "usage_breakdown_empty_state",
            )
          } else {
            UsageStackedBarGraph(
              providers = summary.providersWithUsage.take(6),
              healthyColor = healthyColor,
              warningColor = warningColor,
              dangerColor = dangerColor,
              gridColor = activeTheme.border,
              modifier = Modifier.fillMaxWidth().testTag("usage_breakdown_chart"),
            )

            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              ChartLegendDot(color = healthyColor, label = "Succeeded (${summary.succeededRequests})")
              ChartLegendDot(color = warningColor, label = "429 Rate Limit (${summary.rateLimitedRequests})")
              ChartLegendDot(
                color = dangerColor,
                label = "Errors (${(summary.failedRequests - summary.rateLimitedRequests).coerceAtLeast(0)})",
              )
            }

            HorizontalDivider(color = activeTheme.border)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              summary.providersWithUsage.forEach { provider ->
                ProviderUsageRow(
                  provider = provider,
                  healthyColor = healthyColor,
                  warningColor = warningColor,
                  dangerColor = dangerColor,
                  accentColor = accentColor,
                )
              }
            }
          }
        }
      }

      // Graph 3: Real Latency Trend (Chat turns or Probe latencies)
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
        border = BorderStroke(1.dp, activeTheme.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          val latencySubtitle =
            when (summary.latencySeriesSource) {
              LatencySeriesSource.CHAT_TURNS ->
                "Measured response duration across recent agent chat turns"
              LatencySeriesSource.MODEL_PROBES ->
                "Measured ping latency across verified models (run a chat turn for turn-by-turn trends)"
              LatencySeriesSource.NONE ->
                "Real measured latencies appear after chat turns or model pings"
            }

          Text(
            text = "Response Latency Graph (ms)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = activeTheme.textPrimary,
          )
          Text(
            text = latencySubtitle,
            style = MaterialTheme.typography.bodySmall,
            color = activeTheme.textSecondary,
          )

          if (summary.latencyPoints.isEmpty()) {
            EmptyChartPlaceholder(
              message = "No latency measurements recorded yet.",
              actionLabel = "Measure Latencies",
              onAction = {
                onEvent(MainUiEvent.PingAllReadyModels(alwaysFreeOnly = false, forceAll = true))
              },
              testTag = "latency_chart_empty_state",
            )
          } else {
            val minMs = summary.latencyPoints.minOf { it.latencyMs }
            val maxMs = summary.latencyPoints.maxOf { it.latencyMs }
            val avgMs = summary.latencyPoints.map { it.latencyMs }.average().toLong()

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Text(
                text = "Min ${minMs}ms",
                style = ShellCodeTextStyles.codeSnippet,
                color = healthyColor,
              )
              Text(
                text = "Avg ${avgMs}ms",
                style = ShellCodeTextStyles.codeSnippet,
                color = accentColor,
              )
              Text(
                text = "Peak ${maxMs}ms",
                style = ShellCodeTextStyles.codeSnippet,
                color = warningColor,
              )
            }

            Box(
              modifier =
                Modifier.fillMaxWidth()
                  .height(176.dp)
                  .background(activeTheme.surface, RoundedCornerShape(12.dp))
                  .padding(12.dp)
                  .testTag("latency_trend_chart")
            ) {
              TelemetryLineChart(
                points = summary.latencyPoints,
                lineColor = accentColor,
                gridColor = activeTheme.border,
                dotCenterColor = activeTheme.surfaceSolid,
                modifier = Modifier.fillMaxSize(),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              summary.latencyPoints.take(6).forEach { pt ->
                Text(
                  text = "${pt.label}:${pt.latencyMs}ms",
                  style = MaterialTheme.typography.labelSmall,
                  color = activeTheme.textSecondary,
                  maxLines = 1,
                )
              }
            }
          }
        }
      }

      // Dedicated Non-Responding / Failing Models Section
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
        border =
          BorderStroke(
            1.dp,
            if (summary.unresponsiveModels.isNotEmpty()) dangerColor.copy(alpha = 0.45f)
            else activeTheme.border,
          ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth().testTag("unresponsive_models_section"),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(
              modifier = Modifier.weight(1f),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector =
                  if (summary.unresponsiveModels.isEmpty()) Icons.Outlined.CheckCircle
                  else Icons.Outlined.WarningAmber,
                contentDescription = null,
                tint = if (summary.unresponsiveModels.isEmpty()) healthyColor else dangerColor,
                modifier = Modifier.size(20.dp),
              )
              Column {
                Text(
                  text = "Models Not Responding (${summary.unresponsiveModels.size})",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = activeTheme.textPrimary,
                )
                Text(
                  text = "Failed probes, timeouts, 429 rate-limit cooldowns & auth errors",
                  style = MaterialTheme.typography.bodySmall,
                  color = activeTheme.textSecondary,
                )
              }
            }

            if (summary.unresponsiveModels.isNotEmpty()) {
              OutlinedButton(
                onClick = { onEvent(MainUiEvent.RetestUnresponsiveModels) },
                enabled = !uiState.isAutoPingingModels,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, dangerColor.copy(alpha = 0.5f)),
                modifier =
                  Modifier.heightIn(min = 48.dp).testTag("retest_unresponsive_button"),
              ) {
                Text(
                  text = stringResource(R.string.action_retest_unresponsive),
                  color = dangerColor,
                )
              }
            }
          }

          if (summary.unresponsiveModels.isEmpty()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = activeTheme.surface,
              border = BorderStroke(1.dp, activeTheme.border),
              modifier = Modifier.fillMaxWidth().testTag("unresponsive_models_empty_state"),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Outlined.CheckCircle,
                  contentDescription = null,
                  tint = healthyColor,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text =
                    if (summary.healthyModels.isNotEmpty()) {
                      "All ${summary.healthyModels.size} verified model(s) are responding normally."
                    } else {
                      "No failing models detected yet. Tap Ping Ready to verify endpoints."
                    },
                  style = MaterialTheme.typography.bodySmall,
                  color = activeTheme.textSecondary,
                )
              }
            }
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              summary.unresponsiveModels.forEach { entry ->
                UnresponsiveModelRow(
                  entry = entry,
                  dangerColor = dangerColor,
                  warningColor = warningColor,
                  onRetry = {
                    onEvent(MainUiEvent.TestSingleModel(entry.providerId, entry.modelId))
                  },
                )
              }
            }
          }
        }
      }

      // Filterable Model Health Inventory (Healthy / Unresponsive / Untested)
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
        border = BorderStroke(1.dp, activeTheme.border),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth().testTag("model_health_inventory_section"),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Model Health Inventory",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = activeTheme.textPrimary,
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            val filters =
              listOf(
                Triple(
                  ModelCatalogFilter.HEALTHY,
                  "Healthy (${summary.healthyModels.size})",
                  "filter_models_healthy",
                ),
                Triple(
                  ModelCatalogFilter.UNRESPONSIVE,
                  "Not Responding (${summary.unresponsiveModels.size})",
                  "filter_models_unresponsive",
                ),
                Triple(
                  ModelCatalogFilter.UNTESTED,
                  "Untested (${summary.untestedModels.size})",
                  "filter_models_untested",
                ),
              )
            filters.forEach { (filter, label, tag) ->
              FilterChip(
                selected = selectedModelFilter == filter,
                onClick = { selectedModelFilter = filter },
                label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
                colors =
                  FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentColor.copy(alpha = 0.16f),
                    selectedLabelColor = accentColor,
                  ),
              )
            }
          }

          val displayedModels =
            when (selectedModelFilter) {
              ModelCatalogFilter.HEALTHY -> summary.healthyModels
              ModelCatalogFilter.UNRESPONSIVE -> summary.unresponsiveModels
              ModelCatalogFilter.UNTESTED -> summary.untestedModels
            }

          if (displayedModels.isEmpty()) {
            Text(
              text = "No models in this category.",
              style = MaterialTheme.typography.bodySmall,
              color = activeTheme.textSecondary,
              modifier = Modifier.padding(vertical = 8.dp),
            )
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              displayedModels.take(20).forEach { entry ->
                InventoryModelRow(
                  entry = entry,
                  healthyColor = healthyColor,
                  warningColor = warningColor,
                  dangerColor = dangerColor,
                  accentColor = accentColor,
                  onTest = {
                    onEvent(MainUiEvent.TestSingleModel(entry.providerId, entry.modelId))
                  },
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
          ) {
            TextButton(
              onClick = { onEvent(MainUiEvent.OpenSettings(SettingsSection.PROVIDERS)) },
              modifier = Modifier.heightIn(min = 48.dp).testTag("dashboard_open_providers_button"),
            ) {
              Icon(
                imageVector = Icons.Outlined.Settings,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text("Manage Keys & Providers")
            }
          }
        }
      }
    }
  }
}
