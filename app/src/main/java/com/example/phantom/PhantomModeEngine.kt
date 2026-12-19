package com.example.phantom

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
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
    DOUBLE_TAP("Music Awake", "Double Tap")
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
    val summary: String = "Standard Android restricts third-party apps from reading kernel touchscreen input while the display is physically off. Phantom Mode arms automatically when the screen turns off using a pure black lockscreen gesture surface and closes once you unlock."
) {
    val activeModeLabel: String
        get() = when (support) {
            PhantomHardwareSupport.OEM_RESTRICTED -> "Screen-Off Lockscreen Surface (OEM Gesture Driver Restricted)"
            PhantomHardwareSupport.SOFTWARE_ALTERNATIVE -> "Screen-Off Lockscreen Surface (Android-Compatible Alternative)"
        }
}

/**
 * Probes the device honestly for screen-off gesture indicators and wake sensors.
 * Standard Android does not expose raw screen-off capacitive touch to third-party apps;
 * true kernel-level screen-off gestures (e.g., Infinix HiOS Music Gesture) are gated
 * inside OEM system firmware. This probe distinguishes OEM-present/restricted hardware
 * from generic devices without ever claiming unsupported kernel access.
 */
object PhantomCapabilityProbe {
    private val oemGestureKeywords = listOf("infinix", "tecno", "itel", "oneplus", "oppo", "realme", "vivo", "xiaomi", "redmi")
    private val wakeSensorKeywords = listOf("gesture", "wake", "tap", "pocket", "pickup", "glance", "tilt")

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

        val summary = when {
            isTranssion ->
                "$displayMfg $displayModel supports system-level screen-off gestures in OS settings, but Android blocks third-party apps from reading raw touch while the panel is powered off. Phantom Mode arms automatically when the screen turns off over the lockscreen, renders dynamic self-drawing signs on pure black, and closes when you unlock."
            oemRestricted ->
                "Vendor gesture/wake hardware detected on $displayMfg $displayModel, but raw screen-off touch is restricted to system firmware. Phantom Mode arms automatically when the phone sleeps using a pure black lockscreen surface and exits once unlocked."
            else ->
                "No public screen-off touch API is exposed on $displayMfg $displayModel. Phantom Mode arms automatically on screen-off with a pure black lockscreen surface that draws dynamic signs for ~2.5s and exits automatically when you unlock."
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

    fun isDeviceAsleep(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return !pm.isInteractive
    }

    fun isDeviceLocked(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return km.isKeyguardLocked
    }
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
 * Uses a minimum swipe threshold so light resting taps never trigger track changes.
 */
object PhantomGestureClassifier {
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

data class PhantomOverlayState(
    val isAwake: Boolean = false,
    val activeGesture: PhantomGesture? = null,
    val eventSequence: Long = 0L,
    val displayDurationMs: Long = DEFAULT_DISPLAY_DURATION_MS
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
            displayDurationMs = duration
        )
        sleepJob = scope.launch {
            delay(duration)
            _state.value = _state.value.copy(
                isAwake = false
            )
        }
    }

    fun sleepNow() {
        sleepJob?.cancel()
        sleepJob = null
        _state.value = _state.value.copy(isAwake = false)
    }

    fun reset() {
        sleepJob?.cancel()
        sleepJob = null
        _state.value = PhantomOverlayState(displayDurationMs = defaultDisplayMs)
    }
}
