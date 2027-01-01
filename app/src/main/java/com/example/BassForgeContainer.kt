package com.example

import android.content.Context
import com.example.audio.AudioCompatibilityManager
import com.example.audio.AudioRoutingManager
import com.example.audio.AudioSessionReceiver
import com.example.audio.AudioSplitManager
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
import android.os.PowerManager
import android.os.SystemClock
import com.example.phantom.PhantomBackgroundTouchWatcher
import com.example.phantom.PhantomCapabilityProbe
import com.example.phantom.PhantomCapabilityReport
import com.example.phantom.PhantomGestureActivity
import com.example.phantom.PhantomInactivityScheduler
import com.example.phantom.PhantomModeController
import com.example.phantom.PhantomScreenOffReceiver
import com.example.phantom.PhantomSensorWakeMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import kotlinx.coroutines.launch

/**
 * Central Dependency Container coordinating BASSFORGE X audio modules.
 */
class BassForgeContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "BassForgeAudioWorker").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val audioScope = CoroutineScope(SupervisorJob() + audioDispatcher)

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
    val audioSplitManager = AudioSplitManager(appContext)
    val bassEngine = BassEngine(audioScope)
    val audioCompatibilityManager = AudioCompatibilityManager(bassEngine)
    val audioVisualizer = AudioVisualizer(appContext)
    private var appSessionReceiver: AudioSessionReceiver? = null
    private var volumeReceiver: android.content.BroadcastReceiver? = null
    private var phantomScreenOffReceiver: PhantomScreenOffReceiver? = null
    private var phantomSensorWakeMonitor: PhantomSensorWakeMonitor? = null
    private var phantomBackgroundTouchWatcher: PhantomBackgroundTouchWatcher? = null
    private var powerDismissWakeLock: PowerManager.WakeLock? = null
    private var sleepHandoffWakeLock: PowerManager.WakeLock? = null
    private var powerResumeJob: Job? = null
    private var sleepLaunchJob: Job? = null
    private val systemAudioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager

    // 4. External Media Session Monitoring & Phantom Mode
    val mediaSessionManager = BassMediaSessionManager(appContext)
    val phantomModeController = PhantomModeController(appScope)
    val phantomCapabilityReport: PhantomCapabilityReport by lazy {
        PhantomCapabilityProbe.probe(appContext)
    }
    private val _phantomAutoEnterInApp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val phantomAutoEnterInApp: SharedFlow<Unit> = _phantomAutoEnterInApp.asSharedFlow()
    private val _phantomAutoExitInApp = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val phantomAutoExitInApp: SharedFlow<Unit> = _phantomAutoExitInApp.asSharedFlow()

    val phantomInactivityScheduler = PhantomInactivityScheduler(
        scope = appScope,
        initialTimeoutSeconds = PhantomInactivityScheduler.DEFAULT_TIMEOUT_SECONDS,
        onTimeout = { onPhantomInactivityTimeout() }
    )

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
    private var phantomKeepTouchAwakeCached: Boolean = true
    @Volatile
    private var phantomSensorWakeCached: Boolean = true
    @Volatile
    private var phantomAutoInactivityCached: Boolean = true
    @Volatile
    private var phantomInactivityTimeoutCached: Int = PhantomInactivityScheduler.DEFAULT_TIMEOUT_SECONDS
    @Volatile
    private var isPhantomScreenActive: Boolean = false
    @Volatile
    private var isPhantomActivityShowing: Boolean = false
    @Volatile
    private var isPhantomInAppRoute: Boolean = false
    @Volatile
    private var isInactivityPhantomActive: Boolean = false
    @Volatile
    private var pendingInAppFromInactivity: Boolean = false
    @Volatile
    private var suppressSleepTriggerUntilMs: Long = 0L
    @Volatile
    private var lastUiForegroundMs: Long = 0L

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
        phantomBackgroundTouchWatcher?.detach()
        phantomBackgroundTouchWatcher = null
        phantomInactivityScheduler.stop()
        powerResumeJob?.cancel()
        powerResumeJob = null
        sleepLaunchJob?.cancel()
        sleepLaunchJob = null
        releasePowerDismissWakeLock()
        releaseSleepHandoffWakeLock()
        isPhantomScreenActive = false
        isPhantomActivityShowing = false
        isPhantomInAppRoute = false
        isInactivityPhantomActive = false
        calibrationToneGenerator.onAudioSessionOpened = null
        calibrationToneGenerator.onAudioSessionClosed = null
        calibrationToneGenerator.stop()

        audioVisualizer.stopExternalVisualizer()
        audioSplitManager.stop()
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
                val systemMusic = runCatching { systemAudioManager?.isMusicActive == true }.getOrDefault(false)
                val recentlyForeground = audioVisualizer.isUiForeground ||
                    (SystemClock.elapsedRealtime() - lastUiForegroundMs) < 2500L
                val canWake = !isPhantomReentrySuppressed() &&
                    PhantomCapabilityProbe.shouldArmSleepPhantom(
                        isAppOpened = isAppOpened,
                        sleepTriggerEnabled = phantomSleepTriggerCached,
                        bassEnabled = bassDspProcessor.state.value.isEnabled,
                        mediaSessionPlaying = mediaSessionManager.state.value.isPlaying,
                        systemMusicActive = systemMusic,
                        inAppForeground = recentlyForeground,
                        inAppPhantomOpen = isPhantomInAppRoute
                    ) && phantomSensorWakeCached &&
                    (PhantomCapabilityProbe.isDeviceLocked(appContext) || PhantomCapabilityProbe.isDeviceAsleep(appContext))
                if (canWake) {
                    PhantomGestureActivity.launchForSleep(
                        context = appContext,
                        fromSensorWake = true,
                        keepTouchBlack = phantomKeepTouchAwakeCached
                    )
                }
            }
        }

        if (phantomBackgroundTouchWatcher == null) {
            phantomBackgroundTouchWatcher = PhantomBackgroundTouchWatcher(appContext) {
                notifyUserActivity()
            }
        }

        if (phantomScreenOffReceiver == null) {
            phantomScreenOffReceiver = PhantomScreenOffReceiver(
                onScreenOff = {
                    phantomBackgroundTouchWatcher?.detach()
                    phantomInactivityScheduler.pause()
                    if (isInactivityPhantomActive) {
                        onPhantomDismissedByPower()
                        return@PhantomScreenOffReceiver
                    }
                    if (isPhantomActivityShowing && !isInactivityPhantomActive) {
                        // Already on sleep-mode Phantom surface; let user power blank it cleanly without loop
                        return@PhantomScreenOffReceiver
                    }
                    val suppressedByPowerDismiss = SystemClock.elapsedRealtime() < suppressSleepTriggerUntilMs
                    if (suppressedByPowerDismiss) return@PhantomScreenOffReceiver

                    val systemMusic = runCatching { systemAudioManager?.isMusicActive == true }.getOrDefault(false)
                    val recentlyForeground = audioVisualizer.isUiForeground ||
                        (SystemClock.elapsedRealtime() - lastUiForegroundMs) < 1200L
                    val shouldArm = PhantomCapabilityProbe.shouldArmSleepPhantom(
                        isAppOpened = isAppOpened,
                        sleepTriggerEnabled = phantomSleepTriggerCached,
                        bassEnabled = bassDspProcessor.state.value.isEnabled,
                        mediaSessionPlaying = mediaSessionManager.state.value.isPlaying,
                        systemMusicActive = systemMusic,
                        inAppForeground = recentlyForeground,
                        inAppPhantomOpen = isPhantomInAppRoute
                    )
                    if (shouldArm) {
                        phantomModeController.sleepNow()
                        if (phantomSensorWakeCached) {
                            phantomSensorWakeMonitor?.start()
                        }
                        val canLaunchWindow = PhantomCapabilityProbe.canDrawOverlays(appContext) ||
                            recentlyForeground ||
                            isPhantomInAppRoute
                        if (canLaunchWindow && phantomKeepTouchAwakeCached) {
                            scheduleSleepPhantomLaunch(keepTouchBlack = true)
                        }
                    }
                },
                onScreenOn = {
                    if (!PhantomCapabilityProbe.isDeviceLocked(appContext)) {
                        updatePhantomInactivityMonitoring()
                    }
                },
                onUserUnlocked = {
                    sleepLaunchJob?.cancel()
                    releaseSleepHandoffWakeLock()
                    phantomSensorWakeMonitor?.stop()
                    phantomModeController.reset()
                    isPhantomScreenActive = false
                    isPhantomActivityShowing = false
                    updatePhantomInactivityMonitoring()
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
            if (now - lastTelemetryUpdateMs >= 150L) {
                lastTelemetryUpdateMs = now
                pushProtectionTelemetry()
            }
        }

        audioRoutingManager.startMonitoring { snapshot ->
            appScope.launch {
                onOutputRouteChanged(snapshot)
            }
        }
        audioSplitManager.start()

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
                updatePhantomInactivityMonitoring()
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
                phantomAutoInactivityCached = s.phantomAutoInactivityEnabled
                phantomInactivityTimeoutCached = s.phantomInactivityTimeoutSeconds
                phantomInactivityScheduler.updateTimeout(s.phantomInactivityTimeoutSeconds)
                if (!s.phantomSensorWakeEnabled || !s.phantomSleepTriggerEnabled) {
                    phantomSensorWakeMonitor?.stop()
                }
                updatePhantomInactivityMonitoring()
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
            phantomAutoInactivityCached = settings.phantomAutoInactivityEnabled
            phantomInactivityTimeoutCached = settings.phantomInactivityTimeoutSeconds
            phantomInactivityScheduler.updateTimeout(settings.phantomInactivityTimeoutSeconds)
            updatePhantomInactivityMonitoring()
            audioVisualizer.startExternalSessionVisualizer(settings.externalVisualizerEnabled)
        }
    }

    fun markUiForeground(foreground: Boolean) {
        audioVisualizer.isUiForeground = foreground
        lastUiForegroundMs = SystemClock.elapsedRealtime()
        updatePhantomInactivityMonitoring()
    }

    fun notifyUserActivity() {
        if (!isAppOpened || isPhantomScreenActive) return
        phantomInactivityScheduler.notifyActivity()
    }

    fun refreshOverlayWatcher() {
        updatePhantomInactivityMonitoring()
    }

    fun setInAppPhantomOpen(open: Boolean) {
        isPhantomInAppRoute = open
        isPhantomScreenActive = open || isPhantomActivityShowing
        if (open) {
            isInactivityPhantomActive = pendingInAppFromInactivity
            pendingInAppFromInactivity = false
        } else if (!isPhantomActivityShowing) {
            isInactivityPhantomActive = false
        }
        updatePhantomInactivityMonitoring()
    }

    fun setPhantomScreenActive(active: Boolean, fromInactivity: Boolean = false) {
        isPhantomActivityShowing = active
        isPhantomScreenActive = active || isPhantomInAppRoute
        isInactivityPhantomActive = active && fromInactivity
        updatePhantomInactivityMonitoring()
    }

    fun isPhantomReentrySuppressed(): Boolean =
        SystemClock.elapsedRealtime() < suppressSleepTriggerUntilMs

    @Suppress("DEPRECATION")
    fun onPhantomDismissed(
        exitedByUser: Boolean = false,
        wakeFromSleep: Boolean = false
    ) {
        sleepLaunchJob?.cancel()
        powerResumeJob?.cancel()
        releaseSleepHandoffWakeLock()
        isPhantomActivityShowing = false
        isPhantomInAppRoute = false
        isPhantomScreenActive = false
        isInactivityPhantomActive = false
        pendingInAppFromInactivity = false
        phantomModeController.reset()
        if (exitedByUser || wakeFromSleep) {
            phantomSensorWakeMonitor?.stop()
        }
        if (exitedByUser) {
            suppressSleepTriggerUntilMs = SystemClock.elapsedRealtime() + 5000L
            phantomBackgroundTouchWatcher?.detach()
            phantomInactivityScheduler.pause()
        }
        if (wakeFromSleep) {
            runCatching {
                releasePowerDismissWakeLock()
                val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching
                powerDismissWakeLock = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "BassForgeX:PhantomExitWake"
                ).apply {
                    setReferenceCounted(false)
                    acquire(1500L)
                }
            }
        }
        if (exitedByUser || wakeFromSleep) {
            powerResumeJob = appScope.launch {
                delay(1500L)
                updatePhantomInactivityMonitoring()
            }
        } else {
            updatePhantomInactivityMonitoring()
        }
    }

    fun onSleepPhantomPowerOffRequested() {
        sleepLaunchJob?.cancel()
        releaseSleepHandoffWakeLock()
        isPhantomActivityShowing = false
        isPhantomScreenActive = false
        isInactivityPhantomActive = false
        suppressSleepTriggerUntilMs = SystemClock.elapsedRealtime() + 2400L
        phantomModeController.reset()
        if (phantomSensorWakeCached) {
            phantomSensorWakeMonitor?.start()
        }
        updatePhantomInactivityMonitoring()
    }

    private fun scheduleSleepPhantomLaunch(keepTouchBlack: Boolean) {
        sleepLaunchJob?.cancel()
        acquireSleepHandoffWakeLock()
        sleepLaunchJob = appScope.launch {
            // Allow PowerManagerService.goToSleep() & Keyguard lock transition to settle on TECNO/HiOS
            delay(300L)
            if (!isAppOpened || !phantomSleepTriggerCached) {
                releaseSleepHandoffWakeLock()
                return@launch
            }
            if (SystemClock.elapsedRealtime() < suppressSleepTriggerUntilMs) {
                releaseSleepHandoffWakeLock()
                return@launch
            }
            if (PhantomCapabilityProbe.isDeviceAsleep(appContext) || PhantomCapabilityProbe.isDeviceLocked(appContext)) {
                PhantomGestureActivity.launchForSleep(
                    context = appContext,
                    fromSensorWake = false,
                    keepTouchBlack = keepTouchBlack
                )
            }
            delay(400L)
            releaseSleepHandoffWakeLock()
        }
    }

    private fun acquireSleepHandoffWakeLock() {
        runCatching {
            releaseSleepHandoffWakeLock()
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching
            sleepHandoffWakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "BassForgeX:PhantomSleepHandoff"
            ).apply {
                setReferenceCounted(false)
                acquire(2000L)
            }
        }
    }

    private fun releaseSleepHandoffWakeLock() {
        sleepHandoffWakeLock?.let { wl ->
            runCatching { if (wl.isHeld) wl.release() }
        }
        sleepHandoffWakeLock = null
    }

    @Suppress("DEPRECATION")
    fun onPhantomDismissedByPower() {
        val wasInAppRoute = isPhantomInAppRoute
        sleepLaunchJob?.cancel()
        releaseSleepHandoffWakeLock()
        isPhantomActivityShowing = false
        isPhantomInAppRoute = false
        isPhantomScreenActive = false
        isInactivityPhantomActive = false
        pendingInAppFromInactivity = false
        suppressSleepTriggerUntilMs = SystemClock.elapsedRealtime() + 2800L
        phantomInactivityScheduler.pause()
        phantomBackgroundTouchWatcher?.detach()
        if (wasInAppRoute) {
            _phantomAutoExitInApp.tryEmit(Unit)
        }
        // Pulse a brief wakeup so pressing Power while Phantom Mode is active dismisses Phantom Mode
        // instead of leaving the phone asleep; pressing Power again when Phantom Mode is OFF sleeps normally.
        runCatching {
            releasePowerDismissWakeLock()
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return@runCatching
            powerDismissWakeLock = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "BassForgeX:PhantomPowerDismissWake"
            ).apply {
                setReferenceCounted(false)
                acquire(1200L)
            }
        }
        powerResumeJob?.cancel()
        powerResumeJob = appScope.launch {
            delay(1300L)
            updatePhantomInactivityMonitoring()
        }
    }

    private fun releasePowerDismissWakeLock() {
        powerDismissWakeLock?.let { wl ->
            runCatching { if (wl.isHeld) wl.release() }
        }
        powerDismissWakeLock = null
    }

    private fun isInactivityMonitoringEligible(): Boolean {
        if (!isAppOpened || !phantomAutoInactivityCached) return false
        val systemMusic = runCatching { systemAudioManager?.isMusicActive == true }.getOrDefault(false)
        return bassDspProcessor.state.value.isEnabled ||
            mediaSessionManager.state.value.isPlaying ||
            systemMusic ||
            audioVisualizer.isUiForeground
    }

    private fun updatePhantomInactivityMonitoring() {
        val eligible = isInactivityMonitoringEligible()
        val canMonitor = eligible &&
            !isPhantomScreenActive &&
            !PhantomCapabilityProbe.isDeviceAsleep(appContext) &&
            !PhantomCapabilityProbe.isDeviceLocked(appContext)

        if (!canMonitor) {
            phantomBackgroundTouchWatcher?.detach()
            if (!isAppOpened || !eligible || !phantomAutoInactivityCached) {
                phantomInactivityScheduler.stop()
            } else {
                phantomInactivityScheduler.pause()
            }
            return
        }

        if (PhantomCapabilityProbe.canDrawOverlays(appContext)) {
            phantomBackgroundTouchWatcher?.attach()
        } else {
            phantomBackgroundTouchWatcher?.detach()
        }

        if (!phantomInactivityScheduler.isRunning) {
            phantomInactivityScheduler.start(phantomInactivityTimeoutCached)
        } else if (phantomInactivityScheduler.isPaused) {
            phantomInactivityScheduler.updateTimeout(phantomInactivityTimeoutCached)
            phantomInactivityScheduler.resume()
        }
    }

    private fun onPhantomInactivityTimeout() {
        val shouldTrigger = !isPhantomReentrySuppressed() &&
            isInactivityMonitoringEligible() &&
            !isPhantomScreenActive &&
            !PhantomCapabilityProbe.isDeviceAsleep(appContext) &&
            !PhantomCapabilityProbe.isDeviceLocked(appContext)
        if (!shouldTrigger) {
            updatePhantomInactivityMonitoring()
            return
        }

        phantomBackgroundTouchWatcher?.detach()
        if (PhantomCapabilityProbe.canDrawOverlays(appContext)) {
            PhantomGestureActivity.launchForInactivity(appContext)
        } else if (audioVisualizer.isUiForeground) {
            pendingInAppFromInactivity = true
            _phantomAutoEnterInApp.tryEmit(Unit)
        } else {
            // Without overlay permission Android restricts background launches; stay armed for next touch/foreground
            updatePhantomInactivityMonitoring()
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
        audioSplitManager.updateContext(snapshot, speakerProfileManager.activeProfile.value)
        syncExternalEffectsIfNeeded()
        ensureForegroundServiceIfEnabled()
    }

    fun setDeviceAudioSplit(deviceKey: String, enabled: Boolean) {
        appScope.launch {
            val updated = speakerProfileManager.setDeviceAudioSplit(deviceKey, enabled)
            val route = audioRoutingManager.activeDevice.value
            val activeProf = if (updated != null && updated.deviceKey == route.deviceKey) {
                updated
            } else {
                speakerProfileManager.activeProfile.value
            }
            audioSplitManager.updateContext(route, activeProf)
        }
    }

    fun applyProfileToEngines(profile: SpeakerProfile) {
        val isBtSpeakerProfile = profile.deviceType == com.example.domain.model.OutputDeviceType.BLUETOOTH_SPEAKER
        bassDspProcessor.setBluetoothSpeakerMode(isBtSpeakerProfile)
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
            groundShakerMode = profile.groundShakerMode,
            wooferCoreEnabled = profile.wooferCoreEnabled,
            wooferProjectionPercent = profile.wooferProjectionPercent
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
        audioSplitManager.updateContext(audioRoutingManager.activeDevice.value, profile)
        syncExternalEffectsIfNeeded()
        ensureForegroundServiceIfEnabled()
    }

    @Volatile
    private var pendingExternalSync = false

    fun syncExternalEffectsIfNeeded() {
        val activeRoute = audioRoutingManager.activeDevice.value
        val isBtOutput = activeRoute.isBluetooth || bluetoothManager.state.value.isA2dpConnected
        val isBtSpeaker = activeRoute.deviceType == com.example.domain.model.OutputDeviceType.BLUETOOTH_SPEAKER ||
            (isBtOutput && activeRoute.deviceType != com.example.domain.model.OutputDeviceType.BLUETOOTH_HEADPHONES)
        bassDspProcessor.setBluetoothSpeakerMode(isBtSpeaker)

        // Dispatch all AudioFlinger Binder IPC onto the single-thread background audio worker
        // so dragging sliders, toggling modes, or switching tabs never stalls the UI thread.
        pendingExternalSync = true
        if (externalSyncJob?.isActive == true) return
        externalSyncJob = audioScope.launch {
            while (pendingExternalSync) {
                pendingExternalSync = false
                val route = audioRoutingManager.activeDevice.value
                val btOut = route.isBluetooth || bluetoothManager.state.value.isA2dpConnected
                val btSpk = route.deviceType == com.example.domain.model.OutputDeviceType.BLUETOOTH_SPEAKER ||
                    (btOut && route.deviceType != com.example.domain.model.OutputDeviceType.BLUETOOTH_HEADPHONES)
                lastSyncTelemetry = audioCompatibilityManager.syncExternalEffects(
                    bassState = bassDspProcessor.state.value,
                    eqState = equalizerProcessor.state.value,
                    volumeState = volumeEnhancementEngine.state.value,
                    protectionConfig = speakerProtectionEngine.config.value,
                    isBluetoothOutput = btOut,
                    compatibilityEqualizerMode = compatibilitySafeModeCached,
                    isBluetoothSpeaker = btSpk
                )
                lastExternalSyncMs = android.os.SystemClock.elapsedRealtime()
                pushProtectionTelemetry()
            }
        }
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
        if (now - lastExternalSyncMs >= 50L) {
            syncExternalEffectsIfNeeded()
        } else {
            pendingExternalSync = true
            if (externalSyncJob?.isActive != true) {
                externalSyncJob = audioScope.launch {
                    delay(50L)
                    while (pendingExternalSync) {
                        pendingExternalSync = false
                        val route = audioRoutingManager.activeDevice.value
                        val btOut = route.isBluetooth || bluetoothManager.state.value.isA2dpConnected
                        val btSpk = route.deviceType == com.example.domain.model.OutputDeviceType.BLUETOOTH_SPEAKER ||
                            (btOut && route.deviceType != com.example.domain.model.OutputDeviceType.BLUETOOTH_HEADPHONES)
                        lastSyncTelemetry = audioCompatibilityManager.syncExternalEffects(
                            bassState = bassDspProcessor.state.value,
                            eqState = equalizerProcessor.state.value,
                            volumeState = volumeEnhancementEngine.state.value,
                            protectionConfig = speakerProtectionEngine.config.value,
                            isBluetoothOutput = btOut,
                            compatibilityEqualizerMode = compatibilitySafeModeCached,
                            isBluetoothSpeaker = btSpk
                        )
                        lastExternalSyncMs = android.os.SystemClock.elapsedRealtime()
                        pushProtectionTelemetry()
                    }
                }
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
        if (enabled && volumeEnhancementEngine.state.value.volumeBoosterPercent >= 100) {
            volumeEnhancementEngine.setVolumeBoosterPercent(volumeEnhancementEngine.state.value.volumeBoosterPercent)
        }
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(bassEnabled = enabled) }
        }
        syncExternalEffectsIfNeeded()
        ensureForegroundServiceIfEnabled()
        updatePhantomInactivityMonitoring()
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

    fun setWooferCoreEnabled(enabled: Boolean) {
        bassDspProcessor.setWooferCoreEnabled(enabled)
        appScope.launch {
            speakerProfileManager.saveCurrentProfileUpdate { it.copy(wooferCoreEnabled = enabled) }
        }
        syncExternalEffectsIfNeeded()
    }

    fun setWooferProjectionPercent(percent: Int) {
        val clamped = percent.coerceIn(0, 100)
        bassDspProcessor.setWooferProjectionPercent(clamped)
        scheduleProfileUpdate { it.copy(wooferProjectionPercent = clamped) }
        scheduleExternalEffectsSync()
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
