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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.BluetoothConnectionState
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.SpeakerProfile
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevicesScreen(
    bluetoothState: BluetoothConnectionState,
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
    onManualOverrideChange: (Boolean) -> Unit,
    onAutoRestoreChange: (Boolean) -> Unit
) {
    var renamingProfile by remember { mutableStateOf<SpeakerProfile?>(null) }

    val btStatusColor = when {
        bluetoothState.isA2dpConnected -> SignalGreen
        bluetoothState.isBluetoothEnabled -> ElectricBlueBright
        else -> TextMuted
    }
    val btStatusText = when {
        bluetoothState.isA2dpConnected -> "A2DP CONNECTED"
        bluetoothState.isBluetoothEnabled -> "READY • NOT CONNECTED"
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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Live Bluetooth & Routing Monitor
        item {
            BassForgePanel(highlighted = bluetoothState.isA2dpConnected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "BLUETOOTH & AUDIO ROUTING",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(6.dp))
                        ConsoleStatusPill(text = btStatusText, color = btStatusColor)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = bluetoothState.lastEventMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bluetoothState.isA2dpConnected) SignalGreen else TextSecondary
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, btStatusColor.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = btStatusIcon,
                            contentDescription = btStatusText,
                            tint = btStatusColor,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = CardBorder.copy(alpha = 0.5f))

                SettingToggleRow(
                    title = "Automatic Speaker Profile Restoration",
                    subtitle = "Automatically restore saved bass, EQ, and limiter settings on connect",
                    checked = autoRestoreProfile,
                    onCheckedChange = onAutoRestoreChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Manual Override Switch",
                    subtitle = "Prevent Bluetooth connection events from auto-toggling Bass Engine",
                    checked = manualOverride,
                    onCheckedChange = onManualOverrideChange
                )
            }
        }

        // 2. Connected Audio Output Hardware
        item {
            Box(modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp)) {
                ConsoleSectionHeader(
                    title = "DETECTED OUTPUT DEVICES (${connectedDevices.size})",
                    icon = Icons.Rounded.Speaker,
                    iconTint = ElectricBlue
                )
            }
        }

        items(connectedDevices, key = { "device_${it.deviceKey}" }) { dev ->
            val isRoute = dev.deviceKey == activeDevice.deviceKey
            val borderColor by animateColorAsState(
                targetValue = if (isRoute) ElectricBlue else CardBorder,
                animationSpec = tween(durationMillis = 180),
                label = "deviceBorder_${dev.deviceKey}"
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isRoute) ElectricBlue.copy(alpha = 0.14f) else ConsoleRecess,
                border = BorderStroke(if (isRoute) 1.5.dp else 1.dp, borderColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
                    .defaultMinSize(minHeight = 64.dp)
                    .clickable { onSelectDevice(dev) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(ElevatedPanel)
                            .border(1.dp, if (isRoute) ElectricBlue.copy(alpha = 0.6f) else CardBorder, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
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
                            tint = if (isRoute) CyanAccent else TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = dev.deviceName,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${dev.deviceType.displayName} • Safe HPF ${dev.deviceType.recommendedHighPassHz.toInt()} Hz",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    ConsoleStatusPill(
                        text = if (isRoute) "ACTIVE" else "SELECT",
                        color = if (isRoute) SignalGreen else TextSecondary
                    )
                }
            }
        }

        // 3. Saved Speaker Profiles
        item {
            Spacer(Modifier.height(4.dp))
            Box(modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp)) {
                ConsoleSectionHeader(
                    title = "SAVED SPEAKER PROFILES (${savedProfiles.size})",
                    icon = Icons.Rounded.Headphones,
                    iconTint = CyanAccent
                )
            }
        }

        items(savedProfiles, key = { "profile_${it.deviceKey}" }) { profile ->
            val isSelected = profile.deviceKey == activeProfile.deviceKey
            BassForgePanel(highlighted = isSelected) {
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
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = profile.deviceName,
                                style = MaterialTheme.typography.titleMedium,
                                color = if (isSelected) CyanAccent else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${profile.deviceType.displayName} • ${profile.bassProfile.displayName} (${profile.bassIntensityPercent}%)",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        if (isSelected) {
                            ConsoleStatusPill(text = "ACTIVE PROFILE", color = SignalGreen)
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ConsoleStatusPill(
                                text = "+${String.format("%.1f", profile.enhancedGainDb)} dB",
                                color = CyanAccent
                            )
                            ConsoleStatusPill(
                                text = "EQ ${if (profile.eqEnabled) profile.eqPreset.displayName else "OFF"}",
                                color = if (profile.eqEnabled) ElectricBlueBright else TextMuted
                            )
                            ConsoleStatusPill(
                                text = "HPF ${profile.safeHighPassHz.toInt()}Hz",
                                color = TextSecondary
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconButton(
                                onClick = { renamingProfile = profile },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ConsoleRecess)
                                    .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Rename profile", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = { onResetProfile(profile.deviceKey) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ConsoleRecess)
                                    .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Reset profile to recommended", tint = ElectricBlue, modifier = Modifier.size(18.dp))
                            }
                            if (!isSelected) {
                                IconButton(
                                    onClick = { onDeleteProfile(profile.deviceKey) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ConsoleRecess)
                                        .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete profile", tint = TextMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renamingProfile?.let { target ->
        var text by remember(target.deviceKey) { mutableStateOf(target.deviceName) }
        AlertDialog(
            onDismissRequest = { renamingProfile = null },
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
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameProfile(target.deviceKey, text)
                    renamingProfile = null
                }) { Text("Save", color = CyanAccent) }
            },
            dismissButton = {
                TextButton(onClick = { renamingProfile = null }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}
