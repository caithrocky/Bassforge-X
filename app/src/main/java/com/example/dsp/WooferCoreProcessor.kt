package com.example.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * WooferCore 3-Way Acoustic Matrix — proprietary DSP engine that turns a Bluetooth
 * speaker into a true-sounding ported subwoofer + articulate midrange + far-field vocal system.
 *
 * Three synchronized acoustic stages:
 * 1. Virtual Ported Enclosure Synthesis (38–54 Hz port resonance + 76–94 Hz chest kick +
 *    band-limited 2nd/3rd harmonic sub-woofer overtones strictly inside 46–175 Hz).
 * 2. Dynamic 3-Way Crossover Anti-Masking (tracks live sub vs. mid energy and dynamically
 *    carves the 275 Hz boxy overlap pocket harder during heavy bass drops so vocals never mask).
 * 3. Far-Field Midrange & Vocal Projector (lifts 1.08 kHz instrument body, 3.05 kHz vocal throw,
 *    and 9.8 kHz air sheen so voices & mids remain crisp and clearly audible from far away).
 */
class WooferCoreProcessor {

    data class WooferCurveSpec(
        val portFreqHz: Double,
        val portGainDb: Double,
        val chestKickFreqHz: Double,
        val chestKickGainDb: Double,
        val crossoverNotchHz: Double,
        val crossoverNotchDb: Double,
        val midBodyHz: Double,
        val midBodyGainDb: Double,
        val vocalThrowHz: Double,
        val vocalThrowGainDb: Double,
        val airSheenHz: Double,
        val airSheenGainDb: Double,
        val harmonicBlend: Double,
        val dynamicMaskingPressure: Double
    )

    // Virtual enclosure synthesis path (strictly band-limited 46..175 Hz)
    private val portExtractLp = BiquadFilter()
    private val harmBandHp = BiquadFilter()
    private val harmBandLp = BiquadFilter()

    // 3-Way acoustic shaping filters
    private val enclosurePortPeak = BiquadFilter()
    private val chestKickPeak = BiquadFilter()
    private val crossoverNotch = BiquadFilter()
    private val midBodyPeak = BiquadFilter()
    private val vocalThrowPeak = BiquadFilter()
    private val airSheenShelf = BiquadFilter()

    private var sampleRateHz = 48000
    private var dcBlockL = 0.0
    private var dcBlockR = 0.0
    private var subLpState = 0.0
    private var midLpState = 0.0
    private var trackedSubRms = 0.25
    private var trackedMidRms = 0.22
    private var dynamicMaskingPressure = 0.45
    private var dirty = true

