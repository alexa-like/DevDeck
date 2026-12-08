package com.shellpilot.app.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path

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
      Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        when (scene) {
          ThemeScene.SOLID -> Unit

          ThemeScene.NEBULA -> {
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color(0xFF090C16),
                      Color(0xFF11162B).copy(alpha = 0.85f * intensity + 0.15f),
                      Color(0xFF0A0D18),
                    ),
                ),
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color(0xFF6366F1).copy(alpha = 0.28f * intensity),
                      Color(0xFF4338CA).copy(alpha = 0.08f * intensity),
                      Color.Transparent,
                    ),
                  center = Offset(w * 0.25f, h * 0.24f),
                  radius = w * 0.72f,
                ),
              radius = w * 0.72f,
              center = Offset(w * 0.25f, h * 0.24f),
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color(0xFF38BDF8).copy(alpha = 0.20f * intensity),
                      Color(0xFF8B5CF6).copy(alpha = 0.10f * intensity),
                      Color.Transparent,
                    ),
                  center = Offset(w * 0.80f, h * 0.62f),
                  radius = w * 0.65f,
                ),
              radius = w * 0.65f,
              center = Offset(w * 0.80f, h * 0.62f),
            )
            val stars =
              listOf(
                Triple(0.14f, 0.12f, 1.8f),
                Triple(0.32f, 0.08f, 1.3f),
                Triple(0.58f, 0.16f, 2.0f),
                Triple(0.84f, 0.11f, 1.5f),
                Triple(0.72f, 0.30f, 1.4f),
                Triple(0.19f, 0.44f, 1.5f),
                Triple(0.46f, 0.38f, 1.1f),
                Triple(0.88f, 0.48f, 1.7f),
                Triple(0.26f, 0.74f, 1.4f),
                Triple(0.65f, 0.82f, 1.6f),
              )
            stars.forEach { (sx, sy, r) ->
              drawCircle(
                color = Color(0xFFE2E8F0).copy(alpha = 0.55f * intensity),
                radius = r,
                center = Offset(w * sx, h * sy),
              )
            }
          }

          ThemeScene.MOONLIT_LAKE -> {
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color(0xFF061019),
                      Color(0xFF0D2235),
                      Color(0xFF08141F),
                    ),
                ),
            )
            // Moon glow & disc
            val moonCenter = Offset(w * 0.74f, h * 0.22f)
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color(0xFF7DD3FC).copy(alpha = 0.34f * intensity),
                      Color.Transparent,
                    ),
                  center = moonCenter,
                  radius = w * 0.38f,
                ),
              radius = w * 0.38f,
              center = moonCenter,
            )
            drawCircle(
              color = Color(0xFFE0F2FE).copy(alpha = 0.75f * intensity),
              radius = (w * 0.06f).coerceIn(8f, 26f),
              center = moonCenter,
            )
            // Mountain silhouette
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
            drawPath(ridge, color = Color(0xFF0B1C2B).copy(alpha = 0.85f * intensity + 0.15f))
            // Lake water & ripples
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color(0xFF0C2233).copy(alpha = 0.85f),
                      Color(0xFF061019),
                    ),
                  startY = h * 0.66f,
                  endY = h,
                ),
              topLeft = Offset(0f, h * 0.66f),
              size = Size(w, h * 0.34f),
            )
            listOf(0.71f, 0.76f, 0.81f, 0.87f).forEachIndexed { idx, ry ->
              val halfSpan = w * (0.14f - idx * 0.02f)
              drawLine(
                color = Color(0xFF7DD3FC).copy(alpha = (0.35f - idx * 0.06f) * intensity),
                start = Offset(w * 0.74f - halfSpan, h * ry),
                end = Offset(w * 0.74f + halfSpan, h * ry),
                strokeWidth = 2f,
              )
            }
          }

          ThemeScene.FIREFLY_FOREST -> {
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color(0xFF07120D),
                      Color(0xFF0F271B),
                      Color(0xFF08140F),
                    ),
                ),
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color(0xFF22C55E).copy(alpha = 0.18f * intensity),
                      Color.Transparent,
                    ),
                  center = Offset(w * 0.5f, h * 0.38f),
                  radius = w * 0.65f,
                ),
              radius = w * 0.65f,
              center = Offset(w * 0.5f, h * 0.38f),
            )
            // Canopy & tree silhouettes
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
            drawPath(treeline, color = Color(0xFF081710).copy(alpha = 0.9f))
            // Fireflies
            val fireflies =
              listOf(
                Triple(0.18f, 0.42f, 3.2f),
                Triple(0.37f, 0.28f, 2.5f),
                Triple(0.54f, 0.48f, 3.6f),
                Triple(0.71f, 0.34f, 2.8f),
                Triple(0.84f, 0.56f, 3.1f),
                Triple(0.28f, 0.64f, 2.4f),
                Triple(0.62f, 0.72f, 2.8f),
              )
            fireflies.forEach { (fx, fy, r) ->
              val center = Offset(w * fx, h * fy)
              drawCircle(
                color = Color(0xFFFDE047).copy(alpha = 0.18f * intensity),
                radius = r * 4.2f,
                center = center,
              )
              drawCircle(
                color = Color(0xFFFEF08A).copy(alpha = 0.75f * intensity),
                radius = r,
                center = center,
              )
            }
          }

          ThemeScene.EMBER_PEAKS -> {
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color(0xFF13090B),
                      Color(0xFF281216),
                      Color(0xFF160B0C),
                    ),
                ),
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color(0xFFFB923C).copy(alpha = 0.30f * intensity),
                      Color(0xFFE11D48).copy(alpha = 0.14f * intensity),
                      Color.Transparent,
                    ),
                  center = Offset(w * 0.5f, h * 0.56f),
                  radius = w * 0.68f,
                ),
              radius = w * 0.68f,
              center = Offset(w * 0.5f, h * 0.56f),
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
            drawPath(farPeaks, color = Color(0xFF1F0E11).copy(alpha = 0.92f))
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
            drawPath(nearPeaks, color = Color(0xFF12080A))
            listOf(
              Offset(w * 0.25f, h * 0.38f),
              Offset(w * 0.48f, h * 0.30f),
              Offset(w * 0.68f, h * 0.35f),
              Offset(w * 0.38f, h * 0.52f),
              Offset(w * 0.78f, h * 0.48f),
            ).forEach { spark ->
              drawCircle(
                color = Color(0xFFFDBA74).copy(alpha = 0.65f * intensity),
                radius = 2.2f,
                center = spark,
              )
            }
          }

          ThemeScene.MOUNTAIN_MIST -> {
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color(0xFFE6EFF8),
                      Color(0xFFDCE7F3),
                      Color(0xFFEDF3F8),
                    ),
                ),
            )
            drawCircle(
              brush =
                Brush.radialGradient(
                  colors =
                    listOf(
                      Color(0xFFFFFFFF).copy(alpha = 0.75f * intensity),
                      Color.Transparent,
                    ),
                  center = Offset(w * 0.72f, h * 0.22f),
                  radius = w * 0.45f,
                ),
              radius = w * 0.45f,
              center = Offset(w * 0.72f, h * 0.22f),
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
            drawPath(distantRidge, color = Color(0xFF94A3B8).copy(alpha = 0.30f * intensity))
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
            drawPath(frontRidge, color = Color(0xFF64748B).copy(alpha = 0.24f * intensity))
            // Soft mist bands
            drawRect(
              brush =
                Brush.verticalGradient(
                  colors =
                    listOf(
                      Color.Transparent,
                      Color.White.copy(alpha = 0.55f * intensity),
                      Color.Transparent,
                    ),
                  startY = h * 0.55f,
                  endY = h * 0.85f,
                ),
              topLeft = Offset(0f, h * 0.55f),
              size = Size(w, h * 0.30f),
            )
          }
        }
      }
    }
  }
}
