package com.example.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class BiquadType {
    LOW_PASS,
    HIGH_PASS,
    LOW_SHELF,
    HIGH_SHELF,
    PEAKING
}

/**
 * 64-bit precision stereo Direct Form II Transposed Biquad IIR filter.
 * Supports sample-rate-aware coefficient updates and exact frequency response evaluation.
 */
class BiquadFilter {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0

    private var targetB0 = 1.0
    private var targetB1 = 0.0
    private var targetB2 = 0.0
    private var targetA1 = 0.0
    private var targetA2 = 0.0

    private var hasInitializedCoeffs = false
    private var coeffRampAlpha = 0.0025

    // Stereo filter state (Left & Right)
    private var z1L = 0.0
    private var z2L = 0.0
    private var z1R = 0.0
    private var z2R = 0.0

    private var currentType = BiquadType.PEAKING
    private var currentFreq = 100.0
    private var currentQ = 0.707
    private var currentGainDb = 0.0
    private var currentSampleRate = 48000.0

    fun configure(
        type: BiquadType,
        freqHz: Double,
        sampleRateHz: Double,
        q: Double = 0.70710678,
        gainDb: Double = 0.0,
        smoothTransition: Boolean = false
    ) {
        val sr = max(8000.0, sampleRateHz)
        val clampedFreq = freqHz.coerceIn(10.0, sr * 0.45)
        val safeQ = q.coerceIn(0.2, 12.0)

        currentType = type
        currentFreq = clampedFreq
        currentQ = safeQ
        currentGainDb = gainDb
        currentSampleRate = sr
        // ~18ms time constant for glitch-free coefficient transition
        coeffRampAlpha = 1.0 - kotlin.math.exp(-1.0 / (sr * 0.018))

        val w0 = 2.0 * PI * clampedFreq / sr
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * safeQ)
        val a = 10.0.pow(gainDb / 40.0)

        var nb0 = 1.0
        var nb1 = 0.0
        var nb2 = 0.0
        var na0 = 1.0
        var na1 = 0.0
        var na2 = 0.0

        when (type) {
            BiquadType.LOW_PASS -> {
                nb0 = (1.0 - cosW0) / 2.0
                nb1 = 1.0 - cosW0
                nb2 = (1.0 - cosW0) / 2.0
                na0 = 1.0 + alpha
                na1 = -2.0 * cosW0
                na2 = 1.0 - alpha
            }
            BiquadType.HIGH_PASS -> {
                nb0 = (1.0 + cosW0) / 2.0
                nb1 = -(1.0 + cosW0)
                nb2 = (1.0 + cosW0) / 2.0
                na0 = 1.0 + alpha
                na1 = -2.0 * cosW0
                na2 = 1.0 - alpha
            }
            BiquadType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                nb0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
                nb1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                nb2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
                na0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
                na1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                na2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            BiquadType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                nb0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
                nb1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                nb2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
                na0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
                na1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                na2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            }
            BiquadType.PEAKING -> {
                nb0 = 1.0 + alpha * a
                nb1 = -2.0 * cosW0
                nb2 = 1.0 - alpha * a
                na0 = 1.0 + alpha / a
                na1 = -2.0 * cosW0
                na2 = 1.0 - alpha / a
            }
        }

        val invA0 = 1.0 / na0
        targetB0 = nb0 * invA0
        targetB1 = nb1 * invA0
        targetB2 = nb2 * invA0
        targetA1 = na1 * invA0
        targetA2 = na2 * invA0

        if (!smoothTransition || !hasInitializedCoeffs) {
            b0 = targetB0
            b1 = targetB1
            b2 = targetB2
            a1 = targetA1
            a2 = targetA2
            hasInitializedCoeffs = true
        }
    }

    fun stepCoefficientRamp() {
        b0 += coeffRampAlpha * (targetB0 - b0)
        b1 += coeffRampAlpha * (targetB1 - b1)
        b2 += coeffRampAlpha * (targetB2 - b2)
        a1 += coeffRampAlpha * (targetA1 - a1)
        a2 += coeffRampAlpha * (targetA2 - a2)
    }

    fun processLeft(input: Double): Double {
        val out = b0 * input + z1L
        if (!out.isFinite()) {
            z1L = 0.0
            z2L = 0.0
            return 0.0
        }
        z1L = b1 * input - a1 * out + z2L
        z2L = b2 * input - a2 * out
        return out
    }

    fun processRight(input: Double): Double {
        val out = b0 * input + z1R
        if (!out.isFinite()) {
            z1R = 0.0
            z2R = 0.0
            return 0.0
        }
        z1R = b1 * input - a1 * out + z2R
        z2R = b2 * input - a2 * out
        return out
    }

    fun resetState() {
        z1L = 0.0
        z2L = 0.0
        z1R = 0.0
        z2R = 0.0
        hasInitializedCoeffs = false
    }

    /**
     * Exact transfer function magnitude in dB at frequency f: |H(e^jw)|.
     */
    fun magnitudeDbAt(freqHz: Double, sampleRateHz: Double = currentSampleRate): Double {
        val w = 2.0 * PI * freqHz.coerceIn(5.0, sampleRateHz * 0.49) / sampleRateHz
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)

        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = 1.0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)

        val numSq = numRe * numRe + numIm * numIm
        val denSq = max(1e-18, denRe * denRe + denIm * denIm)
        val mag = sqrt(numSq / denSq)
        return 20.0 * log10(max(1e-6, mag))
    }
}
