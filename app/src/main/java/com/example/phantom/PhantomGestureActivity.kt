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
    private var dismissedByPower = false
    private var dismissNotified = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isFromInactivity = intent.getBooleanExtra(EXTRA_FROM_INACTIVITY, false)
        val fromSensorWake = intent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false)
        val manualPreview = intent.getBooleanExtra(EXTRA_MANUAL_ARM_PREVIEW, false)

        configureLockscreenWindow(
            showWhenLocked = !isFromInactivity,
            turnScreenOn = fromSensorWake
        )
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )

        val container = (applicationContext as? BassForgeApplication)?.container
        if (container == null) {
            finish()
            return
        }

        // Sleep-triggered launches only stay alive while locked/asleep; inactivity launches stay on unlocked screen
        if (!isFromInactivity &&
            !manualPreview &&
            !PhantomCapabilityProbe.isDeviceLocked(this) &&
            !PhantomCapabilityProbe.isDeviceAsleep(this)
        ) {
            finish()
            return
        }

        container.setPhantomScreenActive(true, fromInactivity = isFromInactivity)

        if (isFromInactivity) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (fromSensorWake) {
            pulseWakeScreenBriefly()
        }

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
                    releaseBriefWakeLock()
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
                if (isFromInactivity || appSettings.phantomKeepTouchAwakeEnabled) {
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
        isFromInactivity = intent.getBooleanExtra(EXTRA_FROM_INACTIVITY, false)
        val sensorWake = intent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false)
        dismissedByPower = false
        dismissNotified = false
        configureLockscreenWindow(showWhenLocked = !isFromInactivity, turnScreenOn = sensorWake)
        if (isFromInactivity) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        if (sensorWake) {
            pulseWakeScreenBriefly()
        }
        (applicationContext as? BassForgeApplication)?.container?.setPhantomScreenActive(true, fromInactivity = isFromInactivity)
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
            }
        }
        val lp = window.attributes
        lp.screenBrightness = 0.006f
        window.attributes = lp
    }

    @Suppress("DEPRECATION")
    private fun pulseWakeScreenBriefly() {
        runCatching {
            releaseBriefWakeLock()
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            briefWakeLock = pm.newWakeLock(
                PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "BassForgeX:PhantomSensorWake"
            ).apply {
                setReferenceCounted(false)
                acquire(4200L)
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

        fun launchForSleep(context: Context, fromSensorWake: Boolean = false) {
            val intent = Intent(context, PhantomGestureActivity::class.java).apply {
                putExtra(EXTRA_FROM_SENSOR_WAKE, fromSensorWake)
                putExtra(EXTRA_FROM_INACTIVITY, false)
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
                putExtra(EXTRA_FROM_SENSOR_WAKE, false)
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
