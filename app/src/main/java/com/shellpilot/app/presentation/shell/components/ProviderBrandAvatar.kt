package com.shellpilot.app.presentation.shell.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-contrast, offline-safe vector/Canvas brand emblems so users immediately recognize
 * each AI provider in List view, Grid view, and the Provider Detail header.
 */
@Composable
fun ProviderBrandAvatar(
  providerId: String,
  displayName: String,
  size: Dp = 40.dp,
  modifier: Modifier = Modifier,
) {
  val style = resolveBrandStyle(providerId)

  Surface(
    shape = RoundedCornerShape(10.dp),
    color = style.containerColor,
    border = BorderStroke(1.dp, style.borderColor),
    tonalElevation = 0.dp,
    shadowElevation = 0.dp,
    modifier = modifier.size(size),
  ) {
    Box(
      modifier = Modifier.fillMaxSize().padding(size * 0.2f),
      contentAlignment = Alignment.Center,
    ) {
      when (providerId) {
        "openai" -> Canvas(modifier = Modifier.fillMaxSize()) { drawOpenAiMark(style.glyphColor) }
        "anthropic" -> Canvas(modifier = Modifier.fillMaxSize()) { drawAnthropicMark(style.glyphColor) }
        "google" -> Canvas(modifier = Modifier.fillMaxSize()) { drawGeminiSparkle() }
        "groq" -> Canvas(modifier = Modifier.fillMaxSize()) { drawGroqBoltMark(style.glyphColor) }
        "openrouter" -> Canvas(modifier = Modifier.fillMaxSize()) { drawOpenRouterMark(style.glyphColor) }
        "mistral" -> Canvas(modifier = Modifier.fillMaxSize()) { drawMistralBarsMark() }
        "deepseek" -> Canvas(modifier = Modifier.fillMaxSize()) { drawDeepSeekMark(style.glyphColor) }
        "cohere" -> Canvas(modifier = Modifier.fillMaxSize()) { drawCohereMark(style.glyphColor) }
        "perplexity" -> Canvas(modifier = Modifier.fillMaxSize()) { drawPerplexityMark(style.glyphColor) }
        "together" -> Canvas(modifier = Modifier.fillMaxSize()) { drawTogetherMark(style.glyphColor) }
        "pollinations" -> Canvas(modifier = Modifier.fillMaxSize()) { drawPollinationsMark(style.glyphColor) }
        "kilo-gateway-free" -> Canvas(modifier = Modifier.fillMaxSize()) { drawKiloMark(style.glyphColor) }
        "ai-horde" -> Canvas(modifier = Modifier.fillMaxSize()) { drawAiHordeMark(style.glyphColor) }
        "cli-opencode" -> Canvas(modifier = Modifier.fillMaxSize()) { drawCliTerminalMark(style.glyphColor) }
        "cli-kilo" -> Canvas(modifier = Modifier.fillMaxSize()) { drawKiloMark(style.glyphColor) }
        "cli-claude" -> Canvas(modifier = Modifier.fillMaxSize()) { drawAnthropicMark(style.glyphColor) }
        "cli-antigravity" -> Canvas(modifier = Modifier.fillMaxSize()) { drawGeminiSparkle() }
        "cli-codex" -> Canvas(modifier = Modifier.fillMaxSize()) { drawOpenAiMark(style.glyphColor) }
        "cli-deepseek" -> Canvas(modifier = Modifier.fillMaxSize()) { drawDeepSeekMark(style.glyphColor) }
        "cli-aider" -> Canvas(modifier = Modifier.fillMaxSize()) { drawCliTerminalMark(style.glyphColor) }
        else -> {
          val initials =
            displayName
              .trim()
              .split(Regex("\\s+"))
              .filter { it.isNotEmpty() }
              .take(2)
              .joinToString("") { it.first().uppercaseChar().toString() }
              .ifEmpty { "AI" }
          Text(
            text = initials,
            style =
              MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = if (size >= 40.dp) 13.sp else 11.sp,
              ),
            color = style.glyphColor,
          )
        }
      }
    }
  }
}

private data class BrandVisualStyle(
  val containerColor: Color,
  val borderColor: Color,
  val glyphColor: Color,
)

