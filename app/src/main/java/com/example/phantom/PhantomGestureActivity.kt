package com.example.phantom

import android.app.ActivityOptions
import android.app.PendingIntent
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
    private var exitedByUser = false
    private var exitedAtMs = 0L
    private var wasKeyguardLocked = false
    private var hasHadWindowFocus = false
    @Volatile
    private var unlockingInProgress = false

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
                val elapsedSinceCreate = android.os.SystemClock.elapsedRealtime() - createdAtMs
                if (isFromInactivity) {
                    // User pressed Power while Phantom Mode was shown after inactivity:
                    // Disable Phantom Mode only and pulse a brief wakeup so the phone does not stay asleep.
                    if (elapsedSinceCreate > 400L) {
                        dismissedByPower = true
                        dismissNotified = true
                        container.phantomModeController.reset()
                        releaseBriefWakeLock()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        container.onPhantomDismissedByPower()
                        finish()
                    }
                } else {
                    container.phantomModeController.sleepNow()
                    // Ignore delayed initial ACTION_SCREEN_OFF within 1800ms of launching into pure-black sleep
                    if (keepTouchBlack && elapsedSinceCreate > 1800L && (hasHadWindowFocus || elapsedSinceCreate > 2600L)) {
                        // User explicitly pressed Power on the pure-black Phantom sleep surface -> blank hardware panel
                        dismissedByPower = true
                        dismissNotified = true
                        releaseBriefWakeLock()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        container.onSleepPhantomPowerOffRequested()
                        finish()
                    } else if (!keepTouchBlack && elapsedSinceCreate > 1800L) {
                        releaseBriefWakeLock()
                    }
                }
            },
            onUserUnlocked = {
                updateLockStateAndDismissIfUnlocked(forceDismissOnUnlock = true)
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
                    if (!isFromInactivity && briefWakeLock?.isHeld != true) {
                        pulseWakeScreenBriefly(holdMs = 300_000L)
                    }
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (!isFromInactivity) {
                        releaseBriefWakeLock()
                    }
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
                    isUnlocking = { unlockingInProgress },
                    onMediaPrev = { container.mediaSessionManager.skipToPrevious() },
                    onMediaNext = { container.mediaSessionManager.skipToNext() },
                    onMediaPause = { container.mediaSessionManager.pause() },
                    onMediaPlay = { container.mediaSessionManager.play() },
                    onVolumeChanged = { container.volumeEnhancementEngine.refreshSystemVolume() },
                    onExit = {
                        exitedByUser = true
                        exitedAtMs = android.os.SystemClock.elapsedRealtime()
                        dismissNotified = true
                        val wasFromSleep = !isFromInactivity
                        container.phantomModeController.reset()
                        releaseBriefWakeLock()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        val lp = window.attributes
                        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                        window.attributes = lp
                        if (!dismissedByPower) {
                            container.onPhantomDismissed(
                                exitedByUser = true,
                                wakeFromSleep = wasFromSleep
                            )
                        }
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val container = (applicationContext as? BassForgeApplication)?.container
        val sinceExitMs = android.os.SystemClock.elapsedRealtime() - exitedAtMs
        if (exitedByUser && sinceExitMs < 5000L) {
            finish()
            return
        }
        if (container?.isPhantomReentrySuppressed() == true) {
            finish()
            return
        }
        setIntent(intent)
        createdAtMs = android.os.SystemClock.elapsedRealtime()
        dismissedByPower = false
        dismissNotified = false
        exitedByUser = false
        applyLaunchIntentFlags(intent)
        container?.setPhantomScreenActive(
            active = true,
            fromInactivity = isFromInactivity
        )
    }

    private fun applyLaunchIntentFlags(launchIntent: Intent) {
        isFromInactivity = launchIntent.getBooleanExtra(EXTRA_FROM_INACTIVITY, false)
        isFromSleepTrigger = launchIntent.getBooleanExtra(EXTRA_FROM_SLEEP_TRIGGER, false)
        keepTouchBlack = launchIntent.getBooleanExtra(EXTRA_KEEP_TOUCH_BLACK, false)
        val fromSensorWake = launchIntent.getBooleanExtra(EXTRA_FROM_SENSOR_WAKE, false)
        val shouldWakePanel = !isFromInactivity && (fromSensorWake || keepTouchBlack)
        wasKeyguardLocked = PhantomCapabilityProbe.isDeviceLocked(this)
        unlockingInProgress = false
        hasHadWindowFocus = false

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
            pulseWakeScreenBriefly(holdMs = if (keepTouchBlack) 300_000L else 4500L)
        }
    }

    override fun onResume() {
        super.onResume()
        if (exitedByUser || isFinishing) return
        if (updateLockStateAndDismissIfUnlocked()) return
        (applicationContext as? BassForgeApplication)?.container?.setPhantomScreenActive(true, fromInactivity = isFromInactivity)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hasHadWindowFocus = true
        }
        updateLockStateAndDismissIfUnlocked()
    }

    private fun updateLockStateAndDismissIfUnlocked(forceDismissOnUnlock: Boolean = false): Boolean {
        if (isFinishing || isDestroyed) return true
        val currentlyLocked = PhantomCapabilityProbe.isDeviceLocked(this)
        if (currentlyLocked) {
            wasKeyguardLocked = true
        }
        if ((forceDismissOnUnlock || wasKeyguardLocked) && !currentlyLocked) {
            unlockingInProgress = true
            dismissNotified = true
            val container = (applicationContext as? BassForgeApplication)?.container
            container?.phantomModeController?.reset()
            releaseBriefWakeLock()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            container?.onPhantomDismissed()
            finish()
            return true
        }
        return false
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
    private fun pulseWakeScreenBriefly(holdMs: Long = 4500L) {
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

        fun createSleepIntent(
            context: Context,
            fromSensorWake: Boolean = false,
            keepTouchBlack: Boolean = true
        ): Intent = Intent(context, PhantomGestureActivity::class.java).apply {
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

        fun createInactivityIntent(context: Context): Intent =
            Intent(context, PhantomGestureActivity::class.java).apply {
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

        fun launchForSleep(
            context: Context,
            fromSensorWake: Boolean = false,
            keepTouchBlack: Boolean = true
        ) {
            val intent = createSleepIntent(context, fromSensorWake, keepTouchBlack)
            launchBackgroundSafeActivity(
                context = context,
                intent = intent,
                requestCode = if (fromSensorWake) 9402 else 9401,
                wakeScreenFirst = fromSensorWake || keepTouchBlack
            )
        }

        fun launchForInactivity(context: Context) {
            val intent = createInactivityIntent(context)
            launchBackgroundSafeActivity(
                context = context,
                intent = intent,
                requestCode = 9403,
                wakeScreenFirst = false
            )
        }

        @Suppress("DEPRECATION")
        private fun launchBackgroundSafeActivity(
            context: Context,
            intent: Intent,
            requestCode: Int,
            wakeScreenFirst: Boolean
        ) {
            if (wakeScreenFirst) {
                runCatching {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    pm?.newWakeLock(
                        PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "BassForgeX:PhantomPreLaunchWake"
                    )?.apply {
                        setReferenceCounted(false)
                        acquire(2200L)
                    }
                }
            }
            val optionsBundle = runCatching {
                val opts = ActivityOptions.makeBasic()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    opts.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    )
                }
                opts.toBundle()
            }.getOrNull()

            // When SYSTEM_ALERT_WINDOW is granted, Android 14 explicitly exempts direct startActivity
            // from background activity launch restrictions (including HiOS/Transsion background guards).
            val hasOverlayExempt = PhantomCapabilityProbe.canDrawOverlays(context)
            if (hasOverlayExempt) {
                val launchedDirectly = runCatching {
                    if (optionsBundle != null) {
                        context.startActivity(intent, optionsBundle)
                    } else {
                        context.startActivity(intent)
                    }
                    true
                }.getOrDefault(false)
                if (launchedDirectly) return
            }

            val sentViaPendingIntent = runCatching {
                val pi = PendingIntent.getActivity(
                    context.applicationContext,
                    requestCode,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    optionsBundle
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && optionsBundle != null) {
                    pi.send(context.applicationContext, 0, null, null, null, null, optionsBundle)
                } else {
                    pi.send()
                }
                true
            }.getOrDefault(false)

            if (!sentViaPendingIntent) {
                runCatching {
                    if (optionsBundle != null) {
                        context.startActivity(intent, optionsBundle)
                    } else {
                        context.startActivity(intent)
                    }
                }
            }
        }
    }
}
