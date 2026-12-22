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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import com.example.ui.theme.SilverBorder
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs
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
    onWooferCoreChange: (Boolean) -> Unit = {},
    onWooferProjectionChange: (Int) -> Unit = {},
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Open Master Header + Recessed Intensity/HPF Fader Bay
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
                            text = "DEEP BASS ENGINE",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            ConsoleStatusPill(
                                text = if (bassState.isEnabled) "ENGAGED" else "BYPASSED",
                                color = if (bassState.isEnabled) SignalGreen else TextMuted
                            )
                            Text(
                                text = "${bassState.activeProfile.displayName} • ${bassState.intensityPercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Switch(
                        checked = bassState.isEnabled,
                        onCheckedChange = onToggleBass,
                        colors = studioSwitchColors(),
                        modifier = Modifier.testTag("bass_engine_master_switch")
                    )
                }

                Spacer(Modifier.height(8.dp))
                Text(
                    text = bassState.activeProfile.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("BASS INTENSITY", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        Text(
                            text = "${bassState.intensityPercent}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (bassState.isEnabled) ElectricBlueBright else TextMuted
                        )
                    }
                    Slider(
                        value = bassState.intensityPercent.toFloat(),
                        onValueChange = { onIntensityChange(it.roundToInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = if (bassState.isEnabled) TextPrimary else TextMuted,
                            activeTrackColor = if (bassState.isEnabled) ElectricBlue else TextMuted,
                            inactiveTrackColor = ElevatedPanel
                        ),
                        modifier = Modifier.testTag("bass_intensity_slider")
                    )

                    HorizontalDivider(thickness = 1.dp, color = CardBorder)
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SUBSONIC HPF FLOOR", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        Text(
                            text = "${bassState.safeHighPassHz.roundToInt()} Hz",
                            style = MaterialTheme.typography.labelLarge,
                            color = CyanGlow
                        )
                    }
                    Slider(
                        value = bassState.safeHighPassHz,
                        onValueChange = onSafeHighPassChange,
                        valueRange = 22f..130f,
                        colors = SliderDefaults.colors(
                            thumbColor = CyanGlow,
                            activeTrackColor = CyanGlow,
                            inactiveTrackColor = ElevatedPanel
                        )
                    )
                }
            }
        }

        // 2. Target Center Frequency Band
        item {
            StudioOpenSection(
                title = "TARGET FREQUENCY BAND",
                subtitle = "Primary shelf center focus",
                accentColor = ElectricBlue,
                trailing = {
                    Text(
                        text = "${bassState.centerHz.toInt()} Hz",
                        style = MaterialTheme.typography.labelLarge,
                        color = ElectricBlueBright
                    )
                }
            ) {
                BassFrequencyChipStrip(
                    selectedCenterHz = bassState.centerHz,
                    onSelectCenterHz = onSelectCenterHz
                )
            }
        }

        // 3. WooferCore 3-Way Acoustic Rack Module
        item {
            BassForgePanel(
                highlighted = bassState.isEnabled && bassState.wooferCoreEnabled,
                accentBorderColor = if (bassState.wooferCoreEnabled) ElectricBlue else null
            ) {
                ConsoleSectionHeader(
                    title = "WOOFERCORE 3-WAY MATRIX",
                    iconTint = if (bassState.wooferCoreEnabled) ElectricBlue else TextMuted,
                    trailing = {
                        ConsoleStatusPill(
                            text = if (bassState.wooferCoreEnabled) "ACTIVE" else "BYPASSED",
                            color = if (bassState.wooferCoreEnabled) SignalGreen else TextMuted
                        )
                    }
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Virtual ported subwoofer synthesis with dynamic 275 Hz anti-masking crossover and far-field mid/vocal projection.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Enable WooferCore 3-Way",
                    subtitle = "Ported sub weight, clean crossover, distant vocal throw",
                    checked = bassState.wooferCoreEnabled,
                    onCheckedChange = onWooferCoreChange,
                    modifier = Modifier.testTag("bass_woofer_core_switch")
                )
                if (bassState.wooferCoreEnabled) {
                    Spacer(Modifier.height(6.dp))
                    ParamSlider(
                        label = "Far-Field Mid & Vocal Throw",
                        valueText = "${bassState.wooferProjectionPercent}%",
                        value = bassState.wooferProjectionPercent.toFloat(),
                        range = 0f..100f
                    ) {
                        onWooferProjectionChange(it.roundToInt())
                    }
                    Spacer(Modifier.height(10.dp))
                    // Flush 4-band crossover readout bay
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, CardBorder, RoundedCornerShape(5.dp))
                            .padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CrossoverReadoutCell("SUB", "34–94 Hz", ElectricBlue, Modifier.weight(1f))
                        VerticalDivider(modifier = Modifier.height(28.dp), thickness = 1.dp, color = CardBorder)
                        CrossoverReadoutCell("XOVER", "275 Hz", CyanGlow, Modifier.weight(1f))
                        VerticalDivider(modifier = Modifier.height(28.dp), thickness = 1.dp, color = CardBorder)
                        CrossoverReadoutCell("MID", "1.1 kHz", CyanAccent, Modifier.weight(1f))
                        VerticalDivider(modifier = Modifier.height(28.dp), thickness = 1.dp, color = CardBorder)
                        CrossoverReadoutCell("VOCAL", "3.1 kHz", SignalGreen, Modifier.weight(1f))
                    }
                }
            }
        }

        // 4. Bass Profiles Keycap Matrix
        item {
            StudioOpenSection(
                title = "BASS PROFILES",
                subtitle = "Select voicing curve",
                accentColor = CyanGlow,
                trailing = {
                    ConsoleStatusPill(
                        text = bassState.activeProfile.displayName.uppercase(),
                        color = ElectricBlue
                    )
                }
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BassProfile.entries.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { profile ->
                                val selected = bassState.activeProfile == profile
                                val bg by animateColorAsState(
                                    targetValue = if (selected) ElevatedPanel else ConsoleRecess,
                                    animationSpec = tween(durationMillis = 140),
                                    label = "profileBg_${profile.name}"
                                )
                                val border by animateColorAsState(
                                    targetValue = if (selected) ElectricBlue else CardBorder,
                                    animationSpec = tween(durationMillis = 140),
                                    label = "profileBorder_${profile.name}"
                                )
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = bg,
                                    border = BorderStroke(1.dp, border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 64.dp)
                                        .clickable { onSelectProfile(profile) }
                                        .testTag("profile_${profile.name.lowercase()}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (selected) TextPrimary else TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(if (selected) ElectricBlue else TextMuted.copy(alpha = 0.3f))
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = profile.tagLine.substringBefore("•").trim(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MetallicSilver else TextMuted,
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

        // 5. Custom Parametric Controls
        if (bassState.activeProfile == BassProfile.CUSTOM_BASS) {
            item {
                val cp = bassState.customParams
                BassForgePanel(highlighted = true, accentBorderColor = CyanGlow) {
                    ConsoleSectionHeader(
                        title = "PARAMETRIC SUBWOOFER",
                        iconTint = CyanGlow,
                        trailing = {
                            ConsoleStatusPill(text = "CUSTOM", color = CyanGlow)
                        }
                    )
                    Spacer(Modifier.height(10.dp))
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

        // 6. Live Frequency Response Curve
        item {
            FrequencyResponseGraph(
                evalMagnitudeDb = evalMagnitudeDb,
                safeHighPassHz = bassState.safeHighPassHz,
                curveKey = bassState
            )
        }

        // 7. Intelligent Acoustic Modes (Open hairline list)
        item {
            StudioOpenSection(
                title = "INTELLIGENT ACOUSTIC MODES",
                accentColor = MetallicSilver
            ) {
                SettingToggleRow("Smart Bass Adaptation", "Analyzes crest & RMS to scale bass dynamically", bassState.smartBassAdaptation) {
                    onSmartModesChange(it, null, null, null)
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow("Smart Vocal Clarity", "Cuts 265 Hz mud & preserves 3.1 kHz vocal focus", bassState.smartVocalClarity) {
                    onSmartModesChange(null, it, null, null)
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow("Cinema Mode", "Expansive theatrical LFE warmth & dialogue focus", bassState.cinemaMode) {
                    onSmartModesChange(null, null, it, null)
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow("Night Mode", "Controls sub-bass peaks & dynamic jumps", bassState.nightMode) {
                    onSmartModesChange(null, null, null, it)
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Ground Shaker Mode",
                    subtitle = "Ultra-deep 48 Hz foundation with cushioned sustain & 350 Hz vocal clarity",
                    checked = bassState.groundShakerMode,
                    onCheckedChange = onGroundShakerModeChange,
                    modifier = Modifier.testTag("bass_ground_shaker_switch")
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Dynamic Loudness",
                    subtitle = "Fletcher-Munson low-volume contour",
                    checked = volumeState.dynamicLoudnessEnabled,
                    onCheckedChange = onDynamicLoudnessChange
                )
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow(
                    title = "Auto Level Balancing",
                    subtitle = "Gentle RMS normalization across tracks",
                    checked = volumeState.autoLevelBalanceEnabled,
                    onCheckedChange = onAutoLevelChange
                )
            }
        }

        // 8. Guided Calibration Rack Plate
        item {
            BassForgePanel(
                highlighted = calibrationState.isPlayingTone,
                accentBorderColor = if (calibrationState.isPlayingTone) SignalAmber else null
            ) {
                ConsoleSectionHeader(
                    title = "GUIDED BASS CALIBRATION",
                    icon = Icons.Rounded.Waves,
                    iconTint = if (calibrationState.isPlayingTone) SignalAmber else MetallicSilver,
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
                    text = "Play pure sine tones on your connected speaker to find the lowest clean frequency before rattling, then set the HPF floor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(30f, 40f, 50f, 65f, 80f, 100f, 120f).forEach { freq ->
                        val active = calibrationState.isPlayingTone && abs(calibrationState.activeFreqHz - freq) < 1f
                        Surface(
                            onClick = { onPlayTone(freq) },
                            shape = RoundedCornerShape(4.dp),
                            color = if (active) ElectricBlue else ConsoleRecess,
                            border = BorderStroke(1.dp, if (active) ElectricBlue else CardBorder),
                            modifier = Modifier.defaultMinSize(minWidth = 66.dp, minHeight = 48.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = "${freq.toInt()} Hz",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) ObsidianBlack else TextPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { if (calibrationState.isPlayingTone) onStopTone() else onPlaySweep() },
                        shape = RoundedCornerShape(5.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    ) {
                        if (calibrationState.isPlayingTone) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop calibration tone", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop (${calibrationState.activeFreqHz.roundToInt()} Hz)")
                        } else {
                            Text("Run 20–200 Hz Sweep")
                        }
                    }

                    if (calibrationState.activeFreqHz > 0f) {
                        OutlinedButton(
                            onClick = {
                                onSafeHighPassChange(calibrationState.activeFreqHz)
                                onStopTone()
                            },
                            shape = RoundedCornerShape(5.dp),
                            border = BorderStroke(1.dp, SilverBorder),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                        ) {
                            Text("Set ${calibrationState.activeFreqHz.roundToInt()} Hz Floor", color = TextPrimary)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenTestToneLab,
                    shape = RoundedCornerShape(5.dp),
                    border = BorderStroke(1.dp, CardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text("Open 20–200 Hz Test Tone Lab", color = TextSecondary)
                }
            }
        }

        // 9. Speaker Protection Telemetry
        item {
            ProtectionTelemetryCard(telemetry = protectionTelemetry)
        }

        // 10. Protection Engine Thresholds
        item {
            StudioOpenSection(
                title = "PROTECTION THRESHOLDS",
                accentColor = SignalAmber
            ) {
                SettingToggleRow("Peak Limiter & Soft Clip Guard", "Prevents digital clipping & square waves", protectionConfig.limiterEnabled) {
                    onUpdateProtectionConfig(protectionConfig.copy(limiterEnabled = it))
                }
                HorizontalDivider(thickness = 1.dp, color = CardBorder)
                SettingToggleRow("DC Offset Removal Filter", "Prevents speaker cone offset asymmetry", protectionConfig.dcOffsetFilterEnabled) {
                    onUpdateProtectionConfig(protectionConfig.copy(dcOffsetFilterEnabled = it))
                }
                Spacer(Modifier.height(10.dp))
                ParamSlider("Limiter Ceiling", "${String.format("%.1f", protectionConfig.limiterCeilingDb)} dBFS", protectionConfig.limiterCeilingDb, -3.0f..-0.2f) {
                    onUpdateProtectionConfig(protectionConfig.copy(limiterCeilingDb = it))
                }
                ParamSlider("Bass Energy Limit", "${(protectionConfig.bassEnergyLimitRatio * 100).roundToInt()}%", protectionConfig.bassEnergyLimitRatio, 0.40f..0.95f) {
                    onUpdateProtectionConfig(protectionConfig.copy(bassEnergyLimitRatio = it))
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun CrossoverReadoutCell(
    label: String,
    value: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = accent)
        Spacer(Modifier.height(2.dp))
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1)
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
            .clip(RoundedCornerShape(5.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder, RoundedCornerShape(5.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(valueText, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = TextPrimary,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = ElevatedPanel
            )
        )
    }
}

@Composable
fun studioSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = ObsidianBlack,
    checkedTrackColor = ElectricBlue,
    uncheckedThumbColor = TextSecondary,
    uncheckedTrackColor = ConsoleRecess,
    uncheckedBorderColor = SilverBorder
)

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
            .defaultMinSize(minHeight = 52.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = studioSwitchColors(),
            modifier = modifier
        )
    }
}
