package com.example.phantom

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BassForgeApplication
import com.example.data.AppSettings
import com.example.ui.screens.PhantomModeScreen
import com.example.ui.theme.BassForgeTheme

/**
 * Pure-black Phantom Mode surface launched either:
 * 1. Automatically when the phone sleeps (`ACTION_SCREEN_OFF`) or wakes via sensors, OR
 * 2. Automatically in foreground/background after the adjustable inactivity timeout (default 15s).
 *
 * In inactivity mode:
 * - Keeps the unlocked screen pure black and touch-ready for instant glowing-white swipe gestures.
 * - Double tap (or Back / Hold) disables Phantom Mode and restarts the inactivity countdown.
 * - Pressing the Power button once dismisses Phantom Mode without leaving the phone asleep
 *   (pulsing a brief wakeup lock and suppressing sleep-mode re-entry).
 */
class PhantomGestureActivity : ComponentActivity() {

    private var screenReceiver: PhantomScreenOffReceiver? = null
    private var briefWakeLock: PowerManager.WakeLock? = null
    private var isFromInactivity = false
    private var isFromSleepTrigger = false
    private var keepTouchBlack = false
    private var createdAtMs = 0L
    private var dismissedByPower = false
    private var dismissNotified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createdAtMs = android.os.SystemClock.elapsedRealtime()
        applyLaunchIntentFlags(intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )

        val container = (applicationContext as? BassForgeApplication)?.container
        if (container == null) {
            finish()
            return
        }

        val manualPreview = intent.getBooleanExtra(EXTRA_MANUAL_ARM_PREVIEW, false)
        // Sleep-triggered launches rely on ACTION_SCREEN_OFF / wake sensors and stay alive across
        // Android's 5s lock-delay grace window; unlocked non-sleep launches still require preview or inactivity.
        if (!isFromInactivity &&
            !isFromSleepTrigger &&
            !manualPreview &&
            !PhantomCapabilityProbe.isDeviceLocked(this) &&
            !PhantomCapabilityProbe.isDeviceAsleep(this)
        ) {
            finish()
            return
        }

        container.setPhantomScreenActive(true, fromInactivity = isFromInactivity)

        screenReceiver = PhantomScreenOffReceiver(
            onScreenOff = {
                if (isFromInactivity) {
                    // User pressed Power while Phantom Mode was shown after inactivity:
                    // Disable Phantom Mode only and pulse a brief wakeup so the phone does not stay asleep.
                    dismissedByPower = true
                    dismissNotified = true
                    container.phantomModeController.reset()
                    releaseBriefWakeLock()
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    container.onPhantomDismissedByPower()
                    finish()
                } else {
                    container.phantomModeController.sleepNow()
                    // Ignore delayed initial ACTION_SCREEN_OFF within 450ms of launching into pure-black sleep
                    val elapsedSinceCreate = android.os.SystemClock.elapsedRealtime() - createdAtMs
                    if (keepTouchBlack && elapsedSinceCreate > 450L) {
                        // User explicitly pressed Power on the pure-black Phantom sleep surface -> blank hardware panel
                        dismissedByPower = true
                        dismissNotified = true
                        releaseBriefWakeLock()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        container.onSleepPhantomPowerOffRequested()
                        finish()
                    } else {
                        releaseBriefWakeLock()
                    }
                }
            },
            onUserUnlocked = {
                if (!isFromInactivity) {
                    dismissNotified = true
                    container.phantomModeController.reset()
                    releaseBriefWakeLock()
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    container.onPhantomDismissed()
                    finish()
                }
            }
        ).also { it.register(this) }

        setContent {
            val externalMediaState by container.mediaSessionManager.state.collectAsStateWithLifecycle()
            val bassState by container.bassDspProcessor.state.collectAsStateWithLifecycle()
            val appSettings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )

