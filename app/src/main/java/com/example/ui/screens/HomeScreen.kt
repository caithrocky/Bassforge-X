package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.BluetoothConnectionState
import com.example.domain.model.AudioCompatibilityReport
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.AudioProcessingMode
import com.example.domain.model.BassEngineState
import com.example.domain.model.BassProfile
import com.example.domain.model.EqualizerState
import com.example.domain.model.ExternalMediaSessionState
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VisualizerFrame
import com.example.domain.model.VolumeEngineState
import com.example.phantom.PhantomCapabilityProbe
import com.example.ui.components.BassForgePanel
import com.example.ui.components.BassFrequencyChipStrip
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.components.ProtectionTelemetryCard
import com.example.ui.components.RotaryBassDial
import com.example.ui.components.SpectrumVisualizerCard
import com.example.ui.components.StudioKeycapToggle
import com.example.ui.components.StudioOpenSection
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SilverBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    bassState: BassEngineState,
    eqState: EqualizerState,
    volumeState: VolumeEngineState,
    protectionTelemetry: ProtectionTelemetry,
    bluetoothState: BluetoothConnectionState,
    activeDevice: AudioDeviceSnapshot,
    compatibilityReport: AudioCompatibilityReport,
    visualizerFrame: VisualizerFrame = VisualizerFrame(),
    visualizerFrameFlow: StateFlow<VisualizerFrame>? = null,
    externalMediaState: ExternalMediaSessionState,
    hasRecordAudioPermission: Boolean = true,
    onToggleBass: (Boolean) -> Unit,
    onBassIntensityChange: (Int) -> Unit,
    onEnhancedGainChange: (Float) -> Unit,
    onVolumeBoosterChange: (Int) -> Unit = {},
    onEnableVisualizer: () -> Unit = {},
    onToggleSmartAdaptation: (Boolean) -> Unit,
    onToggleVocalClarity: (Boolean) -> Unit,
    onToggleNightMode: (Boolean) -> Unit,
    onToggleCinemaMode: (Boolean) -> Unit,
    onToggleGroundShaker: (Boolean) -> Unit = {},
    onToggleWooferCore: (Boolean) -> Unit = {},
    onMediaPlayPause: () -> Unit,
    onMediaNext: () -> Unit,
    onMediaPrev: () -> Unit,
    onNavigateToBassEngine: () -> Unit,
    onNavigateToDevices: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onSelectCenterHz: (Float) -> Unit = {},
    onNavigateToTestTone: () -> Unit = {},
    onNavigateToPhantomMode: () -> Unit = {}
) {
    var micGranted by remember { mutableStateOf(hasRecordAudioPermission) }
    LaunchedEffect(hasRecordAudioPermission) {
        micGranted = hasRecordAudioPermission
    }
    val visualizerPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
        if (granted) {
            onEnableVisualizer()
        }
    }

    val estimatedBassGainDb = remember(
        bassState.isEnabled,
        bassState.activeProfile,
        bassState.intensityPercent,
        bassState.customParams,
        bassState.nightMode,
        bassState.groundShakerMode,
        volumeState.volumeBoosterPercent
    ) {
        if (!bassState.isEnabled) {
            0f
        } else {
            val rawShelf = if (bassState.activeProfile == BassProfile.CUSTOM_BASS) {
                bassState.customParams.shelfGainDb
            } else {
                bassState.activeProfile.maxShelfGainDb
            }
            val groundShakerBonus = if (bassState.groundShakerMode) 5.2f else 0f
            val boostExtra = ((volumeState.volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * 5.5f
            val nightScale = if (bassState.nightMode) 0.65f else 1f
            ((rawShelf + groundShakerBonus + boostExtra) * (bassState.intensityPercent / 100f) * nightScale)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Architectural Hero & Active Output Route
        item {
            val isBtConnected = activeDevice.isBluetooth || bluetoothState.isA2dpConnected
            val isBtReady = !isBtConnected && bluetoothState.isBluetoothEnabled
            val routeColor = when {
                isBtConnected -> SignalGreen
                isBtReady -> CyanGlow
                else -> MetallicSilver
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, CardBorder),
                color = DeepSlate,
                tonalElevation = 0.dp
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 112.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_subwoofer_hero_1796455935113),
                            contentDescription = "BASSFORGE X subwoofer driver",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize()
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            ObsidianBlack.copy(alpha = 0.56f),
                                            DeepSlate.copy(alpha = 0.94f)
                                        )
                                    )
                                )
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomStart)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ObsidianBlack,
                                    border = BorderStroke(1.dp, SilverBorder.copy(alpha = 0.45f)),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.bassforge_logo_mark),
                                        contentDescription = "BASSFORGE X official logo",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(6.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "BASSFORGE X",
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "REFERENCE ACOUSTIC CONSOLE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MetallicSilver
                                    )
                                }
                            }
                            Surface(
                                onClick = onNavigateToSettings,
                                shape = RoundedCornerShape(4.dp),
                                color = ConsoleRecess.copy(alpha = 0.88f),
                                border = BorderStroke(1.dp, SilverBorder.copy(alpha = 0.65f)),
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                ) {
                                    Text(
                                        text = compatibilityReport.processingMode.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = CardBorder)

                    // Flush hardware output routing strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 54.dp)
                            .background(ConsoleRecess)
                            .clickable(onClick = onNavigateToDevices)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = when {
                                    isBtConnected -> Icons.Rounded.BluetoothConnected
                                    isBtReady -> Icons.Rounded.BluetoothSearching
                                    activeDevice.deviceType == OutputDeviceType.WIRED_HEADPHONES -> Icons.Rounded.Headphones
                                    else -> Icons.Rounded.Speaker
                                },
                                contentDescription = "Output audio route",
                                tint = routeColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeDevice.deviceName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        isBtConnected && activeDevice.deviceType == OutputDeviceType.BLUETOOTH_SPEAKER ->
                                            "BT Speaker Tuned • Deep Sub + Vocal Projection"
                                        isBtConnected -> "Connected • Bluetooth Profile Loaded"
                                        isBtReady -> "Bluetooth Ready • Not Connected"
                                        else -> "Local Output • HPF ${bassState.safeHighPassHz.toInt()} Hz"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = routeColor.copy(alpha = if (isBtConnected) 1f else 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "ROUTE",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open devices and speaker profiles",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // 2. Open-Canvas Master Attenuator & Power Switch
        item {
            val powerFill by animateColorAsState(
                targetValue = if (bassState.isEnabled) ElectricBlue else ElevatedPanel,
                animationSpec = tween(durationMillis = 160),
                label = "powerFill"
            )
            val powerBorder by animateColorAsState(
                targetValue = if (bassState.isEnabled) ElectricBlueBright else SilverBorder,
                animationSpec = tween(durationMillis = 160),
                label = "powerBorder"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp)
                    ) {
                        ConsoleStatusPill(
                            text = if (bassState.isEnabled) "ENGINE ENGAGED" else "ENGINE BYPASSED",
                            color = if (bassState.isEnabled) SignalGreen else TextMuted
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable(onClick = onNavigateToBassEngine)
                                .padding(end = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = "Active Bass Profile",
                                tint = if (bassState.isEnabled) ElectricBlue else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = bassState.activeProfile.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = bassState.activeProfile.tagLine.substringBefore("•").trim(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Open Bass Engine",
                                tint = TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Tactile Hardware Power Key
                    Surface(
                        onClick = { onToggleBass(!bassState.isEnabled) },
                        shape = RoundedCornerShape(6.dp),
                        color = powerFill,
                        border = BorderStroke(1.dp, powerBorder),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 84.dp, minHeight = 52.dp)
                            .testTag("main_bass_power_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = if (bassState.isEnabled) "Disable Bass Enhancement" else "Enable Bass Enhancement",
                                tint = if (bassState.isEnabled) ObsidianBlack else TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (bassState.isEnabled) "ON" else "OFF",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (bassState.isEnabled) ObsidianBlack else TextPrimary
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    RotaryBassDial(
                        intensityPercent = bassState.intensityPercent,
                        enabled = bassState.isEnabled,
                        estimatedGainDb = estimatedBassGainDb,
                        onIntensityChange = onBassIntensityChange
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Tactile Studio Keycap Grid (2 columns × 3 rows)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudioKeycapToggle(
                            label = "Smart Adapt",
                            selected = bassState.smartBassAdaptation,
                            onClick = { onToggleSmartAdaptation(!bassState.smartBassAdaptation) },
                            ledColor = ElectricBlue,
                            modifier = Modifier.weight(1f)
                        )
                        StudioKeycapToggle(
                            label = "Vocal Clarity",
                            selected = bassState.smartVocalClarity,
                            onClick = { onToggleVocalClarity(!bassState.smartVocalClarity) },
                            ledColor = CyanGlow,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudioKeycapToggle(
                            label = "Cinema",
                            selected = bassState.cinemaMode,
                            onClick = { onToggleCinemaMode(!bassState.cinemaMode) },
                            ledColor = CyanGlow,
                            modifier = Modifier.weight(1f)
                        )
                        StudioKeycapToggle(
                            label = "Night",
                            selected = bassState.nightMode,
                            onClick = { onToggleNightMode(!bassState.nightMode) },
                            ledColor = SignalGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StudioKeycapToggle(
                            label = "Ground Shaker",
                            subLabel = "Deep 48 Hz sustain",
                            selected = bassState.groundShakerMode,
                            onClick = { onToggleGroundShaker(!bassState.groundShakerMode) },
                            ledColor = ElectricBlue,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_ground_shaker_chip")
                        )
                        StudioKeycapToggle(
                            label = "WooferCore 3-Way",
                            subLabel = "Far-field matrix",
                            selected = bassState.wooferCoreEnabled,
                            onClick = { onToggleWooferCore(!bassState.wooferCoreEnabled) },
                            ledColor = SignalGreen,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("home_woofer_core_chip")
                        )
                    }
                }
            }
        }

        // 3. Center Band Frequency Selector (Open hairline section)
        item {
            StudioOpenSection(
                title = "CENTER BAND",
                subtitle = "Active focus • ${bassState.centerHz.toInt()} Hz",
                accentColor = ElectricBlue,
                trailing = {
                    Surface(
                        onClick = onNavigateToTestTone,
                        shape = RoundedCornerShape(4.dp),
                        color = ElevatedPanel,
                        border = BorderStroke(1.dp, SilverBorder),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("home_open_test_tone_button")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 12.dp)
                        ) {
                            Text(
                                text = "TEST TONE",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            ) {
                BassFrequencyChipStrip(
                    selectedCenterHz = bassState.centerHz,
                    onSelectCenterHz = onSelectCenterHz
                )
            }
        }

        // 4. Detected Media Transport Plate
        item {
            val homeContext = LocalContext.current
            val overlayReady = remember(homeContext, externalMediaState.hasActiveSession) {
                PhantomCapabilityProbe.canDrawOverlays(homeContext)
            }

            BassForgePanel(highlighted = externalMediaState.isPlaying) {
                ConsoleSectionHeader(
                    title = "MEDIA TRANSPORT",
                    iconTint = if (externalMediaState.isPlaying) SignalGreen else MetallicSilver,
                    trailing = {
                        ConsoleStatusPill(
                            text = if (externalMediaState.hasActiveSession) {
                                externalMediaState.appName.uppercase()
                            } else {
                                "STANDBY"
                            },
                            color = when {
                                externalMediaState.isPlaying -> SignalGreen
                                externalMediaState.hasActiveSession -> CyanAccent
                                else -> TextMuted
                            }
                        )
                    }
                )

                Spacer(Modifier.height(14.dp))

                Crossfade(
                    targetState = Triple(externalMediaState.title, externalMediaState.artist, externalMediaState.albumArt),
                    animationSpec = tween(durationMillis = 200),
                    label = "mediaTrackCrossfade"
                ) { (title, artist, artBitmap) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(ConsoleRecess)
                                .border(1.dp, SilverBorder.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                        ) {
                            if (artBitmap != null) {
                                Image(
                                    bitmap = artBitmap.asImageBitmap(),
                                    contentDescription = "Album artwork",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Image(
                                    painter = painterResource(id = R.drawable.default_album_art_1796455923186),
                                    contentDescription = "Default album artwork",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.width(6.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            IconButton(
                                onClick = onMediaPrev,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous track",
                                    tint = TextPrimary
                                )
                            }
                            Surface(
                                onClick = onMediaPlayPause,
                                shape = RoundedCornerShape(6.dp),
                                color = ElectricBlue,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    val playing = externalMediaState.isPlaying
                                    Icon(
                                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (playing) "Pause" else "Play",
                                        tint = ObsidianBlack
                                    )
                                }
                            }
                            IconButton(
                                onClick = onMediaNext,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next track",
                                    tint = TextPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                Spacer(Modifier.height(10.dp))

                // Phantom Mode Launch Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black)
                        .border(
                            1.dp,
                            if (overlayReady) CardBorder else SignalAmber.copy(alpha = 0.55f),
                            RoundedCornerShape(5.dp)
                        )
                        .defaultMinSize(minHeight = 50.dp)
                        .clickable(onClick = onNavigateToPhantomMode)
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("home_open_phantom_button"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = "Open Phantom Mode",
                            tint = if (overlayReady) TextPrimary else SignalAmber,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "PHANTOM MODE",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (overlayReady) {
                                    "Screen-off gestures • Wave & lift wake"
                                } else {
                                    "Overlay permission required for background wake"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (overlayReady) TextMuted else SignalAmber,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (!overlayReady) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        onClick = {
                            runCatching {
                                homeContext.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${homeContext.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.onFailure {
                                runCatching {
                                    homeContext.startActivity(
                                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(4.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("home_allow_overlay_button")
                    ) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "Grant overlay access for screen-off Phantom Mode",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalAmber
                            )
                        }
                    }
                }

                if (compatibilityReport.processingMode == AudioProcessingMode.SESSION_EFFECT_ONLY) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, SignalAmber.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
                            .clickable(onClick = onNavigateToSettings)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Global AudioEffect restricted on this device HAL. Tap to inspect compatibility.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber
                        )
                    }
                } else if (!externalMediaState.notificationAccessGranted) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, SilverBorder, RoundedCornerShape(4.dp))
                            .clickable(onClick = onNavigateToSettings)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "Enable Notification Access in Settings to track external music apps automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // 5. Volume Enhancer (Open hairline section with recessed meter readout)
        item {
            val sysPct = if (volumeState.systemVolumeMax > 0) {
                ((volumeState.systemVolumeCurrent.toFloat() / volumeState.systemVolumeMax.toFloat()) * 100f).roundToInt()
            } else 0

            StudioOpenSection(
                title = "VOLUME ENHANCER",
                accentColor = if (bassState.isEnabled) ElectricBlue else TextMuted,
                trailing = {
                    ConsoleStatusPill(
                        text = if (bassState.isEnabled) {
                            "+${String.format("%.1f", volumeState.enhancedGainDb)} dB"
                        } else {
                            "BYPASSED"
                        },
                        color = if (bassState.isEnabled) ElectricBlue else TextMuted
                    )
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text("SYSTEM OUTPUT", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${volumeState.systemVolumeCurrent}/${volumeState.systemVolumeMax} ($sysPct%)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                    }
                    VerticalDivider(
                        modifier = Modifier.height(34.dp),
                        thickness = 1.dp,
                        color = CardBorder
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text("DSP MAKEUP GAIN", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (bassState.isEnabled) {
                                "+${String.format("%.1f", volumeState.enhancedGainDb)} / 24 dB"
                            } else {
                                "0.0 dB (Off)"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (bassState.isEnabled) ElectricBlueBright else TextMuted
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Slider(
                    value = volumeState.enhancedGainDb,
                    onValueChange = onEnhancedGainChange,
                    valueRange = 0f..24f,
                    colors = SliderDefaults.colors(
                        thumbColor = if (bassState.isEnabled) TextPrimary else TextMuted,
                        activeTrackColor = if (bassState.isEnabled) ElectricBlue else TextMuted,
                        inactiveTrackColor = ElevatedPanel
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_volume_enhancer_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0.0 dB", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = if (!bassState.isEnabled) {
                            "EQ: BYPASSED"
                        } else {
                            "EQ: ${if (eqState.isEnabled) eqState.activePreset.displayName else "OFF"}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (bassState.isEnabled && eqState.isEnabled) CyanGlow else TextMuted
                    )
                    Text("+24.0 dB", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }

        // 6. 200% Volume Booster (Open hairline section + sharp preset keycaps)
        item {
            val boosterPct = volumeState.volumeBoosterPercent
            val isBoosted = bassState.isEnabled && boosterPct > 100
            val protectionAlert = bassState.isEnabled && (protectionTelemetry.isClipWarning || protectionTelemetry.isLimiting)

            val statusColor = when {
                !bassState.isEnabled -> TextMuted
                protectionTelemetry.isClipWarning -> SignalRed
                protectionTelemetry.isLimiting -> SignalAmber
                boosterPct >= 170 -> SignalAmber
                isBoosted -> ElectricBlue
                boosterPct == 100 -> SignalGreen
                else -> TextSecondary
            }

            val statusText = when {
                !bassState.isEnabled -> "$boosterPct% • OFF"
                protectionTelemetry.isClipWarning -> "$boosterPct% • GUARD"
                protectionTelemetry.isLimiting -> "$boosterPct% • LIMIT"
                isBoosted -> "$boosterPct% • OVERDRIVE"
                boosterPct == 100 -> "100% • MAX"
                else -> "$boosterPct% • LEVEL"
            }

            StudioOpenSection(
                title = "VOLUME BOOSTER",
                subtitle = when {
                    !bassState.isEnabled -> "Overdrive boost disabled while engine is bypassed"
                    protectionTelemetry.isClipWarning -> "Attenuating overdrive peaks (${String.format("%.1f", protectionTelemetry.gainReductionDb)} dB)"
                    protectionTelemetry.isLimiting -> "Limiter smoothing bass and loudness headroom"
                    else -> "0–100% device scale • 101–200% loudness & bass overdrive"
                },
                accentColor = statusColor,
                trailing = {
                    ConsoleStatusPill(text = statusText, color = statusColor)
                }
            ) {
                Slider(
                    value = boosterPct.toFloat(),
                    onValueChange = { onVolumeBoosterChange(it.roundToInt()) },
                    valueRange = 0f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = statusColor,
                        activeTrackColor = statusColor,
                        inactiveTrackColor = ElevatedPanel
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_volume_booster_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0%", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text("100% SYS MAX", style = MaterialTheme.typography.labelSmall, color = if (protectionAlert) TextMuted else SignalGreen)
                    Text("200% MAX", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(50, 100, 150, 200).forEach { preset ->
                        val selected = boosterPct == preset
                        val chipAccent = when {
                            !selected -> TextSecondary
                            protectionAlert -> statusColor
                            preset > 100 -> ElectricBlue
                            preset == 100 -> SignalGreen
                            else -> MetallicSilver
                        }
                        Surface(
                            onClick = { onVolumeBoosterChange(preset) },
                            shape = RoundedCornerShape(4.dp),
                            color = if (selected) ElevatedPanel else ConsoleRecess,
                            border = BorderStroke(1.dp, if (selected) chipAccent else CardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("booster_preset_$preset")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "$preset%",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) TextPrimary else TextSecondary
                                    )
                                    if (selected) {
                                        Spacer(Modifier.height(2.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(16.dp)
                                                .height(2.dp)
                                                .background(chipAccent)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Live Spectrum Analyzer (isolated collection so FFT updates only recompose this item)
        item {
            val liveFrame = if (visualizerFrameFlow != null) {
                val collected by visualizerFrameFlow.collectAsStateWithLifecycle()
                collected
            } else {
                visualizerFrame
            }
            SpectrumVisualizerCard(
                frame = liveFrame,
                hasRecordAudioPermission = micGranted,
                onRequestAudioVisualizerPermission = {
                    visualizerPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            )
        }

        // 8. Speaker Protection Telemetry
        item {
            ProtectionTelemetryCard(telemetry = protectionTelemetry)
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}
