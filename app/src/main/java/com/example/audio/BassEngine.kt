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
 * paired with smooth LoudnessEnhancer gain staging for real 100%-200% Volume Booster lift
 * and a continuous glitch-free ~64 ms parameter smoother (cached HAL writes).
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
        val appliedLoudnessGainMb: Int = 0,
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
        var fallbackEqualizer: Equalizer? = null,
        var userEqualizer: Equalizer? = null,
        var loudnessEnhancer: LoudnessEnhancer? = null,
        // Cached HAL state so continuous interpolation never spams redundant HAL resets
        var lastDpEnabled: Boolean = false,
        var lastInputGainDb: Float = Float.NaN,
        var lastBandCutoffs: FloatArray = FloatArray(4) { Float.NaN },
        var lastBandGains: FloatArray = FloatArray(4) { Float.NaN },
        var lastLimiterProtection: Boolean? = null,
        var lastLimiterThresholdDb: Float = Float.NaN,
        var lastLimiterPostGainDb: Float = Float.NaN,
        var lastBassEnabled: Boolean = false,
        var lastBassStrength: Int = -1,
        var lastFallbackEnabled: Boolean = false,
        var lastFallbackBandsMb: ShortArray? = null,
        var lastUserEqEnabled: Boolean = false,
        var lastUserEqBandsMb: ShortArray? = null,
        var lastLoudnessEnabled: Boolean = false,
        var lastLoudnessGainMb: Int = -1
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
    private var currentLoudnessMb = 0f
    private var currentLimiterThresholdDb = DEFAULT_LIMITER_THRESHOLD_DB

    // Target state
    private var targetEnabled = false
    private var targetBoost01 = 0f
    private var targetCenterHz = 70f
    private var targetExtraGainDb = 0f
    private var targetVolumeBoosterPercent = 100
    private var targetEnhancedGainDb = 0f
    private var targetLoudnessMb = 0
    private var targetBluetoothOutput = false
    private var targetGroundShakerMode = false
    private var targetDeepProfileBoost = false
    private var targetProtectionEnabled = true
    private var targetLimiterThresholdDb = DEFAULT_LIMITER_THRESHOLD_DB
    private var targetCompatibilityMode = false
    private var targetUserEqEnabled = false
    private var targetUserEqFreqsHz = FloatArray(0)
    private var targetUserEqGainsDb = FloatArray(0)

    private var lastLimiterGroundShaker: Boolean? = null

    companion object {
        const val RAMP_DURATION_MS = 64L
        const val RAMP_STEPS = 8
        const val INTERPOLATION_TICK_MS = 8L
        const val MAX_BASS_BOOST_STRENGTH = 600
        const val MAX_EFFECTIVE_BASS_BOOST_STRENGTH = 1000
        const val MAX_LOUDNESS_GAIN_MB = 1800
        const val MAX_BT_LOUDNESS_GAIN_MB = 1550
        const val VOCAL_CLEARANCE_HZ = 350f
        const val HIGH_SHELF_HOLD_HZ = 20000f
        const val DEFAULT_LIMITER_THRESHOLD_DB = -2.0f
        const val LIMITER_ATTACK_MS = 1.0f
        const val LIMITER_RELEASE_MS = 80.0f
        const val GROUND_SHAKER_RELEASE_MS = 115.0f
        const val LIMITER_RATIO = 10.0f

        /**
         * Headroom applied first before boosting low frequencies.
         * Keeps Bluetooth A2DP encoders safe from positive pre-clipping even when volume booster is high.
         */
        fun computeInputGainDb(
            boost01: Float,
            extraVolumeGainDb: Float = 0f,
            groundShakerMode: Boolean = false,
            deepProfileBoost: Boolean = false
        ): Float {
            val b = boost01.coerceIn(0f, 1f)
            val baseHeadroom = when {
                groundShakerMode -> -(13.2f * b * 0.62f)
                deepProfileBoost -> -(11.4f * b * 0.6f)
                else -> -(9.0f * b * 0.6f)
            }
            if (extraVolumeGainDb <= 0f) {
                return baseHeadroom.coerceIn(-12.0f, 0f)
            }
            return (baseHeadroom + extraVolumeGainDb * 0.55f).coerceIn(-12.0f, 3.8f)
        }

        /**
         * Computes the 4 Pre-EQ bands in exact order:
         * Standard spec: centerHz (+9*b), centerHz*2.2 (+4.5*b), 350 Hz (-1.5*b), 20000 Hz (0 dB).
         * Deep profile: deeper anchor (<= 54 Hz), +13.5*b main / +7.5*b shoulder / -2.2*b vocal clearance.
         * Ground Shaker: deep sub anchor (32..42 Hz), +16.5*b main / +10.5*b shoulder / -3.2*b vocal clearance.
         * Ensures strictly ascending frequencies for DynamicsProcessing.
         */
        fun computePreEqBands(
            boost01: Float,
            centerHz: Float,
            groundShakerMode: Boolean = false,
            deepProfileBoost: Boolean = false
        ): List<PreEqBandSpec> {
            val b = boost01.coerceIn(0f, 1f)
            val c = when {
                groundShakerMode -> minOf(centerHz, 42f).coerceIn(32f, 42f)
                deepProfileBoost -> minOf(centerHz, 54f).coerceIn(36f, 54f)
                else -> centerHz.coerceIn(20f, 18000f)
            }
            val band0Gain = when {
                groundShakerMode -> 16.5f * b
                deepProfileBoost -> 13.5f * b
                else -> 9.0f * b
            }
            val band1Freq = when {
                groundShakerMode -> (c * 1.9f).coerceIn(c + 10f, 19500f)
                deepProfileBoost -> (c * 2.0f).coerceIn(c + 10f, 19500f)
                else -> (c * 2.2f).coerceIn(c + 10f, 19500f)
            }
            val band1Gain = when {
                groundShakerMode -> 10.5f * b
                deepProfileBoost -> 7.5f * b
                else -> band0Gain * 0.5f
            }
            val band2Gain = when {
                groundShakerMode -> -3.2f * b
                deepProfileBoost -> -2.2f * b
                else -> -1.5f * b
            }

            val raw = listOf(
                PreEqBandSpec(c, band0Gain),
                PreEqBandSpec(band1Freq, band1Gain),
                PreEqBandSpec(VOCAL_CLEARANCE_HZ, band2Gain),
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

        /** Baseline BassBoost spec strength capped strictly at 600. */
        fun computeBassBoostStrength(boost01: Float): Short {
            val b = boost01.coerceIn(0f, 1f)
            return (MAX_BASS_BOOST_STRENGTH * b).roundToInt().coerceIn(0, MAX_BASS_BOOST_STRENGTH).toShort()
        }

        /**
         * Effective hardware BassBoost strength (0..1000).
         * Standard stays gentle (<= 650), Deep profiles reach 900, and Ground Shaker drives up to 1000
         * (keeping a strong >= 950 ceiling on Bluetooth so heavy sub-bass stays audible without fuzz).
         */
        fun computeEffectiveBassBoostStrength(
            boost01: Float,
            groundShakerMode: Boolean = false,
            deepProfileBoost: Boolean = false,
            volumeBoosterPercent: Int = 100,
            isBluetoothOutput: Boolean = false
        ): Short {
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0
            val baseCap = when {
                groundShakerMode -> MAX_EFFECTIVE_BASS_BOOST_STRENGTH.toFloat()
                deepProfileBoost -> 900f
                else -> 650f
            }
            val boostBonus = ((volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * 0.08f * baseCap
            val effectiveCap = when {
                isBluetoothOutput && volumeBoosterPercent > 150 && groundShakerMode -> 950f
                isBluetoothOutput && volumeBoosterPercent > 160 && deepProfileBoost -> 860f
                else -> baseCap
            }
            return ((baseCap * b) + boostBonus).roundToInt()
                .coerceIn(0, effectiveCap.roundToInt())
                .coerceIn(0, MAX_EFFECTIVE_BASS_BOOST_STRENGTH)
                .toShort()
        }

        /**
         * Target LoudnessEnhancer gain in millibels (mB, 100 mB = 1 dB) for unmistakable Volume Booster lift.
         * 100% -> 0 mB, 150% -> +750 mB (+7.5 dB), 200% -> +1500 mB (+15 dB), plus enhanced gain & Ground Shaker weight.
         */
        fun computeLoudnessTargetGainMb(
            volumeBoosterPercent: Int,
            enhancedGainDb: Float,
            boost01: Float,
            groundShakerMode: Boolean = false,
            isBluetoothOutput: Boolean = false
        ): Int {
            val boosterOverdriveMb = ((volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * 1500f
            val enhancedMb = enhancedGainDb.coerceAtLeast(0f) * 45f
            val groundShakerBonusMb = if (groundShakerMode) 220f * boost01.coerceIn(0f, 1f) else 0f
            val cap = if (isBluetoothOutput) MAX_BT_LOUDNESS_GAIN_MB else MAX_LOUDNESS_GAIN_MB
            return (boosterOverdriveMb + enhancedMb + groundShakerBonusMb)
                .roundToInt()
                .coerceIn(0, cap)
        }

        /**
         * Maps any hardware Equalizer band [bandMinHz, bandMaxHz] (from getBandFreqRange)
         * smoothly onto the BassEngine target curve without hardcoding band indexes.
         */
        fun computeFallbackBandGainDb(
            bandMinHz: Float,
            bandMaxHz: Float,
            boost01: Float,
            centerHz: Float,
            groundShakerMode: Boolean = false,
            deepProfileBoost: Boolean = false
        ): Float {
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0f

            val safeMin = bandMinHz.coerceAtLeast(20f)
            val safeMax = bandMaxHz.coerceAtLeast(safeMin + 1f)
            val bandCenter = kotlin.math.sqrt(safeMin * safeMax)

            val effCenter = when {
                groundShakerMode -> minOf(centerHz, 42f).coerceAtLeast(32f)
                deepProfileBoost -> minOf(centerHz, 54f).coerceAtLeast(36f)
                else -> centerHz
            }
            val mainGain = when {
                groundShakerMode -> 16.5f * b
                deepProfileBoost -> 13.5f * b
                else -> 9.0f * b
            }
            val shoulderMul = when {
                groundShakerMode -> 1.9f
                deepProfileBoost -> 2.0f
                else -> 2.2f
            }
            val shoulderHz = (effCenter * shoulderMul).coerceIn(effCenter + 10f, 19500f)
            val shoulderGain = when {
                groundShakerMode -> 10.5f * b
                deepProfileBoost -> 7.5f * b
                else -> mainGain * 0.5f
            }
            val vocalDipGain = when {
                groundShakerMode -> -3.2f * b
                deepProfileBoost -> -2.2f * b
                else -> -1.5f * b
            }
            val upperClamp = when {
                groundShakerMode -> 15.5f
                deepProfileBoost -> 14.0f
                else -> 12.0f
            }

            fun proximity(targetHz: Float, widthOctaves: Float): Float {
                if (targetHz in safeMin..safeMax) return 1.0f
                val distOctaves = abs(ln(bandCenter.toDouble() / targetHz.toDouble()) / ln(2.0)).toFloat()
                return (1.0f - (distOctaves / widthOctaves)).coerceIn(0f, 1f)
            }

            val mainContrib = mainGain * proximity(effCenter, 0.95f)
            val shoulderContrib = shoulderGain * proximity(shoulderHz, 0.95f)
            val dipContrib = vocalDipGain * proximity(VOCAL_CLEARANCE_HZ, 0.75f)

            return (mainContrib + shoulderContrib + dipContrib).coerceIn(-6.0f, upperClamp)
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
                    currentLoudnessMb = 0f
                    applyParametersLocked(0f, currentCenterHz, 0f, 0f, currentLimiterThresholdDb)
                    startInterpolatorIfNeededLocked()
                } else if (bundles.isNotEmpty()) {
                    applyParametersLocked(
                        currentBoost01,
                        currentCenterHz,
                        currentExtraGainDb,
                        currentLoudnessMb,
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
                    currentLoudnessMb,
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
        deepProfileBoost: Boolean = false,
        volumeBoosterPercent: Int = 100,
        enhancedGainDb: Float = 0f
    ) {
        if (!enabled) {
            disableAndReleaseAll()
            return
        }

        val clampedBoost = boost01.coerceIn(0f, 1f)
        val clampedCenter = centerHz.coerceIn(20f, 18000f)
        val clampedExtra = extraVolumeGainDb.coerceIn(0f, 18.0f)
        val clampedBoosterPct = volumeBoosterPercent.coerceIn(0, 200)
        val clampedEnhancedDb = enhancedGainDb.coerceIn(0f, 18.0f)
        val computedLoudnessMb = computeLoudnessTargetGainMb(
            volumeBoosterPercent = clampedBoosterPct,
            enhancedGainDb = clampedEnhancedDb,
            boost01 = clampedBoost,
            groundShakerMode = groundShakerMode,
            isBluetoothOutput = isBluetoothOutput
        )
        val btSafetyMargin = if (isBluetoothOutput && (clampedExtra > 1.0f || clampedBoost > 0.72f || groundShakerMode)) {
            ((clampedExtra / 14.0f) * 0.9f + (clampedBoost * 0.5f) + (if (groundShakerMode) 0.35f else 0f))
                .coerceIn(0f, 1.6f)
        } else 0f
        val effectiveThreshold = (minOf(DEFAULT_LIMITER_THRESHOLD_DB, limiterThresholdDb) - btSafetyMargin)
            .coerceIn(-6.0f, -0.5f)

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
            targetVolumeBoosterPercent = clampedBoosterPct
            targetEnhancedGainDb = clampedEnhancedDb
            targetLoudnessMb = computedLoudnessMb
            targetBluetoothOutput = isBluetoothOutput
            targetGroundShakerMode = groundShakerMode
            targetDeepProfileBoost = deepProfileBoost
            targetProtectionEnabled = protectionEnabled
            targetLimiterThresholdDb = effectiveThreshold
            targetCompatibilityMode = compatibilityEqualizerMode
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
                currentLoudnessMb = computedLoudnessMb.toFloat()
                currentLimiterThresholdDb = effectiveThreshold
                applyParametersLocked(
                    currentBoost01,
                    currentCenterHz,
                    currentExtraGainDb,
                    currentLoudnessMb,
                    currentLimiterThresholdDb
                )
                publishTelemetryLocked()
                return
            }

            if (wasInactive) {
                currentBoost01 = 0f
                currentExtraGainDb = 0f
                currentLoudnessMb = 0f
                currentCenterHz = clampedCenter
                currentLimiterThresholdDb = effectiveThreshold
                applyParametersLocked(0f, currentCenterHz, 0f, 0f, currentLimiterThresholdDb)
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
                        val loudDiff = targetLoudnessMb.toFloat() - currentLoudnessMb
                        val lDiff = targetLimiterThresholdDb - currentLimiterThresholdDb

                        if (abs(bDiff) < 0.004f &&
                            abs(cDiff) < 0.8f &&
                            abs(eDiff) < 0.04f &&
                            abs(loudDiff) < 8f &&
                            abs(lDiff) < 0.04f
                        ) {
                            currentBoost01 = targetBoost01
                            currentCenterHz = targetCenterHz
                            currentExtraGainDb = targetExtraGainDb
                            currentLoudnessMb = targetLoudnessMb.toFloat()
                            currentLimiterThresholdDb = targetLimiterThresholdDb
                            done = true
                        } else {
                            // Exponential ~64ms smooth glide without ever stepping or resetting mid-drag
                            val alpha = 0.24f
                            currentBoost01 += bDiff * alpha
                            currentCenterHz += cDiff * alpha
                            currentExtraGainDb += eDiff * alpha
                            currentLoudnessMb += loudDiff * alpha
                            currentLimiterThresholdDb += lDiff * alpha
                        }
                        applyParametersLocked(
                            currentBoost01,
                            currentCenterHz,
                            currentExtraGainDb,
                            currentLoudnessMb,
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
            targetLoudnessMb = 0
            targetVolumeBoosterPercent = 100
            targetEnhancedGainDb = 0f
            currentBoost01 = 0f
            currentExtraGainDb = 0f
            currentLoudnessMb = 0f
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

        if (bundle.dynamics == null) {
            bundle.fallbackEqualizer = runCatching {
                createWithPriority { pri -> Equalizer(pri, sessionId) }
            }.getOrNull()
        }

        if (bundle.dynamics != null || bundle.bassBoost != null || bundle.fallbackEqualizer != null) {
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
        val initialBands = computePreEqBands(0f, targetCenterHz, targetGroundShakerMode, targetDeepProfileBoost)
        val initialRelease = if (targetGroundShakerMode) GROUND_SHAKER_RELEASE_MS else LIMITER_RELEASE_MS

        val variants = intArrayOf(
            DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION
        )

        for (variant in variants) {
            var candidate: DynamicsProcessing? = null
            val ok = runCatching {
                val preEq = DynamicsProcessing.Eq(true, true, 4).apply {
                    for (idx in 0 until 4) {
                        setBand(idx, DynamicsProcessing.EqBand(true, initialBands[idx].cutoffHz, initialBands[idx].gainDb))
                    }
                }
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
                val cfg = DynamicsProcessing.Config.Builder(
                    variant,
                    2,
                    true,
                    4,
                    false,
                    0,
                    false,
                    0,
                    true
                )
                    .setInputGainAllChannelsTo(0f)
                    .setPreEqAllChannelsTo(preEq)
                    .setLimiterAllChannelsTo(limiter)
                    .build()

                val dp = createWithPriority { pri -> DynamicsProcessing(pri, sessionId, cfg) }
                candidate = dp
                // Write all parameters before enabling so the HAL never processes uninitialized bands
                dp.setInputGainAllChannelsTo(0f)
                dp.setPreEqAllChannelsTo(preEq)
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
        return null
    }

    private fun applyParametersLocked(
        boost01: Float,
        centerHz: Float,
        extraGainDb: Float,
        loudnessMbFloat: Float,
        limiterThresholdDb: Float
    ) {
        val gsMode = targetGroundShakerMode
        val deepMode = targetDeepProfileBoost
        val loudnessMb = loudnessMbFloat.roundToInt().coerceIn(0, MAX_LOUDNESS_GAIN_MB)
        val inputGainDb = computeInputGainDb(
            boost01 = boost01,
            extraVolumeGainDb = 0f,
            groundShakerMode = gsMode,
            deepProfileBoost = deepMode
        )
        val preEqBands = computePreEqBands(boost01, centerHz, gsMode, deepMode)
        val bassStrength = computeEffectiveBassBoostStrength(
            boost01 = boost01,
            groundShakerMode = gsMode,
            deepProfileBoost = deepMode,
            volumeBoosterPercent = targetVolumeBoosterPercent,
            isBluetoothOutput = targetBluetoothOutput
        ).toInt()

        bundles.values.forEach { bundle ->
            // Manage LoudnessEnhancer smoothly for real unmistakable Volume Booster lift on session 0 & app sessions
            val leActive: Boolean = if (loudnessMb > 0) {
                if (bundle.loudnessEnhancer == null) {
                    bundle.loudnessEnhancer = runCatching {
                        LoudnessEnhancer(bundle.sessionId)
                    }.getOrNull()
                }
                val le = bundle.loudnessEnhancer
                if (le != null) {
                    runCatching {
                        if (bundle.lastLoudnessGainMb < 0 || abs(loudnessMb - bundle.lastLoudnessGainMb) >= 18) {
                            le.setTargetGain(loudnessMb)
                            bundle.lastLoudnessGainMb = loudnessMb
                        }
                        if (!bundle.lastLoudnessEnabled) {
                            le.enabled = true
                            bundle.lastLoudnessEnabled = le.enabled
                        }
                        le.enabled
                    }.getOrDefault(false)
                } else false
            } else {
                bundle.loudnessEnhancer?.let { le ->
                    runCatching {
                        if (bundle.lastLoudnessGainMb != 0) le.setTargetGain(0)
                        le.enabled = false
                        le.release()
                    }
                    bundle.loudnessEnhancer = null
                    bundle.lastLoudnessEnabled = false
                    bundle.lastLoudnessGainMb = -1
                }
                false
            }

            // Use DynamicsProcessing post-limiter makeup boost only if LoudnessEnhancer is unavailable
            val dpPostGainDb = if (!leActive && loudnessMb > 0) {
                (loudnessMb / 100f).coerceIn(0f, 12.0f)
            } else 0f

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

                    if (bundle.lastLimiterProtection != targetProtectionEnabled ||
                        lastLimiterGroundShaker != gsMode ||
                        bundle.lastLimiterThresholdDb.isNaN() ||
                        abs(limiterThresholdDb - bundle.lastLimiterThresholdDb) >= 0.1f ||
                        bundle.lastLimiterPostGainDb.isNaN() ||
                        abs(dpPostGainDb - bundle.lastLimiterPostGainDb) >= 0.15f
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

            // Hardware BassBoost (up to 1000 in Ground Shaker, 900 in Deep, 650 standard), debounced to prevent clicks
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

            // Equalizer + BassBoost Engine (session 0 safe global mix, compatibility mode, or pre-API 28 fallback)
            bundle.fallbackEqualizer?.let { eq ->
                runCatching {
                    val numBands = eq.numberOfBands.toInt()
                    val prevLevels = bundle.lastFallbackBandsMb ?: ShortArray(numBands) { Short.MIN_VALUE }
                        .also { bundle.lastFallbackBandsMb = it }
                    val levelRange = eq.bandLevelRange
                    val minMb = levelRange[0].toInt()
                    val maxMb = levelRange[1].toInt()
                    // Never cancel out real bass or LoudnessEnhancer Volume Booster with flat negative EQ cut
                    val eqVolumeFallbackDb = if (!leActive) extraGainDb * 0.55f else 0f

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
                            deepProfileBoost = deepMode
                        )
                        val eqDb = if (targetUserEqEnabled) {
                            sampleUserEqForBand(bandMinHz, bandMaxHz)
                        } else 0f
                        val gentleNonBassHeadroom = if (!leActive && bassDb <= 1.0f && eqVolumeFallbackDb <= 0.1f) {
                            -(boost01 * 1.2f)
                        } else 0f
                        val totalDb = bassDb + eqDb + eqVolumeFallbackDb + gentleNonBassHeadroom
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
        bundle.loudnessEnhancer?.let { le ->
            runCatching { le.setTargetGain(0) }
            runCatching { le.enabled = false }
            runCatching { le.release() }
        }
        bundle.bassBoost?.let { bb ->
            runCatching { if (bb.strengthSupported) bb.setStrength(0) }
            runCatching { bb.enabled = false }
            runCatching { bb.release() }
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
        val deepMode = targetEnabled && targetDeepProfileBoost
        val inputGain = if (targetEnabled) {
            computeInputGainDb(boost, 0f, gsMode, deepMode)
        } else 0f
        val preBass = if (targetEnabled) {
            when {
                gsMode -> 16.5f * boost
                deepMode -> 13.5f * boost
                else -> 9.0f * boost
            }
        } else 0f
        val bbStrength = if (targetEnabled) {
            computeEffectiveBassBoostStrength(
                boost01 = boost,
                groundShakerMode = gsMode,
                deepProfileBoost = deepMode,
                volumeBoosterPercent = targetVolumeBoosterPercent,
                isBluetoothOutput = targetBluetoothOutput
            ).toInt()
        } else 0
        val loudnessMb = if (targetEnabled) currentLoudnessMb.roundToInt().coerceAtLeast(0) else 0

        _telemetry.value = EngineTelemetry(
            attachedSessions = attachedIds,
            usingSessionZeroFallback = attachedIds.contains(0) && activeAppSessions.isEmpty(),
            usingDynamicsProcessing = hasDp,
            usingFallbackEqualizer = hasFallbackEq,
            appliedInputGainDb = inputGain,
            appliedPreEqBassDb = preBass,
            appliedBassBoostStrength = bbStrength,
            appliedLoudnessGainMb = loudnessMb,
            isActive = targetEnabled && bundles.isNotEmpty()
        )
    }

    private inline fun <T> createWithPriority(factory: (Int) -> T): T {
        return try {
            factory(100)
        } catch (_: Throwable) {
            factory(0)
        }
    }
}
