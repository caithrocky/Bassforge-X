package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BassForgeApplication
import com.example.data.AppSettings
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.BassProfile
import com.example.domain.model.CustomBassParams
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.SpeakerProfile
import com.example.service.BassForgeAudioService
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BassForgeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as BassForgeApplication).container

    val bassState = container.bassDspProcessor.state
    val eqState = container.equalizerProcessor.state
    val volumeState = container.volumeEnhancementEngine.state
    val protectionConfig = container.speakerProtectionEngine.config
    val protectionTelemetry = container.speakerProtectionEngine.telemetry
    val calibrationState = container.calibrationToneGenerator.state

    val bluetoothState = container.bluetoothManager.state
    val audioSplitState = container.audioSplitManager.state
    val connectedDevices = container.audioRoutingManager.connectedDevices
    val activeDevice = container.audioRoutingManager.activeDevice
    val compatibilityReport = container.audioCompatibilityManager.report
    val bassEngineTelemetry = container.bassEngine.telemetry
    val visualizerFrame = container.audioVisualizer.frame
    val externalMediaState = container.mediaSessionManager.state
    val activeSpeakerProfile = container.speakerProfileManager.activeProfile
    val phantomModeController = container.phantomModeController
    val phantomCapabilityReport = container.phantomCapabilityReport
    val phantomAutoEnterInApp = container.phantomAutoEnterInApp
    val phantomAutoExitInApp = container.phantomAutoExitInApp

    val savedProfiles: StateFlow<List<SpeakerProfile>> = container.speakerProfileManager.allProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<AppSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    fun refreshSystemTelemetry() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            container.volumeEnhancementEngine.refreshSystemVolume()
            container.bluetoothManager.refreshState()
            container.audioRoutingManager.refreshDevices(
                bluetoothState.value.connectedDeviceName,
                bluetoothState.value.connectedDeviceAddress
            )
            container.mediaSessionManager.refreshSessions()
            container.audioCompatibilityManager.refreshCapabilities()
            container.refreshExternalVisualizer()
        }
    }

    // --- Bass Engine ---
    fun toggleBass(enabled: Boolean) {
        container.toggleBassEnabled(enabled)
    }

    fun selectBassProfile(profile: BassProfile) = container.selectBassProfile(profile)
    fun setBassIntensity(percent: Int) = container.setBassIntensity(percent)
    fun setCenterHz(centerHz: Float) = container.setCenterHz(centerHz)
    fun updateCustomBass(params: CustomBassParams) = container.updateCustomBassParams(params)
    fun setSafeHighPassHz(hz: Float) = container.setSafeHighPassCutoff(hz)

    fun setSmartAdaptation(enabled: Boolean) = container.setSmartModes(adaptation = enabled)
    fun setSmartVocalClarity(enabled: Boolean) = container.setSmartModes(vocalClarity = enabled)
    fun setCinemaMode(enabled: Boolean) = container.setSmartModes(cinema = enabled)
    fun setNightMode(enabled: Boolean) = container.setSmartModes(night = enabled)
    fun setGroundShakerMode(enabled: Boolean) = container.setSmartModes(groundShaker = enabled)
    fun setWooferCoreEnabled(enabled: Boolean) = container.setWooferCoreEnabled(enabled)
    fun setWooferProjectionPercent(percent: Int) = container.setWooferProjectionPercent(percent)

    // --- Equalizer ---
    fun setEqEnabled(enabled: Boolean) = container.setEqEnabled(enabled)
    fun setEqBandMode(mode: EqBandMode) = container.setEqBandMode(mode)
    fun selectEqPreset(preset: EqPreset) = container.selectEqPreset(preset)
    fun setEqBandGain(index: Int, gainDb: Float) = container.setEqBandGain(index, gainDb)

    // --- Volume & Protection ---
    fun setNormalGainPercent(percent: Int) = container.setNormalGainPercent(percent)
    fun setEnhancedGainDb(gainDb: Float) = container.setEnhancedVolumeGain(gainDb)
    fun setVolumeBoosterPercent(percent: Int) = container.setVolumeBoosterPercent(percent)
    fun setDynamicLoudness(enabled: Boolean) = container.volumeEnhancementEngine.setDynamicLoudness(enabled)
    fun setAutoLevelBalance(enabled: Boolean) = container.volumeEnhancementEngine.setAutoLevelBalance(enabled)
    fun setCompressionAmount(amount: Float) = container.volumeEnhancementEngine.setCompressionAmount(amount)
    fun updateProtectionConfig(config: ProtectionConfig) = container.updateProtectionConfig(config)
    fun resetProtectionCounters() = container.speakerProtectionEngine.resetCounters()
    fun refreshSystemVolume() = container.volumeEnhancementEngine.refreshSystemVolume()

    // --- Calibration / Test Tone ---
    fun playCalibrationTone(freqHz: Float) = container.calibrationToneGenerator.playTestTone(freqHz)
    fun playCalibrationSweep(startHz: Float = 20f, endHz: Float = 200f) =
        container.calibrationToneGenerator.playLogSweep(startHz = startHz, endHz = endHz)
    fun stopCalibrationTone() = container.calibrationToneGenerator.stop()

    // --- Frequency Response Eval ---
    fun totalMagnitudeDbAt(freqHz: Double): Double {
        return container.bassDspProcessor.magnitudeDbAt(freqHz) +
            container.equalizerProcessor.magnitudeDbAt(freqHz)
    }

    // --- External Media Transport ---
    fun toggleExternalPlayPause() = container.mediaSessionManager.togglePlayPause()
    fun externalPlay() = container.mediaSessionManager.play()
    fun externalPause() = container.mediaSessionManager.pause()
    fun externalNext() = container.mediaSessionManager.skipToNext()
    fun externalPrev() = container.mediaSessionManager.skipToPrevious()

    // --- Devices & Profiles ---
    fun selectProfileManually(profile: SpeakerProfile) {
        viewModelScope.launch {
            val loaded = container.speakerProfileManager.selectProfileManually(profile)
            container.applyProfileToEngines(loaded)
        }
    }

    fun selectProfileForDevice(device: AudioDeviceSnapshot) {
        viewModelScope.launch {
            val loaded = container.speakerProfileManager.loadOrCreateForDevice(device)
            container.applyProfileToEngines(loaded)
        }
    }

    fun renameProfile(deviceKey: String, newName: String) {
        viewModelScope.launch {
            container.speakerProfileManager.renameProfile(deviceKey, newName)
        }
    }

    fun deleteProfile(deviceKey: String) {
        viewModelScope.launch {
            container.speakerProfileManager.deleteProfile(deviceKey)
        }
    }

    fun resetProfile(deviceKey: String) {
        viewModelScope.launch {
            val reset = container.speakerProfileManager.resetProfileToRecommended(deviceKey)
            if (reset != null && activeSpeakerProfile.value.deviceKey == deviceKey) {
                container.applyProfileToEngines(reset)
            }
        }
    }

    fun setDeviceAudioSplit(deviceKey: String, enabled: Boolean) {
        container.setDeviceAudioSplit(deviceKey, enabled)
    }

    // --- Settings ---
    fun setAutoActivateOnBluetooth(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.setAutoActivateOnBluetooth(enabled) }
    }

    fun setAutoRestoreSpeakerProfile(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.setAutoRestoreSpeakerProfile(enabled) }
    }

    fun setForegroundServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setForegroundServiceEnabled(enabled)
            container.ensureForegroundServiceIfEnabled()
        }
    }

    fun setManualOverride(enabled: Boolean) {
        container.bluetoothManager.setManualOverride(enabled)
        viewModelScope.launch { container.settingsRepository.setManualOverrideActive(enabled) }
    }

    fun setExternalVisualizerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setExternalVisualizerEnabled(enabled)
            container.audioVisualizer.startExternalSessionVisualizer(enabled)
        }
    }

    fun setCompatibilitySafeMode(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setCompatibilitySafeMode(enabled)
        }
    }

    fun setPhantomHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setPhantomHapticsEnabled(enabled)
        }
    }

    fun setPhantomSleepTriggerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setPhantomSleepTriggerEnabled(enabled)
        }
    }

    fun setPhantomKeepTouchAwakeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setPhantomKeepTouchAwakeEnabled(enabled)
        }
    }

    fun setPhantomSensorWakeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setPhantomSensorWakeEnabled(enabled)
        }
    }

    fun setPhantomAutoInactivityEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setPhantomAutoInactivityEnabled(enabled)
        }
    }

    fun setPhantomInactivityTimeoutSeconds(seconds: Int) {
        viewModelScope.launch {
            container.settingsRepository.setPhantomInactivityTimeoutSeconds(seconds)
        }
    }

    fun setInAppPhantomOpen(open: Boolean) {
        container.setInAppPhantomOpen(open)
    }

    fun setPhantomScreenActive(active: Boolean) {
        container.setPhantomScreenActive(active, fromInactivity = false)
    }

    fun onPhantomDismissed(exitedByUser: Boolean = true) {
        container.onPhantomDismissed(exitedByUser = exitedByUser, wakeFromSleep = false)
    }

    fun refreshOverlayWatcher() {
        container.refreshOverlayWatcher()
    }

    fun hasRecordAudioPermission(): Boolean = container.audioVisualizer.hasRecordAudioPermission()

    fun resetAllAppSettings() {
        viewModelScope.launch {
            container.settingsRepository.resetDefaults()
            container.speakerProfileManager.resetAllProfiles()
            val fresh = container.speakerProfileManager.loadOrCreateForDevice(activeDevice.value)
            container.applyProfileToEngines(fresh)
        }
    }
}
