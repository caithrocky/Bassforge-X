package com.example.dsp

import android.content.Context
import android.media.AudioManager
import com.example.domain.model.VolumeEngineState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Dedicated Volume Enhancement Engine.
 * Clearly separates Android system volume (STREAM_MUSIC) from internal digital gain,
 * enhanced loudness contour, auto-level balancing, and adjustable compression.
 * Never bypasses Android system volume limits.
 */
class VolumeEnhancementEngine(
    private val audioManager: AudioManager?
) {
    constructor(context: Context) : this(
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    )

    private val _state = MutableStateFlow(VolumeEngineState())
    val state: StateFlow<VolumeEngineState> = _state.asStateFlow()

    private var sampleRateHz = 48000
    private var gainAlpha = 0.0006
    private var smoothedGainLinear = 1.0
    private var agcGain = 1.0
    private var rmsEnvelope = 0.16

    init {
        configureSampleRate(48000)
        refreshSystemVolume()
    }

    fun configureSampleRate(rateHz: Int) {
        sampleRateHz = max(8000, rateHz)
        // ~35 ms smooth exponential ramp eliminates any slider zipper/scratch noise
        gainAlpha = 1.0 - kotlin.math.exp(-1.0 / (sampleRateHz * 0.035))
    }

    fun refreshSystemVolume() {
        val current = runCatching { audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 10 }.getOrDefault(10)
        val maxVol = runCatching { audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15 }.getOrDefault(15)
        _state.value = _state.value.copy(
            systemVolumeCurrent = current,
            systemVolumeMax = max(1, maxVol)
        )
    }

    fun setNormalGainPercent(percent: Int) {
        _state.value = _state.value.copy(normalGainPercent = percent.coerceIn(0, 100))
    }

    fun setEnhancedGainDb(gainDb: Float) {
        _state.value = _state.value.copy(enhancedGainDb = gainDb.coerceIn(0f, 24f))
    }

    @Volatile
    private var lastAppliedStreamVolume: Int = -1
    @Volatile
    private var lastStreamVolumeUpdateMs: Long = 0L

    /**
     * Controls the 0%..200% Volume Booster:
     * - 0%..100% scales Android's actual hardware STREAM_MUSIC volume up to 100% system max.
     * - 101%..200% locks STREAM_MUSIC at system max (100%) and applies smooth booster gain
     *   for both overall volume and active bass enhancement.
     * Skips redundant and sub-75ms hardware setStreamVolume calls so Bluetooth AVRCP never clicks.
     */
    fun setVolumeBoosterPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        _state.value = _state.value.copy(volumeBoosterPercent = clamped)
        val mgr = audioManager ?: return
        runCatching {
            val maxVol = max(1, mgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
            val currentStream = mgr.getStreamVolume(AudioManager.STREAM_MUSIC)
            val targetStreamVol = if (clamped >= 100) {
                maxVol
            } else {
                kotlin.math.round((clamped / 100f) * maxVol).toInt().coerceIn(0, maxVol)
            }
            val now = android.os.SystemClock.elapsedRealtime()
            val isDiscretePreset = clamped == 0 || clamped == 50 || clamped == 100 || clamped == 150 || clamped == 200
            if (targetStreamVol != currentStream &&
                targetStreamVol != lastAppliedStreamVolume &&
                (isDiscretePreset || now - lastStreamVolumeUpdateMs >= 75L)
            ) {
                mgr.setStreamVolume(AudioManager.STREAM_MUSIC, targetStreamVol, 0)
                lastAppliedStreamVolume = targetStreamVol
                lastStreamVolumeUpdateMs = now
            }
            _state.value = _state.value.copy(
                systemVolumeCurrent = mgr.getStreamVolume(AudioManager.STREAM_MUSIC),
                systemVolumeMax = maxVol
            )
        }
    }

    fun setDynamicLoudness(enabled: Boolean) {
        _state.value = _state.value.copy(dynamicLoudnessEnabled = enabled)
    }

    fun setAutoLevelBalance(enabled: Boolean) {
        _state.value = _state.value.copy(autoLevelBalanceEnabled = enabled)
    }

    fun setCompressionAmount(amount: Float) {
        _state.value = _state.value.copy(compressionAmount = amount.coerceIn(0f, 1f))
    }

    fun applyProfileSettings(
        normalGainPercent: Int,
        enhancedGainDb: Float,
        volumeBoosterPercent: Int = _state.value.volumeBoosterPercent
    ) {
        _state.value = _state.value.copy(
            normalGainPercent = normalGainPercent.coerceIn(0, 100),
            enhancedGainDb = enhancedGainDb.coerceIn(0f, 24f),
            volumeBoosterPercent = volumeBoosterPercent.coerceIn(0, 200)
        )
    }

    fun resetState() {
        smoothedGainLinear = 1.0
        agcGain = 1.0
        rmsEnvelope = 0.16
    }

    /**
     * Applies normal trim, enhanced gain (+0..24 dB), 200% Volume Booster (+0..12 dB above 100%),
     * dynamic loudness, auto-level balancing, and smooth envelope density cleanly with 100% linear
     * sample gain before the SpeakerProtectionEngine lookahead limiter.
     */
    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        val st = _state.value

        val normalLinear = (st.normalGainPercent / 100.0).coerceIn(0.0, 1.0)
        val enhancedLinear = 10.0.pow(st.enhancedGainDb.coerceIn(0f, 24f) / 20.0)
        val boosterOverdriveDb = ((st.volumeBoosterPercent - 100).coerceIn(0, 100) / 100.0) * 12.0
        val boosterLinear = 10.0.pow(boosterOverdriveDb / 20.0)

        var sumSq = 0.0
        for (i in 0 until frameCount) {
            sumSq += 0.5 * (left[i] * left[i] + right[i] * right[i])
        }
        val bufferRms = sqrt(sumSq / frameCount)
        rmsEnvelope = 0.96 * rmsEnvelope + 0.04 * bufferRms

        // Auto Level Balancing (lifts quiet tracks toward target RMS 0.42 without cutting loud tracks)
        val targetAgc = if (st.autoLevelBalanceEnabled && rmsEnvelope > 0.004) {
            (0.42 / rmsEnvelope).coerceIn(0.98, 2.35)
        } else {
            1.0
        }
        agcGain = 0.98 * agcGain + 0.02 * targetAgc

        // Dynamic Loudness boost: lifts perceived fullness and loudness contour smoothly
        val systemRatio = st.systemVolumeCurrent.toDouble() / max(1, st.systemVolumeMax).toDouble()
        val loudnessFactor = if (st.dynamicLoudnessEnabled) {
            val baseContourDb = 1.8
            val lowVolExtraDb = (1.0 - systemRatio) * 3.5
            val quietPassageExtraDb = if (rmsEnvelope < 0.24) (0.24 - rmsEnvelope) * 14.0 else 0.0
            10.0.pow(((baseContourDb + lowVolExtraDb + quietPassageExtraDb).coerceIn(0.0, 5.8)) / 20.0)
        } else {
            1.0
        }

        // Smooth envelope-based upward loudness density (zero per-sample distortion/scratching)
        val compAmount = st.compressionAmount.toDouble().coerceIn(0.0, 1.0)
        val densityFactor = if (compAmount > 0.02 && rmsEnvelope > 0.002) {
            val quietness = ((0.38 - rmsEnvelope) / 0.38).coerceIn(0.0, 1.0)
            1.0 + compAmount * 0.65 * quietness
        } else {
            1.0
        }

        val targetTotalGain = normalLinear * enhancedLinear * boosterLinear * agcGain * loudnessFactor * densityFactor
        for (i in 0 until frameCount) {
            smoothedGainLinear += gainAlpha * (targetTotalGain - smoothedGainLinear)
            left[i] = left[i] * smoothedGainLinear
            right[i] = right[i] * smoothedGainLinear
        }

        val gainDb = (20.0 * log10(max(1e-4, smoothedGainLinear))).toFloat()
        if (kotlin.math.abs(gainDb - st.effectiveOutputHeadroomDb) > 0.35f) {
            _state.value = _state.value.copy(effectiveOutputHeadroomDb = gainDb)
        }
    }
}
