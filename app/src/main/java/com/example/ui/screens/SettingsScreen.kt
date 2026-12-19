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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.R
import com.example.audio.BluetoothConnectionState
import com.example.data.AppSettings
import com.example.domain.model.AudioCompatibilityReport
import com.example.domain.model.ExternalMediaSessionState
import com.example.phantom.PhantomCapabilityProbe
import com.example.phantom.PhantomCapabilityReport
import com.example.phantom.PhantomHardwareSupport
import com.example.phantom.PhantomInactivityScheduler
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.SilverBorder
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
    onCompatibilitySafeModeChange: (Boolean) -> Unit = {},
    phantomCapabilityReport: PhantomCapabilityReport = PhantomCapabilityReport(),
    onPhantomHapticsChange: (Boolean) -> Unit = {},
    onPhantomSleepTriggerChange: (Boolean) -> Unit = {},
    onPhantomKeepTouchAwakeChange: (Boolean) -> Unit = {},
    onPhantomSensorWakeChange: (Boolean) -> Unit = {},
    onPhantomAutoInactivityChange: (Boolean) -> Unit = {},
    onPhantomInactivityTimeoutChange: (Int) -> Unit = {},
    onOverlayStatusRefreshed: () -> Unit = {},
    onOpenPhantomMode: () -> Unit = {},
    onRefreshTelemetry: () -> Unit,
    onResetProtectionCounters: () -> Unit,
    onResetAllSettings: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var overlayGranted by remember { mutableStateOf(PhantomCapabilityProbe.canDrawOverlays(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = PhantomCapabilityProbe.canDrawOverlays(context)
                onOverlayStatusRefreshed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Permissions Onboarding & Direct System Shortcuts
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
                ConsoleSectionHeader(
                    title = "SYSTEM ACCESS STATUS",
                    icon = Icons.Rounded.Security,
                    iconTint = ElectricBlue
                )
                Spacer(Modifier.height(8.dp))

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
                        title = "Quick ON/OFF Control Notification",
                        description = "Displays a persistent BASSFORGE X ON/OFF toggle in the notification shade whenever active.",
                        granted = notifGranted,
                        actionLabel = "Grant Notifications"
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                PermissionRow(
                    title = "External Audio Visualizer (Optional)",
                    description = "Required if visualizing system audio via the Android Visualizer API.",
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

                Spacer(Modifier.height(8.dp))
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
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SilverBorder.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Open App System Settings", color = TextPrimary)
                }
            }
        }

        // 2. Automation & Background Operation
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "AUTOMATION & BACKGROUND ENGINE",
                    icon = Icons.Rounded.Tune,
                    iconTint = CyanAccent
                )
                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Auto-Activate on Bluetooth Playback",
                    subtitle = "Engages Deep Bass automatically when Bluetooth speaker playback starts",
                    checked = settings.autoActivateOnBluetooth,
                    onCheckedChange = onAutoActivateBtChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Auto-Restore Speaker Profiles",
                    subtitle = "Loads saved DSP & protection settings per speaker",
                    checked = settings.autoRestoreSpeakerProfile,
                    onCheckedChange = onAutoRestoreProfileChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Active Background Control Notification",
                    subtitle = "Shows a persistent ON/OFF notification while BASSFORGE X is turned ON and active in the background",
                    checked = settings.foregroundServiceEnabled,
                    onCheckedChange = onForegroundServiceChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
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
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Safe Compatibility Engine (Equalizer + BassBoost)",
                    subtitle = "Uses universal Equalizer + BassBoost on all audio sessions if a device's DynamicsProcessing mutes output",
                    checked = settings.compatibilitySafeMode,
                    onCheckedChange = onCompatibilitySafeModeChange
                )
            }
        }

        // 2b. Phantom Mode (Screen-Lock & Sleep Gestures)
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "PHANTOM MODE • SCREEN-LOCK & SLEEP",
                    icon = Icons.Rounded.TouchApp,
                    iconTint = CyanAccent,
                    trailing = {
                        ConsoleStatusPill(
                            text = phantomCapabilityReport.statusBadge(overlayGranted),
                            color = if (overlayGranted) SignalGreen else SignalAmber
                        )
                    }
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = phantomCapabilityReport.activeModeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = CyanAccent
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = phantomCapabilityReport.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))
                PermissionRow(
                    title = "Lockscreen Overlay (Display over other apps)",
                    description = if (overlayGranted) {
                        "Granted — Android allows Phantom Mode to launch over the lockscreen whenever your screen turns off during playback."
                    } else {
                        "Required on Android 10–14 so Phantom Mode can launch automatically when you lock the phone from Spotify, YouTube, or Home."
                    },
                    granted = overlayGranted,
                    actionLabel = "Allow Overlay"
                ) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                InfoCell(
                    label = "GESTURES (GLOWING WHITE SELF-DRAWING SIGNS)",
                    value = "Swipe Left: Previous • Swipe Right: Next • Swipe Up: Pause • Swipe Down: Resume • Double Tap / Power: Disable Phantom • Back / Hold: Exit",
                    modifier = Modifier.fillMaxWidth()
                )
                if (phantomCapabilityReport.hasProximitySensor || phantomCapabilityReport.hasSignificantMotionSensor || phantomCapabilityReport.detectedWakeSensors.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    InfoCell(
                        label = "ACTIVE WAKE SENSORS",
                        value = buildList {
                            if (phantomCapabilityReport.hasProximitySensor) add("Proximity Wave")
                            if (phantomCapabilityReport.hasSignificantMotionSensor) add("Lift / Significant Motion")
                            addAll(phantomCapabilityReport.detectedWakeSensors)
                        }.joinToString(" • "),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(6.dp))
                SettingToggleRow(
                    title = "Auto-Enable After Inactivity (Background)",
                    subtitle = if (overlayGranted) {
                        "Turns on pure-black Phantom Mode automatically when phone is idle even in other apps; double tap or press Power to disable"
                    } else {
                        "Works in-app now. Grant Overlay above to also detect inactivity and launch from background apps"
                    },
                    checked = settings.phantomAutoInactivityEnabled,
                    onCheckedChange = onPhantomAutoInactivityChange
                )
                if (settings.phantomAutoInactivityEnabled) {
                    PhantomInactivityTimeoutControl(
                        timeoutSeconds = settings.phantomInactivityTimeoutSeconds,
                        onTimeoutChange = onPhantomInactivityTimeoutChange
                    )
                }
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Only Trigger When Phone Sleeps / Screen Off",
                    subtitle = "Arms the pure-black Phantom lockscreen when screen turns off during playback and closes automatically once unlocked",
                    checked = settings.phantomSleepTriggerEnabled,
                    onCheckedChange = onPhantomSleepTriggerChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Keep Touch Ready (Pure-Black OLED Sleep)",
                    subtitle = "Keeps the locked screen pitch-black and touch-ready so swipes respond instantly without pressing Power (uses slightly more battery)",
                    checked = settings.phantomKeepTouchAwakeEnabled,
                    onCheckedChange = onPhantomKeepTouchAwakeChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Wave / Lift Sensor Wake",
                    subtitle = "Briefly wakes the black Phantom screen when you wave over the proximity sensor or lift the phone while locked",
                    checked = settings.phantomSensorWakeEnabled,
                    onCheckedChange = onPhantomSensorWakeChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Subtle Gesture Haptics",
                    subtitle = "Brief tactile confirmation when a sleeping-screen gesture fires",
                    checked = settings.phantomHapticsEnabled,
                    onCheckedChange = onPhantomHapticsChange
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (phantomCapabilityReport.isInfinixOrTranssion) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_DISPLAY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, SilverBorder.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("settings_phone_gesture_button")
                        ) {
                            Text("Phone Settings", color = TextPrimary)
                        }
                    }
                    Button(
                        onClick = onOpenPhantomMode,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = ObsidianBlack),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("settings_open_phantom_button")
                    ) {
                        Text("Enter Phantom Mode", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 3. Real-Time Hardware & OS Compatibility Report
        item {
            BassForgePanel(highlighted = true) {
                ConsoleSectionHeader(
                    title = "REAL-TIME COMPATIBILITY REPORT",
                    icon = Icons.Rounded.Memory,
                    iconTint = CyanAccent,
                    trailing = {
                        TextButton(
                            onClick = onRefreshTelemetry,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Re-Probe HAL", color = CyanAccent)
                        }
                    }
                )

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${PhantomCapabilityProbe.formatDeviceName(compatibilityReport.deviceManufacturer, compatibilityReport.deviceModel)} • Android ${compatibilityReport.androidVersion} (API ${compatibilityReport.apiLevel})",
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
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, CardBorder),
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
                                Text(item.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                ConsoleStatusPill(
                                    text = if (item.attachedToSession) "ATTACHED" else if (item.isAvailable) "AVAILABLE" else "UNAVAILABLE",
                                    color = if (item.attachedToSession) SignalGreen else if (item.isAvailable) ElectricBlue else SignalAmber
                                )
                            }
                            Spacer(Modifier.height(4.dp))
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

        // 4. App Version & Release Build Identity
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "APP VERSION & UPDATE STATUS",
                    icon = Icons.Rounded.Info,
                    iconTint = ElectricBlue,
                    trailing = {
                        ConsoleStatusPill(
                            text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                            color = SignalGreen
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoCell(
                        label = "RELEASE VERSION",
                        value = "BASSFORGE X ${BuildConfig.VERSION_NAME}",
                        modifier = Modifier.weight(1f)
                    )
                    InfoCell(
                        label = "BUILD CODE",
                        value = "Build #${BuildConfig.VERSION_CODE}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                InfoCell(
                    label = "UPDATE & SIGNATURE COMPATIBILITY",
                    value = "${BuildConfig.APPLICATION_ID} • Preserves user profiles across signed release updates",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 5. Safety Disclaimer & Reset Options
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "SAFETY & FACTORY RESET",
                    icon = Icons.Rounded.Warning,
                    iconTint = SignalAmber
                )
                Spacer(Modifier.height(8.dp))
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
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, SilverBorder.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Clear Clip Log", color = TextPrimary)
                    }
                    Button(
                        onClick = onResetAllSettings,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SignalRed, contentColor = TextPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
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
private fun InfoCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhantomInactivityTimeoutControl(
    timeoutSeconds: Int,
    onTimeoutChange: (Int) -> Unit
) {
    var sliderVal by remember(timeoutSeconds) {
        mutableFloatStateOf(timeoutSeconds.toFloat())
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "INACTIVITY TIMEOUT",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
            ConsoleStatusPill(
                text = PhantomInactivityScheduler.formatTimeout(sliderVal.toInt()),
                color = CyanAccent
            )
        }
        Spacer(Modifier.height(4.dp))
        Slider(
            value = sliderVal,
            onValueChange = { sliderVal = it },
            onValueChangeFinished = {
                onTimeoutChange(PhantomInactivityScheduler.clampTimeout(sliderVal.toInt()))
            },
            valueRange = PhantomInactivityScheduler.MIN_TIMEOUT_SECONDS.toFloat()..PhantomInactivityScheduler.MAX_TIMEOUT_SECONDS.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = CyanAccent,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = CardBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("phantom_inactivity_slider")
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PhantomInactivityScheduler.PRESET_TIMEOUTS_SECONDS.forEach { preset ->
                val selected = timeoutSeconds == preset
                FilterChip(
                    selected = selected,
                    onClick = {
                        sliderVal = preset.toFloat()
                        onTimeoutChange(preset)
                    },
                    label = {
                        Text(
                            text = PhantomInactivityScheduler.formatTimeout(preset),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricBlue.copy(alpha = 0.25f),
                        selectedLabelColor = CyanAccent
                    ),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                )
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
        color = ConsoleRecess,
        border = BorderStroke(1.dp, if (granted) SignalGreen.copy(alpha = 0.42f) else CardBorder),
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
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                ConsoleStatusPill(
                    text = if (granted) "GRANTED" else "NEEDED",
                    color = if (granted) SignalGreen else SignalAmber
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(description, style = MaterialTheme.typography.bodySmall, color = TextMuted)
            if (!granted) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = ObsidianBlack),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(actionLabel, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
