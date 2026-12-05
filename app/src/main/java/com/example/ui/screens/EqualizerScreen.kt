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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.EqualizerState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.components.FrequencyResponseGraph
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
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Master Equalizer Switch (OFF by default)
        item {
            BassForgePanel(highlighted = eqState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "GRAPHIC EQUALIZER",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary
                            )
                            ConsoleStatusPill(
                                text = if (eqState.isEnabled) "ON" else "OFF",
                                color = if (eqState.isEnabled) SignalGreen else TextMuted
                            )
                        }
                        Spacer(Modifier.height(4.dp))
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
                            checkedTrackColor = ElectricBlue,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = ConsoleRecess,
                            uncheckedBorderColor = SilverBorder
                        ),
                        modifier = Modifier.testTag("equalizer_master_switch")
                    )
                }

                Spacer(Modifier.height(12.dp))

                // 5-Band / 10-Band / 20-Band Selector
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    EqBandMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = eqState.bandMode == mode,
                            onClick = { onSelectBandMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(idx, EqBandMode.entries.size),
                            border = BorderStroke(
                                1.dp,
                                if (eqState.bandMode == mode) ElectricBlue else CardBorder
                            ),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = ElectricBlue.copy(alpha = 0.24f),
                                activeContentColor = CyanAccent,
                                inactiveContainerColor = ConsoleRecess,
                                inactiveContentColor = TextSecondary
                            )
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (eqState.conflictGuardActive) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Shield, contentDescription = null, tint = SignalAmber, modifier = Modifier.size(18.dp))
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
                ConsoleSectionHeader(
                    title = "EQUALIZER PRESETS",
                    icon = Icons.Rounded.Equalizer,
                    iconTint = if (eqState.isEnabled) CyanAccent else TextSecondary,
                    trailing = {
                        ConsoleStatusPill(
                            text = eqState.activePreset.displayName.uppercase(),
                            color = if (eqState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqPreset.entries) { preset ->
                        val selected = eqState.activePreset == preset
                        val bgColor by animateColorAsState(
                            targetValue = if (selected) ElectricBlue.copy(alpha = 0.22f) else ConsoleRecess,
                            animationSpec = tween(durationMillis = 180),
                            label = "eqPresetBg_${preset.name}"
                        )
                        val borderColor by animateColorAsState(
                            targetValue = if (selected) ElectricBlue else CardBorder,
                            animationSpec = tween(durationMillis = 180),
                            label = "eqPresetBorder_${preset.name}"
                        )
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = bgColor,
                            border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 44.dp)
                                .clickable { onSelectPreset(preset) }
                                .testTag("eq_preset_${preset.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = CyanAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) CyanAccent else TextSecondary
                                )
                            }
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
                ConsoleSectionHeader(
                    title = "${eqState.bandMode.label.uppercase()} FADERS",
                    icon = Icons.Rounded.Tune,
                    iconTint = if (eqState.isEnabled) ElectricBlue else TextMuted,
                    trailing = {
                        ConsoleStatusPill(
                            text = if (eqState.isEnabled) "-12 dB TO +12 dB" else "BYPASSED",
                            color = if (eqState.isEnabled) TextSecondary else TextMuted
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))

                eqState.bandMode.frequenciesHz.forEachIndexed { idx, freqHz ->
                    val gain = eqState.bandGainsDb.getOrElse(idx) { 0f }
                    val freqLabel = if (freqHz >= 1000f) {
                        val khz = freqHz / 1000f
                        if (khz % 1f == 0f) "${khz.toInt()} kHz" else "${String.format("%.1f", khz)} kHz"
                    } else {
                        "${freqHz.roundToInt()} Hz"
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(68.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ConsoleRecess)
                                .border(1.dp, CardBorder.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = freqLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (eqState.isEnabled) TextPrimary else TextMuted,
                                maxLines = 1
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        Slider(
                            value = gain,
                            onValueChange = { onBandGainChange(idx, it) },
                            valueRange = -12f..12f,
                            enabled = eqState.isEnabled,
                            colors = SliderDefaults.colors(
                                thumbColor = if (eqState.isEnabled) CyanAccent else TextMuted,
                                activeTrackColor = if (eqState.isEnabled) ElectricBlue else TextMuted,
                                inactiveTrackColor = ConsoleRecess,
                                disabledThumbColor = TextMuted.copy(alpha = 0.5f),
                                disabledActiveTrackColor = CardBorder,
                                disabledInactiveTrackColor = ConsoleRecess
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        Spacer(Modifier.width(8.dp))

                        Box(
                            modifier = Modifier
                                .width(56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(ConsoleRecess)
                                .border(
                                    1.dp,
                                    if (!eqState.isEnabled) CardBorder.copy(alpha = 0.6f)
                                    else if (kotlin.math.abs(gain) > 0.2f) ElectricBlue.copy(alpha = 0.45f)
                                    else CardBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = String.format("%+.1f", gain),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (!eqState.isEnabled) TextMuted else if (gain >= 0f) CyanAccent else ElectricBlue,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }

                    if (idx < eqState.bandMode.frequenciesHz.lastIndex) {
                        HorizontalDivider(color = CardBorder.copy(alpha = 0.30f))
                    }
                }
            }
        }
    }
}
