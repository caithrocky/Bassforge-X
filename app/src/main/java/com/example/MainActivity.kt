package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.BassForgeViewModel
import com.example.ui.screens.BassEngineScreen
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PhantomModeScreen
import com.example.ui.screens.BassForgeSplashScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SpeakerScreen
import com.example.ui.screens.TestToneScreen
import com.example.ui.theme.BassForgeTheme
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary

enum class BassForgeRoute(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME("home", "Home", Icons.Rounded.Home),
    BASS_ENGINE("bass_engine", "Bass", Icons.Rounded.GraphicEq),
    SPEAKER("speaker", "Speaker", Icons.Rounded.Speaker),
    EQUALIZER("equalizer", "EQ", Icons.Rounded.Equalizer),
    DEVICES("devices", "Devices", Icons.Rounded.Bluetooth),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        (applicationContext as? BassForgeApplication)?.container?.onAppOpened()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            BassForgeTheme {
                BassForgeRootApp()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val container = (applicationContext as? BassForgeApplication)?.container ?: return
        container.onAppOpened()
        container.markUiForeground(true)
        container.volumeEnhancementEngine.refreshSystemVolume()
        container.refreshExternalVisualizer()
        container.ensureForegroundServiceIfEnabled()
        container.refreshOverlayWatcher()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        (applicationContext as? BassForgeApplication)?.container?.notifyUserActivity()
    }

    override fun onStop() {
        super.onStop()
        val container = (applicationContext as? BassForgeApplication)?.container ?: return
        container.markUiForeground(false)
    }

    override fun onDestroy() {
        val container = (applicationContext as? BassForgeApplication)?.container
        if (isFinishing && container != null && !container.bassDspProcessor.state.value.isEnabled) {
            container.onAppClosed()
        }
        super.onDestroy()
    }
}

