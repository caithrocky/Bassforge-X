package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VisualizerFrame
import com.example.domain.model.VisualizerSource
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun BassForgePanel(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val borderColor = if (highlighted) ElectricBlue.copy(alpha = 0.65f) else CardBorder
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = DeepSlate,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ElevatedPanel.copy(alpha = 0.72f),
                            DeepSlate
                        )
                    )
                )
                .padding(16.dp),
            content = content
        )
    }
}

@Composable
fun RotaryBassDial(
    intensityPercent: Int,
    enabled: Boolean,
    onIntensityChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (intensityPercent / 100f) * 260f,
        animationSpec = spring(stiffness = 380f),
        label = "dialSweep"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(188.dp)
                .pointerInput(enabled) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        angle = (angle + 360f) % 360f
                        // Map 140°..400° (260° sweep starting at 140° bottom-left)
                        val adjusted = if (angle < 100f) angle + 360f else angle
                        val norm = ((adjusted - 140f) / 260f).coerceIn(0f, 1f)
                        onIntensityChange((norm * 100f).roundToInt())
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(176.dp)) {
                val strokeWidth = 14.dp.toPx()
                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)

                // Outer tick ring
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.width / 2f - 2.dp.toPx()
                for (i in 0..26) {
                    val deg = 140f + i * 10f
                    val rad = deg * (PI / 180.0)
                    val activeTick = (i / 26f) <= (intensityPercent / 100f) && enabled
                    val inner = radius - 14.dp.toPx()
                    val outer = radius - 8.dp.toPx()
                    drawLine(
                        color = if (activeTick) CyanAccent else TextMuted.copy(alpha = 0.35f),
                        start = Offset(
                            center.x + (inner * cos(rad)).toFloat(),
                            center.y + (inner * sin(rad)).toFloat()
                        ),
                        end = Offset(
                            center.x + (outer * cos(rad)).toFloat(),
                            center.y + (outer * sin(rad)).toFloat()
                        ),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Track arc
                drawArc(
                    color = ElevatedPanel,
                    startAngle = 140f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Active glow arc
                if (enabled && animatedSweep > 1f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            listOf(ElectricBlueDim, ElectricBlue, CyanAccent, CyanGlow)
                        ),
                        startAngle = 140f,
                        sweepAngle = animatedSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$intensityPercent%",
                    style = MaterialTheme.typography.displaySmall,
                    color = if (enabled) TextPrimary else TextMuted
                )
                Text(
                    text = if (enabled) "BASS DRIVE" else "BYPASSED",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (enabled) CyanAccent else TextMuted
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            IconButton(
                onClick = { onIntensityChange((intensityPercent - 5).coerceIn(0, 100)) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ElevatedPanel)
                    .border(1.dp, CardBorder, CircleShape)
                    .testTag("bass_intensity_minus")
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease bass intensity", tint = TextPrimary)
            }

            Text(
                text = "0% — 100% SUB GAIN",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )

            IconButton(
                onClick = { onIntensityChange((intensityPercent + 5).coerceIn(0, 100)) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ElevatedPanel)
                    .border(1.dp, CardBorder, CircleShape)
                    .testTag("bass_intensity_plus")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase bass intensity", tint = TextPrimary)
            }
        }
    }
}

private val ElectricBlueDim = Color(0xFF005C8A)

