package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.example.ui.screens.MusicPlayerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.BassForgeTheme
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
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
    EQUALIZER("equalizer", "EQ", Icons.Rounded.Equalizer),
    PLAYER("player", "Player", Icons.Rounded.LibraryMusic),
    DEVICES("devices", "Devices", Icons.Rounded.Bluetooth),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        container.audioVisualizer.isUiForeground = true
        container.ensureForegroundServiceIfEnabled()
    }

    override fun onStop() {
        super.onStop()
        val container = (applicationContext as? BassForgeApplication)?.container ?: return
        container.audioVisualizer.isUiForeground = false
    }
}

@Composable
fun BassForgeRootApp(vm: BassForgeViewModel = viewModel()) {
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
    val connectedDevices by vm.connectedDevices.collectAsStateWithLifecycle()
    val activeDevice by vm.activeDevice.collectAsStateWithLifecycle()
    val activeProfile by vm.activeSpeakerProfile.collectAsStateWithLifecycle()
    val savedProfiles by vm.savedProfiles.collectAsStateWithLifecycle()
    val compatibilityReport by vm.compatibilityReport.collectAsStateWithLifecycle()
    val visualizerFrame by vm.visualizerFrame.collectAsStateWithLifecycle()
    val externalMediaState by vm.externalMediaState.collectAsStateWithLifecycle()
    val internalPlayerState by vm.internalPlayerState.collectAsStateWithLifecycle()
    val localTracks by vm.localTracks.collectAsStateWithLifecycle()
    val libraryScanState by vm.libraryScanState.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val appSettings by vm.appSettings.collectAsStateWithLifecycle()

    LaunchedEffect(currentRoute) {
        vm.refreshSystemTelemetry()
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack)
    ) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianBlack,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = DeepSlate,
                        contentColor = TextPrimary,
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
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanAccent,
                                    selectedTextColor = CyanAccent,
                                    indicatorColor = ElectricBlue.copy(alpha = 0.22f),
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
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
                        BassForgeRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest) },
                                icon = {
                                    Icon(imageVector = dest.icon, contentDescription = dest.label)
                                },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CyanAccent,
                                    selectedTextColor = CyanAccent,
                                    indicatorColor = ElectricBlue.copy(alpha = 0.22f),
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = BassForgeRoute.HOME.route,
                    modifier = Modifier.weight(1f)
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
                            visualizerFrame = visualizerFrame,
                            externalMediaState = externalMediaState,
                            internalPlayerState = internalPlayerState,
                            localTrackCount = localTracks.size,
                            onToggleBass = vm::toggleBass,
                            onBassIntensityChange = vm::setBassIntensity,
                            onEnhancedGainChange = vm::setEnhancedGainDb,
                            onToggleSmartAdaptation = vm::setSmartAdaptation,
                            onToggleVocalClarity = vm::setSmartVocalClarity,
                            onToggleNightMode = vm::setNightMode,
                            onToggleCinemaMode = vm::setCinemaMode,
                            onMediaPlayPause = {
                                if (internalPlayerState.currentTrack != null) vm.toggleInternalPlayPause()
                                else vm.toggleExternalPlayPause()
                            },
                            onMediaNext = {
                                if (internalPlayerState.currentTrack != null) vm.internalNext()
                                else vm.externalNext()
                            },
                            onMediaPrev = {
                                if (internalPlayerState.currentTrack != null) vm.internalPrev()
                                else vm.externalPrev()
                            },
                            onNavigateToBassEngine = { navigateTo(BassForgeRoute.BASS_ENGINE) },
                            onNavigateToPlayer = { navigateTo(BassForgeRoute.PLAYER) },
                            onNavigateToDevices = { navigateTo(BassForgeRoute.DEVICES) },
                            onNavigateToSettings = { navigateTo(BassForgeRoute.SETTINGS) }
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
                            onUpdateProtectionConfig = vm::updateProtectionConfig,
                            onDynamicLoudnessChange = vm::setDynamicLoudness,
                            onAutoLevelChange = vm::setAutoLevelBalance,
                            onPlayTone = vm::playCalibrationTone,
                            onPlaySweep = vm::playCalibrationSweep,
                            onStopTone = vm::stopCalibrationTone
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

                    composable(BassForgeRoute.PLAYER.route) {
                        MusicPlayerScreen(
                            playerState = internalPlayerState,
                            tracks = localTracks,
                            playlists = playlists,
                            scanState = libraryScanState,
                            shouldAutoPromptPermission = !vm.hasAutoPromptedAudioPermission,
                            onMarkPermissionPrompted = { vm.hasAutoPromptedAudioPermission = true },
                            onScanDeviceAudio = vm::scanDeviceAudioLibrary,
                            onImportFiles = vm::importAudioUris,
                            onImportFolder = vm::importAudioFolder,
                            onPlayTrack = { track, queue -> vm.playLocalTrack(track, queue) },
                            onPlayAll = { list -> vm.playAllLocalTracks(list) },
                            onRemoveTrack = vm::removeLocalTrack,
                            onTogglePlayPause = vm::toggleInternalPlayPause,
                            onNext = vm::internalNext,
                            onPrev = vm::internalPrev,
                            onSeek = vm::internalSeek,
                            onCreatePlaylist = vm::createPlaylist,
                            onPlayPlaylist = vm::playPlaylist,
                            onDeletePlaylist = vm::deletePlaylist
                        )
                    }

                    composable(BassForgeRoute.DEVICES.route) {
                        DevicesScreen(
                            bluetoothState = bluetoothState,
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
                            onRefreshTelemetry = vm::refreshSystemTelemetry,
                            onResetProtectionCounters = vm::resetProtectionCounters,
                            onResetAllSettings = vm::resetAllAppSettings
                        )
                    }
                }
            }
        }
    }
}
