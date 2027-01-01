package com.example.data

import com.example.data.db.SpeakerProfileDao
import com.example.data.db.SpeakerProfileEntity
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.BassProfile
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.SpeakerProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

/**
 * Manages intelligent per-speaker configurations in local Room storage.
 * Automatically creates hardware-appropriate acoustic defaults, restores
 * last-used profiles when speakers reconnect, and supports rename/delete/reset.
 */
class SpeakerProfileManager(private val dao: SpeakerProfileDao) {

    val allProfiles: Flow<List<SpeakerProfile>> = dao.observeAllProfiles().map { list ->
        list.map { it.toDomain() }
    }

    private val _activeProfile = MutableStateFlow(
        recommendedProfileFor(
            deviceKey = "phone_speaker",
            deviceName = "Phone Speaker",
            deviceType = OutputDeviceType.PHONE_SPEAKER
        )
    )
    val activeProfile: StateFlow<SpeakerProfile> = _activeProfile.asStateFlow()

    suspend fun loadOrCreateForDevice(device: AudioDeviceSnapshot): SpeakerProfile {
        val existing = dao.getProfileByKey(device.deviceKey)?.toDomain()
        val resolved = if (existing != null) {
            existing.copy(lastUsedTimestamp = System.currentTimeMillis())
        } else {
            recommendedProfileFor(
                deviceKey = device.deviceKey,
                deviceName = device.deviceName,
                deviceType = device.deviceType
            )
        }
        dao.upsertProfile(resolved.toEntity())
        _activeProfile.value = resolved
        return resolved
    }

    suspend fun selectProfileManually(profile: SpeakerProfile): SpeakerProfile {
        val updated = profile.copy(lastUsedTimestamp = System.currentTimeMillis())
        dao.upsertProfile(updated.toEntity())
        _activeProfile.value = updated
        return updated
    }

    suspend fun saveCurrentProfileUpdate(transform: (SpeakerProfile) -> SpeakerProfile) {
        val updated = transform(_activeProfile.value).copy(
            lastUsedTimestamp = System.currentTimeMillis()
        )
        _activeProfile.value = updated
        dao.upsertProfile(updated.toEntity())
    }

    suspend fun renameProfile(deviceKey: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        val existing = dao.getProfileByKey(deviceKey)?.toDomain() ?: return
        val updated = existing.copy(deviceName = trimmed)
        dao.upsertProfile(updated.toEntity())
        if (_activeProfile.value.deviceKey == deviceKey) {
            _activeProfile.value = updated
        }
    }

    suspend fun deleteProfile(deviceKey: String) {
        dao.deleteProfile(deviceKey)
    }

    suspend fun setDeviceAudioSplit(deviceKey: String, enabled: Boolean): SpeakerProfile? {
        val existing = dao.getProfileByKey(deviceKey)?.toDomain() ?: return null
        val updated = existing.copy(
            audioSplitEnabled = enabled,
            lastUsedTimestamp = System.currentTimeMillis()
        )
        dao.upsertProfile(updated.toEntity())
        if (_activeProfile.value.deviceKey == deviceKey) {
            _activeProfile.value = updated
        }
        return updated
    }

    suspend fun resetProfileToRecommended(deviceKey: String): SpeakerProfile? {
        val existing = dao.getProfileByKey(deviceKey)?.toDomain() ?: return null
        val reset = recommendedProfileFor(
            deviceKey = existing.deviceKey,
            deviceName = existing.deviceName,
            deviceType = existing.deviceType
        )
        dao.upsertProfile(reset.toEntity())
        if (_activeProfile.value.deviceKey == deviceKey) {
            _activeProfile.value = reset
        }
        return reset
    }

    suspend fun resetAllProfiles() {
        dao.clearAll()
    }

    fun recommendedProfileFor(
        deviceKey: String,
        deviceName: String,
        deviceType: OutputDeviceType
    ): SpeakerProfile {
        val defaultIntensity = when (deviceType) {
            OutputDeviceType.BLUETOOTH_SPEAKER -> 100
            OutputDeviceType.BLUETOOTH_HEADPHONES -> 82
            OutputDeviceType.WIRED_HEADPHONES -> 78
            OutputDeviceType.USB_AUDIO -> 78
            OutputDeviceType.PHONE_SPEAKER -> 70
            OutputDeviceType.UNKNOWN -> 78
        }
        val defaultGainDb = when (deviceType) {
            OutputDeviceType.BLUETOOTH_SPEAKER -> 12.0f
            OutputDeviceType.PHONE_SPEAKER -> 5.0f
            else -> 5.0f
        }
        val defaultCenterHz = when (deviceType) {
            OutputDeviceType.BLUETOOTH_SPEAKER -> 40f
            OutputDeviceType.BLUETOOTH_HEADPHONES -> 48f
            else -> 65f
        }
        val defaultVolumeBooster = if (deviceType == OutputDeviceType.BLUETOOTH_SPEAKER) 135 else 100
        return SpeakerProfile(
            deviceKey = deviceKey,
            deviceName = deviceName,
            deviceType = deviceType,
            bassEnabled = false, // Starts OFF until user activates
            bassProfile = BassProfile.DEEP_BASS,
            bassIntensityPercent = defaultIntensity,
            enhancedGainDb = defaultGainDb,
            volumeBoosterPercent = defaultVolumeBooster,
            normalGainPercent = 100,
            eqEnabled = false, // Equalizer strictly OFF by default
            eqPreset = EqPreset.FLAT,
            eqBandMode = EqBandMode.TEN_BAND,
            eqGainsDb = EqPreset.FLAT.gainsForMode(EqBandMode.TEN_BAND),
            protectionConfig = ProtectionConfig(
                limiterEnabled = true,
                limiterCeilingDb = when (deviceType) {
                    OutputDeviceType.BLUETOOTH_SPEAKER -> -0.3f
                    OutputDeviceType.BLUETOOTH_HEADPHONES -> -0.8f
                    else -> -0.6f
                },
                compressionRatio = when (deviceType) {
                    OutputDeviceType.BLUETOOTH_SPEAKER -> 2.0f
                    OutputDeviceType.PHONE_SPEAKER -> 2.8f
                    else -> 2.4f
                },
                bassEnergyLimitRatio = when (deviceType) {
                    OutputDeviceType.BLUETOOTH_SPEAKER -> 0.94f
                    OutputDeviceType.PHONE_SPEAKER -> 0.78f
                    else -> 0.85f
                }
            ),
            smartBassAdaptation = true,
            smartVocalClarity = true,
            cinemaMode = false,
            nightMode = false,
            groundShakerMode = false,
            wooferCoreEnabled = true,
            wooferProjectionPercent = if (deviceType == OutputDeviceType.BLUETOOTH_SPEAKER) 90 else 72,
            selectedCenterHz = defaultCenterHz,
            safeHighPassHz = deviceType.recommendedHighPassHz,
            audioSplitEnabled = false
        )
    }

