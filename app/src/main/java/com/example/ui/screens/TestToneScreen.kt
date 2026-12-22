package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.audio.BassEngine
import com.example.domain.model.BassEngineState
import com.example.domain.model.BassFrequencyBand
import com.example.dsp.CalibrationState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.BassFrequencyChipStrip
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.components.FrequencyResponseGraph
import com.example.ui.components.StudioOpenSection
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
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
fun TestToneScreen(
    bassState: BassEngineState,
    engineTelemetry: BassEngine.EngineTelemetry,
    calibrationState: CalibrationState,
    evalMagnitudeDb: (Double) -> Double,
    onToggleBass: (Boolean) -> Unit,
    onIntensityChange: (Int) -> Unit,
    onSelectCenterHz: (Float) -> Unit,
    onPlayTone: (Float) -> Unit,
    onPlaySweep20To200: () -> Unit,
    onStopTone: () -> Unit,
    onBack: () -> Unit
) {
    val activeBand = BassFrequencyBand.closestTo(bassState.centerHz)
    val boost01 = if (bassState.isEnabled) (bassState.intensityPercent / 100f).coerceIn(0f, 1f) else 0f

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Minimal Studio Top Bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 760.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(
                    onClick = {
                        onStopTone()
                        onBack()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(5.dp))
                        .testTag("test_tone_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to previous screen",
                        tint = TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TEST TONE & SWEEP LAB",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "20–200 Hz sweep & spot sine generator",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = bassState.isEnabled,
                    onCheckedChange = onToggleBass,
                    colors = studioSwitchColors(),
                    modifier = Modifier.testTag("test_tone_master_switch")
                )
            }
        }

        // 2. Signal Sweep Generator Rack Module
        item {
            BassForgePanel(
                highlighted = calibrationState.isPlayingTone,
                accentBorderColor = if (calibrationState.isPlayingTone) SignalAmber else null
            ) {
                ConsoleSectionHeader(
                    title = "20–200 HZ SINE SWEEP",
                    icon = Icons.Rounded.Waves,
                    iconTint = if (calibrationState.isPlayingTone) SignalAmber else MetallicSilver,
                    trailing = {
                        ConsoleStatusPill(
                            text = if (calibrationState.isPlayingTone) {
                                "${calibrationState.activeFreqHz.roundToInt()} Hz LIVE"
                            } else {
                                "READY"
                            },
                            color = if (calibrationState.isPlayingTone) SignalGreen else TextMuted
                        )
                    }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Generates a continuous logarithmic sine sweep through the active BassEngine chain to audition sub-weight, smoothness, and limiter headroom.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (calibrationState.isPlayingTone && calibrationState.isSweeping) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { calibrationState.sweepProgress.coerceIn(0f, 1f) },
                        color = ElectricBlue,
                        trackColor = ConsoleRecess,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                    )
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (calibrationState.isPlayingTone) onStopTone() else onPlaySweep20To200()
                        },
                        shape = RoundedCornerShape(5.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue,
                            contentColor = ObsidianBlack
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("test_tone_sweep_button")
                    ) {
                        Icon(
                            imageVector = if (calibrationState.isPlayingTone) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (calibrationState.isPlayingTone) {
                                "Stop (${calibrationState.activeFreqHz.roundToInt()} Hz)"
                            } else {
                                "Run Sweep"
                            }
                        )
                    }

                    OutlinedButton(
                        onClick = { onPlayTone(bassState.centerHz) },
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, SilverBorder),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("Play ${bassState.centerHz.toInt()} Hz", color = TextPrimary)
                    }
                }
            }
        }

        // 3. Spot Pure Sine Frequencies
        item {
            StudioOpenSection(
                title = "SPOT SINE FREQUENCIES",
                accentColor = ElectricBlue
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(20f, 40f, 60f, 70f, 100f, 150f, 200f, 350f).forEach { freq ->
                        val active = calibrationState.isPlayingTone && !calibrationState.isSweeping &&
                            abs(calibrationState.activeFreqHz - freq) < 1f
                        Surface(
                            onClick = { onPlayTone(freq) },
                            shape = RoundedCornerShape(4.dp),
                            color = if (active) ElectricBlue else ConsoleRecess,
                            border = BorderStroke(1.dp, if (active) ElectricBlue else CardBorder),
                            modifier = Modifier.defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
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
            }
        }

        // 4. Live Band & Boost Tuning
        item {
            StudioOpenSection(
                title = "LIVE BAND & BOOST",
                subtitle = "${activeBand.label} • ${activeBand.centerHz.toInt()} Hz",
                accentColor = if (bassState.isEnabled) ElectricBlue else TextMuted
            ) {
                BassFrequencyChipStrip(
                    selectedCenterHz = bassState.centerHz,
                    onSelectCenterHz = onSelectCenterHz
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
                        Text("BOOST INTENSITY", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        Text(
                            text = "${bassState.intensityPercent}% (+${String.format("%.1f", 9f * boost01)} dB)",
                            style = MaterialTheme.typography.labelMedium,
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
                        )
                    )
                    Text(
                        text = if (engineTelemetry.isActive) {
                            val stage = if (engineTelemetry.usingDynamicsProcessing) "DynamicsProcessing" else "Equalizer Fallback"
                            "Session(s) ${engineTelemetry.attachedSessions.joinToString(", ")} • $stage • BassBoost ${engineTelemetry.appliedBassBoostStrength}/600"
                        } else {
                            "BassEngine bypassed — toggle switch ON above to audition boosted output"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (engineTelemetry.isActive) SignalGreen else TextMuted
                    )
                }
            }
        }

        // 5. Real-Time Frequency Response Curve
        item {
            FrequencyResponseGraph(
                evalMagnitudeDb = evalMagnitudeDb,
                safeHighPassHz = bassState.safeHighPassHz,
                curveKey = bassState
            )
        }

        item { Spacer(Modifier.height(8.dp)) }
    }
}
