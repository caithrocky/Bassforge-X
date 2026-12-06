package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.example.BassForgeApplication
import com.example.MainActivity
import com.example.R
import com.example.audio.AudioSessionReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground Audio Engine Service hosting BassEngine & AudioSessionReceiver
 * whenever BASSFORGE X is active, with a persistent notification ON/OFF toggle.
 */
class BassForgeAudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sessionReceiver: AudioSessionReceiver? = null

    companion object {
        const val CHANNEL_ID = "bassforge_playback_channel"
        const val NOTIFICATION_ID = 4096
        const val ACTION_TOGGLE_BASS = "com.example.action.TOGGLE_BASS"
        const val ACTION_DISABLE_FOREGROUND = "com.example.action.DISABLE_FOREGROUND"

        fun startOrUpdate(context: Context) {
            val intent = Intent(context, BassForgeAudioService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stopForegroundService(context: Context) {
            runCatching {
                context.stopService(Intent(context, BassForgeAudioService::class.java))
            }
            runCatching {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.cancel(NOTIFICATION_ID)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val container = (applicationContext as BassForgeApplication).container

        sessionReceiver = AudioSessionReceiver(
            onSessionOpened = { sessionId, _ ->
                container.onAudioSessionOpened(sessionId)
            },
            onSessionClosed = { sessionId, _ ->
                container.onAudioSessionClosed(sessionId)
            }
        ).also { it.register(this) }

        val initialEnabled = container.bassDspProcessor.state.value.isEnabled
        startForegroundSafely(
            buildNotification(
                title = if (initialEnabled) "BASSFORGE X • ON" else "BASSFORGE X • OFF",
                subtitle = if (initialEnabled) {
                    "${container.bassDspProcessor.state.value.activeProfile.displayName} • ${container.bassDspProcessor.state.value.centerHz.toInt()} Hz"
                } else {
                    "All bass & volume effects OFF"
                },
                bassEnabled = initialEnabled
            )
        )

        serviceScope.launch {
            combine(
                container.bassDspProcessor.state,
                container.audioRoutingManager.activeDevice,
                container.mediaSessionManager.state
            ) { bassState, device, extSession ->
                if (!bassState.isEnabled) {
                    null
                } else {
                    val nowPlaying = if (extSession.hasActiveSession && extSession.isPlaying) {
                        "${extSession.appName} • "
                    } else {
                        ""
                    }
                    buildNotification(
                        title = "BASSFORGE X • ON",
                        subtitle = "$nowPlaying${bassState.centerHz.toInt()} Hz • ${device.deviceName}",
                        bassEnabled = true
                    )
                }
            }.collect { notification ->
                if (notification == null) {
                    container.audioCompatibilityManager.releaseEffects()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(NOTIFICATION_ID, notification)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (applicationContext as BassForgeApplication).container
        when (intent?.action) {
            ACTION_TOGGLE_BASS -> {
                val nextEnabled = !container.bassDspProcessor.state.value.isEnabled
                container.toggleBassEnabled(nextEnabled)
                if (!nextEnabled) {
                    container.audioCompatibilityManager.releaseEffects()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            ACTION_DISABLE_FOREGROUND -> {
                container.audioCompatibilityManager.releaseEffects()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            else -> {
                if (!container.isAppOpened || !container.bassDspProcessor.state.value.isEnabled) {
                    container.audioCompatibilityManager.releaseEffects()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    container.syncExternalEffectsIfNeeded()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val container = (applicationContext as? BassForgeApplication)?.container
        container?.onAppClosed()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        sessionReceiver?.unregister(this)
        sessionReceiver = null
        val container = (applicationContext as? BassForgeApplication)?.container
        if (container != null && !container.bassDspProcessor.state.value.isEnabled) {
            container.audioCompatibilityManager.releaseEffects()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    internal fun buildNotification(
        title: String,
        subtitle: String,
        bassEnabled: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val togglePending = serviceActionIntent(ACTION_TOGGLE_BASS, 101)
        val buttonLabel = if (bassEnabled) "OFF" else "ON"

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_lock_power_off,
                    buttonLabel,
                    togglePending
                ).build()
            )
            .build()
    }

    private fun serviceActionIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, BassForgeAudioService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_playback),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_playback_desc)
            setShowBadge(false)
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }
}
