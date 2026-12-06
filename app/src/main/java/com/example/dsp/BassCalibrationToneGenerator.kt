package com.example.dsp

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

data class CalibrationState(
    val isPlayingTone: Boolean = false,
    val activeFreqHz: Float = 0f,
    val isSweeping: Boolean = false,
    val sweepProgress: Float = 0f
)

/**
 * Generates pure calibrated low-frequency sine test tones & sweeps
 * through SpeakerProtectionEngine so users can safely discover their
 * speaker's physical bass cutoff without distortion or excursion stress.
 */
class BassCalibrationToneGenerator(
    private val protectionEngine: SpeakerProtectionEngine,
    private val scope: CoroutineScope,
    var onAudioSessionOpened: ((Int) -> Unit)? = null,
    var onAudioSessionClosed: ((Int) -> Unit)? = null
) {
    private val _state = MutableStateFlow(CalibrationState())
    val state: StateFlow<CalibrationState> = _state.asStateFlow()

    private var toneJob: Job? = null

    fun playTestTone(freqHz: Float, durationMs: Int = 3500) {
        stop()
        toneJob = scope.launch(Dispatchers.Default) {
            val sampleRate = 48000
            val totalFrames = (sampleRate * (durationMs / 1000.0)).toInt()
            val bufFrames = 1024
            val track = createAudioTrack(sampleRate, bufFrames) ?: return@launch
            protectionEngine.resetState()
            val sessionId = track.audioSessionId
            if (sessionId > 0) {
                onAudioSessionOpened?.invoke(sessionId)
            }

            _state.value = CalibrationState(isPlayingTone = true, activeFreqHz = freqHz, isSweeping = false)
            val left = DoubleArray(bufFrames)
            val right = DoubleArray(bufFrames)
            val pcmOut = ShortArray(bufFrames * 2)

            var phase = 0.0
            val phaseInc = 2.0 * PI * freqHz / sampleRate
            var framesWritten = 0
            val fadeFrames = (sampleRate * 0.04).toInt() // 40ms fade in/out

            try {
                track.play()
                while (isActive && framesWritten < totalFrames) {
                    val count = min(bufFrames, totalFrames - framesWritten)
                    for (i in 0 until count) {
                        val idx = framesWritten + i
                        val env = when {
                            idx < fadeFrames -> idx.toDouble() / fadeFrames
                            idx > totalFrames - fadeFrames -> (totalFrames - idx).toDouble() / fadeFrames
                            else -> 1.0
                        }
                        val sample = sin(phase) * 0.42 * env
                        left[i] = sample
                        right[i] = sample
                        phase += phaseInc
                        if (phase > 2.0 * PI) phase -= 2.0 * PI
                    }
                    protectionEngine.processStereoBuffer(left, right, count)
                    for (i in 0 until count) {
                        pcmOut[i * 2] = (left[i].coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
                        pcmOut[i * 2 + 1] = (right[i].coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
                    }
                    track.write(pcmOut, 0, count * 2)
                    framesWritten += count
                }
            } finally {
                if (sessionId > 0) {
                    onAudioSessionClosed?.invoke(sessionId)
                }
                runCatching { track.stop() }
                runCatching { track.release() }
                protectionEngine.resetState()
                _state.value = CalibrationState()
            }
        }
    }

    fun playLogSweep(startHz: Float = 20f, endHz: Float = 200f, durationMs: Int = 7000) {
        stop()
        toneJob = scope.launch(Dispatchers.Default) {
            val sampleRate = 48000
            val totalFrames = (sampleRate * (durationMs / 1000.0)).toInt()
            val bufFrames = 1024
            val track = createAudioTrack(sampleRate, bufFrames) ?: return@launch
            protectionEngine.resetState()
            val sessionId = track.audioSessionId
            if (sessionId > 0) {
                onAudioSessionOpened?.invoke(sessionId)
            }

            val left = DoubleArray(bufFrames)
            val right = DoubleArray(bufFrames)
            val pcmOut = ShortArray(bufFrames * 2)

            var phase = 0.0
            var framesWritten = 0
            val fadeFrames = (sampleRate * 0.05).toInt()

            try {
                track.play()
                while (isActive && framesWritten < totalFrames) {
                    val count = min(bufFrames, totalFrames - framesWritten)
                    var lastFreq = startHz
                    for (i in 0 until count) {
                        val idx = framesWritten + i
                        val progress = idx.toDouble() / totalFrames
                        val freq = startHz * (endHz / startHz).toDouble().pow(progress)
                        lastFreq = freq.toFloat()
                        val env = when {
                            idx < fadeFrames -> idx.toDouble() / fadeFrames
                            idx > totalFrames - fadeFrames -> (totalFrames - idx).toDouble() / fadeFrames
                            else -> 1.0
                        }
                        val sample = sin(phase) * 0.38 * env
                        left[i] = sample
                        right[i] = sample
                        phase += 2.0 * PI * freq / sampleRate
                        if (phase > 2.0 * PI) phase -= 2.0 * PI
                    }
                    protectionEngine.processStereoBuffer(left, right, count)
                    for (i in 0 until count) {
                        pcmOut[i * 2] = (left[i].coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
                        pcmOut[i * 2 + 1] = (right[i].coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
                    }
                    track.write(pcmOut, 0, count * 2)
                    framesWritten += count
                    _state.value = CalibrationState(
                        isPlayingTone = true,
                        activeFreqHz = lastFreq,
                        isSweeping = true,
                        sweepProgress = (framesWritten.toFloat() / totalFrames).coerceIn(0f, 1f)
                    )
                }
            } finally {
                if (sessionId > 0) {
                    onAudioSessionClosed?.invoke(sessionId)
                }
                runCatching { track.stop() }
                runCatching { track.release() }
                protectionEngine.resetState()
                _state.value = CalibrationState()
            }
        }
    }

    fun stop() {
        toneJob?.cancel()
        toneJob = null
        protectionEngine.resetState()
        _state.value = CalibrationState()
    }

    private fun createAudioTrack(sampleRate: Int, bufFrames: Int): AudioTrack? {
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferSize = maxOf(minBytes, bufFrames * 4 * 2)
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull()
    }
}
