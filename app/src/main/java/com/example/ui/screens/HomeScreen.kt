package com.example.ui.screens

import android.Manifest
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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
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
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.example.ui.components.BassForgePanel
import com.example.ui.components.BassFrequencyChipStrip
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.components.ProtectionTelemetryCard
import com.example.ui.components.RotaryBassDial
import com.example.ui.components.SpectrumVisualizerCard
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    bassState: BassEngineState,
    eqState: EqualizerState,
    volumeState: VolumeEngineState,
    protectionTelemetry: ProtectionTelemetry,
    bluetoothState: BluetoothConnectionState,
    activeDevice: AudioDeviceSnapshot,
    compatibilityReport: AudioCompatibilityReport,
    visualizerFrame: VisualizerFrame,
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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Console Header Card
        item {
            val isBtConnected = activeDevice.isBluetooth || bluetoothState.isA2dpConnected
            val isBtConnectingOrReady = !isBtConnected && bluetoothState.isBluetoothEnabled
            val routeBorderColor = when {
                isBtConnected -> CyanAccent.copy(alpha = 0.55f)
                isBtConnectingOrReady -> ElectricBlue.copy(alpha = 0.45f)
                else -> CardBorder
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, if (bassState.isEnabled) ElectricBlue.copy(alpha = 0.65f) else SilverBorder.copy(alpha = 0.45f)),
                color = DeepSlate
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 160.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_subwoofer_hero_1796455935113),
                        contentDescription = "BASSFORGE X subwoofer acoustic console",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        ObsidianBlack.copy(alpha = 0.54f),
                                        ObsidianBlack.copy(alpha = 0.94f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "BASSFORGE X",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "PRECISION SUBWOOFER & DSP CONSOLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MetallicSilver.copy(alpha = 0.85f)
                                )
                            }
                            Surface(
                                onClick = onNavigateToSettings,
                                shape = RoundedCornerShape(10.dp),
                                color = ConsoleRecess.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
                                modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = compatibilityReport.processingMode.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Active Speaker & Bluetooth Connection Strip
                        Surface(
                            onClick = onNavigateToDevices,
                            shape = RoundedCornerShape(12.dp),
                            color = ConsoleRecess.copy(alpha = 0.90f),
                            border = BorderStroke(1.dp, routeBorderColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 56.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ElevatedPanel)
                                            .border(1.dp, routeBorderColor, RoundedCornerShape(10.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = when {
                                                isBtConnected -> Icons.Rounded.BluetoothConnected
                                                isBtConnectingOrReady -> Icons.Rounded.BluetoothSearching
                                                activeDevice.deviceType == OutputDeviceType.WIRED_HEADPHONES -> Icons.Rounded.Headphones
                                                else -> Icons.Rounded.Speaker
                                            },
                                            contentDescription = "Output audio route",
                                            tint = when {
                                                isBtConnected -> SignalGreen
                                                isBtConnectingOrReady -> ElectricBlue
                                                else -> TextSecondary
                                            },
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column {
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
                                                    "Connected • BT Speaker Tuned (Deep Bass + Clarity)"
                                                isBtConnected -> "Connected • Bluetooth Profile Loaded"
                                                isBtConnectingOrReady -> "Bluetooth Ready • Not Connected"
                                                else -> "Local Output • HPF ${bassState.safeHighPassHz.toInt()} Hz"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = when {
                                                isBtConnected -> SignalGreen
                                                isBtConnectingOrReady -> ElectricBlueBright
                                                else -> TextMuted
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "DEVICES",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyanAccent
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = "Open devices and speaker profiles",
                                        tint = CyanAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Main Power Activation + Deep Bass Profile + Rotary Dial
        item {
            val powerFill by animateColorAsState(
                targetValue = if (bassState.isEnabled) ElectricBlue else ConsoleRecess,
                animationSpec = tween(durationMillis = 220),
                label = "powerFill"
            )
            val powerBorder by animateColorAsState(
                targetValue = if (bassState.isEnabled) CyanAccent else SilverBorder.copy(alpha = 0.6f),
                animationSpec = tween(durationMillis = 220),
                label = "powerBorder"
            )

            BassForgePanel(highlighted = bassState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (bassState.isEnabled) SignalGreen else TextMuted)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (bassState.isEnabled) "BASS ENGINE ENGAGED" else "BASS ENGINE BYPASSED",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (bassState.isEnabled) CyanAccent else TextMuted
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            onClick = onNavigateToBassEngine,
                            shape = RoundedCornerShape(10.dp),
                            color = ConsoleRecess,
                            border = BorderStroke(
                                1.dp,
                                if (bassState.isEnabled) ElectricBlue.copy(alpha = 0.55f) else CardBorder
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.GraphicEq,
                                    contentDescription = "Active Bass Profile",
                                    tint = if (bassState.isEnabled) CyanAccent else TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${bassState.activeProfile.displayName} • ${bassState.activeProfile.tagLine.substringBefore("•").trim()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    // Main Bass Activation Power Button
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { onToggleBass(!bassState.isEnabled) },
                            shape = CircleShape,
                            color = powerFill,
                            border = BorderStroke(2.dp, powerBorder),
                            modifier = Modifier
                                .size(64.dp)
                                .testTag("main_bass_power_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.PowerSettingsNew,
                                    contentDescription = if (bassState.isEnabled) "Disable Bass Enhancement" else "Enable Bass Enhancement",
                                    tint = if (bassState.isEnabled) ObsidianBlack else MetallicSilver,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (bassState.isEnabled) "ON" else "OFF",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (bassState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RotaryBassDial(
                        intensityPercent = bassState.intensityPercent,
                        enabled = bassState.isEnabled,
                        estimatedGainDb = estimatedBassGainDb,
                        onIntensityChange = onBassIntensityChange
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Responsive Quick Acoustic Mode Chips
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QuickModeChip(
                        label = "Smart Adapt",
                        selected = bassState.smartBassAdaptation,
                        onClick = { onToggleSmartAdaptation(!bassState.smartBassAdaptation) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickModeChip(
                        label = "Vocal Clarity",
                        selected = bassState.smartVocalClarity,
                        onClick = { onToggleVocalClarity(!bassState.smartVocalClarity) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickModeChip(
                        label = "Cinema",
                        selected = bassState.cinemaMode,
                        onClick = { onToggleCinemaMode(!bassState.cinemaMode) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickModeChip(
                        label = "Night",
                        selected = bassState.nightMode,
                        onClick = { onToggleNightMode(!bassState.nightMode) },
                        modifier = Modifier.weight(1f)
                    )
                    QuickModeChip(
                        label = "Ground Shaker",
                        selected = bassState.groundShakerMode,
                        onClick = { onToggleGroundShaker(!bassState.groundShakerMode) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_ground_shaker_chip")
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CENTER BAND • ${bassState.centerHz.toInt()} HZ",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanAccent
                    )
                    Surface(
                        onClick = onNavigateToTestTone,
                        shape = RoundedCornerShape(8.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.5f)),
                        modifier = Modifier.testTag("home_open_test_tone_button")
                    ) {
                        Text(
                            text = "20–200 Hz Test Tone >",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanAccent,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                BassFrequencyChipStrip(
                    selectedCenterHz = bassState.centerHz,
                    onSelectCenterHz = onSelectCenterHz
                )
            }
        }

        // 3. External Music Session Detection Card
        item {
            BassForgePanel(highlighted = externalMediaState.isPlaying) {
                ConsoleSectionHeader(
                    title = "DETECTED MEDIA SESSION",
                    trailing = {
                        ConsoleStatusPill(
                            text = if (externalMediaState.hasActiveSession) {
                                externalMediaState.appName.uppercase()
                            } else {
                                "NO ACTIVE SESSION"
                            },
                            color = if (externalMediaState.isPlaying) SignalGreen else if (externalMediaState.hasActiveSession) CyanAccent else TextMuted
                        )
                    }
                )

                Spacer(Modifier.height(12.dp))

                Crossfade(
                    targetState = Triple(externalMediaState.title, externalMediaState.artist, externalMediaState.albumArt),
                    animationSpec = tween(durationMillis = 220),
                    label = "mediaTrackCrossfade"
                ) { (title, artist, artBitmap) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ConsoleRecess)
                                .border(1.dp, SilverBorder.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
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
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(
                                onClick = onMediaPrev,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track", tint = TextPrimary)
                            }
                            IconButton(
                                onClick = onMediaPlayPause,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(ElectricBlue)
                            ) {
                                val playing = externalMediaState.isPlaying
                                Icon(
                                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playing) "Pause" else "Play",
                                    tint = ObsidianBlack
                                )
                            }
                            IconButton(
                                onClick = onMediaNext,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next track", tint = TextPrimary)
                            }
                        }
                    }
                }

                val homeContext = androidx.compose.ui.platform.LocalContext.current
                val overlayReady = com.example.phantom.PhantomCapabilityProbe.canDrawOverlays(homeContext)

                Spacer(Modifier.height(12.dp))
                Surface(
                    onClick = onNavigateToPhantomMode,
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black,
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("home_open_phantom_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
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
                                tint = CyanAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = "PHANTOM MODE",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CyanAccent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (overlayReady) {
                                        "Lockscreen & sleep gestures • Wave/lift wake • Glowing white signs"
                                    } else {
                                        "Allow Overlay so background timer & screen-off launch Phantom Mode"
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
                            tint = CyanAccent.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (!overlayReady) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        onClick = {
                            runCatching {
                                homeContext.startActivity(
                                    android.content.Intent(
                                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        android.net.Uri.parse("package:${homeContext.packageName}")
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }.onFailure {
                                runCatching {
                                    homeContext.startActivity(
                                        android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("home_allow_overlay_button")
                    ) {
                        Text(
                            text = "Tap to Allow Overlay (Required for background timer & screen-off Phantom Mode)",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (compatibilityReport.processingMode == AudioProcessingMode.SESSION_EFFECT_ONLY) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = onNavigateToSettings,
                        shape = RoundedCornerShape(10.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Note: Global AudioEffect on external apps is restricted by this device HAL. Tap to inspect compatibility details.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else if (!externalMediaState.notificationAccessGranted) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = onNavigateToSettings,
                        shape = RoundedCornerShape(10.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Grant Notification Access in Settings to automatically detect Spotify, YouTube Music, VLC & Poweramp sessions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricBlueBright,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // 4. Volume Enhancement Control (System Volume vs Processing Gain)
        item {
            val sysPct = if (volumeState.systemVolumeMax > 0) {
                ((volumeState.systemVolumeCurrent.toFloat() / volumeState.systemVolumeMax.toFloat()) * 100f).roundToInt()
            } else 0

            BassForgePanel {
                ConsoleSectionHeader(
                    title = "VOLUME ENHANCER",
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    iconTint = if (bassState.isEnabled) ElectricBlue else TextMuted,
                    trailing = {
                        ConsoleStatusPill(
                            text = if (bassState.isEnabled) {
                                "+${String.format("%.1f", volumeState.enhancedGainDb)} dB DSP"
                            } else {
                                "BYPASSED (OFF)"
                            },
                            color = if (bassState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                )

                Spacer(Modifier.height(10.dp))

                // Clear separation: Hardware System Volume vs Digital Processing Gain
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text("SYSTEM VOLUME", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${volumeState.systemVolumeCurrent} / ${volumeState.systemVolumeMax} ($sysPct%)",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Text("PROCESSING GAIN", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (bassState.isEnabled) {
                                "+${String.format("%.1f", volumeState.enhancedGainDb)} / +24.0 dB"
                            } else {
                                "0.0 dB (Off)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (bassState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Slider(
                    value = volumeState.enhancedGainDb,
                    onValueChange = onEnhancedGainChange,
                    valueRange = 0f..24f,
                    colors = SliderDefaults.colors(
                        thumbColor = if (bassState.isEnabled) CyanAccent else TextMuted,
                        activeTrackColor = if (bassState.isEnabled) ElectricBlue else TextMuted,
                        inactiveTrackColor = ConsoleRecess
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_volume_enhancer_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0.0 dB (Unity)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = if (!bassState.isEnabled) {
                            "EQ: BYPASSED"
                        } else {
                            "EQ: ${if (eqState.isEnabled) "ON (${eqState.activePreset.displayName})" else "OFF"}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (bassState.isEnabled && eqState.isEnabled) CyanAccent else TextMuted
                    )
                    Text("+24.0 dB Max", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }

        // 5. 200% Volume Booster Card (0-100% System Max + 101-200% Overdrive Loudness + Bass)
        item {
            val boosterPct = volumeState.volumeBoosterPercent
            val isBoosted = bassState.isEnabled && boosterPct > 100
            val protectionAlert = bassState.isEnabled && (protectionTelemetry.isClipWarning || protectionTelemetry.isLimiting)

            val badgeColor = when {
                !bassState.isEnabled -> TextMuted
                protectionTelemetry.isClipWarning && bassState.isEnabled -> SignalRed
                protectionTelemetry.isLimiting && bassState.isEnabled -> SignalAmber
                boosterPct >= 170 -> SignalAmber
                isBoosted -> CyanAccent
                boosterPct == 100 -> SignalGreen
                else -> TextSecondary
            }

            val badgeText = when {
                !bassState.isEnabled -> "$boosterPct% • BYPASSED (OFF)"
                protectionTelemetry.isClipWarning -> "$boosterPct% • OVERLOAD GUARD"
                protectionTelemetry.isLimiting -> "$boosterPct% • LIMITING"
                isBoosted -> "$boosterPct% • OVERDRIVE (BASS + VOL)"
                boosterPct == 100 -> "100% • SYSTEM MAX"
                else -> "$boosterPct% • SYSTEM LEVEL"
            }

            BassForgePanel(
                highlighted = isBoosted || protectionAlert,
                accentBorderColor = if (protectionAlert) badgeColor else null
            ) {
                ConsoleSectionHeader(
                    title = "VOLUME BOOSTER",
                    icon = Icons.Rounded.Speed,
                    iconTint = badgeColor,
                    trailing = {
                        ConsoleStatusPill(text = badgeText, color = badgeColor)
                    }
                )

                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        !bassState.isEnabled -> "Engine OFF — overdrive boost disabled until you tap ON"
                        protectionTelemetry.isClipWarning -> "Protection Engine actively attenuating excessive overdrive peaks (${String.format("%.1f", protectionTelemetry.gainReductionDb)} dB)"
                        protectionTelemetry.isLimiting -> "Protection Limiter engaged — smoothing overdrive bass & loudness headroom"
                        else -> "0–100% matches device max volume • 101–200% boosts overall loudness & active bass"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (protectionAlert) badgeColor else TextMuted
                )

                Slider(
                    value = boosterPct.toFloat(),
                    onValueChange = { onVolumeBoosterChange(it.roundToInt()) },
                    valueRange = 0f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = badgeColor,
                        activeTrackColor = badgeColor,
                        inactiveTrackColor = ConsoleRecess
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_volume_booster_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0% (Mute)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text("100% (Sys Max)", style = MaterialTheme.typography.labelSmall, color = if (protectionAlert) TextMuted else SignalGreen)
                    Text("200% (Overdrive)", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(50, 100, 150, 200).forEach { preset ->
                        val selected = boosterPct == preset
                        val chipColor = when {
                            !selected -> TextSecondary
                            protectionAlert -> badgeColor
                            preset > 100 -> CyanAccent
                            preset == 100 -> SignalGreen
                            else -> ElectricBlue
                        }
                        Surface(
                            onClick = { onVolumeBoosterChange(preset) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) chipColor.copy(alpha = 0.20f) else ConsoleRecess,
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) chipColor else CardBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag("booster_preset_$preset")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "$preset%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) chipColor else TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Live Spectrum Visualizer
        item {
            SpectrumVisualizerCard(
                frame = visualizerFrame,
                hasRecordAudioPermission = micGranted,
                onRequestAudioVisualizerPermission = {
                    visualizerPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            )
        }

        // 7. Speaker Protection Summary
        item {
            ProtectionTelemetryCard(telemetry = protectionTelemetry)
        }
    }
}

@Composable
private fun QuickModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = ElectricBlue.copy(alpha = 0.22f),
            selectedLabelColor = CyanAccent,
            containerColor = ConsoleRecess,
            labelColor = TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = CardBorder,
            selectedBorderColor = ElectricBlue
        ),
        modifier = modifier.defaultMinSize(minHeight = 40.dp)
    )
}
