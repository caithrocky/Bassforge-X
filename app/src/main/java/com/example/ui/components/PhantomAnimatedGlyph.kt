package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.phantom.PhantomGesture

/**
 * Large, pure glowing-white self-drawing music control sign for Phantom Mode.
 * No rings, no ticks, no directional arrows or motion lines — only the iconic
 * control symbol itself drawing smoothly stroke-by-stroke on appearance with a
 * layered white glow and luminous leading tip spark.
 */
@Composable
fun PhantomAnimatedGlyph(
    gesture: PhantomGesture,
    eventSequence: Long,
    size: Dp = 244.dp,
    modifier: Modifier = Modifier
) {
    val drawProgress = remember(gesture, eventSequence) { Animatable(0f) }

    LaunchedEffect(gesture, eventSequence) {
        drawProgress.snapTo(0f)
        drawProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 680,
                easing = CubicBezierEasing(0.18f, 0.90f, 0.24f, 1f)
            )
        )
    }

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val scale = this.size.minDimension * 0.42f
        val progress = drawProgress.value

        val strokes = buildPureMusicSignPaths(gesture, cx, cy, scale)
        strokes.forEachIndexed { idx, path ->
            val localStart = if (strokes.size > 1) idx * 0.16f else 0f
            val localEnd = (localStart + (1f - (strokes.size - 1) * 0.16f)).coerceAtMost(1f)
            val span = (localEnd - localStart).coerceAtLeast(0.01f)
            val localProgress = ((progress - localStart) / span).coerceIn(0f, 1f)
            drawGlowingWhiteStroke(path = path, progress = localProgress)
        }
    }
}

private fun buildPureMusicSignPaths(
    gesture: PhantomGesture,
    cx: Float,
    cy: Float,
    s: Float
): List<Path> = when (gesture) {
    // Previous track: crisp |◄ sign only
    PhantomGesture.SWIPE_LEFT -> listOf(
        Path().apply {
            moveTo(cx - s * 0.54f, cy - s * 0.62f)
            lineTo(cx - s * 0.54f, cy + s * 0.62f)
        },
        Path().apply {
            moveTo(cx + s * 0.54f, cy - s * 0.62f)
            lineTo(cx - s * 0.34f, cy)
            lineTo(cx + s * 0.54f, cy + s * 0.62f)
            close()
        }
    )

    // Next track: crisp ►| sign only
    PhantomGesture.SWIPE_RIGHT -> listOf(
        Path().apply {
            moveTo(cx - s * 0.54f, cy - s * 0.62f)
            lineTo(cx + s * 0.34f, cy)
            lineTo(cx - s * 0.54f, cy + s * 0.62f)
            close()
        },
        Path().apply {
            moveTo(cx + s * 0.54f, cy - s * 0.62f)
            lineTo(cx + s * 0.54f, cy + s * 0.62f)
        }
    )

    // Pause: bold || bars only
    PhantomGesture.SWIPE_UP -> listOf(
        Path().apply {
            moveTo(cx - s * 0.30f, cy + s * 0.64f)
            lineTo(cx - s * 0.30f, cy - s * 0.64f)
        },
        Path().apply {
            moveTo(cx + s * 0.30f, cy + s * 0.64f)
            lineTo(cx + s * 0.30f, cy - s * 0.64f)
        }
    )

    // Play / Resume: large ► triangle only
    PhantomGesture.SWIPE_DOWN,
    PhantomGesture.DOUBLE_TAP -> listOf(
        Path().apply {
            moveTo(cx - s * 0.42f, cy - s * 0.66f)
            lineTo(cx + s * 0.62f, cy)
            lineTo(cx - s * 0.42f, cy + s * 0.66f)
            close()
        }
    )
}

private fun DrawScope.drawGlowingWhiteStroke(
    path: Path,
    progress: Float
) {
    if (progress <= 0.005f) return

    val measure = PathMeasure()
    measure.setPath(path, forceClosed = false)
    val length = measure.length
    if (length <= 0f) return

    val stop = (length * progress).coerceIn(0f, length)
    val segment = Path()
    measure.getSegment(
        startDistance = 0f,
        stopDistance = stop,
        destination = segment,
        startWithMoveTo = true
    )

    // Outer soft atmospheric white bloom
    drawPath(
        path = segment,
        color = Color.White.copy(alpha = 0.14f),
        style = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Mid luminous white glow
    drawPath(
        path = segment,
        color = Color(0xFFF2F7FF).copy(alpha = 0.32f),
        style = Stroke(width = 12.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Inner crisp white halo
    drawPath(
        path = segment,
        color = Color.White.copy(alpha = 0.58f),
        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Solid bright glowing white core
    drawPath(
        path = segment,
        color = Color.White.copy(alpha = 0.98f),
        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    // Bright traveling spark at the drawing tip while tracing the sign
    if (progress in 0.02f..0.97f) {
        val tip: Offset = measure.getPosition(stop)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.98f),
                    Color.White.copy(alpha = 0.45f),
                    Color.Transparent
                ),
                center = tip,
                radius = 18.dp.toPx()
            ),
            radius = 18.dp.toPx(),
            center = tip
        )
        drawCircle(
            color = Color.White,
            radius = 3.2.dp.toPx(),
            center = tip
        )
    }
}
