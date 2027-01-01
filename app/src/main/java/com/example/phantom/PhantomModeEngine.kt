package com.example.phantom

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class PhantomGesture(
    val actionLabel: String,
    val directionLabel: String
) {
    SWIPE_LEFT("Previous", "Swipe Left"),
    SWIPE_RIGHT("Next", "Swipe Right"),
    SWIPE_UP("Paused", "Swipe Up"),
    SWIPE_DOWN("Resumed", "Swipe Down"),
    DOUBLE_TAP("Disable Phantom", "Double Tap")
}

enum class PhantomHardwareSupport(val badgeText: String) {
    OEM_RESTRICTED("OEM HW • RESTRICTED"),
    SOFTWARE_ALTERNATIVE("BLACK SCREEN ALT")
}

data class PhantomCapabilityReport(
    val support: PhantomHardwareSupport = PhantomHardwareSupport.SOFTWARE_ALTERNATIVE,
    val manufacturer: String = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
    val model: String = Build.MODEL,
    val isInfinixOrTranssion: Boolean = false,
    val hasProximitySensor: Boolean = false,
    val hasSignificantMotionSensor: Boolean = false,
    val detectedWakeSensors: List<String> = emptyList(),
    val summary: String = "Uses Android's lockscreen overlay, pure-black OLED sleep mode, and real wake sensors so music gestures work while locked without root."
) {
    val displayDeviceName: String
        get() = PhantomCapabilityProbe.formatDeviceName(manufacturer, model)

    val activeModeLabel: String
        get() = when (support) {
            PhantomHardwareSupport.OEM_RESTRICTED -> "Lockscreen + Sensor Wake Ready ($displayDeviceName)"
            PhantomHardwareSupport.SOFTWARE_ALTERNATIVE -> "Lockscreen + Black-Screen Sleep Mode ($displayDeviceName)"
        }

    fun statusBadge(overlayGranted: Boolean): String = if (overlayGranted) {
        "READY • OVERLAY ON"
    } else {
        "ALLOW OVERLAY"
    }
}

/**
 * Probes the device honestly for screen-off gesture indicators, wake sensors,
 * and overlay permission status (`SYSTEM_ALERT_WINDOW`) needed on Android 10-14
 * to launch Phantom Mode over the lockscreen when the screen turns off.
 */
object PhantomCapabilityProbe {
    private val oemGestureKeywords = listOf("infinix", "tecno", "itel", "oneplus", "oppo", "realme", "vivo", "xiaomi", "redmi")
    private val wakeSensorKeywords = listOf("gesture", "wake", "tap", "pocket", "pickup", "glance", "tilt")

    fun formatDeviceName(manufacturer: String, model: String): String {
        val mfg = manufacturer.trim()
        val mod = model.trim()
        if (mfg.isBlank()) return mod.ifBlank { "Android Device" }
        if (mod.isBlank()) return mfg
        return if (mod.startsWith(mfg, ignoreCase = true)) mod else "$mfg $mod"
    }

