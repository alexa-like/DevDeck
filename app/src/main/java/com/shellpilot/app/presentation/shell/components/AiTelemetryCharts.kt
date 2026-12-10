package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shellpilot.app.ui.theme.ShellCodeTextStyles
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
internal fun KpiMetricCard(
  title: String,
  value: String,
  subtitle: String,
  icon: ImageVector,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
    border = BorderStroke(1.dp, activeTheme.border),
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.labelMedium,
          color = activeTheme.textSecondary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = accentColor,
          modifier = Modifier.size(18.dp),
        )
      }
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = activeTheme.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = activeTheme.textSecondary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
internal fun ProviderScoreBarGraph(
  providers: List<RankedProviderTelemetry>,
  healthyColor: Color,
  warningColor: Color,
  dangerColor: Color,
  accentColor: Color,
  gridColor: Color,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  Column(
    modifier =
      modifier
        .background(activeTheme.surface, RoundedCornerShape(12.dp))
        .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Canvas(
      modifier = Modifier.fillMaxWidth().height(148.dp)
    ) {
      val width = size.width
      val height = size.height
      val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
      listOf(0.25f, 0.5f, 0.75f, 1.0f).forEach { fraction ->
        val y = height * (1f - fraction)
        drawLine(
          color = gridColor.copy(alpha = 0.55f),
          start = Offset(0f, y),
          end = Offset(width, y),
          strokeWidth = 1.dp.toPx(),
          pathEffect = dashEffect,
        )
      }

      val count = providers.size.coerceAtLeast(1)
      val slotWidth = width / count
      val barWidth = (slotWidth * 0.52f).coerceIn(14.dp.toPx(), 48.dp.toPx())

      providers.forEachIndexed { index, provider ->
        val fraction = (provider.healthScore / 100f).coerceIn(0.06f, 1f)
        val barHeight = height * fraction
        val x = index * slotWidth + (slotWidth - barWidth) / 2f
        val y = height - barHeight
        val barColor =
          when {
            provider.healthScore >= 80 -> healthyColor
            provider.healthScore >= 60 -> accentColor
            provider.healthScore >= 35 -> warningColor
            else -> dangerColor
          }
        drawRoundRect(
          brush =
            Brush.verticalGradient(
              colors = listOf(barColor, barColor.copy(alpha = 0.65f)),
              startY = y,
              endY = height,
            ),
          topLeft = Offset(x, y),
          size = Size(barWidth, barHeight),
          cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
        )
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      providers.forEach { provider ->
        Column(
          modifier = Modifier.weight(1f),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = "${provider.healthScore}",
            style = ShellCodeTextStyles.codeSnippet,
            fontWeight = FontWeight.Bold,
            color = activeTheme.textPrimary,
            maxLines = 1,
          )
          Text(
            text = provider.displayName.substringBefore(' ').take(9),
            style = MaterialTheme.typography.labelSmall,
            color = activeTheme.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = provider.bestLatencyMs?.let { "${it}ms" } ?: "—",
            style = MaterialTheme.typography.labelSmall,
            color = activeTheme.textMuted,
            maxLines = 1,
          )
        }
      }
    }
  }
}