@Composable
fun SpectrumVisualizerCard(
    frame: VisualizerFrame,
    modifier: Modifier = Modifier,
    hasRecordAudioPermission: Boolean = true,
    onRequestAudioVisualizerPermission: (() -> Unit)? = null
) {
    BassForgePanel(modifier = modifier, highlighted = frame.source != VisualizerSource.IDLE) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "REAL-TIME SPECTRUM & WAVEFORM",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = ObsidianBlack,
                border = BorderStroke(
                    1.dp,
                    if (frame.source == VisualizerSource.IDLE) {
                        if (!hasRecordAudioPermission) SignalAmber.copy(alpha = 0.6f) else CardBorder
                    } else {
                        CyanAccent.copy(alpha = 0.6f)
                    }
                )
            ) {
                Text(
                    text = when {
                        frame.source != VisualizerSource.IDLE -> frame.source.label
                        !hasRecordAudioPermission -> "TAP TO ENABLE LIVE"
                        else -> "ARMED • PLAY AUDIO"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        frame.source != VisualizerSource.IDLE -> CyanAccent
                        !hasRecordAudioPermission -> SignalAmber
                        else -> TextMuted
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (!hasRecordAudioPermission && onRequestAudioVisualizerPermission != null) {
            Spacer(Modifier.height(8.dp))
            Surface(
                onClick = onRequestAudioVisualizerPermission,
                shape = RoundedCornerShape(10.dp),
                color = ElectricBlue.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("visualizer_permission_button")
            ) {
                Text(
                    text = "Enable Audio Capture Permission for Live System Spectrum & Waveform",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanAccent,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Spectrum Bars Canvas
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianBlack)
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            val count = frame.spectrumBands.size.coerceAtLeast(1)
            val gap = 4.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)

            frame.spectrumBands.forEachIndexed { idx, value ->
                val clamped = value.coerceIn(0.03f, 1f)
                val barHeight = size.height * clamped
                val x = idx * (barWidth + gap)
                val y = size.height - barHeight
                val barColor = when {
                    idx < 7 -> ElectricBlue
                    idx < 16 -> CyanAccent
                    else -> CyanGlow
                }
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(barColor, barColor.copy(alpha = 0.25f))
                    ),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(4f, 4f)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Live Waveform Oscilloscope
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ObsidianBlack)
        ) {
            val midY = size.height / 2f
            drawLine(
                color = CardBorder.copy(alpha = 0.6f),
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 1.dp.toPx()
            )
            val wave = frame.waveform
            if (wave.size > 1) {
                val path = Path()
                val stepX = size.width / (wave.size - 1)
                wave.forEachIndexed { idx, sample ->
                    val x = idx * stepX
                    val y = midY - sample.coerceIn(-1f, 1f) * (size.height * 0.42f)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = ElectricBlueBright,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Bass / Mid / Treble / Output dBFS meters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BandLevelBar("BASS", frame.bassLevel, ElectricBlue, Modifier.weight(1f))
            BandLevelBar("MID", frame.midLevel, CyanAccent, Modifier.weight(1f))
            BandLevelBar("TREBLE", frame.trebleLevel, CyanGlow, Modifier.weight(1f))
            Column(
                modifier = Modifier.weight(0.95f),
                horizontalAlignment = Alignment.End
            ) {
                Text("OUTPUT", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text(
                    text = if (frame.source == VisualizerSource.IDLE) "-∞ dBFS" else String.format("%.1f dB", frame.outputLevelDb),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (frame.outputLevelDb > -1.5f) SignalAmber else TextPrimary
                )
            }
        }
    }
}

@Composable
private fun BandLevelBar(
    label: String,
    level: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            Text("${(level * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(ObsidianBlack)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(level.coerceIn(0.02f, 1f))
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
            )
        }
    }
}

@Composable
fun FrequencyResponseGraph(
    evalMagnitudeDb: (Double) -> Double,
    safeHighPassHz: Float,
    modifier: Modifier = Modifier
) {
    BassForgePanel(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "FREQUENCY RESPONSE CURVE",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary
            )
            Text(
                text = "HPF ${safeHighPassHz.roundToInt()} Hz • ±20 dB",
                style = MaterialTheme.typography.labelSmall,
                color = CyanAccent
            )
        }
        Spacer(Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ObsidianBlack)
        ) {
            val midY = size.height / 2f
            val dbRange = 20f

            // Grid lines (0dB, +10dB, -10dB)
            listOf(0f, 10f, -10f).forEach { db ->
                val y = midY - (db / dbRange) * (size.height * 0.45f)
                drawLine(
                    color = if (db == 0f) CardBorder else CardBorder.copy(alpha = 0.4f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = if (db == 0f) 1.5.dp.toPx() else 1.dp.toPx()
                )
            }

            // Curve path from 20Hz to 20kHz on log scale
            val steps = 80
            val linePath = Path()
            val fillPath = Path()
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val freq = 20.0 * (20000.0 / 20.0).pow(t.toDouble())
                val db = evalMagnitudeDb(freq).toFloat().coerceIn(-dbRange, dbRange)
                val x = t * size.width
                val y = midY - (db / dbRange) * (size.height * 0.45f)
                if (i == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, midY)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(size.width, midY)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(ElectricBlue.copy(alpha = 0.35f), Color.Transparent)
                )
            )
            drawPath(
                path = linePath,
                brush = Brush.horizontalGradient(listOf(ElectricBlue, CyanAccent, CyanGlow)),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("20Hz", "60Hz", "250Hz", "1kHz", "4kHz", "16kHz").forEach { label ->
                Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}

@Composable
fun ProtectionTelemetryCard(
    telemetry: ProtectionTelemetry,
    modifier: Modifier = Modifier
) {
    val statusColor = when {
        telemetry.isClipWarning -> SignalRed
        telemetry.isLimiting -> SignalAmber
        else -> SignalGreen
    }

    BassForgePanel(modifier = modifier, highlighted = telemetry.isClipWarning || telemetry.isLimiting) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (telemetry.isClipWarning) Icons.Rounded.Warning else Icons.Rounded.Shield,
                    contentDescription = "Speaker protection status",
                    tint = statusColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "SPEAKER PROTECTION ENGINE",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
            }
            Text(
                text = if (telemetry.isClipWarning) "OVERLOAD GUARD" else if (telemetry.isLimiting) "LIMITING" else "SAFE",
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = telemetry.protectionStatusText,
            style = MaterialTheme.typography.bodySmall,
            color = if (telemetry.isClipWarning) SignalAmber else TextSecondary
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TelemetryStat("GAIN RED.", String.format("%.1f dB", telemetry.gainReductionDb), statusColor)
            TelemetryStat("BASS LOAD", "${(telemetry.bassEnergyLoad * 100).roundToInt()}%", ElectricBlueBright)
            TelemetryStat("CLIPS GUARDED", "${telemetry.clipEventCount}", TextPrimary)
        }
    }
}

@Composable
private fun TelemetryStat(label: String, value: String, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Text(value, style = MaterialTheme.typography.labelMedium, color = color)
    }
}