    private fun SpeakerProfileEntity.toDomain(): SpeakerProfile {
        val type = runCatching { OutputDeviceType.valueOf(deviceTypeName) }.getOrDefault(OutputDeviceType.UNKNOWN)
        val profile = runCatching { BassProfile.valueOf(bassProfileName) }.getOrDefault(BassProfile.DEEP_BASS)
        val preset = runCatching { EqPreset.valueOf(eqPresetName) }.getOrDefault(EqPreset.FLAT)
        val mode = runCatching { EqBandMode.valueOf(eqBandModeName) }.getOrDefault(EqBandMode.TEN_BAND)
        val gains = eqGainsCsv.split(',')
            .mapNotNull { it.toFloatOrNull() }
            .let { parsed ->
                if (parsed.size == mode.bandCount) parsed else preset.gainsForMode(mode)
            }
        return SpeakerProfile(
            deviceKey = deviceKey,
            deviceName = deviceName,
            deviceType = type,
            bassEnabled = bassEnabled,
            bassProfile = profile,
            bassIntensityPercent = bassIntensityPercent,
            enhancedGainDb = enhancedGainDb,
            volumeBoosterPercent = volumeBoosterPercent.coerceIn(0, 200),
            normalGainPercent = normalGainPercent,
            eqEnabled = eqEnabled,
            eqPreset = preset,
            eqBandMode = mode,
            eqGainsDb = gains,
            protectionConfig = ProtectionConfig(
                limiterEnabled = limiterEnabled,
                limiterCeilingDb = limiterCeilingDb,
                compressionRatio = compressionRatio,
                bassEnergyLimitRatio = bassEnergyLimitRatio,
                dcOffsetFilterEnabled = dcOffsetFilterEnabled,
                autoGainRecovery = autoGainRecovery,
                overloadWarningEnabled = overloadWarningEnabled
            ),
            smartBassAdaptation = smartBassAdaptation,
            smartVocalClarity = smartVocalClarity,
            cinemaMode = cinemaMode,
            nightMode = nightMode,
            groundShakerMode = groundShakerMode,
            wooferCoreEnabled = wooferCoreEnabled,
            wooferProjectionPercent = wooferProjectionPercent.coerceIn(0, 100),
            selectedCenterHz = selectedCenterHz,
            safeHighPassHz = safeHighPassHz,
            audioSplitEnabled = audioSplitEnabled,
            lastUsedTimestamp = lastUsedTimestamp
        )
    }

    private fun SpeakerProfile.toEntity(): SpeakerProfileEntity {
        return SpeakerProfileEntity(
            deviceKey = deviceKey,
            deviceName = deviceName,
            deviceTypeName = deviceType.name,
            bassEnabled = bassEnabled,
            bassProfileName = bassProfile.name,
            bassIntensityPercent = bassIntensityPercent,
            enhancedGainDb = enhancedGainDb,
            volumeBoosterPercent = volumeBoosterPercent,
            normalGainPercent = normalGainPercent,
            eqEnabled = eqEnabled,
            eqPresetName = eqPreset.name,
            eqBandModeName = eqBandMode.name,
            eqGainsCsv = eqGainsDb.joinToString(",") { String.format(java.util.Locale.US, "%.2f", it) },
            limiterEnabled = protectionConfig.limiterEnabled,
            limiterCeilingDb = protectionConfig.limiterCeilingDb,
            compressionRatio = protectionConfig.compressionRatio,
            bassEnergyLimitRatio = protectionConfig.bassEnergyLimitRatio,
            dcOffsetFilterEnabled = protectionConfig.dcOffsetFilterEnabled,
            autoGainRecovery = protectionConfig.autoGainRecovery,
            overloadWarningEnabled = protectionConfig.overloadWarningEnabled,
            smartBassAdaptation = smartBassAdaptation,
            smartVocalClarity = smartVocalClarity,
            cinemaMode = cinemaMode,
            nightMode = nightMode,
            groundShakerMode = groundShakerMode,
            wooferCoreEnabled = wooferCoreEnabled,
            wooferProjectionPercent = wooferProjectionPercent,
            selectedCenterHz = selectedCenterHz,
            safeHighPassHz = safeHighPassHz,
            audioSplitEnabled = audioSplitEnabled,
            lastUsedTimestamp = lastUsedTimestamp
        )
    }
}
