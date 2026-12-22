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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
import com.example.ui.components.StudioOpenSection
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.MetallicSilver
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.abs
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Open Master Header & Band Mode Selector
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "GRAPHIC EQUALIZER",
                                style = MaterialTheme.typography.headlineSmall,
                                color = TextPrimary
                            )
                            ConsoleStatusPill(
                                text = if (eqState.isEnabled) "ENGAGED" else "BYPASSED",
                                color = if (eqState.isEnabled) SignalGreen else TextMuted
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (eqState.isEnabled) {
                                "${eqState.bandMode.label} • ${eqState.activePreset.displayName}"
                            } else {
                                "Independent from Bass Engine • OFF by default"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = eqState.isEnabled,
                        onCheckedChange = onSetEqEnabled,
                        colors = studioSwitchColors(),
                        modifier = Modifier.testTag("equalizer_master_switch")
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Sharp segmented band count tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EqBandMode.entries.forEach { mode ->
                        val selected = eqState.bandMode == mode
                        Surface(
                            onClick = { onSelectBandMode(mode) },
                            shape = RoundedCornerShape(4.dp),
                            color = if (selected) ElevatedPanel else ConsoleRecess,
                            border = BorderStroke(1.dp, if (selected) ElectricBlue else CardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) TextPrimary else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (selected) {
                                        Spacer(Modifier.height(2.dp))
                                        Box(
                                            modifier = Modifier
                                                .width(18.dp)
                                                .height(2.dp)
                                                .background(ElectricBlue)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (eqState.conflictGuardActive) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(ConsoleRecess)
                            .border(1.dp, SignalAmber.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = SignalAmber,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Conflict Guard trimmed sub-160 Hz by ${String.format("%.1f", eqState.conflictCompensationDb)} dB to avoid stacking with Bass Engine.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SignalAmber
                        )
                    }
                }
            }
        }

        // 2. Presets Keycap Strip (Open Section)
        item {
            StudioOpenSection(
                title = "PRESETS",
                accentColor = ElectricBlue,
                trailing = {
                    ConsoleStatusPill(
                        text = eqState.activePreset.displayName.uppercase(),
                        color = if (eqState.isEnabled) ElectricBlue else TextMuted
                    )
                }
            ) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EqPreset.entries) { preset ->
                        val selected = eqState.activePreset == preset
                        val bgColor by animateColorAsState(
                            targetValue = if (selected) ElevatedPanel else ConsoleRecess,
                            animationSpec = tween(durationMillis = 140),
                            label = "eqPresetBg_${preset.name}"
                        )
                        val borderColor by animateColorAsState(
                            targetValue = if (selected) ElectricBlue else CardBorder,
                            animationSpec = tween(durationMillis = 140),
                            label = "eqPresetBorder_${preset.name}"
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = bgColor,
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clickable { onSelectPreset(preset) }
                                .testTag("eq_preset_${preset.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) ElectricBlue else TextMuted.copy(alpha = 0.3f))
                                )
                                Text(
                                    text = preset.displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) TextPrimary else TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Live Frequency Response Curve
        item {
            FrequencyResponseGraph(
                evalMagnitudeDb = evalMagnitudeDb,
                safeHighPassHz = safeHighPassHz,
                curveKey = eqState
            )
        }

        // 4. Precision Fader Bank Plate
        item {
            BassForgePanel(highlighted = eqState.isEnabled) {
                ConsoleSectionHeader(
                    title = "${eqState.bandMode.label.uppercase()} FADER BANK",
                    iconTint = if (eqState.isEnabled) ElectricBlue else MetallicSilver,
                    trailing = {
                        Text(
                            text = if (eqState.isEnabled) "±12 dB" else "BYPASSED",
                            style = MaterialTheme.typography.labelSmall,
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
                        Text(
                            text = freqLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (eqState.isEnabled) TextPrimary else TextMuted,
                            maxLines = 1,
                            modifier = Modifier.width(56.dp)
                        )

                        Slider(
                            value = gain,
                            onValueChange = { onBandGainChange(idx, it) },
                            valueRange = -12f..12f,
                            enabled = eqState.isEnabled,
                            colors = SliderDefaults.colors(
                                thumbColor = if (eqState.isEnabled) TextPrimary else TextMuted,
                                activeTrackColor = if (eqState.isEnabled) {
                                    if (gain >= 0f) ElectricBlue else CyanGlow
                                } else TextMuted,
                                inactiveTrackColor = ConsoleRecess,
                                disabledThumbColor = TextMuted.copy(alpha = 0.45f),
                                disabledActiveTrackColor = CardBorder,
                                disabledInactiveTrackColor = ConsoleRecess
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        Text(
                            text = String.format("%+.1f", gain),
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                !eqState.isEnabled -> TextMuted
                                abs(gain) <= 0.1f -> TextSecondary
                                gain > 0f -> ElectricBlueBright
                                else -> CyanGlow
                            },
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier.width(44.dp)
                        )
                    }

                    if (idx < eqState.bandMode.frequenciesHz.lastIndex) {
                        HorizontalDivider(thickness = 1.dp, color = CardBorder.copy(alpha = 0.4f))
                    }
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}