    fun probe(context: Context): PhantomCapabilityReport {
        val mfgRaw = Build.MANUFACTURER.orEmpty().lowercase()
        val brandRaw = Build.BRAND.orEmpty().lowercase()
        val isTranssion = mfgRaw.contains("infinix") || mfgRaw.contains("tecno") || mfgRaw.contains("itel") ||
            brandRaw.contains("infinix") || brandRaw.contains("tecno") || brandRaw.contains("itel")
        val hasOemLineage = oemGestureKeywords.any { mfgRaw.contains(it) || brandRaw.contains(it) }

        val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasProximity = runCatching { sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY) != null }.getOrDefault(false)
        val hasSigMotion = runCatching { sensorManager?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) != null }.getOrDefault(false)

        val wakeSensors = runCatching {
            sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty()
                .filter { sensor ->
                    val name = sensor.name.orEmpty().lowercase()
                    wakeSensorKeywords.any { kw -> name.contains(kw) }
                }
                .map { it.name }
                .distinct()
                .take(4)
        }.getOrDefault(emptyList())

        val oemRestricted = hasOemLineage || wakeSensors.isNotEmpty()
        val support = if (oemRestricted) {
            PhantomHardwareSupport.OEM_RESTRICTED
        } else {
            PhantomHardwareSupport.SOFTWARE_ALTERNATIVE
        }

        val displayMfg = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }.ifBlank { "Android" }
        val displayModel = Build.MODEL.orEmpty()
        val cleanName = formatDeviceName(displayMfg, displayModel)

        val summary = when {
            isTranssion ->
                "$cleanName locks raw screen-off touch inside HiOS firmware, so BASSFORGE X uses Display over other apps, pure-black OLED sleep mode, and real proximity/motion wake sensors to give you non-root gestures right on the locked screen."
            oemRestricted ->
                "$cleanName restricts raw screen-off touch to system firmware. BASSFORGE X uses Display over other apps, pure-black lockscreen sleep mode, and real wake sensors so gestures work seamlessly while locked."
            else ->
                "On $cleanName, BASSFORGE X uses Display over other apps, pure-black lockscreen sleep mode, and wake sensors to run glowing-white self-drawing gestures while locked."
        }

        return PhantomCapabilityReport(
            support = support,
            manufacturer = displayMfg,
            model = displayModel,
            isInfinixOrTranssion = isTranssion,
            hasProximitySensor = hasProximity,
            hasSignificantMotionSensor = hasSigMotion,
            detectedWakeSensors = wakeSensors,
            summary = summary
        )
    }

    fun canDrawOverlays(context: Context): Boolean {
        return runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)
    }

    fun isDeviceAsleep(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return !pm.isInteractive
    }

    fun isDeviceLocked(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isKeyguardLocked
    }

    /**
     * Determines whether Phantom Mode should arm when the phone enters sleep (`ACTION_SCREEN_OFF`).
     * Arms if Bass Engine is ON, MediaSession or Android AudioManager reports playback, or
     * the user was actively in the app / Phantom screen when locking the phone.
     */
    fun shouldArmSleepPhantom(
        isAppOpened: Boolean,
        sleepTriggerEnabled: Boolean,
        bassEnabled: Boolean,
        mediaSessionPlaying: Boolean,
        systemMusicActive: Boolean,
        inAppForeground: Boolean,
        inAppPhantomOpen: Boolean
    ): Boolean {
        if (!isAppOpened || !sleepTriggerEnabled) return false
        return bassEnabled || mediaSessionPlaying || systemMusicActive || inAppForeground || inAppPhantomOpen
    }
}

/**
 * Pure filter logic for proximity wave & lift-wake triggers so pocket presses
 * and rapid vibrations never falsely illuminate the locked screen.
 */
object PhantomSensorWakeFilter {
    const val MIN_WAVE_COVER_MS = 120L
    const val MAX_WAVE_COVER_MS = 950L
    const val WAKE_COOLDOWN_MS = 1800L
    const val LIFT_DELTA_THRESHOLD_MPS2 = 2.4f

    fun shouldTriggerWaveWake(
        coverDurationMs: Long,
        timeSinceLastWakeMs: Long
    ): Boolean {
        if (timeSinceLastWakeMs < WAKE_COOLDOWN_MS) return false
        return coverDurationMs in MIN_WAVE_COVER_MS..MAX_WAVE_COVER_MS
    }

    fun shouldTriggerMotionWake(
        timeSinceLastWakeMs: Long
    ): Boolean = timeSinceLastWakeMs >= WAKE_COOLDOWN_MS

    fun shouldTriggerLiftWake(
        accelDeltaMps2: Float,
        timeSinceLastWakeMs: Long
    ): Boolean = timeSinceLastWakeMs >= WAKE_COOLDOWN_MS && accelDeltaMps2 >= LIFT_DELTA_THRESHOLD_MPS2
}

/**
 * Monitors real device Proximity, Significant Motion, and Accelerometer pickup sensors strictly while
 * the screen is locked/asleep and Phantom Mode is armed. Zero battery drain when unlocked.
 */
