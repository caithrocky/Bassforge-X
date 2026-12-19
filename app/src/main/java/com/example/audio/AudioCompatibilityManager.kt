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

    fun refreshCapabilities() {
        val descriptors = runCatching { AudioEffect.queryEffects() }.getOrNull() ?: emptyArray()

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
                    dynDesc != null -> "Time-resolution 4-band Pre-EQ + headroom + 1ms/80ms Limiter (-2 dB)"
                    else -> "Not exposed by OEM audio HAL; Equalizer fallback active"
                }
            ),
            EffectCapabilityItem(
                name = "BassBoost (Android HAL)",
                uuid = UUID_BASS_BOOST.toString(),
                implementor = bassDesc?.implementor ?: "Not Present",
                isAvailable = bassDesc != null,
                attachedToSession = engineState.isActive && bassDesc != null,
                notes = if (bassDesc != null) "Adaptive strength up to 1000/1000 (Ground Shaker) & 900/1000 (Deep)" else "Missing in device audio_effects.xml"
            ),
            EffectCapabilityItem(
                name = "Graphic Equalizer",
                uuid = UUID_EQUALIZER.toString(),
                implementor = eqDesc?.implementor ?: "Not Present",
                isAvailable = eqDesc != null,
                attachedToSession = engineState.usingFallbackEqualizer,
                notes = if (eqDesc != null) "$eqBandCount hardware bands; reads getBandFreqRange() dynamically" else "Hardware EQ absent in HAL"
            ),
            EffectCapabilityItem(
                name = "LoudnessEnhancer",
                uuid = UUID_LOUDNESS.toString(),
                implementor = loudDesc?.implementor ?: "Not Present",
                isAvailable = loudDesc != null,
                attachedToSession = engineState.appliedLoudnessGainMb > 0,
                notes = when {
                    engineState.appliedLoudnessGainMb > 0 ->
                        String.format(java.util.Locale.US, "Active: +%.1f dB real volume lift", engineState.appliedLoudnessGainMb / 100f)
                    loudDesc != null -> "Standby — engages automatically for Volume Booster (>100%)"
                    else -> "Not reported by HAL"
                }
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
            AudioProcessingMode.GLOBAL_MIX_EFFECT ->
                if (engineState.usingDynamicsProcessing) {
                    "BassEngine active ($sessionLabel): smooth glide, 4-band Pre-EQ + 350Hz vocal clearance + Limiter."
                } else {
                    "BassEngine active ($sessionLabel): safe Equalizer + BassBoost + 350Hz vocal clearance."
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
        compatibilityEqualizerMode: Boolean = false
    ): ExternalSyncTelemetry {
        if (!bassState.isEnabled) {
            bassEngine.disableAndReleaseAll()
            refreshCapabilities()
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
        val boosterExtraDb = ((volumeState.volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * 14.0f +
            (volumeState.enhancedGainDb * 0.45f)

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
            limiterThresholdDb = minOf(BassEngine.DEFAULT_LIMITER_THRESHOLD_DB, protectionConfig.limiterCeilingDb),
            userEqEnabled = eqState.isEnabled,
            userEqFreqsHz = userFreqs.toFloatArray(),
            userEqGainsDb = userGains,
            isBluetoothOutput = isBluetoothOutput,
            groundShakerMode = bassState.groundShakerMode,
            compatibilityEqualizerMode = compatibilityEqualizerMode,
            deepProfileBoost = isDeepProfile,
            volumeBoosterPercent = volumeState.volumeBoosterPercent,
            enhancedGainDb = volumeState.enhancedGainDb
        )

        refreshCapabilities()

        val appliedBassDb = when {
            bassState.groundShakerMode -> (16.5f + 10.5f) * boost01
            isDeepProfile -> (13.5f + 7.5f) * boost01
            else -> (9.0f + 4.5f) * boost01
        }
        val bassLoad = (boost01 * when {
            bassState.groundShakerMode -> 0.94f
            isDeepProfile -> 0.86f
            else -> 0.78f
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
