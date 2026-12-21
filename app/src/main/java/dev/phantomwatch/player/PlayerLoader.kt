package dev.phantomwatch.player

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.phantomwatch.ui.WorkSans

private const val ORB_MS = 1500
private const val LETTER_MS = 2000
private const val LETTER_STAGGER_MS = 100f

@Composable
internal fun PlayerLoader(text: String, modifier: Modifier = Modifier) {
    val orb = rememberInfiniteTransition(label = "loader-orb").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(ORB_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "loader-orb-spin",
    )
    val wave = rememberInfiniteTransition(label = "loader-wave").animateFloat(
        0f, LETTER_MS.toFloat(),
        infiniteRepeatable(tween(LETTER_MS, easing = LinearEasing), RepeatMode.Restart),
        label = "loader-wave-phase",
    )
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LoadingOrb(orb)
        Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            text.forEachIndexed { i, ch -> LoadingLetter(ch.toString(), i, wave) }
        }
    }
}

@Composable
private fun LoadingOrb(progress: State<Float>) {
    Canvas(Modifier.size(20.dp)) {
        val p = progress.value.coerceIn(0f, 1f)
        val half = p * 2f
        val c2 = if (p < 0.5f) {
            lerp(Color(0xFFFF5F9F), Color(0xFFD60A47), half)
        } else {
            lerp(Color(0xFFD60A47), Color(0xFFFF5F9F), half - 1f)
        }
        val c3 = if (p < 0.5f) {
            lerp(Color(0xFF0693FF), Color(0xFFFBEF19), half)
        } else {
            lerp(Color(0xFFFBEF19), Color(0xFF28A9FF), half - 1f)
        }
        val bgAlpha = if (p < 0.5f) half else 2f - half
        val angle = 90f + 360f * p
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        rotate(angle, pivot = center) {
            clipPath(circlePath(center, radius)) {
                drawRect(Color(0xFF7C0911).copy(alpha = bgAlpha), Offset.Zero, size)
                shade(c3, 0.35f, 0.58f)
                shade(c2, 0.28f, 0.48f)
                shade(Color.White, 0.06f, 0.14f)
            }
        }
    }
}

private fun DrawScope.shade(color: Color, mid: Float, end: Float) {
    drawRect(
        Brush.verticalGradient(
            0f to color,
            mid to color.copy(alpha = 0.35f),
            end to Color.Transparent,
            1f to Color.Transparent,
            startY = 0f,
            endY = size.height,
        ),
        Offset.Zero,
        Size(size.width, size.height),
    )
}

private fun circlePath(center: Offset, radius: Float) = androidx.compose.ui.graphics.Path().apply {
    addOval(androidx.compose.ui.geometry.Rect(center, radius))
}

@Composable
private fun LoadingLetter(ch: String, index: Int, wave: State<Float>) {
    Text(
        ch,
        color = Color.White,
        fontSize = 16.sp,
        fontFamily = WorkSans,
        fontWeight = FontWeight.Normal,
        softWrap = false,
        modifier = Modifier.graphicsLayer {
            var lt = (wave.value - index * LETTER_STAGGER_MS) % LETTER_MS
            if (lt < 0f) lt += LETTER_MS
            val (alpha, scale) = when {
                lt < 400f -> {
                    val f = lt / 400f
                    0.4f + 0.6f * f to 1f + 0.15f * f
                }
                lt < 800f -> {
                    val f = (lt - 400f) / 400f
                    1f - 0.3f * f to 1.15f - 0.15f * f
                }
                else -> {
                    val f = (lt - 800f) / 1200f
                    0.7f - 0.3f * f to 1f
                }
            }
            this.alpha = alpha
            scaleX = scale
            scaleY = scale
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
        },
    )
}

private fun lerp(a: Color, b: Color, t: Float): Color {
    val f = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = a.alpha + (b.alpha - a.alpha) * f,
    )
}
