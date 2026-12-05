package com.example.dsp

import com.example.domain.model.ProtectionConfig
import com.example.domain.model.ProtectionTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Dedicated Speaker Protection Engine.
 * Provides DC offset removal, low-frequency energy management, RMS dynamic compression,
 * soft-knee peak limiting, overload detection, and gradual gain recovery.
 */
class SpeakerProtectionEngine {
    private val _config = MutableStateFlow(ProtectionConfig())
    val config: StateFlow<ProtectionConfig> = _config.asStateFlow()

    private val _telemetry = MutableStateFlow(ProtectionTelemetry())
    val telemetry: StateFlow<ProtectionTelemetry> = _telemetry.asStateFlow()

    // DC offset blocker state per channel
    private var dcPrevInL = 0.0
    private var dcPrevOutL = 0.0
    private var dcPrevInR = 0.0
    private var dcPrevOutR = 0.0

    // Low-frequency energy detector (~130 Hz 1-pole LPF)
    private var lpEnergyL = 0.0
    private var lpEnergyR = 0.0

    // Envelope followers & gain smoothing
    private var compressorGain = 1.0
    private var limiterGain = 1.0
    private var bassEnergyScale = 1.0
    private var rmsAccumulator = 0.0
    private var bassRmsAccumulator = 0.0
    private var clipCounter = 0

    // Cached sample-rate constants
    private var sampleRate = 48000
    private var dcCoeff = 0.995
    private var lpAlpha = 0.02
    private var rmsAlpha = 0.0006
    private var compAttackCoeff = 0.9
    private var compReleaseCoeff = 0.999
    private var limAttackCoeff = 0.5
    private var limReleaseCoeff = 0.998

    init {
        configureSampleRate(48000)
    }

    fun configureSampleRate(rateHz: Int) {
        val sr = max(8000, rateHz)
        sampleRate = sr
        dcCoeff = exp(-2.0 * Math.PI * 10.0 / sr) // 10Hz DC blocker
        lpAlpha = 1.0 - exp(-2.0 * Math.PI * 130.0 / sr)
        rmsAlpha = 1.0 - exp(-1.0 / (sr * 0.035))     // 35 ms RMS prevents bass wave ripple distortion
        compAttackCoeff = exp(-1.0 / (sr * 0.015))    // 15 ms smooth attack
        compReleaseCoeff = exp(-1.0 / (sr * 0.160))   // 160 ms smooth release
        limAttackCoeff = exp(-1.0 / (sr * 0.0012))    // 1.2 ms clean limiter attack
        limReleaseCoeff = exp(-1.0 / (sr * 0.100))    // 100 ms smooth recovery
    }

    fun updateConfig(newConfig: ProtectionConfig) {
        _config.value = newConfig.copy(
            limiterCeilingDb = newConfig.limiterCeilingDb.coerceIn(-4.0f, -0.2f),
            compressionRatio = newConfig.compressionRatio.coerceIn(1.2f, 8.0f),
            bassEnergyLimitRatio = newConfig.bassEnergyLimitRatio.coerceIn(0.35f, 0.95f)
        )
    }

    fun resetCounters() {
        clipCounter = 0
        _telemetry.value = ProtectionTelemetry()
    }

    fun resetState() {
        dcPrevInL = 0.0
        dcPrevOutL = 0.0
        dcPrevInR = 0.0
        dcPrevOutR = 0.0
        lpEnergyL = 0.0
        lpEnergyR = 0.0
        compressorGain = 1.0
        limiterGain = 1.0
        bassEnergyScale = 1.0
        rmsAccumulator = 0.0
        bassRmsAccumulator = 0.0
    }

    /**
     * Current dynamic bass scale factor (0.45..1.0) computed from recent low-frequency energy load.
     * Consumed by BassDSPProcessor to avoid speaker cone overload.
     */
    fun getDynamicBassScale(): Double = bassEnergyScale

    /**
     * Processes stereo floating-point audio buffers in-place [-1.0 .. +1.0+headroom].
     */
    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        val cfg = _config.value
        val ceilingLinear = 10.0.pow(cfg.limiterCeilingDb / 20.0)
        val compThreshold = ceilingLinear * 0.80 // ~-1.9 dB below ceiling preserves punch
        val ratio = cfg.compressionRatio.toDouble()

        var maxInputPeak = 1e-6
        var maxOutputPeak = 1e-6
        var dcAccum = 0.0
        var totalSq = 0.0
        var bassSq = 0.0
        var bufferClipEvents = 0
        var minTotalGain = 1.0

