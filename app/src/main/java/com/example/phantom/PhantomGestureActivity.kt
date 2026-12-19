package com.example.phantom

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BassForgeApplication
import com.example.data.AppSettings
import com.example.ui.screens.PhantomModeScreen
import com.example.ui.theme.BassForgeTheme

/**
 * Lockscreen-capable pure-black Phantom Mode surface launched automatically when
 * the phone sleeps (ACTION_SCREEN_OFF) while Phantom sleep trigger is armed.
 * - Shows over the lockscreen without requiring unlock (setShowWhenLocked).
 * - Uses ultra-low screen brightness and ZERO permanent wake locks.
 * - Automatically finishes once the user unlocks the phone (ACTION_USER_PRESENT)
 *   so Phantom Mode only lives while the phone is asleep / screen off.
 */
class PhantomGestureActivity : ComponentActivity() {

    private var unlockReceiver: PhantomScreenOffReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockscreenWindow()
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

        unlockReceiver = PhantomScreenOffReceiver(
            onScreenOff = { container.phantomModeController.sleepNow() },
            onUserUnlocked = {
                container.phantomModeController.reset()
                finish()
            }
        ).also { it.register(this) }

        setContent {
            val externalMediaState by container.mediaSessionManager.state.collectAsStateWithLifecycle()
            val bassState by container.bassDspProcessor.state.collectAsStateWithLifecycle()
            val appSettings by container.settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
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
                        finish()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        configureLockscreenWindow()
    }

    override fun onDestroy() {
        unlockReceiver?.unregister(this)
        unlockReceiver = null
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun configureLockscreenWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(false)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        val lp = window.attributes
        lp.screenBrightness = 0.01f
        window.attributes = lp
    }

    companion object {
        const val EXTRA_MANUAL_ARM_PREVIEW = "extra_manual_arm_preview"

        fun launchForSleep(context: Context) {
            val intent = Intent(context, PhantomGestureActivity::class.java).apply {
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
