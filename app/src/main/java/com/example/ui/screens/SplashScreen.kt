package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.example.R
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import kotlin.math.roundToInt

private val SplashObsidianBg = Color(0xFF040305)
private val SplashObsidianEdge = Color(0xFF080A0F)
private val LogoElectricBlue = Color(0xFF0277FD)
private val LogoBlueHighlight = Color(0xFF54A8FF)
private val LogoWhiteInk = Color(0xFFF6F6FB)

private val HandwriteEasing = CubicBezierEasing(0.32f, 0.0f, 0.22f, 1.0f)
private val SlideLockEasing = CubicBezierEasing(0.14f, 1.0f, 0.26f, 1.0f)
private val CenterFadeEasing = CubicBezierEasing(0.24f, 0.1f, 0.25f, 1.0f)
private val CenterScaleEasing = CubicBezierEasing(0.18f, 1.0f, 0.32f, 1.0f)

/**
 * 5-second branded launch choreography for BASSFORGE X:
 * 1. White '3'-shaped outer frame is hand-written smoothly from top-left beak to bottom-left tip.
 * 2. Left electric-blue bevel bar slides in from the left edge of the screen and locks into place.
 * 3. Center electric-blue play core fades in cleanly with subtle optical focus & wordmark lockup.
 */
@Composable
fun BassForgeSplashScreen(
    onFinished: () -> Unit,
    durationMs: Int = 5000
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    val whiteFrameBitmap: ImageBitmap? = remember(context) {
        runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.splash_logo_white_b)?.asImageBitmap()
        }.getOrNull()
    }

    val masterProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        masterProgress.snapTo(0f)
        masterProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = durationMs, easing = LinearEasing)
        )
        onFinished()
    }

    val t = masterProgress.value

    // Stage timings across 5000 ms total
    // 0.02..0.46 (~2.2s): handwritten white '3'
    val handwriteRaw = ((t - 0.02f) / 0.44f).coerceIn(0f, 1f)
    val handwriteT = HandwriteEasing.transform(handwriteRaw)

    // 0.46..0.67 (~1.05s): left blue wedge slides in from screen left
    val slideRaw = ((t - 0.46f) / 0.21f).coerceIn(0f, 1f)
    val slideT = SlideLockEasing.transform(slideRaw)
    val leftBarAlpha = (slideRaw / 0.12f).coerceIn(0f, 1f)

    // Subtle bevel lock glint right as the left blue piece hits home (0.63..0.72)
    val seamFlashAlpha = if (t in 0.63f..0.72f) {
        val local = (t - 0.63f) / 0.09f
        if (local < 0.35f) local / 0.35f else (1f - (local - 0.35f) / 0.65f)
    } else 0f

    // 0.67..0.85 (~0.90s): middle blue play triangle fades in
    val playRaw = ((t - 0.67f) / 0.18f).coerceIn(0f, 1f)
    val playAlpha = CenterFadeEasing.transform(playRaw)
    val playScale = lerp(0.84f, 1.0f, CenterScaleEasing.transform(playRaw))

    // Ambient blue ignition glow behind logo center
    val coreGlowAlpha = when {
        t < 0.66f -> 0f
        t < 0.84f -> lerp(0f, 0.34f, playAlpha)
        else -> lerp(0.34f, 0.20f, ((t - 0.84f) / 0.12f).coerceIn(0f, 1f))
    }

    // 0.76..0.89: console wordmark & subtitle lockup
    val titleRaw = ((t - 0.76f) / 0.13f).coerceIn(0f, 1f)
    val titleAlpha = CenterFadeEasing.transform(titleRaw)
    val titleOffsetDp = lerp(10.dp, 0.dp, CenterScaleEasing.transform(titleRaw))

    // 0.93..1.00 (~350ms): smooth dissolve into HomeScreen
    val exitAlpha = if (t <= 0.93f) 1f else (1f - ((t - 0.93f) / 0.07f)).coerceIn(0f, 1f)

    val tracePath = remember { Path() }
    val segmentPath = remember { Path() }
    val tipStreakPath = remember { Path() }
    val pathMeasure = remember { PathMeasure() }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAlpha }
            .background(
                Brush.radialGradient(
                    colors = listOf(SplashObsidianEdge, SplashObsidianBg)
                )
            )
            .safeDrawingPadding()
            .testTag("bassforge_splash_root"),
        contentAlignment = Alignment.Center
    ) {
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val logoSizeDp = (minOf(maxWidth, maxHeight) * 0.44f).coerceIn(168.dp, 228.dp)
        val logoSizePx = with(density) { logoSizeDp.toPx() }

        // Start left blue bar well off the left edge of the screen
        val slideStartPx = -(screenWidthPx * 0.56f + logoSizePx * 0.45f)
        val blueLeftOffsetPx = lerp(slideStartPx, 0f, slideT)

        // Restrained drafting reticle behind emblem
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width * 0.5f, size.height * 0.46f)
            val ringRadius = logoSizePx * 0.72f
            val ringAlpha = (t / 0.18f).coerceIn(0f, 1f) * 0.08f
            if (ringAlpha > 0.002f) {
                drawCircle(
                    color = LogoWhiteInk.copy(alpha = ringAlpha),
                    radius = ringRadius,
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
                drawCircle(
                    color = LogoElectricBlue.copy(alpha = ringAlpha * 1.4f),
                    radius = ringRadius * 1.18f,
                    center = c,
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }
            if (coreGlowAlpha > 0.005f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            LogoElectricBlue.copy(alpha = coreGlowAlpha),
                            LogoElectricBlue.copy(alpha = coreGlowAlpha * 0.35f),
                            Color.Transparent
                        ),
                        center = Offset(c.x - logoSizePx * 0.06f, c.y),
                        radius = logoSizePx * 0.95f
                    ),
                    radius = logoSizePx * 0.95f,
                    center = Offset(c.x - logoSizePx * 0.06f, c.y)
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            Box(
                modifier = Modifier.size(logoSizeDp),
                contentAlignment = Alignment.Center
            ) {
                // 1. Handwritten white '3' frame revealed along its exact cursive centerline
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                ) {
                    val s = size.minDimension
                    val sInt = s.roundToInt().coerceAtLeast(1)
                    val bmp = whiteFrameBitmap ?: return@Canvas

                    if (handwriteT >= 0.992f) {
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(sInt, sInt)
                        )
                    } else if (handwriteT > 0.004f) {
                        buildHandwriteWhitePath(tracePath, s)
                        pathMeasure.setPath(tracePath, false)
                        val totalLen = pathMeasure.length
                        segmentPath.reset()
                        pathMeasure.getSegment(0f, totalLen * handwriteT, segmentPath, true)

                        drawPath(
                            path = segmentPath,
                            color = Color.White,
                            style = Stroke(
                                width = s * 0.23f,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(sInt, sInt),
                            blendMode = BlendMode.SrcIn
                        )
                    }
                }

                // 1b. Stylus nib tip & glowing ink trace while writing the white '3'
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (handwriteT in 0.01f..0.99f) {
                        val s = size.minDimension
                        buildHandwriteWhitePath(tracePath, s)
                        pathMeasure.setPath(tracePath, false)
                        val totalLen = pathMeasure.length
                        val headDist = totalLen * handwriteT
                        val tailDist = (headDist - totalLen * 0.08f).coerceAtLeast(0f)

                        tipStreakPath.reset()
                        pathMeasure.getSegment(tailDist, headDist, tipStreakPath, true)

                        val tipFade = if (handwriteT > 0.90f) {
                            ((1f - handwriteT) / 0.10f).coerceIn(0f, 1f)
                        } else {
                            (handwriteT / 0.06f).coerceIn(0f, 1f)
                        }

                        drawPath(
                            path = tipStreakPath,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    LogoBlueHighlight.copy(alpha = 0.72f * tipFade),
                                    LogoWhiteInk.copy(alpha = 0.95f * tipFade)
                                )
                            ),
                            style = Stroke(
                                width = 3.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        val nib = pathMeasure.getPosition(headDist)
                        if (nib != Offset.Unspecified) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        LogoBlueHighlight.copy(alpha = 0.55f * tipFade),
                                        LogoElectricBlue.copy(alpha = 0.22f * tipFade),
                                        Color.Transparent
                                    ),
                                    center = nib,
                                    radius = 16.dp.toPx()
                                ),
                                radius = 16.dp.toPx(),
                                center = nib
                            )
                            drawCircle(
                                color = LogoWhiteInk.copy(alpha = 0.96f * tipFade),
                                radius = 3.2.dp.toPx(),
                                center = nib
                            )
                        }
                    }
                }

                // 2. Kinetic motion trail behind the left blue wedge as it slides in from the left screen edge
                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (slideRaw in 0.03f..0.95f) {
                        val s = size.minDimension
                        val wedgeCenterX = blueLeftOffsetPx + s * 0.17f
                        val streakAlpha = (1f - slideRaw).coerceIn(0f, 1f) * 0.42f
                        val streakLen = s * 1.15f * (1f - slideT * 0.65f)
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    LogoElectricBlue.copy(alpha = streakAlpha * 0.45f),
                                    LogoBlueHighlight.copy(alpha = streakAlpha)
                                ),
                                startX = wedgeCenterX - streakLen,
                                endX = wedgeCenterX
                            ),
                            topLeft = Offset(wedgeCenterX - streakLen, s * 0.22f),
                            size = Size(streakLen.coerceAtLeast(1f), s * 0.56f)
                        )
                    }
                    if (seamFlashAlpha > 0.01f) {
                        val s = size.minDimension
                        val seamX = s * 0.18f
                        drawLine(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    LogoBlueHighlight.copy(alpha = seamFlashAlpha * 0.85f),
                                    Color.Transparent
                                )
                            ),
                            start = Offset(seamX, s * 0.14f),
                            end = Offset(seamX, s * 0.86f),
                            strokeWidth = 2.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                // 2b. Left blue wedge sliding in smoothly from screen left into place
                if (slideRaw > 0f) {
                    Image(
                        painter = painterResource(id = R.drawable.splash_logo_blue_left),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                translationX = blueLeftOffsetPx
                                alpha = leftBarAlpha
                                scaleX = lerp(1.08f, 1.0f, slideT)
                            }
                    )
                }

                // 3. Middle blue play triangle fading in cleanly inside the core pocket
                if (playRaw > 0f) {
                    Image(
                        painter = painterResource(id = R.drawable.splash_logo_blue_play),
                        contentDescription = "BASSFORGE X official logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = playAlpha
                                scaleX = playScale
                                scaleY = playScale
                                transformOrigin = TransformOrigin(0.44f, 0.50f)
                            }
                    )
                }
            }

            Spacer(Modifier.height(28.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha
                    translationY = with(density) { titleOffsetDp.toPx() }
                }
            ) {
                Text(
                    text = "BASSFORGE X",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = lerp(6.0f, 2.8f, titleAlpha).sp
                    ),
                    color = TextPrimary,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "REFERENCE ACOUSTIC CONSOLE",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 2.0.sp),
                    color = MetallicSilver,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(Modifier.height(26.dp))

            // Understated precision calibration progress rule over the 5-second launch sequence
            Box(
                modifier = Modifier
                    .width(136.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xFF171A21))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = (t / 0.93f).coerceIn(0.02f, 1f))
                        .height(2.5.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(LogoElectricBlue, LogoBlueHighlight)
                            )
                        )
                )
            }

            Spacer(Modifier.height(10.dp))

            val phaseLabel = when {
                t < 0.46f -> "CALIBRATING CHASSIS"
                t < 0.67f -> "LOCKING WOOFER MATRIX"
                t < 0.87f -> "IGNITING ACOUSTIC CORE"
                else -> "CONSOLE READY"
            }
            Text(
                text = phaseLabel,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.4.sp),
                color = TextMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun buildHandwriteWhitePath(path: Path, size: Float) {
    path.reset()
    path.moveTo(0.12f * size, 0.135f * size)
    path.cubicTo(
        0.28f * size, 0.178f * size,
        0.50f * size, 0.178f * size,
        0.67f * size, 0.178f * size
    )
    path.cubicTo(
        0.83f * size, 0.180f * size,
        0.86f * size, 0.375f * size,
        0.65f * size, 0.455f * size
    )
    path.cubicTo(
        0.87f * size, 0.515f * size,
        0.89f * size, 0.775f * size,
        0.67f * size, 0.805f * size
    )
    path.cubicTo(
        0.48f * size, 0.805f * size,
        0.26f * size, 0.795f * size,
        0.13f * size, 0.868f * size
    )
}
