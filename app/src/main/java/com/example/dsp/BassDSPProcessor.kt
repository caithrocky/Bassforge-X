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

    // Harmonic synthesis band filters (strictly band-limited sub warmth)
    private val subExtractLp = BiquadFilter()
    private val harmonicHp = BiquadFilter()
    private val harmonicLp = BiquadFilter()

    // Proprietary 3-Way Woofer + Mid + Far-Field Vocal Matrix
    val wooferCore = WooferCoreProcessor()

    private var sampleRateHz = 48000
    private var smoothedIntensity = 0.75
    private var smoothedHarmonicDrive = 0.68
    private var adaptiveScale = 1.0
    private var trackedBassLoad = 0.45
    private var harmonicDcL = 0.0
    private var harmonicDcR = 0.0
    private var dirtyCoefficients = true

    // Max safe bass gain cap supplied by active SpeakerProfile / OutputDeviceType
    @Volatile
    private var deviceMaxSafeBassGainDb: Float = 22.5f

    @Volatile
    private var volumeBoosterPercent: Int = 100

    @Volatile
    private var bluetoothSpeakerMode: Boolean = false

    init {
        configureSampleRate(48000)
    }

    fun configureSampleRate(rateHz: Int) {
        sampleRateHz = max(8000, rateHz)
        wooferCore.configureSampleRate(sampleRateHz)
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

    fun setCenterHz(centerHz: Float) {
        _state.value = _state.value.copy(centerHz = centerHz.coerceIn(20f, 18000f))
        dirtyCoefficients = true
    }

    fun updateCustomParams(params: CustomBassParams) {
        _state.value = _state.value.copy(
            activeProfile = BassProfile.CUSTOM_BASS,
            customParams = params.copy(
                shelfFreqHz = params.shelfFreqHz.coerceIn(45f, 150f),
                shelfGainDb = params.shelfGainDb.coerceIn(0f, 22f),
                punchFreqHz = params.punchFreqHz.coerceIn(65f, 180f),
                punchGainDb = params.punchGainDb.coerceIn(-3f, 12f),
                harmonicDrive = params.harmonicDrive.coerceIn(0f, 1f),
                highPassCutoffHz = params.highPassCutoffHz.coerceIn(20f, 140f),
                mudCutDb = params.mudCutDb.coerceIn(-6f, 2f)
            )
        )
        dirtyCoefficients = true
    }

    fun setVolumeBoosterPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        if (volumeBoosterPercent != clamped) {
            volumeBoosterPercent = clamped
            dirtyCoefficients = true
        }
    }

    fun setBluetoothSpeakerMode(enabled: Boolean) {
        wooferCore.bluetoothSpeakerMode = enabled
        if (bluetoothSpeakerMode != enabled) {
            bluetoothSpeakerMode = enabled
            dirtyCoefficients = true
        }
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

    fun setGroundShakerMode(enabled: Boolean) {
        _state.value = _state.value.copy(groundShakerMode = enabled)
        wooferCore.groundShakerMode = enabled
        dirtyCoefficients = true
    }

    fun setWooferCoreEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(wooferCoreEnabled = enabled)
        wooferCore.enabled = enabled
        dirtyCoefficients = true
    }

    fun setWooferProjectionPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        _state.value = _state.value.copy(wooferProjectionPercent = clamped)
        wooferCore.projectionPercent = clamped
        dirtyCoefficients = true
    }

    fun setSafeHighPassHz(cutoffHz: Float, maxSafeGainDb: Float = deviceMaxSafeBassGainDb) {
        deviceMaxSafeBassGainDb = maxSafeGainDb.coerceIn(5f, 27.0f)
        _state.value = _state.value.copy(safeHighPassHz = cutoffHz.coerceIn(18f, 140f))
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
        nightMode: Boolean,
        centerHz: Float = _state.value.centerHz,
        groundShakerMode: Boolean = _state.value.groundShakerMode,
        wooferCoreEnabled: Boolean = _state.value.wooferCoreEnabled,
        wooferProjectionPercent: Int = _state.value.wooferProjectionPercent
    ) {
        val clampedProj = wooferProjectionPercent.coerceIn(0, 100)
        deviceMaxSafeBassGainDb = maxSafeGainDb.coerceIn(5f, 27.0f)
        _state.value = _state.value.copy(
            isEnabled = enabled,
            activeProfile = profile,
            intensityPercent = intensityPercent.coerceIn(0, 100),
            centerHz = centerHz.coerceIn(20f, 18000f),
            safeHighPassHz = safeHighPassHz.coerceIn(18f, 140f),
            smartBassAdaptation = smartBassAdaptation,
            smartVocalClarity = smartVocalClarity,
            cinemaMode = cinemaMode,
            nightMode = nightMode,
            groundShakerMode = groundShakerMode,
            wooferCoreEnabled = wooferCoreEnabled,
            wooferProjectionPercent = clampedProj
        )
        wooferCore.enabled = wooferCoreEnabled
        wooferCore.projectionPercent = clampedProj
        wooferCore.groundShakerMode = groundShakerMode
        wooferCore.bluetoothSpeakerMode = bluetoothSpeakerMode
        wooferCore.bassIntensity01 = intensityPercent.coerceIn(0, 100) / 100.0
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
        harmonicLp.resetState()
        harmonicDcL = 0.0
        harmonicDcR = 0.0
        wooferCore.resetState()
    }

    private fun effectiveParameters(state: BassEngineState): EffectiveDspParams {
        val profile = state.activeProfile
        val custom = state.customParams
        val intensity = state.intensityPercent / 100.0

        val gs = state.groundShakerMode
        val btSpk = bluetoothSpeakerMode
        val isDeep = profile == BassProfile.DEEP_BASS || profile == BassProfile.ULTRA_DEEP || profile == BassProfile.CINEMA_BASS
        val baseShelfFreq = when {
            profile == BassProfile.CUSTOM_BASS -> custom.shelfFreqHz
            btSpk && gs -> state.centerHz.coerceIn(30f, 38f)
            btSpk && isDeep -> state.centerHz.coerceIn(36f, 44f)
            btSpk -> state.centerHz.coerceIn(38f, 18000f)
            gs -> minOf(state.centerHz, 34f).coerceAtLeast(26f)
            isDeep -> minOf(state.centerHz, 46f).coerceAtLeast(30f)
            else -> state.centerHz
        }
        val rawShelfGain = if (profile == BassProfile.CUSTOM_BASS) custom.shelfGainDb else profile.maxShelfGainDb
        val basePunchFreq = when {
            profile == BassProfile.CUSTOM_BASS -> custom.punchFreqHz
            btSpk && gs -> (baseShelfFreq * 2.15f).coerceIn(70f, 90f)
            btSpk && isDeep -> (baseShelfFreq * 2.05f).coerceIn(78f, 98f)
            gs -> (baseShelfFreq * 1.95f).coerceIn(58f, 88f)
            isDeep -> (baseShelfFreq * 1.95f).coerceIn(64f, 98f)
            else -> (state.centerHz * 2.2f).coerceIn(45f, 18000f)
        }
        val rawPunchGain = if (profile == BassProfile.CUSTOM_BASS) {
            custom.punchGainDb
        } else if (btSpk) {
            profile.maxPunchGainDb * 1.08f // Tight deep kick without masking vocal warmth
        } else if (gs) {
            profile.maxPunchGainDb * 0.94f // Deep rounded low-end pressure without harsh knock
        } else {
            profile.maxPunchGainDb
        }
        val rawHarmonic = if (profile == BassProfile.CUSTOM_BASS) custom.harmonicDrive else profile.subHarmonicDrive
        val baseMudCut = when {
            profile == BassProfile.CUSTOM_BASS -> custom.mudCutDb
            btSpk && gs -> -4.6f
            btSpk && isDeep -> -3.6f
            btSpk -> -2.8f
            gs -> -2.8f
            isDeep -> -2.2f
            else -> -1.5f
        }
        val profileHpf = if (profile == BassProfile.CUSTOM_BASS) custom.highPassCutoffHz else profile.defaultHighPassFloorHz

        // Speaker safety: let high-excursion JBL-class Bluetooth speakers drop cleanly down to 20-22 Hz
        val effectiveHpf = when {
            btSpk && gs -> max(minOf(state.safeHighPassHz, 21f), 20f).coerceAtLeast(20f)
            btSpk -> max(minOf(state.safeHighPassHz, 23f), 22f).coerceAtLeast(22f)
            gs -> max(minOf(state.safeHighPassHz, 20f), profileHpf * 0.85f).coerceAtLeast(18f)
            isDeep -> max(minOf(state.safeHighPassHz, 22f), profileHpf * 0.90f).coerceAtLeast(20f)
            else -> max(state.safeHighPassHz, profileHpf)
        }

        // Night mode gently reigns in sub-bass peak & boosts vocal intelligibility
        val nightScale = if (state.nightMode) 0.65 else 1.0
        val cinemaShelfExtra = if (state.cinemaMode) 3.5 else 0.0
        val wc = state.wooferCoreEnabled
        val groundShakerExtra = when {
            wc && btSpk && gs -> 14.0
            wc && btSpk -> 12.2
            gs && btSpk -> 11.5
            gs -> 8.8
            else -> 0.0
        }
        val deepBassExtra = if (!gs && !wc && isDeep && btSpk) 3.5 else 0.0
        val boosterExtraBassDb = ((volumeBoosterPercent - 100).coerceIn(0, 100) / 100.0) * (if (btSpk) 10.5 else 7.2)
        val protScale = protectionEngine.getDynamicBassScale()
        val adaptScale = if (state.smartBassAdaptation) adaptiveScale else 1.0

        val combinedScale = intensity * nightScale * protScale * adaptScale
        val maxGainCap = when {
            btSpk && wc && gs -> 40.0
            btSpk && wc -> 38.5
            btSpk && gs -> 38.0
            btSpk && isDeep -> 35.5
            btSpk -> 33.0
            gs -> 31.5
            else -> (deviceMaxSafeBassGainDb + 6.0f).coerceAtMost(27.0f).toDouble()
        }
        val btGainScale = if (btSpk) 1.16 else 1.0
        val cappedShelfGain = (((rawShelfGain * btGainScale + cinemaShelfExtra + groundShakerExtra + deepBassExtra) * combinedScale) + boosterExtraBassDb * intensity * nightScale)
            .coerceIn(0.0, maxGainCap)
        val subWeightFreq = when {
            btSpk && wc && gs -> 32.0
            btSpk && wc -> 34.0
            btSpk && gs -> 34.0
            btSpk && isDeep -> 36.0
            gs -> 30.0
            isDeep -> 36.0
            else -> state.centerHz.toDouble().coerceIn(34.0, 86.0)
        }
        val subWeightGain = when {
            btSpk && wc && gs -> (cappedShelfGain * 0.58).coerceIn(0.0, 19.0)
            btSpk && wc -> (cappedShelfGain * 0.56).coerceIn(0.0, 18.0)
            btSpk && gs -> (cappedShelfGain * 0.56).coerceIn(0.0, 18.0)
            btSpk && isDeep -> (cappedShelfGain * 0.52).coerceIn(0.0, 16.0)
            gs -> (cappedShelfGain * 0.46).coerceIn(0.0, 12.0)
            isDeep -> (cappedShelfGain * 0.42).coerceIn(0.0, 10.2)
            else -> (cappedShelfGain * 0.36).coerceIn(0.0, 8.2)
        }
        val punchCap = if (btSpk && wc) 14.0 else if (btSpk) 13.5 else 11.5
        val cappedPunchGain = (rawPunchGain * combinedScale + boosterExtraBassDb * 0.34 * intensity).coerceIn(-3.0, punchCap)

        // Synchronize vocal midrange smoothly: carve 290-350Hz mud and lift lead vocals + instruments clearly
        // above massive deep sub-bass without spiking in quiet solo passages.
        val bassRichness = ((trackedBassLoad - 0.35) / 0.45).coerceIn(0.0, 1.0)
        val vocalBoost = if (state.smartVocalClarity) {
            if (btSpk && bassRichness > 0.25) {
                val gsLiveLift = if (gs && !wc) 1.0 else 0.0
                (profile.vocalClarityBoostDb * 4.9 * bassRichness * (0.72 + 0.28 * intensity) + gsLiveLift).coerceIn(2.4, 7.8) +
                    if (state.nightMode) 0.8 else 0.0
            } else if (bassRichness > 0.35) {
                (profile.vocalClarityBoostDb * 2.6 * bassRichness * (0.65 + 0.35 * intensity)).coerceIn(0.8, 3.6) +
                    if (state.nightMode) 0.8 else 0.0
            } else {
                (if (btSpk) 2.2 else -1.3 * (1.0 - bassRichness * 2.5).coerceIn(0.0, 1.0)) +
                    if (state.nightMode) 0.4 else 0.0
            }
        } else {
            -1.6 * (1.0 - bassRichness * 0.7).coerceIn(0.2, 1.0)
        }
        val effectiveMudCut = baseMudCut * intensity * (if (state.smartVocalClarity) 1.15 else 1.0)

        return EffectiveDspParams(
            hpfHz = effectiveHpf.toDouble(),
            shelfFreqHz = baseShelfFreq.toDouble(),
            shelfGainDb = cappedShelfGain,
            subWeightFreqHz = subWeightFreq,
            subWeightGainDb = subWeightGain,
            punchFreqHz = basePunchFreq.toDouble(),
            punchGainDb = cappedPunchGain,
            mudCutDb = effectiveMudCut,
            vocalBoostDb = vocalBoost,
            harmonicDrive = (rawHarmonic * combinedScale * (if (gs) 1.35 else if (isDeep) 1.25 else 1.0)).coerceIn(0.0, 1.0),
            softCurveQ = if (btSpk) 0.62 else if (gs) 0.62 else if (isDeep) 0.66 else 0.72
        )
    }

    private fun updateFiltersIfNeeded(eff: EffectiveDspParams) {
        val sr = sampleRateHz.toDouble()
        val mudFreq = if (bluetoothSpeakerMode) 285.0 else 350.0
        val vocalFreq = when {
            bluetoothSpeakerMode && _state.value.groundShakerMode && !_state.value.wooferCoreEnabled -> 3250.0
            bluetoothSpeakerMode -> 2900.0
            else -> 3050.0
        }
        subsonicHpf.configure(BiquadType.HIGH_PASS, eff.hpfHz, sr, q = 0.7071, smoothTransition = true)
        lowShelf.configure(BiquadType.LOW_SHELF, eff.shelfFreqHz, sr, q = if (_state.value.groundShakerMode) 0.64 else 0.68, gainDb = eff.shelfGainDb, smoothTransition = true)
        subWeightPeak.configure(BiquadType.PEAKING, eff.subWeightFreqHz, sr, q = eff.softCurveQ, gainDb = eff.subWeightGainDb, smoothTransition = true)
        punchPeak.configure(BiquadType.PEAKING, eff.punchFreqHz, sr, q = if (_state.value.groundShakerMode) 0.68 else 0.76, gainDb = eff.punchGainDb, smoothTransition = true)
        mudCut.configure(BiquadType.PEAKING, mudFreq, sr, q = 1.10, gainDb = eff.mudCutDb, smoothTransition = true)
        vocalClarity.configure(BiquadType.PEAKING, vocalFreq, sr, q = 0.85, gainDb = eff.vocalBoostDb, smoothTransition = true)
        subExtractLp.configure(BiquadType.LOW_PASS, if (_state.value.groundShakerMode) 86.0 else 96.0, sr, q = 0.7071, smoothTransition = true)
        harmonicHp.configure(BiquadType.HIGH_PASS, (eff.hpfHz * 1.15).coerceAtLeast(36.0), sr, q = 0.7071, smoothTransition = true)
        harmonicLp.configure(BiquadType.LOW_PASS, if (bluetoothSpeakerMode) 158.0 else if (_state.value.groundShakerMode) 128.0 else 142.0, sr, q = 0.7071, smoothTransition = true)
        dirtyCoefficients = false
    }

    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        val st = _state.value

        if (!st.isEnabled) {
            return
        }

        // Measure current buffer total vs sub-140Hz energy immediately so sparse/vocal-only
        // sections never wait a buffer before taming vocals and lifting deep bass weight.
        var sumSq = 0.0
        var subSumSq = 0.0
        var lpSub = 0.0
        val alphaSub = 1.0 - exp(-2.0 * Math.PI * 140.0 / sampleRateHz)
        for (i in 0 until frameCount) {
            val m = 0.5 * (left[i] + right[i])
            lpSub += alphaSub * (m - lpSub)
            sumSq += m * m
            subSumSq += lpSub * lpSub
        }
        val rms = sqrt(sumSq / frameCount)
        val liveSubRatio = if (sumSq > 1e-8) sqrt(subSumSq / sumSq).coerceIn(0.0, 1.0) else 0.0
        val currentBassLoad = max(liveSubRatio, protectionEngine.telemetry.value.bassEnergyLoad.toDouble() * 0.65)
        val prevLoad = trackedBassLoad
        trackedBassLoad = 0.72 * trackedBassLoad + 0.28 * currentBassLoad
        if (abs(trackedBassLoad - prevLoad) > 0.025) {
            dirtyCoefficients = true
        }

        if (st.smartBassAdaptation) {
            val targetAdapt = when {
                rms < 0.14 || trackedBassLoad < 0.42 -> 1.22 // Sparse/low-bass sections get deeper adaptive weight
                rms > 0.50 && trackedBassLoad > 0.78 -> 0.96 // Ultra-heavy bass drops stay round and controlled
                else -> 1.06
            }
            val prevScale = adaptiveScale
            adaptiveScale = 0.985 * adaptiveScale + 0.015 * targetAdapt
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
            harmonicLp.stepCoefficientRamp()

            val dryL = left[i]
            val dryR = right[i]

            // 1. Subsonic High-Pass Filter (protects speaker from below-cutoff excursion)
            var outL = subsonicHpf.processLeft(dryL)
            var outR = subsonicHpf.processRight(dryR)

            // 2. Ultra-clean, band-limited 2nd-harmonic sub warmth (strictly <= 160 Hz, zero fuzz)
            if (smoothedHarmonicDrive > 0.02) {
                val subL = subExtractLp.processLeft(dryL).coerceIn(-0.88, 0.88)
                val subR = subExtractLp.processRight(dryR).coerceIn(-0.88, 0.88)

                // Pure 2nd-order even sub-warmth (zero hard square-wave clipping)
                val shapedL = 0.28 * subL * subL
                val shapedR = 0.28 * subR * subR

                // Strip DC from quadratic 2nd-harmonic term
                harmonicDcL = 0.997 * harmonicDcL + 0.003 * shapedL
                harmonicDcR = 0.997 * harmonicDcR + 0.003 * shapedR

                // Strict bandpass (42 Hz .. 142/155 Hz) blocks any high-frequency scratch/buzz
                val harmL = harmonicLp.processLeft(harmonicHp.processLeft(shapedL - harmonicDcL))
                val harmR = harmonicLp.processRight(harmonicHp.processRight(shapedR - harmonicDcR))

                val isDeepProfile = st.activeProfile == BassProfile.DEEP_BASS ||
                    st.activeProfile == BassProfile.ULTRA_DEEP ||
                    st.activeProfile == BassProfile.CINEMA_BASS
                val blend = smoothedHarmonicDrive * when {
                    st.wooferCoreEnabled && st.groundShakerMode -> 0.48
                    st.wooferCoreEnabled -> 0.44
                    st.groundShakerMode -> 0.42
                    isDeepProfile -> 0.38
                    else -> 0.24
                }
                outL += harmL * blend
                outR += harmR * blend
            }

            // 3. Linear 64-bit Low-Shelf, Sub-Weight, Punch, Mud Cut & Vocal Clarity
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

        // 4. WooferCore 3-Way Acoustic Matrix (virtual ported enclosure harmonics, dynamic anti-masking notch, far-field mid/vocal throw)
        if (st.wooferCoreEnabled) {
            val nightScale = if (st.nightMode) 0.65 else 1.0
            wooferCore.enabled = true
            wooferCore.bluetoothSpeakerMode = bluetoothSpeakerMode
            wooferCore.groundShakerMode = st.groundShakerMode
            wooferCore.projectionPercent = st.wooferProjectionPercent
            wooferCore.bassIntensity01 = (st.intensityPercent / 100.0) * nightScale
            wooferCore.processStereoBuffer(left, right, frameCount)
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
        val mudFreq = if (bluetoothSpeakerMode) 285.0 else 350.0
        val vocalFreq = when {
            bluetoothSpeakerMode && st.groundShakerMode && !st.wooferCoreEnabled -> 3250.0
            bluetoothSpeakerMode -> 2900.0
            else -> 3050.0
        }
        val hpf = BiquadFilter().apply { configure(BiquadType.HIGH_PASS, eff.hpfHz, sampleRate, 0.7071) }
        val shelf = BiquadFilter().apply { configure(BiquadType.LOW_SHELF, eff.shelfFreqHz, sampleRate, if (st.groundShakerMode) 0.64 else 0.68, eff.shelfGainDb) }
        val subWeight = BiquadFilter().apply { configure(BiquadType.PEAKING, eff.subWeightFreqHz, sampleRate, eff.softCurveQ, eff.subWeightGainDb) }
        val punch = BiquadFilter().apply { configure(BiquadType.PEAKING, eff.punchFreqHz, sampleRate, if (st.groundShakerMode) 0.68 else 0.76, eff.punchGainDb) }
        val mud = BiquadFilter().apply { configure(BiquadType.PEAKING, mudFreq, sampleRate, 1.10, eff.mudCutDb) }
        val vocal = BiquadFilter().apply { configure(BiquadType.PEAKING, vocalFreq, sampleRate, 0.85, eff.vocalBoostDb) }

        val wooferExtraDb = if (st.wooferCoreEnabled) {
            val nightScale = if (st.nightMode) 0.65 else 1.0
            wooferCore.enabled = true
            wooferCore.bluetoothSpeakerMode = bluetoothSpeakerMode
            wooferCore.groundShakerMode = st.groundShakerMode
            wooferCore.projectionPercent = st.wooferProjectionPercent
            wooferCore.bassIntensity01 = (st.intensityPercent / 100.0) * nightScale
            wooferCore.magnitudeDbAt(freqHz, sampleRate)
        } else 0.0

        return hpf.magnitudeDbAt(freqHz, sampleRate) +
            shelf.magnitudeDbAt(freqHz, sampleRate) +
            subWeight.magnitudeDbAt(freqHz, sampleRate) +
            punch.magnitudeDbAt(freqHz, sampleRate) +
            mud.magnitudeDbAt(freqHz, sampleRate) +
            vocal.magnitudeDbAt(freqHz, sampleRate) +
            wooferExtraDb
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
        val harmonicDrive: Double,
        val softCurveQ: Double = 0.72
    )
}
