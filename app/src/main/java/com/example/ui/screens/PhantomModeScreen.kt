package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.domain.model.BassEngineState
import com.example.domain.model.ExternalMediaSessionState
import com.example.phantom.PhantomCapabilityProbe
import com.example.phantom.PhantomCapabilityReport
import com.example.phantom.PhantomGesture
import com.example.phantom.PhantomGestureClassifier
import com.example.phantom.PhantomModeController
import com.example.phantom.PhantomVolumeGestureMath
import com.example.ui.components.PhantomAnimatedGlyph
import com.example.ui.components.PhantomHoldChargeRing
import com.example.ui.components.PhantomVolumeProceduralOverlay
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Infinix Hot 40i-inspired screen-off music gesture surface.
 * - Starts completely pure black (#000000) with zero permanently visible controls or text.
 * - Brief ~2.5s dim cyan/blue illumination per gesture, smoothly fading back to complete darkness.
 * - Swipe Left: Previous track | Swipe Right: Next track | Swipe Up: Pause | Swipe Down: Resume
 * - Hold 2s & slide vertically (speed-sensitive): Adjust volume | Release: Resumes black mode after 1s
 * - Double Tap, Power Button, or Back: Immediately disable Phantom Mode.
 * - No permanent wake lock, no permanent notification, restores original brightness on exit.
 */
@Composable
fun PhantomModeScreen(
    controller: PhantomModeController,
    capabilityReport: PhantomCapabilityReport,
    externalMediaState: ExternalMediaSessionState,
    bassState: BassEngineState,
    hapticsEnabled: Boolean,
    sleepArmedOnly: Boolean = false,
    isUnlocking: () -> Boolean = { false },
    onMediaPrev: () -> Unit,
    onMediaNext: () -> Unit,
    onMediaPause: () -> Unit,
    onMediaPlay: () -> Unit,
    onVolumeChanged: () -> Unit = {},
    onExit: () -> Unit
) {
    val overlayState by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val audioManager = remember(context) {
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    val minSwipePx = with(density) { 80.dp.toPx() }
    val densityFactor = density.density.coerceAtLeast(1f)
    val currentOnPrev by rememberUpdatedState(onMediaPrev)
    val currentOnNext by rememberUpdatedState(onMediaNext)
    val currentOnPause by rememberUpdatedState(onMediaPause)
    val currentOnPlay by rememberUpdatedState(onMediaPlay)
    val currentOnVolumeChanged by rememberUpdatedState(onVolumeChanged)
    val currentOnExit by rememberUpdatedState(onExit)
    val currentHapticsEnabled by rememberUpdatedState(hapticsEnabled)
    val currentIsUnlocking by rememberUpdatedState(isUnlocking)

    var hasExited by remember { mutableStateOf(false) }
    val triggerExitOnce: () -> Unit = remember {
        {
            if (!hasExited) {
                hasExited = true
                currentOnExit()
            }
        }
    }

    // System bars, lockscreen visibility, ultra-low brightness & pure-black touch-awake hygiene
    DisposableEffect(view, sleepArmedOnly) {
        val activity = context.findActivity()
        val window = activity?.window
        val originalBrightness = window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        val hadKeepScreenOn = ((window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }

        if (sleepArmedOnly && activity != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(true)
        }
        insetsController?.let { ctrl ->
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
        }
        window?.let { win ->
            if (!sleepArmedOnly) {
                win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val lp = win.attributes
            lp.screenBrightness = 0.01f
            win.attributes = lp
        }

        onDispose {
            controller.reset()
            if (sleepArmedOnly && activity != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                activity.setShowWhenLocked(false)
            }
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            window?.let { win ->
                if (!hadKeepScreenOn) {
                    win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                val lp = win.attributes
                lp.screenBrightness = originalBrightness
                win.attributes = lp
            }
        }
    }

    // Briefly lift brightness only while temporary gesture feedback is visible, then dim back to near-black
    LaunchedEffect(overlayState.isAwake, overlayState.activeGesture, overlayState.isVolumeGestureActive) {
        if (hasExited) return@LaunchedEffect
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        val lp = window.attributes
        lp.screenBrightness = when {
            !overlayState.isAwake -> 0.01f
            overlayState.isVolumeGestureActive -> 0.28f
            overlayState.activeGesture == PhantomGesture.DOUBLE_TAP -> 0.22f
            else -> 0.16f
        }
        window.attributes = lp
    }

    BackHandler { triggerExitOnce() }

    val targetAlpha = if (overlayState.isAwake && overlayState.activeGesture != null && !overlayState.isVolumeGestureActive) 1f else 0f
    val overlayAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = if (targetAlpha > 0f) {
            tween(durationMillis = 200, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))
        } else {
            tween(durationMillis = 560, easing = CubicBezierEasing(0.4f, 0f, 0.8f, 1f))
        },
        label = "phantomOverlayAlpha"
    )

    val volumeTargetAlpha = if (overlayState.isAwake && overlayState.isVolumeGestureActive) 1f else 0f
    val volumeOverlayAlpha by animateFloatAsState(
        targetValue = volumeTargetAlpha,
        animationSpec = if (volumeTargetAlpha > 0f) {
            tween(durationMillis = 220, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))
        } else {
            tween(durationMillis = 480, easing = CubicBezierEasing(0.4f, 0f, 0.8f, 1f))
        },
        label = "phantomVolumeAlpha"
    )

    var lastTapUpMs by remember { mutableLongStateOf(0L) }
    var lastTapPos by remember { mutableStateOf(Offset.Zero) }

    // 2-second hold + vertical speed-sensitive volume slide state
    var holdChargeCenter by remember { mutableStateOf(Offset.Zero) }
    var holdChargeProgress by remember { mutableFloatStateOf(0f) }
    var volumeFingerDown by remember { mutableStateOf(false) }
    var volumeFraction by remember { mutableFloatStateOf(0.5f) }
    var volumeStep by remember { mutableIntStateOf(7) }
    var maxVolumeStep by remember { mutableIntStateOf(15) }
    var volumeSignedSpeed by remember { mutableFloatStateOf(0f) }
    var volumeActivationSeq by remember { mutableLongStateOf(0L) }

    val handleGesture: (PhantomGesture) -> Unit = remember(controller) {
        { gesture ->
            if (currentHapticsEnabled) {
                haptics.performHapticFeedback(
                    if (gesture == PhantomGesture.DOUBLE_TAP) {
                        HapticFeedbackType.LongPress
                    } else {
                        HapticFeedbackType.TextHandleMove
                    }
                )
            }
            when (gesture) {
                PhantomGesture.SWIPE_LEFT -> currentOnPrev()
                PhantomGesture.SWIPE_RIGHT -> currentOnNext()
                PhantomGesture.SWIPE_UP -> currentOnPause()
                PhantomGesture.SWIPE_DOWN -> currentOnPlay()
                PhantomGesture.DOUBLE_TAP -> Unit
            }
            controller.triggerGesture(gesture)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .testTag("phantom_screen_root")
            .pointerInput(minSwipePx, sleepArmedOnly, densityFactor) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (hasExited) return@awaitEachGesture
                    val lockedAtDown = sleepArmedOnly && PhantomCapabilityProbe.isDeviceLocked(context)
                    val startPos = down.position
                    val downTimeMs = down.uptimeMillis
                    var latestPos = startPos
                    var latestTimeMs = downTimeMs
                    var dragged = false
                    var multiTouchOrCancelled = false
                    var volumeModeActivated = false
                    var lastVolPos = startPos
                    var lastVolTimeMs = downTimeMs
                    var currentMaxVol = 15
                    var lastAppliedStep = 0
                    val touchSlop = viewConfiguration.touchSlop

                    holdChargeCenter = startPos
                    holdChargeProgress = 0f

                    // 2-second hold activation job: vibrates & locks into vertical volume slide while finger stays down
                    val holdJob = coroutineScope.launch {
                        val stepMs = 20L
                        val targetMs = PhantomVolumeGestureMath.HOLD_ACTIVATE_MS
                        var elapsedMs = 0L
                        while (true) {
                            if (dragged || multiTouchOrCancelled || hasExited) {
                                holdChargeProgress = 0f
                                return@launch
                            }
                            if (elapsedMs >= targetMs) {
                                holdChargeProgress = 0f
                                volumeModeActivated = true
                                volumeFingerDown = true
                                volumeSignedSpeed = 0f
                                lastTapUpMs = 0L

                                val maxV = runCatching {
                                    audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
                                }.getOrDefault(15).coerceAtLeast(1)
                                val curV = runCatching {
                                    audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxV / 2)
                                }.getOrDefault(maxV / 2).coerceIn(0, maxV)
                                currentMaxVol = maxV
                                maxVolumeStep = maxV
                                volumeStep = curV
                                lastAppliedStep = curV
                                volumeFraction = curV.toFloat() / maxV.toFloat()
                                lastVolPos = latestPos
                                lastVolTimeMs = latestTimeMs
                                volumeActivationSeq++

                                context.triggerVolumeActivateVibration()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                controller.beginVolumeGesture()
                                return@launch
                            }
                            holdChargeProgress = PhantomVolumeGestureMath.computeHoldChargeProgress(elapsedMs)
                            delay(stepMs)
                            elapsedMs += stepMs
                        }
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size > 1) {
                                multiTouchOrCancelled = true
                                holdJob.cancel()
                                holdChargeProgress = 0f
                            }
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                multiTouchOrCancelled = true
                                holdJob.cancel()
                                holdChargeProgress = 0f
                                break
                            }
                            val prevPos = latestPos
                            val prevTimeMs = latestTimeMs
                            latestPos = change.position
                            latestTimeMs = change.uptimeMillis

                            if (volumeModeActivated && !multiTouchOrCancelled) {
                                val dyPx = latestPos.y - prevPos.y
                                val dtMs = (latestTimeMs - prevTimeMs).coerceAtLeast(4L)
                                if (kotlin.math.abs(dyPx) > 0.25f) {
                                    val deltaFrac = PhantomVolumeGestureMath.computeVolumeFractionDelta(
                                        dyPx = dyPx,
                                        dtMs = dtMs,
                                        density = densityFactor
                                    )
                                    val nextFrac = (volumeFraction + deltaFrac).coerceIn(0f, 1f)
                                    volumeFraction = nextFrac
                                    val speedNorm = PhantomVolumeGestureMath.computeSignedSpeedNormalized(
                                        dyPx = dyPx,
                                        dtMs = dtMs,
                                        density = densityFactor
                                    )
                                    volumeSignedSpeed = speedNorm
                                    val targetStep = (nextFrac * currentMaxVol).roundToInt().coerceIn(0, currentMaxVol)
                                    if (targetStep != lastAppliedStep) {
                                        lastAppliedStep = targetStep
                                        volumeStep = targetStep
                                        runCatching {
                                            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
                                        }
                                        if (currentHapticsEnabled) {
                                            context.triggerVolumeTickVibration()
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        currentOnVolumeChanged()
                                    }
                                    lastVolPos = latestPos
                                    lastVolTimeMs = latestTimeMs
                                } else if (latestTimeMs - lastVolTimeMs > 80L) {
                                    volumeSignedSpeed = 0f
                                }
                            } else if (!dragged && hypot(latestPos.x - startPos.x, latestPos.y - startPos.y) > touchSlop) {
                                dragged = true
                                holdJob.cancel()
                                holdChargeProgress = 0f
                            }

                            if (!change.pressed) {
                                if (!change.changedToUpIgnoreConsumed()) {
                                    multiTouchOrCancelled = true
                                }
                                break
                            }
                        }
                    } finally {
                        holdJob.cancel()
                        holdChargeProgress = 0f
                    }

                    val unlockedMidGesture = currentIsUnlocking() ||
                        (lockedAtDown && !PhantomCapabilityProbe.isDeviceLocked(context))

                    if (volumeModeActivated) {
                        lastTapUpMs = 0L
                        volumeFingerDown = false
                        volumeSignedSpeed = 0f
                        if (unlockedMidGesture) {
                            triggerExitOnce()
                        } else {
                            // Resume normal dark Phantom Mode exactly 1 second after finger release
                            controller.scheduleVolumeResume(PhantomVolumeGestureMath.RELEASE_RESUME_MS)
                        }
                    } else if (unlockedMidGesture || multiTouchOrCancelled) {
                        lastTapUpMs = 0L
                        if (unlockedMidGesture) {
                            triggerExitOnce()
                        }
                    } else if (dragged) {
                        val dx = latestPos.x - startPos.x
                        val dy = latestPos.y - startPos.y
                        val isBezelBrush = PhantomGestureClassifier.shouldIgnoreEdgeBrush(
                            startX = startPos.x,
                            endX = latestPos.x,
                            totalDx = dx,
                            containerWidthPx = size.width.toFloat()
                        )
                        if (!isBezelBrush) {
                            PhantomGestureClassifier.classifySwipe(dx, dy, minSwipePx)?.let { gesture ->
                                handleGesture(gesture)
                            }
                        }
                        lastTapUpMs = 0L
                    } else {
                        val dtSinceLastTap = latestTimeMs - lastTapUpMs
                        val distFromLastTap = hypot(latestPos.x - lastTapPos.x, latestPos.y - lastTapPos.y)
                        val maxDoubleTapDist = touchSlop * 4.5f
                        val maxDoubleTapTimeout = maxOf(viewConfiguration.doubleTapTimeoutMillis, 380L)
                        if (lastTapUpMs > 0L &&
                            dtSinceLastTap in 40L..maxDoubleTapTimeout &&
                            distFromLastTap <= maxDoubleTapDist
                        ) {
                            lastTapUpMs = 0L
                            if (currentHapticsEnabled) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            triggerExitOnce()
                        } else {
                            lastTapUpMs = latestTimeMs
                            lastTapPos = latestPos
                        }
                    }
                }
            }
    ) {
        // Subtle procedural charge ring while holding toward the 2-second volume activation
        if (holdChargeProgress > 0.005f && !overlayState.isVolumeGestureActive) {
            PhantomHoldChargeRing(
                center = holdChargeCenter,
                progress = holdChargeProgress
            )
        }

        // Procedural acoustic volume slide animation (holds active during slide & 1s after release)
        if (volumeOverlayAlpha > 0.004f) {
            PhantomVolumeProceduralOverlay(
                volumeFraction = volumeFraction,
                volumeStep = volumeStep,
                maxVolumeStep = maxVolumeStep,
                signedSpeed = volumeSignedSpeed,
                isFingerDown = volumeFingerDown,
                activationSequence = volumeActivationSeq,
                overlayAlpha = volumeOverlayAlpha
            )
        }

        // Only draw dimmed elements while waking/fading; pure #000000 black while asleep
        if (overlayAlpha > 0.004f && overlayState.activeGesture != null) {
            val activeGesture = overlayState.activeGesture ?: return@Box

            // Subtle soft white ambient bloom directly behind the glowing white sign (no rings, no panels)
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = overlayAlpha }
            ) {
                val glowRadius = size.minDimension * 0.40f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (activeGesture == PhantomGesture.DOUBLE_TAP) 0.08f else 0.11f),
                            Color.White.copy(alpha = 0.03f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = glowRadius
                    ),
                    radius = glowRadius,
                    center = center
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(24.dp)
                    .graphicsLayer { alpha = overlayAlpha }
            ) {
                // Top minimal chrome — visible ONLY during brief double-tap wake, fades back to black
                if (activeGesture == PhantomGesture.DOUBLE_TAP) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.28f)),
                            modifier = Modifier.testTag("phantom_mode_badge")
                        ) {
                            Text(
                                text = capabilityReport.support.badgeText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 0.8.sp,
                                    fontSize = 10.sp
                                ),
                                color = CyanAccent.copy(alpha = 0.72f),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }

                        Surface(
                            onClick = triggerExitOnce,
                            shape = CircleShape,
                            color = Color(0xFF07111F).copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, MetallicSilver.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("phantom_exit_button")
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Exit Phantom Mode",
                                        tint = MetallicSilver.copy(alpha = 0.78f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "EXIT",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MetallicSilver.copy(alpha = 0.78f)
                                    )
                                }
                            }
                        }
                    }
                }

                // Center transient gesture icon OR minimal woken music glance
                AnimatedContent(
                    targetState = activeGesture to overlayState.eventSequence,
                    transitionSpec = {
                        (fadeIn(tween(180)) + scaleIn(initialScale = 0.90f, animationSpec = tween(220)))
                            .togetherWith(fadeOut(tween(140)))
                    },
                    modifier = Modifier.align(Alignment.Center),
                    label = "phantomGestureContent"
                ) { (gesture, _) ->
                    if (gesture == PhantomGesture.DOUBLE_TAP) {
                        PhantomWakeGlance(
                            externalMediaState = externalMediaState,
                            bassState = bassState,
                            onPrev = { handleGesture(PhantomGesture.SWIPE_LEFT) },
                            onPause = { handleGesture(PhantomGesture.SWIPE_UP) },
                            onPlay = { handleGesture(PhantomGesture.SWIPE_DOWN) },
                            onNext = { handleGesture(PhantomGesture.SWIPE_RIGHT) }
                        )
                    } else {
                        PhantomGestureSymbol(
                            gesture = gesture,
                            eventSequence = overlayState.eventSequence
                        )
                    }
                }

                // Subtle bottom direction hint ONLY while woken via double-tap
                if (activeGesture == PhantomGesture.DOUBLE_TAP) {
                    Text(
                        text = "← Prev   •   → Next   •   ↑ Pause   •   ↓ Play   •   Hold 2s: Volume   •   Double Tap: Exit",
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.4.sp),
                        color = TextMuted.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PhantomGestureSymbol(
    gesture: PhantomGesture,
    eventSequence: Long
) {
    val labelReveal = remember(gesture, eventSequence) { Animatable(0f) }
    LaunchedEffect(gesture, eventSequence) {
        labelReveal.snapTo(0f)
        labelReveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 420,
                delayMillis = 180,
                easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
            )
        )
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.testTag("phantom_overlay_symbol")
    ) {
        PhantomAnimatedGlyph(
            gesture = gesture,
            eventSequence = eventSequence,
            size = 244.dp,
            modifier = Modifier.testTag("phantom_animated_glyph")
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = gesture.actionLabel.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                letterSpacing = (2.0f + labelReveal.value * 1.4f).sp,
                fontWeight = FontWeight.Medium
            ),
            color = Color.White.copy(alpha = 0.88f * labelReveal.value),
            modifier = Modifier
                .graphicsLayer {
                    translationY = (1f - labelReveal.value) * 8f
                }
                .testTag("phantom_gesture_label")
        )
    }
}