@Composable
internal fun UsageStackedBarGraph(
  providers: List<RankedProviderTelemetry>,
  healthyColor: Color,
  warningColor: Color,
  dangerColor: Color,
  gridColor: Color,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  val maxRequests = providers.maxOfOrNull { it.totalRequests }?.coerceAtLeast(1) ?: 1

  Column(
    modifier =
      modifier
        .background(activeTheme.surface, RoundedCornerShape(12.dp))
        .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Canvas(modifier = Modifier.fillMaxWidth().height(132.dp)) {
      val width = size.width
      val height = size.height
      drawLine(
        color = gridColor.copy(alpha = 0.6f),
        start = Offset(0f, height - 1.dp.toPx()),
        end = Offset(width, height - 1.dp.toPx()),
        strokeWidth = 1.dp.toPx(),
      )

      val count = providers.size.coerceAtLeast(1)
      val slotWidth = width / count
      val barWidth = (slotWidth * 0.48f).coerceIn(14.dp.toPx(), 44.dp.toPx())

      providers.forEachIndexed { index, provider ->
        val total = provider.totalRequests
        if (total <= 0) return@forEachIndexed
        val x = index * slotWidth + (slotWidth - barWidth) / 2f
        val okHeight = (provider.requestsSucceeded.toFloat() / maxRequests) * (height * 0.9f)
        val rateHeight = (provider.requestsRateLimited.toFloat() / maxRequests) * (height * 0.9f)
        val otherFailCount =
          (provider.requestsFailed - provider.requestsRateLimited).coerceAtLeast(0)
        val failHeight = (otherFailCount.toFloat() / maxRequests) * (height * 0.9f)

        var currentY = height
        if (okHeight > 0f) {
          currentY -= okHeight
          drawRect(
            color = healthyColor,
            topLeft = Offset(x, currentY),
            size = Size(barWidth, okHeight),
          )
        }
        if (rateHeight > 0f) {
          currentY -= rateHeight
          drawRect(
            color = warningColor,
            topLeft = Offset(x, currentY),
            size = Size(barWidth, rateHeight),
          )
        }
        if (failHeight > 0f) {
          currentY -= failHeight
          drawRect(
            color = dangerColor,
            topLeft = Offset(x, currentY),
            size = Size(barWidth, failHeight),
          )
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      providers.forEach { provider ->
        Column(
          modifier = Modifier.weight(1f),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = "${provider.totalRequests} req",
            style = ShellCodeTextStyles.codeSnippet,
            color = activeTheme.textPrimary,
            maxLines = 1,
          )
          Text(
            text = provider.displayName.substringBefore(' ').take(9),
            style = MaterialTheme.typography.labelSmall,
            color = activeTheme.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text = "${AiTelemetryAnalyzer.formatCompactTokens(provider.totalTokens)} tok",
            style = MaterialTheme.typography.labelSmall,
            color = activeTheme.textMuted,
            maxLines = 1,
          )
        }
      }
    }
  }
}

@Composable
internal fun EmptyChartPlaceholder(
  message: String,
  actionLabel: String,
  onAction: () -> Unit,
  testTag: String,
) {
  val activeTheme = ShellTheme.appTheme
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = activeTheme.surface,
    border = BorderStroke(1.dp, activeTheme.border),
    modifier = Modifier.fillMaxWidth().testTag(testTag),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(16.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = message,
        style = MaterialTheme.typography.bodySmall,
        color = activeTheme.textSecondary,
      )
      Button(
        onClick = onAction,
        modifier = Modifier.heightIn(min = 48.dp),
      ) {
        Text(actionLabel)
      }
    }
  }
}

@Composable
internal fun ChartLegendDot(color: Color, label: String) {
  val activeTheme = ShellTheme.appTheme
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(5.dp),
  ) {
    Box(
      modifier = Modifier.size(8.dp).clip(CircleShape).background(color),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = activeTheme.textSecondary,
    )
  }
}

@Composable
internal fun TelemetryLineChart(
  points: List<LatencyDataPoint>,
  lineColor: Color,
  gridColor: Color,
  dotCenterColor: Color,
  modifier: Modifier = Modifier,
) {
  val data = points.map { it.latencyMs }
  val maxVal = (data.maxOrNull() ?: 100L).toFloat()
  val minVal = (data.minOrNull() ?: 0L).toFloat()
  val range = (maxVal - minVal).coerceAtLeast(1f)

  Canvas(modifier = modifier) {
    val width = size.width
    val height = size.height
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

    listOf(0.2f, 0.5f, 0.8f).forEach { fraction ->
      val y = height * fraction
      drawLine(
        color = gridColor.copy(alpha = 0.5f),
        start = Offset(0f, y),
        end = Offset(width, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = dashEffect,
      )
    }

    val coordinates =
      if (data.size == 1) {
        listOf(Offset(width / 2f, height * 0.5f))
      } else {
        val stepX = width / (data.size - 1).coerceAtLeast(1)
        data.mapIndexed { index, value ->
          val x = index * stepX
          val y = height - ((value - minVal) / range) * (height * 0.76f) - (height * 0.12f)
          Offset(x, y)
        }
      }

    if (coordinates.size >= 2) {
      val path =
        Path().apply {
          moveTo(coordinates[0].x, coordinates[0].y)
          for (i in 1 until coordinates.size) {
            lineTo(coordinates[i].x, coordinates[i].y)
          }
        }
      val fillPath =
        Path().apply {
          moveTo(coordinates[0].x, height)
          lineTo(coordinates[0].x, coordinates[0].y)
          for (i in 1 until coordinates.size) {
            lineTo(coordinates[i].x, coordinates[i].y)
          }
          lineTo(coordinates.last().x, height)
          close()
        }

      drawPath(
        path = fillPath,
        brush =
          Brush.verticalGradient(
            colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.0f)),
            startY = 0f,
            endY = height,
          ),
      )

      drawPath(
        path = path,
        color = lineColor,
        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
      )
    }

    coordinates.forEach { pt ->
      drawCircle(
        color = dotCenterColor,
        radius = 4.5.dp.toPx(),
        center = pt,
      )
      drawCircle(
        color = lineColor,
        radius = 3.dp.toPx(),
        center = pt,
      )
    }
  }
}
