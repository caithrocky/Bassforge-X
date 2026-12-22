package com.example.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Core Android audiofx bass and vocal-clearance engine.
 * Uses API 28+ DynamicsProcessing (time-resolution variant, 4-band Pre-EQ + Limiter)
 * on explicit app sessions and universal Equalizer + BassBoost on global mix session 0,
 * with a continuous glitch-free ~64 ms parameter smoother (cached HAL writes).
 *
 * Intentionally avoids attaching LoudnessEnhancer or DynamicsProcessing to session 0
 * so Android 14 OEM HALs never collapse volume or clip low-frequency headroom.
 */
class BassEngine(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    data class EngineTelemetry(
        val attachedSessions: List<Int> = emptyList(),
        val usingSessionZeroFallback: Boolean = false,
        val usingDynamicsProcessing: Boolean = false,
        val usingFallbackEqualizer: Boolean = false,
        val appliedInputGainDb: Float = 0f,
        val appliedPreEqBassDb: Float = 0f,
        val appliedBassBoostStrength: Int = 0,
        val bluetoothOptimized: Boolean = false,
        val isActive: Boolean = false
    )

    data class PreEqBandSpec(
        val cutoffHz: Float,
        val gainDb: Float
    )

    private data class SessionFxBundle(
        val sessionId: Int,
        var dynamics: DynamicsProcessing? = null,
        var bassBoost: BassBoost? = null,
        var loudnessEnhancer: LoudnessEnhancer? = null,
        var fallbackEqualizer: Equalizer? = null,
        var userEqualizer: Equalizer? = null,
        // Cached HAL state so continuous interpolation never spams redundant HAL resets
        var lastDpEnabled: Boolean = false,
        var lastInputGainDb: Float = Float.NaN,
        var lastBandCutoffs: FloatArray = FloatArray(4) { Float.NaN },
        var lastBandGains: FloatArray = FloatArray(4) { Float.NaN },
        var lastLimiterProtection: Boolean? = null,
        var lastLimiterThresholdDb: Float = Float.NaN,
        var lastLimiterPostGainDb: Float = Float.NaN,
        var lastPostEqVocal: Boolean? = null,
        var lastPostEqGs: Boolean? = null,
        var lastPostEqDeep: Boolean? = null,
        var lastPostEqBtSpeaker: Boolean? = null,
        var lastPostEqBoost: Float = Float.NaN,
        var lastBassEnabled: Boolean = false,
        var lastBassStrength: Int = -1,
        var lastLoudnessEnabled: Boolean = false,
        var lastLoudnessGainMb: Int = -1,
        var lastFallbackEnabled: Boolean = false,
        var lastFallbackBandsMb: ShortArray? = null,
        var lastUserEqEnabled: Boolean = false,
        var lastUserEqBandsMb: ShortArray? = null
    )

    private val lock = Any()
    private val activeAppSessions = LinkedHashSet<Int>()
    private val bundles = LinkedHashMap<Int, SessionFxBundle>()

    private val _telemetry = MutableStateFlow(EngineTelemetry())
    val telemetry: StateFlow<EngineTelemetry> = _telemetry.asStateFlow()

    private var interpolatorJob: Job? = null

    // Smoothed state
    private var currentBoost01 = 0f
    private var currentCenterHz = 70f
    private var currentExtraGainDb = 0f
    private var currentLimiterThresholdDb = DEFAULT_LIMITER_THRESHOLD_DB

    // Target state
    private var targetEnabled = false
    private var targetBoost01 = 0f
    private var targetCenterHz = 70f
    private var targetExtraGainDb = 0f
    private var targetBluetoothOutput = false
    private var targetBluetoothSpeaker = false
    private var targetGroundShakerMode = false
    private var targetDeepBassMode = false
    private var targetProtectionEnabled = true
    private var targetLimiterThresholdDb = DEFAULT_LIMITER_THRESHOLD_DB
    private var targetCompatibilityMode = false
    private var targetVocalClarityEnabled = true
    private var targetUserEqEnabled = false
    private var targetUserEqFreqsHz = FloatArray(0)
    private var targetUserEqGainsDb = FloatArray(0)

    private var lastLimiterGroundShaker: Boolean? = null

    companion object {
        const val RAMP_DURATION_MS = 64L
        const val RAMP_STEPS = 8
        const val INTERPOLATION_TICK_MS = 8L
        const val MAX_BASS_BOOST_STRENGTH = 600
        const val VOCAL_CLEARANCE_HZ = 350f
        const val HIGH_SHELF_HOLD_HZ = 20000f
        const val DEFAULT_LIMITER_THRESHOLD_DB = -0.8f
        const val LIMITER_ATTACK_MS = 2.5f
        const val LIMITER_RELEASE_MS = 105.0f
        const val GROUND_SHAKER_RELEASE_MS = 140.0f
        const val LIMITER_RATIO = 2.8f

        /**
         * Headroom applied first before boosting low frequencies.
         * Keeps Bluetooth A2DP SBC/AAC encoders safe from positive pre-clipping and prevents
         * portable/home Bluetooth speaker limiters from pumping and ducking vocals.
         */
        fun computeInputGainDb(
            boost01: Float,
            extraVolumeGainDb: Float = 0f,
            groundShakerMode: Boolean = false,
            isBluetoothOutput: Boolean = false
        ): Float {
            val b = boost01.coerceIn(0f, 1f)
            val baseHeadroom = when {
                isBluetoothOutput && groundShakerMode -> -(6.0f * b * 0.55f)
                isBluetoothOutput -> -(5.4f * b * 0.55f)
                groundShakerMode -> -(11.2f * b * 0.62f)
                else -> -(9.0f * b * 0.6f)
            }
            if (extraVolumeGainDb <= 0f) {
                return baseHeadroom.coerceIn(-12.0f, 0f)
            }
            val extraScale = 0.55f
            val maxCap = if (isBluetoothOutput) 4.2f else 3.8f
            return (baseHeadroom + extraVolumeGainDb * extraScale).coerceIn(-12.0f, maxCap)
        }

        /**
         * Computes the 4 Pre-EQ bands in exact order:
         * - Standard spec: centerHz (+9*b), centerHz*2.2 (+4.5*b), 350 Hz (-1.5*b), 20000 Hz (0 dB).
         * - Bluetooth Speaker voicing: tuned to dominate JBL-class passive-radiator speakers
         *   with massive ultra-deep sub anchor (40..48 Hz Deep, 34..42 Hz Ground Shaker), heavy punch body
         *   (78..108 Hz), and clean 295 Hz anti-mud scoop.
         * - Non-BT Deep/Ground Shaker: deeper headphone/sub anchor (<= 44 Hz / <= 34 Hz).
         * Ensures strictly ascending frequencies for DynamicsProcessing.
         */
        fun computePreEqBands(
            boost01: Float,
            centerHz: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false
        ): List<PreEqBandSpec> {
            val b = boost01.coerceIn(0f, 1f)
            val c = when {
                isBluetoothOutput && groundShakerMode -> centerHz.coerceIn(30f, 38f)
                isBluetoothOutput && deepBassMode -> centerHz.coerceIn(36f, 44f)
                isBluetoothOutput -> centerHz.coerceIn(38f, 18000f)
                groundShakerMode -> minOf(centerHz, 34f).coerceIn(26f, 34f)
                deepBassMode -> minOf(centerHz, 44f).coerceIn(30f, 44f)
                else -> centerHz.coerceIn(20f, 18000f)
            }
            val band0Gain = when {
                isBluetoothOutput && groundShakerMode -> 21.5f * b
                isBluetoothOutput && deepBassMode -> 19.5f * b
                isBluetoothOutput -> 13.0f * b
                groundShakerMode -> 18.5f * b
                deepBassMode -> 16.5f * b
                else -> 9.0f * b
            }
            val band1Freq = when {
                isBluetoothOutput && groundShakerMode -> (c * 2.25f).coerceIn(70f, 90f)
                isBluetoothOutput && deepBassMode -> (c * 2.15f).coerceIn(78f, 98f)
                groundShakerMode -> (c * 2.85f).coerceIn(c + 12f, 19500f)
                deepBassMode -> (c * 2.45f).coerceIn(c + 12f, 19500f)
                else -> (c * 2.2f).coerceIn(c + 10f, 19500f)
            }
            val band1Gain = when {
                isBluetoothOutput && groundShakerMode -> 14.5f * b
                isBluetoothOutput && deepBassMode -> 12.2f * b
                isBluetoothOutput -> band0Gain * 0.58f
                groundShakerMode -> 14.2f * b
                deepBassMode -> 12.5f * b
                else -> band0Gain * 0.5f
            }
            val band2Freq = if (isBluetoothOutput) 290f else VOCAL_CLEARANCE_HZ
            val band2Gain = when {
                isBluetoothOutput && groundShakerMode -> -4.2f * b
                isBluetoothOutput && deepBassMode -> -3.6f * b
                isBluetoothOutput -> -2.8f * b
                groundShakerMode -> -2.6f * b
                deepBassMode -> -2.0f * b
                else -> -1.5f * b
            }

            val raw = listOf(
                PreEqBandSpec(c, band0Gain),
                PreEqBandSpec(band1Freq, band1Gain),
                PreEqBandSpec(band2Freq, band2Gain),
                PreEqBandSpec(HIGH_SHELF_HOLD_HZ, 0f)
            )

            val sorted = raw.sortedBy { it.cutoffHz }.toMutableList()
            for (i in 1 until sorted.size) {
                val minAllowed = (sorted[i - 1].cutoffHz + 10f).coerceAtMost(HIGH_SHELF_HOLD_HZ)
                if (sorted[i].cutoffHz < minAllowed) {
                    sorted[i] = sorted[i].copy(cutoffHz = minAllowed)
                }
            }
            return sorted
        }

        /** Hardware BassBoost baseline strength capped strictly at 600/1000. */
        fun computeBassBoostStrength(boost01: Float): Short {
            val b = boost01.coerceIn(0f, 1f)
            return (MAX_BASS_BOOST_STRENGTH * b).roundToInt().coerceIn(0, MAX_BASS_BOOST_STRENGTH).toShort()
        }

        /**
         * Hardware BassBoost strength tuned cleanly per mode and output route:
         * - Standard: <= 600 (720 on Bluetooth; 620 with DynamicsProcessing)
         * - Deep Bass mode: <= 940 (960 on Bluetooth; 860 with DynamicsProcessing)
         * - Ground Shaker mode: <= 1000 (1000 full strength on Bluetooth; 920 with DynamicsProcessing)
         */
        fun computeEffectiveBassBoostStrength(
            boost01: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false,
            dynamicsActive: Boolean = false
        ): Short {
            val b = boost01.coerceIn(0f, 1f)
            val cap = when {
                isBluetoothOutput && dynamicsActive && groundShakerMode -> 920
                isBluetoothOutput && dynamicsActive && deepBassMode -> 860
                isBluetoothOutput && dynamicsActive -> 620
                groundShakerMode && isBluetoothOutput -> 1000
                groundShakerMode -> 1000
                deepBassMode && isBluetoothOutput -> 960
                deepBassMode -> 940
                isBluetoothOutput -> 720
                else -> MAX_BASS_BOOST_STRENGTH
            }
            return (cap * b).roundToInt().coerceIn(0, cap).toShort()
        }

        /**
         * Maps any hardware Equalizer band [bandMinHz, bandMaxHz] (from getBandFreqRange)
         * smoothly onto the BassEngine target curve without hardcoding band indexes.
         * On Bluetooth speakers, anchors deep bass at 44..54 Hz with a tight 95..125 Hz rhythmic body
         * and deeper 295 Hz anti-mud cut so bass stays loud, deep, and balanced with vocals & drums.
         */
        fun computeFallbackBandGainDb(
            bandMinHz: Float,
            bandMaxHz: Float,
            boost01: Float,
            centerHz: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false
        ): Float {
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0f

            val safeMin = bandMinHz.coerceAtLeast(20f)
            val safeMax = bandMaxHz.coerceAtLeast(safeMin + 1f)
            val bandCenter = kotlin.math.sqrt(safeMin * safeMax)

            val effCenter = when {
                isBluetoothOutput && groundShakerMode -> centerHz.coerceIn(30f, 38f)
                isBluetoothOutput && deepBassMode -> centerHz.coerceIn(36f, 44f)
                isBluetoothOutput -> centerHz.coerceIn(38f, 18000f)
                groundShakerMode -> minOf(centerHz, 34f).coerceAtLeast(26f)
                deepBassMode -> minOf(centerHz, 44f).coerceAtLeast(30f)
                else -> centerHz
            }
            val mainGain = when {
                isBluetoothOutput && groundShakerMode -> 15.0f * b
                isBluetoothOutput && deepBassMode -> 14.8f * b
                isBluetoothOutput -> 11.2f * b
                groundShakerMode -> 15.0f * b
                deepBassMode -> 14.2f * b
                else -> 9.0f * b
            }
            val shoulderMul = when {
                isBluetoothOutput && groundShakerMode -> 2.15f
                isBluetoothOutput && deepBassMode -> 2.05f
                groundShakerMode -> 2.6f
                deepBassMode -> 2.35f
                else -> 2.2f
            }
            val shoulderHz = (effCenter * shoulderMul).coerceIn(effCenter + 12f, 19500f)
            val shoulderGain = when {
                isBluetoothOutput && groundShakerMode -> 10.8f * b
                isBluetoothOutput && deepBassMode -> 9.6f * b
                isBluetoothOutput -> mainGain * 0.58f
                groundShakerMode -> 11.5f * b
                deepBassMode -> 9.8f * b
                else -> mainGain * 0.5f
            }
            val bodyBridgeGain = when {
                isBluetoothOutput && groundShakerMode -> 6.0f * b
                isBluetoothOutput && deepBassMode -> 5.0f * b
                groundShakerMode -> 7.4f * b
                deepBassMode -> 5.8f * b
                else -> 0f
            }
            val dipHz = if (isBluetoothOutput) 290f else VOCAL_CLEARANCE_HZ
            // Avoid scooping out a wide 5-band Equalizer's 120..460 Hz punch/body band on Bluetooth speakers;
            // only apply the 290 Hz mud dip when the band is narrow (e.g. 10-band EQ) or sits above 190 Hz.
            val applyMudDip = !isBluetoothOutput || (safeMax - safeMin) < 260f || safeMin >= 190f
            val vocalDipGain = when {
                !applyMudDip -> 0f
                isBluetoothOutput && groundShakerMode -> -4.2f * b
                isBluetoothOutput && deepBassMode -> -3.6f * b
                isBluetoothOutput -> -2.8f * b
                groundShakerMode -> -2.4f * b
                deepBassMode -> -2.0f * b
                else -> -1.5f * b
            }
            val upperClamp = when {
                isBluetoothOutput && groundShakerMode -> 15.0f
                isBluetoothOutput && deepBassMode -> 15.0f
                isBluetoothOutput -> 12.0f
                groundShakerMode -> 13.5f
                deepBassMode -> 13.0f
                else -> 11.5f
            }

            fun proximity(targetHz: Float, widthOctaves: Float): Float {
                if (targetHz in safeMin..safeMax) return 1.0f
                val distOctaves = abs(ln(bandCenter.toDouble() / targetHz.toDouble()) / ln(2.0)).toFloat()
                return (1.0f - (distOctaves / widthOctaves)).coerceIn(0f, 1f)
            }

            val mainContrib = mainGain * proximity(effCenter, 0.95f)
            val shoulderContrib = shoulderGain * proximity(shoulderHz, 0.95f)
            val bodyContrib = if (bodyBridgeGain > 0f) {
                val bodyHz = if (isBluetoothOutput) 135f else 118f
                bodyBridgeGain * proximity(bodyHz, if (isBluetoothOutput) 0.65f else 0.50f)
            } else 0f
            val dipContrib = vocalDipGain * proximity(dipHz, 0.65f)

            return (mainContrib + shoulderContrib + bodyContrib + dipContrib).coerceIn(-6.0f, upperClamp)
        }

        /**
         * Frequency-mapped vocal clarity & instrument balance contour for hardware Equalizer:
         * - Trims boxy low-mid overlap around 285–310 Hz (only on narrow/upper bands for BT speakers so 5-band punch never hollows out)
         * - Brings up instruments & vocal warmth around 1.15 kHz
         * - Projects lead vocals & snare articulation clearly across 2.0–5.0 kHz
         * - Adds crisp hi-hat, cymbal & acoustic instrument air around 10–12 kHz
         */
        fun computeFallbackVocalLiftDb(
            bandMinHz: Float,
            bandMaxHz: Float,
            boost01: Float,
            vocalClarityEnabled: Boolean,
            isBluetoothOutput: Boolean = false
        ): Float {
            if (!vocalClarityEnabled) return 0f
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0f

            val safeMin = bandMinHz.coerceAtLeast(20f)
            val safeMax = bandMaxHz.coerceAtLeast(safeMin + 1f)
            val bandCenter = kotlin.math.sqrt(safeMin * safeMax)

            fun proximity(targetHz: Float, widthOctaves: Float): Float {
                if (targetHz in safeMin..safeMax) return 1.0f
                val distOctaves = abs(ln(bandCenter.toDouble() / targetHz.toDouble()) / ln(2.0)).toFloat()
                return (1.0f - (distOctaves / widthOctaves)).coerceIn(0f, 1f)
            }

            val applyMudTrim = !isBluetoothOutput || (safeMax - safeMin) < 260f || safeMin >= 190f
            val mudFreq = if (isBluetoothOutput) 285f else 310f
            val mudTrim = if (applyMudTrim) {
                (if (isBluetoothOutput) -3.4f else -1.8f) * b * proximity(mudFreq, 0.55f)
            } else 0f
            val bodyClarityLift = if (isBluetoothOutput) 2.6f * b * proximity(1150f, 0.70f) else 0f
            val presenceFreq = if (isBluetoothOutput) 3200f else 3500f
            val presenceLift = (if (isBluetoothOutput) 5.4f else 3.4f) * b * proximity(presenceFreq, 1.0f)
            val airFreq = if (isBluetoothOutput) 11000f else 12000f
            val airLift = (if (isBluetoothOutput) 3.8f else 2.0f) * b * proximity(airFreq, 0.85f)
            val upperLimit = if (isBluetoothOutput) 6.2f else 4.2f
            return (mudTrim + bodyClarityLift + presenceLift + airLift).coerceIn(-4.0f, upperLimit)
        }
    }

    fun onAudioSessionOpened(sessionId: Int) {
        if (sessionId <= 0 || sessionId == AudioEffect.ERROR_BAD_VALUE) return
        synchronized(lock) {
            activeAppSessions.add(sessionId)
            if (bundles.containsKey(0)) {
                releaseSessionLocked(0)
            }
            if (targetEnabled && !bundles.containsKey(sessionId)) {
                val hadBundles = bundles.isNotEmpty()
                attachBundleLocked(sessionId)
                if (bundles.isEmpty() && activeAppSessions.isNotEmpty()) {
                    // Ensure audio effects remain active via session 0 fallback if session attach failed
                    attachBundleLocked(0)
                }
                if (!hadBundles && bundles.isNotEmpty()) {
                    // Fade in cleanly from 0 when starting a fresh session
                    currentBoost01 = 0f
                    currentExtraGainDb = 0f
                    applyParametersLocked(0f, currentCenterHz, 0f, currentLimiterThresholdDb)
                    startInterpolatorIfNeededLocked()
                } else if (bundles.isNotEmpty()) {
                    applyParametersLocked(
                        currentBoost01,
                        currentCenterHz,
                        currentExtraGainDb,
                        currentLimiterThresholdDb
                    )
                }
            }
            publishTelemetryLocked()
        }
    }

    fun onAudioSessionClosed(sessionId: Int) {
        if (sessionId <= 0 || sessionId == AudioEffect.ERROR_BAD_VALUE) return
        synchronized(lock) {
            activeAppSessions.remove(sessionId)
            releaseSessionLocked(sessionId)
            if (targetEnabled && activeAppSessions.isEmpty() && !bundles.containsKey(0)) {
                attachBundleLocked(0)
                applyParametersLocked(
                    currentBoost01,
                    currentCenterHz,
                    currentExtraGainDb,
                    currentLimiterThresholdDb
                )
            }
            publishTelemetryLocked()
        }
    }

    fun getActiveSessionIds(): List<Int> = synchronized(lock) { activeAppSessions.toList() }

    /**
     * Updates boost intensity (0..1), selected centerHz, protection settings, Bluetooth safety,
     * and optional volume/EQ, using a continuous non-cancelling interpolator so dragging sliders
     * never produces zipper noise or HAL clicks.
     */
    fun updateConfiguration(
        enabled: Boolean,
        boost01: Float,
        centerHz: Float,
        extraVolumeGainDb: Float = 0f,
        protectionEnabled: Boolean = true,
        limiterThresholdDb: Float = DEFAULT_LIMITER_THRESHOLD_DB,
        userEqEnabled: Boolean = false,
        userEqFreqsHz: FloatArray = FloatArray(0),
        userEqGainsDb: FloatArray = FloatArray(0),
        immediate: Boolean = false,
        isBluetoothOutput: Boolean = false,
        groundShakerMode: Boolean = false,
        compatibilityEqualizerMode: Boolean = false,
        deepBassMode: Boolean = false,
        vocalClarityEnabled: Boolean = true,
        isBluetoothSpeaker: Boolean = isBluetoothOutput
    ) {
        if (!enabled) {
            disableAndReleaseAll()
            return
        }

        val clampedBoost = boost01.coerceIn(0f, 1f)
        val clampedCenter = centerHz.coerceIn(20f, 18000f)
        val clampedExtra = extraVolumeGainDb.coerceIn(0f, 20.0f)
        val btSafetyMargin = if (isBluetoothOutput) {
            (0.15f + (clampedExtra / 20.0f) * 0.35f).coerceIn(0f, 0.5f)
        } else 0f
        val effectiveThreshold = (limiterThresholdDb.coerceIn(-4.0f, -0.2f) - btSafetyMargin)
            .coerceIn(-4.5f, -0.2f)

        synchronized(lock) {
            val modeChanged = targetCompatibilityMode != compatibilityEqualizerMode
            val wasInactive = !targetEnabled || bundles.isEmpty() || modeChanged
            if (modeChanged && bundles.isNotEmpty()) {
                bundles.keys.toList().forEach { releaseSessionLocked(it) }
            }
            targetEnabled = true
            targetBoost01 = clampedBoost
            targetCenterHz = clampedCenter
            targetExtraGainDb = clampedExtra
            targetBluetoothOutput = isBluetoothOutput
            targetBluetoothSpeaker = isBluetoothOutput && isBluetoothSpeaker
            targetGroundShakerMode = groundShakerMode
            targetDeepBassMode = deepBassMode
            targetProtectionEnabled = protectionEnabled
            targetLimiterThresholdDb = effectiveThreshold
            targetCompatibilityMode = compatibilityEqualizerMode
            targetVocalClarityEnabled = vocalClarityEnabled
            targetUserEqEnabled = userEqEnabled
            targetUserEqFreqsHz = userEqFreqsHz
            targetUserEqGainsDb = userEqGainsDb

            ensureDesiredSessionsAttachedLocked()
            if (bundles.isEmpty()) {
                publishTelemetryLocked()
                return
            }

            if (immediate) {
                interpolatorJob?.cancel()
                interpolatorJob = null
                currentBoost01 = clampedBoost
                currentCenterHz = clampedCenter
                currentExtraGainDb = clampedExtra
                currentLimiterThresholdDb = effectiveThreshold
                applyParametersLocked(
                    currentBoost01,
                    currentCenterHz,
                    currentExtraGainDb,
                    currentLimiterThresholdDb
                )
                publishTelemetryLocked()
                return
            }

            if (wasInactive) {
                currentBoost01 = 0f
                currentExtraGainDb = 0f
                currentCenterHz = clampedCenter
                currentLimiterThresholdDb = effectiveThreshold
                applyParametersLocked(0f, currentCenterHz, 0f, currentLimiterThresholdDb)
            }

            startInterpolatorIfNeededLocked()
        }
    }

    private fun startInterpolatorIfNeededLocked() {
        if (interpolatorJob?.isActive == true) return
        interpolatorJob = scope.launch {
            while (isActive) {
                delay(INTERPOLATION_TICK_MS)
                var done = false
                synchronized(lock) {
                    if (!targetEnabled || bundles.isEmpty()) {
                        done = true
                    } else {
                        val bDiff = targetBoost01 - currentBoost01
                        val cDiff = targetCenterHz - currentCenterHz
                        val eDiff = targetExtraGainDb - currentExtraGainDb
                        val lDiff = targetLimiterThresholdDb - currentLimiterThresholdDb

                        if (abs(bDiff) < 0.004f &&
                            abs(cDiff) < 0.8f &&
                            abs(eDiff) < 0.04f &&
                            abs(lDiff) < 0.04f
                        ) {
                            currentBoost01 = targetBoost01
                            currentCenterHz = targetCenterHz
                            currentExtraGainDb = targetExtraGainDb
                            currentLimiterThresholdDb = targetLimiterThresholdDb
                            done = true
                        } else {
                            // Exponential ~64ms smooth glide without ever stepping or resetting mid-drag
                            val alpha = 0.24f
                            currentBoost01 += bDiff * alpha
                            currentCenterHz += cDiff * alpha
                            currentExtraGainDb += eDiff * alpha
                            currentLimiterThresholdDb += lDiff * alpha
                        }
                        applyParametersLocked(
                            currentBoost01,
                            currentCenterHz,
                            currentExtraGainDb,
                            currentLimiterThresholdDb
                        )
                        publishTelemetryLocked()
                    }
                }
                if (done) break
            }
            synchronized(lock) {
                interpolatorJob = null
            }
        }
    }

    /** Releases every attached audiofx handle immediately when engine is turned OFF or destroyed. */
    fun disableAndReleaseAll() {
        interpolatorJob?.cancel()
        interpolatorJob = null
        synchronized(lock) {
            targetEnabled = false
            targetBoost01 = 0f
            targetExtraGainDb = 0f
            currentBoost01 = 0f
            currentExtraGainDb = 0f
            currentLimiterThresholdDb = DEFAULT_LIMITER_THRESHOLD_DB
            val sessionIds = bundles.keys.toList()
            for (sid in sessionIds) {
                releaseSessionLocked(sid)
            }
            bundles.clear()
            publishTelemetryLocked()
        }
    }

    private fun ensureDesiredSessionsAttachedLocked() {
        val desiredSessions = if (activeAppSessions.isNotEmpty()) {
            activeAppSessions.toList()
        } else {
            listOf(0)
        }
        val toRemove = bundles.keys.filter { it !in desiredSessions }
        toRemove.forEach { releaseSessionLocked(it) }
        desiredSessions.forEach { sid ->
            if (!bundles.containsKey(sid)) {
                attachBundleLocked(sid)
            }
        }
    }

    private fun attachBundleLocked(sessionId: Int) {
        val bundle = SessionFxBundle(sessionId)

        // CRITICAL: Never attach DynamicsProcessing to Global Mix sessionId == 0.
        // Attaching DynamicsProcessing to session 0 is deprecated in AOSP and stalls/mutes
        // AudioFlinger output on many Android 11-15 OEM HALs (Unisoc, MediaTek, Samsung, Pixel).
        // Use DynamicsProcessing only on explicit player sessions (sessionId > 0) when not in
        // compatibility mode; use the universal Equalizer + BassBoost chain on session 0.
        val allowDynamics = sessionId > 0 &&
            !targetCompatibilityMode &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            isDynamicsEffectAvailableInHal()

        if (allowDynamics && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            bundle.dynamics = createValidatedDynamicsProcessing(sessionId)
        }

        bundle.bassBoost = runCatching {
            createWithPriority { pri -> BassBoost(pri, sessionId) }
        }.getOrNull()

        // Attach LoudnessEnhancer ONLY on explicit player sessions (sessionId > 0), never on session 0,
        // so Android 14 global mixes never stall while compatible players gain massive mastering makeup volume.
        if (sessionId > 0 && !targetCompatibilityMode) {
            bundle.loudnessEnhancer = runCatching {
                LoudnessEnhancer(sessionId)
            }.getOrNull()
        }

        if (bundle.dynamics == null) {
            bundle.fallbackEqualizer = runCatching {
                createWithPriority { pri -> Equalizer(pri, sessionId) }
            }.getOrNull()
        }

        if (bundle.dynamics != null || bundle.bassBoost != null || bundle.fallbackEqualizer != null || bundle.loudnessEnhancer != null) {
            bundles[sessionId] = bundle
        }
    }

    private fun isDynamicsEffectAvailableInHal(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return runCatching {
            val effects = AudioEffect.queryEffects() ?: return@runCatching false
            effects.any { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }
        }.getOrDefault(false)
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun createValidatedDynamicsProcessing(sessionId: Int): DynamicsProcessing? {
        val initialBands = computePreEqBands(
            boost01 = 0f,
            centerHz = targetCenterHz,
            groundShakerMode = targetGroundShakerMode,
            deepBassMode = targetDeepBassMode,
            isBluetoothOutput = targetBluetoothSpeaker
        )
        val initialRelease = if (targetGroundShakerMode) GROUND_SHAKER_RELEASE_MS else LIMITER_RELEASE_MS

        val variants = intArrayOf(
            DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION
        )

        for (variant in variants) {
            for (usePostEq in booleanArrayOf(true, false)) {
                var candidate: DynamicsProcessing? = null
                val ok = runCatching {
                    val preEq = DynamicsProcessing.Eq(true, true, 4).apply {
                        for (idx in 0 until 4) {
                            setBand(idx, DynamicsProcessing.EqBand(true, initialBands[idx].cutoffHz, initialBands[idx].gainDb))
                        }
                    }
                    val postEq = if (usePostEq) {
                        DynamicsProcessing.Eq(true, true, 4).apply {
                            setBand(0, DynamicsProcessing.EqBand(true, 95f, 0f))
                            setBand(1, DynamicsProcessing.EqBand(true, 380f, 0f))
                            setBand(2, DynamicsProcessing.EqBand(true, 4800f, 0f))
                            setBand(3, DynamicsProcessing.EqBand(true, 20000f, 0f))
                        }
                    } else null
                    val limiter = DynamicsProcessing.Limiter(
                        true,
                        targetProtectionEnabled,
                        0,
                        LIMITER_ATTACK_MS,
                        initialRelease,
                        LIMITER_RATIO,
                        targetLimiterThresholdDb,
                        0f
                    )
                    val cfgBuilder = DynamicsProcessing.Config.Builder(
                        variant,
                        2,
                        true,
                        4,
                        false,
                        0,
                        usePostEq,
                        if (usePostEq) 4 else 0,
                        true
                    )
                        .setInputGainAllChannelsTo(0f)
                        .setPreEqAllChannelsTo(preEq)
                        .setLimiterAllChannelsTo(limiter)
                    if (postEq != null) {
                        cfgBuilder.setPostEqAllChannelsTo(postEq)
                    }
                    val cfg = cfgBuilder.build()

                    val dp = createWithPriority { pri -> DynamicsProcessing(pri, sessionId, cfg) }
                    candidate = dp
                    // Write all parameters before enabling so the HAL never processes uninitialized bands
                    dp.setInputGainAllChannelsTo(0f)
                    dp.setPreEqAllChannelsTo(preEq)
                    if (postEq != null) {
                        dp.setPostEqAllChannelsTo(postEq)
                    }
                    dp.setLimiterAllChannelsTo(limiter)
                    dp.enabled = true
                    // Verify HAL actually accepted and enabled the effect
                    dp.enabled && dp.hasControl()
                }.getOrDefault(false)

                if (ok && candidate != null) {
                    return candidate
                } else {
                    candidate?.let { dp ->
                        runCatching { dp.enabled = false }
                        runCatching { dp.release() }
                    }
                }
            }
        }
        return null
    }

    private fun applyParametersLocked(
        boost01: Float,
        centerHz: Float,
        extraGainDb: Float,
        limiterThresholdDb: Float
    ) {
        val gsMode = targetGroundShakerMode
        val deepMode = targetDeepBassMode
        val btSpeaker = targetBluetoothSpeaker
        val inputGainDb = computeInputGainDb(
            boost01 = boost01,
            extraVolumeGainDb = extraGainDb,
            groundShakerMode = gsMode,
            isBluetoothOutput = btSpeaker
        )
        val preEqBands = computePreEqBands(boost01, centerHz, gsMode, deepMode, isBluetoothOutput = btSpeaker)
        // Full BassBoost strength on Bluetooth speakers (no taper) so volume increases never thin out bass.
        val btBassTaper = 1.0f
        // Post-limiter makeup drives huge, room-filling volume on JBL-class Bluetooth speakers.
        val dpPostGainDb = if (btSpeaker) {
            (8.2f * boost01 + extraGainDb * 0.56f + if (gsMode) 2.2f else 0.8f).coerceIn(0f, 15.8f)
        } else {
            (6.8f * boost01 + extraGainDb * 0.62f + if (gsMode) 1.8f else 0f).coerceIn(0f, 13.5f)
        }
        val loudnessTargetMb = ((extraGainDb * 55f) + (boost01 * 280f) + if (gsMode) 220f else 0f)
            .roundToInt()
            .coerceIn(0, if (btSpeaker) 1400 else 1200)

        bundles.values.forEach { bundle ->
            val dp = bundle.dynamics
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dp != null) {
                val dpOk = runCatching {
                    if (bundle.lastInputGainDb.isNaN() || abs(inputGainDb - bundle.lastInputGainDb) >= 0.05f) {
                        dp.setInputGainAllChannelsTo(inputGainDb)
                        bundle.lastInputGainDb = inputGainDb
                    }

                    for (idx in 0 until 4) {
                        val spec = preEqBands[idx]
                        val prevCut = bundle.lastBandCutoffs[idx]
                        val prevGain = bundle.lastBandGains[idx]
                        if (prevCut.isNaN() || abs(spec.cutoffHz - prevCut) >= 1.5f ||
                            prevGain.isNaN() || abs(spec.gainDb - prevGain) >= 0.05f
                        ) {
                            dp.setPreEqBandAllChannelsTo(
                                idx,
                                DynamicsProcessing.EqBand(true, spec.cutoffHz, spec.gainDb)
                            )
                            bundle.lastBandCutoffs[idx] = spec.cutoffHz
                            bundle.lastBandGains[idx] = spec.gainDb
                        }
                    }

                    if (bundle.lastPostEqVocal != targetVocalClarityEnabled ||
                        bundle.lastPostEqGs != gsMode ||
                        bundle.lastPostEqDeep != deepMode ||
                        bundle.lastPostEqBtSpeaker != btSpeaker ||
                        bundle.lastPostEqBoost.isNaN() ||
                        abs(boost01 - bundle.lastPostEqBoost) >= 0.015f
                    ) {
                        runCatching {
                            val vScale = if (targetVocalClarityEnabled) boost01 else 0f
                            // On Bluetooth speakers, anchor Post-EQ sub bloom ultra-deep at 48 Hz,
                            // carve 280 Hz mud aggressively, and lift vocals + instruments clearly above the bass.
                            val postSubFreq = if (btSpeaker) 48f else 95f
                            val postSubDb = when {
                                btSpeaker && gsMode -> 7.0f * boost01
                                btSpeaker && deepMode -> 5.6f * boost01
                                btSpeaker -> 3.2f * boost01
                                gsMode -> 5.4f * boost01
                                deepMode -> 4.2f * boost01
                                else -> 2.4f * boost01
                            }
                            val mudFreq = if (btSpeaker) 280f else 380f
                            val mudCut = if (btSpeaker) -3.4f * vScale else -1.4f * vScale
                            val presenceFreq = if (btSpeaker) 3150f else 4800f
                            val presenceDb = if (btSpeaker) 6.0f * vScale else 3.3f * vScale
                            val airFreq = if (btSpeaker) 10800f else 20000f
                            val airDb = if (btSpeaker) 4.0f * vScale else 2.0f * vScale
                            dp.setPostEqBandAllChannelsTo(0, DynamicsProcessing.EqBand(true, postSubFreq, postSubDb))
                            dp.setPostEqBandAllChannelsTo(1, DynamicsProcessing.EqBand(true, mudFreq, mudCut))
                            dp.setPostEqBandAllChannelsTo(2, DynamicsProcessing.EqBand(true, presenceFreq, presenceDb))
                            dp.setPostEqBandAllChannelsTo(3, DynamicsProcessing.EqBand(true, airFreq, airDb))
                        }
                        bundle.lastPostEqVocal = targetVocalClarityEnabled
                        bundle.lastPostEqGs = gsMode
                        bundle.lastPostEqDeep = deepMode
                        bundle.lastPostEqBtSpeaker = btSpeaker
                        bundle.lastPostEqBoost = boost01
                    }

                    if (bundle.lastLimiterProtection != targetProtectionEnabled ||
                        lastLimiterGroundShaker != gsMode ||
                        bundle.lastLimiterThresholdDb.isNaN() ||
                        abs(limiterThresholdDb - bundle.lastLimiterThresholdDb) >= 0.1f ||
                        bundle.lastLimiterPostGainDb.isNaN() ||
                        abs(dpPostGainDb - bundle.lastLimiterPostGainDb) >= 0.12f
                    ) {
                        val limiter = DynamicsProcessing.Limiter(
                            true,
                            targetProtectionEnabled,
                            0,
                            LIMITER_ATTACK_MS,
                            if (gsMode) GROUND_SHAKER_RELEASE_MS else LIMITER_RELEASE_MS,
                            LIMITER_RATIO,
                            limiterThresholdDb,
                            dpPostGainDb
                        )
                        dp.setLimiterAllChannelsTo(limiter)
                        bundle.lastLimiterProtection = targetProtectionEnabled
                        bundle.lastLimiterThresholdDb = limiterThresholdDb
                        bundle.lastLimiterPostGainDb = dpPostGainDb
                        lastLimiterGroundShaker = gsMode
                    }

                    if (!bundle.lastDpEnabled) {
                        dp.enabled = true
                        bundle.lastDpEnabled = dp.enabled
                    }
                    dp.enabled
                }.getOrDefault(false)

                if (!dpOk && bundle.fallbackEqualizer == null) {
                    runCatching { dp.enabled = false }
                    runCatching { dp.release() }
                    bundle.dynamics = null
                    bundle.fallbackEqualizer = runCatching {
                        createWithPriority { pri -> Equalizer(pri, bundle.sessionId) }
                    }.getOrNull()
                }
            }

            // Hardware BassBoost — tapered cleanly on Bluetooth speakers & when DynamicsProcessing is active
            // so the exact same low-shelf is never double-boosted into SBC/speaker distortion.
            val bassStrength = computeEffectiveBassBoostStrength(
                boost01 = (boost01 * btBassTaper).coerceIn(0f, 1f),
                groundShakerMode = gsMode,
                deepBassMode = deepMode,
                isBluetoothOutput = targetBluetoothOutput,
                dynamicsActive = bundle.dynamics != null
            ).toInt()
            bundle.bassBoost?.let { bb ->
                runCatching {
                    val shouldEnable = bassStrength > 0
                    if (shouldEnable) {
                        if (!bundle.lastBassEnabled) {
                            bb.enabled = true
                            bundle.lastBassEnabled = bb.enabled
                        }
                        if (bb.strengthSupported &&
                            (bundle.lastBassStrength < 0 || abs(bassStrength - bundle.lastBassStrength) >= 6)
                        ) {
                            bb.setStrength(bassStrength.toShort())
                            bundle.lastBassStrength = bassStrength
                        }
                    } else if (bundle.lastBassEnabled) {
                        if (bb.strengthSupported && bundle.lastBassStrength != 0) {
                            bb.setStrength(0)
                            bundle.lastBassStrength = 0
                        }
                        bb.enabled = false
                        bundle.lastBassEnabled = false
                    }
                }
            }

            // Mastering LoudnessEnhancer (explicit player sessions > 0 only; never session 0)
            bundle.loudnessEnhancer?.let { le ->
                runCatching {
                    val shouldEnable = loudnessTargetMb > 0
                    if (shouldEnable) {
                        if (!bundle.lastLoudnessEnabled) {
                            le.enabled = true
                            bundle.lastLoudnessEnabled = le.enabled
                        }
                        if (bundle.lastLoudnessGainMb < 0 || abs(loudnessTargetMb - bundle.lastLoudnessGainMb) >= 20) {
                            le.setTargetGain(loudnessTargetMb)
                            bundle.lastLoudnessGainMb = loudnessTargetMb
                        }
                    } else if (bundle.lastLoudnessEnabled) {
                        le.setTargetGain(0)
                        le.enabled = false
                        bundle.lastLoudnessEnabled = false
                        bundle.lastLoudnessGainMb = 0
                    }
                }
            }

            // Equalizer + BassBoost Engine (session 0 safe global mix, compatibility mode, or pre-API 28 fallback)
            bundle.fallbackEqualizer?.let { eq ->
                runCatching {
                    val numBands = eq.numberOfBands.toInt()
                    val prevLevels = bundle.lastFallbackBandsMb ?: ShortArray(numBands) { Short.MIN_VALUE }
                        .also { bundle.lastFallbackBandsMb = it }
                    val levelRange = eq.bandLevelRange
                    val minMb = levelRange[0].toInt()
                    val maxMb = levelRange[1].toInt()
                    // Keep Band 0 (30..120 Hz) pinning full +15 dB for deep dominating sub-bass, cap Band 1
                    // (120..460 Hz) at 9.0 dB so upper-bass bloat stops masking singers, and lift mids/vocals/air
                    // so voices and instruments stay loud, clear, and separated over huge bass.
                    val cleanVolumeLiftDb = if (btSpeaker) {
                        (boost01 * 2.2f) + (extraGainDb * 0.22f) + (if (gsMode) 0.4f else 0f)
                    } else {
                        (boost01 * 2.2f) + (extraGainDb * 0.45f) + (if (gsMode) 0.6f else 0f)
                    }
                    val maxBassBandDb = 15.0f
                    val maxUpperBassBandDb = if (btSpeaker) 9.0f else 15.0f
                    val maxMidBandDb = if (btSpeaker) 9.6f else 12.5f
                    val maxVocalAirDb = if (btSpeaker) 11.6f else 12.5f

                    for (b in 0 until numBands) {
                        val rangeHz = eq.getBandFreqRange(b.toShort())
                        val bandMinHz = rangeHz[0] / 1000f
                        val bandMaxHz = rangeHz[1] / 1000f
                        val bassDb = computeFallbackBandGainDb(
                            bandMinHz = bandMinHz,
                            bandMaxHz = bandMaxHz,
                            boost01 = boost01,
                            centerHz = centerHz,
                            groundShakerMode = gsMode,
                            deepBassMode = deepMode,
                            isBluetoothOutput = btSpeaker
                        )
                        val vocalDeltaDb = computeFallbackVocalLiftDb(
                            bandMinHz = bandMinHz,
                            bandMaxHz = bandMaxHz,
                            boost01 = boost01,
                            vocalClarityEnabled = targetVocalClarityEnabled,
                            isBluetoothOutput = btSpeaker
                        )
                        val eqDb = if (targetUserEqEnabled) {
                            sampleUserEqForBand(bandMinHz, bandMaxHz)
                        } else 0f
                        val extraScale = if (btSpeaker) (if (bandMinHz >= 100f) 0.22f else 0.45f) else 0.55f
                        val isVocalOrAir = bandMinHz >= 1600f
                        val isUpperBass = bandMinHz >= 100f && bandMinHz < 420f
                        val totalDb = if (bassDb > 1.0f) {
                            val cap = if (isUpperBass) maxUpperBassBandDb else maxBassBandDb
                            (bassDb + vocalDeltaDb + eqDb + (extraGainDb * extraScale)).coerceIn(-6.0f, cap)
                        } else if (isVocalOrAir) {
                            (bassDb + vocalDeltaDb + eqDb + cleanVolumeLiftDb).coerceIn(-6.0f, maxVocalAirDb)
                        } else {
                            (bassDb + vocalDeltaDb + eqDb + cleanVolumeLiftDb).coerceIn(-6.0f, maxMidBandDb)
                        }
                        val mb = (totalDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                        if (prevLevels[b] == Short.MIN_VALUE || abs(mb - prevLevels[b]) >= 20) {
                            eq.setBandLevel(b.toShort(), mb)
                            prevLevels[b] = mb
                        }
                    }
                    if (!bundle.lastFallbackEnabled) {
                        eq.enabled = true
                        bundle.lastFallbackEnabled = eq.enabled
                    }
                }
            }

            // Standalone optional user graphic EQ (OFF by default; only attached if user enables Equalizer)
            if (bundle.fallbackEqualizer == null) {
                if (targetUserEqEnabled) {
                    if (bundle.userEqualizer == null) {
                        bundle.userEqualizer = runCatching {
                            createWithPriority { pri -> Equalizer(pri, bundle.sessionId) }
                        }.getOrNull()
                    }
                    bundle.userEqualizer?.let { eq ->
                        runCatching {
                            if (!bundle.lastUserEqEnabled) {
                                eq.enabled = true
                                bundle.lastUserEqEnabled = true
                            }
                            val numBands = eq.numberOfBands.toInt()
                            val prevLevels = bundle.lastUserEqBandsMb ?: ShortArray(numBands) { Short.MIN_VALUE }
                                .also { bundle.lastUserEqBandsMb = it }
                            val levelRange = eq.bandLevelRange
                            val minMb = levelRange[0].toInt()
                            val maxMb = levelRange[1].toInt()
                            for (b in 0 until numBands) {
                                val rangeHz = eq.getBandFreqRange(b.toShort())
                                val bandMinHz = rangeHz[0] / 1000f
                                val bandMaxHz = rangeHz[1] / 1000f
                                val eqDb = sampleUserEqForBand(bandMinHz, bandMaxHz)
                                val mb = (eqDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                                if (prevLevels[b] == Short.MIN_VALUE || abs(mb - prevLevels[b]) >= 20) {
                                    eq.setBandLevel(b.toShort(), mb)
                                    prevLevels[b] = mb
                                }
                            }
                        }
                    }
                } else {
                    bundle.userEqualizer?.let { eq ->
                        runCatching {
                            eq.enabled = false
                            eq.release()
                        }
                        bundle.userEqualizer = null
                        bundle.lastUserEqEnabled = false
                        bundle.lastUserEqBandsMb = null
                    }
                }
            }
        }
    }

    private fun sampleUserEqForBand(bandMinHz: Float, bandMaxHz: Float): Float {
        if (targetUserEqFreqsHz.isEmpty() || targetUserEqGainsDb.isEmpty()) return 0f
        val center = kotlin.math.sqrt(bandMinHz.coerceAtLeast(20f) * bandMaxHz.coerceAtLeast(21f))
        var bestIdx = 0
        var minDist = Float.MAX_VALUE
        for (i in targetUserEqFreqsHz.indices) {
            val d = abs(ln(center.toDouble() / targetUserEqFreqsHz[i].coerceAtLeast(20f).toDouble())).toFloat()
            if (d < minDist) {
                minDist = d
                bestIdx = i
            }
        }
        return targetUserEqGainsDb.getOrElse(bestIdx) { 0f }
    }

    private fun releaseSessionLocked(sessionId: Int) {
        val bundle = bundles.remove(sessionId) ?: return
        bundle.bassBoost?.let { bb ->
            runCatching { if (bb.strengthSupported) bb.setStrength(0) }
            runCatching { bb.enabled = false }
            runCatching { bb.release() }
        }
        bundle.loudnessEnhancer?.let { le ->
            runCatching { le.setTargetGain(0) }
            runCatching { le.enabled = false }
            runCatching { le.release() }
        }
        bundle.fallbackEqualizer?.let { eq ->
            runCatching { eq.enabled = false }
            runCatching { eq.release() }
        }
        bundle.userEqualizer?.let { eq ->
            runCatching { eq.enabled = false }
            runCatching { eq.release() }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            bundle.dynamics?.let { dp ->
                runCatching { dp.setInputGainAllChannelsTo(0f) }
                runCatching { dp.enabled = false }
                runCatching { dp.release() }
            }
        }
    }

    private fun publishTelemetryLocked() {
        val attachedIds = bundles.keys.toList()
        val hasDp = bundles.values.any { it.dynamics != null }
        val hasFallbackEq = bundles.values.any { it.fallbackEqualizer != null }
        val boost = if (targetEnabled) currentBoost01 else 0f
        val gsMode = targetEnabled && targetGroundShakerMode
        val deepMode = targetEnabled && targetDeepBassMode
        val inputGain = if (targetEnabled) {
            computeInputGainDb(boost, currentExtraGainDb, gsMode, isBluetoothOutput = targetBluetoothSpeaker)
        } else 0f
        val preBass = if (targetEnabled) {
            when {
                targetBluetoothSpeaker && gsMode -> 21.5f * boost
                targetBluetoothSpeaker && deepMode -> 19.5f * boost
                targetBluetoothSpeaker -> 13.0f * boost
                gsMode -> 18.5f * boost
                deepMode -> 16.5f * boost
                else -> 9.0f * boost
            }
        } else 0f
        val bbStrength = if (targetEnabled) {
            computeEffectiveBassBoostStrength(
                boost01 = boost,
                groundShakerMode = gsMode,
                deepBassMode = deepMode,
                isBluetoothOutput = targetBluetoothOutput,
                dynamicsActive = hasDp
            ).toInt()
        } else 0

        _telemetry.value = EngineTelemetry(
            attachedSessions = attachedIds,
            usingSessionZeroFallback = attachedIds.contains(0) && activeAppSessions.isEmpty(),
            usingDynamicsProcessing = hasDp,
            usingFallbackEqualizer = hasFallbackEq,
            appliedInputGainDb = inputGain,
            appliedPreEqBassDb = preBass,
            appliedBassBoostStrength = bbStrength,
            bluetoothOptimized = targetEnabled && targetBluetoothSpeaker,
            isActive = targetEnabled && bundles.isNotEmpty()
        )
    }

    private inline fun <T> createWithPriority(factory: (Int) -> T): T {
        return try {
            factory(10000)
        } catch (_: Throwable) {
            try {
                factory(100)
            } catch (_: Throwable) {
                factory(0)
            }
        }
    }
}
