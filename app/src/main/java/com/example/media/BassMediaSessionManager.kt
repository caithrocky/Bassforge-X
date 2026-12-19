package com.example.media

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.example.domain.model.ExternalMediaSessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Discovers and monitors active external music playback sessions (Spotify, YouTube Music,
 * VLC, Poweramp, etc.) via Android MediaSessionManager & MediaController.
 */
class BassMediaSessionManager(context: Context) {
    private val appContext = context.applicationContext
    private val systemSessionManager =
        appContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val listenerComponent =
        ComponentName(appContext, BassForgeNotificationListenerService::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(ExternalMediaSessionState())
    val state: StateFlow<ExternalMediaSessionState> = _state.asStateFlow()

    private var activeController: MediaController? = null
    private var isListening = false
    private var onExternalPlaybackStarted: ((String) -> Unit)? = null

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateFromControllers(controllers.orEmpty())
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            publishControllerState(activeController)
        }

        override fun onMetadataChanged(metadata: MediaMetadata?) {
            publishControllerState(activeController)
        }
    }

    fun startMonitoring(onPlaybackStarted: (packageName: String) -> Unit) {
        onExternalPlaybackStarted = onPlaybackStarted
        if (!BassForgeNotificationListenerService.isPermissionGranted(appContext)) {
            _state.value = _state.value.copy(notificationAccessGranted = false)
            return
        }
        if (!isListening) {
            runCatching {
                systemSessionManager.addOnActiveSessionsChangedListener(
                    sessionsChangedListener,
                    listenerComponent,
                    mainHandler
                )
                isListening = true
            }
        }
        refreshSessions()
    }

    fun stopMonitoring() {
        if (isListening) {
            runCatching {
                systemSessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener)
            }
            isListening = false
        }
        detachController()
    }

    fun refreshSessions() {
        val granted = BassForgeNotificationListenerService.isPermissionGranted(appContext)
        if (!granted) {
            detachController()
            _state.value = ExternalMediaSessionState(notificationAccessGranted = false)
            return
        }
        if (!isListening) {
            runCatching {
                systemSessionManager.addOnActiveSessionsChangedListener(
                    sessionsChangedListener,
                    listenerComponent,
                    mainHandler
                )
                isListening = true
            }
        }
        val controllers = runCatching {
            systemSessionManager.getActiveSessions(listenerComponent)
        }.getOrNull().orEmpty()
        updateFromControllers(controllers)
    }

    private fun updateFromControllers(controllers: List<MediaController>) {
        // Ignore our own BASSFORGE X internal session so we show external apps accurately
        val externalControllers = controllers.filter { it.packageName != appContext.packageName }
        val chosen = externalControllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: externalControllers.firstOrNull()

        if (chosen == null) {
            detachController()
            _state.value = ExternalMediaSessionState(notificationAccessGranted = true)
            return
        }

        if (activeController?.sessionToken != chosen.sessionToken) {
            detachController()
            activeController = chosen
            chosen.registerCallback(controllerCallback, mainHandler)
        }
        publishControllerState(chosen)
    }

    private fun publishControllerState(controller: MediaController?) {
        if (controller == null) {
            _state.value = ExternalMediaSessionState(notificationAccessGranted = true)
            return
        }
        val meta = controller.metadata
        val pb = controller.playbackState
        val wasPlaying = _state.value.isPlaying
        val isPlayingNow = pb?.state == PlaybackState.STATE_PLAYING

        val pkg = controller.packageName
        val appLabel = resolveFriendlyAppName(pkg)
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: "Unknown Track"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: appLabel
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val duration = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
        val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val pos = pb?.position?.coerceAtLeast(0L) ?: 0L

        _state.value = ExternalMediaSessionState(
            packageName = pkg,
            appName = appLabel,
            title = title,
            artist = artist,
            album = album,
            isPlaying = isPlayingNow,
            positionMs = pos,
            durationMs = duration,
            albumArt = art,
            hasActiveSession = true,
            notificationAccessGranted = true
        )

        if (!wasPlaying && isPlayingNow) {
            onExternalPlaybackStarted?.invoke(pkg)
        }
    }

    fun play() {
        val controller = activeController
        if (controller != null) {
            runCatching { controller.transportControls.play() }
        } else {
            dispatchMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
        }
    }

    fun pause() {
        val controller = activeController
        if (controller != null) {
            runCatching { controller.transportControls.pause() }
        } else {
            dispatchMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
        }
    }

    fun togglePlayPause() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun skipToNext() {
        val controller = activeController
        if (controller != null) {
            runCatching { controller.transportControls.skipToNext() }
        } else {
            dispatchMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    fun skipToPrevious() {
        val controller = activeController
        if (controller != null) {
            runCatching { controller.transportControls.skipToPrevious() }
        } else {
            dispatchMediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
        runCatching {
            val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode)
            val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode)
            audioManager.dispatchMediaKeyEvent(down)
            audioManager.dispatchMediaKeyEvent(up)
        }
    }

    private fun detachController() {
        runCatching { activeController?.unregisterCallback(controllerCallback) }
        activeController = null
    }

    private fun resolveFriendlyAppName(packageName: String): String {
        return when (packageName) {
            "com.spotify.music" -> "Spotify"
            "com.google.android.apps.youtube.music" -> "YouTube Music"
            "org.videolan.vlc" -> "VLC"
            "com.maxmpz.audioplayer" -> "Poweramp"
            "com.apple.android.music" -> "Apple Music"
            "com.aspiro.tidal" -> "TIDAL"
            "com.amazon.mp3" -> "Amazon Music"
            "com.google.android.youtube" -> "YouTube"
            else -> runCatching {
                val pm = appContext.packageManager
                val appInfo = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(packageName)
        }
    }
}
