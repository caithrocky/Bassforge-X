package com.example.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import androidx.core.content.ContextCompat

/**
 * Listens for Android external media player audio session lifecycle broadcasts
 * and notifies BassEngine with real EXTRA_AUDIO_SESSION IDs.
 */
class AudioSessionReceiver(
    private val onSessionOpened: (sessionId: Int, packageName: String?) -> Unit,
    private val onSessionClosed: (sessionId: Int, packageName: String?) -> Unit
) : BroadcastReceiver() {

    private var isRegistered = false

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val sessionId = intent.getIntExtra(
            AudioEffect.EXTRA_AUDIO_SESSION,
            AudioEffect.ERROR_BAD_VALUE
        )
        if (sessionId == AudioEffect.ERROR_BAD_VALUE || sessionId <= 0) {
            return
        }
        val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
        when (action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                onSessionOpened(sessionId, pkg)
            }
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                onSessionClosed(sessionId, pkg)
            }
        }
    }

    fun register(context: Context) {
        if (isRegistered) return
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context.applicationContext,
                this,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isRegistered = true
        }
    }

    fun unregister(context: Context) {
        if (!isRegistered) return
        runCatching {
            context.applicationContext.unregisterReceiver(this)
        }
        isRegistered = false
    }
}