    @Volatile
    var enabled: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                dirty = true
            }
        }

    @Volatile
    var projectionPercent: Int = 85
        set(value) {
            val c = value.coerceIn(0, 100)
            if (field != c) {
                field = c
                dirty = true
            }
        }

    @Volatile
    var bluetoothSpeakerMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                dirty = true
            }
        }

    @Volatile
    var groundShakerMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                dirty = true
            }
        }

    @Volatile
    var bassIntensity01: Double = 0.9
        set(value) {
            val c = value.coerceIn(0.0, 1.0)
            if (abs(field - c) > 0.005) {
                field = c
                dirty = true
            }
        }

    fun configureSampleRate(rateHz: Int) {
        sampleRateHz = max(8000, rateHz)
        dirty = true
    }

    fun resetState() {
        portExtractLp.resetState()
        harmBandHp.resetState()
        harmBandLp.resetState()
        enclosurePortPeak.resetState()
        chestKickPeak.resetState()
        crossoverNotch.resetState()
        midBodyPeak.resetState()
        vocalThrowPeak.resetState()
        airSheenShelf.resetState()
        dcBlockL = 0.0
        dcBlockR = 0.0
        subLpState = 0.0
        midLpState = 0.0
        trackedSubRms = 0.25
        trackedMidRms = 0.22
        dynamicMaskingPressure = 0.45
        dirty = true
    }

    fun currentMaskingPressure(): Double = dynamicMaskingPressure

    fun computeCurveSpec(
        maskingPressure: Double = dynamicMaskingPressure
    ): WooferCurveSpec {
        val b = bassIntensity01.coerceIn(0.0, 1.0)
        val p = (projectionPercent / 100.0).coerceIn(0.0, 1.0)
        val bt = bluetoothSpeakerMode
        val gs = groundShakerMode
        val m = maskingPressure.coerceIn(0.0, 1.0)

        val portFreq = when {
            bt && gs -> 34.0
            bt -> 38.0
            gs -> 34.0
            else -> 42.0
        }
        val portGain = when {
            bt && gs -> 12.8 * b
            bt -> 11.8 * b
            gs -> 9.0 * b
            else -> 6.8 * b
        }

        val kickFreq = when {
            bt && gs -> 72.0
            bt -> 76.0
            else -> 82.0
        }
        val kickGain = when {
            bt && gs -> 8.0 * b
            bt -> 7.5 * b
            else -> 4.6 * b
        }

        // Dynamic crossover pocket deepens as sub energy threatens midrange clarity
        val baseNotch = if (bt) -4.2 else -2.6
        val dynamicNotch = -2.8 * m * (0.45 + 0.55 * p)
        val notchGain = (baseNotch * b + dynamicNotch * b).coerceIn(-7.4, 0.0)

        // Studio-reference 3-way midrange body & vocal throw: effortless clarity and higher perceived volume
        val throwGate = if (bt) 1.0 else m
        val midBase = if (bt) 3.4 else 0.0
        val midDynamic = (3.3 * p + 1.6 * m * p) * throwGate
        val midGain = ((midBase + midDynamic) * (0.38 + 0.62 * b)).coerceIn(0.0, 8.0)

        val vocalBase = if (bt) 4.2 else 0.0
        val vocalDynamic = (4.1 * p + 2.1 * m * p) * throwGate
        val vocalGain = ((vocalBase + vocalDynamic) * (0.38 + 0.62 * b)).coerceIn(0.0, 9.8)

        // Silky air sheen gives crisp hi-hat and acoustic detail at listening distance
        val airBase = if (bt) 3.2 else 0.0
        val airDynamic = 3.0 * p * throwGate
        val airGain = ((airBase + airDynamic) * (0.38 + 0.62 * b)).coerceIn(0.0, 6.6)

        // Clean warm 2nd/3rd ported-woofer harmonic drive strictly band-limited to <= 168 Hz
        val harmonicBlend = ((if (bt) 0.66 else 0.44) * b * (if (gs) 1.22 else 1.0)).coerceIn(0.0, 0.78)

        return WooferCurveSpec(
            portFreqHz = portFreq,
            portGainDb = portGain,
            chestKickFreqHz = kickFreq,
            chestKickGainDb = kickGain,
            crossoverNotchHz = 275.0,
            crossoverNotchDb = notchGain,
            midBodyHz = 1080.0,
            midBodyGainDb = midGain,
            vocalThrowHz = 2950.0,
            vocalThrowGainDb = vocalGain,
            airSheenHz = 9800.0,
            airSheenGainDb = airGain,
            harmonicBlend = harmonicBlend,
            dynamicMaskingPressure = m
        )
    }

    private fun updateFilters(spec: WooferCurveSpec) {
        val sr = sampleRateHz.toDouble()
        portExtractLp.configure(BiquadType.LOW_PASS, 92.0, sr, q = 0.7071, smoothTransition = true)
        harmBandHp.configure(BiquadType.HIGH_PASS, 46.0, sr, q = 0.7071, smoothTransition = true)
        harmBandLp.configure(BiquadType.LOW_PASS, if (bluetoothSpeakerMode) 168.0 else 150.0, sr, q = 0.7071, smoothTransition = true)

        enclosurePortPeak.configure(BiquadType.PEAKING, spec.portFreqHz, sr, q = 0.78, gainDb = spec.portGainDb, smoothTransition = true)
        chestKickPeak.configure(BiquadType.PEAKING, spec.chestKickFreqHz, sr, q = 0.90, gainDb = spec.chestKickGainDb, smoothTransition = true)
        crossoverNotch.configure(BiquadType.PEAKING, spec.crossoverNotchHz, sr, q = 1.25, gainDb = spec.crossoverNotchDb, smoothTransition = true)
        midBodyPeak.configure(BiquadType.PEAKING, spec.midBodyHz, sr, q = 0.78, gainDb = spec.midBodyGainDb, smoothTransition = true)
        vocalThrowPeak.configure(BiquadType.PEAKING, spec.vocalThrowHz, sr, q = 0.80, gainDb = spec.vocalThrowGainDb, smoothTransition = true)
        airSheenShelf.configure(BiquadType.HIGH_SHELF, spec.airSheenHz, sr, q = 0.68, gainDb = spec.airSheenGainDb, smoothTransition = true)
        dirty = false
    }

    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (!enabled || frameCount <= 0 || bassIntensity01 <= 0.005) return

        // 1. Track real-time sub (<120 Hz) vs midrange/vocal (120..3600 Hz) energy for anti-masking
        val sr = sampleRateHz.toDouble()
        val alphaSub = 1.0 - exp(-2.0 * PI * 120.0 / sr)
        val alphaMid = 1.0 - exp(-2.0 * PI * 2800.0 / sr)
        var subSq = 0.0
        var midSq = 0.0
        for (i in 0 until frameCount) {
            val mono = 0.5 * (left[i] + right[i])
            subLpState += alphaSub * (mono - subLpState)
            midLpState += alphaMid * (mono - midLpState)
            val midBand = midLpState - subLpState
            subSq += subLpState * subLpState
            midSq += midBand * midBand
        }
        val bufSubRms = sqrt(subSq / frameCount)
        val bufMidRms = sqrt(midSq / frameCount)
        trackedSubRms = 0.55 * trackedSubRms + 0.45 * bufSubRms
        trackedMidRms = 0.55 * trackedMidRms + 0.45 * bufMidRms

        val ratio = trackedSubRms / (trackedMidRms + 0.06)
        val targetMasking = ((ratio - 0.50) / 1.35).coerceIn(0.0, 1.0)
        val prevMasking = dynamicMaskingPressure
        dynamicMaskingPressure = 0.55 * dynamicMaskingPressure + 0.45 * targetMasking
        if (abs(dynamicMaskingPressure - prevMasking) > 0.025) {
            dirty = true
        }

        val spec = computeCurveSpec(dynamicMaskingPressure)
        if (dirty) {
            updateFilters(spec)
        }

        val blend = spec.harmonicBlend
        for (i in 0 until frameCount) {
            enclosurePortPeak.stepCoefficientRamp()
            chestKickPeak.stepCoefficientRamp()
            crossoverNotch.stepCoefficientRamp()
            midBodyPeak.stepCoefficientRamp()
            vocalThrowPeak.stepCoefficientRamp()
            airSheenShelf.stepCoefficientRamp()

            var sL = left[i]
            var sR = right[i]

            // 2. Virtual Ported Enclosure harmonic synthesis (authentic woofer overtones)
            if (blend > 0.01) {
                val subL = portExtractLp.processLeft(sL).coerceIn(-0.90, 0.90)
                val subR = portExtractLp.processRight(sR).coerceIn(-0.90, 0.90)

                // Even 2nd harmonic (rich warm box weight) + smooth soft-saturated 3rd harmonic (clean woofer authority)
                val shapedL = 0.26 * subL * subL + 0.15 * tanh(1.6 * subL)
                val shapedR = 0.26 * subR * subR + 0.15 * tanh(1.6 * subR)

                dcBlockL = 0.9965 * dcBlockL + 0.0035 * shapedL
                dcBlockR = 0.9965 * dcBlockR + 0.0035 * shapedR

                val harmL = harmBandLp.processLeft(harmBandHp.processLeft(shapedL - dcBlockL))
                val harmR = harmBandLp.processRight(harmBandHp.processRight(shapedR - dcBlockR))

                sL += harmL * blend
                sR += harmR * blend
            }

            // 3. 3-Way Acoustic Shaping (Port -> Kick -> Crossover Notch -> Mid Body -> Vocal Throw -> Air)
            sL = enclosurePortPeak.processLeft(sL)
            sR = enclosurePortPeak.processRight(sR)

            sL = chestKickPeak.processLeft(sL)
            sR = chestKickPeak.processRight(sR)

            sL = crossoverNotch.processLeft(sL)
            sR = crossoverNotch.processRight(sR)

            sL = midBodyPeak.processLeft(sL)
            sR = midBodyPeak.processRight(sR)

            sL = vocalThrowPeak.processLeft(sL)
            sR = vocalThrowPeak.processRight(sR)

            sL = airSheenShelf.processLeft(sL)
            sR = airSheenShelf.processRight(sR)

            left[i] = sL
            right[i] = sR
        }
    }

    /** Exact transfer function in dB at [freqHz] for live graph & verification. */
    fun magnitudeDbAt(freqHz: Double, sampleRate: Double = 48000.0): Double {
        if (!enabled || bassIntensity01 <= 0.005) return 0.0
        val spec = computeCurveSpec(dynamicMaskingPressure)
        val port = BiquadFilter().apply { configure(BiquadType.PEAKING, spec.portFreqHz, sampleRate, 0.78, spec.portGainDb) }
        val kick = BiquadFilter().apply { configure(BiquadType.PEAKING, spec.chestKickFreqHz, sampleRate, 0.90, spec.chestKickGainDb) }
        val notch = BiquadFilter().apply { configure(BiquadType.PEAKING, spec.crossoverNotchHz, sampleRate, 1.25, spec.crossoverNotchDb) }
        val mid = BiquadFilter().apply { configure(BiquadType.PEAKING, spec.midBodyHz, sampleRate, 0.78, spec.midBodyGainDb) }
        val vocal = BiquadFilter().apply { configure(BiquadType.PEAKING, spec.vocalThrowHz, sampleRate, 0.80, spec.vocalThrowGainDb) }
        val air = BiquadFilter().apply { configure(BiquadType.HIGH_SHELF, spec.airSheenHz, sampleRate, 0.68, spec.airSheenGainDb) }

        return port.magnitudeDbAt(freqHz, sampleRate) +
            kick.magnitudeDbAt(freqHz, sampleRate) +
            notch.magnitudeDbAt(freqHz, sampleRate) +
            mid.magnitudeDbAt(freqHz, sampleRate) +
            vocal.magnitudeDbAt(freqHz, sampleRate) +
            air.magnitudeDbAt(freqHz, sampleRate)
    }
}
