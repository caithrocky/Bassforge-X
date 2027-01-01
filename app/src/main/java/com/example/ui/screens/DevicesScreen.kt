package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.AudioSplitState
import com.example.audio.BluetoothConnectionState
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.SpeakerProfile
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.components.StudioOpenSection
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SilverBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun DevicesScreen(
    bluetoothState: BluetoothConnectionState,
    audioSplitState: AudioSplitState = AudioSplitState(),
    connectedDevices: List<AudioDeviceSnapshot>,
    activeDevice: AudioDeviceSnapshot,
    activeProfile: SpeakerProfile,
    savedProfiles: List<SpeakerProfile>,
    manualOverride: Boolean,
    autoRestoreProfile: Boolean,
    onSelectDevice: (AudioDeviceSnapshot) -> Unit,
    onSelectProfile: (SpeakerProfile) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onResetProfile: (String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onToggleDeviceAudioSplit: (deviceKey: String, enabled: Boolean) -> Unit = { _, _ -> },
    onManualOverrideChange: (Boolean) -> Unit,
    onAutoRestoreChange: (Boolean) -> Unit
) {
    var renamingProfile by remember { mutableStateOf<SpeakerProfile?>(null) }

    val btStatusColor = when {
        bluetoothState.isA2dpConnected -> SignalGreen
        bluetoothState.isBluetoothEnabled -> CyanGlow
        else -> TextMuted
    }
    val btStatusText = when {
        bluetoothState.isA2dpConnected -> "A2DP CONNECTED"
        bluetoothState.isBluetoothEnabled -> "READY"
        else -> "BLUETOOTH OFF"
    }
    val btStatusIcon = when {
        bluetoothState.isA2dpConnected -> Icons.Rounded.BluetoothConnected
        bluetoothState.isBluetoothEnabled -> Icons.Rounded.BluetoothSearching
        else -> Icons.Rounded.BluetoothDisabled
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Open Routing Header & Automation Toggles
        item {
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
                        Text(
                            text = "BLUETOOTH & AUDIO ROUTING",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        ConsoleStatusPill(text = btStatusText, color = btStatusColor)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = bluetoothState.lastEventMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bluetoothState.isA2dpConnected) SignalGreen else TextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, btStatusColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = btStatusIcon,
                            contentDescription = btStatusText,
                            tint = btStatusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 1.dp, color = CardBorder)

                SettingToggleRow(
                    title = "Auto-Restore Speaker Profile",
                    subtitle = "Load saved bass, EQ, and limiter settings on connect",
                    checked = autoRestoreProfile,
                    onCheckedChange = onAutoRestoreChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Manual Override",
                    subtitle = "Keep current Bass Engine state on Bluetooth events",
                    checked = manualOverride,
                    onCheckedChange = onManualOverrideChange
                )
            }
        }

        // 1b. Per-Device Call / Media Audio Split Status (active Bluetooth device only)
        if (activeDevice.isBluetooth) {
            item {
                val activeMatchesProfile = activeProfile.deviceKey == activeDevice.deviceKey
                val splitEnabled = if (activeMatchesProfile) activeProfile.audioSplitEnabled else audioSplitState.isEnabledForActiveDevice
                val splitPillText = when {
                    audioSplitState.isSplitCurrentlyActive -> "SPLIT ACTIVE"
                    splitEnabled -> "SPLIT ARMED"
                    else -> "OFF"
                }
                val splitPillColor = when {
                    audioSplitState.isSplitCurrentlyActive -> SignalGreen
                    splitEnabled -> CyanGlow
                    else -> TextMuted
                }
                BassForgePanel(
                    highlighted = splitEnabled,
                    accentBorderColor = if (audioSplitState.isSplitCurrentlyActive) SignalGreen else if (splitEnabled) CyanAccent else null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(ConsoleRecess)
                                    .border(1.dp, splitPillColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallSplit,
                                    contentDescription = "Audio Split",
                                    tint = splitPillColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "AUDIO SPLIT",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimary
                                    )
                                    ConsoleStatusPill(text = splitPillText, color = splitPillColor)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "${activeDevice.deviceName} only • ${audioSplitState.statusMessage}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (audioSplitState.isSplitCurrentlyActive) SignalGreen else TextSecondary
                                )
                            }
                        }
                        Switch(
                            checked = splitEnabled,
                            onCheckedChange = { checked ->
                                onToggleDeviceAudioSplit(activeDevice.deviceKey, checked)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianBlack,
                                checkedTrackColor = if (audioSplitState.isSplitCurrentlyActive) SignalGreen else CyanAccent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = ConsoleRecess,
                                uncheckedBorderColor = CardBorder
                            ),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("active_device_audio_split_switch")
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Strictly scoped to this device. Other Bluetooth speakers keep normal call routing.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }

        // 2. Detected Output Hardware
        item {
            StudioOpenSection(
                title = "OUTPUT HARDWARE (${connectedDevices.size})",
                accentColor = ElectricBlue
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    connectedDevices.forEach { dev ->
                        val isRoute = dev.deviceKey == activeDevice.deviceKey
                        val borderColor by animateColorAsState(
                            targetValue = if (isRoute) ElectricBlue else CardBorder,
                            animationSpec = tween(durationMillis = 150),
                            label = "deviceBorder_${dev.deviceKey}"
                        )
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (isRoute) ElevatedPanel else ConsoleRecess,
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 62.dp)
                                .clickable { onSelectDevice(dev) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(62.dp)
                                        .background(if (isRoute) ElectricBlue else CardBorder.copy(alpha = 0f))
                                )
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = when (dev.deviceType) {
                                            OutputDeviceType.BLUETOOTH_SPEAKER -> Icons.Rounded.Speaker
                                            OutputDeviceType.BLUETOOTH_HEADPHONES,
                                            OutputDeviceType.WIRED_HEADPHONES -> Icons.Rounded.Headphones
                                            OutputDeviceType.USB_AUDIO -> Icons.Rounded.Usb
                                            else -> Icons.Rounded.Speaker
                                        },
                                        contentDescription = dev.deviceType.displayName,
                                        tint = if (isRoute) ElectricBlue else TextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 8.dp)
                                    ) {
                                        Text(
                                            text = dev.deviceName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "${dev.deviceType.displayName} • HPF ${dev.deviceType.recommendedHighPassHz.toInt()} Hz",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextMuted
                                        )
                                    }
                                    ConsoleStatusPill(
                                        text = if (isRoute) "ACTIVE" else "SELECT",
                                        color = if (isRoute) SignalGreen else TextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Saved Speaker Profiles
        item {
            StudioOpenSection(
                title = "SAVED PROFILES (${savedProfiles.size})",
                accentColor = MetallicSilver
            ) {
                if (savedProfiles.isEmpty()) {
                    Text(
                        text = "Connect a speaker or headset to save its dedicated tuning profile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }
            }
        }

        items(savedProfiles, key = { "profile_${it.deviceKey}" }) { profile ->
            val isSelected = profile.deviceKey == activeProfile.deviceKey
            BassForgePanel(
                highlighted = isSelected,
                accentBorderColor = if (isSelected) SignalGreen else null
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProfile(profile) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Text(
                                text = profile.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${profile.deviceType.displayName} • ${profile.bassProfile.displayName} (${profile.bassIntensityPercent}%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        if (isSelected) {
                            ConsoleStatusPill(text = "LOADED", color = SignalGreen)
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(thickness = 1.dp, color = CardBorder)
                    Spacer(Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Clean single-line tabular telemetry summary instead of nested pill soup
                        Text(
                            text = "+${String.format("%.1f", profile.enhancedGainDb)} dB  ·  EQ ${if (profile.eqEnabled) profile.eqPreset.displayName else "OFF"}  ·  HPF ${profile.safeHighPassHz.toInt()} Hz",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) CyanAccent else TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = { renamingProfile = profile },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ConsoleRecess)
                                    .border(1.dp, CardBorder, RoundedCornerShape(4.dp))
                            ) {
                                Icon(
                                    Icons.Rounded.Edit,
                                    contentDescription = "Rename profile",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onResetProfile(profile.deviceKey) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(ConsoleRecess)
                                    .border(1.dp, CardBorder, RoundedCornerShape(4.dp))
                            ) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Reset profile to recommended",
                                    tint = ElectricBlueBright,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (!isSelected) {
                                IconButton(
                                    onClick = { onDeleteProfile(profile.deviceKey) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(ConsoleRecess)
                                        .border(1.dp, CardBorder, RoundedCornerShape(4.dp))
                                ) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete profile",
                                        tint = TextMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    val isBluetoothProfile = profile.deviceType == OutputDeviceType.BLUETOOTH_SPEAKER ||
                        profile.deviceType == OutputDeviceType.BLUETOOTH_HEADPHONES
                    if (isBluetoothProfile) {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(thickness = 1.dp, color = CardBorder)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallSplit,
                                    contentDescription = null,
                                    tint = if (profile.audioSplitEnabled) CyanAccent else TextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Call / Media Audio Split",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (profile.audioSplitEnabled) TextPrimary else TextSecondary
                                    )
                                    Text(
                                        text = "Calls on Phone • Media on this speaker",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted
                                    )
                                }
                            }
                            Switch(
                                checked = profile.audioSplitEnabled,
                                onCheckedChange = { enabled ->
                                    onToggleDeviceAudioSplit(profile.deviceKey, enabled)
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = ObsidianBlack,
                                    checkedTrackColor = CyanAccent,
                                    uncheckedThumbColor = TextSecondary,
                                    uncheckedTrackColor = ConsoleRecess,
                                    uncheckedBorderColor = CardBorder
                                ),
                                modifier = Modifier
                                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                    .testTag("audio_split_switch_${profile.deviceKey}")
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }

    renamingProfile?.let { target ->
        var text by remember(target.deviceKey) { mutableStateOf(target.deviceName) }
        AlertDialog(
            onDismissRequest = { renamingProfile = null },
            shape = RoundedCornerShape(8.dp),
            containerColor = ElevatedPanel,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Rename Speaker Profile", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Speaker Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(4.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameProfile(target.deviceKey, text)
                        renamingProfile = null
                    },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("SAVE", color = ElectricBlue) }
            },
            dismissButton = {
                TextButton(
                    onClick = { renamingProfile = null },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) { Text("CANCEL", color = SilverBorder) }
            }
        )
    }
}
