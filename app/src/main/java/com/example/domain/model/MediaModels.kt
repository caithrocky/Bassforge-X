package com.example.domain.model

import android.graphics.Bitmap

enum class AudioProcessingMode(val label: String, val detail: String) {
    INTERNAL_CUSTOM_DSP(
        label = "INTERNAL 64-BIT PCM DSP",
        detail = "Full BASSFORGE X custom biquad, harmonic bass synthesis, EQ & speaker limiter active."
    ),
    GLOBAL_MIX_EFFECT(
        label = "ANDROID SYSTEM AUDIO EFFECT",
        detail = "Hardware BassBoost, Equalizer & Loudness/DynamicsProcessing attached to output mix."
    ),
    SESSION_EFFECT_ONLY(
        label = "EXTERNAL SESSION RESTRICTED",
        detail = "This Android device restricts modifying other apps' global audio mix. Playback is monitored; use Internal Player for full custom DSP."
    ),
    HARDWARE_UNSUPPORTED(
        label = "HARDWARE EFFECTS UNAVAILABLE",
        detail = "Device AudioEffect HAL reported missing effect descriptors. Internal Player DSP remains available."
    )
}

data class ExternalMediaSessionState(
    val packageName: String = "",
    val appName: String = "No Active External Player",
    val title: String = "Waiting for playback...",
    val artist: String = "Start Spotify, YouTube Music, VLC, Poweramp, or Internal Player",
    val album: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val albumArt: Bitmap? = null,
    val hasActiveSession: Boolean = false,
    val notificationAccessGranted: Boolean = false
)

data class LocalTrack(
    val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String,
    val dateAdded: Long = System.currentTimeMillis()
)

data class PlaylistItem(
    val id: Long = 0L,
    val name: String,
    val trackUris: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis()
)

data class InternalPlayerState(
    val currentTrack: LocalTrack? = null,
    val queue: List<LocalTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 48000,
    val channelCount: Int = 2,
    val audioSessionId: Int = 0,
    val albumArt: Bitmap? = null,
    val codecMime: String = "",
    val errorMessage: String? = null
)
