package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Speed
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
import kotlin.math.roundToInt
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
import com.example.domain.model.EqualizerState
import com.example.domain.model.ExternalMediaSessionState
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VisualizerFrame
import com.example.domain.model.VolumeEngineState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ProtectionTelemetryCard
import com.example.ui.components.RotaryBassDial
import com.example.ui.components.SpectrumVisualizerCard
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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
    onMediaPlayPause: () -> Unit,
    onMediaNext: () -> Unit,
    onMediaPrev: () -> Unit,
    onNavigateToBassEngine: () -> Unit,
    onNavigateToDevices: () -> Unit,
    onNavigateToSettings: () -> Unit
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Header Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, if (bassState.isEnabled) ElectricBlue.copy(alpha = 0.7f) else CardBorder),
                color = DeepSlate
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(152.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_subwoofer_hero_1796455935113),
                        contentDescription = "BASSFORGE X subwoofer acoustic console",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        ObsidianBlack.copy(alpha = 0.45f),
                                        ObsidianBlack.copy(alpha = 0.92f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "BASSFORGE X",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "SUBWOOFER DSP & PROTECTION ENGINE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanAccent
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ElevatedPanel.copy(alpha = 0.9f),
                                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.5f)),
                                modifier = Modifier.clickable { onNavigateToSettings() }
                            ) {
                                Text(
                                    text = compatibilityReport.processingMode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyanAccent,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        // Active Speaker & Bluetooth Status Strip
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(ElevatedPanel.copy(alpha = 0.85f))
                                .clickable { onNavigateToDevices() }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = when {
                                        activeDevice.isBluetooth -> Icons.Rounded.BluetoothConnected
                                        activeDevice.deviceType == OutputDeviceType.WIRED_HEADPHONES -> Icons.Rounded.Headphones
                                        else -> Icons.Rounded.Speaker
                                    },
                                    contentDescription = "Connected speaker",
                                    tint = if (activeDevice.isBluetooth) CyanAccent else TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = activeDevice.deviceName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (bluetoothState.isA2dpConnected) {
                                            "Bluetooth Audio Active • Auto-Profile Loaded"
                                        } else {
                                            "${activeDevice.deviceType.displayName} • HPF ${bassState.safeHighPassHz.toInt()}Hz"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (activeDevice.isBluetooth) SignalGreen else TextMuted
                                    )
                                }
                            }
                            Text(
                                text = "DEVICES",
                                style = MaterialTheme.typography.labelSmall,
                                color = ElectricBlue
                            )
                        }
                    }
                }
            }
        }

        // Main Power Activation + Deep Bass Profile + Rotary Dial
        item {
            BassForgePanel(highlighted = bassState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (bassState.isEnabled) "BASS ENGINE ENGAGED" else "BASS ENGINE BYPASSED",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (bassState.isEnabled) CyanAccent else TextMuted
                        )
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ObsidianBlack,
                            border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.45f)),
                            modifier = Modifier.clickable { onNavigateToBassEngine() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Rounded.GraphicEq,
                                    contentDescription = "Active Bass Profile",
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "${bassState.activeProfile.displayName} • ${bassState.activeProfile.tagLine.substringBefore("•").trim()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    // Main Bass Activation Power Button
                    Surface(
                        onClick = { onToggleBass(!bassState.isEnabled) },
                        shape = CircleShape,
                        color = if (bassState.isEnabled) ElectricBlue else ElevatedPanel,
                        border = BorderStroke(
                            2.dp,
                            if (bassState.isEnabled) CyanAccent else CardBorder
                        ),
                        modifier = Modifier
                            .size(64.dp)
                            .testTag("main_bass_power_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = if (bassState.isEnabled) "Disable Bass Enhancement" else "Enable Bass Enhancement",
                                tint = if (bassState.isEnabled) ObsidianBlack else TextMuted,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RotaryBassDial(
                        intensityPercent = bassState.intensityPercent,
                        enabled = bassState.isEnabled,
                        onIntensityChange = onBassIntensityChange
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Quick Futuristic Feature Chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                }
            }
        }

        // External Music Session Detection Card
        item {
            BassForgePanel(highlighted = externalMediaState.isPlaying) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DETECTED MEDIA SESSION",
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary
                    )
                    Text(
                        text = if (externalMediaState.hasActiveSession) externalMediaState.appName else "EXTERNAL DSP",
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanAccent
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val artBitmap = externalMediaState.albumArt
                    if (artBitmap != null) {
                        Image(
                            bitmap = artBitmap.asImageBitmap(),
                            contentDescription = "Album artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.default_album_art_1796455923186),
                            contentDescription = "Default album artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = externalMediaState.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = externalMediaState.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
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

                if (compatibilityReport.processingMode == AudioProcessingMode.SESSION_EFFECT_ONLY) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToSettings() }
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
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToSettings() }
                    ) {
                        Text(
                            text = "Grant Notification Access in Settings to automatically detect Spotify, YouTube Music, VLC & Poweramp sessions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricBlue,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // Volume Enhancement Control (Clearly separated from System Volume)
        item {
            BassForgePanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Volume enhancement",
                            tint = ElectricBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("VOLUME ENHANCER", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                    Text(
                        text = if (bassState.isEnabled) {
                            "SYS ${volumeState.systemVolumeCurrent}/${volumeState.systemVolumeMax} • +${String.format("%.1f", volumeState.enhancedGainDb)} dB"
                        } else {
                            "BYPASSED (ENGINE OFF)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (bassState.isEnabled) CyanAccent else TextMuted
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (bassState.isEnabled) {
                        "Internal Enhanced Loudness Gain (guarded by Speaker Limiter; respects Android system volume limits)"
                    } else {
                        "Engine OFF — loudness & bass effects are completely bypassed on playing audio"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )

                Slider(
                    value = volumeState.enhancedGainDb,
                    onValueChange = onEnhancedGainChange,
                    valueRange = 0f..24f,
                    colors = SliderDefaults.colors(
                        thumbColor = CyanAccent,
                        activeTrackColor = ElectricBlue,
                        inactiveTrackColor = ObsidianBlack
                    ),
                    modifier = Modifier.testTag("home_volume_enhancer_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0.0 dB (Unity)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(
                        text = if (!bassState.isEnabled) "EQ: BYPASSED (OFF)" else "EQ: ${if (eqState.isEnabled) "ON (${eqState.activePreset.displayName})" else "OFF (Default)"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (bassState.isEnabled && eqState.isEnabled) CyanAccent else TextMuted
                    )
                    Text("+24.0 dB Max", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }

        // 200% Volume Booster Card (0-100% System Max + 101-200% Boosted Loudness & Bass)
        item {
            val boosterPct = volumeState.volumeBoosterPercent
            val isBoosted = bassState.isEnabled && boosterPct > 100
            val badgeColor = when {
                !bassState.isEnabled -> TextMuted
                boosterPct >= 170 -> SignalAmber
                isBoosted -> CyanAccent
                boosterPct == 100 -> SignalGreen
                else -> TextSecondary
            }
            BassForgePanel(highlighted = isBoosted) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Speed,
                            contentDescription = "Volume Booster 200 percent",
                            tint = badgeColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("VOLUME BOOSTER", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f))
                    ) {
                        Text(
                            text = when {
                                !bassState.isEnabled -> "$boosterPct% • BYPASSED (OFF)"
                                isBoosted -> "$boosterPct% • BOOSTING BASS + VOL"
                                boosterPct == 100 -> "100% • SYSTEM MAX"
                                else -> "$boosterPct% • SYSTEM"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "0–100% matches device max volume • 101–200% overdrive boosts overall loudness AND active deep bass",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )

                Slider(
                    value = boosterPct.toFloat(),
                    onValueChange = { onVolumeBoosterChange(it.roundToInt()) },
                    valueRange = 0f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = badgeColor,
                        activeTrackColor = if (isBoosted) badgeColor else ElectricBlue,
                        inactiveTrackColor = ObsidianBlack
                    ),
                    modifier = Modifier.testTag("home_volume_booster_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0% (Mute)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text("100% (Sys Max)", style = MaterialTheme.typography.labelSmall, color = SignalGreen)
                    Text("200% (Overdrive)", style = MaterialTheme.typography.labelSmall, color = SignalAmber)
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(50, 100, 150, 200).forEach { preset ->
                        QuickModeChip(
                            label = "$preset%",
                            selected = boosterPct == preset,
                            onClick = { onVolumeBoosterChange(preset) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("booster_preset_$preset")
                        )
                    }
                }
            }
        }

        // Live Spectrum Visualizer
        item {
            SpectrumVisualizerCard(
                frame = visualizerFrame,
                hasRecordAudioPermission = micGranted,
                onRequestAudioVisualizerPermission = {
                    visualizerPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            )
        }

        // Speaker Protection Summary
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
            containerColor = ObsidianBlack,
            labelColor = TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = CardBorder,
            selectedBorderColor = ElectricBlue
        ),
        modifier = modifier.height(36.dp)
    )
}