        for (i in 0 until frameCount) {
            var l = left[i]
            var r = right[i]

            val inAbs = max(abs(l), abs(r))
            if (inAbs > maxInputPeak) maxInputPeak = inAbs

            // 1. DC Offset Blocker
            if (cfg.dcOffsetFilterEnabled) {
                val outL = l - dcPrevInL + dcCoeff * dcPrevOutL
                dcAccum += abs(l - outL)
                dcPrevInL = l
                dcPrevOutL = outL
                l = outL

                val outR = r - dcPrevInR + dcCoeff * dcPrevOutR
                dcPrevInR = r
                dcPrevOutR = outR
                r = outR
            }

            // 2. Low-frequency bass energy tracking (~130Hz)
            lpEnergyL += lpAlpha * (l - lpEnergyL)
            lpEnergyR += lpAlpha * (r - lpEnergyR)
            val instSq = 0.5 * (l * l + r * r)
            val instBassSq = 0.5 * (lpEnergyL * lpEnergyL + lpEnergyR * lpEnergyR)
            totalSq += instSq
            bassSq += instBassSq

            // 3. Soft-knee RMS Dynamic Compressor (35ms RMS avoids bass-cycle ripple buzz)
            rmsAccumulator += rmsAlpha * (instSq - rmsAccumulator)
            val rms = sqrt(rmsAccumulator)
            val targetCompGain = if (rms > compThreshold) {
                val overDb = 20.0 * log10(rms / compThreshold)
                val compressedDb = overDb / ratio
                10.0.pow((compressedDb - overDb) / 20.0)
            } else {
                1.0
            }
            val compCoeff = if (targetCompGain < compressorGain) compAttackCoeff else compReleaseCoeff
            compressorGain = compCoeff * compressorGain + (1.0 - compCoeff) * targetCompGain

            l *= compressorGain
            r *= compressorGain

            // 4. Peak Limiter + Gradual Recovery
            val postCompAbs = max(abs(l), abs(r))
            val targetLimGain = if (cfg.limiterEnabled && postCompAbs > ceilingLinear) {
                ceilingLinear / postCompAbs
            } else {
                1.0
            }

            val limCoeff = if (targetLimGain < limiterGain) {
                limAttackCoeff
            } else if (cfg.autoGainRecovery) {
                limReleaseCoeff
            } else {
                0.9999
            }
            limiterGain = limCoeff * limiterGain + (1.0 - limCoeff) * targetLimGain

            l *= limiterGain
            r *= limiterGain

            val combinedGain = compressorGain * limiterGain
            if (combinedGain < minTotalGain) minTotalGain = combinedGain

            // 5. Soft-clipping prevention (cubic/tanh knee above 92% ceiling)
            val softKnee = ceilingLinear * 0.92
            l = applySoftClipGuard(l, softKnee, ceilingLinear)
            r = applySoftClipGuard(r, softKnee, ceilingLinear)

            val outAbs = max(abs(l), abs(r))
            if (outAbs > maxOutputPeak) maxOutputPeak = outAbs
            if (inAbs > 1.02 || outAbs >= ceilingLinear * 0.995) {
                bufferClipEvents++
            }

            left[i] = l
            right[i] = r
        }

        // Update Bass Energy Management scale for next buffer
        val avgBassRms = sqrt(bassSq / frameCount)
        val avgTotalRms = max(1e-5, sqrt(totalSq / frameCount))
        val bassRatio = (avgBassRms / avgTotalRms).coerceIn(0.0, 1.0)
        bassRmsAccumulator = 0.7 * bassRmsAccumulator + 0.3 * bassRatio

        val targetBassScale = if (bassRmsAccumulator > cfg.bassEnergyLimitRatio || minTotalGain < 0.55) {
            val excess = max(0.0, bassRmsAccumulator - cfg.bassEnergyLimitRatio)
            val limitTrim = if (minTotalGain < 0.55) (0.55 - minTotalGain) * 0.45 else 0.0
            (1.0 - excess * 0.90 - limitTrim).coerceIn(0.75, 1.0)
        } else {
            1.0
        }
        bassEnergyScale = 0.85 * bassEnergyScale + 0.15 * targetBassScale

        if (bufferClipEvents > 4) {
            clipCounter += 1
        }

        val inDb = (20.0 * log10(max(1e-4, maxInputPeak))).toFloat().coerceIn(-60f, 12f)
        val outDb = (20.0 * log10(max(1e-4, maxOutputPeak))).toFloat().coerceIn(-60f, 0f)
        val gainRedDb = (20.0 * log10(max(1e-3, minTotalGain))).toFloat().coerceIn(-24f, 0f)
        val limitingNow = gainRedDb < -0.4f
        val clipWarningNow = cfg.overloadWarningEnabled && (inDb > 1.5f || gainRedDb < -5.5f)

        val status = when {
            clipWarningNow -> "Overload Guard Active • Reducing Bass Gain (${String.format("%.1f", gainRedDb)} dB)"
            limitingNow -> "Peak Limiter Active • Output Protected"
            bassEnergyScale < 0.92 -> "Dynamic Bass Management Active"
            else -> "Nominal • Headroom Clear"
        }

        _telemetry.value = ProtectionTelemetry(
            inputPeakDb = inDb,
            outputPeakDb = outDb,
            gainReductionDb = gainRedDb,
            bassEnergyLoad = bassRmsAccumulator.toFloat().coerceIn(0f, 1f),
            isLimiting = limitingNow,
            isClipWarning = clipWarningNow,
            clipEventCount = clipCounter,
            dcOffsetRemoved = (dcAccum / frameCount).toFloat(),
            protectionStatusText = status
        )
    }

    private fun applySoftClipGuard(sample: Double, knee: Double, ceiling: Double): Double {
        val absVal = abs(sample)
        if (absVal <= knee) return sample
        val sign = if (sample >= 0.0) 1.0 else -1.0
        val head = max(1e-6, ceiling - knee)
        val excess = (absVal - knee) / head
        val shaped = knee + head * tanh(excess)
        return sign * min(ceiling, shaped)
    }
}
