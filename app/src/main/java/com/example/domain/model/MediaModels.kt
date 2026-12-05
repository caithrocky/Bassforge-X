package com.example.domain.model

import android.graphics.Bitmap

enum class AudioProcessingMode(val label: String, val detail: String) {
    GLOBAL_MIX_EFFECT(
        label = "ANDROID SYSTEM AUDIO EFFECT",
        detail = "Hardware BassBoost, Equalizer & DynamicsProcessing attached to system output mix."
    ),
    SESSION_EFFECT_ONLY(
        label = "EXTERNAL SESSION RESTRICTED",
        detail = "This Android device restricts modifying other apps' global audio mix. Playback is monitored."
    ),
    HARDWARE_UNSUPPORTED(
        label = "HARDWARE EFFECTS UNAVAILABLE",
        detail = "Device AudioEffect HAL reported missing effect descriptors."
    )
}

data class ExternalMediaSessionState(
    val packageName: String = "",
    val appName: String = "No Active External Player",
    val title: String = "Waiting for playback...",
    val artist: String = "Play music in Spotify, YouTube Music, VLC, Poweramp, etc.",
    val album: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val albumArt: Bitmap? = null,
    val hasActiveSession: Boolean = false,
    val notificationAccessGranted: Boolean = false
)

