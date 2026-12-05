package com.example.dsp

import com.example.domain.model.ProtectionConfig
import com.example.domain.model.ProtectionTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Dedicated Mastering-Grade Speaker Protection Engine.
 * Provides DC offset removal, low-frequency energy management, 55ms RMS dynamic compression,
 * true 5ms lookahead peak limiting with 15ms bass-cycle peak hold and 220ms smooth recovery.
 * Eliminates waveform flat-topping and transient scratch distortion.
 */
class SpeakerProtectionEngine {
    companion object {
        private const val MAX_DELAY_FRAMES = 512
        private const val DEQUE_CAPACITY = 2048
        private const val DEQUE_MASK = DEQUE_CAPACITY - 1
    }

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

    // 5ms Lookahead stereo delay line & O(1) monotonic minimum gain deque
    private val delayBufL = DoubleArray(MAX_DELAY_FRAMES)
    private val delayBufR = DoubleArray(MAX_DELAY_FRAMES)
    private var delayWritePos = 0
    private var delayFrames = 240
    private var peakHoldFrames = 720
    private var sampleCounter = 0L

    private val dequeIdx = LongArray(DEQUE_CAPACITY)
    private val dequeGain = DoubleArray(DEQUE_CAPACITY)
    private var dequeHead = 0
    private var dequeTail = 0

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
    private var rmsAlpha = 0.0004
    private var compAttackCoeff = 0.95
    private var compReleaseCoeff = 0.999
    private var limAttackCoeff = 0.97
    private var limReleaseCoeff = 0.999

    init {
        configureSampleRate(48000)
    }

    fun configureSampleRate(rateHz: Int) {
        val sr = max(8000, rateHz)
        sampleRate = sr
        delayFrames = (sr * 0.005).toInt().coerceIn(40, MAX_DELAY_FRAMES - 1)   // 5 ms true lookahead
        peakHoldFrames = (sr * 0.015).toInt().coerceIn(80, 1400)               // 15 ms sub-cycle hold
        dcCoeff = exp(-2.0 * Math.PI * 10.0 / sr)                              // 10 Hz DC blocker
        lpAlpha = 1.0 - exp(-2.0 * Math.PI * 130.0 / sr)
        rmsAlpha = 1.0 - exp(-1.0 / (sr * 0.055))                              // 55 ms RMS prevents sub-bass ripple
        compAttackCoeff = exp(-1.0 / (sr * 0.025))                             // 25 ms smooth attack
        compReleaseCoeff = exp(-1.0 / (sr * 0.240))                            // 240 ms smooth release
        limAttackCoeff = exp(-1.0 / (sr * 0.00085))                            // Settles >99.7% across 5 ms lookahead
        limReleaseCoeff = exp(-1.0 / (sr * 0.220))                             // 220 ms transparent recovery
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
        delayBufL.fill(0.0)
        delayBufR.fill(0.0)
        delayWritePos = 0
        sampleCounter = 0L
        dequeHead = 0
        dequeTail = 0
        compressorGain = 1.0
        limiterGain = 1.0
        bassEnergyScale = 1.0
        rmsAccumulator = 0.0
        bassRmsAccumulator = 0.0
    }

    /**
     * Current dynamic bass scale factor (0.75..1.0) computed from recent low-frequency energy load.
     * Consumed by BassDSPProcessor to avoid speaker cone overload.
     */
    fun getDynamicBassScale(): Double = bassEnergyScale

