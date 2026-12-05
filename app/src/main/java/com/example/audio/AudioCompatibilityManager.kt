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

    // Differential caches to avoid resetting AudioFlinger stages while dragging sliders
    private var lastDpActive: Boolean? = null
    private var lastDpLimiterKey: String? = null
    private var lastDpInputGainDb: Float = Float.NaN
    private var lastDpBassKey: String? = null
    private var lastDpEqKey: String? = null
    private var lastBassBoostStrength: Short = -1
    private var lastBassBoostEnabled: Boolean? = null
    private var lastLoudnessMb: Int = -1
    private var lastLoudnessEnabled: Boolean? = null
    private var lastHalEqEnabled: Boolean? = null
    private var lastHalEqKey: String? = null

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
        // Prefer single unified DynamicsProcessing stage on API 28+ so OEM HALs do not stack/buffer extra effects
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
                globalDynamics = createWithPriority { pri -> DynamicsProcessing(pri, 0, cfg) }
                attachedAny = true
            }
        }
        if (globalDynamics == null) {
            runCatching {
                val bb = createWithPriority { pri -> BassBoost(pri, 0) }
                globalBassBoost = bb
                attachedAny = true
            }
            runCatching {
                val eq = createWithPriority { pri -> Equalizer(pri, 0) }
                globalEqualizer = eq
                attachedAny = true
            }
            runCatching {
                val le = createWithPriority { _ -> LoudnessEnhancer(0) }
                globalLoudness = le
                attachedAny = true
            }
        }
        globalMixAttached = attachedAny
        refreshCapabilities(internalPlayerActive)
    }

    private inline fun <T> createWithPriority(factory: (Int) -> T): T {
        return try {
            factory(100)
        } catch (_: Throwable) {
            factory(0)
        }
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
        volumeState: VolumeEngineState,
        protectionConfig: com.example.domain.model.ProtectionConfig = com.example.domain.model.ProtectionConfig()
    ) {
        if (internalPlayerActive) {
            // Avoid stacking hardware BassBoost/EQ on top of our full software PCM DSP!
            if (lastBassBoostEnabled != false) {
                runCatching { globalBassBoost?.enabled = false }
                lastBassBoostEnabled = false
            }
            if (lastHalEqEnabled != false) {
                runCatching { globalEqualizer?.enabled = false }
                lastHalEqEnabled = false
            }
            if (lastLoudnessEnabled != false) {
                runCatching { globalLoudness?.enabled = false }
                lastLoudnessEnabled = false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && lastDpActive != false) {
                runCatching { globalDynamics?.enabled = false }
                lastDpActive = false
            }
            refreshCapabilities(internalPlayerActive = true)
            return
        }

        if (!globalMixAttached) {
            attachToExternalGlobalMix(internalPlayerActive = false)
        }

        val intensity = if (bassState.isEnabled) (bassState.intensityPercent / 100f).coerceIn(0f, 1f) else 0f
        val nightScale = if (bassState.nightMode) 0.65f else 1.0f
        val dpAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && globalDynamics != null

        // 1. Sync BassBoost ONLY when DynamicsProcessing is unavailable (prevents +35dB AudioFlinger clipping!)
        globalBassBoost?.let { bb ->
            runCatching {
                val targetEnabled = !dpAvailable && bassState.isEnabled && bassState.intensityPercent > 0
                if (lastBassBoostEnabled != targetEnabled) {
                    bb.enabled = targetEnabled
                    lastBassBoostEnabled = targetEnabled
                }
                if (targetEnabled && bb.strengthSupported) {
                    val strength = (intensity * 900f * nightScale)
                        .toInt().coerceIn(0, 900).toShort()
                    if (kotlin.math.abs(strength - lastBassBoostStrength) >= 10) {
                        bb.setStrength(strength)
                        lastBassBoostStrength = strength
                    }
                }
            }
        }

        // 2. Sync DynamicsProcessing (API 28+): single unified float mastering stage with adaptive MBC + brickwall Limiter
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            globalDynamics?.let { dp ->
                runCatching {
                    val active = bassState.isEnabled || eqState.isEnabled || volumeState.enhancedGainDb > 0.2f
                    if (lastDpActive != active) {
                        dp.enabled = active
                        lastDpActive = active
                    }
                    if (active) {
                        val normalTrimDb = if (volumeState.normalGainPercent < 100) {
                            (20.0 * kotlin.math.log10((volumeState.normalGainPercent / 100.0).coerceAtLeast(0.05))).toFloat()
                        } else 0f
                        val loudnessExtraDb = if (volumeState.dynamicLoudnessEnabled) 2.2f else 0f
                        val autoLevelDb = if (volumeState.autoLevelBalanceEnabled) 1.5f else 0f
                        val inputGainDb = (volumeState.enhancedGainDb * 0.72f + loudnessExtraDb + autoLevelDb + normalTrimDb)
                            .coerceIn(-12f, 17.5f)
                        if (lastDpInputGainDb.isNaN() || kotlin.math.abs(inputGainDb - lastDpInputGainDb) >= 0.18f) {
                            dp.setInputGainAllChannelsTo(inputGainDb)
                            lastDpInputGainDb = inputGainDb
                        }

                        // PreEq + Adaptive MBC only when bass/acoustic mode parameters change
                        val profile = bassState.activeProfile
                        val rawShelf = if (profile == com.example.domain.model.BassProfile.CUSTOM_BASS) {
                            bassState.customParams.shelfGainDb
                        } else {
                            profile.maxShelfGainDb
                        }
                        val rawPunch = if (profile == com.example.domain.model.BassProfile.CUSTOM_BASS) {
                            bassState.customParams.punchGainDb
                        } else {
                            profile.maxPunchGainDb
                        }
                        val bassKey = "${bassState.isEnabled}:${profile.name}:${bassState.intensityPercent}:${bassState.nightMode}:${bassState.cinemaMode}:${bassState.smartBassAdaptation}:${bassState.smartVocalClarity}:${rawShelf}:${rawPunch}:${volumeState.dynamicLoudnessEnabled}"
                        if (lastDpBassKey != bassKey) {
                            lastDpBassKey = bassKey
                            val cinemaSubExtra = if (bassState.cinemaMode) 1.5f else 0f
                            val subGain = if (bassState.isEnabled) ((rawShelf * 0.68f + cinemaSubExtra) * intensity * nightScale).coerceIn(0f, 11.8f) else 0f
                            val bassPunchGain = if (bassState.isEnabled) ((rawShelf * 0.34f + rawPunch * 0.32f) * intensity * nightScale).coerceIn(0f, 6.2f) else 0f
                            val mudCut = if (bassState.isEnabled) (profile.mudCutDb * 0.65f * intensity).coerceIn(-4f, 0f) else 0f
                            // Keep external vocal presence restrained so vocals never overtake bass drops
                            val vocalPresence = if (bassState.isEnabled && bassState.smartVocalClarity) {
                                (profile.vocalClarityBoostDb * 0.55f * intensity).coerceIn(0f, 0.9f)
                            } else if (bassState.isEnabled) {
                                -0.6f
                            } else 0f

                            dp.setPreEqBandAllChannelsTo(0, DynamicsProcessing.EqBand(bassState.isEnabled, 48f, subGain))
                            dp.setPreEqBandAllChannelsTo(1, DynamicsProcessing.EqBand(bassState.isEnabled, 98f, bassPunchGain))
                            dp.setPreEqBandAllChannelsTo(2, DynamicsProcessing.EqBand(bassState.isEnabled, 270f, mudCut))
                            dp.setPreEqBandAllChannelsTo(3, DynamicsProcessing.EqBand(false, 1800f, 0f))
                            dp.setPreEqBandAllChannelsTo(4, DynamicsProcessing.EqBand(bassState.isEnabled, 4200f, vocalPresence))

                            // MBC Band 0 (0..185Hz): adaptive upward bass lift on quiet bass sections & round compression on drops
                            val adaptEnabled = bassState.smartBassAdaptation
                            val bassPostGain = if (bassState.isEnabled) {
                                ((if (adaptEnabled) 4.2f else 2.0f) * intensity * nightScale).coerceIn(0f, 5.2f)
                            } else 0f
                            dp.setMbcBandAllChannelsTo(
                                0,
                                DynamicsProcessing.MbcBand(
                                    bassState.isEnabled,
                                    185f,
                                    22f,
                                    220f,
                                    if (adaptEnabled) 1.75f else 1.55f,
                                    if (adaptEnabled) -22f else -15f,
                                    10f,
                                    -80f,
                                    1.0f,
                                    0f,
                                    bassPostGain
                                )
                            )
                            // MBC Band 1 (185..20000Hz): gently smooths vocal peaks so vocals stay balanced under bass
                            dp.setMbcBandAllChannelsTo(
                                1,
                                DynamicsProcessing.MbcBand(
                                    true,
                                    20000f,
                                    16f,
                                    200f,
                                    1.95f,
                                    -15f,
                                    8f,
                                    -80f,
                                    1.0f,
                                    0f,
                                    if (volumeState.dynamicLoudnessEnabled) 1.0f else 0f
                                )
                            )
                        }

                        // PostEq: User Graphic Equalizer only when EQ state changes
                        val eqKey = "${eqState.isEnabled}:${eqState.bandMode.name}:${eqState.conflictGuardActive}:${eqState.conflictCompensationDb}:${eqState.bandGainsDb.joinToString(",")}"
                        if (lastDpEqKey != eqKey) {
                            lastDpEqKey = eqKey
                            val postFreqs = floatArrayOf(65f, 250f, 1000f, 4000f, 16000f)
                            for (b in postFreqs.indices) {
                                val g = if (eqState.isEnabled) sampleGainAtFreq(postFreqs[b], eqState) else 0f
                                dp.setPostEqBandAllChannelsTo(
                                    b,
                                    DynamicsProcessing.EqBand(eqState.isEnabled, postFreqs[b], g.coerceIn(-12f, 12f))
                                )
                            }
                        }

                        // Zero-lookahead HAL Limiter requires ultra-fast attack (0.35ms) + brickwall ratio (12:1)
                        // and <= -1.2 dBFS threshold so AudioFlinger never clips or scratches on external apps!
                        val halCeilingDb = protectionConfig.limiterCeilingDb.coerceIn(-3.5f, -1.2f)
                        val limKey = "${protectionConfig.limiterEnabled}:$halCeilingDb"
                        if (lastDpLimiterKey != limKey) {
                            val limiter = DynamicsProcessing.Limiter(
                                true,
                                protectionConfig.limiterEnabled,
                                0,
                                0.35f,
                                180f,
                                12.0f,
                                halCeilingDb,
                                0f
                            )
                            dp.setLimiterAllChannelsTo(limiter)
                            lastDpLimiterKey = limKey
                        }
                    }
                }
            }
        }

        // 3. Sync LoudnessEnhancer ONLY as fallback when DynamicsProcessing is unavailable
        globalLoudness?.let { le ->
            runCatching {
                val extraContour = if (volumeState.dynamicLoudnessEnabled) 180f else 0f
                val targetMb = if (dpAvailable) {
                    0
                } else {
                    (volumeState.enhancedGainDb * 80f + extraContour).toInt().coerceIn(0, 1200)
                }
                val wantEnabled = !dpAvailable && targetMb > 25
                if (lastLoudnessEnabled != wantEnabled) {
                    le.enabled = wantEnabled
                    lastLoudnessEnabled = wantEnabled
                }
                if (wantEnabled && (lastLoudnessMb < 0 || kotlin.math.abs(targetMb - lastLoudnessMb) >= 20)) {
                    le.setTargetGain(targetMb)
                    lastLoudnessMb = targetMb
                }
            }
        }

        // 4. Sync HAL Equalizer ONLY as fallback when DynamicsProcessing is unavailable
        globalEqualizer?.let { eq ->
            runCatching {
                val shouldEnableEq = !dpAvailable && (eqState.isEnabled || bassState.isEnabled)
                if (lastHalEqEnabled != shouldEnableEq) {
                    eq.enabled = shouldEnableEq
                    lastHalEqEnabled = shouldEnableEq
                }
                val halKey = "${shouldEnableEq}:${dpAvailable}:${bassState.isEnabled}:${bassState.activeProfile.name}:${bassState.intensityPercent}:${bassState.nightMode}:${eqState.isEnabled}:${eqState.bandGainsDb.joinToString(",")}"
                if (shouldEnableEq && lastHalEqKey != halKey) {
                    lastHalEqKey = halKey
                    val numBands = eq.numberOfBands.toInt()
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    for (b in 0 until numBands) {
                        val centerHz = eq.getCenterFreq(b.toShort()) / 1000f
                        var totalDb = if (eqState.isEnabled) sampleGainAtFreq(centerHz, eqState) else 0f
                        if (!dpAvailable && bassState.isEnabled) {
                            totalDb += sampleExternalBassCurveDb(centerHz, bassState, intensity * nightScale)
                        }
                        val mb = (totalDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                        eq.setBandLevel(b.toShort(), mb)
                    }
                }
            }
        }
    }

    private fun sampleExternalBassCurveDb(
        freqHz: Float,
        bassState: BassEngineState,
        effectiveIntensity: Float
    ): Float {
        val profile = bassState.activeProfile
        val rawShelf = if (profile == com.example.domain.model.BassProfile.CUSTOM_BASS) {
            bassState.customParams.shelfGainDb
        } else {
            profile.maxShelfGainDb
        }
        return when {
            freqHz <= 95f -> rawShelf * effectiveIntensity
            freqHz <= 170f -> rawShelf * 0.60f * effectiveIntensity
            freqHz in 220f..340f -> profile.mudCutDb * effectiveIntensity
            freqHz in 2400f..5000f && bassState.smartVocalClarity -> profile.vocalClarityBoostDb * 0.7f
            else -> 0f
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
        lastDpActive = null
        lastDpLimiterKey = null
        lastDpInputGainDb = Float.NaN
        lastDpBassKey = null
        lastDpEqKey = null
        lastBassBoostStrength = -1
        lastBassBoostEnabled = null
        lastLoudnessMb = -1
        lastLoudnessEnabled = null
        lastHalEqEnabled = null
        lastHalEqKey = null
    }
}
