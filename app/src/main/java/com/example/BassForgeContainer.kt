package com.example

import android.content.Context
import com.example.audio.AudioCompatibilityManager
import com.example.audio.AudioRoutingManager
import com.example.audio.AudioSessionReceiver
import com.example.audio.AudioVisualizer
import com.example.audio.BassEngine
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
import com.example.phantom.PhantomCapabilityProbe
import com.example.phantom.PhantomCapabilityReport
import com.example.phantom.PhantomGestureActivity
import com.example.phantom.PhantomModeController
import com.example.phantom.PhantomScreenOffReceiver
import com.example.phantom.PhantomSensorWakeMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Central Dependency Container coordinating BASSFORGE X audio modules.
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
    val bassEngine = BassEngine(appScope)
    val audioCompatibilityManager = AudioCompatibilityManager(bassEngine)
    val audioVisualizer = AudioVisualizer(appContext)
    private var appSessionReceiver: AudioSessionReceiver? = null
    private var volumeReceiver: android.content.BroadcastReceiver? = null
    private var phantomScreenOffReceiver: PhantomScreenOffReceiver? = null
    private var phantomSensorWakeMonitor: PhantomSensorWakeMonitor? = null

    // 4. External Media Session Monitoring & Phantom Mode
    val mediaSessionManager = BassMediaSessionManager(appContext)
    val phantomModeController = PhantomModeController(appScope)
    val phantomCapabilityReport: PhantomCapabilityReport by lazy {
        PhantomCapabilityProbe.probe(appContext)
    }

    private var initialized = false
    @Volatile
    var isAppOpened: Boolean = false
        private set
    private var profileSaveJob: Job? = null
    private var externalSyncJob: Job? = null
    private var lastExternalSyncMs: Long = 0L
    @Volatile
    private var lastSyncTelemetry = AudioCompatibilityManager.ExternalSyncTelemetry()
    @Volatile
    private var lastTelemetryUpdateMs: Long = 0L
    @Volatile
    private var liveVisBassLoad: Float = 0f
    @Volatile
    private var liveVisOutputDb: Float = -60f
    @Volatile
    private var liveVisActive: Boolean = false
    @Volatile
    private var liveVisTimestampMs: Long = 0L
    @Volatile
    private var compatibilitySafeModeCached: Boolean = false
    @Volatile
    private var phantomSleepTriggerCached: Boolean = true
    @Volatile
    private var phantomKeepTouchAwakeCached: Boolean = false
    @Volatile
    private var phantomSensorWakeCached: Boolean = true

    fun onAppOpened() {
        isAppOpened = true
        initializeEngines()
    }

    fun onAppClosed() {
        isAppOpened = false
        initialized = false
        profileSaveJob?.cancel()
        externalSyncJob?.cancel()

        bassDspProcessor.setEnabled(false)
        equalizerProcessor.notifyBassEngineActive(false)
        syncExternalEffectsIfNeeded()

        appSessionReceiver?.unregister(appContext)
        appSessionReceiver = null
        volumeReceiver?.let { runCatching { appContext.unregisterReceiver(it) } }
        volumeReceiver = null
        phantomScreenOffReceiver?.unregister(appContext)
        phantomScreenOffReceiver = null
        phantomSensorWakeMonitor?.stop()
        phantomSensorWakeMonitor = null
        calibrationToneGenerator.onAudioSessionOpened = null
        calibrationToneGenerator.onAudioSessionClosed = null
        calibrationToneGenerator.stop()

        audioVisualizer.stopExternalVisualizer()
        bluetoothManager.stop()
        mediaSessionManager.stopMonitoring()
        audioRoutingManager.stopMonitoring()
        phantomModeController.reset()
        com.example.service.BassForgeAudioService.stopForegroundService(appContext)
    }

    fun onAudioSessionOpened(sessionId: Int) {
        audioCompatibilityManager.onSessionOpened(sessionId)
        syncExternalEffectsIfNeeded()
    }

    fun onAudioSessionClosed(sessionId: Int) {
        audioCompatibilityManager.onSessionClosed(sessionId)
        syncExternalEffectsIfNeeded()
    }

    fun initializeEngines() {
        if (initialized) return
        initialized = true

        // Always start OFF when freshly launched or re-opened after being closed
        bassDspProcessor.setEnabled(false)
        audioCompatibilityManager.refreshCapabilities()
        equalizerProcessor.setHardwareBandCount(audioCompatibilityManager.report.value.equalizerBandCount)
        equalizerProcessor.notifyBassEngineActive(false)

        if (appSessionReceiver == null) {
            appSessionReceiver = AudioSessionReceiver(
                onSessionOpened = { sessionId, _ -> onAudioSessionOpened(sessionId) },
                onSessionClosed = { sessionId, _ -> onAudioSessionClosed(sessionId) }
            ).also { it.register(appContext) }
        }

        if (volumeReceiver == null) {
            volumeReceiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: android.content.Intent?) {
                    volumeEnhancementEngine.refreshSystemVolume()
                }
            }.also { receiver ->
                val filter = android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION")
                androidx.core.content.ContextCompat.registerReceiver(
                    appContext,
                    receiver,
                    filter,
                    androidx.core.content.ContextCompat.RECEIVER_EXPORTED
                )
            }
        }

        if (phantomSensorWakeMonitor == null) {
            phantomSensorWakeMonitor = PhantomSensorWakeMonitor(appContext) {
                val canWake = isAppOpened &&
                    phantomSleepTriggerCached &&
                    phantomSensorWakeCached &&
                    (bassDspProcessor.state.value.isEnabled || mediaSessionManager.state.value.isPlaying) &&
                    (PhantomCapabilityProbe.isDeviceLocked(appContext) || PhantomCapabilityProbe.isDeviceAsleep(appContext))
                if (canWake) {
                    PhantomGestureActivity.launchForSleep(appContext, fromSensorWake = true)
                }
            }
        }

        if (phantomScreenOffReceiver == null) {
            phantomScreenOffReceiver = PhantomScreenOffReceiver(
                onScreenOff = {
                    val shouldArm = isAppOpened &&
                        phantomSleepTriggerCached &&
                        (bassDspProcessor.state.value.isEnabled || mediaSessionManager.state.value.isPlaying)
                    if (shouldArm) {
                        phantomModeController.sleepNow()
                        if (phantomSensorWakeCached) {
                            phantomSensorWakeMonitor?.start()
                        }
                        if (phantomKeepTouchAwakeCached || PhantomCapabilityProbe.canDrawOverlays(appContext)) {
                            PhantomGestureActivity.launchForSleep(appContext, fromSensorWake = false)
                        }
                    }
                },
                onUserUnlocked = {
                    phantomSensorWakeMonitor?.stop()
                    phantomModeController.reset()
                }
            ).also { it.register(appContext) }
        }

        calibrationToneGenerator.onAudioSessionOpened = { sessionId ->
            onAudioSessionOpened(sessionId)
        }
        calibrationToneGenerator.onAudioSessionClosed = { sessionId ->
            onAudioSessionClosed(sessionId)
        }

        audioVisualizer.onTelemetrySample = { bassLoad, outputDb, active ->
            liveVisBassLoad = bassLoad
            liveVisOutputDb = outputDb
            liveVisActive = active
            liveVisTimestampMs = android.os.SystemClock.elapsedRealtime()
            val now = liveVisTimestampMs
            if (now - lastTelemetryUpdateMs >= 65L) {
                lastTelemetryUpdateMs = now
                pushProtectionTelemetry()
            }
        }

        audioRoutingManager.startMonitoring { snapshot ->
            appScope.launch {
                onOutputRouteChanged(snapshot)
            }
        }

        bluetoothManager.start(
            onNoisyDisconnect = { },
            onConnected = { _, _ ->
                appScope.launch {
                    if (!isAppOpened) return@launch
                    val settings = settingsRepository.settingsFlow.first()
                    if (settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
                        if (mediaSessionManager.state.value.isPlaying) {
                            toggleBassEnabled(true)
                        }
                    }
                }
            }
        )

        mediaSessionManager.startMonitoring { _ ->
            appScope.launch {
                if (!isAppOpened) return@launch
                val settings = settingsRepository.settingsFlow.first()
                val route = audioRoutingManager.activeDevice.value
                if (route.isBluetooth && settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
                    toggleBassEnabled(true)
                }
                ensureForegroundServiceIfEnabled()
                syncExternalEffectsIfNeeded()
            }
        }

        // Load saved speaker acoustic settings (while keeping master power OFF until user taps ON)
        appScope.launch {
            settingsRepository.settingsFlow.collect { s ->
                val changed = compatibilitySafeModeCached != s.compatibilitySafeMode
                compatibilitySafeModeCached = s.compatibilitySafeMode
                phantomSleepTriggerCached = s.phantomSleepTriggerEnabled
                phantomKeepTouchAwakeCached = s.phantomKeepTouchAwakeEnabled
                phantomSensorWakeCached = s.phantomSensorWakeEnabled
                if (!s.phantomSensorWakeEnabled || !s.phantomSleepTriggerEnabled) {
                    phantomSensorWakeMonitor?.stop()
                }
                if (changed && bassDspProcessor.state.value.isEnabled) {
                    syncExternalEffectsIfNeeded()
                }
            }
        }
        appScope.launch {
            onOutputRouteChanged(audioRoutingManager.activeDevice.value, preserveOffOnStartup = true)
            ensureForegroundServiceIfEnabled()
            val settings = settingsRepository.settingsFlow.first()
            compatibilitySafeModeCached = settings.compatibilitySafeMode
            phantomSleepTriggerCached = settings.phantomSleepTriggerEnabled
            phantomKeepTouchAwakeCached = settings.phantomKeepTouchAwakeEnabled
            phantomSensorWakeCached = settings.phantomSensorWakeEnabled
            audioVisualizer.startExternalSessionVisualizer(settings.externalVisualizerEnabled)
        }
    }

    fun refreshExternalVisualizer() {
        if (!isAppOpened) return
        appScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            audioVisualizer.startExternalSessionVisualizer(settings.externalVisualizerEnabled)
        }
    }

    fun ensureForegroundServiceIfEnabled() {
        appScope.launch {
            val settings = settingsRepository.settingsFlow.first()
            val shouldNotify = isAppOpened &&
                bassDspProcessor.state.value.isEnabled &&
                settings.foregroundServiceEnabled
            if (shouldNotify) {
                com.example.service.BassForgeAudioService.startOrUpdate(appContext)
            } else {
                com.example.service.BassForgeAudioService.stopForegroundService(appContext)
            }
        }
    }

    private suspend fun onOutputRouteChanged(
        snapshot: AudioDeviceSnapshot,
        preserveOffOnStartup: Boolean = false
    ) {
        val settings = settingsRepository.settingsFlow.first()
        val currentlyEnabled = bassDspProcessor.state.value.isEnabled
        if (settings.autoRestoreSpeakerProfile) {
            val profile = speakerProfileManager.loadOrCreateForDevice(snapshot)
            val effectiveEnabled = when {
                preserveOffOnStartup -> false
                currentlyEnabled -> true
                snapshot.isBluetooth && settings.autoActivateOnBluetooth && !settings.manualOverrideActive ->
                    mediaSessionManager.state.value.isPlaying
                else -> false
            }
            applyProfileToEngines(profile.copy(bassEnabled = effectiveEnabled))
        } else if (!preserveOffOnStartup && isAppOpened && snapshot.isBluetooth && settings.autoActivateOnBluetooth && !settings.manualOverrideActive) {
            if (mediaSessionManager.state.value.isPlaying) {
                toggleBassEnabled(true)
            }
        }
        syncExternalEffectsIfNeeded()
        ensureForegroundServiceIfEnabled()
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
            nightMode = profile.nightMode,
            centerHz = profile.selectedCenterHz,
            groundShakerMode = profile.groundShakerMode
        )
        bassDspProcessor.setVolumeBoosterPercent(profile.volumeBoosterPercent)
        equalizerProcessor.applyProfileConfig(
            enabled = profile.eqEnabled,
            preset = profile.eqPreset,
            bandMode = profile.eqBandMode,
            gainsDb = profile.eqGainsDb
        )
        equalizerProcessor.notifyBassEngineActive(profile.bassEnabled)
        volumeEnhancementEngine.applyProfileSettings(
            normalGainPercent = profile.normalGainPercent,
            enhancedGainDb = profile.enhancedGainDb,
            volumeBoosterPercent = profile.volumeBoosterPercent
        )
        syncExternalEffectsIfNeeded()
        ensureForegroundServiceIfEnabled()
    }

    fun syncExternalEffectsIfNeeded() {
        lastSyncTelemetry = audioCompatibilityManager.syncExternalEffects(
            bassState = bassDspProcessor.state.value,
            eqState = equalizerProcessor.state.value,
            volumeState = volumeEnhancementEngine.state.value,
            protectionConfig = speakerProtectionEngine.config.value,
            isBluetoothOutput = audioRoutingManager.activeDevice.value.isBluetooth,
            compatibilityEqualizerMode = compatibilitySafeModeCached
        )
        lastExternalSyncMs = android.os.SystemClock.elapsedRealtime()
        pushProtectionTelemetry()
    }

    private fun pushProtectionTelemetry() {
        val engineEnabled = bassDspProcessor.state.value.isEnabled
        if (!engineEnabled) {
            speakerProtectionEngine.updateExternalTelemetry(
                bassEnergyLoad = 0f,
                outputLevelDb = -60f,
                appliedBoostDb = 0f,
                isSignalActive = false,
                isLimitingHal = false,
                engineEnabled = false
            )
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val visFresh = (now - liveVisTimestampMs) < 1200L && liveVisActive
        val mediaPlaying = mediaSessionManager.state.value.isPlaying
        val isSignalActive = visFresh || mediaPlaying
        val syncT = lastSyncTelemetry

        val effectiveBassLoad = when {
            visFresh -> maxOf(liveVisBassLoad, syncT.configuredBassLoad * 0.72f)
            mediaPlaying -> syncT.configuredBassLoad
            else -> syncT.configuredBassLoad * 0.2f
        }
        val effectiveOutDb = when {
            visFresh -> liveVisOutputDb
            mediaPlaying -> -4.5f
            else -> -60f
        }

        speakerProtectionEngine.updateExternalTelemetry(
            bassEnergyLoad = effectiveBassLoad,
            outputLevelDb = effectiveOutDb,
            appliedBoostDb = syncT.appliedBoostDb,
            isSignalActive = isSignalActive,
            isLimitingHal = syncT.isLimitingActive,
            engineEnabled = true
        )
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
        ensureForegroundServiceIfEnabled()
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

    fun setCenterHz(centerHz: Float) {
        val clamped = centerHz.coerceIn(20f, 18000f)
        bassDspProcessor.setCenterHz(clamped)
        scheduleProfileUpdate { it.copy(selectedCenterHz = clamped) }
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
        night: Boolean? = null,
        groundShaker: Boolean? = null
    ) {
        adaptation?.let { bassDspProcessor.setSmartBassAdaptation(it) }
        vocalClarity?.let { bassDspProcessor.setSmartVocalClarity(it) }
        cinema?.let { bassDspProcessor.setCinemaMode(it) }
        night?.let { bassDspProcessor.setNightMode(it) }
        groundShaker?.let { bassDspProcessor.setGroundShakerMode(it) }
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { current ->
                current.copy(
                    smartBassAdaptation = adaptation ?: current.smartBassAdaptation,
                    smartVocalClarity = vocalClarity ?: current.smartVocalClarity,
                    cinemaMode = cinema ?: current.cinemaMode,
                    nightMode = night ?: current.nightMode,
                    groundShakerMode = groundShaker ?: current.groundShakerMode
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

    fun setVolumeBoosterPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 200)
        volumeEnhancementEngine.setVolumeBoosterPercent(clamped)
        bassDspProcessor.setVolumeBoosterPercent(clamped)
        scheduleProfileUpdate { it.copy(volumeBoosterPercent = clamped) }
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