    /**
     * Updates live SpeakerProtectionTelemetry when processing external apps via Android HAL
     * (DynamicsProcessing / AudioEffect) combined with real-time Visualizer audio signal capture.
     */
    fun updateExternalTelemetry(
        bassEnergyLoad: Float,
        outputLevelDb: Float,
        appliedBoostDb: Float,
        isSignalActive: Boolean,
        isLimitingHal: Boolean,
        engineEnabled: Boolean = true
    ) {
        if (!engineEnabled) {
            bassEnergyScale = 1.0
            _telemetry.value = ProtectionTelemetry(
                inputPeakDb = -60f,
                outputPeakDb = -60f,
                gainReductionDb = 0f,
                bassEnergyLoad = 0f,
                isLimiting = false,
                isClipWarning = false,
                clipEventCount = clipCounter,
                dcOffsetRemoved = 0f,
                protectionStatusText = "Engine OFF • All Bass & Volume Effects Bypassed"
            )
            return
        }
        val cfg = _config.value
        val smoothBassLoad = bassEnergyLoad.coerceIn(0f, 1f)
        val estInputDb = (outputLevelDb + appliedBoostDb).coerceIn(-60f, 16f)
        val ceilingDb = cfg.limiterCeilingDb.coerceIn(-4.0f, -0.2f)
        val overshootDb = if (isSignalActive && cfg.limiterEnabled && estInputDb > ceilingDb) {
            (estInputDb - ceilingDb).coerceIn(0f, 22f)
        } else {
            0f
        }
        val gainRedDb = -overshootDb
        val limitingNow = isLimitingHal && (overshootDb > 0.35f || smoothBassLoad > cfg.bassEnergyLimitRatio)
        val clipWarningNow = cfg.overloadWarningEnabled && isSignalActive && (overshootDb > 6.5f || estInputDb > 4.0f)

        if (cfg.limiterEnabled && isSignalActive && overshootDb > 8.0f && outputLevelDb >= ceilingDb - 1.2f) {
            clipCounter += 1
        }

        val clampedOutDb = if (isSignalActive) {
            min(ceilingDb.toDouble(), outputLevelDb.toDouble()).toFloat().coerceIn(-60f, 0f)
        } else {
            -60f
        }

        // Also update bassEnergyScale so DSP calibration/curves react to extreme sustained external bass
        val targetBassScale = if (smoothBassLoad > cfg.bassEnergyLimitRatio) {
            val excess = max(0.0, smoothBassLoad.toDouble() - cfg.bassEnergyLimitRatio)
            (1.0 - excess * 0.65).coerceIn(0.84, 1.0)
        } else {
            1.0
        }
        bassEnergyScale = 0.85 * bassEnergyScale + 0.15 * targetBassScale

        val status = when {
            !isSignalActive && !isLimitingHal -> "Standby • External Protection Armed (${String.format("%.1f", ceilingDb)} dBFS)"
            clipWarningNow -> "Overload Guard Active • Soft Limiting (${String.format("%.1f", gainRedDb)} dB)"
            limitingNow -> "HAL Limiter Active • Guarding Heavy Bass & Booster"
            smoothBassLoad > 0.65f -> "Active • Deep Bass Controlled (${(smoothBassLoad * 100).toInt()}% Load)"
            else -> "Nominal • External Headroom Guarded"
        }

        _telemetry.value = ProtectionTelemetry(
            inputPeakDb = if (isSignalActive) estInputDb else -60f,
            outputPeakDb = clampedOutDb,
            gainReductionDb = gainRedDb,
            bassEnergyLoad = smoothBassLoad,
            isLimiting = limitingNow,
            isClipWarning = clipWarningNow,
            clipEventCount = clipCounter,
            dcOffsetRemoved = if (cfg.dcOffsetFilterEnabled) 0.0002f else 0f,
            protectionStatusText = status
        )
    }

    /**
     * Processes stereo floating-point audio buffers in-place [-1.0 .. +1.0+headroom]
     * using 5ms lookahead limiting for smooth, distortion-free bass and high output.
     */
    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        val cfg = _config.value
        val ceilingLinear = 10.0.pow(cfg.limiterCeilingDb / 20.0)
        val compThreshold = ceilingLinear * 0.84
        val ratio = cfg.compressionRatio.toDouble()
        val windowFrames = (delayFrames + peakHoldFrames).toLong()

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

            // 3. Soft-knee RMS Dynamic Compressor (55ms RMS prevents bass-cycle ripple buzz)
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

            val compL = l * compressorGain
            val compR = r * compressorGain

            // 4. Push compressed sample into 5ms lookahead delay buffer
            delayBufL[delayWritePos] = compL
            delayBufR[delayWritePos] = compR
            val readPos = (delayWritePos + MAX_DELAY_FRAMES - delayFrames) % MAX_DELAY_FRAMES
            delayWritePos = (delayWritePos + 1) % MAX_DELAY_FRAMES

