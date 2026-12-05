package com.example

import android.content.Context
import com.example.audio.AudioCompatibilityManager
import com.example.audio.AudioRoutingManager
import com.example.audio.AudioVisualizer
import com.example.audio.BluetoothManager
import com.example.data.SettingsRepository
import com.example.data.SpeakerProfileManager
import com.example.data.db.BassForgeDatabase
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.BassProfile
import com.example.domain.model.CustomBassParams
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.SpeakerProfile
import com.example.dsp.BassCalibrationToneGenerator
import com.example.dsp.BassDSPProcessor
import com.example.dsp.EqualizerProcessor
import com.example.dsp.SpeakerProtectionEngine
import com.example.dsp.VolumeEnhancementEngine
import com.example.media.BassMediaSessionManager
import com.example.media.OfflineMusicPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Central Dependency Container coordinating all 12 independent BASSFORGE X modules.
 */
class BassForgeContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // 1. Persistence & Settings
    val database = BassForgeDatabase.getInstance(appContext)
    val settingsRepository = SettingsRepository(appContext)
    val speakerProfileManager = SpeakerProfileManager(database.speakerProfileDao())

    // 2. DSP & Protection Pipeline
    val speakerProtectionEngine = SpeakerProtectionEngine()
    val bassDspProcessor = BassDSPProcessor(speakerProtectionEngine)
    val equalizerProcessor = EqualizerProcessor()
    val volumeEnhancementEngine = VolumeEnhancementEngine(appContext)
    val calibrationToneGenerator = BassCalibrationToneGenerator(speakerProtectionEngine, appScope)

    // 3. Hardware, Routing, Compatibility, Bluetooth, Visualizer
    val audioRoutingManager = AudioRoutingManager(appContext)
    val bluetoothManager = BluetoothManager(appContext, audioRoutingManager)
    val audioCompatibilityManager = AudioCompatibilityManager()
    val audioVisualizer = AudioVisualizer(appContext)

    // 4. Media & Offline Player
    val mediaSessionManager = BassMediaSessionManager(appContext)
    val offlineMusicPlayer = OfflineMusicPlayer(
        context = appContext,
        bassDspProcessor = bassDspProcessor,
        equalizerProcessor = equalizerProcessor,
        volumeEngine = volumeEnhancementEngine,
        protectionEngine = speakerProtectionEngine,
        visualizer = audioVisualizer,
        scope = appScope
    )

    private var initialized = false
    private var profileSaveJob: Job? = null
    private var externalSyncJob: Job? = null
    private var lastExternalSyncMs: Long = 0L

    fun initializeEngines() {
        if (initialized) return
        initialized = true

        audioCompatibilityManager.refreshCapabilities(internalPlayerActive = false)
        equalizerProcessor.setHardwareBandCount(audioCompatibilityManager.report.value.equalizerBandCount)
        equalizerProcessor.notifyBassEngineActive(bassDspProcessor.state.value.isEnabled)

        audioRoutingManager.startMonitoring { snapshot ->
            appScope.launch {
                onOutputRouteChanged(snapshot)
            }
        }

        bluetoothManager.start(
            onNoisyDisconnect = {
                offlineMusicPlayer.pause()
            },
            onConnected = { _, _ ->
                appScope.launch {
                    val settings = settingsRepository.settingsFlow.first()
                    if (settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
                        val hasPlayback = offlineMusicPlayer.state.value.isPlaying ||
                            mediaSessionManager.state.value.isPlaying
                        if (hasPlayback) {
                            toggleBassEnabled(true)
                        }
                    }
                }
            }
        )

        mediaSessionManager.startMonitoring { _ ->
            appScope.launch {
                val settings = settingsRepository.settingsFlow.first()
                val route = audioRoutingManager.activeDevice.value
                if (route.isBluetooth && settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
                    toggleBassEnabled(true)
                }
                if (settings.foregroundServiceEnabled) {
                    com.example.service.BassForgeAudioService.startOrUpdate(appContext)
                }
                syncExternalEffectsIfNeeded()
            }
        }

        offlineMusicPlayer.setOnPlaybackStateChangedListener { isPlaying ->
            appScope.launch {
                audioCompatibilityManager.refreshCapabilities(internalPlayerActive = isPlaying)
                if (isPlaying) {
                    val settings = settingsRepository.settingsFlow.first()
                    val route = audioRoutingManager.activeDevice.value
                    if (route.isBluetooth && settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
                        toggleBassEnabled(true)
                    }
                    if (settings.foregroundServiceEnabled) {
                        com.example.service.BassForgeAudioService.startOrUpdate(appContext)
                    }
                }
                syncExternalEffectsIfNeeded()
            }
        }

        // Load initial profile for current active route
        appScope.launch {
            onOutputRouteChanged(audioRoutingManager.activeDevice.value)
        }
    }

    fun ensureForegroundServiceIfEnabled() {
        appScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            if (settings.foregroundServiceEnabled &&
                (bassDspProcessor.state.value.isEnabled ||
                    offlineMusicPlayer.state.value.isPlaying ||
                    mediaSessionManager.state.value.isPlaying)
            ) {
                com.example.service.BassForgeAudioService.startOrUpdate(appContext)
            }
        }
    }

    private suspend fun onOutputRouteChanged(snapshot: AudioDeviceSnapshot) {
        val settings = settingsRepository.settingsFlow.first()
        if (settings.autoRestoreSpeakerProfile) {
            val profile = speakerProfileManager.loadOrCreateForDevice(snapshot)
            applyProfileToEngines(profile)
        }
        if (snapshot.isBluetooth && settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
            val hasPlayback = offlineMusicPlayer.state.value.isPlaying ||
                mediaSessionManager.state.value.isPlaying
            if (hasPlayback) {
                toggleBassEnabled(true)
            }
        }
        syncExternalEffectsIfNeeded()
    }

    fun applyProfileToEngines(profile: SpeakerProfile) {
        speakerProtectionEngine.updateConfig(profile.protectionConfig)
        bassDspProcessor.applyProfileConfig(
            enabled = profile.bassEnabled,
            profile = profile.bassProfile,
            intensityPercent = profile.bassIntensityPercent,
            safeHighPassHz = profile.safeHighPassHz,
            maxSafeGainDb = profile.deviceType.maxSafeBassGainDb,
            smartBassAdaptation = profile.smartBassAdaptation,
            smartVocalClarity = profile.smartVocalClarity,
            cinemaMode = profile.cinemaMode,
            nightMode = profile.nightMode
        )
        equalizerProcessor.applyProfileConfig(
            enabled = profile.eqEnabled,
            preset = profile.eqPreset,
            bandMode = profile.eqBandMode,
            gainsDb = profile.eqGainsDb
        )
        equalizerProcessor.notifyBassEngineActive(profile.bassEnabled)
        volumeEnhancementEngine.applyProfileSettings(
            normalGainPercent = profile.normalGainPercent,
            enhancedGainDb = profile.enhancedGainDb
        )
        syncExternalEffectsIfNeeded()
    }

    fun syncExternalEffectsIfNeeded() {
        val internalPlaying = offlineMusicPlayer.state.value.isPlaying
        audioCompatibilityManager.syncExternalEffects(
            internalPlayerActive = internalPlaying,
            bassState = bassDspProcessor.state.value,
            eqState = equalizerProcessor.state.value,
            volumeState = volumeEnhancementEngine.state.value,
            protectionConfig = speakerProtectionEngine.config.value
        )
        lastExternalSyncMs = android.os.SystemClock.elapsedRealtime()
    }

    private fun scheduleExternalEffectsSync() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastExternalSyncMs >= 45L) {
            externalSyncJob?.cancel()
            syncExternalEffectsIfNeeded()
        } else if (externalSyncJob?.isActive != true) {
            externalSyncJob = appScope.launch {
                delay(45L)
                syncExternalEffectsIfNeeded()
            }
        }
    }

    private fun scheduleProfileUpdate(transform: (SpeakerProfile) -> SpeakerProfile) {
        profileSaveJob?.cancel()
        profileSaveJob = appScope.launch {
            delay(280L)
            speakerProfileManager.saveCurrentProfileUpdate(transform)
        }
    }

    fun toggleBassEnabled(enabled: Boolean) {
        bassDspProcessor.setEnabled(enabled)
        equalizerProcessor.notifyBassEngineActive(enabled)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(bassEnabled = enabled) }
        }
        syncExternalEffectsIfNeeded()
    }

    fun selectBassProfile(profile: BassProfile) {
        bassDspProcessor.setProfile(profile)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(bassProfile = profile) }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setBassIntensity(percent: Int) {
        bassDspProcessor.setIntensityPercent(percent)
        scheduleProfileUpdate { it.copy(bassIntensityPercent = percent.coerceIn(0, 100)) }
        scheduleExternalEffectsSync()
    }

    fun updateCustomBassParams(params: CustomBassParams) {
        bassDspProcessor.updateCustomParams(params)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate {
                it.copy(bassProfile = BassProfile.CUSTOM_BASS, safeHighPassHz = params.highPassCutoffHz)
            }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setSafeHighPassCutoff(cutoffHz: Float) {
        bassDspProcessor.setSafeHighPassHz(cutoffHz)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(safeHighPassHz = cutoffHz) }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setSmartModes(
        adaptation: Boolean? = null,
        vocalClarity: Boolean? = null,
        cinema: Boolean? = null,
        night: Boolean? = null
    ) {
        adaptation?.let { bassDspProcessor.setSmartBassAdaptation(it) }
        vocalClarity?.let { bassDspProcessor.setSmartVocalClarity(it) }
        cinema?.let { bassDspProcessor.setCinemaMode(it) }
        night?.let { bassDspProcessor.setNightMode(it) }
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { current ->
                current.copy(
                    smartBassAdaptation = adaptation ?: current.smartBassAdaptation,
                    smartVocalClarity = vocalClarity ?: current.smartVocalClarity,
                    cinemaMode = cinema ?: current.cinemaMode,
                    nightMode = night ?: current.nightMode
                )
            }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setEqEnabled(enabled: Boolean) {
        equalizerProcessor.setEnabled(enabled)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(eqEnabled = enabled) }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setEqBandMode(mode: EqBandMode) {
        equalizerProcessor.setBandMode(mode)
        val state = equalizerProcessor.state.value
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate {
                it.copy(eqBandMode = mode, eqGainsDb = state.bandGainsDb)
            }
        }
        syncExternalEffectsIfNeeded()
    }

    fun selectEqPreset(preset: EqPreset) {
        equalizerProcessor.selectPreset(preset)
        val state = equalizerProcessor.state.value
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate {
                it.copy(eqPreset = preset, eqGainsDb = state.bandGainsDb)
            }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setEqBandGain(index: Int, gainDb: Float) {
        equalizerProcessor.setBandGain(index, gainDb)
        val state = equalizerProcessor.state.value
        scheduleProfileUpdate {
            it.copy(eqPreset = EqPreset.CUSTOM, eqGainsDb = state.bandGainsDb)
        }
        scheduleExternalEffectsSync()
    }

    fun setEnhancedVolumeGain(gainDb: Float) {
        volumeEnhancementEngine.setEnhancedGainDb(gainDb)
        scheduleProfileUpdate { it.copy(enhancedGainDb = gainDb.coerceIn(0f, 24f)) }
        scheduleExternalEffectsSync()
    }

    fun setNormalGainPercent(percent: Int) {
        volumeEnhancementEngine.setNormalGainPercent(percent)
        scheduleProfileUpdate { it.copy(normalGainPercent = percent.coerceIn(0, 100)) }
        scheduleExternalEffectsSync()
    }

    fun updateProtectionConfig(config: ProtectionConfig) {
        speakerProtectionEngine.updateConfig(config)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(protectionConfig = config) }
        }
        syncExternalEffectsIfNeeded()
    }
}
