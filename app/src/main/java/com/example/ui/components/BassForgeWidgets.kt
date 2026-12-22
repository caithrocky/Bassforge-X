package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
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
import com.example.domain.model.BassFrequencyBand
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

/**
 * Machined studio rack plate — crisp 8.dp architectural corners, quiet hairline border,
 * and subtle top metallic sheen. Reserved for key functional modules so screens breathe.
 */
@Composable
fun BassForgePanel(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    accentBorderColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val targetBorder = when {
        accentBorderColor != null -> accentBorderColor.copy(alpha = 0.65f)
        highlighted -> ElectricBlue.copy(alpha = 0.55f)
        else -> CardBorder
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorder,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "panelBorder"
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 760.dp),
        shape = RoundedCornerShape(8.dp),
        color = DeepSlate,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .drawBehind {
                    // Subtle brushed titanium top bevel
                    drawLine(
                        color = MetallicSilver.copy(alpha = if (highlighted) 0.16f else 0.08f),
                        start = Offset(10.dp.toPx(), 0.5.dp.toPx()),
                        end = Offset(size.width - 10.dp.toPx(), 0.5.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                    if (accentBorderColor != null) {
                        drawRect(
                            color = accentBorderColor,
                            topLeft = Offset.Zero,
                            size = Size(3.dp.toPx(), size.height)
                        )
                    }
                }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            content = content
        )
    }
}

/**
 * Open architectural section heading with a small signal accent notch and quiet hairline rule.
 * Used directly on the matte carbon canvas to avoid wrapping every section in redundant cards.
 */
