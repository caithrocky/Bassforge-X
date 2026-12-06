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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.BassEngineState
import com.example.domain.model.BassProfile
import com.example.domain.model.CustomBassParams
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VolumeEngineState
import com.example.dsp.CalibrationState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.BassFrequencyChipStrip
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.components.FrequencyResponseGraph
import com.example.ui.components.ProtectionTelemetryCard
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SilverBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BassEngineScreen(
    bassState: BassEngineState,
    volumeState: VolumeEngineState,
    protectionConfig: ProtectionConfig,
    protectionTelemetry: ProtectionTelemetry,
    calibrationState: CalibrationState,
    evalMagnitudeDb: (Double) -> Double,
    onToggleBass: (Boolean) -> Unit,
    onSelectProfile: (BassProfile) -> Unit,
    onIntensityChange: (Int) -> Unit,
    onUpdateCustomParams: (CustomBassParams) -> Unit,
    onSafeHighPassChange: (Float) -> Unit,
    onSmartModesChange: (adaptation: Boolean?, vocal: Boolean?, cinema: Boolean?, night: Boolean?) -> Unit,
    onGroundShakerModeChange: (Boolean) -> Unit = {},
    onUpdateProtectionConfig: (ProtectionConfig) -> Unit,
    onDynamicLoudnessChange: (Boolean) -> Unit,
    onAutoLevelChange: (Boolean) -> Unit,
    onPlayTone: (Float) -> Unit,
    onPlaySweep: () -> Unit,
    onStopTone: () -> Unit,
    onSelectCenterHz: (Float) -> Unit = {},
    onOpenTestToneLab: () -> Unit = {}
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Deep Bass Engine Master & Drive Header
        item {
            BassForgePanel(highlighted = bassState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = "DEEP BASS ENGINE",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ConsoleStatusPill(
                                text = if (bassState.isEnabled) "ENGAGED" else "BYPASSED",
                                color = if (bassState.isEnabled) SignalGreen else TextMuted
                            )
                            Text(
                                text = "${bassState.activeProfile.displayName} • ${bassState.intensityPercent}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (bassState.isEnabled) CyanAccent else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Switch(
                        checked = bassState.isEnabled,
                        onCheckedChange = onToggleBass,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBlack,
                            checkedTrackColor = ElectricBlue,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = ConsoleRecess,
                            uncheckedBorderColor = SilverBorder
                        ),
                        modifier = Modifier.testTag("bass_engine_master_switch")
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = bassState.activeProfile.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("BASS INTENSITY", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        ConsoleStatusPill(
                            text = "${bassState.intensityPercent}%",
                            color = if (bassState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                    Slider(
                        value = bassState.intensityPercent.toFloat(),
                        onValueChange = { onIntensityChange(it.roundToInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = if (bassState.isEnabled) CyanAccent else TextMuted,
                            activeTrackColor = if (bassState.isEnabled) ElectricBlue else TextMuted,
                            inactiveTrackColor = ObsidianBlack
                        ),
                        modifier = Modifier.testTag("bass_intensity_slider")
                    )

                    HorizontalDivider(color = CardBorder.copy(alpha = 0.5f))
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SUBSONIC HPF FLOOR", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        ConsoleStatusPill(
                            text = "${bassState.safeHighPassHz.roundToInt()} Hz",
                            color = ElectricBlue
                        )
                    }
                    Slider(
                        value = bassState.safeHighPassHz,
                        onValueChange = onSafeHighPassChange,
                        valueRange = 22f..130f,
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricBlue,
                            activeTrackColor = CyanAccent,
                            inactiveTrackColor = ObsidianBlack
                        )
                    )
                }
            }
        }

        // 2. Target Center Frequency Chips (40 Hz .. 4000 Hz)
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "TARGET FREQUENCY BAND (CENTER HZ)",
                    icon = Icons.Rounded.Tune,
                    iconTint = CyanAccent,
                    trailing = {
                        ConsoleStatusPill(
                            text = "${bassState.centerHz.toInt()} Hz",
                            color = CyanAccent
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                BassFrequencyChipStrip(
                    selectedCenterHz = bassState.centerHz,
                    onSelectCenterHz = onSelectCenterHz
                )
            }
        }

        // 3. All 8 Selectable Bass Profiles
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "BASS PROFILES",
                    icon = Icons.Rounded.GraphicEq,
                    iconTint = CyanAccent,
                    trailing = {
                        ConsoleStatusPill(
                            text = bassState.activeProfile.displayName.uppercase(),
                            color = CyanAccent
                        )
                    }
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BassProfile.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { profile ->
                                val selected = bassState.activeProfile == profile
                                val cardBg by animateColorAsState(
                                    targetValue = if (selected) ElectricBlue.copy(alpha = 0.18f) else ConsoleRecess,
                                    animationSpec = tween(durationMillis = 180),
                                    label = "profileBg_${profile.name}"
                                )
                                val borderColor by animateColorAsState(
                                    targetValue = if (selected) ElectricBlue else CardBorder,
                                    animationSpec = tween(durationMillis = 180),
                                    label = "profileBorder_${profile.name}"
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = cardBg,
                                    border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 68.dp)
                                        .clickable { onSelectProfile(profile) }
                                        .testTag("profile_${profile.name.lowercase()}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = profile.displayName,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = if (selected) CyanAccent else TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.CheckCircle,
                                                    contentDescription = "Selected profile",
                                                    tint = CyanAccent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = profile.tagLine.substringBefore("•").trim(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) TextSecondary else TextMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Custom Bass Parametric Controls (shown when CUSTOM_BASS selected)
        if (bassState.activeProfile == BassProfile.CUSTOM_BASS) {
            item {
                val cp = bassState.customParams
                BassForgePanel(highlighted = true) {
                    ConsoleSectionHeader(
                        title = "CUSTOM PARAMETRIC SUBWOOFER",
                        icon = Icons.Rounded.Tune,
                        iconTint = CyanAccent,
                        trailing = {
                            ConsoleStatusPill(text = "PARAMETRIC", color = CyanAccent)
                        }
                    )
                    Spacer(Modifier.height(12.dp))

                    ParamSlider("Low-Shelf Frequency", "${cp.shelfFreqHz.roundToInt()} Hz", cp.shelfFreqHz, 45f..150f) {
                        onUpdateCustomParams(cp.copy(shelfFreqHz = it))
                    }
                    ParamSlider("Low-Shelf Gain", "+${String.format("%.1f", cp.shelfGainDb)} dB", cp.shelfGainDb, 0f..22f) {
                        onUpdateCustomParams(cp.copy(shelfGainDb = it))
                    }
                    ParamSlider("Kick Punch Freq", "${cp.punchFreqHz.roundToInt()} Hz", cp.punchFreqHz, 65f..180f) {
                        onUpdateCustomParams(cp.copy(punchFreqHz = it))
                    }
                    ParamSlider("Kick Punch Gain", "${String.format("%.1f", cp.punchGainDb)} dB", cp.punchGainDb, -3f..12f) {
                        onUpdateCustomParams(cp.copy(punchGainDb = it))
                    }
                    ParamSlider("Harmonic Sub Synthesis", "${(cp.harmonicDrive * 100).roundToInt()}%", cp.harmonicDrive, 0f..1f) {
                        onUpdateCustomParams(cp.copy(harmonicDrive = it))
                    }
                }
            }
        }

        // 4. Live Frequency Response Curve
        item {
            FrequencyResponseGraph(
                evalMagnitudeDb = evalMagnitudeDb,
                safeHighPassHz = bassState.safeHighPassHz
            )
        }

        // 5. Intelligent Acoustic Modes
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "INTELLIGENT ACOUSTIC MODES",
                    icon = Icons.Rounded.AutoAwesome,
                    iconTint = ElectricBlue
                )
                Spacer(Modifier.height(8.dp))
                SettingToggleRow("Smart Bass Adaptation", "Analyzes track crest & RMS to scale bass dynamically", bassState.smartBassAdaptation) {
                    onSmartModesChange(it, null, null, null)
                }
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow("Smart Vocal Clarity", "Cuts 265Hz mud & preserves 3.1kHz vocal intelligibility", bassState.smartVocalClarity) {
                    onSmartModesChange(null, it, null, null)
                }
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow("Cinema Mode", "Expansive theatrical LFE warmth & dialogue focus", bassState.cinemaMode) {
                    onSmartModesChange(null, null, it, null)
                }
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow("Night Mode", "Controls sub-bass peaks & compresses dynamic jumps", bassState.nightMode) {
                    onSmartModesChange(null, null, null, it)
                }
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Ground Shaker Mode",
                    subtitle = "Ultra-deep 48 Hz soft sub-bass foundation with cushioned Bluetooth sustain & extra 350 Hz vocal clarity",
                    checked = bassState.groundShakerMode,
                    onCheckedChange = onGroundShakerModeChange,
                    modifier = Modifier.testTag("bass_ground_shaker_switch")
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Dynamic Loudness",
                    subtitle = "Fletcher-Munson low-volume contour",
                    checked = volumeState.dynamicLoudnessEnabled,
                    onCheckedChange = onDynamicLoudnessChange
                )
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow(
                    title = "Auto Level Balancing",
                    subtitle = "Gentle RMS normalization across tracks",
                    checked = volumeState.autoLevelBalanceEnabled,
                    onCheckedChange = onAutoLevelChange
                )
            }
        }

        // 6. Guided Bass Calibration (Real Test Tones)
        item {
            BassForgePanel(highlighted = calibrationState.isPlayingTone) {
                ConsoleSectionHeader(
                    title = "GUIDED BASS CALIBRATION",
                    icon = Icons.Rounded.Waves,
                    iconTint = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue,
                    trailing = if (calibrationState.isPlayingTone) {
                        {
                            ConsoleStatusPill(
                                text = "TONE ${calibrationState.activeFreqHz.roundToInt()} Hz",
                                color = SignalAmber
                            )
                        }
                    } else null
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Play pure sine tones on your connected speaker. Find the lowest frequency that sounds clean without rattling, then tap Set Floor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(30f, 40f, 50f, 65f, 80f, 100f, 120f).forEach { freq ->
                        val active = calibrationState.isPlayingTone && kotlin.math.abs(calibrationState.activeFreqHz - freq) < 1f
                        FilledTonalButton(
                            onClick = { onPlayTone(freq) },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (active) CyanAccent else CardBorder),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (active) ElectricBlue else ConsoleRecess,
                                contentColor = if (active) ObsidianBlack else TextPrimary
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("${freq.toInt()} Hz", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { if (calibrationState.isPlayingTone) onStopTone() else onPlaySweep() },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        if (calibrationState.isPlayingTone) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop calibration tone")
                            Spacer(Modifier.width(6.dp))
                            Text("Stop (${calibrationState.activeFreqHz.roundToInt()} Hz)")
                        } else {
                            Text("Run 20–200Hz Sweep")
                        }
                    }

                    if (calibrationState.activeFreqHz > 0f) {
                        OutlinedButton(
                            onClick = {
                                onSafeHighPassChange(calibrationState.activeFreqHz)
                                onStopTone()
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.65f)),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Set ${calibrationState.activeFreqHz.roundToInt()}Hz Floor", color = CyanAccent)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenTestToneLab,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Open Dedicated 20–200 Hz Test Tone Lab", color = CyanAccent)
                }
            }
        }

        // 7. Speaker Protection Telemetry
        item {
            ProtectionTelemetryCard(telemetry = protectionTelemetry)
        }

        // 8. Speaker Protection Thresholds
        item {
            BassForgePanel {
                ConsoleSectionHeader(
                    title = "PROTECTION ENGINE THRESHOLDS",
                    icon = Icons.Rounded.Shield,
                    iconTint = SignalAmber
                )
                Spacer(Modifier.height(8.dp))
                SettingToggleRow("Peak Limiter & Soft Clipping Guard", "Prevents digital clipping & harsh square waves", protectionConfig.limiterEnabled) {
                    onUpdateProtectionConfig(protectionConfig.copy(limiterEnabled = it))
                }
                HorizontalDivider(color = CardBorder.copy(alpha = 0.45f))
                SettingToggleRow("DC Offset Removal Filter", "Prevents speaker cone offset asymmetry", protectionConfig.dcOffsetFilterEnabled) {
                    onUpdateProtectionConfig(protectionConfig.copy(dcOffsetFilterEnabled = it))
                }
                Spacer(Modifier.height(8.dp))
                ParamSlider("Limiter Ceiling", "${String.format("%.1f", protectionConfig.limiterCeilingDb)} dBFS", protectionConfig.limiterCeilingDb, -3.0f..-0.2f) {
                    onUpdateProtectionConfig(protectionConfig.copy(limiterCeilingDb = it))
                }
                ParamSlider("Bass Energy Limit", "${(protectionConfig.bassEnergyLimitRatio * 100).roundToInt()}%", protectionConfig.bassEnergyLimitRatio, 0.40f..0.95f) {
                    onUpdateProtectionConfig(protectionConfig.copy(bassEnergyLimitRatio = it))
                }
            }
        }
    }
}

@Composable
private fun ParamSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            ConsoleStatusPill(text = valueText, color = CyanAccent)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = CyanAccent,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = ObsidianBlack
            )
        )
    }
}

@Composable
fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBlack,
                checkedTrackColor = ElectricBlue,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = ConsoleRecess,
                uncheckedBorderColor = SilverBorder
            ),
            modifier = modifier
        )
    }
}
