package com.shellpilot.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope

@Composable
fun ThemeBackdrop(
  scene: ThemeScene,
  modifier: Modifier = Modifier,
  theme: AppThemeSpec = ShellTheme.appTheme,
  lowNoise: Boolean = false,
) {
  val intensity = if (lowNoise) 0.42f else 1f
  val baseCanvas = theme.canvas

  Box(modifier = modifier.fillMaxSize().background(baseCanvas)) {
    if (scene != ThemeScene.SOLID) {
      Box(
        modifier =
          Modifier.fillMaxSize().drawWithCache {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
              return@drawWithCache onDrawBehind {}
            }
            val drawCommands: DrawScope.() -> Unit = buildSceneDrawLambda(scene, w, h, intensity)
            onDrawBehind(drawCommands)
          }
      )
    }
  }
}

private fun buildSceneDrawLambda(
  scene: ThemeScene,
  w: Float,
  h: Float,
  intensity: Float,
): DrawScope.() -> Unit =
  when (scene) {
    ThemeScene.SOLID -> ({})

    ThemeScene.NEBULA -> {
      val bgBrush =
        Brush.verticalGradient(
          colors =
            listOf(
              Color(0xFF090C16),
              Color(0xFF11162B).copy(alpha = 0.85f * intensity + 0.15f),
              Color(0xFF0A0D18),
            ),
        )
      val c1 = Offset(w * 0.25f, h * 0.24f)
      val r1 = w * 0.72f
      val glow1 =
        Brush.radialGradient(
          colors =
            listOf(
              Color(0xFF6366F1).copy(alpha = 0.28f * intensity),
              Color(0xFF4338CA).copy(alpha = 0.08f * intensity),
              Color.Transparent,
            ),
          center = c1,
          radius = r1,
        )
      val c2 = Offset(w * 0.80f, h * 0.62f)
      val r2 = w * 0.65f
      val glow2 =
        Brush.radialGradient(
          colors =
            listOf(
              Color(0xFF38BDF8).copy(alpha = 0.20f * intensity),
              Color(0xFF8B5CF6).copy(alpha = 0.10f * intensity),
              Color.Transparent,
            ),
          center = c2,
          radius = r2,
        )
      val starColor = Color(0xFFE2E8F0).copy(alpha = 0.55f * intensity)
      val stars =
        listOf(
          Triple(w * 0.14f, h * 0.12f, 1.8f),
          Triple(w * 0.32f, h * 0.08f, 1.3f),
          Triple(w * 0.58f, h * 0.16f, 2.0f),
          Triple(w * 0.84f, h * 0.11f, 1.5f),
          Triple(w * 0.72f, h * 0.30f, 1.4f),
          Triple(w * 0.19f, h * 0.44f, 1.5f),
          Triple(w * 0.46f, h * 0.38f, 1.1f),
          Triple(w * 0.88f, h * 0.48f, 1.7f),
          Triple(w * 0.26f, h * 0.74f, 1.4f),
          Triple(w * 0.65f, h * 0.82f, 1.6f),
        )
      val drawBlock: DrawScope.() -> Unit = {
        drawRect(brush = bgBrush)
        drawCircle(brush = glow1, radius = r1, center = c1)
        drawCircle(brush = glow2, radius = r2, center = c2)
        stars.forEach { (sx, sy, r) ->
          drawCircle(color = starColor, radius = r, center = Offset(sx, sy))
        }
      }
      drawBlock
    }

    ThemeScene.MOONLIT_LAKE -> {
      val bgBrush =
        Brush.verticalGradient(
          colors = listOf(Color(0xFF061019), Color(0xFF0D2235), Color(0xFF08141F)),
        )
      val moonCenter = Offset(w * 0.74f, h * 0.22f)
      val moonGlowRadius = w * 0.38f
      val moonGlow =
        Brush.radialGradient(
          colors = listOf(Color(0xFF7DD3FC).copy(alpha = 0.34f * intensity), Color.Transparent),
          center = moonCenter,
          radius = moonGlowRadius,
        )
      val moonDiscColor = Color(0xFFE0F2FE).copy(alpha = 0.75f * intensity)
      val moonDiscRadius = (w * 0.06f).coerceIn(8f, 26f)
      val ridge =
        Path().apply {
          moveTo(0f, h * 0.64f)
          lineTo(w * 0.22f, h * 0.49f)
          lineTo(w * 0.44f, h * 0.58f)
          lineTo(w * 0.68f, h * 0.45f)
          lineTo(w, h * 0.60f)
          lineTo(w, h * 0.68f)
          lineTo(0f, h * 0.68f)
          close()
        }
      val ridgeColor = Color(0xFF0B1C2B).copy(alpha = 0.85f * intensity + 0.15f)
      val lakeBrush =
        Brush.verticalGradient(
          colors = listOf(Color(0xFF0C2233).copy(alpha = 0.85f), Color(0xFF061019)),
          startY = h * 0.66f,
          endY = h,
        )
      val lakeTopLeft = Offset(0f, h * 0.66f)
      val lakeSize = Size(w, h * 0.34f)
      val ripples =
        listOf(0.71f, 0.76f, 0.81f, 0.87f).mapIndexed { idx, ry ->
          val halfSpan = w * (0.14f - idx * 0.02f)
          Triple(
            Color(0xFF7DD3FC).copy(alpha = (0.35f - idx * 0.06f) * intensity),
            Offset(w * 0.74f - halfSpan, h * ry),
            Offset(w * 0.74f + halfSpan, h * ry),
          )
        }
      val drawBlock: DrawScope.() -> Unit = {
        drawRect(brush = bgBrush)
        drawCircle(brush = moonGlow, radius = moonGlowRadius, center = moonCenter)
        drawCircle(color = moonDiscColor, radius = moonDiscRadius, center = moonCenter)
        drawPath(ridge, color = ridgeColor)
        drawRect(brush = lakeBrush, topLeft = lakeTopLeft, size = lakeSize)
        ripples.forEach { (col, start, end) ->
          drawLine(color = col, start = start, end = end, strokeWidth = 2f)
        }
      }
      drawBlock
    }

    ThemeScene.FIREFLY_FOREST -> {
      val bgBrush =
        Brush.verticalGradient(
          colors = listOf(Color(0xFF07120D), Color(0xFF0F271B), Color(0xFF08140F)),
        )
      val canopyCenter = Offset(w * 0.5f, h * 0.38f)
      val canopyRadius = w * 0.65f
      val canopyGlow =
        Brush.radialGradient(
          colors = listOf(Color(0xFF22C55E).copy(alpha = 0.18f * intensity), Color.Transparent),
          center = canopyCenter,
          radius = canopyRadius,
        )
      val treeline =
        Path().apply {
          moveTo(0f, h)
          lineTo(0f, h * 0.68f)
          lineTo(w * 0.10f, h * 0.55f)
          lineTo(w * 0.20f, h * 0.68f)
          lineTo(w * 0.34f, h * 0.50f)
          lineTo(w * 0.48f, h * 0.67f)
          lineTo(w * 0.62f, h * 0.54f)
          lineTo(w * 0.77f, h * 0.66f)
          lineTo(w * 0.90f, h * 0.51f)
          lineTo(w, h * 0.65f)
          lineTo(w, h)
          close()
        }
      val treelineColor = Color(0xFF081710).copy(alpha = 0.9f)
      val haloColor = Color(0xFFFDE047).copy(alpha = 0.18f * intensity)
      val dotColor = Color(0xFFFEF08A).copy(alpha = 0.75f * intensity)
      val fireflies =
        listOf(
          Triple(0.18f, 0.42f, 3.2f),
          Triple(0.37f, 0.28f, 2.5f),
          Triple(0.54f, 0.48f, 3.6f),
          Triple(0.71f, 0.34f, 2.8f),
          Triple(0.84f, 0.56f, 3.1f),
          Triple(0.28f, 0.64f, 2.4f),
          Triple(0.62f, 0.72f, 2.8f),
        ).map { (fx, fy, r) -> Offset(w * fx, h * fy) to r }
      val drawBlock: DrawScope.() -> Unit = {
        drawRect(brush = bgBrush)
        drawCircle(brush = canopyGlow, radius = canopyRadius, center = canopyCenter)
        drawPath(treeline, color = treelineColor)
        fireflies.forEach { (center, r) ->
          drawCircle(color = haloColor, radius = r * 4.2f, center = center)
          drawCircle(color = dotColor, radius = r, center = center)
        }
      }
      drawBlock
    }

    ThemeScene.EMBER_PEAKS -> {
      val bgBrush =
        Brush.verticalGradient(
          colors = listOf(Color(0xFF13090B), Color(0xFF281216), Color(0xFF160B0C)),
        )
      val glowCenter = Offset(w * 0.5f, h * 0.56f)
      val glowRadius = w * 0.68f
      val emberGlow =
        Brush.radialGradient(
          colors =
            listOf(
              Color(0xFFFB923C).copy(alpha = 0.30f * intensity),
              Color(0xFFE11D48).copy(alpha = 0.14f * intensity),
              Color.Transparent,
            ),
          center = glowCenter,
          radius = glowRadius,
        )
      val farPeaks =
        Path().apply {
          moveTo(0f, h)
          lineTo(0f, h * 0.64f)
          lineTo(w * 0.20f, h * 0.48f)
          lineTo(w * 0.42f, h * 0.62f)
          lineTo(w * 0.64f, h * 0.43f)
          lineTo(w * 0.85f, h * 0.58f)
          lineTo(w, h * 0.50f)
          lineTo(w, h)
          close()
        }
      val farColor = Color(0xFF1F0E11).copy(alpha = 0.92f)
      val nearPeaks =
        Path().apply {
          moveTo(0f, h)
          lineTo(0f, h * 0.74f)
          lineTo(w * 0.28f, h * 0.61f)
          lineTo(w * 0.55f, h * 0.75f)
          lineTo(w * 0.80f, h * 0.64f)
          lineTo(w, h * 0.72f)
          lineTo(w, h)
          close()
        }
      val sparkColor = Color(0xFFFDBA74).copy(alpha = 0.65f * intensity)
      val sparks =
        listOf(
          Offset(w * 0.25f, h * 0.38f),
          Offset(w * 0.48f, h * 0.30f),
          Offset(w * 0.68f, h * 0.35f),
          Offset(w * 0.38f, h * 0.52f),
          Offset(w * 0.78f, h * 0.48f),
        )
      val drawBlock: DrawScope.() -> Unit = {
        drawRect(brush = bgBrush)
        drawCircle(brush = emberGlow, radius = glowRadius, center = glowCenter)
        drawPath(farPeaks, color = farColor)
        drawPath(nearPeaks, color = Color(0xFF12080A))
        sparks.forEach { spark ->
          drawCircle(color = sparkColor, radius = 2.2f, center = spark)
        }
      }
      drawBlock
    }

    ThemeScene.MOUNTAIN_MIST -> {
      val bgBrush =
        Brush.verticalGradient(
          colors = listOf(Color(0xFFE6EFF8), Color(0xFFDCE7F3), Color(0xFFEDF3F8)),
        )
      val sunCenter = Offset(w * 0.72f, h * 0.22f)
      val sunRadius = w * 0.45f
      val sunGlow =
        Brush.radialGradient(
          colors = listOf(Color(0xFFFFFFFF).copy(alpha = 0.75f * intensity), Color.Transparent),
          center = sunCenter,
          radius = sunRadius,
        )
      val distantRidge =
        Path().apply {
          moveTo(0f, h)
          lineTo(0f, h * 0.58f)
          lineTo(w * 0.28f, h * 0.42f)
          lineTo(w * 0.54f, h * 0.54f)
          lineTo(w * 0.78f, h * 0.39f)
          lineTo(w, h * 0.52f)
          lineTo(w, h)
          close()
        }
      val distantColor = Color(0xFF94A3B8).copy(alpha = 0.30f * intensity)
      val frontRidge =
        Path().apply {
          moveTo(0f, h)
          lineTo(0f, h * 0.70f)
          lineTo(w * 0.36f, h * 0.58f)
          lineTo(w * 0.68f, h * 0.68f)
          lineTo(w, h * 0.60f)
          lineTo(w, h)
          close()
        }
      val frontColor = Color(0xFF64748B).copy(alpha = 0.24f * intensity)
      val mistBrush =
        Brush.verticalGradient(
          colors =
            listOf(
              Color.Transparent,
              Color.White.copy(alpha = 0.55f * intensity),
              Color.Transparent,
            ),
          startY = h * 0.55f,
          endY = h * 0.85f,
        )
      val mistTopLeft = Offset(0f, h * 0.55f)
      val mistSize = Size(w, h * 0.30f)
      val drawBlock: DrawScope.() -> Unit = {
        drawRect(brush = bgBrush)
        drawCircle(brush = sunGlow, radius = sunRadius, center = sunCenter)
        drawPath(distantRidge, color = distantColor)
        drawPath(frontRidge, color = frontColor)
        drawRect(brush = mistBrush, topLeft = mistTopLeft, size = mistSize)
      }
      drawBlock
    }
  }