            // Keep pure-black OLED screen touch-ready in inactivity mode or when explicitly enabled for sleep mode
            LaunchedEffect(appSettings.phantomKeepTouchAwakeEnabled, isFromInactivity) {
                val shouldKeepOn = isFromInactivity || appSettings.phantomKeepTouchAwakeEnabled
                keepTouchBlack = shouldKeepOn
                if (shouldKeepOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            BassForgeTheme {
                PhantomModeScreen(
                    controller = container.phantomModeController,
                    capabilityReport = container.phantomCapabilityReport,
                    externalMediaState = externalMediaState,
                    bassState = bassState,
                    hapticsEnabled = appSettings.phantomHapticsEnabled,
                    sleepArmedOnly = !isFromInactivity,
                    onMediaPrev = { container.mediaSessionManager.skipToPrevious() },
                    onMediaNext = { container.mediaSessionManager.skipToNext() },
                    onMediaPause = { container.mediaSessionManager.pause() },
                    onMediaPlay = { container.mediaSessionManager.play() },
                    onExit = {
                        dismissNotified = true
                        container.phantomModeController.reset()
                        releaseBriefWakeLock()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        if (!dismissedByPower) {
                            container.onPhantomDismissed()
                        }
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        createdAtMs = android.os.SystemClock.elapsedRealtime()
        dismissedByPower = false
        dismissNotified = false
        applyLaunchIntentFlags(intent)
        (applicationContext as? BassForgeApplication)?.container?.setPhantomScreenActive(
            active = true,
            fromInactivity = isFromInactivity
        )
    }

    private fun applyLaunchIntentFlags(launchIntent: Intent) {
        isFromInactivity = launchIntent.getBooleanExtra(EXTRA_FROM_INACTIVITY, false)
        isFromSleepTrigger = launchIntent.getBooleanExtra(EXTRA_FROM_SLEEP_TRIGGER, false)
        keepTouchBlack = launchIntent.getBooleanExtra(EXTRA_KEEP_TOUCH_BLACK, false)
        val fromSensorWake = launchIntent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false)
        val shouldWakePanel = fromSensorWake || keepTouchBlack

        configureLockscreenWindow(
            showWhenLocked = !isFromInactivity,
            turnScreenOn = shouldWakePanel
        )
        if (isFromInactivity || keepTouchBlack) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (shouldWakePanel) {
            pulseWakeScreenBriefly(holdMs = if (fromSensorWake && !keepTouchBlack) 4200L else 1200L)
        }
    }

    override fun onResume() {
        super.onResume()
        (applicationContext as? BassForgeApplication)?.container?.setPhantomScreenActive(true, fromInactivity = isFromInactivity)
    }

    override fun onDestroy() {
        releaseBriefWakeLock()
        screenReceiver?.unregister(this)
        screenReceiver = null
        val container = (applicationContext as? BassForgeApplication)?.container
        if (!dismissNotified && container != null) {
            dismissNotified = true
            container.onPhantomDismissed()
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun configureLockscreenWindow(showWhenLocked: Boolean, turnScreenOn: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(showWhenLocked)
            setTurnScreenOn(turnScreenOn)
        } else {
            if (showWhenLocked) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            }
            if (turnScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            }
        }
        val lp = window.attributes
        lp.screenBrightness = 0.004f
        window.attributes = lp
    }

    @Suppress("DEPRECATION")
    private fun pulseWakeScreenBriefly(holdMs: Long = 4200L) {
        runCatching {
            releaseBriefWakeLock()
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            briefWakeLock = pm.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "BassForgeX:PhantomSensorWake"
            ).apply {
                setReferenceCounted(false)
                acquire(holdMs)
            }
        }
    }

    private fun releaseBriefWakeLock() {
        briefWakeLock?.let { wl ->
            runCatching { if (wl.isHeld) wl.release() }
        }
        briefWakeLock = null
    }

    companion object {
        const val EXTRA_MANUAL_ARM_PREVIEW = "extra_manual_arm_preview"
        const val EXTRA_FROM_SENSOR_WAKE = "extra_from_sensor_wake"
        const val EXTRA_FROM_INACTIVITY = "extra_from_inactivity"
        const val EXTRA_FROM_SLEEP_TRIGGER = "extra_from_sleep_trigger"
        const val EXTRA_KEEP_TOUCH_BLACK = "extra_keep_touch_black"

        fun launchForSleep(
            context: Context,
            fromSensorWake: Boolean = false,
            keepTouchBlack: Boolean = true
        ) {
            val intent = Intent(context, PhantomGestureActivity::class.java).apply {
                putExtra(EXTRA_FROM_SLEEP_TRIGGER, true)
                putExtra(EXTRA_FROM_SENSOR_WAKE, fromSensorWake)
                putExtra(EXTRA_FROM_INACTIVITY, false)
                putExtra(EXTRA_KEEP_TOUCH_BLACK, keepTouchBlack)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            runCatching { context.startActivity(intent) }
        }

        fun launchForInactivity(context: Context) {
            val intent = Intent(context, PhantomGestureActivity::class.java).apply {
                putExtra(EXTRA_FROM_INACTIVITY, true)
                putExtra(EXTRA_FROM_SLEEP_TRIGGER, false)
                putExtra(EXTRA_FROM_SENSOR_WAKE, false)
                putExtra(EXTRA_KEEP_TOUCH_BLACK, true)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            runCatching { context.startActivity(intent) }
        }
    }
}
