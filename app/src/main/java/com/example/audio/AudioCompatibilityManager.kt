package com.example.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import com.example.domain.model.AudioCompatibilityReport
import com.example.domain.model.AudioProcessingMode
import com.example.domain.model.BassEngineState
import com.example.domain.model.EffectCapabilityItem
import com.example.domain.model.EqualizerState
import com.example.domain.model.VolumeEngineState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Probes actual Android AudioEffect HAL descriptors and manages legitimate
 * system/session AudioEffect attachment without claiming unsupported interception.
 */
class AudioCompatibilityManager {

    private val _report = MutableStateFlow(AudioCompatibilityReport())
    val report: StateFlow<AudioCompatibilityReport> = _report.asStateFlow()

    private var globalBassBoost: BassBoost? = null
    private var globalEqualizer: Equalizer? = null
    private var globalLoudness: LoudnessEnhancer? = null
    private var globalDynamics: DynamicsProcessing? = null
    private var attachedSessionId: Int = -1
    private var globalMixAttached = false

    companion object {
        private val UUID_BASS_BOOST: UUID = AudioEffect.EFFECT_TYPE_BASS_BOOST
        private val UUID_EQUALIZER: UUID = AudioEffect.EFFECT_TYPE_EQUALIZER
        private val UUID_LOUDNESS: UUID = AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER
        private val UUID_DYNAMICS: UUID = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING
        } else {
            UUID.fromString("7261676f-6d75-7369-6364-28e2fd3ac39e")
        }
        private val UUID_VISUALIZER: UUID = UUID.fromString("e46b26a0-dddd-11db-8afd-0002a5d5c51b")
    }

    fun refreshCapabilities(internalPlayerActive: Boolean = false) {
        val descriptors = runCatching { AudioEffect.queryEffects() }.getOrNull() ?: emptyArray()

        val bassDesc = descriptors.firstOrNull { it.type == UUID_BASS_BOOST }
        val eqDesc = descriptors.firstOrNull { it.type == UUID_EQUALIZER }
        val loudDesc = descriptors.firstOrNull { it.type == UUID_LOUDNESS }
        val dynDesc = descriptors.firstOrNull { it.type == UUID_DYNAMICS }
        val visDesc = descriptors.firstOrNull { it.type == UUID_VISUALIZER }

        var eqBandCount = 0
        if (eqDesc != null && globalEqualizer != null) {
            eqBandCount = runCatching { globalEqualizer?.numberOfBands?.toInt() ?: 0 }.getOrDefault(0)
        } else if (eqDesc != null) {
            // Probe safely using a short-lived Equalizer instance if possible
            runCatching {
                val probe = Equalizer(0, 0)
                eqBandCount = probe.numberOfBands.toInt()
                probe.release()
            }
        }

        val items = listOf(
            EffectCapabilityItem(
                name = "BassBoost (Android HAL)",
                uuid = UUID_BASS_BOOST.toString(),
                implementor = bassDesc?.implementor ?: "Not Present",
                isAvailable = bassDesc != null,
                attachedToSession = globalBassBoost != null,
                notes = if (bassDesc != null) "Hardware/HAL descriptor found" else "Missing in device audio_effects.xml"
            ),
            EffectCapabilityItem(
                name = "Graphic Equalizer",
                uuid = UUID_EQUALIZER.toString(),
                implementor = eqDesc?.implementor ?: "Not Present",
                isAvailable = eqDesc != null,
                attachedToSession = globalEqualizer != null,
                notes = if (eqDesc != null) "${if (eqBandCount > 0) eqBandCount else 5} hardware bands; BASSFORGE X software cascade supports up to 20 bands" else "Hardware EQ absent; software DSP active on Internal Player"
            ),
            EffectCapabilityItem(
                name = "LoudnessEnhancer",
                uuid = UUID_LOUDNESS.toString(),
                implementor = loudDesc?.implementor ?: "Not Present",
                isAvailable = loudDesc != null,
                attachedToSession = globalLoudness != null,
                notes = if (loudDesc != null) "Supports perceptual gain enhancement" else "Not reported by HAL"
            ),
            EffectCapabilityItem(
                name = "DynamicsProcessing (API 28+)",
                uuid = UUID_DYNAMICS.toString(),
                implementor = dynDesc?.implementor ?: "Not Present",
                isAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynDesc != null,
                attachedToSession = globalDynamics != null,
                notes = when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> "Requires Android 9+ (API 28)"
                    dynDesc != null -> "Multi-band compressor + limiter + pre/post EQ available"
                    else -> "Not exposed by OEM audio HAL"
                }
            ),
            EffectCapabilityItem(
                name = "Audio Visualizer",
                uuid = UUID_VISUALIZER.toString(),
                implementor = visDesc?.implementor ?: "Not Present",
                isAvailable = visDesc != null,
                attachedToSession = false,
                notes = "Internal Player uses zero-permission PCM FFT; External requires RECORD_AUDIO + HAL support"
            )
        )

        val anyHalSupported = bassDesc != null || eqDesc != null || loudDesc != null || dynDesc != null
        val mode = when {
            internalPlayerActive -> AudioProcessingMode.INTERNAL_CUSTOM_DSP
            globalMixAttached -> AudioProcessingMode.GLOBAL_MIX_EFFECT
            anyHalSupported -> AudioProcessingMode.SESSION_EFFECT_ONLY
            else -> AudioProcessingMode.HARDWARE_UNSUPPORTED
        }

        val summary = when (mode) {
            AudioProcessingMode.INTERNAL_CUSTOM_DSP ->
                "Internal Player active: running 64-bit custom Biquad DSP, harmonic bass synthesis & speaker limiter."
            AudioProcessingMode.GLOBAL_MIX_EFFECT ->
                "System AudioEffect attached on session 0. Note: Some third-party apps use direct/offload output that bypasses session 0."
            AudioProcessingMode.SESSION_EFFECT_ONLY ->
                "Global session 0 effect attachment was rejected by Android/OEM HAL (${Build.MANUFACTURER} ${Build.MODEL}). Use the built-in Offline Player for guaranteed custom DSP."
            AudioProcessingMode.HARDWARE_UNSUPPORTED ->
                "System AudioEffect HAL unavailable on ${Build.MODEL}. Use built-in Offline Player for software DSP."
        }

        _report.value = AudioCompatibilityReport(
            deviceManufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            deviceModel = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            processingMode = mode,
            bassBoostSupported = bassDesc != null,
            equalizerSupported = eqDesc != null,
            equalizerBandCount = if (eqBandCount > 0) eqBandCount else 5,
            loudnessEnhancerSupported = loudDesc != null,
            dynamicsProcessingSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynDesc != null,
            visualizerSupported = visDesc != null,
            globalMixAttachable = globalMixAttached,
            effects = items,
            summaryNote = summary
        )
    }

    /**
     * Attempts legitimate AudioEffect attachment on global mix (session 0) for external playback.
     * Gracefully catches RuntimeException / UnsupportedOperationException on restricted ROMs.
     */
    fun attachToExternalGlobalMix(internalPlayerActive: Boolean) {
        if (attachedSessionId == 0 && globalMixAttached) {
            refreshCapabilities(internalPlayerActive)
            return
        }
        releaseEffects()
        attachedSessionId = 0

        var attachedAny = false
        runCatching {
            val bb = BassBoost(0, 0)
            globalBassBoost = bb
            attachedAny = true
        }
        runCatching {
            val eq = Equalizer(0, 0)
            globalEqualizer = eq
            attachedAny = true
        }
        runCatching {
            val le = LoudnessEnhancer(0)
            globalLoudness = le
            attachedAny = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true, 5,
                    true, 2,
                    true, 5,
                    true
                ).build()
                globalDynamics = DynamicsProcessing(0, 0, cfg)
                attachedAny = true
            }
        }
        globalMixAttached = attachedAny
        refreshCapabilities(internalPlayerActive)
    }

    /**
     * Syncs user DSP/EQ/Volume parameters to attached Android AudioEffects when external apps play.
     * Note: When Internal Player is active, custom Kotlin PCM DSP handles processing directly,
     * so hardware AudioEffects are kept disabled to avoid double-stacking!
     */
    fun syncExternalEffects(
        internalPlayerActive: Boolean,
        bassState: BassEngineState,
        eqState: EqualizerState,
        volumeState: VolumeEngineState
    ) {
        if (internalPlayerActive) {
            // Avoid stacking hardware BassBoost/EQ on top of our full software PCM DSP!
            runCatching { globalBassBoost?.enabled = false }
            runCatching { globalEqualizer?.enabled = false }
            runCatching { globalLoudness?.enabled = false }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { globalDynamics?.enabled = false }
            }
            refreshCapabilities(internalPlayerActive = true)
            return
        }

        if (!globalMixAttached) {
            attachToExternalGlobalMix(internalPlayerActive = false)
        }

        // Sync BassBoost (0..1000)
        globalBassBoost?.let { bb ->
            runCatching {
                val targetEnabled = bassState.isEnabled && bassState.intensityPercent > 0
                bb.enabled = targetEnabled
                if (targetEnabled && bb.strengthSupported) {
                    val nightScale = if (bassState.nightMode) 0.6f else 1.0f
                    val strength = ((bassState.intensityPercent / 100f) * 850f * nightScale)
                        .toInt().coerceIn(0, 1000).toShort()
                    bb.setStrength(strength)
                }
            }
        }

        // Sync Equalizer (strictly OFF when eqState.isEnabled == false)
        globalEqualizer?.let { eq ->
            runCatching {
                eq.enabled = eqState.isEnabled
                if (eqState.isEnabled) {
                    val numBands = eq.numberOfBands.toInt()
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    for (b in 0 until numBands) {
                        val centerHz = eq.getCenterFreq(b.toShort()) / 1000f
                        val gainDb = sampleGainAtFreq(centerHz, eqState)
                        val mb = (gainDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                        eq.setBandLevel(b.toShort(), mb)
                    }
                }
            }
        }

        // Sync LoudnessEnhancer (internal enhanced gain in millibels, capped for speaker safety)
        globalLoudness?.let { le ->
            runCatching {
                val gainMb = (volumeState.enhancedGainDb * 100f).toInt().coerceIn(0, 900)
                le.enabled = gainMb > 25
                if (gainMb > 25) {
                    le.setTargetGain(gainMb)
                }
            }
        }

        // Sync DynamicsProcessing Limiter (API 28+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            globalDynamics?.let { dp ->
                runCatching {
                    dp.enabled = bassState.isEnabled || eqState.isEnabled
                    val limiter = DynamicsProcessing.Limiter(
                        true, true, 0,
                        1.5f, 60f, 3.5f, -1.0f, 0f
                    )
                    dp.setLimiterAllChannelsTo(limiter)
                }
            }
        }
    }

    private fun sampleGainAtFreq(freqHz: Float, eqState: EqualizerState): Float {
        val freqs = eqState.bandMode.frequenciesHz
        if (freqs.isEmpty() || eqState.bandGainsDb.isEmpty()) return 0f
        var closestIdx = 0
        var minDist = Float.MAX_VALUE
        freqs.forEachIndexed { idx, f ->
            val d = kotlin.math.abs(kotlin.math.ln(freqHz.coerceAtLeast(20f)) - kotlin.math.ln(f))
            if (d < minDist) {
                minDist = d
                closestIdx = idx
            }
        }
        val raw = eqState.bandGainsDb.getOrElse(closestIdx) { 0f }
        return if (eqState.conflictGuardActive && freqHz <= 160f && raw > 0f) {
            (raw + eqState.conflictCompensationDb).coerceAtLeast(0f)
        } else {
            raw
        }
    }

    fun releaseEffects() {
        runCatching { globalBassBoost?.release() }
        runCatching { globalEqualizer?.release() }
        runCatching { globalLoudness?.release() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { globalDynamics?.release() }
        }
        globalBassBoost = null
        globalEqualizer = null
        globalLoudness = null
        globalDynamics = null
        globalMixAttached = false
        attachedSessionId = -1
    }
}
