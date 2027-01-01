package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.MetallicSilver
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PARTICLE_COUNT = 26

private data class AcousticParticle(
    val lane: Float,
    val basePhase: Float,
    val speedScale: Float,
    val radiusDp: Float,
    val alphaBase: Float
)

/**
 * Ultra-subtle procedural charge ring rendered right around the user's touch point
 * during the 2-second hold before the Phantom Volume Slide gesture activates.
 */
@Composable
fun PhantomHoldChargeRing(
    center: Offset,
    progress: Float,
    modifier: Modifier = Modifier
) {
    if (progress <= 0.005f) return

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("phantom_volume_charge_ring")
    ) {
        val clamped = progress.coerceIn(0f, 1f)
        val baseRadius = 38.dp.toPx() + (1f - clamped) * 14.dp.toPx()
        val pulseGlow = 0.06f + clamped * 0.22f

        // Delicate ambient halo that warms as activation nears
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CyanAccent.copy(alpha = pulseGlow),
                    ElectricBlue.copy(alpha = pulseGlow * 0.4f),
                    Color.Transparent
                ),
                center = center,
                radius = baseRadius * 2.1f
            ),
            radius = baseRadius * 2.1f,
            center = center
        )

        // Subtle track circle
        drawCircle(
            color = Color.White.copy(alpha = 0.08f + clamped * 0.06f),
            radius = baseRadius,
            center = center,
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Active sweep arc filling smoothly to 360 degrees at 2.0s
        val arcSize = Size(baseRadius * 2f, baseRadius * 2f)
        val topLeft = Offset(center.x - baseRadius, center.y - baseRadius)
        drawArc(
            brush = Brush.sweepGradient(
                colorStops = arrayOf(
                    0.0f to ElectricBlue.copy(alpha = 0.75f),
                    0.5f to CyanAccent.copy(alpha = 0.92f),
                    1.0f to Color.White.copy(alpha = 0.95f)
                ),
                center = center
            ),
            startAngle = -90f,
            sweepAngle = clamped * 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
        )

        // Orbiting leading spark dot
        val angleRad = (-90f + clamped * 360f) * (PI / 180.0)
        val spark = Offset(
            center.x + (cos(angleRad) * baseRadius).toFloat(),
            center.y + (sin(angleRad) * baseRadius).toFloat()
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.55f + 0.45f * clamped),
            radius = (2.2f + 1.8f * clamped).dp.toPx(),
            center = spark
        )
    }
}

/**
 * Full-screen procedural acoustic visualization for Phantom Mode's 2-second hold
 * vertical volume slide gesture.
 *
 * Driven directly by `volumeFraction` (0..1), `signedSpeed` (-1..1), and `isFingerDown`:
 * - Breathing OLED radial bloom scaling smoothly with output level
 * - 3 concentric harmonically-modulated liquid orbital rings whose wave amplitude & spin react to slide speed
 * - Studio 36-tick radial meter arc around the crisp tabular percentage readout
 * - Glowing central kinetic energy column with directional velocity chevrons
 * - Deterministic 26-particle energy stream drifting upward on boost and downward on attenuation
 * - Expanding activation shockwave ring when the 2s hold locks in
 */
