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
    private var halGlobalMixVerified = false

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

    private var probedEqBandCount: Int = 0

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

    fun refreshCapabilities() {
        val descriptors = runCatching { AudioEffect.queryEffects() }.getOrNull() ?: emptyArray()

        val bassDesc = descriptors.firstOrNull { it.type == UUID_BASS_BOOST }
        val eqDesc = descriptors.firstOrNull { it.type == UUID_EQUALIZER }
        val loudDesc = descriptors.firstOrNull { it.type == UUID_LOUDNESS }
        val dynDesc = descriptors.firstOrNull { it.type == UUID_DYNAMICS }
        val visDesc = descriptors.firstOrNull { it.type == UUID_VISUALIZER }

        if (eqDesc != null && globalEqualizer != null) {
            probedEqBandCount = runCatching { globalEqualizer?.numberOfBands?.toInt() ?: probedEqBandCount }
                .getOrDefault(probedEqBandCount)
        } else if (eqDesc != null && probedEqBandCount <= 0) {
            // Probe once to avoid periodically allocating/releasing session-0 HAL effects
            runCatching {
                val probe = Equalizer(0, 0)
                probedEqBandCount = probe.numberOfBands.toInt()
                probe.release()
            }
        }

        val eqBandCount = if (probedEqBandCount > 0) probedEqBandCount else 5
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
                notes = if (eqDesc != null) "$eqBandCount hardware bands; system EQ curve mapped cleanly" else "Hardware EQ absent in HAL"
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
                    dynDesc != null -> "Low-latency multi-band compressor + limiter + pre/post EQ active"
                    else -> "Not exposed by OEM audio HAL"
                }
            ),
            EffectCapabilityItem(
                name = "Audio Visualizer",
                uuid = UUID_VISUALIZER.toString(),
                implementor = visDesc?.implementor ?: "Not Present",
                isAvailable = visDesc != null,
                attachedToSession = false,
                notes = "Uses Android Visualizer API when RECORD_AUDIO is granted"
            )
        )

        val anyHalSupported = bassDesc != null || eqDesc != null || loudDesc != null || dynDesc != null
        val mode = when {
            globalMixAttached || halGlobalMixVerified -> AudioProcessingMode.GLOBAL_MIX_EFFECT
            anyHalSupported -> AudioProcessingMode.SESSION_EFFECT_ONLY
            else -> AudioProcessingMode.HARDWARE_UNSUPPORTED
        }

        val summary = when (mode) {
            AudioProcessingMode.GLOBAL_MIX_EFFECT ->
                "System AudioEffect attached on session 0 (low-latency DSP active for Spotify, YouTube Music & external audio)."
            AudioProcessingMode.SESSION_EFFECT_ONLY ->
                "Global session 0 effect attachment was restricted by OEM HAL (${Build.MANUFACTURER} ${Build.MODEL})."
            AudioProcessingMode.HARDWARE_UNSUPPORTED ->
                "System AudioEffect HAL unavailable on ${Build.MODEL}."
        }

        _report.value = AudioCompatibilityReport(
            deviceManufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            deviceModel = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            processingMode = mode,
            bassBoostSupported = bassDesc != null,
            equalizerSupported = eqDesc != null,
            equalizerBandCount = eqBandCount,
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
    fun attachToExternalGlobalMix() {
        if (attachedSessionId == 0 && globalMixAttached) {
            refreshCapabilities()
            return
        }
        releaseEffects()
        attachedSessionId = 0

        var attachedAny = false
        // Prefer low-latency VARIANT_FAVOR_TIME_RESOLUTION DynamicsProcessing on API 28+
        // so OEM HALs do not stack conflicting effects or introduce pre-ringing echoes.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attachedTimeVariant = runCatching {
                val cfg = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
                    2,
                    true, 5,
                    true, 2,
                    true, 5,
                    true
                ).build()
                globalDynamics = createWithPriority { pri -> DynamicsProcessing(pri, 0, cfg) }
                true
            }.getOrDefault(false)

            if (attachedTimeVariant) {
                attachedAny = true
            } else {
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
        if (attachedAny) {
            halGlobalMixVerified = true
        }
        refreshCapabilities()
    }

    private inline fun <T> createWithPriority(factory: (Int) -> T): T {
        return try {
            factory(100)
        } catch (_: Throwable) {
            factory(0)
        }
    }

    /**
     * Syncs user DSP/EQ/Volume parameters to attached Android AudioEffects on session 0.
     * Uses split-band bass & vocal level separation so vocals never spike when bass is quiet.
     */
    fun syncExternalEffects(
        bassState: BassEngineState,
        eqState: EqualizerState,
        volumeState: VolumeEngineState,
        protectionConfig: com.example.domain.model.ProtectionConfig = com.example.domain.model.ProtectionConfig()
    ): ExternalSyncTelemetry {
        // Master power switch OFF: kill every applied effect (bass, volume boost, loudness, EQ, limiter)
        if (!bassState.isEnabled) {
            if (globalMixAttached) {
                disableAndReleaseEffects()
            }
            return ExternalSyncTelemetry(
                appliedBoostDb = 0f,
                configuredBassLoad = 0f,
                isLimitingActive = false
            )
        }

        if (!globalMixAttached) {
            attachToExternalGlobalMix()
        }

        val intensity = if (bassState.isEnabled) (bassState.intensityPercent / 100f).coerceIn(0f, 1f) else 0f
        val nightScale = if (bassState.nightMode) 0.65f else 1.0f
        val dpAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && globalDynamics != null

        // Volume Booster 0..200%: 100% is system max, 101..200% boosts loudness AND active bass!
        val boostFraction = ((volumeState.volumeBoosterPercent - 100).coerceIn(0, 100) / 100f)
        val boosterFullDb = boostFraction * 9.5f
        val boosterBassExtraDb = if (bassState.isEnabled) boostFraction * 7.5f else 0f

        // 1. Sync BassBoost ONLY when DynamicsProcessing is unavailable
        globalBassBoost?.let { bb ->
            runCatching {
                val targetEnabled = !dpAvailable && bassState.isEnabled && bassState.intensityPercent > 0
                if (lastBassBoostEnabled != targetEnabled) {
                    bb.enabled = targetEnabled
                    lastBassBoostEnabled = targetEnabled
                }
                if (targetEnabled && bb.strengthSupported) {
                    val boostedIntensity = (intensity * (1f + boostFraction * 0.25f)).coerceIn(0f, 1f)
                    val strength = (boostedIntensity * 1000f * nightScale)
                        .toInt().coerceIn(0, 1000).toShort()
                    if (kotlin.math.abs(strength - lastBassBoostStrength) >= 12) {
                        bb.setStrength(strength)
                        lastBassBoostStrength = strength
                    }
                }
            }
        }

        // Compute low-end and total gain targets for HAL DynamicsProcessing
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

        val cinemaSubExtra = if (bassState.cinemaMode) 2.2f else 0f
        val subGain = if (bassState.isEnabled) {
            (((rawShelf * 0.72f + cinemaSubExtra) * intensity + boosterBassExtraDb * 0.55f) * nightScale)
                .coerceIn(0f, 15.0f)
        } else 0f
        val bassPunchGain = if (bassState.isEnabled) {
            (((rawShelf * 0.42f + rawPunch * 0.40f) * intensity + boosterBassExtraDb * 0.35f) * nightScale)
                .coerceIn(0f, 11.0f)
        } else 0f
        val adaptEnabled = bassState.smartBassAdaptation
        val bassPostGain = if (bassState.isEnabled) {
            (((if (adaptEnabled) 7.5f else 4.6f) * intensity + boosterBassExtraDb * 0.65f) * nightScale)
                .coerceIn(0f, 12.2f)
        } else 0f

        val normalTrimDb = if (volumeState.normalGainPercent < 100) {
            (20.0 * kotlin.math.log10((volumeState.normalGainPercent / 100.0).coerceAtLeast(0.05))).toFloat()
        } else 0f
        val belowHundredDigitalTrimDb = if (volumeState.volumeBoosterPercent < 100) {
            // System STREAM_MUSIC already scales 0..100%, apply gentle -3 dB contour near low settings only
            ((volumeState.volumeBoosterPercent - 100) / 100f) * 3.0f
        } else 0f
        val loudnessExtraDb = if (volumeState.dynamicLoudnessEnabled) 1.1f else 0f
        val autoLevelDb = if (volumeState.autoLevelBalanceEnabled) 0.7f else 0f
        val inputGainDb = (volumeState.enhancedGainDb * 0.48f + boosterFullDb + loudnessExtraDb + autoLevelDb + normalTrimDb + belowHundredDigitalTrimDb)
            .coerceIn(-12f, 18.5f)

        // 2. Sync DynamicsProcessing (API 28+): split-band MBC prevents vocal surges + smooth soft Limiter
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            globalDynamics?.let { dp ->
                runCatching {
                    val active = bassState.isEnabled || eqState.isEnabled ||
                        volumeState.enhancedGainDb > 0.2f || volumeState.volumeBoosterPercent > 100
                    if (lastDpActive != active) {
                        dp.enabled = active
                        lastDpActive = active
                    }
                    if (active) {
                        if (lastDpInputGainDb.isNaN() || kotlin.math.abs(inputGainDb - lastDpInputGainDb) >= 0.25f) {
                            dp.setInputGainAllChannelsTo(inputGainDb)
                            lastDpInputGainDb = inputGainDb
                        }

                        // PreEq + Adaptive Split-Band MBC
                        val bassKey = "${bassState.isEnabled}:${profile.name}:${bassState.intensityPercent}:${bassState.nightMode}:${bassState.cinemaMode}:${bassState.smartBassAdaptation}:${bassState.smartVocalClarity}:${rawShelf}:${rawPunch}:${volumeState.dynamicLoudnessEnabled}:${volumeState.autoLevelBalanceEnabled}:${volumeState.enhancedGainDb > 2f}:${volumeState.volumeBoosterPercent}"
                        if (lastDpBassKey != bassKey) {
                            lastDpBassKey = bassKey
                            val mudCut = if (bassState.isEnabled) (profile.mudCutDb * 0.75f * intensity).coerceIn(-4.2f, 0f) else 0f

                            // Gently warm down 1.6 kHz and 3.6 kHz vocal midrange so boosted bass dominates cleanly
                            val upperMidTuck = if (bassState.isEnabled) -1.8f else 0f
                            val presenceTuck = if (bassState.isEnabled) {
                                if (bassState.smartVocalClarity) -0.4f else -2.0f
                            } else 0f

                            dp.setPreEqBandAllChannelsTo(0, DynamicsProcessing.EqBand(bassState.isEnabled, 50f, subGain))
                            dp.setPreEqBandAllChannelsTo(1, DynamicsProcessing.EqBand(bassState.isEnabled, 102f, bassPunchGain))
                            dp.setPreEqBandAllChannelsTo(2, DynamicsProcessing.EqBand(bassState.isEnabled, 265f, mudCut))
                            dp.setPreEqBandAllChannelsTo(3, DynamicsProcessing.EqBand(bassState.isEnabled, 1600f, upperMidTuck))
                            dp.setPreEqBandAllChannelsTo(4, DynamicsProcessing.EqBand(bassState.isEnabled, 3600f, presenceTuck))

                            // MBC Band 0 (0..195Hz): carries massive smooth bass + Volume Booster bass lift
                            dp.setMbcBandAllChannelsTo(
                                0,
                                DynamicsProcessing.MbcBand(
                                    bassState.isEnabled,
                                    195f,
                                    18f,
                                    210f,
                                    if (adaptEnabled) 1.55f else 1.40f,
                                    if (adaptEnabled) -24f else -16f,
                                    10f,
                                    -75f,
                                    1.0f,
                                    0f,
                                    bassPostGain
                                )
                            )

                            // MBC Band 1 (195..20000Hz): holds vocal ceiling steady while boosting smoothly above 100%
                            val vocalBandActive = bassState.isEnabled || volumeState.autoLevelBalanceEnabled ||
                                volumeState.enhancedGainDb > 2f || volumeState.volumeBoosterPercent > 100
                            val baseVocalPost = if (bassState.isEnabled) {
                                if (bassState.smartVocalClarity) -1.5f else -3.2f
                            } else 0f
                            val vocalPostGain = (baseVocalPost + boostFraction * 3.5f).coerceIn(-4f, 3.5f)
                            dp.setMbcBandAllChannelsTo(
                                1,
                                DynamicsProcessing.MbcBand(
                                    vocalBandActive,
                                    20000f,
                                    10f,
                                    280f,
                                    3.6f,
                                    -26f,
                                    8f,
                                    -75f,
                                    1.0f,
                                    0f,
                                    vocalPostGain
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

                        // Smooth Limiter guards amplified Volume Booster & sub-bass headroom without scratching
                        val halCeilingDb = protectionConfig.limiterCeilingDb.coerceIn(-4.0f, -1.6f)
                        val limKey = "${protectionConfig.limiterEnabled}:$halCeilingDb"
                        if (lastDpLimiterKey != limKey) {
                            val limiter = DynamicsProcessing.Limiter(
                                true,
                                protectionConfig.limiterEnabled,
                                0,
                                1.5f,
                                260f,
                                5.5f,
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
                val extraContour = if (volumeState.dynamicLoudnessEnabled) 140f else 0f
                val targetMb = if (dpAvailable) {
                    0
                } else {
                    (volumeState.enhancedGainDb * 60f + boostFraction * 700f + extraContour).toInt().coerceIn(0, 1650)
                }
                val wantEnabled = !dpAvailable && targetMb > 25
                if (lastLoudnessEnabled != wantEnabled) {
                    le.enabled = wantEnabled
                    lastLoudnessEnabled = wantEnabled
                }
                if (wantEnabled && (lastLoudnessMb < 0 || kotlin.math.abs(targetMb - lastLoudnessMb) >= 25)) {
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
                val halKey = "${shouldEnableEq}:${dpAvailable}:${bassState.isEnabled}:${bassState.activeProfile.name}:${bassState.intensityPercent}:${bassState.nightMode}:${volumeState.volumeBoosterPercent}:${eqState.isEnabled}:${eqState.bandGainsDb.joinToString(",")}"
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
                            totalDb += sampleExternalBassCurveDb(centerHz, bassState, intensity * nightScale) +
                                if (centerHz <= 160f) boosterBassExtraDb * 0.6f else 0f
                        }
                        val mb = (totalDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                        eq.setBandLevel(b.toShort(), mb)
                    }
                }
            }
        }

        val totalAppliedGainDb = (inputGainDb + (subGain + bassPostGain) * 0.45f).coerceAtLeast(0f)
        val estimatedBassRatio = if (bassState.isEnabled) {
            ((subGain + bassPostGain) / 28f).coerceIn(0.15f, 0.92f)
        } else 0.1f

        return ExternalSyncTelemetry(
            appliedBoostDb = totalAppliedGainDb,
            configuredBassLoad = estimatedBassRatio,
            isLimitingActive = protectionConfig.limiterEnabled && (bassState.isEnabled || volumeState.enhancedGainDb > 0.2f || volumeState.volumeBoosterPercent > 100)
        )
    }

    data class ExternalSyncTelemetry(
        val appliedBoostDb: Float = 0f,
        val configuredBassLoad: Float = 0f,
        val isLimitingActive: Boolean = false
    )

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

    private fun disableAndReleaseEffects() {
        runCatching {
            globalBassBoost?.let { bb ->
                if (bb.strengthSupported) bb.setStrength(0)
                bb.enabled = false
            }
        }
        runCatching {
            globalEqualizer?.let { eq ->
                eq.enabled = false
            }
        }
        runCatching {
            globalLoudness?.let { le ->
                le.setTargetGain(0)
                le.enabled = false
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                globalDynamics?.let { dp ->
                    dp.setInputGainAllChannelsTo(0f)
                    dp.enabled = false
                }
            }
        }
        releaseEffects()
        refreshCapabilities()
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