@Composable
private fun PhantomWakeGlance(
    externalMediaState: ExternalMediaSessionState,
    bassState: BassEngineState,
    onPrev: () -> Unit,
    onPause: () -> Unit,
    onPlay: () -> Unit,
    onNext: () -> Unit
) {
    val isPlaying = externalMediaState.isPlaying
    val title = if (externalMediaState.hasActiveSession) externalMediaState.title else "Phantom Mode Ready"
    val subtitle = when {
        externalMediaState.hasActiveSession -> "${externalMediaState.artist} • ${externalMediaState.appName}"
        bassState.isEnabled -> "Bass Engine Active • ${bassState.centerHz.toInt()} Hz"
        else -> "Music continues while screen sleeps"
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .widthIn(max = 320.dp)
            .padding(horizontal = 16.dp)
            .testTag("phantom_wake_panel")
    ) {
        // Subtle official logo mark + status label
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.bassforge_logo_mark),
                contentDescription = "BASSFORGE X official logo",
                contentScale = ContentScale.Fit,
                alpha = if (bassState.isEnabled) 0.90f else 0.45f,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = if (bassState.isEnabled) "BASSFORGE X • ON" else "BASSFORGE X • STANDBY",
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
                color = CyanAccent.copy(alpha = 0.72f)
            )
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
            color = TextPrimary.copy(alpha = 0.82f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary.copy(alpha = 0.60f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(22.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onPrev,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, CyanAccent.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = MetallicSilver.copy(alpha = 0.80f),
                    modifier = Modifier.size(26.dp)
                )
            }

            IconButton(
                onClick = { if (isPlaying) onPause() else onPlay() },
                modifier = Modifier
                    .size(62.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ElectricBlue.copy(alpha = 0.16f))
                    .border(1.dp, ElectricBlue.copy(alpha = 0.62f), RoundedCornerShape(6.dp))
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Resume",
                    tint = CyanAccent.copy(alpha = 0.92f),
                    modifier = Modifier.size(30.dp)
                )
            }

            IconButton(
                onClick = onNext,
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, CyanAccent.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next track",
                    tint = MetallicSilver.copy(alpha = 0.80f),
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Suppress("DEPRECATION")
private fun Context.resolveVibrator(): Vibrator? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
}.getOrNull()

private fun Context.triggerVolumeActivateVibration() {
    runCatching {
        val vib = resolveVibrator() ?: return@runCatching
        if (!vib.hasVibrator()) return@runCatching
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(75L, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(75L)
        }
    }
}

private fun Context.triggerVolumeTickVibration() {
    runCatching {
        val vib = resolveVibrator() ?: return@runCatching
        if (!vib.hasVibrator()) return@runCatching
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vib.vibrate(VibrationEffect.createOneShot(12L, 80))
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(12L)
        }
    }
}