@Composable
fun PhantomVolumeProceduralOverlay(
    volumeFraction: Float,
    volumeStep: Int,
    maxVolumeStep: Int,
    signedSpeed: Float,
    isFingerDown: Boolean,
    activationSequence: Long,
    overlayAlpha: Float,
    modifier: Modifier = Modifier
) {
    val clampedVol = volumeFraction.coerceIn(0f, 1f)
    val speedAbs = abs(signedSpeed).coerceIn(0f, 1f)
    val percent = (clampedVol * 100f).roundToInt().coerceIn(0, 100)

    // Smooth activation shockwave ripple when 2s hold locks in
    val shockwave = remember(activationSequence) { Animatable(0f) }
    LaunchedEffect(activationSequence) {
        shockwave.snapTo(0f)
        shockwave.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 680, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))
        )
    }

    // Continuous 60fps procedural phase clock (stops cleanly when overlay leaves composition)
    var phase by remember { mutableFloatStateOf(0f) }
    var particleDrift by remember { mutableFloatStateOf(0f) }
    var displayVol by remember { mutableFloatStateOf(clampedVol) }
    var displaySpeed by remember { mutableFloatStateOf(signedSpeed) }

    LaunchedEffect(Unit) {
        var lastNs = withFrameNanos { it }
        while (true) {
            withFrameNanos { nowNs ->
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNs = nowNs
                displayVol += (clampedVol - displayVol) * (1f - kotlin.math.exp(-16f * dt))
                val speedTarget = if (isFingerDown) signedSpeed else 0f
                displaySpeed += (speedTarget - displaySpeed) * (1f - kotlin.math.exp(-10f * dt))
                val energy = abs(displaySpeed)
                phase += dt * (1.35f + energy * 4.8f + displayVol * 0.9f)
                // Drift upward for +speed, downward for -speed, gentle upward shimmer at rest
                val driftRate = if (energy > 0.03f) displaySpeed * (1.2f + energy * 2.4f) else 0.16f
                particleDrift += dt * driftRate
            }
        }
    }

    val particles = remember {
        List(PARTICLE_COUNT) { i ->
            // Deterministic golden-ratio spread so particles look organically distributed with zero randomness churn
            val frac = ((i * 0.6180339887f) % 1f)
            val lane = (frac * 2f - 1f)
            AcousticParticle(
                lane = lane,
                basePhase = (i * 0.373f) % 1f,
                speedScale = 0.65f + ((i * 0.291f) % 0.75f),
                radiusDp = 1.4f + ((i * 0.417f) % 2.2f),
                alphaBase = 0.28f + ((i * 0.531f) % 0.50f)
            )
        }
    }

    val accentColor = when {
        displaySpeed > 0.12f -> CyanAccent
        displaySpeed < -0.12f -> ElectricBlueBright
        displayVol >= 0.85f -> Color(0xFF93E5FF)
        else -> CyanAccent
    }

    val statusLabel = when {
        !isFingerDown -> "SET  •  $percent%"
        signedSpeed > 0.06f -> "VOLUME UP"
        signedSpeed < -0.06f -> "VOLUME DOWN"
        else -> "SLIDE UP OR DOWN"
    }

    val ringPath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha }
            .testTag("phantom_volume_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.48f
            val minDim = size.minDimension
            val vol = displayVol.coerceIn(0f, 1f)
            val spdAbs = abs(displaySpeed).coerceIn(0f, 1f)

            // 1. Deep reactive OLED radial ambient bloom
            val bloomRadius = minDim * (0.44f + vol * 0.24f + spdAbs * 0.12f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.14f + vol * 0.11f + spdAbs * 0.08f),
                        ElectricBlue.copy(alpha = 0.07f + vol * 0.05f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = bloomRadius
                ),
                radius = bloomRadius,
                center = Offset(cx, cy)
            )

            // 2. Activation shockwave ring (expands once on 2s hold lock-in)
            val sw = shockwave.value
            if (sw in 0.005f..0.995f) {
                val swRadius = minDim * (0.14f + sw * 0.42f)
                val swAlpha = (1f - sw) * (1f - sw) * 0.55f
                drawCircle(
                    color = CyanAccent.copy(alpha = swAlpha),
                    radius = swRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = (3.5f * (1f - sw * 0.6f)).dp.toPx())
                )
            }

            // 3. Three concentric procedural harmonic liquid rings
            drawHarmonicRing(
                path = ringPath,
                center = Offset(cx, cy),
                baseRadius = minDim * (0.28f + vol * 0.04f),
                lobes = 5,
                phase = phase * 0.9f,
                amplitude = (3.5f + spdAbs * 14f + vol * 4.5f).dp.toPx(),
                strokeWidth = 1.6.dp.toPx(),
                color = CyanAccent.copy(alpha = 0.22f + vol * 0.26f + spdAbs * 0.22f)
            )
            drawHarmonicRing(
                path = ringPath,
                center = Offset(cx, cy),
                baseRadius = minDim * (0.335f + vol * 0.05f),
                lobes = 7,
                phase = -phase * 0.65f + 1.4f,
                amplitude = (2.8f + spdAbs * 11f + vol * 3.5f).dp.toPx(),
                strokeWidth = 1.15.dp.toPx(),
                color = ElectricBlue.copy(alpha = 0.18f + vol * 0.20f + spdAbs * 0.16f)
            )
            drawHarmonicRing(
                path = ringPath,
                center = Offset(cx, cy),
                baseRadius = minDim * (0.39f + vol * 0.055f + spdAbs * 0.02f),
                lobes = 4,
                phase = phase * 0.42f + 2.7f,
                amplitude = (2.2f + spdAbs * 9f).dp.toPx(),
                strokeWidth = 0.9.dp.toPx(),
                color = Color.White.copy(alpha = 0.07f + spdAbs * 0.16f + vol * 0.06f)
            )

            // 4. Studio 36-tick radial precision gauge arc (270 degree sweep)
            val tickCount = 36
            val tickInnerBase = minDim * 0.235f
            val startDeg = 135f
            val sweepDeg = 270f
            for (i in 0 until tickCount) {
                val frac = i.toFloat() / (tickCount - 1)
                val lit = frac <= vol + 0.001f
                val angleRad = (startDeg + frac * sweepDeg) * (PI / 180.0)
                val tickLen = if (lit) {
                    (8.5f + if (i % 6 == 0) 3.5f else 0f + spdAbs * 3.0f).dp.toPx()
                } else {
                    (5.0f + if (i % 6 == 0) 2.5f else 0f).dp.toPx()
                }
                val x0 = cx + (cos(angleRad) * tickInnerBase).toFloat()
                val y0 = cy + (sin(angleRad) * tickInnerBase).toFloat()
                val x1 = cx + (cos(angleRad) * (tickInnerBase + tickLen)).toFloat()
                val y1 = cy + (sin(angleRad) * (tickInnerBase + tickLen)).toFloat()
                val tickColor = if (lit) {
                    if (frac > 0.85f) {
                        Color.White.copy(alpha = 0.90f)
                    } else {
                        CyanAccent.copy(alpha = 0.55f + frac * 0.40f)
                    }
                } else {
                    Color.White.copy(alpha = 0.12f)
                }
                drawLine(
                    color = tickColor,
                    start = Offset(x0, y0),
                    end = Offset(x1, y1),
                    strokeWidth = (if (lit) 2.2f else 1.3f).dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // 5. Sleek vertical energy column right behind/below the readout
            val barWidth = 6.dp.toPx()
            val barHeight = (h * 0.44f).coerceIn(180.dp.toPx(), 340.dp.toPx())
            val barTop = cy - barHeight * 0.5f
            val barBottom = cy + barHeight * 0.5f
            val sideOffset = minDim * 0.44f

            // Mirrored left & right ultra-slim acoustic guide rails
            for (side in listOf(-1f, 1f)) {
                val railX = cx + side * sideOffset.coerceAtMost(w * 0.42f)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.08f),
                    topLeft = Offset(railX - barWidth * 0.5f, barTop),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth, barWidth)
                )
                val fillH = (barHeight * vol).coerceAtLeast(barWidth)
                val fillTop = barBottom - fillH
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.92f),
                            accentColor.copy(alpha = 0.88f),
                            ElectricBlue.copy(alpha = 0.60f)
                        ),
                        startY = fillTop,
                        endY = barBottom
                    ),
                    topLeft = Offset(railX - barWidth * 0.5f, fillTop),
                    size = Size(barWidth, fillH),
                    cornerRadius = CornerRadius(barWidth, barWidth)
                )
                // Bright bead at current level
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = (4.0f + spdAbs * 2.5f).dp.toPx(),
                    center = Offset(railX, fillTop)
                )
                drawCircle(
                    color = accentColor.copy(alpha = 0.30f + spdAbs * 0.25f),
                    radius = (11.0f + spdAbs * 8.0f).dp.toPx(),
                    center = Offset(railX, fillTop)
                )
            }

            // 6. Procedural rising/falling acoustic micro-particles synced to slide direction & speed
            val streamSpan = barHeight * 1.25f
            val streamTop = cy - streamSpan * 0.5f
            val streamHalfWidth = minDim * 0.34f
            for (p in particles) {
                val rawProgress = (p.basePhase - particleDrift * p.speedScale) % 1f
                val normY = if (rawProgress < 0f) rawProgress + 1f else rawProgress
                val py = streamTop + normY * streamSpan
                val sway = sin(phase * 1.1f + p.basePhase * 6.28f) * (8.dp.toPx() + spdAbs * 6.dp.toPx())
                val px = cx + p.lane * streamHalfWidth + sway
                // Fade gracefully at top & bottom ends of the vertical stream
                val edgeFade = sin(normY * PI).toFloat().coerceIn(0f, 1f)
                val pAlpha = p.alphaBase * edgeFade * (0.45f + spdAbs * 0.75f + vol * 0.25f)
                val streakLen = if (spdAbs > 0.08f) (spdAbs * 18f * p.speedScale).dp.toPx() else 0f
                val pColor = if (displaySpeed < -0.08f) ElectricBlueBright else CyanAccent
                if (streakLen > 2f) {
                    drawLine(
                        color = pColor.copy(alpha = pAlpha.coerceIn(0f, 0.9f)),
                        start = Offset(px, py - streakLen * 0.5f),
                        end = Offset(px, py + streakLen * 0.5f),
                        strokeWidth = p.radiusDp.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                } else {
                    drawCircle(
                        color = pColor.copy(alpha = pAlpha.coerceIn(0f, 0.85f)),
                        radius = p.radiusDp.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }
        }

        // Crisp center numeric readout & speed-reactive status label
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .padding(bottom = 18.dp)
                .graphicsLayer {
                    val scale = 0.96f + speedAbs * 0.07f
                    scaleX = scale
                    scaleY = scale
                }
        ) {
            Text(
                text = if (isFingerDown && signedSpeed > 0.06f) "▲" else if (isFingerDown && signedSpeed < -0.06f) "▼" else "•",
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                color = accentColor.copy(alpha = 0.75f + speedAbs * 0.25f)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "$percent",
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = 62.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-2).sp
                ),
                color = Color.White.copy(alpha = 0.95f),
                modifier = Modifier.testTag("phantom_volume_percent")
            )
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = (1.6f + speedAbs * 1.4f).sp,
                    fontWeight = FontWeight.Medium
                ),
                color = accentColor.copy(alpha = 0.88f)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "$volumeStep / $maxVolumeStep",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp),
                color = MetallicSilver.copy(alpha = 0.50f)
            )
        }
    }
}

private fun DrawScope.drawHarmonicRing(
    path: Path,
    center: Offset,
    baseRadius: Float,
    lobes: Int,
    phase: Float,
    amplitude: Float,
    strokeWidth: Float,
    color: Color
) {
    val segments = 96
    path.reset()
    for (i in 0..segments) {
        val theta = (i.toDouble() / segments) * 2.0 * PI
        val wave = sin(theta * lobes + phase) * 0.65 +
            cos(theta * (lobes - 2).coerceAtLeast(2) - phase * 1.35) * 0.35
        val r = baseRadius + (wave * amplitude).toFloat()
        val x = center.x + (cos(theta) * r).toFloat()
        val y = center.y + (sin(theta) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(
        path = path,
        color = color,
        style = Stroke(width = strokeWidth)
    )
}
