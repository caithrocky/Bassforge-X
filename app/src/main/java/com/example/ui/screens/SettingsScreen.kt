package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.BluetoothConnectionState
import com.example.data.AppSettings
import com.example.domain.model.AudioCompatibilityReport
import com.example.domain.model.ExternalMediaSessionState
import com.example.ui.components.BassForgePanel
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    settings: AppSettings,
    bluetoothState: BluetoothConnectionState,
    externalMediaState: ExternalMediaSessionState,
    compatibilityReport: AudioCompatibilityReport,
    hasRecordAudioPermission: Boolean,
    onAutoActivateBtChange: (Boolean) -> Unit,
    onAutoRestoreProfileChange: (Boolean) -> Unit,
    onForegroundServiceChange: (Boolean) -> Unit,
    onExternalVisualizerChange: (Boolean) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onResetProtectionCounters: () -> Unit,
    onResetAllSettings: () -> Unit
) {
    val context = LocalContext.current

    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onRefreshTelemetry()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onRefreshTelemetry()
    }

    val recordAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onExternalVisualizerChange(true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Permissions Onboarding & Direct System Shortcuts
        item {
            BassForgePanel {
                Text("PERMISSIONS & ANDROID ACCESS", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "BASSFORGE X requests only permissions genuinely needed for Bluetooth monitoring, media session discovery, and foreground playback.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))

                PermissionRow(
                    title = "Bluetooth Audio Monitoring",
                    description = "Identifies connected Bluetooth speakers (e.g., C15) and restores speaker profiles automatically.",
                    granted = bluetoothState.hasBluetoothPermission,
                    actionLabel = "Grant Bluetooth"
                ) {
                    val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Manifest.permission.BLUETOOTH_CONNECT
                    } else {
                        Manifest.permission.BLUETOOTH
                    }
                    btPermissionLauncher.launch(perm)
                }

                PermissionRow(
                    title = "Media Session Detection (Notification Access)",
                    description = "Required by Android MediaSessionManager to detect Spotify, YouTube Music, VLC & Poweramp playback.",
                    granted = externalMediaState.notificationAccessGranted,
                    actionLabel = "Open Access Settings"
                ) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val notifGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    PermissionRow(
                        title = "Playback & Quick Control Notifications",
                        description = "Displays persistent play/pause and Bass ON/OFF quick control in the notification shade.",
                        granted = notifGranted,
                        actionLabel = "Grant Notifications"
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                PermissionRow(
                    title = "External Audio Visualizer (Optional)",
                    description = "Only required if visualizing external apps via Android Visualizer API. Internal Player needs zero mic permissions.",
                    granted = hasRecordAudioPermission,
                    actionLabel = "Grant Mic Capture"
                ) {
                    recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }

                val powerMgr = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
                val ignoringBatteryOpt = powerMgr.isIgnoringBatteryOptimizations(context.packageName)
                PermissionRow(
                    title = "Unrestricted Background Audio",
                    description = if (ignoringBatteryOpt) {
                        "Battery optimization is bypassed for uninterrupted background bass processing."
                    } else {
                        "Allow unrestricted battery usage so Android does not pause background audio on screen-off."
                    },
                    granted = ignoringBatteryOpt,
                    actionLabel = "Open Battery Settings"
                ) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = Uri.fromParts("package", context.packageName, null)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open App System Settings", color = TextPrimary)
                }
            }
        }

        // Automation & Background Operation
        item {
            BassForgePanel {
                Text("AUTOMATION & BACKGROUND ENGINE", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Auto-Activate on Bluetooth Playback",
                    subtitle = "Engages Deep Bass automatically when Bluetooth speaker playback starts",
                    checked = settings.autoActivateOnBluetooth,
                    onCheckedChange = onAutoActivateBtChange
                )
                SettingToggleRow(
                    title = "Auto-Restore Speaker Profiles",
                    subtitle = "Loads saved DSP & protection settings per speaker",
                    checked = settings.autoRestoreSpeakerProfile,
                    onCheckedChange = onAutoRestoreProfileChange
                )
                SettingToggleRow(
                    title = "Foreground Quick Control Service",
                    subtitle = "Keeps offline audio engine & Quick Bass toggle active with screen off",
                    checked = settings.foregroundServiceEnabled,
                    onCheckedChange = onForegroundServiceChange
                )
                SettingToggleRow(
                    title = "External App Spectrum Capture",
                    subtitle = "Use Android Visualizer API when external music apps play",
                    checked = settings.externalVisualizerEnabled,
                    onCheckedChange = { want ->
                        if (want && !hasRecordAudioPermission) {
                            recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            onExternalVisualizerChange(want)
                        }
                    }
                )
            }
        }

        // Real-Time Hardware & OS Compatibility Report
        item {
            BassForgePanel(highlighted = true) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("REAL-TIME COMPATIBILITY REPORT", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    TextButton(onClick = onRefreshTelemetry) {
                        Text("Re-Probe HAL", color = CyanAccent)
                    }
                }

                Text(
                    text = "${compatibilityReport.deviceManufacturer} ${compatibilityReport.deviceModel} • Android ${compatibilityReport.androidVersion} (API ${compatibilityReport.apiLevel})",
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanAccent
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = compatibilityReport.summaryNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))

                compatibilityReport.effects.forEach { item ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, CardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    text = if (item.attachedToSession) "ATTACHED" else if (item.isAvailable) "AVAILABLE" else "UNAVAILABLE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (item.attachedToSession) SignalGreen else if (item.isAvailable) ElectricBlue else SignalAmber
                                )
                            }
                            Text(item.notes, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.external_audio_limitation_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }

        // Safety Disclaimer & Reset Options
        item {
            BassForgePanel {
                Text("SAFETY & RESET", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.speaker_safety_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalAmber
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onResetProtectionCounters,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Clear Clip Log", color = TextPrimary)
                    }
                    Button(
                        onClick = onResetAllSettings,
                        colors = ButtonDefaults.buttonColors(containerColor = SignalRed, contentColor = TextPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reset_all_settings_button")
                    ) {
                        Text("Factory Reset")
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ObsidianBlack,
        border = BorderStroke(1.dp, if (granted) SignalGreen.copy(alpha = 0.4f) else CardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                Text(
                    text = if (granted) "GRANTED" else "NEEDED",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) SignalGreen else SignalAmber
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            if (!granted) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = ObsidianBlack),
                    modifier = Modifier.height(40.dp)
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