@Composable
fun BassForgeRootApp(vm: BassForgeViewModel = viewModel()) {
    var splashFinished by rememberSaveable { mutableStateOf(false) }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: BassForgeRoute.HOME.route

    val bassState by vm.bassState.collectAsStateWithLifecycle()
    val eqState by vm.eqState.collectAsStateWithLifecycle()
    val volumeState by vm.volumeState.collectAsStateWithLifecycle()
    val protectionConfig by vm.protectionConfig.collectAsStateWithLifecycle()
    val protectionTelemetry by vm.protectionTelemetry.collectAsStateWithLifecycle()
    val calibrationState by vm.calibrationState.collectAsStateWithLifecycle()
    val bluetoothState by vm.bluetoothState.collectAsStateWithLifecycle()
    val audioSplitState by vm.audioSplitState.collectAsStateWithLifecycle()
    val connectedDevices by vm.connectedDevices.collectAsStateWithLifecycle()
    val activeDevice by vm.activeDevice.collectAsStateWithLifecycle()
    val activeProfile by vm.activeSpeakerProfile.collectAsStateWithLifecycle()
    val savedProfiles by vm.savedProfiles.collectAsStateWithLifecycle()
    val compatibilityReport by vm.compatibilityReport.collectAsStateWithLifecycle()
    val bassEngineTelemetry by vm.bassEngineTelemetry.collectAsStateWithLifecycle()
    val externalMediaState by vm.externalMediaState.collectAsStateWithLifecycle()
    val appSettings by vm.appSettings.collectAsStateWithLifecycle()

    LaunchedEffect(currentRoute) {
        vm.refreshSystemTelemetry()
    }

    LaunchedEffect(Unit) {
        vm.phantomAutoEnterInApp.collect {
            if (navController.currentDestination?.route != "phantom") {
                navController.navigate("phantom")
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.phantomAutoExitInApp.collect {
            if (navController.currentDestination?.route == "phantom") {
                navController.popBackStack()
            }
        }
    }

    val navigateTo: (BassForgeRoute) -> Unit = { target ->
        navController.navigate(target.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBlack)
        ) {
        val isPhantomFullScreen = currentRoute == "phantom"
        val useNavigationRail = maxWidth >= 600.dp && !isPhantomFullScreen

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = if (isPhantomFullScreen) androidx.compose.ui.graphics.Color.Black else ObsidianBlack,
            contentWindowInsets = if (isPhantomFullScreen) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
            bottomBar = {
                if (!useNavigationRail && !isPhantomFullScreen) {
                    Column {
                        HorizontalDivider(thickness = 1.dp, color = CardBorder)
                        NavigationBar(
                            containerColor = DeepSlate,
                            contentColor = TextPrimary,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            BassForgeRoute.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest) },
                                    icon = {
                                        Icon(
                                            imageVector = dest.icon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = dest.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = ElectricBlueBright,
                                        selectedTextColor = TextPrimary,
                                        indicatorColor = ElectricBlue.copy(alpha = 0.16f),
                                        unselectedIconColor = TextMuted,
                                        unselectedTextColor = TextMuted
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = DeepSlate,
                        contentColor = TextPrimary
                    ) {
                        Spacer(Modifier.height(8.dp))
                        BassForgeRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(imageVector = dest.icon, contentDescription = dest.label)
                                },
                                label = {
                                    Text(
                                        text = dest.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = ElectricBlueBright,
                                    selectedTextColor = TextPrimary,
                                    indicatorColor = ElectricBlue.copy(alpha = 0.16f),
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = CardBorder)
                }

                NavHost(
                    navController = navController,
                    startDestination = BassForgeRoute.HOME.route,
                    modifier = Modifier.weight(1f),
                    enterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(170)) },
                    exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) },
                    popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(170)) },
                    popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) }
                ) {
                    composable(BassForgeRoute.HOME.route) {
                        HomeScreen(
                            bassState = bassState,
                            eqState = eqState,
                            volumeState = volumeState,
                            protectionTelemetry = protectionTelemetry,
                            bluetoothState = bluetoothState,
                            activeDevice = activeDevice,
                            compatibilityReport = compatibilityReport,
                            visualizerFrameFlow = vm.visualizerFrame,
                            externalMediaState = externalMediaState,
                            hasRecordAudioPermission = vm.hasRecordAudioPermission(),
                            onToggleBass = vm::toggleBass,
                            onBassIntensityChange = vm::setBassIntensity,
                            onEnhancedGainChange = vm::setEnhancedGainDb,
                            onVolumeBoosterChange = vm::setVolumeBoosterPercent,
                            onEnableVisualizer = { vm.setExternalVisualizerEnabled(true) },
                            onToggleSmartAdaptation = vm::setSmartAdaptation,
                            onToggleVocalClarity = vm::setSmartVocalClarity,
                            onToggleNightMode = vm::setNightMode,
                            onToggleCinemaMode = vm::setCinemaMode,
                            onToggleGroundShaker = vm::setGroundShakerMode,
                            onToggleWooferCore = vm::setWooferCoreEnabled,
                            onMediaPlayPause = vm::toggleExternalPlayPause,
                            onMediaNext = vm::externalNext,
                            onMediaPrev = vm::externalPrev,
                            onNavigateToBassEngine = { navigateTo(BassForgeRoute.BASS_ENGINE) },
                            onNavigateToDevices = { navigateTo(BassForgeRoute.DEVICES) },
                            onNavigateToSettings = { navigateTo(BassForgeRoute.SETTINGS) },
                            onSelectCenterHz = vm::setCenterHz,
                            onNavigateToTestTone = { navController.navigate("test_tone") },
                            onNavigateToPhantomMode = { navController.navigate("phantom") }
                        )
                    }

                    composable(BassForgeRoute.BASS_ENGINE.route) {
                        BassEngineScreen(
                            bassState = bassState,
                            volumeState = volumeState,
                            protectionConfig = protectionConfig,
                            protectionTelemetry = protectionTelemetry,
                            calibrationState = calibrationState,
                            evalMagnitudeDb = vm::totalMagnitudeDbAt,
                            onToggleBass = vm::toggleBass,
                            onSelectProfile = vm::selectBassProfile,
                            onIntensityChange = vm::setBassIntensity,
                            onUpdateCustomParams = vm::updateCustomBass,
                            onSafeHighPassChange = vm::setSafeHighPassHz,
                            onSmartModesChange = { adapt, vocal, cinema, night ->
                                vm.setSmartAdaptation(adapt ?: bassState.smartBassAdaptation)
                                vm.setSmartVocalClarity(vocal ?: bassState.smartVocalClarity)
                                vm.setCinemaMode(cinema ?: bassState.cinemaMode)
                                vm.setNightMode(night ?: bassState.nightMode)
                            },
                            onGroundShakerModeChange = vm::setGroundShakerMode,
                            onWooferCoreChange = vm::setWooferCoreEnabled,
                            onWooferProjectionChange = vm::setWooferProjectionPercent,
                            onUpdateProtectionConfig = vm::updateProtectionConfig,
                            onDynamicLoudnessChange = vm::setDynamicLoudness,
                            onAutoLevelChange = vm::setAutoLevelBalance,
                            onPlayTone = vm::playCalibrationTone,
                            onPlaySweep = { vm.playCalibrationSweep(20f, 200f) },
                            onStopTone = vm::stopCalibrationTone,
                            onSelectCenterHz = vm::setCenterHz,
                            onOpenTestToneLab = { navController.navigate("test_tone") }
                        )
                    }

                    composable(BassForgeRoute.SPEAKER.route) {
                        SpeakerScreen(
                            bassState = bassState,
                            volumeState = volumeState,
                            protectionTelemetry = protectionTelemetry,
                            visualizerFrameFlow = vm.visualizerFrame,
                            activeDevice = activeDevice,
                            externalMediaState = externalMediaState,
                            calibrationState = calibrationState,
                            hasRecordAudioPermission = vm.hasRecordAudioPermission(),
                            onEnableVisualizer = { vm.setExternalVisualizerEnabled(true) },
                            onToggleBass = vm::toggleBass,
                            onToggleGroundShaker = vm::setGroundShakerMode,
                            onToggleWooferCore = vm::setWooferCoreEnabled,
                            onBassIntensityChange = vm::setBassIntensity,
                            onVolumeBoosterChange = vm::setVolumeBoosterPercent,
                            onEnhancedGainChange = vm::setEnhancedGainDb,
                            onPlayTestPulse = vm::playCalibrationTone,
                            onStopTestPulse = vm::stopCalibrationTone
                        )
                    }

                    composable("test_tone") {
                        TestToneScreen(
                            bassState = bassState,
                            engineTelemetry = bassEngineTelemetry,
                            calibrationState = calibrationState,
                            evalMagnitudeDb = vm::totalMagnitudeDbAt,
                            onToggleBass = vm::toggleBass,
                            onIntensityChange = vm::setBassIntensity,
                            onSelectCenterHz = vm::setCenterHz,
                            onPlayTone = vm::playCalibrationTone,
                            onPlaySweep20To200 = { vm.playCalibrationSweep(20f, 200f) },
                            onStopTone = vm::stopCalibrationTone,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable("phantom") {
                        androidx.compose.runtime.DisposableEffect(Unit) {
                            vm.setInAppPhantomOpen(true)
                            onDispose { vm.setInAppPhantomOpen(false) }
                        }
                        PhantomModeScreen(
                            controller = vm.phantomModeController,
                            capabilityReport = vm.phantomCapabilityReport,
                            externalMediaState = externalMediaState,
                            bassState = bassState,
                            hapticsEnabled = appSettings.phantomHapticsEnabled,
                            onMediaPrev = vm::externalPrev,
                            onMediaNext = vm::externalNext,
                            onMediaPause = vm::externalPause,
                            onMediaPlay = vm::externalPlay,
                            onVolumeChanged = vm::refreshSystemVolume,
                            onExit = {
                                vm.onPhantomDismissed(exitedByUser = true)
                                navController.popBackStack()
                            }
                        )
                    }

                    composable(BassForgeRoute.EQUALIZER.route) {
                        EqualizerScreen(
                            eqState = eqState,
                            safeHighPassHz = bassState.safeHighPassHz,
                            evalMagnitudeDb = vm::totalMagnitudeDbAt,
                            onSetEqEnabled = vm::setEqEnabled,
                            onSelectBandMode = vm::setEqBandMode,
                            onSelectPreset = vm::selectEqPreset,
                            onBandGainChange = vm::setEqBandGain
                        )
                    }

                    composable(BassForgeRoute.DEVICES.route) {
                        DevicesScreen(
                            bluetoothState = bluetoothState,
                            audioSplitState = audioSplitState,
                            connectedDevices = connectedDevices,
                            activeDevice = activeDevice,
                            activeProfile = activeProfile,
                            savedProfiles = savedProfiles,
                            manualOverride = appSettings.manualOverrideActive,
                            autoRestoreProfile = appSettings.autoRestoreSpeakerProfile,
                            onSelectDevice = vm::selectProfileForDevice,
                            onSelectProfile = vm::selectProfileManually,
                            onRenameProfile = vm::renameProfile,
                            onResetProfile = vm::resetProfile,
                            onDeleteProfile = vm::deleteProfile,
                            onToggleDeviceAudioSplit = vm::setDeviceAudioSplit,
                            onManualOverrideChange = vm::setManualOverride,
                            onAutoRestoreChange = vm::setAutoRestoreSpeakerProfile
                        )
                    }

                    composable(BassForgeRoute.SETTINGS.route) {
                        SettingsScreen(
                            settings = appSettings,
                            bluetoothState = bluetoothState,
                            externalMediaState = externalMediaState,
                            compatibilityReport = compatibilityReport,
                            hasRecordAudioPermission = vm.hasRecordAudioPermission(),
                            onAutoActivateBtChange = vm::setAutoActivateOnBluetooth,
                            onAutoRestoreProfileChange = vm::setAutoRestoreSpeakerProfile,
                            onForegroundServiceChange = vm::setForegroundServiceEnabled,
                            onExternalVisualizerChange = vm::setExternalVisualizerEnabled,
                            onCompatibilitySafeModeChange = vm::setCompatibilitySafeMode,
                            phantomCapabilityReport = vm.phantomCapabilityReport,
                            onPhantomHapticsChange = vm::setPhantomHapticsEnabled,
                            onPhantomSleepTriggerChange = vm::setPhantomSleepTriggerEnabled,
                            onPhantomKeepTouchAwakeChange = vm::setPhantomKeepTouchAwakeEnabled,
                            onPhantomSensorWakeChange = vm::setPhantomSensorWakeEnabled,
                            onPhantomAutoInactivityChange = vm::setPhantomAutoInactivityEnabled,
                            onPhantomInactivityTimeoutChange = vm::setPhantomInactivityTimeoutSeconds,
                            onOverlayStatusRefreshed = vm::refreshOverlayWatcher,
                            onOpenPhantomMode = { navController.navigate("phantom") },
                            onRefreshTelemetry = vm::refreshSystemTelemetry,
                            onResetProtectionCounters = vm::resetProtectionCounters,
                            onResetAllSettings = vm::resetAllAppSettings
                        )
                    }
                }
            }
        }
    }

        if (!splashFinished) {
            BassForgeSplashScreen(
                onFinished = { splashFinished = true },
                durationMs = 5000
            )
        }
    }
}
