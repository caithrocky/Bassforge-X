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
 * Lockscreen-capable pure-black Phantom Mode surface launched automatically when
 * the phone sleeps (ACTION_SCREEN_OFF) or wakes via Proximity/Motion sensors.
 * - Shows over the lockscreen without unlocking (setShowWhenLocked).
 * - Optional pure-black OLED Keep-Touch-Ready mode keeps swipes instant while looking completely off.
 * - Sensor-wake mode acquires only a brief 4s wakeup lock and lets the screen sleep naturally after.
 * - Automatically clears flags, stops sensors, and finishes the moment the phone unlocks (ACTION_USER_PRESENT).
 */
class PhantomGestureActivity : ComponentActivity() {

    private var unlockReceiver: PhantomScreenOffReceiver? = null
    private var briefWakeLock: PowerManager.WakeLock? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockscreenWindow(turnScreenOn = intent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false))
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK)
        )

        val container = (applicationContext as? BassForgeApplication)?.container
        if (container == null) {
            finish()
            return
        }

        // Only stay alive while phone is asleep / locked
        if (!intent.getBooleanExtra(EXTRA_MANUAL_ARM_PREVIEW, false) &&
            !PhantomCapabilityProbe.isDeviceLocked(this) &&
            !PhantomCapabilityProbe.isDeviceAsleep(this)
        ) {
            finish()
            return
        }

        if (intent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false)) {
            pulseWakeScreenBriefly()
        }

        unlockReceiver = PhantomScreenOffReceiver(
            onScreenOff = {
                container.phantomModeController.sleepNow()
                releaseBriefWakeLock()
            },
            onUserUnlocked = {
                container.phantomModeController.reset()
                releaseBriefWakeLock()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                finish()
            }
        ).also { it.register(this) }

        setContent {
            val externalMediaState by container.mediaSessionManager.state.collectAsStateWithLifecycle()
            val bassState by container.bassDspProcessor.state.collectAsStateWithLifecycle()
            val appSettings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )

            // Pure-black OLED Keep-Touch-Ready flag lives ONLY while locked & explicitly enabled
            LaunchedEffect(appSettings.phantomKeepTouchAwakeEnabled) {
                if (appSettings.phantomKeepTouchAwakeEnabled) {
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
                    sleepArmedOnly = true,
                    onMediaPrev = { container.mediaSessionManager.skipToPrevious() },
                    onMediaNext = { container.mediaSessionManager.skipToNext() },
                    onMediaPause = { container.mediaSessionManager.pause() },
                    onMediaPlay = { container.mediaSessionManager.play() },
                    onExit = {
                        container.phantomModeController.reset()
                        releaseBriefWakeLock()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val sensorWake = intent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false)
        configureLockscreenWindow(turnScreenOn = sensorWake)
        if (sensorWake) {
            pulseWakeScreenBriefly()
        }
    }

    override fun onDestroy() {
        releaseBriefWakeLock()
        unlockReceiver?.unregister(this)
        unlockReceiver = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun configureLockscreenWindow(turnScreenOn: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(turnScreenOn)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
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

        fun launchForSleep(context: Context, fromSensorWake: Boolean = false) {
            val intent = Intent(context, PhantomGestureActivity::class.java).apply {
                putExtra(EXTRA_FROM_SENSOR_WAKE, fromSensorWake)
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
