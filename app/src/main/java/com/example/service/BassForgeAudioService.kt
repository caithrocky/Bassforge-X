package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import com.example.BassForgeApplication
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground Audio Engine & Media Playback Service.
 * Provides persistent Android MediaStyle notification with transport controls
 * and a Quick Control toggle for Bass Enhancement ON/OFF.
 */
class BassForgeAudioService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null

    companion object {
        const val CHANNEL_ID = "bassforge_playback_channel"
        const val NOTIFICATION_ID = 4096
        const val ACTION_TOGGLE_BASS = "com.example.action.TOGGLE_BASS"
        const val ACTION_PLAY_PAUSE = "com.example.action.PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.action.NEXT"
        const val ACTION_PREV = "com.example.action.PREV"
        const val ACTION_STOP_SERVICE = "com.example.action.STOP_SERVICE"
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
            val intent = Intent(context, BassForgeAudioService::class.java).apply {
                action = ACTION_DISABLE_FOREGROUND
            }
            runCatching {
                context.stopService(Intent(context, BassForgeAudioService::class.java))
            }
            runCatching {
                context.startService(intent)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val container = (applicationContext as BassForgeApplication).container

        mediaSession = MediaSession(this, "BassForgeXSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    container.offlineMusicPlayer.resume()
                }

                override fun onPause() {
                    container.offlineMusicPlayer.pause()
                }

                override fun onSkipToNext() {
                    container.offlineMusicPlayer.skipNext()
                }

                override fun onSkipToPrevious() {
                    container.offlineMusicPlayer.skipPrevious()
                }

                override fun onSeekTo(pos: Long) {
                    container.offlineMusicPlayer.seekTo(pos)
                }

                override fun onStop() {
                    container.offlineMusicPlayer.stop()
                }
            })
            isActive = true
        }

        startForegroundSafely(buildNotification(
            title = "BASSFORGE X Ready",
            subtitle = "Deep Bass DSP • Standby",
            isPlaying = false,
            bassEnabled = container.bassDspProcessor.state.value.isEnabled
        ))

        serviceScope.launch {
            combine(
                container.offlineMusicPlayer.state,
                container.bassDspProcessor.state,
                container.audioRoutingManager.activeDevice,
                container.mediaSessionManager.state
            ) { playerState, bassState, device, extSession ->
                val title: String
                val subtitle: String
                val playing: Boolean
                if (playerState.currentTrack != null) {
                    title = playerState.currentTrack.title
                    subtitle = "${playerState.currentTrack.artist} • ${bassState.activeProfile.displayName} (${device.deviceName})"
                    playing = playerState.isPlaying
                } else if (extSession.hasActiveSession) {
                    title = extSession.title
                    subtitle = "${extSession.appName} • ${bassState.activeProfile.displayName} (${device.deviceName})"
                    playing = extSession.isPlaying
                } else {
                    title = "${bassState.activeProfile.displayName} • ${if (bassState.isEnabled) "ACTIVE" else "BYPASS"}"
                    subtitle = "Output: ${device.deviceName}"
                    playing = false
                }
                updateMediaSessionMetadata(
                    title = title,
                    artist = subtitle,
                    durationMs = playerState.durationMs,
                    posMs = playerState.positionMs,
                    isPlaying = playing
                )
                buildNotification(title, subtitle, playing, bassState.isEnabled)
            }.collect { notification ->
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (applicationContext as BassForgeApplication).container
        when (intent?.action) {
            ACTION_TOGGLE_BASS -> {
                container.toggleBassEnabled(!container.bassDspProcessor.state.value.isEnabled)
            }
            ACTION_PLAY_PAUSE -> {
                if (container.offlineMusicPlayer.state.value.currentTrack != null) {
                    container.offlineMusicPlayer.togglePlayPause()
                } else {
                    container.mediaSessionManager.togglePlayPause()
                }
            }
            ACTION_NEXT -> {
                if (container.offlineMusicPlayer.state.value.currentTrack != null) {
                    container.offlineMusicPlayer.skipNext()
                } else {
                    container.mediaSessionManager.skipToNext()
                }
            }
            ACTION_PREV -> {
                if (container.offlineMusicPlayer.state.value.currentTrack != null) {
                    container.offlineMusicPlayer.skipPrevious()
                } else {
                    container.mediaSessionManager.skipToPrevious()
                }
            }
            ACTION_STOP_SERVICE -> {
                container.offlineMusicPlayer.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_DISABLE_FOREGROUND -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.release()
        mediaSession = null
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

    private fun updateMediaSessionMetadata(
        title: String,
        artist: String,
        durationMs: Long,
        posMs: Long,
        isPlaying: Boolean
    ) {
        mediaSession?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
                .build()
        )
        val pbState = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        mediaSession?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_SEEK_TO
                )
                .setState(pbState, posMs, 1.0f)
                .build()
        )
    }

    private fun buildNotification(
        title: String,
        subtitle: String,
        isPlaying: Boolean,
        bassEnabled: Boolean
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val bassTogglePending = serviceActionIntent(ACTION_TOGGLE_BASS, 101)
        val prevPending = serviceActionIntent(ACTION_PREV, 102)
        val playPausePending = serviceActionIntent(ACTION_PLAY_PAUSE, 103)
        val nextPending = serviceActionIntent(ACTION_NEXT, 104)

        val bassLabel = if (bassEnabled) "Bass: ON" else "Bass: OFF"
        val playIcon = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    prevPending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    playIcon,
                    if (isPlaying) "Pause" else "Play",
                    playPausePending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_next,
                    "Next",
                    nextPending
                ).build()
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_menu_manage,
                    bassLabel,
                    bassTogglePending
                ).build()
            )

        mediaSession?.sessionToken?.let { token ->
            builder.style = Notification.MediaStyle()
                .setMediaSession(token)
                .setShowActionsInCompactView(0, 1, 3)
        }
        return builder.build()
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
