package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.BassEngineState
import com.example.domain.model.BassProfile
import com.example.domain.model.CustomBassParams
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VolumeEngineState
import com.example.dsp.CalibrationState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.FrequencyResponseGraph
import com.example.ui.components.ProtectionTelemetryCard
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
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
    onUpdateProtectionConfig: (ProtectionConfig) -> Unit,
    onDynamicLoudnessChange: (Boolean) -> Unit,
    onAutoLevelChange: (Boolean) -> Unit,
    onPlayTone: (Float) -> Unit,
    onPlaySweep: () -> Unit,
    onStopTone: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            BassForgePanel(highlighted = bassState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("DEEP BASS ENGINE", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                        Text(
                            text = "${bassState.activeProfile.displayName} • ${bassState.intensityPercent}% Drive",
                            style = MaterialTheme.typography.labelMedium,
                            color = CyanAccent
                        )
                    }
                    Switch(
                        checked = bassState.isEnabled,
                        onCheckedChange = onToggleBass,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBlack,
                            checkedTrackColor = ElectricBlue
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

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("BASS INTENSITY", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text("${bassState.intensityPercent}%", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
                }
                Slider(
                    value = bassState.intensityPercent.toFloat(),
                    onValueChange = { onIntensityChange(it.roundToInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = CyanAccent, activeTrackColor = ElectricBlue),
                    modifier = Modifier.testTag("bass_intensity_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("SUBSONIC HPF FLOOR", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text("${bassState.safeHighPassHz.roundToInt()} Hz", style = MaterialTheme.typography.labelMedium, color = ElectricBlue)
                }
                Slider(
                    value = bassState.safeHighPassHz,
                    onValueChange = onSafeHighPassChange,
                    valueRange = 22f..130f,
                    colors = SliderDefaults.colors(thumbColor = ElectricBlue, activeTrackColor = CyanAccent)
                )
            }
        }

        // All 8 Selectable Bass Profiles
        item {
            BassForgePanel {
                Text("BASS PROFILES", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BassProfile.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { profile ->
                                val selected = bassState.activeProfile == profile
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) ElectricBlue.copy(alpha = 0.18f) else ObsidianBlack,
                                    border = BorderStroke(1.dp, if (selected) ElectricBlue else CardBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onSelectProfile(profile) }
                                        .testTag("profile_${profile.name.lowercase()}")
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = profile.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (selected) CyanAccent else TextPrimary
                                        )
                                        Text(
                                            text = profile.tagLine.substringBefore("•").trim(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Custom Bass Parametric Controls (shown when CUSTOM_BASS selected or expandable)
        if (bassState.activeProfile == BassProfile.CUSTOM_BASS) {
            item {
                val cp = bassState.customParams
                BassForgePanel(highlighted = true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = CyanAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("CUSTOM PARAMETRIC SUBWOOFER", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    }
                    Spacer(Modifier.height(10.dp))

                    ParamSlider("Low-Shelf Frequency", "${cp.shelfFreqHz.roundToInt()} Hz", cp.shelfFreqHz, 45f..150f) {
                        onUpdateCustomParams(cp.copy(shelfFreqHz = it))
                    }
                    ParamSlider("Low-Shelf Gain", "+${String.format("%.1f", cp.shelfGainDb)} dB", cp.shelfGainDb, 0f..18f) {
                        onUpdateCustomParams(cp.copy(shelfGainDb = it))
                    }
                    ParamSlider("Kick Punch Freq", "${cp.punchFreqHz.roundToInt()} Hz", cp.punchFreqHz, 65f..180f) {
                        onUpdateCustomParams(cp.copy(punchFreqHz = it))
                    }
                    ParamSlider("Kick Punch Gain", "${String.format("%.1f", cp.punchGainDb)} dB", cp.punchGainDb, -3f..10f) {
                        onUpdateCustomParams(cp.copy(punchGainDb = it))
                    }
                    ParamSlider("Harmonic Sub Synthesis", "${(cp.harmonicDrive * 100).roundToInt()}%", cp.harmonicDrive, 0f..1f) {
                        onUpdateCustomParams(cp.copy(harmonicDrive = it))
                    }
                }
            }
        }

        // Live Frequency Response Curve
        item {
            FrequencyResponseGraph(
                evalMagnitudeDb = evalMagnitudeDb,
                safeHighPassHz = bassState.safeHighPassHz
            )
        }

        // Futuristic Smart DSP & Acoustic Modes
        item {
            BassForgePanel {
                Text("INTELLIGENT ACOUSTIC MODES", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                SettingToggleRow("Smart Bass Adaptation", "Analyzes track crest & RMS to scale bass dynamically", bassState.smartBassAdaptation) {
                    onSmartModesChange(it, null, null, null)
                }
                SettingToggleRow("Smart Vocal Clarity", "Cuts 265Hz mud & preserves 3.1kHz vocal intelligibility", bassState.smartVocalClarity) {
                    onSmartModesChange(null, it, null, null)
                }
                SettingToggleRow("Cinema Mode", "Expansive theatrical LFE warmth & dialogue focus", bassState.cinemaMode) {
                    onSmartModesChange(null, null, it, null)
                }
                SettingToggleRow("Night Mode", "Controls sub-bass peaks & compresses dynamic jumps", bassState.nightMode) {
                    onSmartModesChange(null, null, null, it)
                }
                SettingToggleRow("Dynamic Loudness", "Fletcher-Munson low-volume contour", volumeState.dynamicLoudnessEnabled, onDynamicLoudnessChange)
                SettingToggleRow("Auto Level Balancing", "Gentle RMS normalization across tracks", volumeState.autoLevelBalanceEnabled, onAutoLevelChange)
            }
        }

        // Guided Bass Calibration (Real Test Tones)
        item {
            BassForgePanel {
                Text("GUIDED BASS CALIBRATION", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Play pure sine tones on your connected speaker. Find the lowest frequency that sounds clean without rattling, then tap Apply Safe Floor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(30f, 40f, 50f, 65f, 80f, 100f, 120f).forEach { freq ->
                        val active = calibrationState.isPlayingTone && kotlin.math.abs(calibrationState.activeFreqHz - freq) < 1f
                        FilledTonalButton(
                            onClick = { onPlayTone(freq) },
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = if (active) ElectricBlue else ElevatedPanel,
                                contentColor = if (active) ObsidianBlack else TextPrimary
                            ),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("${freq.toInt()} Hz", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { if (calibrationState.isPlayingTone) onStopTone() else onPlaySweep() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        if (calibrationState.isPlayingTone) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop calibration tone")
                            Spacer(Modifier.width(6.dp))
                            Text("Stop (${calibrationState.activeFreqHz.roundToInt()} Hz)")
                        } else {
                            Text("Run 28–130Hz Sweep")
                        }
                    }

                    if (calibrationState.activeFreqHz > 0f) {
                        OutlinedButton(
                            onClick = {
                                onSafeHighPassChange(calibrationState.activeFreqHz)
                                onStopTone()
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Set ${calibrationState.activeFreqHz.roundToInt()}Hz Floor")
                        }
                    }
                }
            }
        }

        // Speaker Protection Thresholds & Telemetry
        item {
            ProtectionTelemetryCard(telemetry = protectionTelemetry)
        }

        item {
            BassForgePanel {
                Text("PROTECTION ENGINE THRESHOLDS", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(8.dp))
                SettingToggleRow("Peak Limiter & Soft Clipping Guard", "Prevents digital clipping & harsh square waves", protectionConfig.limiterEnabled) {
                    onUpdateProtectionConfig(protectionConfig.copy(limiterEnabled = it))
                }
                SettingToggleRow("DC Offset Removal Filter", "Prevents speaker cone offset asymmetry", protectionConfig.dcOffsetFilterEnabled) {
                    onUpdateProtectionConfig(protectionConfig.copy(dcOffsetFilterEnabled = it))
                }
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
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = CyanAccent)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = CyanAccent, activeTrackColor = ElectricBlue)
        )
    }
}

@Composable
fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBlack,
                checkedTrackColor = ElectricBlue
            )
        )
    }
}
