package com.example.phantom

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Adjustable inactivity countdown state machine for auto-enabling Phantom Mode.
 * - Counts down [timeoutSeconds] (default 15s, clamped 5..120s).
 * - Any touch/user activity resets the timer cleanly from 0.
 * - Pauses while Phantom Mode is active or the phone is locked/asleep.
 * - Resuming starts a fresh countdown so another period of inactivity triggers again.
 */
class PhantomInactivityScheduler(
    private val scope: CoroutineScope,
    initialTimeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    private val onTimeout: () -> Unit
) {
    var timeoutSeconds: Int = clampTimeout(initialTimeoutSeconds)
        private set

    var isRunning: Boolean = false
        private set

    var isPaused: Boolean = false
        private set

    private var timerJob: Job? = null

    fun start(timeoutSeconds: Int = this.timeoutSeconds) {
        this.timeoutSeconds = clampTimeout(timeoutSeconds)
        isRunning = true
        isPaused = false
        restartCountdown()
    }

    fun updateTimeout(newTimeoutSeconds: Int) {
        val clamped = clampTimeout(newTimeoutSeconds)
        if (clamped == timeoutSeconds) return
        timeoutSeconds = clamped
        if (isRunning && !isPaused) {
            restartCountdown()
        }
    }

    fun notifyActivity() {
        if (isRunning && !isPaused) {
            restartCountdown()
        }
    }

    fun pause() {
        isPaused = true
        timerJob?.cancel()
        timerJob = null
    }

    fun resume() {
        if (!isRunning) return
        isPaused = false
        restartCountdown()
    }

    fun stop() {
        isRunning = false
        isPaused = false
        timerJob?.cancel()
        timerJob = null
    }

    private fun restartCountdown() {
        timerJob?.cancel()
        val delayMs = timeoutSeconds * 1000L
        timerJob = scope.launch {
            delay(delayMs)
            if (isRunning && !isPaused) {
                isPaused = true
                timerJob = null
                onTimeout()
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_SECONDS = 15
        const val MIN_TIMEOUT_SECONDS = 5
        const val MAX_TIMEOUT_SECONDS = 120
        val PRESET_TIMEOUTS_SECONDS = listOf(5, 10, 15, 30, 60, 120)

        fun clampTimeout(seconds: Int): Int =
            seconds.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)

        fun formatTimeout(seconds: Int): String {
            val s = clampTimeout(seconds)
            return if (s >= 60 && s % 60 == 0) {
                "${s / 60}m"
            } else {
                "${s}s"
            }
        }
    }
}

/**
 * Watches for global user touch activity across apps using a 1x1 invisible
 * TYPE_APPLICATION_OVERLAY view with FLAG_WATCH_OUTSIDE_TOUCH.
 * Never blocks or consumes touches in other apps, and detaches completely
 * whenever Phantom Mode is shown, the screen turns off, or the engine stops.
 */
class PhantomBackgroundTouchWatcher(
    context: Context,
    private val onOutsideTouch: () -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    @Volatile
    private var attachedView: View? = null

    fun attach() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { attach() }
            return
        }
        if (attachedView != null) return
        if (!PhantomCapabilityProbe.canDrawOverlays(appContext)) return
        val wm = windowManager ?: return

        val view = object : View(appContext) {
            override fun dispatchTouchEvent(event: MotionEvent?): Boolean {
                if (event?.action == MotionEvent.ACTION_OUTSIDE || event?.action == MotionEvent.ACTION_DOWN) {
                    onOutsideTouch()
                }
                return false
            }
        }.apply {
            setBackgroundColor(0x00000000)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            1,
            1,
            0,
            0,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = 0f
        }

        runCatching {
            wm.addView(view, params)
            attachedView = view
        }
    }

    fun detach() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { detach() }
            return
        }
        val view = attachedView ?: return
        attachedView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    val isAttached: Boolean
        get() = attachedView != null
}
