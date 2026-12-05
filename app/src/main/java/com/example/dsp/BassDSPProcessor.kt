package com.example.dsp

import com.example.domain.model.BassEngineState
import com.example.domain.model.BassProfile
import com.example.domain.model.CustomBassParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Core Advanced Deep Bass DSP Processor.
 * Implements:
 * - Speaker-safe 2nd-order Butterworth subsonic High-Pass Filter
 * - Frequency-aware Low-Shelf Bass Filter
 * - Parametric Kick-Punch & Mud-Cut filters
 * - Smart Vocal Clarity presence contour
 * - Controlled Psychoacoustic Harmonic Bass Synthesis (2nd + 3rd harmonics)
 * - Smart Bass Adaptation & Night/Cinema modes
 * - Smooth parameter interpolation with sample-rate awareness
 */
class BassDSPProcessor(
    private val protectionEngine: SpeakerProtectionEngine
) {
    private val _state = MutableStateFlow(BassEngineState())
    val state: StateFlow<BassEngineState> = _state.asStateFlow()

    // Biquad processing chain
    private val subsonicHpf = BiquadFilter()
    private val lowShelf = BiquadFilter()
    private val subWeightPeak = BiquadFilter()
    private val punchPeak = BiquadFilter()
    private val mudCut = BiquadFilter()
    private val vocalClarity = BiquadFilter()

    // Harmonic synthesis band filters
    private val subExtractLp = BiquadFilter()
    private val harmonicHp = BiquadFilter()

    private var sampleRateHz = 48000
    private var smoothedIntensity = 0.75
    private var smoothedHarmonicDrive = 0.68
    private var adaptiveScale = 1.0
    private var harmonicDcL = 0.0
    private var harmonicDcR = 0.0
    private var dirtyCoefficients = true

    // Max safe bass gain cap supplied by active SpeakerProfile / OutputDeviceType
    @Volatile
    private var deviceMaxSafeBassGainDb: Float = 15.5f

    init {
        configureSampleRate(48000)
    }

    fun configureSampleRate(rateHz: Int) {
        sampleRateHz = max(8000, rateHz)
        dirtyCoefficients = true
    }

    fun setEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(isEnabled = enabled)
    }

    fun setProfile(profile: BassProfile) {
        _state.value = _state.value.copy(
            activeProfile = profile,
            cinemaMode = profile == BassProfile.CINEMA_BASS || _state.value.cinemaMode
        )
        dirtyCoefficients = true
    }

    fun setIntensityPercent(percent: Int) {
        _state.value = _state.value.copy(intensityPercent = percent.coerceIn(0, 100))
        dirtyCoefficients = true
    }

    fun updateCustomParams(params: CustomBassParams) {
        _state.value = _state.value.copy(
            activeProfile = BassProfile.CUSTOM_BASS,
            customParams = params.copy(
                shelfFreqHz = params.shelfFreqHz.coerceIn(45f, 150f),
                shelfGainDb = params.shelfGainDb.coerceIn(0f, 16f),
                punchFreqHz = params.punchFreqHz.coerceIn(65f, 180f),
                punchGainDb = params.punchGainDb.coerceIn(-3f, 10f),
                harmonicDrive = params.harmonicDrive.coerceIn(0f, 1f),
                highPassCutoffHz = params.highPassCutoffHz.coerceIn(20f, 140f),
                mudCutDb = params.mudCutDb.coerceIn(-6f, 2f)
            )
        )
        dirtyCoefficients = true
    }

    fun setSmartBassAdaptation(enabled: Boolean) {
        _state.value = _state.value.copy(smartBassAdaptation = enabled)
        dirtyCoefficients = true
    }

    fun setSmartVocalClarity(enabled: Boolean) {
        _state.value = _state.value.copy(smartVocalClarity = enabled)
        dirtyCoefficients = true
    }

    fun setCinemaMode(enabled: Boolean) {
        _state.value = _state.value.copy(cinemaMode = enabled)
        dirtyCoefficients = true
    }

    fun setNightMode(enabled: Boolean) {
        _state.value = _state.value.copy(nightMode = enabled)
        dirtyCoefficients = true
    }

    fun setSafeHighPassHz(cutoffHz: Float, maxSafeGainDb: Float = deviceMaxSafeBassGainDb) {
        deviceMaxSafeBassGainDb = maxSafeGainDb.coerceIn(5f, 18f)
        _state.value = _state.value.copy(safeHighPassHz = cutoffHz.coerceIn(20f, 140f))
        dirtyCoefficients = true
    }

    fun applyProfileConfig(
        enabled: Boolean,
        profile: BassProfile,
        intensityPercent: Int,
        safeHighPassHz: Float,
        maxSafeGainDb: Float,
        smartBassAdaptation: Boolean,
        smartVocalClarity: Boolean,
        cinemaMode: Boolean,
        nightMode: Boolean
    ) {
        deviceMaxSafeBassGainDb = maxSafeGainDb.coerceIn(5f, 18f)
        _state.value = _state.value.copy(
            isEnabled = enabled,
            activeProfile = profile,
            intensityPercent = intensityPercent.coerceIn(0, 100),
            safeHighPassHz = safeHighPassHz.coerceIn(20f, 140f),
            smartBassAdaptation = smartBassAdaptation,
            smartVocalClarity = smartVocalClarity,
            cinemaMode = cinemaMode,
            nightMode = nightMode
        )
        dirtyCoefficients = true
    }

    fun resetFilterStates() {
        subsonicHpf.resetState()
        lowShelf.resetState()
        subWeightPeak.resetState()
        punchPeak.resetState()
        mudCut.resetState()
        vocalClarity.resetState()
        subExtractLp.resetState()
        harmonicHp.resetState()
        harmonicDcL = 0.0
        harmonicDcR = 0.0
    }

    private fun effectiveParameters(state: BassEngineState): EffectiveDspParams {
        val profile = state.activeProfile
        val custom = state.customParams
        val intensity = state.intensityPercent / 100.0

        val baseShelfFreq = if (profile == BassProfile.CUSTOM_BASS) custom.shelfFreqHz else profile.shelfFreqHz
        val rawShelfGain = if (profile == BassProfile.CUSTOM_BASS) custom.shelfGainDb else profile.maxShelfGainDb
        val basePunchFreq = if (profile == BassProfile.CUSTOM_BASS) custom.punchFreqHz else profile.punchFreqHz
        val rawPunchGain = if (profile == BassProfile.CUSTOM_BASS) custom.punchGainDb else profile.maxPunchGainDb
        val rawHarmonic = if (profile == BassProfile.CUSTOM_BASS) custom.harmonicDrive else profile.subHarmonicDrive
        val baseMudCut = if (profile == BassProfile.CUSTOM_BASS) custom.mudCutDb else profile.mudCutDb
        val profileHpf = if (profile == BassProfile.CUSTOM_BASS) custom.highPassCutoffHz else profile.defaultHighPassFloorHz

        // Speaker safety: never allow HPF below safeHighPassHz
        val effectiveHpf = max(state.safeHighPassHz, profileHpf)

        // Night mode gently reigns in sub-bass peak & boosts vocal intelligibility
        val nightScale = if (state.nightMode) 0.65 else 1.0
        val cinemaShelfExtra = if (state.cinemaMode) 2.2 else 0.0
        val protScale = protectionEngine.getDynamicBassScale()
        val adaptScale = if (state.smartBassAdaptation) adaptiveScale else 1.0

        val combinedScale = intensity * nightScale * protScale * adaptScale
        val cappedShelfGain = ((rawShelfGain + cinemaShelfExtra) * combinedScale)
            .coerceIn(0.0, deviceMaxSafeBassGainDb.toDouble())
        val subWeightFreq = (effectiveHpf * 1.38).coerceIn(52.0, 92.0)
        val subWeightGain = (cappedShelfGain * 0.28).coerceIn(0.0, 4.5)
        val cappedPunchGain = (rawPunchGain * combinedScale).coerceIn(-3.0, 9.5)
        val vocalBoost = if (state.smartVocalClarity) {
            profile.vocalClarityBoostDb * (0.65 + 0.35 * intensity) + if (state.nightMode) 1.4 else 0.0
        } else 0.0

        return EffectiveDspParams(
            hpfHz = effectiveHpf.toDouble(),
            shelfFreqHz = baseShelfFreq.toDouble(),
            shelfGainDb = cappedShelfGain,
            subWeightFreqHz = subWeightFreq,
            subWeightGainDb = subWeightGain,
            punchFreqHz = basePunchFreq.toDouble(),
            punchGainDb = cappedPunchGain,
            mudCutDb = baseMudCut * intensity,
            vocalBoostDb = vocalBoost,
            harmonicDrive = (rawHarmonic * combinedScale).coerceIn(0.0, 0.95)
        )
    }

    private fun updateFiltersIfNeeded(eff: EffectiveDspParams) {
        val sr = sampleRateHz.toDouble()
        subsonicHpf.configure(BiquadType.HIGH_PASS, eff.hpfHz, sr, q = 0.7071, smoothTransition = true)
        lowShelf.configure(BiquadType.LOW_SHELF, eff.shelfFreqHz, sr, q = 0.80, gainDb = eff.shelfGainDb, smoothTransition = true)
        subWeightPeak.configure(BiquadType.PEAKING, eff.subWeightFreqHz, sr, q = 0.90, gainDb = eff.subWeightGainDb, smoothTransition = true)
        punchPeak.configure(BiquadType.PEAKING, eff.punchFreqHz, sr, q = 1.15, gainDb = eff.punchGainDb, smoothTransition = true)
        mudCut.configure(BiquadType.PEAKING, 265.0, sr, q = 1.25, gainDb = eff.mudCutDb, smoothTransition = true)
        vocalClarity.configure(BiquadType.PEAKING, 3150.0, sr, q = 0.95, gainDb = eff.vocalBoostDb, smoothTransition = true)
        subExtractLp.configure(BiquadType.LOW_PASS, 115.0, sr, q = 0.7071, smoothTransition = true)
        harmonicHp.configure(BiquadType.HIGH_PASS, (eff.hpfHz * 1.12).coerceAtLeast(38.0), sr, q = 0.7071, smoothTransition = true)
        dirtyCoefficients = false
    }

    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        val st = _state.value

        if (!st.isEnabled) {
            return
        }

        // Smart Bass Adaptation analyzes incoming signal energy to optimize low-end fullness
        if (st.smartBassAdaptation) {
            var sumSq = 0.0
            for (i in 0 until frameCount) {
                val m = 0.5 * (left[i] + right[i])
                sumSq += m * m
            }
            val rms = sqrt(sumSq / frameCount)
            val targetAdapt = when {
                rms < 0.12 -> 1.16 // Quiet / thin track gets fuller bass contour
                rms > 0.48 -> 0.94 // Extremely dense mastered bass stays controlled
                else -> 1.04
            }
            val prevScale = adaptiveScale
            adaptiveScale = 0.92 * adaptiveScale + 0.08 * targetAdapt
            if (abs(adaptiveScale - prevScale) > 0.015) {
                dirtyCoefficients = true
            }
        } else {
            if (adaptiveScale != 1.0) {
                adaptiveScale = 1.0
                dirtyCoefficients = true
            }
        }

        val eff = effectiveParameters(st)
        if (dirtyCoefficients) {
            updateFiltersIfNeeded(eff)
        }

        val targetIntensity = st.intensityPercent / 100.0
        val targetHarmonic = eff.harmonicDrive

        for (i in 0 until frameCount) {
            smoothedIntensity = 0.999 * smoothedIntensity + 0.001 * targetIntensity
            smoothedHarmonicDrive = 0.999 * smoothedHarmonicDrive + 0.001 * targetHarmonic

            subsonicHpf.stepCoefficientRamp()
            lowShelf.stepCoefficientRamp()
            subWeightPeak.stepCoefficientRamp()
            punchPeak.stepCoefficientRamp()
            mudCut.stepCoefficientRamp()
            vocalClarity.stepCoefficientRamp()
            harmonicHp.stepCoefficientRamp()

            val dryL = left[i]
            val dryR = right[i]

            // 1. Subsonic High-Pass Filter (protects speaker from below-cutoff excursion)
            var outL = subsonicHpf.processLeft(dryL)
            var outR = subsonicHpf.processRight(dryR)

            // 2. Controlled Harmonic Bass Synthesis (2nd + 3rd psychoacoustic overtones)
            if (smoothedHarmonicDrive > 0.01) {
                val subL = subExtractLp.processLeft(dryL)
                val subR = subExtractLp.processRight(dryR)

                val driveGain = 2.2 + smoothedHarmonicDrive * 2.6
                val shapedL = tanh(subL * driveGain) + 0.34 * subL * subL
                val shapedR = tanh(subR * driveGain) + 0.34 * subR * subR

                // Strip DC from quadratic 2nd-harmonic term
                harmonicDcL = 0.995 * harmonicDcL + 0.005 * shapedL
                harmonicDcR = 0.995 * harmonicDcR + 0.005 * shapedR

                val harmL = harmonicHp.processLeft(shapedL - harmonicDcL)
                val harmR = harmonicHp.processRight(shapedR - harmonicDcR)

                val blend = smoothedHarmonicDrive * 0.56
                outL += harmL * blend
                outR += harmR * blend
            }

            // 3. Low-Shelf, Sub-Weight Resonance, Punch Peak, Mud Cut & Vocal Clarity
            outL = lowShelf.processLeft(outL)
            outR = lowShelf.processRight(outR)

            outL = subWeightPeak.processLeft(outL)
            outR = subWeightPeak.processRight(outR)

            outL = punchPeak.processLeft(outL)
            outR = punchPeak.processRight(outR)

            outL = mudCut.processLeft(outL)
            outR = mudCut.processRight(outR)

            outL = vocalClarity.processLeft(outL)
            outR = vocalClarity.processRight(outR)

            left[i] = outL
            right[i] = outR
        }

        val dynamicScaleFloat = protectionEngine.getDynamicBassScale().toFloat()
        if (abs(dynamicScaleFloat - st.dynamicBassScale) > 0.03f) {
            _state.value = st.copy(dynamicBassScale = dynamicScaleFloat)
        }
    }

    /**
     * Evaluates the exact BassDSPProcessor transfer function in dB at a given frequency
     * for live Frequency Response curve visualization.
     */
    fun magnitudeDbAt(freqHz: Double, sampleRate: Double = 48000.0): Double {
        val st = _state.value
        if (!st.isEnabled) return 0.0
        val eff = effectiveParameters(st)
        val hpf = BiquadFilter().apply { configure(BiquadType.HIGH_PASS, eff.hpfHz, sampleRate, 0.7071) }
        val shelf = BiquadFilter().apply { configure(BiquadType.LOW_SHELF, eff.shelfFreqHz, sampleRate, 0.80, eff.shelfGainDb) }
        val subWeight = BiquadFilter().apply { configure(BiquadType.PEAKING, eff.subWeightFreqHz, sampleRate, 0.90, eff.subWeightGainDb) }
        val punch = BiquadFilter().apply { configure(BiquadType.PEAKING, eff.punchFreqHz, sampleRate, 1.15, eff.punchGainDb) }
        val mud = BiquadFilter().apply { configure(BiquadType.PEAKING, 265.0, sampleRate, 1.25, eff.mudCutDb) }
        val vocal = BiquadFilter().apply { configure(BiquadType.PEAKING, 3150.0, sampleRate, 0.95, eff.vocalBoostDb) }

        return hpf.magnitudeDbAt(freqHz, sampleRate) +
            shelf.magnitudeDbAt(freqHz, sampleRate) +
            subWeight.magnitudeDbAt(freqHz, sampleRate) +
            punch.magnitudeDbAt(freqHz, sampleRate) +
            mud.magnitudeDbAt(freqHz, sampleRate) +
            vocal.magnitudeDbAt(freqHz, sampleRate)
    }

    private data class EffectiveDspParams(
        val hpfHz: Double,
        val shelfFreqHz: Double,
        val shelfGainDb: Double,
        val subWeightFreqHz: Double,
        val subWeightGainDb: Double,
        val punchFreqHz: Double,
        val punchGainDb: Double,
        val mudCutDb: Double,
        val vocalBoostDb: Double,
        val harmonicDrive: Double
    )
}
