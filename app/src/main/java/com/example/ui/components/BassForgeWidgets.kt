package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VisualizerFrame
import com.example.domain.model.VisualizerSource
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
import com.example.ui.theme.ElectricBlueDim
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
    accentBorderColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val targetBorder = when {
        accentBorderColor != null -> accentBorderColor.copy(alpha = 0.7f)
        highlighted -> ElectricBlue.copy(alpha = 0.62f)
        else -> CardBorder
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "panelBorder"
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 760.dp),
        shape = RoundedCornerShape(16.dp),
        color = DeepSlate,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ElevatedPanel.copy(alpha = 0.76f),
                            DeepSlate
                        )
                    )
                )
                .drawBehind {
                    // Subtle metallic hardware bevel along top edge
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                MetallicSilver.copy(alpha = 0.14f),
                                Color.Transparent
                            )
                        ),
                        start = Offset(16.dp.toPx(), 0.5.dp.toPx()),
                        end = Offset(size.width - 16.dp.toPx(), 0.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(16.dp),
            content = content
        )
    }
}

@Composable
fun ConsoleSectionHeader(
    title: String,
    icon: ImageVector? = null,
    iconTint: Color = ElectricBlue,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun ConsoleStatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val animColor by animateColorAsState(
        targetValue = color,
        animationSpec = tween(durationMillis = 180),
        label = "pillColor"
    )
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = ConsoleRecess,
        border = BorderStroke(1.dp, animColor.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = animColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun RotaryBassDial(
    intensityPercent: Int,
    enabled: Boolean,
    estimatedGainDb: Float = 0f,
    onIntensityChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (intensityPercent / 100f) * 260f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "dialSweep"
    )
    val animatedGain by animateFloatAsState(
        targetValue = if (enabled) estimatedGainDb else 0f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "dialGain"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(196.dp)
                .semantics {
                    contentDescription = "Bass intensity dial, $intensityPercent percent, ${if (enabled) "active" else "bypassed"}"
                }
                .pointerInput(enabled) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = change.position.x - cx
                        val dy = change.position.y - cy
                        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                        angle = (angle + 360f) % 360f
                        val adjusted = if (angle < 100f) angle + 360f else angle
                        val norm = ((adjusted - 140f) / 260f).coerceIn(0f, 1f)
                        onIntensityChange((norm * 100f).roundToInt())
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(184.dp)) {
                val strokeWidth = 12.dp.toPx()
                val ringInset = 18.dp.toPx()
                val arcSize = Size(size.width - ringInset * 2f, size.height - ringInset * 2f)
                val topLeft = Offset(ringInset, ringInset)
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerRadius = size.width / 2f - 2.dp.toPx()

                // Recessed studio dial backdrop
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(ElevatedPanel.copy(alpha = 0.55f), ConsoleRecess)
                    ),
                    radius = outerRadius - 22.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = if (enabled) SilverBorder.copy(alpha = 0.55f) else CardBorder.copy(alpha = 0.45f),
                    radius = outerRadius - 22.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Calibrated precision ticks (26 steps, major ticks every 5 steps)
                for (i in 0..26) {
                    val deg = 140f + i * 10f
                    val rad = deg * (PI / 180.0)
                    val isMajor = i % 5 == 0 || i == 26
                    val activeTick = (i / 26f) <= (intensityPercent / 100f) && enabled
                    val inner = outerRadius - if (isMajor) 12.dp.toPx() else 8.dp.toPx()
                    val outer = outerRadius - 3.dp.toPx()
                    drawLine(
                        color = when {
                            activeTick -> CyanAccent
                            isMajor -> MetallicSilver.copy(alpha = 0.45f)
                            else -> TextMuted.copy(alpha = 0.30f)
                        },
                        start = Offset(
                            center.x + (inner * cos(rad)).toFloat(),
                            center.y + (inner * sin(rad)).toFloat()
                        ),
                        end = Offset(
                            center.x + (outer * cos(rad)).toFloat(),
                            center.y + (outer * sin(rad)).toFloat()
                        ),
                        strokeWidth = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                // Track arc
                drawArc(
                    color = ConsoleRecess,
                    startAngle = 140f,
                    sweepAngle = 260f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Active precision arc
                if (animatedSweep > 0.5f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            if (enabled) {
                                listOf(ElectricBlueDim, ElectricBlue, CyanAccent, ElectricBlueBright)
                            } else {
                                listOf(CardBorder, TextMuted.copy(alpha = 0.45f), CardBorder)
                            }
                        ),
                        startAngle = 140f,
                        sweepAngle = animatedSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )

                    // Precision tip marker dot
                    val tipRad = (140f + animatedSweep) * (PI / 180.0)
                    val arcRadius = arcSize.width / 2f
                    val tipOffset = Offset(
                        center.x + (arcRadius * cos(tipRad)).toFloat(),
                        center.y + (arcRadius * sin(tipRad)).toFloat()
                    )
                    drawCircle(
                        color = if (enabled) TextPrimary else TextMuted,
                        radius = 4.dp.toPx(),
                        center = tipOffset
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$intensityPercent%",
                    style = MaterialTheme.typography.displaySmall,
                    color = if (enabled) TextPrimary else TextMuted
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (enabled) {
                        "+${String.format("%.1f", animatedGain)} dB SHELF"
                    } else {
                        "BYPASSED"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (enabled) CyanAccent else TextMuted
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            IconButton(
                onClick = { onIntensityChange((intensityPercent - 5).coerceIn(0, 100)) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ConsoleRecess)
                    .border(1.dp, SilverBorder.copy(alpha = 0.65f), CircleShape)
                    .testTag("bass_intensity_minus")
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease bass intensity by 5 percent", tint = TextPrimary)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "SUBWOOFER DRIVE",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Text(
                    text = "0% — 100% RANGE",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            IconButton(
                onClick = { onIntensityChange((intensityPercent + 5).coerceIn(0, 100)) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(ConsoleRecess)
                    .border(1.dp, SilverBorder.copy(alpha = 0.65f), CircleShape)
                    .testTag("bass_intensity_plus")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Increase bass intensity by 5 percent", tint = TextPrimary)
            }
        }
    }
}

@Composable
fun SpectrumVisualizerCard(
    frame: VisualizerFrame,
    modifier: Modifier = Modifier,
    hasRecordAudioPermission: Boolean = true,
    onRequestAudioVisualizerPermission: (() -> Unit)? = null
) {
    val isLive = frame.source != VisualizerSource.IDLE
    val smoothBass by animateFloatAsState(
        targetValue = frame.bassLevel,
        animationSpec = tween(durationMillis = 120),
        label = "visBass"
    )
    val smoothMid by animateFloatAsState(
        targetValue = frame.midLevel,
        animationSpec = tween(durationMillis = 120),
        label = "visMid"
    )
    val smoothTreble by animateFloatAsState(
        targetValue = frame.trebleLevel,
        animationSpec = tween(durationMillis = 120),
        label = "visTreble"
    )

    BassForgePanel(modifier = modifier, highlighted = isLive) {
        ConsoleSectionHeader(
            title = "REAL-TIME SPECTRUM & WAVEFORM",
            icon = Icons.Rounded.GraphicEq,
            iconTint = if (isLive) CyanAccent else TextSecondary,
            trailing = {
                ConsoleStatusPill(
                    text = when {
                        isLive -> frame.source.label
                        !hasRecordAudioPermission -> "PERMISSION NEEDED"
                        else -> "ARMED • STANDBY"
                    },
                    color = when {
                        isLive -> CyanAccent
                        !hasRecordAudioPermission -> SignalAmber
                        else -> TextMuted
                    }
                )
            }
        )

        if (!hasRecordAudioPermission && onRequestAudioVisualizerPermission != null) {
            Spacer(Modifier.height(10.dp))
            Surface(
                onClick = onRequestAudioVisualizerPermission,
                shape = RoundedCornerShape(10.dp),
                color = ElectricBlue.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("visualizer_permission_button")
            ) {
                Text(
                    text = "Grant Audio Capture Permission to Enable Live Spectrum & Waveform",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanAccent,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Spectrum Analyzer Canvas with calibrated dB gridlines
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(98.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ConsoleRecess)
                .border(1.dp, CardBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            // Subtle horizontal reference gridlines
            listOf(0.25f, 0.50f, 0.75f).forEach { frac ->
                val gy = size.height * frac
                drawLine(
                    color = CardBorder.copy(alpha = 0.35f),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 0.8.dp.toPx()
                )
            }

            val count = frame.spectrumBands.size.coerceAtLeast(1)
            val gap = 3.5.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)

            frame.spectrumBands.forEachIndexed { idx, value ->
                val clamped = value.coerceIn(0.025f, 1f)
                val barHeight = size.height * clamped
                val x = idx * (barWidth + gap)
                val y = size.height - barHeight
                val barColor = when {
                    idx < 7 -> ElectricBlue
                    idx < 16 -> CyanAccent
                    else -> MetallicSilver.copy(alpha = 0.9f)
                }
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(barColor, barColor.copy(alpha = 0.18f))
                    ),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(3f, 3f)
                )
                if (isLive && value > 0.06f) {
                    drawLine(
                        color = barColor,
                        start = Offset(x, y),
                        end = Offset(x + barWidth, y),
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("32Hz", "125Hz", "500Hz", "2kHz", "8kHz", "16kHz").forEach { freq ->
                Text(freq, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Live Fluid Waveform Oscilloscope
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ConsoleRecess)
                .border(1.dp, CardBorder.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
        ) {
            val midY = size.height / 2f
            drawLine(
                color = CardBorder.copy(alpha = 0.55f),
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 1.dp.toPx()
            )
            val wave = frame.waveform
            if (wave.size > 2) {
                val path = Path()
                val stepX = size.width / (wave.size - 1)
                var prevX = 0f
                var prevY = midY - wave[0].coerceIn(-1f, 1f) * (size.height * 0.42f)
                path.moveTo(prevX, prevY)
                for (idx in 1 until wave.size) {
                    val x = idx * stepX
                    val y = midY - wave[idx].coerceIn(-1f, 1f) * (size.height * 0.42f)
                    val cx = (prevX + x) / 2f
                    val cy = (prevY + y) / 2f
                    path.quadraticTo(prevX, prevY, cx, cy)
                    prevX = x
                    prevY = y
                }
                path.lineTo(prevX, prevY)
                drawPath(
                    path = path,
                    color = if (isLive) ElectricBlueBright else TextMuted.copy(alpha = 0.45f),
                    style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Bass / Mid / Treble / Output dBFS meters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BandLevelBar("BASS", smoothBass, ElectricBlue, Modifier.weight(1f))
            BandLevelBar("MID", smoothMid, CyanAccent, Modifier.weight(1f))
            BandLevelBar("TREBLE", smoothTreble, MetallicSilver, Modifier.weight(1f))
            Column(
                modifier = Modifier.weight(0.95f),
                horizontalAlignment = Alignment.End
            ) {
                Text("OUTPUT", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text(
                    text = if (!isLive) "-∞ dBFS" else String.format("%.1f dB", frame.outputLevelDb),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isLive && frame.outputLevelDb > -1.5f) SignalAmber else TextPrimary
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
                .background(ConsoleRecess)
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
        ConsoleSectionHeader(
            title = "FREQUENCY RESPONSE CURVE",
            trailing = {
                ConsoleStatusPill(
                    text = "HPF ${safeHighPassHz.roundToInt()} Hz • ±20 dB",
                    color = CyanAccent
                )
            }
        )
        Spacer(Modifier.height(10.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ConsoleRecess)
                .border(1.dp, CardBorder.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
        ) {
            val midY = size.height / 2f
            val dbRange = 20f

            // Horizontal dB lines (+10dB, 0dB, -10dB)
            listOf(0f, 10f, -10f).forEach { db ->
                val y = midY - (db / dbRange) * (size.height * 0.45f)
                drawLine(
                    color = if (db == 0f) SilverBorder.copy(alpha = 0.75f) else CardBorder.copy(alpha = 0.42f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = if (db == 0f) 1.3.dp.toPx() else 0.8.dp.toPx()
                )
            }

            // Vertical octave markers (60Hz, 250Hz, 1kHz, 4kHz)
            listOf(60.0, 250.0, 1000.0, 4000.0).forEach { f ->
                val t = (kotlin.math.ln(f / 20.0) / kotlin.math.ln(20000.0 / 20.0)).toFloat().coerceIn(0f, 1f)
                val gx = t * size.width
                drawLine(
                    color = CardBorder.copy(alpha = 0.35f),
                    start = Offset(gx, 0f),
                    end = Offset(gx, size.height),
                    strokeWidth = 0.8.dp.toPx()
                )
            }

            // Subsonic HPF safety floor marker
            val hpfT = (kotlin.math.ln(safeHighPassHz.coerceIn(20f, 200f) / 20.0) / kotlin.math.ln(20000.0 / 20.0)).toFloat()
            drawLine(
                color = SignalAmber.copy(alpha = 0.65f),
                start = Offset(hpfT * size.width, 4.dp.toPx()),
                end = Offset(hpfT * size.width, size.height - 4.dp.toPx()),
                strokeWidth = 1.2.dp.toPx()
            )

            // Curve path from 20Hz to 20kHz on log scale
            val steps = 84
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
                    listOf(ElectricBlue.copy(alpha = 0.32f), Color.Transparent)
                )
            )
            drawPath(
                path = linePath,
                brush = Brush.horizontalGradient(listOf(ElectricBlue, CyanAccent, CyanGlow)),
                style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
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
    val isBypassed = telemetry.protectionStatusText.contains("Engine OFF", ignoreCase = true)
    val statusColor = when {
        telemetry.isClipWarning -> SignalRed
        telemetry.isLimiting -> SignalAmber
        isBypassed -> TextMuted
        else -> SignalGreen
    }
    val badgeLabel = when {
        telemetry.isClipWarning -> "CRITICAL • OVERLOAD GUARD"
        telemetry.isLimiting -> "WARNING • LIMITING"
        isBypassed -> "BYPASSED"
        else -> "SAFE • NORMAL"
    }
    val statusIcon = when {
        telemetry.isClipWarning || telemetry.isLimiting -> Icons.Rounded.Warning
        isBypassed -> Icons.Rounded.Shield
        else -> Icons.Rounded.CheckCircle
    }

    BassForgePanel(
        modifier = modifier,
        highlighted = telemetry.isClipWarning || telemetry.isLimiting,
        accentBorderColor = if (telemetry.isClipWarning || telemetry.isLimiting) statusColor else null
    ) {
        ConsoleSectionHeader(
            title = "SPEAKER PROTECTION ENGINE",
            icon = statusIcon,
            iconTint = statusColor,
            trailing = {
                ConsoleStatusPill(text = badgeLabel, color = statusColor)
            }
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = telemetry.protectionStatusText,
            style = MaterialTheme.typography.bodySmall,
            color = when {
                telemetry.isClipWarning -> SignalRed
                telemetry.isLimiting -> SignalAmber
                else -> TextSecondary
            }
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TelemetryStatCell(
                label = "GAIN RED.",
                value = String.format("%.1f dB", telemetry.gainReductionDb),
                color = statusColor,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatCell(
                label = "BASS LOAD",
                value = "${(telemetry.bassEnergyLoad * 100).roundToInt()}%",
                color = if (telemetry.bassEnergyLoad > 0.78f) SignalAmber else ElectricBlueBright,
                modifier = Modifier.weight(1f)
            )
            TelemetryStatCell(
                label = "CLIPS GUARDED",
                value = "${telemetry.clipEventCount}",
                color = if (telemetry.clipEventCount > 0) SignalAmber else TextPrimary,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun TelemetryStatCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BassFrequencyChipStrip(
    selectedCenterHz: Float,
    onSelectCenterHz: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBand = com.example.domain.model.BassFrequencyBand.closestTo(selectedCenterHz)
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        com.example.domain.model.BassFrequencyBand.entries.forEach { band ->
            val selected = band == activeBand
            val bgColor by animateColorAsState(
                targetValue = if (selected) ElectricBlue.copy(alpha = 0.22f) else ConsoleRecess,
                animationSpec = tween(durationMillis = 180),
                label = "chipBg_${band.name}"
            )
            val borderColor by animateColorAsState(
                targetValue = if (selected) CyanAccent else CardBorder,
                animationSpec = tween(durationMillis = 180),
                label = "chipBorder_${band.name}"
            )
            Surface(
                onClick = { onSelectCenterHz(band.centerHz) },
                shape = RoundedCornerShape(10.dp),
                color = bgColor,
                border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
                modifier = Modifier.testTag("freq_chip_${band.centerHz.toInt()}")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = band.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) CyanAccent else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${band.centerHz.toInt()} Hz",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) ElectricBlueBright else TextMuted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