class PhantomSensorWakeMonitor(
    context: Context,
    private val onWakeTriggered: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val sigMotionSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var registered = false
    private var nearStartMs = 0L
    private var lastWakeMs = 0L
    private var hasAccelBaseline = false
    private var accelSampleCount = 0
    private var lastAx = 0f
    private var lastAy = 0f
    private var lastAz = 0f
    private val maxRange = proximitySensor?.maximumRange ?: 5f

    private val triggerListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            val now = SystemClock.elapsedRealtime()
            if (PhantomSensorWakeFilter.shouldTriggerMotionWake(now - lastWakeMs)) {
                lastWakeMs = now
                onWakeTriggered()
            }
            if (registered && sigMotionSensor != null) {
                runCatching { sensorManager?.requestTriggerSensor(this, sigMotionSensor) }
            }
        }
    }

    fun start() {
        val sm = sensorManager ?: return
        if (registered) return
        registered = true
        nearStartMs = 0L
        hasAccelBaseline = false
        accelSampleCount = 0
        if (proximitySensor != null) {
            runCatching {
                sm.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        if (accelSensor != null) {
            runCatching {
                sm.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
        if (sigMotionSensor != null) {
            runCatching {
                sm.requestTriggerSensor(triggerListener, sigMotionSensor)
            }
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        nearStartMs = 0L
        hasAccelBaseline = false
        accelSampleCount = 0
        sensorManager?.let { sm ->
            runCatching { sm.unregisterListener(this) }
            if (sigMotionSensor != null) {
                runCatching { sm.cancelTriggerSensor(triggerListener, sigMotionSensor) }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val e = event ?: return
        when (e.sensor?.type) {
            Sensor.TYPE_PROXIMITY -> {
                if (e.values.isEmpty()) return
                val dist = e.values[0]
                val isNear = dist < maxRange.coerceAtMost(5f) && dist < 3.5f
                val now = SystemClock.elapsedRealtime()
                if (isNear) {
                    if (nearStartMs == 0L) nearStartMs = now
                } else if (nearStartMs > 0L) {
                    val coveredMs = now - nearStartMs
                    nearStartMs = 0L
                    if (PhantomSensorWakeFilter.shouldTriggerWaveWake(coveredMs, now - lastWakeMs)) {
                        lastWakeMs = now
                        onWakeTriggered()
                    }
                }
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (e.values.size < 3) return
                val ax = e.values[0]
                val ay = e.values[1]
                val az = e.values[2]
                if (!hasAccelBaseline) {
                    lastAx = ax
                    lastAy = ay
                    lastAz = az
                    hasAccelBaseline = true
                    accelSampleCount = 1
                    return
                }
                accelSampleCount++
                val delta = kotlin.math.sqrt(
                    ((ax - lastAx) * (ax - lastAx) +
                        (ay - lastAy) * (ay - lastAy) +
                        (az - lastAz) * (az - lastAz)).toDouble()
                ).toFloat()
                // Smooth low-pass reference toward gravity orientation
                lastAx = lastAx * 0.72f + ax * 0.28f
                lastAy = lastAy * 0.72f + ay * 0.28f
                lastAz = lastAz * 0.72f + az * 0.28f
                val now = SystemClock.elapsedRealtime()
                if (accelSampleCount >= 3 &&
                    PhantomSensorWakeFilter.shouldTriggerLiftWake(delta, now - lastWakeMs)
                ) {
                    lastWakeMs = now
                    onWakeTriggered()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/**
 * Listens for screen-off and device-unlock broadcasts so Phantom Mode only arms
 * while the phone is asleep or locked, and automatically stands down once unlocked.
 */
class PhantomScreenOffReceiver(
    private val onScreenOff: () -> Unit,
    private val onScreenOn: () -> Unit = {},
    private val onUserUnlocked: () -> Unit = {}
) : BroadcastReceiver() {

    private var registered = false

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SCREEN_OFF -> onScreenOff()
            Intent.ACTION_SCREEN_ON -> onScreenOn()
            Intent.ACTION_USER_PRESENT -> onUserUnlocked()
        }
    }

    fun register(context: Context) {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context.applicationContext,
                this,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            registered = true
        }
    }

    fun unregister(context: Context) {
        if (!registered) return
        runCatching { context.applicationContext.unregisterReceiver(this) }
        registered = false
    }
}

/**
 * Pure gesture classifier converting a single drag delta into a PhantomGesture.
 * Uses a minimum swipe threshold so light resting taps never trigger track changes,
 * and rejects short drags confined to the outer left/right edge strip where
 * side-mounted fingerprint sensors (e.g. TECNO KL4 Power/Fingerprint key) sit.
 */
object PhantomGestureClassifier {
    private const val EDGE_STRIP_RATIO = 0.16f
    private const val MIN_CROSS_BEZEL_SWIPE_RATIO = 0.28f

    fun shouldIgnoreEdgeBrush(
        startX: Float,
        endX: Float,
        totalDx: Float,
        containerWidthPx: Float
    ): Boolean {
        if (containerWidthPx <= 0f) return false
        val rightEdgeStart = containerWidthPx * (1f - EDGE_STRIP_RATIO)
        val leftEdgeEnd = containerWidthPx * EDGE_STRIP_RATIO
        val confinedToRightEdge = startX >= rightEdgeStart && endX >= rightEdgeStart
        val confinedToLeftEdge = startX <= leftEdgeEnd && endX <= leftEdgeEnd
        return (confinedToRightEdge || confinedToLeftEdge) &&
            abs(totalDx) < containerWidthPx * MIN_CROSS_BEZEL_SWIPE_RATIO
    }

    fun classifySwipe(
        totalDx: Float,
        totalDy: Float,
        minDistancePx: Float
    ): PhantomGesture? {
        val absX = abs(totalDx)
        val absY = abs(totalDy)
        if (absX < minDistancePx && absY < minDistancePx) return null

        return if (absX > absY) {
            if (totalDx < 0f) PhantomGesture.SWIPE_LEFT else PhantomGesture.SWIPE_RIGHT
        } else {
            if (totalDy < 0f) PhantomGesture.SWIPE_UP else PhantomGesture.SWIPE_DOWN
        }
    }
}

/**
 * Pure speed-sensitive volume math for Phantom Mode's 2-second hold + vertical slide gesture.
 */
object PhantomVolumeGestureMath {
    const val HOLD_ACTIVATE_MS = 2000L
    const val RELEASE_RESUME_MS = 1000L
    const val CHARGE_SHOW_DELAY_MS = 380L
    const val DEFAULT_FULL_SWEEP_DP = 250f

    /**
     * Converts vertical pointer delta (negative dyPx = slide UP = increase volume)
     * and delta time into a smooth fractional volume change in [-1f, 1f].
     * Slow drags allow fine precision; fast slides scale up smoothly up to ~3.4x.
     */
    fun computeVolumeFractionDelta(
        dyPx: Float,
        dtMs: Long,
        density: Float,
        fullSweepDp: Float = DEFAULT_FULL_SWEEP_DP
    ): Float {
        if (dyPx == 0f || density <= 0f || fullSweepDp <= 0f) return 0f
        val dyDp = -dyPx / density // positive when sliding up
        val dtSec = dtMs.coerceIn(4L, 120L) / 1000f
        val speedDpPerSec = abs(dyDp) / dtSec
        val speedMultiplier = 0.75f + (speedDpPerSec / 400f).coerceIn(0f, 2.65f)
        return (dyDp / fullSweepDp) * speedMultiplier
    }

    /**
     * Returns signed normalized vertical speed in [-1f, 1f]:
     * positive = sliding up (louder), negative = sliding down (quieter).
     */
    fun computeSignedSpeedNormalized(
        dyPx: Float,
        dtMs: Long,
        density: Float
    ): Float {
        if (dyPx == 0f || density <= 0f) return 0f
        val dyDp = -dyPx / density
        val dtSec = dtMs.coerceIn(4L, 120L) / 1000f
        val speedNorm = (abs(dyDp) / dtSec / 850f).coerceIn(0f, 1f)
        return if (dyDp > 0f) speedNorm else -speedNorm
    }

    /**
     * Computes progress [0f..1f] for the subtle pre-activation charge indicator during the 2s hold.
     */
    fun computeHoldChargeProgress(elapsedMs: Long): Float {
        if (elapsedMs < CHARGE_SHOW_DELAY_MS) return 0f
        return ((elapsedMs - CHARGE_SHOW_DELAY_MS).toFloat() /
            (HOLD_ACTIVATE_MS - CHARGE_SHOW_DELAY_MS).toFloat()).coerceIn(0f, 1f)
    }
}

data class PhantomOverlayState(
    val isAwake: Boolean = false,
    val activeGesture: PhantomGesture? = null,
    val eventSequence: Long = 0L,
    val displayDurationMs: Long = DEFAULT_DISPLAY_DURATION_MS,
    val isVolumeGestureActive: Boolean = false
) {
    companion object {
        const val DEFAULT_DISPLAY_DURATION_MS = 2500L
        const val WAKE_DISPLAY_DURATION_MS = 2800L
    }
}

/**
 * Coordinates Phantom Mode's temporary wake & automatic return-to-black lifecycle.
 * - Starts completely asleep (isAwake = false).
 * - Every new gesture restarts the 2.5s (2.8s for double-tap wake) visibility timer cleanly.
 * - Holds awake continuously while the 2s volume slide gesture is active, then resumes
 *   pure-black Phantom Mode 1 second after finger release.
 * - Never keeps the display illuminated permanently.
 */
class PhantomModeController(
    private val scope: CoroutineScope,
    private val defaultDisplayMs: Long = PhantomOverlayState.DEFAULT_DISPLAY_DURATION_MS,
    private val wakeDisplayMs: Long = PhantomOverlayState.WAKE_DISPLAY_DURATION_MS
) {
    private val _state = MutableStateFlow(PhantomOverlayState(displayDurationMs = defaultDisplayMs))
    val state: StateFlow<PhantomOverlayState> = _state.asStateFlow()

    private var sleepJob: Job? = null

    fun triggerGesture(gesture: PhantomGesture) {
        val duration = if (gesture == PhantomGesture.DOUBLE_TAP) wakeDisplayMs else defaultDisplayMs
        sleepJob?.cancel()
        val nextSeq = _state.value.eventSequence + 1L
        _state.value = PhantomOverlayState(
            isAwake = true,
            activeGesture = gesture,
            eventSequence = nextSeq,
            displayDurationMs = duration,
            isVolumeGestureActive = false
        )
        sleepJob = scope.launch {
            delay(duration)
            _state.value = _state.value.copy(
                isAwake = false,
                isVolumeGestureActive = false
            )
        }
    }

    fun beginVolumeGesture() {
        sleepJob?.cancel()
        sleepJob = null
        val nextSeq = _state.value.eventSequence + 1L
        _state.value = _state.value.copy(
            isAwake = true,
            activeGesture = null,
            eventSequence = nextSeq,
            isVolumeGestureActive = true
        )
    }

    fun scheduleVolumeResume(delayMs: Long = PhantomVolumeGestureMath.RELEASE_RESUME_MS) {
        sleepJob?.cancel()
        sleepJob = scope.launch {
            delay(delayMs)
            _state.value = _state.value.copy(
                isAwake = false,
                isVolumeGestureActive = false
            )
        }
    }

    fun sleepNow() {
        sleepJob?.cancel()
        sleepJob = null
        _state.value = _state.value.copy(isAwake = false, isVolumeGestureActive = false)
    }

    fun reset() {
        sleepJob?.cancel()
        sleepJob = null
        _state.value = PhantomOverlayState(displayDurationMs = defaultDisplayMs)
    }
}
