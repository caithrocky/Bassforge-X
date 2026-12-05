package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.unit.dp
import com.example.audio.BluetoothConnectionState
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.SpeakerProfile
import com.example.ui.components.BassForgePanel
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Live Bluetooth & Routing Monitor
        item {
            BassForgePanel(highlighted = bluetoothState.isA2dpConnected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("BLUETOOTH & AUDIO ROUTING", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                        Text(
                            text = bluetoothState.lastEventMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bluetoothState.isA2dpConnected) SignalGreen else TextSecondary
                        )
                    }
                    Icon(
                        Icons.Rounded.BluetoothConnected,
                        contentDescription = null,
                        tint = if (bluetoothState.isA2dpConnected) CyanAccent else TextMuted
                    )
                }

                Spacer(Modifier.height(10.dp))
                SettingToggleRow(
                    title = "Automatic Speaker Profile Restoration",
                    subtitle = "Automatically restore saved bass, EQ, and limiter settings on connect",
                    checked = autoRestoreProfile,
                    onCheckedChange = onAutoRestoreChange
                )
                SettingToggleRow(
                    title = "Manual Override Switch",
                    subtitle = "Prevent Bluetooth connection events from auto-toggling Bass Engine",
                    checked = manualOverride,
                    onCheckedChange = onManualOverrideChange
                )
            }
        }

        // Connected Audio Output Hardware
        item {
            Text("DETECTED OUTPUT DEVICES (${connectedDevices.size})", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        }

        items(connectedDevices, key = { "device_${it.deviceKey}" }) { dev ->
            val isRoute = dev.deviceKey == activeDevice.deviceKey
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isRoute) ElectricBlue.copy(alpha = 0.14f) else ObsidianBlack,
                border = BorderStroke(1.dp, if (isRoute) ElectricBlue else CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectDevice(dev) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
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
                        contentDescription = null,
                        tint = if (isRoute) CyanAccent else TextSecondary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(dev.deviceName, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            text = "${dev.deviceType.displayName} • Safe HPF ${dev.deviceType.recommendedHighPassHz.toInt()}Hz",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    if (isRoute) {
                        Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = SignalGreen)
                    }
                }
            }
        }

        // Saved Speaker Profiles
        item {
            Spacer(Modifier.height(4.dp))
            Text("SAVED SPEAKER PROFILES (${savedProfiles.size})", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        }

        items(savedProfiles, key = { "profile_${it.deviceKey}" }) { profile ->
            val isSelected = profile.deviceKey == activeProfile.deviceKey
            BassForgePanel(highlighted = isSelected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectProfile(profile) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.deviceName,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isSelected) CyanAccent else TextPrimary
                        )
                        Text(
                            text = "${profile.deviceType.displayName} • ${profile.bassProfile.displayName} (${profile.bassIntensityPercent}%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "Gain +${String.format("%.1f", profile.enhancedGainDb)}dB • EQ ${if (profile.eqEnabled) profile.eqPreset.displayName else "OFF"} • HPF ${profile.safeHighPassHz.toInt()}Hz",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                    }

                    IconButton(onClick = { renamingProfile = profile }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename profile", tint = TextSecondary)
                    }
                    IconButton(onClick = { onResetProfile(profile.deviceKey) }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reset profile to recommended", tint = ElectricBlue)
                    }
                    if (!isSelected) {
                        IconButton(onClick = { onDeleteProfile(profile.deviceKey) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete profile", tint = TextMuted)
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
            title = { Text("Rename Speaker Profile") },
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
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingProfile = null }) { Text("Cancel") }
            }
        )
    }
}