private fun resolveBrandStyle(providerId: String): BrandVisualStyle =
  when (providerId) {
    "openai" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0E7C66),
        borderColor = Color(0xFF19A98C),
        glyphColor = Color.White,
      )
    "anthropic" ->
      BrandVisualStyle(
        containerColor = Color(0xFFCC6848),
        borderColor = Color(0xFFE48667),
        glyphColor = Color(0xFFFFF8F3),
      )
    "google" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1D3557),
        borderColor = Color(0xFF4F8FF7),
        glyphColor = Color(0xFF93C5FD),
      )
    "groq" ->
      BrandVisualStyle(
        containerColor = Color(0xFFD84326),
        borderColor = Color(0xFFF96B4F),
        glyphColor = Color.White,
      )
    "openrouter" ->
      BrandVisualStyle(
        containerColor = Color(0xFF4F46E5),
        borderColor = Color(0xFF818CF8),
        glyphColor = Color.White,
      )
    "zai" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1D4ED8),
        borderColor = Color(0xFF60A5FA),
        glyphColor = Color.White,
      )
    "nvidia-nim" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1A3A16),
        borderColor = Color(0xFF76B900),
        glyphColor = Color(0xFFB9F6CA),
      )
    "github-models" ->
      BrandVisualStyle(
        containerColor = Color(0xFF161B22),
        borderColor = Color(0xFF8B949E),
        glyphColor = Color.White,
      )
    "cerebras" ->
      BrandVisualStyle(
        containerColor = Color(0xFF4A1D96),
        borderColor = Color(0xFFA78BFA),
        glyphColor = Color.White,
      )
    "huggingface" ->
      BrandVisualStyle(
        containerColor = Color(0xFF713F12),
        borderColor = Color(0xFFFACC15),
        glyphColor = Color(0xFFFEF08A),
      )
    "scaleway" ->
      BrandVisualStyle(
        containerColor = Color(0xFF3B0764),
        borderColor = Color(0xFFC084FC),
        glyphColor = Color.White,
      )
    "siliconflow" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0F172A),
        borderColor = Color(0xFF38BDF8),
        glyphColor = Color(0xFFBAE6FD),
      )
    "modelscope" ->
      BrandVisualStyle(
        containerColor = Color(0xFF312E81),
        borderColor = Color(0xFF818CF8),
        glyphColor = Color(0xFFE0E7FF),
      )
    "mistral" ->
      BrandVisualStyle(
        containerColor = Color(0xFF231F20),
        borderColor = Color(0xFFFA520F),
        glyphColor = Color(0xFFFA520F),
      )
    "deepseek" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1E40AF),
        borderColor = Color(0xFF60A5FA),
        glyphColor = Color(0xFFEFF6FF),
      )
    "cohere" ->
      BrandVisualStyle(
        containerColor = Color(0xFF2D4F43),
        borderColor = Color(0xFF5FA38A),
        glyphColor = Color(0xFFD9F99D),
      )
    "perplexity" ->
      BrandVisualStyle(
        containerColor = Color(0xFF115E67),
        borderColor = Color(0xFF22B8CF),
        glyphColor = Color(0xFFA5F3FC),
      )
    "together" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0F4C81),
        borderColor = Color(0xFF38BDF8),
        glyphColor = Color.White,
      )
    "pollinations" ->
      BrandVisualStyle(
        containerColor = Color(0xFF14532D),
        borderColor = Color(0xFF4ADE80),
        glyphColor = Color(0xFFDCFCE7),
      )
    "kilo-gateway-free" ->
      BrandVisualStyle(
        containerColor = Color(0xFF3B0764),
        borderColor = Color(0xFFC084FC),
        glyphColor = Color(0xFFF3E8FF),
      )
    "ai-horde" ->
      BrandVisualStyle(
        containerColor = Color(0xFF7C2D12),
        borderColor = Color(0xFFFB923C),
        glyphColor = Color(0xFFFFEDD5),
      )
    "cli-opencode" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0F172A),
        borderColor = Color(0xFF38BDF8),
        glyphColor = Color(0xFF7DD3FC),
      )
    "cli-kilo" ->
      BrandVisualStyle(
        containerColor = Color(0xFF2E1065),
        borderColor = Color(0xFFA855F7),
        glyphColor = Color(0xFFF3E8FF),
      )
    "cli-claude" ->
      BrandVisualStyle(
        containerColor = Color(0xFFCC6848),
        borderColor = Color(0xFFE48667),
        glyphColor = Color(0xFFFFF8F3),
      )
    "cli-antigravity" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1D3557),
        borderColor = Color(0xFF4F8FF7),
        glyphColor = Color(0xFF93C5FD),
      )
    "cli-codex" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0E7C66),
        borderColor = Color(0xFF19A98C),
        glyphColor = Color.White,
      )
    "cli-deepseek" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1E40AF),
        borderColor = Color(0xFF60A5FA),
        glyphColor = Color(0xFFEFF6FF),
      )
    "cli-aider" ->
      BrandVisualStyle(
        containerColor = Color(0xFF4A1D96),
        borderColor = Color(0xFFA78BFA),
        glyphColor = Color(0xFFE9D5FF),
      )
    "orcarouter" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0C4A6E),
        borderColor = Color(0xFF38BDF8),
        glyphColor = Color(0xFFE0F2FE),
      )
    "sambanova" ->
      BrandVisualStyle(
        containerColor = Color(0xFF4C1D95),
        borderColor = Color(0xFFC084FC),
        glyphColor = Color.White,
      )
    "zhipu-bigmodel" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1E3A8A),
        borderColor = Color(0xFF60A5FA),
        glyphColor = Color(0xFFDBEAFE),
      )
    "ovhcloud" ->
      BrandVisualStyle(
        containerColor = Color(0xFF000E9C),
        borderColor = Color(0xFF3B82F6),
        glyphColor = Color.White,
      )
    "opencode-zen" ->
      BrandVisualStyle(
        containerColor = Color(0xFF111827),
        borderColor = Color(0xFF34D399),
        glyphColor = Color(0xFFA7F3D0),
      )
    "voidai" ->
      BrandVisualStyle(
        containerColor = Color(0xFF18181B),
        borderColor = Color(0xFFA1A1AA),
        glyphColor = Color(0xFFF4F4F5),
      )
    "arcee" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0F766E),
        borderColor = Color(0xFF2DD4BF),
        glyphColor = Color(0xFFCCFBF1),
      )
    "iflow" ->
      BrandVisualStyle(
        containerColor = Color(0xFF064E3B),
        borderColor = Color(0xFF34D399),
        glyphColor = Color.White,
      )
    "cloudflare" ->
      BrandVisualStyle(
        containerColor = Color(0xFF7C2D12),
        borderColor = Color(0xFFF38020),
        glyphColor = Color(0xFFFFEDD5),
      )
    "electronhub" ->
      BrandVisualStyle(
        containerColor = Color(0xFF164E63),
        borderColor = Color(0xFF22D3EE),
        glyphColor = Color(0xFFCFFAFE),
      )
    "glhf" ->
      BrandVisualStyle(
        containerColor = Color(0xFF831843),
        borderColor = Color(0xFFF472B6),
        glyphColor = Color(0xFFFCE7F3),
      )
    "fireworks" ->
      BrandVisualStyle(
        containerColor = Color(0xFF7F1D1D),
        borderColor = Color(0xFFF87171),
        glyphColor = Color(0xFFFEE2E2),
      )
    "deepinfra" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1E293B),
        borderColor = Color(0xFF60A5FA),
        glyphColor = Color(0xFFBFDBFE),
      )
    "nebius" ->
      BrandVisualStyle(
        containerColor = Color(0xFF3730A3),
        borderColor = Color(0xFF818CF8),
        glyphColor = Color.White,
      )
    "novita" ->
      BrandVisualStyle(
        containerColor = Color(0xFF581C87),
        borderColor = Color(0xFFE879F9),
        glyphColor = Color(0xFFFAE8FF),
      )
    "baseten" ->
      BrandVisualStyle(
        containerColor = Color(0xFF14532D),
        borderColor = Color(0xFF4ADE80),
        glyphColor = Color.White,
      )
    "friendli" ->
      BrandVisualStyle(
        containerColor = Color(0xFF065F46),
        borderColor = Color(0xFF34D399),
        glyphColor = Color(0xFFD1FAE5),
      )
    "hyperbolic" ->
      BrandVisualStyle(
        containerColor = Color(0xFF312E81),
        borderColor = Color(0xFFA5B4FC),
        glyphColor = Color.White,
      )
    "moonshot" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0F172A),
        borderColor = Color(0xFF94A3B8),
        glyphColor = Color(0xFFE2E8F0),
      )
    "minimax" ->
      BrandVisualStyle(
        containerColor = Color(0xFF9F1239),
        borderColor = Color(0xFFFB7185),
        glyphColor = Color.White,
      )
    "xai" ->
      BrandVisualStyle(
        containerColor = Color(0xFF09090B),
        borderColor = Color(0xFFD4D4D8),
        glyphColor = Color.White,
      )
    "dashscope" ->
      BrandVisualStyle(
        containerColor = Color(0xFF9A3412),
        borderColor = Color(0xFFFB923C),
        glyphColor = Color(0xFFFFF7ED),
      )
    "volcengine-ark" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1D4ED8),
        borderColor = Color(0xFF38BDF8),
        glyphColor = Color.White,
      )
    "stepfun" ->
      BrandVisualStyle(
        containerColor = Color(0xFF0369A1),
        borderColor = Color(0xFF38BDF8),
        glyphColor = Color(0xFFE0F2FE),
      )
    "yi" ->
      BrandVisualStyle(
        containerColor = Color(0xFF134E4A),
        borderColor = Color(0xFF2DD4BF),
        glyphColor = Color.White,
      )
    "baichuan" ->
      BrandVisualStyle(
        containerColor = Color(0xFF1E3A8A),
        borderColor = Color(0xFF93C5FD),
        glyphColor = Color.White,
      )
    "kluster" ->
      BrandVisualStyle(
        containerColor = Color(0xFF3F6212),
        borderColor = Color(0xFFA3E635),
        glyphColor = Color(0xFFECFCCB),
      )
    "chutes" ->
      BrandVisualStyle(
        containerColor = Color(0xFF4338CA),
        borderColor = Color(0xFF818CF8),
        glyphColor = Color(0xFFE0E7FF),
      )
    "featherless" ->
      BrandVisualStyle(
        containerColor = Color(0xFF701A75),
        borderColor = Color(0xFFE879F9),
        glyphColor = Color(0xFFFDF4FF),
      )
    "gmi-cloud" ->
      BrandVisualStyle(
        containerColor = Color(0xFF155E75),
        borderColor = Color(0xFF22D3EE),
        glyphColor = Color.White,
      )
    else ->
      BrandVisualStyle(
        containerColor = Color(0xFF334155),
        borderColor = Color(0xFF64748B),
        glyphColor = Color(0xFFF8FAFC),
      )
  }

