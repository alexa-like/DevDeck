package com.shellpilot.app.presentation.shell.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.presentation.shell.MainUiEvent
import com.shellpilot.app.presentation.shell.MainUiState
import com.shellpilot.app.ui.theme.ShellTheme

@Composable
fun AnimatedAgentIndicator(
  loopState: AgentLoopState,
  modifier: Modifier = Modifier,
) {
  val isRunning =
    loopState is AgentLoopState.Thinking ||
      loopState is AgentLoopState.ExecutingTool ||
      loopState is AgentLoopState.Observing

  val pulseAnim = remember { Animatable(1f) }
  LaunchedEffect(isRunning) {
    if (isRunning) {
      pulseAnim.animateTo(
        targetValue = 1.35f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
          ),
      )
    } else {
      pulseAnim.snapTo(1f)
    }
  }

  val activeTheme = ShellTheme.appTheme
  val (dotColor, label) =
    when (loopState) {
      is AgentLoopState.Idle -> activeTheme.textSecondary to "Idle"
      is AgentLoopState.Thinking -> Color(0xFF3B82F6) to "Thinking..."
      is AgentLoopState.ExecutingTool -> Color(0xFF10B981) to "Executing Tool..."
      is AgentLoopState.Observing -> Color(0xFF8B5CF6) to "Observing..."
      is AgentLoopState.AwaitingApproval,
      is AgentLoopState.AwaitingConnectorApproval -> Color(0xFFF59E0B) to "Awaiting Approval"
      is AgentLoopState.Completed -> Color(0xFF22C55E) to "Completed"
      is AgentLoopState.Aborted -> Color(0xFF64748B) to "Aborted"
      is AgentLoopState.Error -> activeTheme.danger to "Error"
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
      )
    }
  }
}

@Composable
fun AgentMetricsDashboardScreen(
  uiState: MainUiState,
  onEvent: (MainUiEvent) -> Unit,
  onBack: () -> Unit,
) {
  val activeTheme = ShellTheme.appTheme
  val latencies = listOf(320L, 240L, 410L, 190L, 380L, 290L, 450L, 310L)
  val tokenCounts = listOf(420, 580, 710, 390, 890, 620, 1050, 840)

  Column(
    modifier =
      Modifier.fillMaxSize()
        .background(activeTheme.canvas)
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(16.dp)
        .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("dashboard_back_button")) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
            contentDescription = "Back",
            tint = activeTheme.textPrimary,
          )
        }
        Text(
          text = "Agent SDK & Latency Dashboard",
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
          color = activeTheme.textPrimary,
        )
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      MetricCard(
        title = "Active Engine",
        value = "Claude SDK",
        subtitle = "ARM64 PRoot Bridge",
        icon = Icons.Outlined.AutoAwesome,
        modifier = Modifier.weight(1f),
      )
      MetricCard(
        title = "Avg Turn Latency",
        value = "315 ms",
        subtitle = "Fast Stream",
        icon = Icons.Outlined.Build,
        modifier = Modifier.weight(1f),
      )
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      MetricCard(
        title = "Token Throughput",
        value = "680 tok/s",
        subtitle = "Optimized Context",
        icon = Icons.Outlined.Star,
        modifier = Modifier.weight(1f),
      )
      MetricCard(
        title = "Tool Success Rate",
        value = "98.4%",
        subtitle = "HITL Protected",
        icon = Icons.Outlined.Settings,
        modifier = Modifier.weight(1f),
      )
    }

    Card(
      shape = RoundedCornerShape(16.dp),
      colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
      elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = "Turn Latency Trend (ms)",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = activeTheme.textPrimary,
        )
        Text(
          text = "Historical execution duration across recent agent turns",
          style = MaterialTheme.typography.bodySmall,
          color = activeTheme.textSecondary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(180.dp)
              .background(activeTheme.surface, RoundedCornerShape(12.dp))
              .padding(12.dp)
        ) {
          RechartsStyleLineChart(
            data = latencies,
            lineColor = Color(0xFF3B82F6),
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }

    Card(
      shape = RoundedCornerShape(16.dp),
      colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
      elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text(
          text = "Token Consumption per Turn",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold,
          color = activeTheme.textPrimary,
        )
        Text(
          text = "Input and output token volume per SDK execution step",
          style = MaterialTheme.typography.bodySmall,
          color = activeTheme.textSecondary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(180.dp)
              .background(activeTheme.surface, RoundedCornerShape(12.dp))
              .padding(12.dp)
        ) {
          RechartsStyleBarChart(
            data = tokenCounts,
            barColor = Color(0xFF10B981),
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }
  }
}

@Composable
private fun MetricCard(
  title: String,
  value: String,
  subtitle: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  modifier: Modifier = Modifier,
) {
  val activeTheme = ShellTheme.appTheme
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = activeTheme.surfaceSolid),
    modifier = modifier,
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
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
        )
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = Color(0xFF3B82F6),
          modifier = Modifier.size(18.dp),
        )
      }
      Text(
        text = value,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = activeTheme.textPrimary,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        fontSize = 11.sp,
        color = activeTheme.textSecondary,
      )
    }
  }
}

