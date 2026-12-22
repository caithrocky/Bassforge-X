package com.example.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer
import android.os.Build
import com.example.domain.model.AudioCompatibilityReport
import com.example.domain.model.AudioProcessingMode
import com.example.domain.model.BassEngineState
import com.example.domain.model.BassProfile
import com.example.domain.model.EffectCapabilityItem
import com.example.domain.model.EqualizerState
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.VolumeEngineState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Probes actual Android AudioEffect HAL descriptors and coordinates the
 * BassEngine (DynamicsProcessing + BassBoost with Equalizer fallback and
 * dynamic EXTRA_AUDIO_SESSION attachment).
 */
class AudioCompatibilityManager(
    val bassEngine: BassEngine = BassEngine()
) {
    private val _report = MutableStateFlow(AudioCompatibilityReport())
    val report: StateFlow<AudioCompatibilityReport> = _report.asStateFlow()

    private var probedEqBandCount: Int = 0
    private var halVerifiedOnce = false
    @Volatile
    private var cachedDescriptors: Array<AudioEffect.Descriptor>? = null
    @Volatile
    private var lastReportedActive: Boolean = false
    @Volatile
    private var lastReportedSessionCount: Int = -1
    @Volatile
    private var lastReportedUsingDp: Boolean = false
    @Volatile
    private var lastReportedUsingWoofer: Boolean = false
    @Volatile
    private var lastReportedBtOpt: Boolean = false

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

    fun onSessionOpened(sessionId: Int) {
        bassEngine.onAudioSessionOpened(sessionId)
        refreshCapabilities()
    }

    fun onSessionClosed(sessionId: Int) {
        bassEngine.onAudioSessionClosed(sessionId)
        refreshCapabilities()
    }

    fun refreshCapabilities(forceProbe: Boolean = false) {
        val descriptors = if (!forceProbe && cachedDescriptors != null) {
            cachedDescriptors!!
        } else {
            val probed = runCatching { AudioEffect.queryEffects() }.getOrNull() ?: emptyArray()
            cachedDescriptors = probed
            probed
        }

        val bassDesc = descriptors.firstOrNull { it.type == UUID_BASS_BOOST }
        val eqDesc = descriptors.firstOrNull { it.type == UUID_EQUALIZER }
        val loudDesc = descriptors.firstOrNull { it.type == UUID_LOUDNESS }
        val dynDesc = descriptors.firstOrNull { it.type == UUID_DYNAMICS }
        val visDesc = descriptors.firstOrNull { it.type == UUID_VISUALIZER }

        if (eqDesc != null && probedEqBandCount <= 0) {
            runCatching {
                val probe = Equalizer(0, 0)
                probedEqBandCount = probe.numberOfBands.toInt()
                probe.release()
            }
        }

        val engineState = bassEngine.telemetry.value
        if (engineState.isActive) {
            halVerifiedOnce = true
        }

        val eqBandCount = if (probedEqBandCount > 0) probedEqBandCount else 5
        val items = listOf(
            EffectCapabilityItem(
                name = "DynamicsProcessing (API 28+)",
                uuid = UUID_DYNAMICS.toString(),
                implementor = dynDesc?.implementor ?: "Not Present",
                isAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynDesc != null,
                attachedToSession = engineState.usingDynamicsProcessing,
                notes = when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> "Requires Android 9+ (API 28); Equalizer fallback used"
                    dynDesc != null && engineState.usingMultiBandCompressor -> "WooferCore 3-Way active: Pre-EQ + 4-band MBC + Post-EQ + A2DP Limiter"
                    dynDesc != null -> "Bluetooth-safe 4-band Pre-EQ + anti-mud Post-EQ + clean A2DP Limiter"
                    else -> "Not exposed by OEM audio HAL; Equalizer fallback active"
                }
            ),
            EffectCapabilityItem(
                name = "BassBoost (Android HAL)",
                uuid = UUID_BASS_BOOST.toString(),
                implementor = bassDesc?.implementor ?: "Not Present",
                isAvailable = bassDesc != null,
                attachedToSession = engineState.isActive && bassDesc != null,
                notes = if (bassDesc != null) {
                    if (engineState.bluetoothOptimized) {
                        "BT Speaker tuned: max sub punch (960 Deep / 1000 Ground Shaker) zero taper"
                    } else {
                        "Clean deep curve (up to 940 Deep / 1000 Ground Shaker)"
                    }
                } else "Missing in device audio_effects.xml"
            ),
            EffectCapabilityItem(
                name = "Graphic Equalizer",
                uuid = UUID_EQUALIZER.toString(),
                implementor = eqDesc?.implementor ?: "Not Present",
                isAvailable = eqDesc != null,
                attachedToSession = engineState.usingFallbackEqualizer,
                notes = if (eqDesc != null) "$eqBandCount hardware bands; +15 dB dominating sub-bass + crisp vocals" else "Hardware EQ absent in HAL"
            ),
            EffectCapabilityItem(
                name = "LoudnessEnhancer",
                uuid = UUID_LOUDNESS.toString(),
                implementor = loudDesc?.implementor ?: "Not Present",
                isAvailable = loudDesc != null,
                attachedToSession = engineState.usingDynamicsProcessing && loudDesc != null,
                notes = if (loudDesc != null) "Active on explicit player sessions (up to +14 dB makeup; bypassed on session 0)" else "Not reported by HAL"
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

        val anyHalSupported = bassDesc != null || eqDesc != null || dynDesc != null
        val mode = when {
            engineState.attachedSessions.any { it > 0 } -> AudioProcessingMode.GLOBAL_MIX_EFFECT
            engineState.isActive || halVerifiedOnce -> AudioProcessingMode.GLOBAL_MIX_EFFECT
            anyHalSupported -> AudioProcessingMode.SESSION_EFFECT_ONLY
            else -> AudioProcessingMode.HARDWARE_UNSUPPORTED
        }

        val sessionLabel = when {
            engineState.attachedSessions.any { it > 0 } ->
                "App session(s) ${engineState.attachedSessions.filter { it > 0 }.joinToString(", ")}"
            engineState.usingSessionZeroFallback ->
                "Global mix safe Equalizer + BassBoost"
            else -> "Standby (ready for media session open broadcast)"
        }

        val summary = when (mode) {
            AudioProcessingMode.GLOBAL_MIX_EFFECT -> when {
                engineState.bluetoothOptimized && engineState.usingWooferCore && engineState.usingMultiBandCompressor ->
                    "WooferCore 3-Way + 4-band MBC ($sessionLabel): ported woofer sub, 275 Hz crossover pocket, forward mids & far-field vocals."
                engineState.bluetoothOptimized && engineState.usingWooferCore ->
                    "WooferCore 3-Way active ($sessionLabel): +15 dB woofer sub, tight 6.5 dB crossover cap, strong mids & far-field vocal throw."
                engineState.bluetoothOptimized && engineState.usingDynamicsProcessing ->
                    "BassEngine BT Speaker Tuned ($sessionLabel): 36–50 Hz heavy sub-bass + 295 Hz mud cut + crystal vocal clarity + A2DP limiter."
                engineState.bluetoothOptimized ->
                    "BassEngine BT Speaker Tuned ($sessionLabel): balanced Equalizer + BassBoost + crisp vocal clarity for Bluetooth speakers."
                engineState.usingDynamicsProcessing ->
                    "BassEngine active ($sessionLabel): smooth glide, 4-band Pre-EQ + vocal clarity + Limiter."
                else ->
                    "BassEngine active ($sessionLabel): safe Equalizer + BassBoost + vocal clarity."
            }
            AudioProcessingMode.SESSION_EFFECT_ONLY ->
                "AudioEffect HAL ready ($sessionLabel) on ${com.example.phantom.PhantomCapabilityProbe.formatDeviceName(Build.MANUFACTURER, Build.MODEL)}."
            AudioProcessingMode.HARDWARE_UNSUPPORTED ->
                "System AudioEffect HAL unavailable on ${Build.MODEL}."
        }

        val cleanMfg = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val cleanModel = if (Build.MODEL.startsWith(cleanMfg, ignoreCase = true) && cleanMfg.isNotBlank()) {
            Build.MODEL.removePrefix(cleanMfg).trim().ifBlank { Build.MODEL }
        } else Build.MODEL

        _report.value = AudioCompatibilityReport(
            deviceManufacturer = cleanMfg,
            deviceModel = cleanModel,
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            processingMode = mode,
            bassBoostSupported = bassDesc != null,
            equalizerSupported = eqDesc != null,
            equalizerBandCount = eqBandCount,
            loudnessEnhancerSupported = loudDesc != null,
            dynamicsProcessingSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dynDesc != null,
            visualizerSupported = visDesc != null,
            globalMixAttachable = engineState.isActive,
            effects = items,
            summaryNote = summary
        )
    }

    /**
     * Syncs BassEngine & session AudioEffects. When bassState.isEnabled is false,
     * kills and releases all attached effects immediately.
     */
    fun syncExternalEffects(
        bassState: BassEngineState,
        eqState: EqualizerState,
        volumeState: VolumeEngineState,
        protectionConfig: ProtectionConfig = ProtectionConfig(),
        isBluetoothOutput: Boolean = false,
        compatibilityEqualizerMode: Boolean = false,
        isBluetoothSpeaker: Boolean = isBluetoothOutput
    ): ExternalSyncTelemetry {
        val wasEnabled = lastReportedActive
        if (!bassState.isEnabled) {
            bassEngine.disableAndReleaseAll()
            if (wasEnabled) {
                lastReportedActive = false
                refreshCapabilities()
            }
            return ExternalSyncTelemetry(
                appliedBoostDb = 0f,
                configuredBassLoad = 0f,
                isLimitingActive = false
            )
        }

        val nightScale = if (bassState.nightMode) 0.65f else 1.0f
        val boost01 = ((bassState.intensityPercent / 100f) * nightScale).coerceIn(0f, 1f)
        val isDeepProfile = bassState.activeProfile == BassProfile.DEEP_BASS ||
            bassState.activeProfile == BassProfile.ULTRA_DEEP ||
            bassState.activeProfile == BassProfile.CINEMA_BASS ||
            bassState.activeProfile == BassProfile.CLUB_BASS
        val normalLevel01 = (volumeState.volumeBoosterPercent.coerceIn(0, 100) / 100f)
        val normalLevelLiftDb = normalLevel01 * (if (isBluetoothSpeaker) 5.5f else 4.2f)
        val boosterExtraDb = normalLevelLiftDb +
            ((volumeState.volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * (if (isBluetoothSpeaker) 10.5f else 7.5f) +
            (volumeState.enhancedGainDb * (if (isBluetoothSpeaker) 0.42f else 0.35f))

        val userFreqs = eqState.bandMode.frequenciesHz
        val userGains = FloatArray(userFreqs.size) { idx ->
            val raw = eqState.bandGainsDb.getOrElse(idx) { 0f }
            if (eqState.conflictGuardActive && userFreqs[idx] <= 160f && raw > 0f) {
                (raw + eqState.conflictCompensationDb).coerceAtLeast(0f)
            } else {
                raw
            }
        }

        bassEngine.updateConfiguration(
            enabled = true,
            boost01 = boost01,
            centerHz = bassState.centerHz,
            extraVolumeGainDb = boosterExtraDb,
            protectionEnabled = protectionConfig.limiterEnabled,
            limiterThresholdDb = protectionConfig.limiterCeilingDb.coerceIn(-4.0f, -0.2f),
            userEqEnabled = eqState.isEnabled,
            userEqFreqsHz = userFreqs.toFloatArray(),
            userEqGainsDb = userGains,
            isBluetoothOutput = isBluetoothOutput,
            groundShakerMode = bassState.groundShakerMode,
            compatibilityEqualizerMode = compatibilityEqualizerMode,
            deepBassMode = isDeepProfile,
            vocalClarityEnabled = bassState.smartVocalClarity,
            isBluetoothSpeaker = isBluetoothSpeaker,
            wooferCoreEnabled = bassState.wooferCoreEnabled,
            wooferProjectionPercent = bassState.wooferProjectionPercent
        )

        val engineState = bassEngine.telemetry.value
        val stateSignatureChanged = lastReportedActive != engineState.isActive ||
            lastReportedSessionCount != engineState.attachedSessions.size ||
            lastReportedUsingDp != engineState.usingDynamicsProcessing ||
            lastReportedUsingWoofer != engineState.usingWooferCore ||
            lastReportedBtOpt != engineState.bluetoothOptimized
        if (stateSignatureChanged) {
            lastReportedActive = engineState.isActive
            lastReportedSessionCount = engineState.attachedSessions.size
            lastReportedUsingDp = engineState.usingDynamicsProcessing
            lastReportedUsingWoofer = engineState.usingWooferCore
            lastReportedBtOpt = engineState.bluetoothOptimized
            refreshCapabilities()
        }

        val appliedBassDb = when {
            isBluetoothSpeaker && bassState.wooferCoreEnabled && bassState.groundShakerMode -> (30.5f + 19.5f) * boost01
            isBluetoothSpeaker && bassState.wooferCoreEnabled && isDeepProfile -> (28.8f + 18.8f) * boost01
            isBluetoothSpeaker && bassState.wooferCoreEnabled -> (25.5f + 18.0f) * boost01
            isBluetoothSpeaker && bassState.groundShakerMode -> (22.5f + 15.8f) * boost01
            isBluetoothSpeaker && isDeepProfile -> (20.5f + 13.8f) * boost01
            isBluetoothSpeaker -> (15.0f + 9.3f) * boost01
            bassState.groundShakerMode -> (19.5f + 14.8f) * boost01
            isDeepProfile -> (17.5f + 13.2f) * boost01
            else -> (9.0f + 4.5f) * boost01
        }
        val bassLoad = (boost01 * when {
            bassState.groundShakerMode -> if (isBluetoothSpeaker) 0.96f else 0.94f
            isDeepProfile -> if (isBluetoothSpeaker) 0.92f else 0.88f
            else -> 0.72f
        }).coerceIn(0.10f, 0.96f)
        return ExternalSyncTelemetry(
            appliedBoostDb = appliedBassDb + boosterExtraDb,
            configuredBassLoad = bassLoad,
            isLimitingActive = protectionConfig.limiterEnabled && (boost01 > 0.35f || boosterExtraDb > 0.5f || bassState.groundShakerMode)
        )
    }

    data class ExternalSyncTelemetry(
        val appliedBoostDb: Float = 0f,
        val configuredBassLoad: Float = 0f,
        val isLimitingActive: Boolean = false
    )

    fun releaseEffects() {
        bassEngine.disableAndReleaseAll()
        refreshCapabilities()
    }
}
