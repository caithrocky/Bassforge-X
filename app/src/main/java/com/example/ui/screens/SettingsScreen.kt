package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import com.example.phantom.PhantomInactivityScheduler
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ConsoleSectionHeader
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Page Heading
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp)
            ) {
                Text(
                    text = "PERMISSIONS & ANDROID ACCESS",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "System access, automation, Phantom Mode controls, and real-time HAL telemetry.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        // 2. Permissions (Open hairline list directly on carbon canvas)
        item {
            StudioOpenSection(
                title = "SYSTEM PERMISSIONS",
                accentColor = ElectricBlue
            ) {
                PermissionLineItem(
                    title = "Bluetooth Audio Monitoring",
                    description = "Identifies connected Bluetooth speakers and restores saved speaker profiles automatically.",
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
                HorizontalDivider(thickness = 1.dp, color = CardBorder)

                PermissionLineItem(
                    title = "Media Session Detection",
                    description = "Allows Android MediaSessionManager to track Spotify, YouTube Music, VLC & Poweramp.",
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
                HorizontalDivider(thickness = 1.dp, color = CardBorder)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val notifGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    PermissionLineItem(
                        title = "Quick Control Notification",
                        description = "Displays a persistent ON/OFF toggle in the shade whenever active.",
                        granted = notifGranted,
                        actionLabel = "Grant Notifications"
                    ) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    HorizontalDivider(thickness = 1.dp, color = CardBorder)
                }

                PermissionLineItem(
                    title = "External Audio Visualizer",
                    description = "Optional microphone capture permission used by Android Visualizer API.",
                    granted = hasRecordAudioPermission,
                    actionLabel = "Grant Mic Capture"
                ) {
                    recordAudioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)

                val powerMgr = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                val ignoringBatteryOpt = powerMgr.isIgnoringBatteryOptimizations(context.packageName)
                PermissionLineItem(
                    title = "Unrestricted Background Audio",
                    description = if (ignoringBatteryOpt) {
                        "Battery optimization disabled for uninterrupted background DSP."
                    } else {
                        "Allow unrestricted battery usage so Android keeps background audio processing alive."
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

                Spacer(Modifier.height(10.dp))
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
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(1.dp, SilverBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Open App System Settings", color = TextPrimary)
                }
            }
        }

        // 3. Automation & Background Engine (Open hairline list)
        item {
            StudioOpenSection(
                title = "AUTOMATION & ENGINE",
                accentColor = CyanGlow
            ) {
                SettingToggleRow(
                    title = "Auto-Activate on Bluetooth Playback",
                    subtitle = "Engages Deep Bass automatically when a Bluetooth speaker plays",
                    checked = settings.autoActivateOnBluetooth,
                    onCheckedChange = onAutoActivateBtChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Auto-Restore Speaker Profiles",
                    subtitle = "Loads saved DSP & protection settings per speaker",
                    checked = settings.autoRestoreSpeakerProfile,
                    onCheckedChange = onAutoRestoreProfileChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Active Control Notification",
                    subtitle = "Persistent ON/OFF notification while active in background",
                    checked = settings.foregroundServiceEnabled,
                    onCheckedChange = onForegroundServiceChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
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
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Safe Compatibility Engine",
                    subtitle = "Fallback Equalizer + BassBoost if device HAL mutes DynamicsProcessing",
                    checked = settings.compatibilitySafeMode,
                    onCheckedChange = onCompatibilitySafeModeChange
                )
            }
        }

        // 4. Phantom Mode Configuration (Machined Rack Plate)
        item {
            BassForgePanel(highlighted = overlayGranted) {
                ConsoleSectionHeader(
                    title = "PHANTOM MODE",
                    iconTint = if (overlayGranted) SignalGreen else SignalAmber,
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
                    color = ElectricBlueBright
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = phantomCapabilityReport.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(thickness = 1.dp, color = CardBorder)

                PermissionLineItem(
                    title = "Lockscreen Overlay",
                    description = if (overlayGranted) {
                        "Granted — Phantom Mode can appear over the lockscreen on screen-off."
                    } else {
                        "Required on Android 10–14 to auto-launch when locking from other apps."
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

                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(4.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Column {
                        Text("GESTURE MAP", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Left: Previous • Right: Next • Up: Pause • Down: Resume • Double Tap / Power: Exit",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }

                if (phantomCapabilityReport.hasProximitySensor || phantomCapabilityReport.hasSignificantMotionSensor || phantomCapabilityReport.detectedWakeSensors.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "WAKE SENSORS: " + buildList {
                            if (phantomCapabilityReport.hasProximitySensor) add("Proximity Wave")
                            if (phantomCapabilityReport.hasSignificantMotionSensor) add("Lift Motion")
                            addAll(phantomCapabilityReport.detectedWakeSensors)
                        }.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanAccent
                    )
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(thickness = 1.dp, color = CardBorder)

                SettingToggleRow(
                    title = "Auto-Enable After Inactivity",
                    subtitle = if (overlayGranted) {
                        "Launches pure-black Phantom Mode automatically when idle"
                    } else {
                        "Works in-app; grant Overlay above for background detection"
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
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Only Trigger When Screen Off",
                    subtitle = "Arms on sleep during playback and closes once unlocked",
                    checked = settings.phantomSleepTriggerEnabled,
                    onCheckedChange = onPhantomSleepTriggerChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Keep Touch Ready (OLED Black)",
                    subtitle = "Responds to swipes without pressing Power (slightly higher draw)",
                    checked = settings.phantomKeepTouchAwakeEnabled,
                    onCheckedChange = onPhantomKeepTouchAwakeChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Wave / Lift Sensor Wake",
                    subtitle = "Briefly wakes the Phantom display when waving or lifting",
                    checked = settings.phantomSensorWakeEnabled,
                    onCheckedChange = onPhantomSensorWakeChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Subtle Gesture Haptics",
                    subtitle = "Brief tactile tick when a gesture registers",
                    checked = settings.phantomHapticsEnabled,
                    onCheckedChange = onPhantomHapticsChange
                )

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            shape = RoundedCornerShape(5.dp),
                            border = BorderStroke(1.dp, SilverBorder),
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
                        shape = RoundedCornerShape(5.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricBlue,
                            contentColor = ObsidianBlack
                        ),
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

        // 5. Real-Time HAL Compatibility Report (Open Section)
        item {
            StudioOpenSection(
                title = "HAL COMPATIBILITY",
                accentColor = MetallicSilver,
                trailing = {
                    TextButton(
                        onClick = onRefreshTelemetry,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("RE-PROBE", style = MaterialTheme.typography.labelSmall, color = ElectricBlue)
                    }
                }
            ) {
                Text(
                    text = "${PhantomCapabilityProbe.formatDeviceName(compatibilityReport.deviceManufacturer, compatibilityReport.deviceModel)} • Android ${compatibilityReport.androidVersion} (API ${compatibilityReport.apiLevel})",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = compatibilityReport.summaryNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                ) {
                    compatibilityReport.effects.forEachIndexed { idx, item ->
                        val statusColor = when {
                            item.attachedToSession -> SignalGreen
                            item.isAvailable -> ElectricBlueBright
                            else -> SignalAmber
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .background(statusColor)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                    ConsoleStatusPill(
                                        text = if (item.attachedToSession) "ATTACHED" else if (item.isAvailable) "AVAILABLE" else "UNAVAILABLE",
                                        color = statusColor
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(item.notes, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                            }
                        }
                        if (idx < compatibilityReport.effects.lastIndex) {
                            HorizontalDivider(thickness = 1.dp, color = CardBorder)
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

        // 6. Build Metadata Strip
        item {
            StudioOpenSection(
                title = "BUILD IDENTITY",
                accentColor = SignalGreen,
                trailing = {
                    ConsoleStatusPill(
                        text = "v${BuildConfig.VERSION_NAME}",
                        color = SignalGreen
                    )
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, SilverBorder.copy(alpha = 0.4f)),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.bassforge_logo_mark),
                            contentDescription = "BASSFORGE X official logo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(5.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    VerticalDivider(modifier = Modifier.height(32.dp), thickness = 1.dp, color = CardBorder)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text("VERSION", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${BuildConfig.VERSION_NAME} (#${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                    }
                    VerticalDivider(modifier = Modifier.height(32.dp), thickness = 1.dp, color = CardBorder)
                    Column(
                        modifier = Modifier
                            .weight(1.4f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text("PACKAGE", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = BuildConfig.APPLICATION_ID,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 7. Safety & Reset Controls
        item {
            StudioOpenSection(
                title = "SAFETY & RESET",
                accentColor = SignalAmber
            ) {
                Text(
                    text = stringResource(R.string.speaker_safety_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = SignalAmber
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onResetProtectionCounters,
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, SilverBorder),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Clear Clip Log", color = TextPrimary)
                    }
                    Button(
                        onClick = onResetAllSettings,
                        shape = RoundedCornerShape(5.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalRed,
                            contentColor = TextPrimary
                        ),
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

        item { Spacer(Modifier.height(8.dp)) }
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
            .clip(RoundedCornerShape(5.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder, RoundedCornerShape(5.dp))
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
            Text(
                text = PhantomInactivityScheduler.formatTimeout(sliderVal.toInt()),
                style = MaterialTheme.typography.labelMedium,
                color = ElectricBlueBright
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
                thumbColor = TextPrimary,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = ElevatedPanel
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("phantom_inactivity_slider")
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PhantomInactivityScheduler.PRESET_TIMEOUTS_SECONDS.forEach { preset ->
                val selected = timeoutSeconds == preset
                Surface(
                    onClick = {
                        sliderVal = preset.toFloat()
                        onTimeoutChange(preset)
                    },
                    shape = RoundedCornerShape(4.dp),
                    color = if (selected) ElevatedPanel else ObsidianBlack,
                    border = BorderStroke(1.dp, if (selected) ElectricBlue else CardBorder),
                    modifier = Modifier.defaultMinSize(minWidth = 60.dp, minHeight = 48.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = PhantomInactivityScheduler.formatTimeout(preset),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) TextPrimary else TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionLineItem(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = TextPrimary,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            ConsoleStatusPill(
                text = if (granted) "GRANTED" else "REQUIRED",
                color = if (granted) SignalGreen else SignalAmber
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
        if (!granted) {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricBlue,
                    contentColor = ObsidianBlack
                ),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
