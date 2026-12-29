package com.example.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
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
        val usingWooferCore: Boolean = false,
        val usingMultiBandCompressor: Boolean = false,
        val usingVirtualizer: Boolean = false,
        val appliedVirtualizerStrength: Int = 0,
        val isActive: Boolean = false
    )

    data class PreEqBandSpec(
        val cutoffHz: Float,
        val gainDb: Float
    )

    data class MbcBandSpec(
        val cutoffHz: Float,
        val attackMs: Float,
        val releaseMs: Float,
        val ratio: Float,
        val thresholdDb: Float,
        val kneeWidthDb: Float,
        val preGainDb: Float,
        val postGainDb: Float
    )

    private data class SessionFxBundle(
        val sessionId: Int,
        var dynamics: DynamicsProcessing? = null,
        var bassBoost: BassBoost? = null,
        var virtualizer: Virtualizer? = null,
        var loudnessEnhancer: LoudnessEnhancer? = null,
        var fallbackEqualizer: Equalizer? = null,
        var userEqualizer: Equalizer? = null,
        // Cached HAL state so continuous interpolation never spams redundant HAL resets
        var eqBandCount: Int = 8,
        var postEqEnabledInHal: Boolean = true,
        var lastDpEnabled: Boolean = false,
        var lastInputGainDb: Float = Float.NaN,
        var lastBandCutoffs: FloatArray = FloatArray(8) { Float.NaN },
        var lastBandGains: FloatArray = FloatArray(8) { Float.NaN },
        var lastLimiterProtection: Boolean? = null,
        var lastLimiterThresholdDb: Float = Float.NaN,
        var lastLimiterPostGainDb: Float = Float.NaN,
        var lastPostBandCutoffs: FloatArray = FloatArray(8) { Float.NaN },
        var lastPostBandGains: FloatArray = FloatArray(8) { Float.NaN },
        var mbcEnabledInHal: Boolean = false,
        var lastMbcWoofer: Boolean? = null,
        var lastMbcProj: Int = -1,
        var lastMbcGs: Boolean? = null,
        var lastMbcBoost: Float = Float.NaN,
        var lastBassEnabled: Boolean = false,
        var lastBassStrength: Int = -1,
        var lastVirtualizerEnabled: Boolean = false,
        var lastVirtualizerStrength: Int = -1,
        var lastLoudnessEnabled: Boolean = false,
        var lastLoudnessGainMb: Int = -1,
        var lastFallbackEnabled: Boolean = false,
        var lastFallbackBandsMb: ShortArray? = null,
        var fallbackBandCount: Int = 0,
        var fallbackMinMb: Int = -1500,
        var fallbackMaxMb: Int = 1500,
        var fallbackBandMinsHz: FloatArray = FloatArray(0),
        var fallbackBandMaxsHz: FloatArray = FloatArray(0),
        var lastUserEqEnabled: Boolean = false,
        var lastUserEqBandsMb: ShortArray? = null,
        var userEqBandCount: Int = 0,
        var userEqMinMb: Int = -1500,
        var userEqMaxMb: Int = 1500,
        var userEqBandMinsHz: FloatArray = FloatArray(0),
        var userEqBandMaxsHz: FloatArray = FloatArray(0)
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
    private var targetWooferCoreEnabled = false
    private var targetWooferProjectionPercent = 85
    private var targetUserEqEnabled = false
    private var targetUserEqFreqsHz = FloatArray(0)
    private var targetUserEqGainsDb = FloatArray(0)

    private var lastLimiterGroundShaker: Boolean? = null

    private var cachedDynamicsAvailable: Boolean? = null

    companion object {
        const val RAMP_DURATION_MS = 64L
        const val RAMP_STEPS = 4
        const val INTERPOLATION_TICK_MS = 16L
        const val MAX_BASS_BOOST_STRENGTH = 600
        const val VOCAL_CLEARANCE_HZ = 350f
        const val HIGH_SHELF_HOLD_HZ = 20000f
        const val DEFAULT_LIMITER_THRESHOLD_DB = -0.8f
        const val LIMITER_ATTACK_MS = 3.5f
        const val LIMITER_RELEASE_MS = 145.0f
        const val GROUND_SHAKER_RELEASE_MS = 175.0f
        const val LIMITER_RATIO = 3.2f

        /**
         * Headroom applied first before Pre-EQ sub-bass shaping.
         * Prevents internal HAL clipping and Bluetooth A2DP/speaker DRC pumping so deep bass,
         * mid-harmonic warmth, and vocals all stay open and loud.
         */
        fun computeInputGainDb(
            boost01: Float,
            extraVolumeGainDb: Float = 0f,
            groundShakerMode: Boolean = false,
            isBluetoothOutput: Boolean = false
        ): Float {
            val b = boost01.coerceIn(0f, 1f)
            val baseHeadroom = when {
                isBluetoothOutput && groundShakerMode -> -(2.6f * b)
                isBluetoothOutput -> -(2.0f * b)
                groundShakerMode -> -(3.2f * b)
                else -> -(2.4f * b)
            }
            if (extraVolumeGainDb <= 0f) {
                return baseHeadroom.coerceIn(-4.5f, 0f)
            }
            val extraScale = 0.45f
            val maxCap = if (isBluetoothOutput) 2.8f else 2.4f
            return (baseHeadroom + extraVolumeGainDb * extraScale).coerceIn(-4.5f, maxCap)
        }

        /**
         * Computes strictly ascending upper-cutoff Pre-EQ bands for DynamicsProcessing.
         * Remember: in Android DynamicsProcessing.Eq, cutoffHz is the UPPER edge of each band
         * ([prevCutoff .. cutoffHz]).
         *
         * 8-band layout separates:
         * - Band 0 (0..52 Hz): true deep sub-bass weight (stronger than low-bass for deep tone, not knock)
         * - Band 1 (52..82 Hz): deep bass continuity
         * - Band 2 (82..155 Hz): controlled upper-bass transition (avoids punchy 95-120 Hz thump)
         * - Band 3 (155..320 Hz): surgical anti-mud scoop
         * - Band 4 (320..1250 Hz): rich mid-harmonic voice & instrument warmth
         * - Band 5 (1250..3600 Hz): clear lead vocal presence
         * - Band 6 (3600..8400 Hz): smooth sibilance control
         * - Band 7 (8400..20000 Hz): open air & harmonic sheen
         */
        fun computePreEqBands(
            boost01: Float,
            centerHz: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false,
            wooferCoreEnabled: Boolean = false,
            bandCount: Int = 8,
            vocalClarityEnabled: Boolean = true
        ): List<PreEqBandSpec> {
            val b = boost01.coerceIn(0f, 1f)
            val v = if (vocalClarityEnabled || wooferCoreEnabled) b else 0f
            val subEdgeHz = when {
                groundShakerMode -> centerHz.coerceIn(40f, 48f)
                deepBassMode || wooferCoreEnabled -> centerHz.coerceIn(42f, 52f)
                else -> centerHz.coerceIn(50f, 68f)
            }
            val lowBassEdgeHz = when {
                groundShakerMode -> (subEdgeHz + 30f).coerceIn(72f, 82f)
                deepBassMode || wooferCoreEnabled -> (subEdgeHz + 32f).coerceIn(76f, 86f)
                else -> (subEdgeHz + 38f).coerceIn(88f, 120f)
            }
            val subGain = when {
                isBluetoothOutput && wooferCoreEnabled && groundShakerMode -> 16.2f * b
                isBluetoothOutput && wooferCoreEnabled && deepBassMode -> 15.4f * b
                isBluetoothOutput && wooferCoreEnabled -> 13.8f * b
                isBluetoothOutput && groundShakerMode -> 14.8f * b
                isBluetoothOutput && deepBassMode -> 14.2f * b
                isBluetoothOutput -> 10.2f * b
                wooferCoreEnabled && groundShakerMode -> 14.8f * b
                wooferCoreEnabled && deepBassMode -> 14.0f * b
                groundShakerMode -> 13.8f * b
                deepBassMode -> 13.2f * b
                else -> 7.6f * b
            }
            val lowBassGain = when {
                isBluetoothOutput && wooferCoreEnabled && groundShakerMode -> 11.2f * b
                isBluetoothOutput && wooferCoreEnabled && deepBassMode -> 10.6f * b
                isBluetoothOutput && wooferCoreEnabled -> 9.6f * b
                isBluetoothOutput && groundShakerMode -> 9.8f * b
                isBluetoothOutput && deepBassMode -> 9.4f * b
                groundShakerMode -> 9.2f * b
                deepBassMode -> 8.8f * b
                else -> 4.8f * b
            }
            val upperBassGain = when {
                wooferCoreEnabled -> 2.6f * b
                groundShakerMode || deepBassMode -> 2.0f * b
                else -> 1.2f * b
            }
            val mudCutGain = when {
                wooferCoreEnabled && isBluetoothOutput -> -3.2f * b
                wooferCoreEnabled -> -2.6f * b
                isBluetoothOutput && groundShakerMode -> -3.0f * b
                isBluetoothOutput -> -2.4f * b
                groundShakerMode -> -2.4f * b
                deepBassMode -> -1.9f * b
                else -> -1.4f * b
            }
            val midHarmonicGain = when {
                wooferCoreEnabled && isBluetoothOutput -> 3.0f * v
                wooferCoreEnabled -> 2.4f * v
                isBluetoothOutput -> 2.0f * v
                else -> 1.5f * v
            }
            val vocalPresenceGain = when {
                wooferCoreEnabled && isBluetoothOutput -> 3.6f * v
                wooferCoreEnabled -> 2.8f * v
                isBluetoothOutput -> 2.6f * v
                else -> 1.8f * v
            }
            val sibilanceControlGain = if (wooferCoreEnabled) 1.0f * v else 0.6f * v
            val airGain = when {
                wooferCoreEnabled && isBluetoothOutput -> 2.4f * v
                wooferCoreEnabled -> 1.8f * v
                isBluetoothOutput -> 1.6f * v
                else -> 1.1f * v
            }

            val raw = when (bandCount) {
                8 -> listOf(
                    PreEqBandSpec(subEdgeHz, subGain),
                    PreEqBandSpec(lowBassEdgeHz, lowBassGain),
                    PreEqBandSpec(155f, upperBassGain),
                    PreEqBandSpec(320f, mudCutGain),
                    PreEqBandSpec(1250f, midHarmonicGain),
                    PreEqBandSpec(3600f, vocalPresenceGain),
                    PreEqBandSpec(8400f, sibilanceControlGain),
                    PreEqBandSpec(HIGH_SHELF_HOLD_HZ, airGain)
                )
                6 -> listOf(
                    PreEqBandSpec(subEdgeHz, subGain),
                    PreEqBandSpec(lowBassEdgeHz, lowBassGain),
                    PreEqBandSpec(315f, mudCutGain * 0.85f),
                    PreEqBandSpec(1300f, midHarmonicGain),
                    PreEqBandSpec(3800f, vocalPresenceGain),
                    PreEqBandSpec(HIGH_SHELF_HOLD_HZ, airGain)
                )
                else -> listOf(
                    PreEqBandSpec(lowBassEdgeHz.coerceIn(58f, 82f), (subGain * 0.72f + lowBassGain * 0.28f)),
                    PreEqBandSpec(315f, mudCutGain * 0.75f),
                    PreEqBandSpec(3600f, (midHarmonicGain * 0.45f + vocalPresenceGain * 0.55f)),
                    PreEqBandSpec(HIGH_SHELF_HOLD_HZ, airGain)
                )
            }
            return enforceAscendingCutoffs(raw)
        }

        /**
         * Computes strictly ascending Post-EQ bands (after MBC) for final sub depth,
         * mid-harmonic body, clear vocal presence, and open air without cutting 40-150 Hz bass.
         */
        fun computePostEqBands(
            boost01: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false,
            wooferCoreEnabled: Boolean = false,
            wooferProjectionPercent: Int = 85,
            vocalClarityEnabled: Boolean = true,
            bandCount: Int = 8
        ): List<PreEqBandSpec> {
            val b = boost01.coerceIn(0f, 1f)
            val p = (wooferProjectionPercent / 100f).coerceIn(0f, 1f)
            val v = if (vocalClarityEnabled || wooferCoreEnabled) b else 0f

            val postSubDb = when {
                isBluetoothOutput && wooferCoreEnabled && groundShakerMode -> 7.0f * b
                isBluetoothOutput && wooferCoreEnabled && deepBassMode -> 6.4f * b
                isBluetoothOutput && wooferCoreEnabled -> 5.6f * b
                isBluetoothOutput && groundShakerMode -> 5.8f * b
                isBluetoothOutput && deepBassMode -> 5.4f * b
                isBluetoothOutput -> 3.4f * b
                wooferCoreEnabled && deepBassMode -> 5.6f * b
                groundShakerMode -> 5.4f * b
                deepBassMode -> 4.8f * b
                else -> 2.2f * b
            }
            val postLowBassDb = when {
                isBluetoothOutput && wooferCoreEnabled && deepBassMode -> 4.4f * b
                isBluetoothOutput && wooferCoreEnabled -> 3.8f * b
                groundShakerMode || deepBassMode -> 3.4f * b
                else -> 1.4f * b
            }
            val postUpperBassDb = if (wooferCoreEnabled) 0.8f * b else 0.4f * b
            val mudCutDb = when {
                isBluetoothOutput && wooferCoreEnabled -> -2.4f * v
                isBluetoothOutput -> -1.9f * v
                else -> -1.3f * v
            }
            val midHarmonicDb = when {
                isBluetoothOutput && wooferCoreEnabled -> (1.9f + 1.8f * p) * v
                wooferCoreEnabled -> (1.5f + 1.4f * p) * v
                isBluetoothOutput -> 2.0f * v
                else -> 1.2f * v
            }
            val vocalPresenceDb = when {
                isBluetoothOutput && wooferCoreEnabled -> (2.6f + 2.0f * p) * v
                wooferCoreEnabled -> (2.0f + 1.5f * p) * v
                isBluetoothOutput -> 2.8f * v
                else -> 1.8f * v
            }
            val sibilanceControlDb = 0.6f * v
            val airSheenDb = when {
                isBluetoothOutput && wooferCoreEnabled -> (1.7f + 1.3f * p) * v
                wooferCoreEnabled -> (1.2f + 1.0f * p) * v
                isBluetoothOutput -> 1.8f * v
                else -> 1.0f * v
            }

            val raw = when (bandCount) {
                8 -> listOf(
                    PreEqBandSpec(52f, postSubDb),
                    PreEqBandSpec(84f, postLowBassDb),
                    PreEqBandSpec(160f, postUpperBassDb),
                    PreEqBandSpec(325f, mudCutDb),
                    PreEqBandSpec(1250f, midHarmonicDb),
                    PreEqBandSpec(3800f, vocalPresenceDb),
                    PreEqBandSpec(8400f, sibilanceControlDb),
                    PreEqBandSpec(HIGH_SHELF_HOLD_HZ, airSheenDb)
                )
                6 -> listOf(
                    PreEqBandSpec(52f, postSubDb),
                    PreEqBandSpec(84f, postLowBassDb),
                    PreEqBandSpec(320f, mudCutDb),
                    PreEqBandSpec(1280f, midHarmonicDb),
                    PreEqBandSpec(3800f, vocalPresenceDb),
                    PreEqBandSpec(HIGH_SHELF_HOLD_HZ, airSheenDb)
                )
                else -> listOf(
                    PreEqBandSpec(74f, (postSubDb * 0.68f + postLowBassDb * 0.32f)),
                    PreEqBandSpec(320f, mudCutDb),
                    PreEqBandSpec(3800f, (midHarmonicDb * 0.45f + vocalPresenceDb * 0.55f)),
                    PreEqBandSpec(HIGH_SHELF_HOLD_HZ, airSheenDb)
                )
            }
            return enforceAscendingCutoffs(raw)
        }

        private fun enforceAscendingCutoffs(raw: List<PreEqBandSpec>): List<PreEqBandSpec> {
            val sorted = raw.sortedBy { it.cutoffHz }.toMutableList()
            for (i in 1 until sorted.size) {
                val minAllowed = (sorted[i - 1].cutoffHz + 10f).coerceAtMost(HIGH_SHELF_HOLD_HZ)
                if (sorted[i].cutoffHz < minAllowed) {
                    sorted[i] = sorted[i].copy(cutoffHz = minAllowed)
                }
            }
            return sorted
        }

        /**
         * Computes the 4-band Multi-Band Compressor (MBC) curve for WooferCore 3-Way HAL processing:
         * - Band 0 (0–84 Hz): deep, sustained ported-woofer sub bloom (lower cutoff reduces 90 Hz punch)
         * - Band 1 (84–310 Hz): gentle anti-boom pocket preserving lower vocal chest harmonics
         * - Band 2 (310–2200 Hz): open, uncompressed mid-harmonic voice projection
         * - Band 3 (2200–20000 Hz): clear vocal presence & open-air sheen
         */
        fun computeWooferMbcBands(
            boost01: Float,
            projectionPercent: Int,
            groundShakerMode: Boolean = false,
            isBluetoothOutput: Boolean = true
        ): List<MbcBandSpec> {
            val b = boost01.coerceIn(0f, 1f)
            val p = (projectionPercent / 100f).coerceIn(0f, 1f)
            val subPost = (if (isBluetoothOutput) 6.4f else 4.6f) * b + if (groundShakerMode) 1.2f * b else 0f
            val xoverPost = -1.2f * b
            val midPost = (2.4f + 2.4f * p) * b
            val vocalPost = (2.8f + 2.5f * p) * b
            return listOf(
                MbcBandSpec(
                    cutoffHz = 84f,
                    attackMs = 8.0f,
                    releaseMs = if (groundShakerMode) 225f else 205f,
                    ratio = 2.15f,
                    thresholdDb = -16.0f,
                    kneeWidthDb = 5.0f,
                    preGainDb = 1.6f * b,
                    postGainDb = subPost
                ),
                MbcBandSpec(
                    cutoffHz = 310f,
                    attackMs = 12.0f,
                    releaseMs = 140f,
                    ratio = 1.85f,
                    thresholdDb = -14.5f,
                    kneeWidthDb = 4.5f,
                    preGainDb = 0.0f,
                    postGainDb = xoverPost
                ),
                MbcBandSpec(
                    cutoffHz = 2200f,
                    attackMs = 16.0f,
                    releaseMs = 135f,
                    ratio = 1.60f,
                    thresholdDb = -12.0f,
                    kneeWidthDb = 5.0f,
                    preGainDb = 0.8f * b,
                    postGainDb = midPost
                ),
                MbcBandSpec(
                    cutoffHz = HIGH_SHELF_HOLD_HZ,
                    attackMs = 12.0f,
                    releaseMs = 115f,
                    ratio = 1.55f,
                    thresholdDb = -13.0f,
                    kneeWidthDb = 5.0f,
                    preGainDb = 0.6f * b,
                    postGainDb = vocalPost
                )
            )
        }

        /** Hardware BassBoost baseline strength capped strictly at 600/1000. */
        fun computeBassBoostStrength(boost01: Float): Short {
            val b = boost01.coerceIn(0f, 1f)
            return (MAX_BASS_BOOST_STRENGTH * b).roundToInt().coerceIn(0, MAX_BASS_BOOST_STRENGTH).toShort()
        }

        /**
         * Hardware BassBoost strength coordinated with DynamicsProcessing:
         * On Session-0 fallback (no DynamicsProcessing), Subwoofer Pro drives BassBoost all the
         * way up to 960–1000/1000 for maximum C++ low-shelf subwoofer excursion. When paired with
         * 8-band DynamicsProcessing, BassBoost contributes deep analog-style weight (640–840)
         * alongside precision sub-55 Hz Pre/Post EQ.
         */
        fun computeEffectiveBassBoostStrength(
            boost01: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false,
            dynamicsActive: Boolean = false,
            wooferCoreEnabled: Boolean = false
        ): Short {
            val b = boost01.coerceIn(0f, 1f)
            val cap = when {
                dynamicsActive && wooferCoreEnabled && groundShakerMode -> 840
                dynamicsActive && wooferCoreEnabled -> 780
                dynamicsActive && groundShakerMode -> 800
                dynamicsActive && deepBassMode -> 740
                dynamicsActive && isBluetoothOutput -> 640
                dynamicsActive -> 520
                wooferCoreEnabled && (isBluetoothOutput || groundShakerMode || deepBassMode) -> 1000
                groundShakerMode -> 1000
                deepBassMode && isBluetoothOutput -> 1000
                deepBassMode -> 960
                isBluetoothOutput -> 840
                else -> MAX_BASS_BOOST_STRENGTH
            }
            return (cap * b).roundToInt().coerceIn(0, cap).toShort()
        }

        /**
         * Hardware 3D Virtualizer strength (`android.media.audiofx.Virtualizer`) for Subwoofer Pro
         * stereo width: opens mids and vocals outward while leaving centered sub-bass cohesive
         * and deeper-feeling, especially under Deep Bass, WooferCore, and Ground Shaker.
         */
        fun computeEffectiveVirtualizerStrength(
            boost01: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false,
            wooferCoreEnabled: Boolean = false
        ): Short {
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0
            val cap = when {
                wooferCoreEnabled && (groundShakerMode || deepBassMode) -> if (isBluetoothOutput) 640 else 560
                wooferCoreEnabled -> if (isBluetoothOutput) 580 else 500
                groundShakerMode -> if (isBluetoothOutput) 560 else 500
                deepBassMode -> if (isBluetoothOutput) 540 else 480
                else -> 340
            }
            return (cap * b).roundToInt().coerceIn(0, cap).toShort()
        }

        /**
         * Maps any hardware Equalizer band [bandMinHz, bandMaxHz] smoothly onto a deep,
         * non-punchy subwoofer curve on Session-0 fallback without dumping mud into 180–400 Hz.
         */
        fun computeFallbackBandGainDb(
            bandMinHz: Float,
            bandMaxHz: Float,
            boost01: Float,
            centerHz: Float,
            groundShakerMode: Boolean = false,
            deepBassMode: Boolean = false,
            isBluetoothOutput: Boolean = false,
            wooferCoreEnabled: Boolean = false
        ): Float {
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0f

            val safeMin = bandMinHz.coerceAtLeast(20f)
            val safeMax = bandMaxHz.coerceAtLeast(safeMin + 1f)
            val bandCenter = kotlin.math.sqrt(safeMin * safeMax)

            val effCenter = when {
                isBluetoothOutput && wooferCoreEnabled -> centerHz.coerceIn(32f, 44f)
                isBluetoothOutput && groundShakerMode -> centerHz.coerceIn(34f, 46f)
                isBluetoothOutput && deepBassMode -> centerHz.coerceIn(36f, 50f)
                isBluetoothOutput -> centerHz.coerceIn(40f, 18000f)
                groundShakerMode -> minOf(centerHz, 42f).coerceAtLeast(30f)
                deepBassMode -> minOf(centerHz, 46f).coerceAtLeast(32f)
                else -> centerHz
            }
            val mainGain = when {
                isBluetoothOutput && wooferCoreEnabled -> 14.8f * b
                isBluetoothOutput && groundShakerMode -> 14.6f * b
                isBluetoothOutput && deepBassMode -> 14.2f * b
                isBluetoothOutput -> 11.2f * b
                wooferCoreEnabled && deepBassMode -> 14.6f * b
                groundShakerMode -> 14.2f * b
                deepBassMode -> 13.8f * b
                else -> 8.5f * b
            }
            val shoulderHz = (effCenter * 1.90f).coerceIn(58f, 92f)
            val shoulderGain = when {
                isBluetoothOutput && wooferCoreEnabled -> 8.4f * b
                isBluetoothOutput && groundShakerMode -> 8.0f * b
                isBluetoothOutput && deepBassMode -> 7.4f * b
                wooferCoreEnabled && deepBassMode -> 7.8f * b
                groundShakerMode -> 7.4f * b
                deepBassMode -> 7.0f * b
                else -> mainGain * 0.45f
            }
            // Keep upper-bass bridge narrow (100–145 Hz) so wide 120–460 Hz bands never turn muddy
            val isWideLowerMid = safeMin >= 100f && safeMax > 300f
            val bodyBridgeGain = when {
                isWideLowerMid -> 0f
                wooferCoreEnabled -> 3.8f * b
                groundShakerMode -> 3.4f * b
                deepBassMode -> 2.8f * b
                else -> 0f
            }
            val dipHz = if (isBluetoothOutput) 250f else 285f
            val vocalDipGain = when {
                isBluetoothOutput && wooferCoreEnabled -> -2.0f * b
                isBluetoothOutput && groundShakerMode -> -1.8f * b
                isBluetoothOutput && deepBassMode -> -1.5f * b
                isBluetoothOutput -> -1.3f * b
                groundShakerMode -> -1.4f * b
                deepBassMode -> -1.3f * b
                else -> -1.3f * b
            }
            val upperClamp = when {
                isBluetoothOutput && wooferCoreEnabled -> 15.0f
                isBluetoothOutput && groundShakerMode -> 14.8f
                isBluetoothOutput && deepBassMode -> 14.5f
                isBluetoothOutput -> 12.0f
                wooferCoreEnabled && deepBassMode -> 14.8f
                groundShakerMode -> 14.2f
                deepBassMode -> 13.8f
                else -> 10.5f
            }

            fun proximity(targetHz: Float, widthOctaves: Float): Float {
                if (targetHz in safeMin..safeMax) return 1.0f
                val distOctaves = abs(ln(bandCenter.toDouble() / targetHz.toDouble()) / ln(2.0)).toFloat()
                return (1.0f - (distOctaves / widthOctaves)).coerceIn(0f, 1f)
            }

            val mainContrib = mainGain * proximity(effCenter, 0.90f)
            val shoulderContrib = shoulderGain * proximity(shoulderHz, 0.68f)
            val bodyContrib = if (bodyBridgeGain > 0f) {
                bodyBridgeGain * proximity(125f, 0.45f)
            } else 0f
            val dipContrib = vocalDipGain * proximity(dipHz, 0.62f)

            return (mainContrib + shoulderContrib + bodyContrib + dipContrib).coerceIn(-5.5f, upperClamp)
        }

        /**
         * Frequency-mapped mid-harmonic voice, vocal clarity & air contour for hardware Equalizer:
         * - Cleans boxy 230–290 Hz mud even on standard 5-band Android Equalizers
         * - Lifts mid-harmonic voice & instruments strongly around 900–1,150 Hz
         * - Projects lead vocals & articulation clearly across 2.0–4.5 kHz
         * - Adds open acoustic & cymbal air around 10–12 kHz
         */
        fun computeFallbackVocalLiftDb(
            bandMinHz: Float,
            bandMaxHz: Float,
            boost01: Float,
            vocalClarityEnabled: Boolean,
            isBluetoothOutput: Boolean = false,
            wooferCoreEnabled: Boolean = false,
            wooferProjectionPercent: Int = 85
        ): Float {
            if (!vocalClarityEnabled && !wooferCoreEnabled) return 0f
            val b = boost01.coerceIn(0f, 1f)
            if (b <= 0.001f) return 0f
            val p = (wooferProjectionPercent / 100f).coerceIn(0f, 1f)

            val safeMin = bandMinHz.coerceAtLeast(20f)
            val safeMax = bandMaxHz.coerceAtLeast(safeMin + 1f)
            val bandCenter = kotlin.math.sqrt(safeMin * safeMax)

            fun proximity(targetHz: Float, widthOctaves: Float): Float {
                if (targetHz in safeMin..safeMax) return 1.0f
                val distOctaves = abs(ln(bandCenter.toDouble() / targetHz.toDouble()) / ln(2.0)).toFloat()
                return (1.0f - (distOctaves / widthOctaves)).coerceIn(0f, 1f)
            }

            val mudFreq = if (isBluetoothOutput) 255f else 285f
            val mudBase = when {
                isBluetoothOutput && wooferCoreEnabled -> -1.9f
                isBluetoothOutput -> -1.6f
                wooferCoreEnabled -> -1.5f
                else -> -1.2f
            }
            val mudTrim = mudBase * b * proximity(mudFreq, 0.58f)

            val bodyClarityLift = when {
                wooferCoreEnabled && isBluetoothOutput -> (3.4f + 2.4f * p) * b * proximity(1000f, 0.85f)
                wooferCoreEnabled -> (2.8f + 2.0f * p) * b * proximity(1000f, 0.85f)
                isBluetoothOutput -> 3.6f * b * proximity(1050f, 0.80f)
                else -> 2.4f * b * proximity(1050f, 0.78f)
            }
            val presenceFreq = if (wooferCoreEnabled) 3100f else if (isBluetoothOutput) 3250f else 3500f
            val presenceBase = when {
                wooferCoreEnabled && isBluetoothOutput -> 4.6f + 2.8f * p
                wooferCoreEnabled -> 3.8f + 2.2f * p
                isBluetoothOutput -> 5.4f
                else -> 4.0f
            }
            val presenceLift = if (vocalClarityEnabled || wooferCoreEnabled) {
                presenceBase * b * proximity(presenceFreq, 1.05f)
            } else 0f
            val airFreq = if (wooferCoreEnabled) 10500f else 11500f
            val airBase = when {
                wooferCoreEnabled && isBluetoothOutput -> 3.0f + 2.0f * p
                wooferCoreEnabled -> 2.4f + 1.5f * p
                isBluetoothOutput -> 3.6f
                else -> 2.4f
            }
            val airLift = airBase * b * proximity(airFreq, 0.90f)
            val upperLimit = when {
                wooferCoreEnabled && isBluetoothOutput -> 8.2f
                isBluetoothOutput -> 7.2f
                wooferCoreEnabled -> 6.8f
                else -> 5.6f
            }
            return (mudTrim + bodyClarityLift + presenceLift + airLift).coerceIn(-4.5f, upperLimit)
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
        isBluetoothSpeaker: Boolean = isBluetoothOutput,
        wooferCoreEnabled: Boolean = false,
        wooferProjectionPercent: Int = 85
    ) {
        if (!enabled) {
            disableAndReleaseAll()
            return
        }

        val clampedBoost = boost01.coerceIn(0f, 1f)
        val clampedCenter = centerHz.coerceIn(20f, 18000f)
        val clampedExtra = extraVolumeGainDb.coerceIn(0f, 20.0f)
        val clampedProj = wooferProjectionPercent.coerceIn(0, 100)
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
            targetWooferCoreEnabled = wooferCoreEnabled
            targetWooferProjectionPercent = clampedProj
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
                            // Exponential ~64ms smooth glide at 60 Hz (halves Binder IPC overhead)
                            val alpha = 0.42f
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
            val dpResult = createValidatedDynamicsProcessing(sessionId)
            bundle.dynamics = dpResult?.dp
            bundle.mbcEnabledInHal = dpResult?.mbcEnabled ?: false
            bundle.eqBandCount = dpResult?.eqBandCount ?: 8
            bundle.postEqEnabledInHal = dpResult?.postEqEnabled ?: true
        }

        bundle.bassBoost = runCatching {
            createWithPriority { pri -> BassBoost(pri, sessionId) }
        }.getOrNull()

        bundle.virtualizer = runCatching {
            createWithPriority { pri -> Virtualizer(pri, sessionId) }
        }.getOrNull()

        // Attach LoudnessEnhancer ONLY on explicit player sessions (sessionId > 0), never on session 0,
        // so Android 14 global mixes never stall while compatible players gain clean makeup lift.
        if (sessionId > 0 && !targetCompatibilityMode) {
            bundle.loudnessEnhancer = runCatching {
                LoudnessEnhancer(sessionId)
            }.getOrNull()
        }

        if (bundle.dynamics == null) {
            bundle.fallbackEqualizer = runCatching {
                createWithPriority { pri -> Equalizer(pri, sessionId) }?.also { eq ->
                    cacheEqualizerMetadata(eq, isUserEq = false, bundle = bundle)
                }
            }.getOrNull()
        }

        if (bundle.dynamics != null || bundle.bassBoost != null || bundle.virtualizer != null || bundle.fallbackEqualizer != null || bundle.loudnessEnhancer != null) {
            bundles[sessionId] = bundle
        }
    }

    private data class DpInitResult(
        val dp: DynamicsProcessing,
        val mbcEnabled: Boolean,
        val postEqEnabled: Boolean,
        val eqBandCount: Int
    )

    private fun cacheEqualizerMetadata(eq: Equalizer, isUserEq: Boolean, bundle: SessionFxBundle) {
        runCatching {
            val count = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            val mins = FloatArray(count)
            val maxs = FloatArray(count)
            for (b in 0 until count) {
                val r = eq.getBandFreqRange(b.toShort())
                mins[b] = r[0] / 1000f
                maxs[b] = r[1] / 1000f
            }
            if (isUserEq) {
                bundle.userEqBandCount = count
                bundle.userEqMinMb = range[0].toInt()
                bundle.userEqMaxMb = range[1].toInt()
                bundle.userEqBandMinsHz = mins
                bundle.userEqBandMaxsHz = maxs
            } else {
                bundle.fallbackBandCount = count
                bundle.fallbackMinMb = range[0].toInt()
                bundle.fallbackMaxMb = range[1].toInt()
                bundle.fallbackBandMinsHz = mins
                bundle.fallbackBandMaxsHz = maxs
            }
        }
    }

    private fun isDynamicsEffectAvailableInHal(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        cachedDynamicsAvailable?.let { return it }
        val available = runCatching {
            val effects = AudioEffect.queryEffects() ?: return@runCatching false
            effects.any { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }
        }.getOrDefault(false)
        cachedDynamicsAvailable = available
        return available
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun createValidatedDynamicsProcessing(sessionId: Int): DpInitResult? {
        val initialMbcBands = computeWooferMbcBands(
            boost01 = 0f,
            projectionPercent = targetWooferProjectionPercent,
            groundShakerMode = targetGroundShakerMode,
            isBluetoothOutput = targetBluetoothSpeaker
        )
        val initialRelease = if (targetGroundShakerMode) GROUND_SHAKER_RELEASE_MS else LIMITER_RELEASE_MS

        val variants = intArrayOf(
            DynamicsProcessing.VARIANT_FAVOR_TIME_RESOLUTION,
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION
        )

        for (variant in variants) {
            for (eqBandCount in intArrayOf(8, 6, 4)) {
                val initialPreBands = computePreEqBands(
                    boost01 = 0f,
                    centerHz = targetCenterHz,
                    groundShakerMode = targetGroundShakerMode,
                    deepBassMode = targetDeepBassMode,
                    isBluetoothOutput = targetBluetoothSpeaker,
                    wooferCoreEnabled = targetWooferCoreEnabled,
                    bandCount = eqBandCount,
                    vocalClarityEnabled = targetVocalClarityEnabled
                )
                val initialPostBands = computePostEqBands(
                    boost01 = 0f,
                    groundShakerMode = targetGroundShakerMode,
                    deepBassMode = targetDeepBassMode,
                    isBluetoothOutput = targetBluetoothSpeaker,
                    wooferCoreEnabled = targetWooferCoreEnabled,
                    wooferProjectionPercent = targetWooferProjectionPercent,
                    vocalClarityEnabled = targetVocalClarityEnabled,
                    bandCount = eqBandCount
                )
                for (useMbc in booleanArrayOf(true, false)) {
                    for (usePostEq in booleanArrayOf(true, false)) {
                        var candidate: DynamicsProcessing? = null
                        val ok = runCatching {
                            val preEq = DynamicsProcessing.Eq(true, true, eqBandCount).apply {
                                for (idx in 0 until eqBandCount) {
                                    setBand(idx, DynamicsProcessing.EqBand(true, initialPreBands[idx].cutoffHz, initialPreBands[idx].gainDb))
                                }
                            }
                            val mbc = if (useMbc) {
                                DynamicsProcessing.Mbc(true, targetWooferCoreEnabled, 4).apply {
                                    for (idx in 0 until 4) {
                                        val s = initialMbcBands[idx]
                                        setBand(
                                            idx,
                                            DynamicsProcessing.MbcBand(
                                                true,
                                                s.cutoffHz,
                                                s.attackMs,
                                                s.releaseMs,
                                                s.ratio,
                                                s.thresholdDb,
                                                s.kneeWidthDb,
                                                -60f,
                                                1f,
                                                s.preGainDb,
                                                s.postGainDb
                                            )
                                        )
                                    }
                                }
                            } else null
                            val postEq = if (usePostEq) {
                                DynamicsProcessing.Eq(true, true, eqBandCount).apply {
                                    for (idx in 0 until eqBandCount) {
                                        setBand(idx, DynamicsProcessing.EqBand(true, initialPostBands[idx].cutoffHz, initialPostBands[idx].gainDb))
                                    }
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
                                eqBandCount,
                                useMbc,
                                if (useMbc) 4 else 0,
                                usePostEq,
                                if (usePostEq) eqBandCount else 0,
                                true
                            )
                                .setInputGainAllChannelsTo(0f)
                                .setPreEqAllChannelsTo(preEq)
                                .setLimiterAllChannelsTo(limiter)
                            if (mbc != null) {
                                cfgBuilder.setMbcAllChannelsTo(mbc)
                            }
                            if (postEq != null) {
                                cfgBuilder.setPostEqAllChannelsTo(postEq)
                            }
                            val cfg = cfgBuilder.build()

                            val dp = createWithPriority { pri -> DynamicsProcessing(pri, sessionId, cfg) }
                            candidate = dp
                            // Write all parameters before enabling so the HAL never processes uninitialized bands
                            dp.setInputGainAllChannelsTo(0f)
                            dp.setPreEqAllChannelsTo(preEq)
                            if (mbc != null) {
                                dp.setMbcAllChannelsTo(mbc)
                            }
                            if (postEq != null) {
                                dp.setPostEqAllChannelsTo(postEq)
                            }
                            dp.setLimiterAllChannelsTo(limiter)
                            dp.enabled = true
                            // Verify HAL actually accepted and enabled the effect
                            dp.enabled && dp.hasControl()
                        }.getOrDefault(false)

                        if (ok && candidate != null) {
                            return DpInitResult(
                                dp = candidate,
                                mbcEnabled = useMbc,
                                postEqEnabled = usePostEq,
                                eqBandCount = eqBandCount
                            )
                        } else {
                            candidate?.let { dp ->
                                runCatching { dp.enabled = false }
                                runCatching { dp.release() }
                            }
                        }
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
        val wooferMode = targetWooferCoreEnabled
        val projPct = targetWooferProjectionPercent
        val projScale = (projPct / 100f).coerceIn(0f, 1f)
        val inputGainDb = computeInputGainDb(
            boost01 = boost01,
            extraVolumeGainDb = extraGainDb,
            groundShakerMode = gsMode,
            isBluetoothOutput = btSpeaker
        )
        val preEqBands = computePreEqBands(
            boost01 = boost01,
            centerHz = centerHz,
            groundShakerMode = gsMode,
            deepBassMode = deepMode,
            isBluetoothOutput = btSpeaker,
            wooferCoreEnabled = wooferMode
        )
        val mbcBands = computeWooferMbcBands(
            boost01 = boost01,
            projectionPercent = projPct,
            groundShakerMode = gsMode,
            isBluetoothOutput = btSpeaker
        )
        val btBassTaper = 1.0f
        // Clean post-limiter makeup lift without slamming AudioFlinger into hard clipping
        val dpPostGainDb = if (btSpeaker) {
            val wooferBonus = if (wooferMode) 2.2f * boost01 else 0f
            val deepBonus = if (gsMode) 1.4f else if (deepMode) 1.0f else 0.6f
            (4.8f * boost01 + extraGainDb * 0.44f + wooferBonus + deepBonus).coerceIn(0f, 12.5f)
        } else {
            val wooferBonus = if (wooferMode) 1.6f * boost01 else 0f
            (3.6f * boost01 + extraGainDb * 0.40f + wooferBonus + if (gsMode) 1.1f else 0.4f).coerceIn(0f, 10.5f)
        }

        bundles.values.forEach { bundle ->
            val dp = bundle.dynamics
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dp != null) {
                val eqBands = bundle.eqBandCount.coerceIn(4, 8)
                val preEqBands = computePreEqBands(
                    boost01 = boost01,
                    centerHz = centerHz,
                    groundShakerMode = gsMode,
                    deepBassMode = deepMode,
                    isBluetoothOutput = btSpeaker,
                    wooferCoreEnabled = wooferMode,
                    bandCount = eqBands,
                    vocalClarityEnabled = targetVocalClarityEnabled
                )
                val postEqBands = computePostEqBands(
                    boost01 = boost01,
                    groundShakerMode = gsMode,
                    deepBassMode = deepMode,
                    isBluetoothOutput = btSpeaker,
                    wooferCoreEnabled = wooferMode,
                    wooferProjectionPercent = projPct,
                    vocalClarityEnabled = targetVocalClarityEnabled,
                    bandCount = eqBands
                )
                val dpOk = runCatching {
                    if (bundle.lastInputGainDb.isNaN() || abs(inputGainDb - bundle.lastInputGainDb) >= 0.05f) {
                        dp.setInputGainAllChannelsTo(inputGainDb)
                        bundle.lastInputGainDb = inputGainDb
                    }

                    for (idx in 0 until eqBands) {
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

                    if (bundle.mbcEnabledInHal && (
                            bundle.lastMbcWoofer != wooferMode ||
                                bundle.lastMbcProj != projPct ||
                                bundle.lastMbcGs != gsMode ||
                                bundle.lastMbcBoost.isNaN() ||
                                abs(boost01 - bundle.lastMbcBoost) >= 0.02f
                            )
                    ) {
                        runCatching {
                            val mbcObj = DynamicsProcessing.Mbc(true, wooferMode, 4).apply {
                                for (idx in 0 until 4) {
                                    val s = mbcBands[idx]
                                    setBand(
                                        idx,
                                        DynamicsProcessing.MbcBand(
                                            true,
                                            s.cutoffHz,
                                            s.attackMs,
                                            s.releaseMs,
                                            s.ratio,
                                            s.thresholdDb,
                                            s.kneeWidthDb,
                                            -60f,
                                            1f,
                                            s.preGainDb,
                                            s.postGainDb
                                        )
                                    )
                                }
                            }
                            dp.setMbcAllChannelsTo(mbcObj)
                        }
                        bundle.lastMbcWoofer = wooferMode
                        bundle.lastMbcProj = projPct
                        bundle.lastMbcGs = gsMode
                        bundle.lastMbcBoost = boost01
                    }

                    if (bundle.postEqEnabledInHal) {
                        for (idx in 0 until eqBands) {
                            val spec = postEqBands[idx]
                            val prevCut = bundle.lastPostBandCutoffs[idx]
                            val prevGain = bundle.lastPostBandGains[idx]
                            if (prevCut.isNaN() || abs(spec.cutoffHz - prevCut) >= 1.5f ||
                                prevGain.isNaN() || abs(spec.gainDb - prevGain) >= 0.05f
                            ) {
                                dp.setPostEqBandAllChannelsTo(
                                    idx,
                                    DynamicsProcessing.EqBand(true, spec.cutoffHz, spec.gainDb)
                                )
                                bundle.lastPostBandCutoffs[idx] = spec.cutoffHz
                                bundle.lastPostBandGains[idx] = spec.gainDb
                            }
                        }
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
                        createWithPriority { pri -> Equalizer(pri, bundle.sessionId) }?.also { eq ->
                            cacheEqualizerMetadata(eq, isUserEq = false, bundle = bundle)
                        }
                    }.getOrNull()
                }
            }

            // Hardware BassBoost — Subwoofer Bass Booster Pro low-shelf resonator
            val bassStrength = computeEffectiveBassBoostStrength(
                boost01 = (boost01 * btBassTaper).coerceIn(0f, 1f),
                groundShakerMode = gsMode,
                deepBassMode = deepMode,
                isBluetoothOutput = targetBluetoothOutput,
                dynamicsActive = bundle.dynamics != null,
                wooferCoreEnabled = wooferMode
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
                            (bundle.lastBassStrength < 0 || abs(bassStrength - bundle.lastBassStrength) >= 8)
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

            // Hardware 3D Virtualizer — anchors centered subwoofer lows while opening stereo stage
            val virtualizerStrength = computeEffectiveVirtualizerStrength(
                boost01 = boost01,
                groundShakerMode = gsMode,
                deepBassMode = deepMode,
                isBluetoothOutput = targetBluetoothOutput,
                wooferCoreEnabled = wooferMode
            ).toInt()
            bundle.virtualizer?.let { virt ->
                runCatching {
                    val shouldEnable = virtualizerStrength > 0
                    if (shouldEnable) {
                        if (!bundle.lastVirtualizerEnabled) {
                            virt.enabled = true
                            bundle.lastVirtualizerEnabled = virt.enabled
                        }
                        if (virt.strengthSupported &&
                            (bundle.lastVirtualizerStrength < 0 || abs(virtualizerStrength - bundle.lastVirtualizerStrength) >= 8)
                        ) {
                            virt.setStrength(virtualizerStrength.toShort())
                            bundle.lastVirtualizerStrength = virtualizerStrength
                        }
                    } else if (bundle.lastVirtualizerEnabled) {
                        if (virt.strengthSupported && bundle.lastVirtualizerStrength != 0) {
                            virt.setStrength(0)
                            bundle.lastVirtualizerStrength = 0
                        }
                        virt.enabled = false
                        bundle.lastVirtualizerEnabled = false
                    }
                }
            }

            // Coordinated LoudnessEnhancer (kept gentle when DynamicsProcessing already supplies dpPostGainDb)
            val loudnessMaxMb = when {
                bundle.dynamics != null && btSpeaker && wooferMode -> 600
                bundle.dynamics != null -> 480
                btSpeaker && wooferMode -> 1100
                else -> 900
            }
            val loudnessTargetMb = if (bundle.dynamics != null) {
                ((extraGainDb * 28f) + (boost01 * 140f) + (if (wooferMode) 120f else 0f))
                    .roundToInt()
                    .coerceIn(0, loudnessMaxMb)
            } else {
                ((extraGainDb * 46f) + (boost01 * 280f) + (if (wooferMode) 220f else 0f))
                    .roundToInt()
                    .coerceIn(0, loudnessMaxMb)
            }
            bundle.loudnessEnhancer?.let { le ->
                runCatching {
                    val shouldEnable = loudnessTargetMb > 0
                    if (shouldEnable) {
                        if (!bundle.lastLoudnessEnabled) {
                            le.enabled = true
                            bundle.lastLoudnessEnabled = le.enabled
                        }
                        if (bundle.lastLoudnessGainMb < 0 || abs(loudnessTargetMb - bundle.lastLoudnessGainMb) >= 24) {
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
                    if (bundle.fallbackBandCount <= 0) {
                        cacheEqualizerMetadata(eq, isUserEq = false, bundle = bundle)
                    }
                    val numBands = bundle.fallbackBandCount
                    if (numBands <= 0) return@runCatching
                    val prevLevels = bundle.lastFallbackBandsMb ?: ShortArray(numBands) { Short.MIN_VALUE }
                        .also { bundle.lastFallbackBandsMb = it }
                    val minMb = bundle.fallbackMinMb
                    val maxMb = bundle.fallbackMaxMb
                    val cleanVolumeLiftDb = if (btSpeaker && wooferMode) {
                        (boost01 * (0.4f + 0.5f * projScale)) + (extraGainDb * 0.12f)
                    } else if (btSpeaker) {
                        (boost01 * 0.3f) + (extraGainDb * 0.10f)
                    } else {
                        (boost01 * 0.6f) + (extraGainDb * 0.16f)
                    }
                    val maxBassBandDb = if (deepMode || gsMode || wooferMode) 15.0f else 14.5f
                    val maxUpperBassBandDb = when {
                        btSpeaker && wooferMode -> 6.5f
                        btSpeaker && (deepMode || gsMode) -> 5.8f
                        btSpeaker -> 5.2f
                        else -> 6.8f
                    }
                    // Open midrange & vocal headroom so mid-harmonic voice and vocals stay clear over deep bass
                    val maxMidBandDb = when {
                        btSpeaker && wooferMode -> 6.8f
                        btSpeaker && (deepMode || gsMode) -> 5.6f
                        btSpeaker -> 5.4f
                        else -> 6.0f
                    }
                    val maxVocalAirDb = when {
                        btSpeaker && wooferMode -> 8.2f
                        btSpeaker && (deepMode || gsMode) -> 7.0f
                        btSpeaker -> 6.8f
                        else -> 6.6f
                    }

                    for (b in 0 until numBands) {
                        val bandMinHz = bundle.fallbackBandMinsHz[b]
                        val bandMaxHz = bundle.fallbackBandMaxsHz[b]
                        val bassDb = computeFallbackBandGainDb(
                            bandMinHz = bandMinHz,
                            bandMaxHz = bandMaxHz,
                            boost01 = boost01,
                            centerHz = centerHz,
                            groundShakerMode = gsMode,
                            deepBassMode = deepMode,
                            isBluetoothOutput = btSpeaker,
                            wooferCoreEnabled = wooferMode
                        )
                        val vocalDeltaDb = computeFallbackVocalLiftDb(
                            bandMinHz = bandMinHz,
                            bandMaxHz = bandMaxHz,
                            boost01 = boost01,
                            vocalClarityEnabled = targetVocalClarityEnabled,
                            isBluetoothOutput = btSpeaker,
                            wooferCoreEnabled = wooferMode,
                            wooferProjectionPercent = projPct
                        )
                        val eqDb = if (targetUserEqEnabled) {
                            sampleUserEqForBand(bandMinHz, bandMaxHz)
                        } else 0f
                        val isSubBand = bandMinHz < 100f
                        val isUpperBass = bandMinHz >= 100f && bandMinHz < 420f
                        val isVocalOrAir = bandMinHz >= 1600f
                        val extraScale = when {
                            isSubBand -> 0.42f
                            isUpperBass -> 0.14f
                            else -> 0.16f
                        }
                        val totalDb = if (isSubBand) {
                            val subBoost = if (bandMinHz < 65f && (deepMode || gsMode || wooferMode)) {
                                maxOf(bassDb, (if (btSpeaker) 14.5f else 13.8f) * boost01)
                            } else {
                                bassDb
                            }
                            (subBoost + vocalDeltaDb + eqDb + (extraGainDb * extraScale)).coerceIn(-5.0f, maxBassBandDb)
                        } else if (isUpperBass) {
                            (bassDb + vocalDeltaDb + eqDb + (extraGainDb * extraScale)).coerceIn(-5.5f, maxUpperBassBandDb)
                        } else if (isVocalOrAir) {
                            (bassDb + vocalDeltaDb + eqDb + cleanVolumeLiftDb).coerceIn(-4.5f, maxVocalAirDb)
                        } else {
                            (bassDb + vocalDeltaDb + eqDb + cleanVolumeLiftDb).coerceIn(-4.5f, maxMidBandDb)
                        }
                        val mb = (totalDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                        if (prevLevels[b] == Short.MIN_VALUE || abs(mb - prevLevels[b]) >= 25) {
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
                            createWithPriority { pri -> Equalizer(pri, bundle.sessionId) }?.also { eq ->
                                cacheEqualizerMetadata(eq, isUserEq = true, bundle = bundle)
                            }
                        }.getOrNull()
                    }
                    bundle.userEqualizer?.let { eq ->
                        runCatching {
                            if (!bundle.lastUserEqEnabled) {
                                eq.enabled = true
                                bundle.lastUserEqEnabled = true
                            }
                            if (bundle.userEqBandCount <= 0) {
                                cacheEqualizerMetadata(eq, isUserEq = true, bundle = bundle)
                            }
                            val numBands = bundle.userEqBandCount
                            if (numBands <= 0) return@runCatching
                            val prevLevels = bundle.lastUserEqBandsMb ?: ShortArray(numBands) { Short.MIN_VALUE }
                                .also { bundle.lastUserEqBandsMb = it }
                            val minMb = bundle.userEqMinMb
                            val maxMb = bundle.userEqMaxMb
                            for (b in 0 until numBands) {
                                val bandMinHz = bundle.userEqBandMinsHz[b]
                                val bandMaxHz = bundle.userEqBandMaxsHz[b]
                                val eqDb = sampleUserEqForBand(bandMinHz, bandMaxHz)
                                val mb = (eqDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                                if (prevLevels[b] == Short.MIN_VALUE || abs(mb - prevLevels[b]) >= 25) {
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
        bundle.virtualizer?.let { virt ->
            runCatching { if (virt.strengthSupported) virt.setStrength(0) }
            runCatching { virt.enabled = false }
            runCatching { virt.release() }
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
        val hasVirtualizer = bundles.values.any { it.virtualizer != null }
        val boost = if (targetEnabled) currentBoost01 else 0f
        val gsMode = targetEnabled && targetGroundShakerMode
        val deepMode = targetEnabled && targetDeepBassMode
        val inputGain = if (targetEnabled) {
            computeInputGainDb(boost, currentExtraGainDb, gsMode, isBluetoothOutput = targetBluetoothSpeaker)
        } else 0f
        val hasMbc = bundles.values.any { it.dynamics != null && it.mbcEnabledInHal }
        val preBass = if (targetEnabled) {
            when {
                targetBluetoothSpeaker && targetWooferCoreEnabled && gsMode -> 16.2f * boost
                targetBluetoothSpeaker && targetWooferCoreEnabled && deepMode -> 15.4f * boost
                targetBluetoothSpeaker && targetWooferCoreEnabled -> 13.8f * boost
                targetBluetoothSpeaker && gsMode -> 14.8f * boost
                targetBluetoothSpeaker && deepMode -> 14.2f * boost
                targetBluetoothSpeaker -> 10.2f * boost
                targetWooferCoreEnabled && gsMode -> 14.8f * boost
                targetWooferCoreEnabled && deepMode -> 14.0f * boost
                gsMode -> 13.8f * boost
                deepMode -> 13.2f * boost
                else -> 7.6f * boost
            }
        } else 0f
        val bbStrength = if (targetEnabled) {
            computeEffectiveBassBoostStrength(
                boost01 = boost,
                groundShakerMode = gsMode,
                deepBassMode = deepMode,
                isBluetoothOutput = targetBluetoothOutput,
                dynamicsActive = hasDp,
                wooferCoreEnabled = targetWooferCoreEnabled
            ).toInt()
        } else 0
        val virtStrength = if (targetEnabled && hasVirtualizer) {
            computeEffectiveVirtualizerStrength(
                boost01 = boost,
                groundShakerMode = gsMode,
                deepBassMode = deepMode,
                isBluetoothOutput = targetBluetoothOutput,
                wooferCoreEnabled = targetWooferCoreEnabled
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
            usingWooferCore = targetEnabled && targetWooferCoreEnabled,
            usingMultiBandCompressor = hasMbc && targetWooferCoreEnabled,
            usingVirtualizer = targetEnabled && hasVirtualizer && virtStrength > 0,
            appliedVirtualizerStrength = virtStrength,
            isActive = targetEnabled && bundles.isNotEmpty()
        )
    }

    private inline fun <T> createWithPriority(factory: (Int) -> T): T {
        val priorities = intArrayOf(Int.MAX_VALUE, 100000, 10000, 100, 0)
        var lastError: Throwable? = null
        for (pri in priorities) {
            try {
                return factory(pri)
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw lastError ?: IllegalStateException("AudioEffect creation failed")
    }
}