@Composable
private fun RechartsStyleLineChart(
  data: List<Long>,
  lineColor: Color,
  modifier: Modifier = Modifier,
) {
  val maxVal = (data.maxOrNull() ?: 500L).toFloat()
  val minVal = (data.minOrNull() ?: 100L).toFloat()
  val range = (maxVal - minVal).coerceAtLeast(1f)

  Canvas(modifier = modifier) {
    val width = size.width
    val height = size.height
    val stepX = width / (data.size - 1).coerceAtLeast(1)

    val points =
      data.mapIndexed { index, value ->
        val x = index * stepX
        val y = height - ((value - minVal) / range) * (height * 0.8f) - (height * 0.1f)
        Offset(x, y)
      }

    val path = Path().apply {
      if (points.isNotEmpty()) {
        moveTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
          lineTo(points[i].x, points[i].y)
        }
      }
    }

    val fillPath = Path().apply {
      if (points.isNotEmpty()) {
        moveTo(points[0].x, height)
        lineTo(points[0].x, points[0].y)
        for (i in 1 until points.size) {
          lineTo(points[i].x, points[i].y)
        }
        lineTo(points.last().x, height)
        close()
      }
    }

    drawPath(
      path = fillPath,
      brush = Brush.verticalGradient(
        colors = listOf(lineColor.copy(alpha = 0.3f), lineColor.copy(alpha = 0.0f)),
        startY = 0f,
        endY = height,
      ),
    )

    drawPath(
      path = path,
      color = lineColor,
      style = Stroke(width = 3.dp.toPx()),
    )

    points.forEach { pt ->
      drawCircle(
        color = Color.White,
        radius = 4.dp.toPx(),
        center = pt,
      )
      drawCircle(
        color = lineColor,
        radius = 2.5.dp.toPx(),
        center = pt,
      )
    }
  }
}

@Composable
private fun RechartsStyleBarChart(
  data: List<Int>,
  barColor: Color,
  modifier: Modifier = Modifier,
) {
  val maxVal = (data.maxOrNull() ?: 1000).toFloat()

  Canvas(modifier = modifier) {
    val width = size.width
    val height = size.height
    val barWidth = (width / (data.size * 1.5f)).coerceAtLeast(4f)
    val spacing = (width - (barWidth * data.size)) / (data.size + 1).coerceAtLeast(1)

    data.forEachIndexed { index, value ->
      val barHeight = (value / maxVal) * (height * 0.85f)
      val x = spacing + index * (barWidth + spacing)
      val y = height - barHeight

      drawRect(
        color = barColor.copy(alpha = 0.85f),
        topLeft = Offset(x, y),
        size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
      )
    }
  }
}
