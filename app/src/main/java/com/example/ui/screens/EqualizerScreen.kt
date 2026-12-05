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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.EqualizerState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.FrequencyResponseGraph
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    eqState: EqualizerState,
    safeHighPassHz: Float,
    evalMagnitudeDb: (Double) -> Double,
    onSetEqEnabled: (Boolean) -> Unit,
    onSelectBandMode: (EqBandMode) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onBandGainChange: (Int, Float) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Master Equalizer Switch (OFF by default)
        item {
            BassForgePanel(highlighted = eqState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("GRAPHIC EQUALIZER", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                        Text(
                            text = if (eqState.isEnabled) {
                                "${eqState.bandMode.label} Active • ${eqState.activePreset.displayName}"
                            } else {
                                "OFF by default • Independent from Bass Engine"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (eqState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                    Switch(
                        checked = eqState.isEnabled,
                        onCheckedChange = onSetEqEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBlack,
                            checkedTrackColor = ElectricBlue
                        ),
                        modifier = Modifier.testTag("equalizer_master_switch")
                    )
                }

                Spacer(Modifier.height(12.dp))

                // 5-Band / 10-Band / 20-Band Selector
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    EqBandMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = eqState.bandMode == mode,
                            onClick = { onSelectBandMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(idx, EqBandMode.entries.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = ElectricBlue.copy(alpha = 0.25f),
                                activeContentColor = CyanAccent,
                                inactiveContainerColor = ObsidianBlack,
                                inactiveContentColor = TextSecondary
                            )
                        ) {
                            Text(mode.label, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                if (eqState.conflictGuardActive) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBlack,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = SignalAmber)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Conflict Guard active: trimmed sub-160Hz EQ by ${String.format("%.1f", eqState.conflictCompensationDb)} dB to prevent stacking with Bass Engine.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SignalAmber
                            )
                        }
                    }
                }
            }
        }

        // Presets Strip
        item {
            BassForgePanel {
                Text("EQUALIZER PRESETS", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqPreset.entries) { preset ->
                        val selected = eqState.activePreset == preset
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ElectricBlue.copy(alpha = 0.22f) else ObsidianBlack,
                            border = BorderStroke(1.dp, if (selected) ElectricBlue else CardBorder),
                            modifier = Modifier
                                .clickable { onSelectPreset(preset) }
                                .testTag("eq_preset_${preset.name.lowercase()}")
                        ) {
                            Text(
                                text = preset.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) CyanAccent else TextSecondary,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Frequency Response Graph
        item {
            FrequencyResponseGraph(
                evalMagnitudeDb = evalMagnitudeDb,
                safeHighPassHz = safeHighPassHz
            )
        }

        // Independent Band Sliders
        item {
            BassForgePanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${eqState.bandMode.label.uppercase()} FADERS", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    Text("-12 dB to +12 dB", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Spacer(Modifier.height(8.dp))

                eqState.bandMode.frequenciesHz.forEachIndexed { idx, freqHz ->
                    val gain = eqState.bandGainsDb.getOrElse(idx) { 0f }
                    val freqLabel = if (freqHz >= 1000f) {
                        val khz = freqHz / 1000f
                        if (khz % 1f == 0f) "${khz.toInt()} kHz" else "${String.format("%.1f", khz)} kHz"
                    } else {
                        "${freqHz.roundToInt()} Hz"
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = freqLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            modifier = Modifier.width(64.dp)
                        )
                        Slider(
                            value = gain,
                            onValueChange = { onBandGainChange(idx, it) },
                            valueRange = -12f..12f,
                            enabled = eqState.isEnabled,
                            colors = SliderDefaults.colors(
                                thumbColor = if (eqState.isEnabled) CyanAccent else TextMuted,
                                activeTrackColor = if (eqState.isEnabled) ElectricBlue else TextMuted
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format("%+.1f", gain),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!eqState.isEnabled) TextMuted else if (gain >= 0f) CyanAccent else ElectricBlue,
                            modifier = Modifier.width(48.dp)
                        )
                    }
                }
            }
        }
    }
}