@Composable
fun StudioOpenSection(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    accentColor: Color = ElectricBlue,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 760.dp)
    ) {
        HorizontalDivider(thickness = 1.dp, color = CardBorder)
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(14.dp)
                        .background(accentColor, RoundedCornerShape(1.dp))
                )
                Spacer(Modifier.width(9.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
        Spacer(Modifier.height(12.dp))
        content()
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
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
            } else {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(13.dp)
                        .background(iconTint, RoundedCornerShape(1.dp))
                )
                Spacer(Modifier.width(8.dp))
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

/**
 * Restrained studio LED readout — tiny indicator dot + tabular IBM Plex Mono label,
 * without noisy bordered badge boxes competing across the screen.
 */
@Composable
fun ConsoleStatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val animColor by animateColorAsState(
        targetValue = color,
        animationSpec = tween(durationMillis = 160),
        label = "ledColor"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .clip(CircleShape)
                .background(animColor)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = animColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Machined studio toggle keycap with a crisp top LED indicator dot (inspired by tactile hardware switches).
 */
@Composable
fun StudioKeycapToggle(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subLabel: String? = null,
    ledColor: Color = ElectricBlue
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) ElevatedPanel else ConsoleRecess,
        animationSpec = tween(durationMillis = 140),
        label = "keyBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) ledColor.copy(alpha = 0.72f) else CardBorder,
        animationSpec = tween(durationMillis = 140),
        label = "keyBorder"
    )
    val dotColor by animateColorAsState(
        targetValue = if (selected) ledColor else TextMuted.copy(alpha = 0.35f),
        animationSpec = tween(durationMillis = 140),
        label = "keyLed"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(5.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.defaultMinSize(minHeight = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) TextPrimary else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subLabel.isNullOrBlank()) {
                    Text(
                        text = subLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MetallicSilver else TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
        }
    }
}

/**
 * Tactile anodized-aluminum rotary attenuator knob rendered directly on the console canvas.
 */
@Composable
fun RotaryBassDial(
    intensityPercent: Int,
    enabled: Boolean,
    estimatedGainDb: Float = 0f,
    onIntensityChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (intensityPercent / 100f) * 270f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "dialSweep"
    )
    val animatedGain by animateFloatAsState(
        targetValue = if (enabled) estimatedGainDb else 0f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "dialGain"
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(214.dp)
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
                        val adjusted = if (angle < 90f) angle + 360f else angle
                        val norm = ((adjusted - 135f) / 270f).coerceIn(0f, 1f)
                        onIntensityChange((norm * 100f).roundToInt())
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(204.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val outerR = size.width / 2f - 4.dp.toPx()
                val arcInset = 21.dp.toPx()
                val arcSize = Size(size.width - arcInset * 2f, size.height - arcInset * 2f)
                val arcTopLeft = Offset(arcInset, arcInset)
                val knobR = outerR - 30.dp.toPx()

                // Fine precision bezel graduations (27 ticks)
                for (i in 0..27) {
                    val deg = 135f + i * 10f
                    val rad = deg * (PI / 180.0)
                    val isMajor = i % 9 == 0 || i == 27
                    val isMid = i % 3 == 0 && !isMajor
                    val lit = (i / 27f) <= (intensityPercent / 100f) && enabled
                    val inner = outerR - when {
                        isMajor -> 12.dp.toPx()
                        isMid -> 8.dp.toPx()
                        else -> 5.5.dp.toPx()
                    }
                    drawLine(
                        color = when {
                            lit && isMajor -> ElectricBlueBright
                            lit -> ElectricBlue.copy(alpha = 0.85f)
                            isMajor -> MetallicSilver.copy(alpha = 0.55f)
                            else -> TextMuted.copy(alpha = 0.35f)
                        },
                        start = Offset(
                            center.x + (inner * cos(rad)).toFloat(),
                            center.y + (inner * sin(rad)).toFloat()
                        ),
                        end = Offset(
                            center.x + (outerR * cos(rad)).toFloat(),
                            center.y + (outerR * sin(rad)).toFloat()
                        ),
                        strokeWidth = if (isMajor) 2.dp.toPx() else 1.dp.toPx(),
                        cap = StrokeCap.Butt
                    )
                }

                // Recessed indicator track
                drawArc(
                    color = ConsoleRecess,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Butt)
                )

                // Active signal copper arc
                if (animatedSweep > 0.5f) {
                    drawArc(
                        color = if (enabled) ElectricBlue else TextMuted.copy(alpha = 0.35f),
                        startAngle = 135f,
                        sweepAngle = animatedSweep,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Butt)
                    )
                }

                // Machined anodized knob body
                drawCircle(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF26262C), Color(0xFF141417))
                    ),
                    radius = knobR,
                    center = center
                )
                drawCircle(
                    color = SilverBorder.copy(alpha = 0.55f),
                    radius = knobR,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )
                // Inner chamfer ring
                drawCircle(
                    color = ObsidianBlack.copy(alpha = 0.85f),
                    radius = knobR - 5.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Physical engraved pointer notch rotating with dial
                val ptrRad = (135f + animatedSweep) * (PI / 180.0)
                val ptrInner = knobR - 18.dp.toPx()
                val ptrOuter = knobR - 6.dp.toPx()
                drawLine(
                    color = if (enabled) ElectricBlueBright else TextMuted,
                    start = Offset(
                        center.x + (ptrInner * cos(ptrRad)).toFloat(),
                        center.y + (ptrInner * sin(ptrRad)).toFloat()
                    ),
                    end = Offset(
                        center.x + (ptrOuter * cos(ptrRad)).toFloat(),
                        center.y + (ptrOuter * sin(ptrRad)).toFloat()
                    ),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$intensityPercent%",
                    style = MaterialTheme.typography.displaySmall,
                    color = if (enabled) TextPrimary else TextMuted
                )
                Text(
                    text = if (enabled) {
                        "+${String.format("%.1f", animatedGain)} dB"
                    } else {
                        "BYPASSED"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (enabled) CyanGlow else TextMuted
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            IconButton(
                onClick = { onIntensityChange((intensityPercent - 5).coerceIn(0, 100)) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(DeepSlate)
                    .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                    .testTag("bass_intensity_minus")
            ) {
                Icon(Icons.Rounded.Remove, contentDescription = "Decrease bass intensity by 5 percent", tint = TextPrimary)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "DRIVE GAIN",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                Text(
                    text = "DRAG DIAL OR STEP",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }

            IconButton(
                onClick = { onIntensityChange((intensityPercent + 5).coerceIn(0, 100)) },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(DeepSlate)
                    .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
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

    StudioOpenSection(
        title = "SPECTRUM ANALYZER",
        accentColor = if (isLive) SignalGreen else TextMuted,
        modifier = modifier,
        trailing = {
            ConsoleStatusPill(
                text = when {
                    isLive -> frame.source.label
                    !hasRecordAudioPermission -> "MIC ACCESS"
                    else -> "STANDBY"
                },
                color = when {
                    isLive -> SignalGreen
                    !hasRecordAudioPermission -> SignalAmber
                    else -> TextMuted
                }
            )
        }
    ) {
        if (!hasRecordAudioPermission && onRequestAudioVisualizerPermission != null) {
            Surface(
                onClick = onRequestAudioVisualizerPermission,
                shape = RoundedCornerShape(5.dp),
                color = DeepSlate,
                border = BorderStroke(1.dp, ElectricBlue.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("visualizer_permission_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = ElectricBlue, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Allow audio capture to activate live spectrum",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }
        }

        // Recessed calibrated FFT bay
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(94.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ConsoleRecess)
                .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            listOf(0.25f, 0.50f, 0.75f).forEach { frac ->
                val gy = size.height * frac
                drawLine(
                    color = CardBorder.copy(alpha = 0.5f),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 0.7.dp.toPx()
                )
            }

            val count = frame.spectrumBands.size.coerceAtLeast(1)
            val gap = 3.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)

            frame.spectrumBands.forEachIndexed { idx, value ->
                val clamped = value.coerceIn(0.03f, 1f)
                val barHeight = size.height * clamped
                val x = idx * (barWidth + gap)
                val y = size.height - barHeight
                val barColor = when {
                    idx < 7 -> ElectricBlue
                    idx < 16 -> CyanGlow
                    else -> MetallicSilver.copy(alpha = 0.85f)
                }
                drawRoundRect(
                    color = barColor.copy(alpha = if (isLive) 0.88f else 0.25f),
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(1.5f, 1.5f)
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("32", "125", "500", "2k", "8k", "16k Hz").forEach { freq ->
                Text(freq, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Clean oscilloscope line bay
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ConsoleRecess)
                .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
        ) {
            val midY = size.height / 2f
            drawLine(
                color = CardBorder.copy(alpha = 0.6f),
                start = Offset(0f, midY),
                end = Offset(size.width, midY),
                strokeWidth = 0.8.dp.toPx()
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
                    color = if (isLive) TextPrimary else TextMuted.copy(alpha = 0.45f),
                    style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BandLevelBar("SUB", smoothBass, ElectricBlue, Modifier.weight(1f))
            BandLevelBar("MID", smoothMid, CyanGlow, Modifier.weight(1f))
            BandLevelBar("AIR", smoothTreble, MetallicSilver, Modifier.weight(1f))
            Column(
                modifier = Modifier.weight(0.9f),
                horizontalAlignment = Alignment.End
            ) {
                Text("OUT", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text(
                    text = if (!isLive) "-∞ dB" else String.format("%.1f dB", frame.outputLevelDb),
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
            Text("${(level * 100).roundToInt()}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(CardBorder)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(level.coerceIn(0.02f, 1f))
                    .height(3.dp)
                    .background(color)
            )
        }
    }
}

@Composable
fun FrequencyResponseGraph(
    evalMagnitudeDb: (Double) -> Double,
    safeHighPassHz: Float,
    modifier: Modifier = Modifier,
    curveKey: Any? = null
) {
    val steps = 64
    val dbRange = 24f
    val sampledDb = androidx.compose.runtime.remember(curveKey, evalMagnitudeDb, safeHighPassHz) {
        FloatArray(steps + 1) { i ->
            val t = i.toFloat() / steps
            val freq = 20.0 * (20000.0 / 20.0).pow(t.toDouble())
            evalMagnitudeDb(freq).toFloat().coerceIn(-dbRange, dbRange)
        }
    }

    StudioOpenSection(
        title = "TRANSFER RESPONSE",
        accentColor = CyanGlow,
        modifier = modifier,
        trailing = {
            Text(
                text = "HPF ${safeHighPassHz.roundToInt()} Hz  ·  ±24 dB",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ConsoleRecess)
                .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
        ) {
            val midY = size.height / 2f

            listOf(0f, 12f, -12f).forEach { db ->
                val y = midY - (db / dbRange) * (size.height * 0.44f)
                drawLine(
                    color = if (db == 0f) SilverBorder.copy(alpha = 0.7f) else CardBorder.copy(alpha = 0.55f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = if (db == 0f) 1.dp.toPx() else 0.7.dp.toPx()
                )
            }

            listOf(60.0, 250.0, 1000.0, 4000.0).forEach { f ->
                val t = (kotlin.math.ln(f / 20.0) / kotlin.math.ln(20000.0 / 20.0)).toFloat().coerceIn(0f, 1f)
                val gx = t * size.width
                drawLine(
                    color = CardBorder.copy(alpha = 0.45f),
                    start = Offset(gx, 0f),
                    end = Offset(gx, size.height),
                    strokeWidth = 0.7.dp.toPx()
                )
            }

            // Subsonic HPF safety floor hairline
            val hpfT = (kotlin.math.ln(safeHighPassHz.coerceIn(20f, 200f) / 20.0) / kotlin.math.ln(20000.0 / 20.0)).toFloat()
            drawLine(
                color = SignalAmber.copy(alpha = 0.75f),
                start = Offset(hpfT * size.width, 0f),
                end = Offset(hpfT * size.width, size.height),
                strokeWidth = 1.dp.toPx()
            )

            val linePath = Path()
            val fillPath = Path()
            for (i in 0..steps) {
                val t = i.toFloat() / steps
                val db = sampledDb[i]
                val x = t * size.width
                val y = midY - (db / dbRange) * (size.height * 0.44f)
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
                    listOf(ElectricBlue.copy(alpha = 0.22f), Color.Transparent)
                )
            )
            drawPath(
                path = linePath,
                brush = Brush.horizontalGradient(listOf(ElectricBlue, CyanGlow, TextPrimary)),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Spacer(Modifier.height(5.dp))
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
    val statusShort = when {
        telemetry.isClipWarning -> "OVERLOAD"
        telemetry.isLimiting -> "LIMITING"
        isBypassed -> "BYPASSED"
        else -> "NOMINAL"
    }

    BassForgePanel(
        modifier = modifier,
        accentBorderColor = statusColor
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PROTECTION & HEADROOM",
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary
            )
            ConsoleStatusPill(text = statusShort, color = statusColor)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = telemetry.protectionStatusText,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = CardBorder)
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TelemetryStatCell(
                label = "GAIN RED.",
                value = String.format("%.1f dB", telemetry.gainReductionDb),
                color = statusColor,
                modifier = Modifier.weight(1f)
            )
            VerticalDivider(modifier = Modifier.height(30.dp), color = CardBorder)
            TelemetryStatCell(
                label = "BASS LOAD",
                value = "${(telemetry.bassEnergyLoad * 100).roundToInt()}%",
                color = if (telemetry.bassEnergyLoad > 0.82f) SignalAmber else TextPrimary,
                modifier = Modifier.weight(1f).padding(start = 12.dp)
            )
            VerticalDivider(modifier = Modifier.height(30.dp), color = CardBorder)
            TelemetryStatCell(
                label = "CLIPS",
                value = "${telemetry.clipEventCount}",
                color = if (telemetry.clipEventCount > 0) SignalAmber else TextPrimary,
                modifier = Modifier.weight(0.8f).padding(start = 12.dp)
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
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = color
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BassFrequencyChipStrip(
    selectedCenterHz: Float,
    onSelectCenterHz: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBand = BassFrequencyBand.closestTo(selectedCenterHz)
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        BassFrequencyBand.entries.forEach { band ->
            val selected = band == activeBand
            Surface(
                onClick = { onSelectCenterHz(band.centerHz) },
                shape = RoundedCornerShape(4.dp),
                color = if (selected) ElevatedPanel else ConsoleRecess,
                border = BorderStroke(1.dp, if (selected) ElectricBlue else CardBorder),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("freq_chip_${band.centerHz.toInt()}")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "${band.centerHz.toInt()} Hz",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) ElectricBlueBright else TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = band.label,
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