private fun DrawScope.drawOpenAiMark(color: Color) {
  val stroke = Stroke(width = size.minDimension * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
  val cx = size.width / 2f
  val cy = size.height / 2f
  val ringRadius = size.minDimension * 0.25f
  val offsetDist = size.minDimension * 0.19f
  for (i in 0 until 6) {
    val angle = (i * 60.0) * (PI / 180.0)
    val px = cx + (cos(angle) * offsetDist).toFloat()
    val py = cy + (sin(angle) * offsetDist).toFloat()
    drawCircle(
      color = color,
      radius = ringRadius,
      center = Offset(px, py),
      style = stroke,
    )
  }
}

private fun DrawScope.drawAnthropicMark(color: Color) {
  val w = size.width
  val h = size.height
  val strokeW = size.minDimension * 0.15f
  drawLine(
    color = color,
    start = Offset(w * 0.22f, h * 0.85f),
    end = Offset(w * 0.45f, h * 0.16f),
    strokeWidth = strokeW,
    cap = StrokeCap.Round,
  )
  drawLine(
    color = color,
    start = Offset(w * 0.56f, h * 0.16f),
    end = Offset(w * 0.82f, h * 0.85f),
    strokeWidth = strokeW,
    cap = StrokeCap.Round,
  )
  drawLine(
    color = color,
    start = Offset(w * 0.28f, h * 0.62f),
    end = Offset(w * 0.50f, h * 0.62f),
    strokeWidth = strokeW * 0.8f,
    cap = StrokeCap.Round,
  )
}

private fun DrawScope.drawGeminiSparkle() {
  val w = size.width
  val h = size.height
  val cx = w / 2f
  val cy = h / 2f
  val path =
    Path().apply {
      moveTo(cx, 0f)
      quadraticTo(cx, cy, w, cy)
      quadraticTo(cx, cy, cx, h)
      quadraticTo(cx, cy, 0f, cy)
      quadraticTo(cx, cy, cx, 0f)
      close()
    }
  drawPath(
    path = path,
    brush =
      Brush.linearGradient(
        colors = listOf(Color(0xFF60A5FA), Color(0xFFA78BFA), Color(0xFFF472B6)),
        start = Offset.Zero,
        end = Offset(w, h),
      ),
  )
}

private fun DrawScope.drawGroqBoltMark(color: Color) {
  val w = size.width
  val h = size.height
  val path =
    Path().apply {
      moveTo(w * 0.58f, h * 0.08f)
      lineTo(w * 0.22f, h * 0.54f)
      lineTo(w * 0.48f, h * 0.54f)
      lineTo(w * 0.38f, h * 0.92f)
      lineTo(w * 0.78f, h * 0.44f)
      lineTo(w * 0.52f, h * 0.44f)
      close()
    }
  drawPath(path = path, color = color)
}

private fun DrawScope.drawOpenRouterMark(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = size.minDimension * 0.12f
  val left = Offset(w * 0.2f, h * 0.5f)
  val mid = Offset(w * 0.48f, h * 0.5f)
  val topRight = Offset(w * 0.82f, h * 0.22f)
  val bottomRight = Offset(w * 0.82f, h * 0.78f)

  drawLine(color = color, start = left, end = mid, strokeWidth = stroke, cap = StrokeCap.Round)
  drawLine(color = color, start = mid, end = topRight, strokeWidth = stroke, cap = StrokeCap.Round)
  drawLine(color = color, start = mid, end = bottomRight, strokeWidth = stroke, cap = StrokeCap.Round)
  val nodeR = size.minDimension * 0.12f
  drawCircle(color = color, radius = nodeR, center = left)
  drawCircle(color = color, radius = nodeR, center = topRight)
  drawCircle(color = color, radius = nodeR, center = bottomRight)
}

private fun DrawScope.drawMistralBarsMark() {
  val w = size.width
  val h = size.height
  val colors = listOf(Color(0xFFFFD800), Color(0xFFFFAF00), Color(0xFFFF8205), Color(0xFFFA520F), Color(0xFFE10500))
  val barH = h / 5f
  for (row in 0 until 5) {
    val c = colors[row]
    val y = row * barH
    when (row) {
      0 -> {
        drawRoundRect(c, Offset(w * 0.08f, y), Size(w * 0.24f, barH * 0.82f), CornerRadius(2f))
        drawRoundRect(c, Offset(w * 0.68f, y), Size(w * 0.24f, barH * 0.82f), CornerRadius(2f))
      }
      1 -> {
        drawRoundRect(c, Offset(w * 0.08f, y), Size(w * 0.38f, barH * 0.82f), CornerRadius(2f))
        drawRoundRect(c, Offset(w * 0.54f, y), Size(w * 0.38f, barH * 0.82f), CornerRadius(2f))
      }
      2 -> {
        drawRoundRect(c, Offset(w * 0.08f, y), Size(w * 0.84f, barH * 0.82f), CornerRadius(2f))
      }
      3 -> {
        drawRoundRect(c, Offset(w * 0.08f, y), Size(w * 0.24f, barH * 0.82f), CornerRadius(2f))
        drawRoundRect(c, Offset(w * 0.40f, y), Size(w * 0.20f, barH * 0.82f), CornerRadius(2f))
        drawRoundRect(c, Offset(w * 0.68f, y), Size(w * 0.24f, barH * 0.82f), CornerRadius(2f))
      }
      4 -> {
        drawRoundRect(c, Offset(w * 0.08f, y), Size(w * 0.24f, barH * 0.82f), CornerRadius(2f))
        drawRoundRect(c, Offset(w * 0.68f, y), Size(w * 0.24f, barH * 0.82f), CornerRadius(2f))
      }
    }
  }
}

private fun DrawScope.drawDeepSeekMark(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
  val path =
    Path().apply {
      moveTo(w * 0.14f, h * 0.62f)
      cubicTo(w * 0.25f, h * 0.22f, w * 0.72f, h * 0.18f, w * 0.86f, h * 0.54f)
      cubicTo(w * 0.74f, h * 0.84f, w * 0.30f, h * 0.86f, w * 0.14f, h * 0.62f)
      close()
    }
  drawPath(path = path, color = color, style = stroke)
  drawCircle(color = color, radius = size.minDimension * 0.11f, center = Offset(w * 0.62f, h * 0.48f))
}

private fun DrawScope.drawCohereMark(color: Color) {
  val w = size.width
  val h = size.height
  val r = size.minDimension * 0.22f
  val stroke = Stroke(width = size.minDimension * 0.11f)
  drawCircle(color = color, radius = r, center = Offset(w * 0.36f, h * 0.38f), style = stroke)
  drawCircle(color = color, radius = r, center = Offset(w * 0.64f, h * 0.38f))
  drawCircle(color = color, radius = r * 1.15f, center = Offset(w * 0.50f, h * 0.68f), style = stroke)
}

private fun DrawScope.drawPerplexityMark(color: Color) {
  val w = size.width
  val h = size.height
  val cx = w / 2f
  val cy = h / 2f
  val stroke = size.minDimension * 0.1f
  drawLine(color, Offset(cx, h * 0.1f), Offset(cx, h * 0.9f), stroke, StrokeCap.Round)
  drawLine(color, Offset(w * 0.14f, h * 0.32f), Offset(w * 0.86f, h * 0.68f), stroke, StrokeCap.Round)
  drawLine(color, Offset(w * 0.86f, h * 0.32f), Offset(w * 0.14f, h * 0.68f), stroke, StrokeCap.Round)
  drawRect(
    color = color,
    topLeft = Offset(w * 0.26f, h * 0.26f),
    size = Size(w * 0.48f, h * 0.48f),
    style = Stroke(width = stroke * 0.85f),
  )
}

private fun DrawScope.drawTogetherMark(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = size.minDimension * 0.11f
  val top = Offset(w * 0.5f, h * 0.22f)
  val left = Offset(w * 0.22f, h * 0.74f)
  val right = Offset(w * 0.78f, h * 0.74f)
  drawLine(color, top, left, stroke)
  drawLine(color, top, right, stroke)
  drawLine(color, left, right, stroke)
  val r = size.minDimension * 0.14f
  drawCircle(color = color, radius = r, center = top)
  drawCircle(color = color, radius = r, center = left)
  drawCircle(color = color, radius = r, center = right)
}

private fun DrawScope.drawPollinationsMark(color: Color) {
  val cx = size.width / 2f
  val cy = size.height / 2f
  val petalRadius = size.minDimension * 0.16f
  val orbit = size.minDimension * 0.25f
  for (i in 0 until 6) {
    val angle = (i * 60.0) * (PI / 180.0)
    val px = cx + (cos(angle) * orbit).toFloat()
    val py = cy + (sin(angle) * orbit).toFloat()
    drawCircle(color = color, radius = petalRadius, center = Offset(px, py))
  }
  drawCircle(color = color.copy(alpha = 0.55f), radius = petalRadius * 0.9f, center = Offset(cx, cy))
}

private fun DrawScope.drawKiloMark(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = size.minDimension * 0.14f
  drawLine(color, Offset(w * 0.24f, h * 0.16f), Offset(w * 0.24f, h * 0.84f), stroke, StrokeCap.Round)
  drawLine(color, Offset(w * 0.78f, h * 0.16f), Offset(w * 0.30f, h * 0.50f), stroke, StrokeCap.Round)
  drawLine(color, Offset(w * 0.30f, h * 0.50f), Offset(w * 0.78f, h * 0.84f), stroke, StrokeCap.Round)
}

private fun DrawScope.drawAiHordeMark(color: Color) {
  val w = size.width
  val h = size.height
  val r = size.minDimension * 0.13f
  val stroke = size.minDimension * 0.09f
  val p1 = Offset(w * 0.5f, h * 0.18f)
  val p2 = Offset(w * 0.2f, h * 0.48f)
  val p3 = Offset(w * 0.8f, h * 0.48f)
  val p4 = Offset(w * 0.32f, h * 0.82f)
  val p5 = Offset(w * 0.68f, h * 0.82f)
  listOf(p1 to p2, p1 to p3, p2 to p4, p3 to p5, p2 to p3, p4 to p5).forEach { (a, b) ->
    drawLine(color = color, start = a, end = b, strokeWidth = stroke, cap = StrokeCap.Round)
  }
  listOf(p1, p2, p3, p4, p5).forEach { pt ->
    drawCircle(color = color, radius = r, center = pt)
  }
}

private fun DrawScope.drawCliTerminalMark(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = size.minDimension * 0.14f
  drawLine(color, Offset(w * 0.18f, h * 0.24f), Offset(w * 0.46f, h * 0.50f), stroke, StrokeCap.Round)
  drawLine(color, Offset(w * 0.46f, h * 0.50f), Offset(w * 0.18f, h * 0.76f), stroke, StrokeCap.Round)
  drawLine(color, Offset(w * 0.52f, h * 0.76f), Offset(w * 0.84f, h * 0.76f), stroke, StrokeCap.Round)
}