            val delL = delayBufL[readPos]
            val delR = delayBufR[readPos]

            // Record required gain for incoming lookahead peak into O(1) monotonic deque
            val postCompAbs = max(abs(compL), abs(compR))
            val reqLimGain = if (cfg.limiterEnabled && postCompAbs > ceilingLinear) {
                ceilingLinear / postCompAbs
            } else {
                1.0
            }

            while (dequeHead != dequeTail) {
                val backIdx = (dequeTail - 1) and DEQUE_MASK
                if (dequeGain[backIdx] >= reqLimGain) {
                    dequeTail = backIdx
                } else {
                    break
                }
            }
            dequeIdx[dequeTail] = sampleCounter
            dequeGain[dequeTail] = reqLimGain
            dequeTail = (dequeTail + 1) and DEQUE_MASK

            val expireBefore = sampleCounter - windowFrames
            while (dequeHead != dequeTail && dequeIdx[dequeHead] <= expireBefore) {
                dequeHead = (dequeHead + 1) and DEQUE_MASK
            }
            sampleCounter++

            val windowMinGain = if (cfg.limiterEnabled && dequeHead != dequeTail) {
                dequeGain[dequeHead]
            } else {
                1.0
            }

            val limCoeff = if (windowMinGain < limiterGain) {
                limAttackCoeff
            } else if (cfg.autoGainRecovery) {
                limReleaseCoeff
            } else {
                0.9999
            }
            limiterGain = limCoeff * limiterGain + (1.0 - limCoeff) * windowMinGain

            var outL = delL * limiterGain
            var outR = delR * limiterGain

            val combinedGain = compressorGain * limiterGain
            if (combinedGain < minTotalGain) minTotalGain = combinedGain

            // 5. Transparent micro-peak ceiling clamp only above 99.4% ceiling
            val softKnee = ceilingLinear * 0.994
            outL = applySoftClipGuard(outL, softKnee, ceilingLinear)
            outR = applySoftClipGuard(outR, softKnee, ceilingLinear)

            val outAbs = max(abs(outL), abs(outR))
            if (outAbs > maxOutputPeak) maxOutputPeak = outAbs
            if (inAbs > 1.08 && outAbs >= ceilingLinear * 0.996) {
                bufferClipEvents++
            }

            left[i] = outL
            right[i] = outR
        }

        // Update Bass Energy Management scale smoothly across buffers
        val avgBassRms = sqrt(bassSq / frameCount)
        val avgTotalRms = max(1e-5, sqrt(totalSq / frameCount))
        val bassRatio = (avgBassRms / avgTotalRms).coerceIn(0.0, 1.0)
        bassRmsAccumulator = 0.85 * bassRmsAccumulator + 0.15 * bassRatio

        val targetBassScale = if (bassRmsAccumulator > cfg.bassEnergyLimitRatio) {
            val excess = max(0.0, bassRmsAccumulator - cfg.bassEnergyLimitRatio)
            (1.0 - excess * 0.65).coerceIn(0.86, 1.0)
        } else {
            1.0
        }
        bassEnergyScale = 0.92 * bassEnergyScale + 0.08 * targetBassScale

        if (bufferClipEvents > 6) {
            clipCounter += 1
        }

        val inDb = (20.0 * log10(max(1e-4, maxInputPeak))).toFloat().coerceIn(-60f, 12f)
        val outDb = (20.0 * log10(max(1e-4, maxOutputPeak))).toFloat().coerceIn(-60f, 0f)
        val gainRedDb = (20.0 * log10(max(1e-3, minTotalGain))).toFloat().coerceIn(-24f, 0f)
        val limitingNow = gainRedDb < -0.4f
        val clipWarningNow = cfg.overloadWarningEnabled && (inDb > 2.0f || gainRedDb < -6.5f)

        val status = when {
            clipWarningNow -> "Overload Guard Active • Smooth Gain Reduction (${String.format("%.1f", gainRedDb)} dB)"
            limitingNow -> "Lookahead Limiter Active • Zero-Clip Guard"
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
