package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.BassEngineState
import com.example.domain.model.BassProfile
import com.example.domain.model.ExternalMediaSessionState
import com.example.domain.model.OutputDeviceType
import com.example.domain.model.ProtectionTelemetry
import com.example.domain.model.VisualizerFrame
import com.example.domain.model.VisualizerSource
import com.example.domain.model.VolumeEngineState
import com.example.dsp.CalibrationState
import com.example.ui.components.BassForgePanel
import com.example.ui.components.ConsoleSectionHeader
import com.example.ui.components.ConsoleStatusPill
import com.example.ui.theme.CardBorder
import com.example.ui.theme.ConsoleRecess
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.CyanGlow
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElectricBlueBright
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

enum class SpeakerViewMode(val label: String) {
    COMPARE("COMPARE"),
    AFTER("AFTER TUNE"),
    BEFORE("BEFORE TUNE")
}

data class SpeakerExcursionSnapshot(
    val isLiveSignal: Boolean,
    val volumeScale: Float,
    val bassLiftRatio: Float,
    val beforeBass01: Float,
    val afterBass01: Float,
    val beforeVocal01: Float,
    val afterVocal01: Float,
    val beforeWooferMm: Float,
    val afterWooferMm: Float,
    val beforeVocalMm: Float,
    val afterVocalMm: Float
)

object SpeakerExcursionPhysics {
    private const val MAX_WOOFER_TRAVEL_MM = 14.0f
    private const val MAX_VOCAL_TRAVEL_MM = 3.2f

    fun compute(
        bassState: BassEngineState,
        volumeState: VolumeEngineState,
        protectionTelemetry: ProtectionTelemetry,
        visualizerFrame: VisualizerFrame,
        calibrationState: CalibrationState
    ): SpeakerExcursionSnapshot {
        val sysRatio = if (volumeState.systemVolumeMax > 0) {
            (volumeState.systemVolumeCurrent.toFloat() / volumeState.systemVolumeMax.toFloat()).coerceIn(0f, 1f)
        } else 0.7f

        val enhancerFactor = if (bassState.isEnabled) {
            1f + (volumeState.enhancedGainDb.coerceIn(0f, 24f) / 24f) * 0.42f
        } else 1f

        val boosterFactor = when {
            volumeState.volumeBoosterPercent <= 100 -> (volumeState.volumeBoosterPercent / 100f).coerceIn(0f, 1f)
            bassState.isEnabled -> 1f + ((volumeState.volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * 0.58f
            else -> 1f
        }

        // Volume genuinely governs physical speaker excursion
        val effectiveVolumeScale = (sysRatio * enhancerFactor * boosterFactor).coerceIn(0f, 1.85f)

        val toneActive = calibrationState.isPlayingTone
        val liveAudioActive = visualizerFrame.source != VisualizerSource.IDLE && visualizerFrame.isSignalActive
        val isSignalActive = liveAudioActive || toneActive

        if (!isSignalActive || effectiveVolumeScale <= 0.01f) {
            return SpeakerExcursionSnapshot(
                isLiveSignal = false,
                volumeScale = effectiveVolumeScale,
                bassLiftRatio = 1f,
                beforeBass01 = 0f,
                afterBass01 = 0f,
                beforeVocal01 = 0f,
                afterVocal01 = 0f,
                beforeWooferMm = 0f,
                afterWooferMm = 0f,
                beforeVocalMm = 0f,
                afterVocalMm = 0f
            )
        }

        val rawBassSignal = when {
            toneActive && calibrationState.activeFreqHz <= 240f -> 0.78f
            toneActive -> 0.18f
            else -> max(visualizerFrame.bassLevel, protectionTelemetry.bassEnergyLoad * 0.72f).coerceIn(0f, 1f)
        }
        val rawVocalSignal = when {
            toneActive && calibrationState.activeFreqHz > 240f -> 0.72f
            toneActive -> 0.12f
            else -> (visualizerFrame.midLevel * 0.78f + visualizerFrame.trebleLevel * 0.22f).coerceIn(0f, 1f)
        }

        val nightScale = if (bassState.nightMode) 0.65f else 1f
        val profileDrive = if (bassState.activeProfile == BassProfile.CUSTOM_BASS) {
            (bassState.customParams.shelfGainDb / 22f).coerceIn(0.3f, 1f)
        } else {
            (bassState.activeProfile.maxShelfGainDb / 22f).coerceIn(0.45f, 1f)
        }
        val tuneStrength = if (bassState.isEnabled) {
            (bassState.intensityPercent / 100f) * profileDrive * nightScale
        } else 0f

        val liftDb = if (bassState.isEnabled) {
            val baseLift = if (bassState.groundShakerMode) 11.5f else 9.0f
            baseLift * tuneStrength + ((volumeState.volumeBoosterPercent - 100).coerceIn(0, 100) / 100f) * 3.8f
        } else 0f
        val bassLiftRatio = 10f.pow(liftDb / 20f).coerceIn(1f, 3.2f)

        // Limiter keeps extreme overdrive smooth & safe instead of flat-topping
        val protectionClamp = if (protectionTelemetry.isLimiting) {
            (1f - (abs(protectionTelemetry.gainReductionDb) / 28f)).coerceIn(0.74f, 0.96f)
        } else 1f

        val afterBass01 = if (bassState.isEnabled) {
            (rawBassSignal * effectiveVolumeScale * protectionClamp).coerceIn(0f, 1f)
        } else {
            (rawBassSignal * sysRatio).coerceIn(0f, 1f)
        }

        // Before Bass Tune represents the un-boosted speaker excursion at normal system volume
        val beforeBass01 = if (bassState.isEnabled) {
            ((rawBassSignal / (1f + (bassLiftRatio - 1f) * 0.52f)) * sysRatio).coerceIn(0f, afterBass01)
        } else {
            afterBass01
        }

        // Vocals stay synchronized and clear without bass masking or surging
        val beforeVocal01 = (rawVocalSignal * sysRatio).coerceIn(0f, 1f)
        val afterVocal01 = if (bassState.isEnabled) {
            val clarityPolish = if (bassState.smartVocalClarity) 1.08f else 1.0f
            (rawVocalSignal * effectiveVolumeScale * 0.88f * clarityPolish * protectionClamp).coerceIn(0f, 1f)
        } else {
            beforeVocal01
        }

        return SpeakerExcursionSnapshot(
            isLiveSignal = true,
            volumeScale = effectiveVolumeScale,
            bassLiftRatio = bassLiftRatio,
            beforeBass01 = beforeBass01,
            afterBass01 = afterBass01,
            beforeVocal01 = beforeVocal01,
            afterVocal01 = afterVocal01,
            beforeWooferMm = beforeBass01 * MAX_WOOFER_TRAVEL_MM,
            afterWooferMm = afterBass01 * MAX_WOOFER_TRAVEL_MM,
            beforeVocalMm = beforeVocal01 * MAX_VOCAL_TRAVEL_MM,
            afterVocalMm = afterVocal01 * MAX_VOCAL_TRAVEL_MM
        )
    }
}

@Composable
fun SpeakerScreen(
    bassState: BassEngineState,
    volumeState: VolumeEngineState,
    protectionTelemetry: ProtectionTelemetry,
    visualizerFrame: VisualizerFrame,
    activeDevice: AudioDeviceSnapshot,
    externalMediaState: ExternalMediaSessionState,
    calibrationState: CalibrationState,
    hasRecordAudioPermission: Boolean = true,
    onEnableVisualizer: () -> Unit = {},
    onToggleBass: (Boolean) -> Unit,
    onToggleGroundShaker: (Boolean) -> Unit = {},
    onBassIntensityChange: (Int) -> Unit,
    onVolumeBoosterChange: (Int) -> Unit,
    onEnhancedGainChange: (Float) -> Unit,
    onPlayTestPulse: (Float) -> Unit,
    onStopTestPulse: () -> Unit
) {
    var micGranted by remember { mutableStateOf(hasRecordAudioPermission) }
    LaunchedEffect(hasRecordAudioPermission) {
        micGranted = hasRecordAudioPermission
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted
        if (granted) onEnableVisualizer()
    }

    var viewMode by remember { mutableStateOf(SpeakerViewMode.COMPARE) }

    val physics = remember(
        bassState,
        volumeState,
        protectionTelemetry,
        visualizerFrame,
        calibrationState
    ) {
        SpeakerExcursionPhysics.compute(
            bassState = bassState,
            volumeState = volumeState,
            protectionTelemetry = protectionTelemetry,
            visualizerFrame = visualizerFrame,
            calibrationState = calibrationState
        )
    }

    // Ultra-smooth 55ms physical cone suspension damping
    val animBeforeBass by animateFloatAsState(
        targetValue = physics.beforeBass01,
        animationSpec = tween(durationMillis = 55, easing = FastOutSlowInEasing),
        label = "beforeBassCone"
    )
    val animAfterBass by animateFloatAsState(
        targetValue = physics.afterBass01,
        animationSpec = tween(durationMillis = 55, easing = FastOutSlowInEasing),
        label = "afterBassCone"
    )
    val animBeforeVocal by animateFloatAsState(
        targetValue = physics.beforeVocal01,
        animationSpec = tween(durationMillis = 50, easing = FastOutSlowInEasing),
        label = "beforeVocalCone"
    )
    val animAfterVocal by animateFloatAsState(
        targetValue = physics.afterVocal01,
        animationSpec = tween(durationMillis = 50, easing = FastOutSlowInEasing),
        label = "afterVocalCone"
    )

    val sysVolPercent = if (volumeState.systemVolumeMax > 0) {
        ((volumeState.systemVolumeCurrent.toFloat() / volumeState.systemVolumeMax.toFloat()) * 100f).roundToInt()
    } else 0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Header & Mode Switcher
        item {
            BassForgePanel(highlighted = physics.isLiveSignal && bassState.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "SPEAKER EXCURSION MONITOR",
                            style = MaterialTheme.typography.headlineSmall,
                            color = TextPrimary,
                            modifier = Modifier.testTag("speaker_screen_title")
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    activeDevice.isBluetooth -> Icons.Rounded.BluetoothConnected
                                    activeDevice.deviceType == OutputDeviceType.WIRED_HEADPHONES -> Icons.Rounded.Headphones
                                    else -> Icons.Rounded.Speaker
                                },
                                contentDescription = "Connected output speaker",
                                tint = if (activeDevice.isBluetooth) CyanAccent else TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = activeDevice.deviceName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (activeDevice.isBluetooth) CyanAccent else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    ConsoleStatusPill(
                        text = when {
                            physics.isLiveSignal && bassState.isEnabled -> "LIVE • TUNED"
                            physics.isLiveSignal -> "LIVE • BYPASSED"
                            else -> "ARMED • IDLE"
                        },
                        color = when {
                            physics.isLiveSignal && bassState.isEnabled -> SignalGreen
                            physics.isLiveSignal -> SignalAmber
                            else -> TextMuted
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Current Song / Media Status Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = "Playing song status",
                            tint = if (physics.isLiveSignal) CyanAccent else TextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                calibrationState.isPlayingTone -> "Test Pulse Active • ${calibrationState.activeFreqHz.roundToInt()} Hz"
                                externalMediaState.hasActiveSession && externalMediaState.isPlaying ->
                                    "${externalMediaState.title} • ${externalMediaState.appName}"
                                externalMediaState.hasActiveSession ->
                                    "${externalMediaState.title} (Paused)"
                                else -> "Play any song or tap Test Pulse to see real-time movement"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (physics.isLiveSignal) TextPrimary else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    ConsoleStatusPill(
                        text = "VOL $sysVolPercent%",
                        color = if (sysVolPercent > 0) ElectricBlueBright else SignalRed
                    )
                }

                if (!micGranted) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        shape = RoundedCornerShape(10.dp),
                        color = ElectricBlue.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("speaker_permission_button")
                    ) {
                        Text(
                            text = "Grant Audio Capture Permission to Animate Speaker Cones With External Music",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanAccent,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Mode Switcher: Compare / After Tune / Before Tune
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpeakerViewMode.entries.forEach { mode ->
                        val selected = viewMode == mode
                        val tag = when (mode) {
                            SpeakerViewMode.COMPARE -> "speaker_mode_compare"
                            SpeakerViewMode.AFTER -> "speaker_mode_after"
                            SpeakerViewMode.BEFORE -> "speaker_mode_before"
                        }
                        Surface(
                            onClick = { viewMode = mode },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) ElectricBlue.copy(alpha = 0.22f) else ConsoleRecess,
                            border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) CyanAccent else CardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 44.dp)
                                .testTag(tag)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) CyanAccent else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Real-Time Dual-Driver Speaker Cabinet Visualization
        item {
            BassForgePanel(highlighted = physics.isLiveSignal && bassState.isEnabled) {
                ConsoleSectionHeader(
                    title = when (viewMode) {
                        SpeakerViewMode.COMPARE -> "BEFORE VS AFTER BASS TUNE • DUAL CONES"
                        SpeakerViewMode.AFTER -> "AFTER BASS TUNE • VOCAL & SUB DRIVERS"
                        SpeakerViewMode.BEFORE -> "BEFORE BASS TUNE • RAW DRY SPEAKER"
                    },
                    icon = Icons.Rounded.Speaker,
                    iconTint = if (physics.isLiveSignal) CyanAccent else TextSecondary,
                    trailing = {
                        ConsoleStatusPill(
                            text = if (bassState.isEnabled) "${bassState.centerHz.toInt()} Hz TUNE" else "BYPASSED",
                            color = if (bassState.isEnabled) CyanAccent else TextMuted
                        )
                    }
                )

                Spacer(Modifier.height(12.dp))

                if (viewMode == SpeakerViewMode.COMPARE) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SpeakerCabinetColumn(
                            title = "BEFORE TUNE",
                            subtitle = "Raw Dry Input",
                            bassDrive = animBeforeBass,
                            vocalDrive = animBeforeVocal,
                            wooferMm = physics.beforeWooferMm,
                            vocalMm = physics.beforeVocalMm,
                            accentColor = MetallicSilver,
                            isTuned = false,
                            isSignalActive = physics.isLiveSignal,
                            waveform = visualizerFrame.waveform,
                            modifier = Modifier.weight(1f)
                        )
                        SpeakerCabinetColumn(
                            title = if (bassState.isEnabled) "AFTER BASS TUNE" else "BYPASSED (OFF)",
                            subtitle = if (bassState.isEnabled) "${bassState.activeProfile.displayName} • Vol ${volumeState.volumeBoosterPercent}%" else "Same as Raw Dry",
                            bassDrive = animAfterBass,
                            vocalDrive = animAfterVocal,
                            wooferMm = physics.afterWooferMm,
                            vocalMm = physics.afterVocalMm,
                            accentColor = if (bassState.isEnabled) CyanAccent else TextMuted,
                            isTuned = bassState.isEnabled,
                            isSignalActive = physics.isLiveSignal,
                            waveform = visualizerFrame.waveform,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    val showAfter = viewMode == SpeakerViewMode.AFTER
                    val driveBass = if (showAfter) animAfterBass else animBeforeBass
                    val driveVocal = if (showAfter) animAfterVocal else animBeforeVocal
                    val wooferMm = if (showAfter) physics.afterWooferMm else physics.beforeWooferMm
                    val vocalMm = if (showAfter) physics.afterVocalMm else physics.beforeVocalMm
                    val accent = if (showAfter && bassState.isEnabled) CyanAccent else MetallicSilver

                    SpeakerCabinetColumn(
                        title = if (showAfter) "AFTER BASS TUNE (ACTIVE)" else "BEFORE BASS TUNE (RAW)",
                        subtitle = if (showAfter && bassState.isEnabled) {
                            "${bassState.activeProfile.displayName} • ${bassState.centerHz.toInt()} Hz • Vol ${volumeState.volumeBoosterPercent}%"
                        } else {
                            "Un-tuned dry cone excursion at system volume $sysVolPercent%"
                        },
                        bassDrive = driveBass,
                        vocalDrive = driveVocal,
                        wooferMm = wooferMm,
                        vocalMm = vocalMm,
                        accentColor = accent,
                        isTuned = showAfter && bassState.isEnabled,
                        isSignalActive = physics.isLiveSignal,
                        waveform = visualizerFrame.waveform,
                        cabinetHeightDp = 292,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Quick Calibration Pulse Test button inside Speaker Monitor
                Button(
                    onClick = {
                        if (calibrationState.isPlayingTone) {
                            onStopTestPulse()
                        } else {
                            onPlayTestPulse(bassState.centerHz.coerceIn(40f, 100f))
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue.copy(alpha = 0.22f),
                        contentColor = if (calibrationState.isPlayingTone) ObsidianBlack else CyanAccent
                    ),
                    border = BorderStroke(1.dp, if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .testTag("speaker_test_pulse_button")
                ) {
                    Icon(
                        imageVector = if (calibrationState.isPlayingTone) Icons.Rounded.Stop else Icons.Rounded.Waves,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (calibrationState.isPlayingTone) {
                            "Stop Test Pulse (${calibrationState.activeFreqHz.roundToInt()} Hz)"
                        } else {
                            "Test Speaker Movement (${bassState.centerHz.coerceIn(40f, 100f).toInt()} Hz Pulse)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 3. Before vs After Bass & Vocal Displacement Telemetry + Live Curve
        item {
            BassForgePanel(modifier = Modifier.testTag("speaker_before_after_compare_card")) {
                ConsoleSectionHeader(
                    title = "VOCAL & BASS EXCURSION ANALYSIS",
                    icon = Icons.Rounded.RecordVoiceOver,
                    iconTint = CyanAccent,
                    trailing = {
                        val liftPct = ((physics.bassLiftRatio - 1f) * 100f).roundToInt()
                        ConsoleStatusPill(
                            text = if (bassState.isEnabled) "+$liftPct% BASS DRIVE" else "0% LIFT",
                            color = if (bassState.isEnabled) SignalGreen else TextMuted
                        )
                    }
                )

                Spacer(Modifier.height(10.dp))

                // Real-time Before vs After Displacement Oscilloscope
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
                ) {
                    val midY = size.height / 2f
                    drawLine(
                        color = CardBorder.copy(alpha = 0.6f),
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 1.dp.toPx()
                    )

                    val wave = visualizerFrame.waveform
                    val hasWave = wave.size > 4 && physics.isLiveSignal

                    // Before Bass Tune trace (dashed muted silver)
                    val beforePath = Path()
                    val afterPath = Path()
                    val vocalPath = Path()

                    val steps = 64
                    val stepX = size.width / (steps - 1)
                    for (i in 0 until steps) {
                        val x = i * stepX
                        val normPhase = (i.toFloat() / steps) * 2f * PI.toFloat()
                        val rawSample = if (hasWave) {
                            wave[minOf(wave.lastIndex, (i * wave.size) / steps)].coerceIn(-1f, 1f)
                        } else if (calibrationState.isPlayingTone) {
                            sin(normPhase * 2f) * 0.55f
                        } else 0f

                        val beforeY = midY - rawSample * (0.28f + animBeforeBass * 0.45f) * (size.height * 0.44f)
                        val afterY = midY - rawSample * (0.28f + animAfterBass * 0.68f) * (size.height * 0.46f)
                        val vocalY = midY - sin(normPhase * 5f) * animAfterVocal * (size.height * 0.24f) *
                            (if (hasWave) (0.4f + abs(rawSample) * 0.6f) else 0f)

                        if (i == 0) {
                            beforePath.moveTo(x, beforeY)
                            afterPath.moveTo(x, afterY)
                            vocalPath.moveTo(x, vocalY)
                        } else {
                            beforePath.lineTo(x, beforeY)
                            afterPath.lineTo(x, afterY)
                            vocalPath.lineTo(x, vocalY)
                        }
                    }

                    drawPath(
                        path = beforePath,
                        color = MetallicSilver.copy(alpha = 0.55f),
                        style = Stroke(
                            width = 1.5.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                    )
                    drawPath(
                        path = vocalPath,
                        color = SignalGreen.copy(alpha = 0.72f),
                        style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = afterPath,
                        brush = Brush.horizontalGradient(listOf(ElectricBlue, CyanAccent, CyanGlow)),
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LegendDot("Before Tune", MetallicSilver)
                    LegendDot("After Bass Tune", CyanAccent)
                    LegendDot("Vocal Driver", SignalGreen)
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ComparisonMetricTile(
                        title = "WOOFER (BASS)",
                        beforeVal = "${String.format("%.2f", physics.beforeWooferMm)} mm",
                        afterVal = "${String.format("%.2f", physics.afterWooferMm)} mm",
                        accent = ElectricBlueBright,
                        modifier = Modifier.weight(1f)
                    )
                    ComparisonMetricTile(
                        title = "VOCAL DRIVER",
                        beforeVal = "${String.format("%.2f", physics.beforeVocalMm)} mm",
                        afterVal = "${String.format("%.2f", physics.afterVocalMm)} mm",
                        accent = SignalGreen,
                        modifier = Modifier.weight(1f)
                    )
                    ComparisonMetricTile(
                        title = "VOLUME DRIVE",
                        beforeVal = "Sys $sysVolPercent%",
                        afterVal = "x${String.format("%.2f", physics.volumeScale)}",
                        accent = CyanAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Interactive Live Bass & Volume Controls right on the Speaker Tab
        item {
            val powerColor by animateColorAsState(
                targetValue = if (bassState.isEnabled) CyanAccent else TextMuted,
                animationSpec = tween(200),
                label = "speakerPowerColor"
            )
            BassForgePanel(modifier = Modifier.testTag("speaker_volume_impact_card")) {
                ConsoleSectionHeader(
                    title = "REAL-TIME CONE DRIVE & VOLUME TUNER",
                    icon = Icons.AutoMirrored.Rounded.VolumeUp,
                    iconTint = powerColor,
                    trailing = {
                        Surface(
                            onClick = { onToggleBass(!bassState.isEnabled) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (bassState.isEnabled) ElectricBlue else ConsoleRecess,
                            border = BorderStroke(1.dp, if (bassState.isEnabled) CyanAccent else CardBorder),
                            modifier = Modifier.testTag("speaker_engine_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PowerSettingsNew,
                                    contentDescription = "Toggle Bass Engine",
                                    tint = if (bassState.isEnabled) ObsidianBlack else TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (bassState.isEnabled) "ON" else "OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (bassState.isEnabled) ObsidianBlack else TextSecondary
                                )
                            }
                        }
                    }
                )

                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Adjust bass drive or volume smoothly here and watch how speaker excursion changes with zero Bluetooth scratches.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(Modifier.height(10.dp))

                Surface(
                    onClick = { onToggleGroundShaker(!bassState.groundShakerMode) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (bassState.groundShakerMode && bassState.isEnabled) ElectricBlue.copy(alpha = 0.22f) else ConsoleRecess,
                    border = BorderStroke(
                        if (bassState.groundShakerMode && bassState.isEnabled) 1.5.dp else 1.dp,
                        if (bassState.groundShakerMode && bassState.isEnabled) CyanAccent else CardBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .testTag("speaker_ground_shaker_toggle")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "Ground Shaker Mode",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (bassState.groundShakerMode) CyanAccent else TextPrimary
                            )
                            Text(
                                text = "Smooth soft deep 48 Hz sub-bass cushion for Bluetooth speakers",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        ConsoleStatusPill(
                            text = if (bassState.groundShakerMode) "ON" else "OFF",
                            color = if (bassState.groundShakerMode) CyanAccent else TextMuted
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Bass Tune Intensity", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text(
                        text = if (bassState.isEnabled) "${bassState.intensityPercent}%" else "BYPASSED",
                        style = MaterialTheme.typography.labelMedium,
                        color = powerColor
                    )
                }
                Slider(
                    value = bassState.intensityPercent.toFloat(),
                    onValueChange = { onBassIntensityChange(it.roundToInt()) },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = powerColor,
                        activeTrackColor = ElectricBlue,
                        inactiveTrackColor = ConsoleRecess
                    ),
                    modifier = Modifier.testTag("speaker_quick_bass_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Volume Booster (0–200%)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text(
                        text = "${volumeState.volumeBoosterPercent}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (volumeState.volumeBoosterPercent > 100 && bassState.isEnabled) CyanAccent else TextSecondary
                    )
                }
                Slider(
                    value = volumeState.volumeBoosterPercent.toFloat(),
                    onValueChange = { onVolumeBoosterChange(it.roundToInt()) },
                    valueRange = 0f..200f,
                    colors = SliderDefaults.colors(
                        thumbColor = CyanAccent,
                        activeTrackColor = CyanAccent,
                        inactiveTrackColor = ConsoleRecess
                    ),
                    modifier = Modifier.testTag("speaker_quick_volume_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Volume Enhancer (+dB)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text(
                        text = "+${String.format("%.1f", volumeState.enhancedGainDb)} dB",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricBlueBright
                    )
                }
                Slider(
                    value = volumeState.enhancedGainDb,
                    onValueChange = onEnhancedGainChange,
                    valueRange = 0f..24f,
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricBlueBright,
                        activeTrackColor = ElectricBlue,
                        inactiveTrackColor = ConsoleRecess
                    ),
                    modifier = Modifier.testTag("speaker_quick_enhancer_slider")
                )
            }
        }
    }
}

@Composable
private fun SpeakerCabinetColumn(
    title: String,
    subtitle: String,
    bassDrive: Float,
    vocalDrive: Float,
    wooferMm: Float,
    vocalMm: Float,
    accentColor: Color,
    isTuned: Boolean,
    isSignalActive: Boolean,
    waveform: List<Float>,
    cabinetHeightDp: Int = 250,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ConsoleRecess)
            .border(
                width = if (isTuned && isSignalActive) 1.5.dp else 1.dp,
                color = if (isTuned && isSignalActive) accentColor.copy(alpha = 0.7f) else CardBorder,
                shape = RoundedCornerShape(14.dp)
            )
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(8.dp))

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(cabinetHeightDp.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ElevatedPanel.copy(alpha = 0.85f),
                            ObsidianBlack
                        )
                    )
                )
                .border(1.dp, SilverBorder.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                .testTag("speaker_cabinet_canvas")
        ) {
            drawSpeakerEnclosure(
                bassDrive = bassDrive,
                vocalDrive = vocalDrive,
                accentColor = accentColor,
                isTuned = isTuned,
                isSignalActive = isSignalActive,
                waveform = waveform
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Bass ${String.format("%.1f", wooferMm)}mm",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor
            )
            Text(
                text = "Vocal ${String.format("%.1f", vocalMm)}mm",
                style = MaterialTheme.typography.labelSmall,
                color = if (isSignalActive) SignalGreen else TextMuted
            )
        }
    }
}

private fun DrawScope.drawSpeakerEnclosure(
    bassDrive: Float,
    vocalDrive: Float,
    accentColor: Color,
    isTuned: Boolean,
    isSignalActive: Boolean,
    waveform: List<Float>
) {
    val w = size.width
    val h = size.height
    val cx = w / 2f

    // Brushed metal cabinet bolts
    val boltInset = 10.dp.toPx()
    listOf(
        Offset(boltInset, boltInset),
        Offset(w - boltInset, boltInset),
        Offset(boltInset, h - boltInset),
        Offset(w - boltInset, h - boltInset)
    ).forEach { pos ->
        drawCircle(color = MetallicSilver.copy(alpha = 0.45f), radius = 2.2.dp.toPx(), center = pos)
    }

    // 1. Upper Vocal / Midrange Driver + Tweeter
    val vocalCenter = Offset(cx, h * 0.25f)
    val baseVocalR = minOf(w * 0.20f, h * 0.145f)
    val vocalExcursionPx = vocalDrive * (baseVocalR * 0.18f)
    val vocalColor = if (isSignalActive) SignalGreen else MetallicSilver.copy(alpha = 0.6f)

    // Vocal acoustic sound pressure rings
    if (isSignalActive && vocalDrive > 0.03f) {
        drawCircle(
            color = vocalColor.copy(alpha = (vocalDrive * 0.35f).coerceIn(0.05f, 0.40f)),
            radius = baseVocalR + 5.dp.toPx() + vocalExcursionPx * 1.6f,
            center = vocalCenter,
            style = Stroke(width = 1.4.dp.toPx())
        )
    }

    // Vocal chassis ring
    drawCircle(
        color = ConsoleRecess,
        radius = baseVocalR + 4.dp.toPx(),
        center = vocalCenter
    )
    drawCircle(
        color = SilverBorder.copy(alpha = 0.6f),
        radius = baseVocalR + 4.dp.toPx(),
        center = vocalCenter,
        style = Stroke(width = 1.5.dp.toPx())
    )

    // Moving vocal diaphragm cone (breathes & shifts slightly forward with voice)
    val animatedVocalRadius = baseVocalR + vocalExcursionPx * 0.55f
    val vocalConeCenter = Offset(cx, vocalCenter.y - vocalExcursionPx * 0.35f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                ElevatedPanel,
                ConsoleRecess,
                vocalColor.copy(alpha = 0.25f)
            ),
            center = vocalConeCenter,
            radius = animatedVocalRadius
        ),
        radius = animatedVocalRadius,
        center = vocalConeCenter
    )
    drawCircle(
        color = vocalColor.copy(alpha = if (isSignalActive) 0.78f else 0.35f),
        radius = animatedVocalRadius,
        center = vocalConeCenter,
        style = Stroke(width = 2.dp.toPx())
    )
    // Vocal silk dome dust cap
    drawCircle(
        color = if (isSignalActive) vocalColor.copy(alpha = 0.85f) else MetallicSilver.copy(alpha = 0.45f),
        radius = baseVocalR * 0.36f + vocalExcursionPx * 0.4f,
        center = vocalConeCenter
    )

    // Tiny "VOCAL" indicator arc at base of tweeter
    drawArc(
        color = vocalColor.copy(alpha = 0.45f),
        startAngle = 210f,
        sweepAngle = 120f,
        useCenter = false,
        topLeft = Offset(cx - baseVocalR * 1.2f, vocalCenter.y - baseVocalR * 1.2f),
        size = Size(baseVocalR * 2.4f, baseVocalR * 2.4f),
        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
    )

    // 2. Lower Main Subwoofer / Bass Cone
    val wooferCenter = Offset(cx, h * 0.67f)
    val baseWooferR = minOf(w * 0.36f, h * 0.26f)
    val excursionPx = bassDrive * (baseWooferR * 0.24f)

    // Outer sub-bass pressure waves (expand outward smoothly as woofer pumps)
    if (isSignalActive && bassDrive > 0.04f) {
        val waveRadius1 = baseWooferR + 8.dp.toPx() + excursionPx * 1.4f
        val waveRadius2 = baseWooferR + 14.dp.toPx() + excursionPx * 2.2f
        drawCircle(
            color = accentColor.copy(alpha = (bassDrive * 0.45f).coerceIn(0.08f, 0.50f)),
            radius = waveRadius1,
            center = wooferCenter,
            style = Stroke(width = 2.dp.toPx())
        )
        if (isTuned && bassDrive > 0.25f) {
            drawCircle(
                color = ElectricBlue.copy(alpha = (bassDrive * 0.28f).coerceIn(0.04f, 0.32f)),
                radius = waveRadius2,
                center = wooferCenter,
                style = Stroke(width = 1.3.dp.toPx())
            )
        }
    }

    // Subwoofer rubber surround bezel (stationary outer basket)
    drawCircle(
        color = ObsidianBlack,
        radius = baseWooferR + 6.dp.toPx(),
        center = wooferCenter
    )
    drawCircle(
        color = if (isTuned) accentColor.copy(alpha = 0.55f) else SilverBorder.copy(alpha = 0.5f),
        radius = baseWooferR + 6.dp.toPx(),
        center = wooferCenter,
        style = Stroke(width = 2.dp.toPx())
    )

    // Dynamic rubber surround flex ring
    val surroundRadius = baseWooferR + excursionPx * 0.32f
    drawCircle(
        color = ConsoleRecess,
        radius = surroundRadius,
        center = wooferCenter,
        style = Stroke(width = (7.dp.toPx() + excursionPx * 0.25f))
    )

    // Moving woofer cone + axial depth offset (cone physically pushes outward toward listener)
    val coneCenter = Offset(cx, wooferCenter.y - excursionPx * 0.42f)
    val coneRadius = (baseWooferR * 0.84f) + excursionPx * 0.65f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                ElevatedPanel.copy(alpha = 0.95f),
                DeepSlate,
                ObsidianBlack
            ),
            center = coneCenter,
            radius = coneRadius
        ),
        radius = coneRadius,
        center = coneCenter
    )

    // Concentric molded cone ribs showing physical movement depth
    listOf(0.76f, 0.56f).forEach { ribFrac ->
        drawCircle(
            color = accentColor.copy(alpha = if (isSignalActive) (0.20f + bassDrive * 0.45f) else 0.14f),
            radius = coneRadius * ribFrac,
            center = coneCenter,
            style = Stroke(width = 1.2.dp.toPx())
        )
    }

    // Glowing Voice-Coil Ring around dust cap
    val dustCapRadius = baseWooferR * 0.34f + excursionPx * 0.45f
    drawCircle(
        color = if (isSignalActive) accentColor.copy(alpha = (0.35f + bassDrive * 0.65f).coerceIn(0f, 1f)) else CardBorder,
        radius = dustCapRadius + 2.5.dp.toPx(),
        center = coneCenter,
        style = Stroke(width = 2.5.dp.toPx())
    )

    // Metallic Dust Cap
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                MetallicSilver.copy(alpha = 0.45f),
                ElevatedPanel,
                ObsidianBlack
            ),
            center = Offset(coneCenter.x - dustCapRadius * 0.22f, coneCenter.y - dustCapRadius * 0.22f),
            radius = dustCapRadius
        ),
        radius = dustCapRadius,
        center = coneCenter
    )

    // Bass-port slot at very bottom showing tuned airflow pulse
    val portWidth = w * 0.44f
    val portHeight = 5.dp.toPx()
    val portTop = h - 12.dp.toPx()
    drawRoundRect(
        color = ObsidianBlack,
        topLeft = Offset(cx - portWidth / 2f, portTop),
        size = Size(portWidth, portHeight),
        cornerRadius = CornerRadius(3f, 3f)
    )
    if (isSignalActive && bassDrive > 0.05f) {
        val pulseW = portWidth * bassDrive.coerceIn(0.08f, 1f)
        drawRoundRect(
            color = accentColor.copy(alpha = 0.78f),
            topLeft = Offset(cx - pulseW / 2f, portTop),
            size = Size(pulseW, portHeight),
            cornerRadius = CornerRadius(3f, 3f)
        )
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun ComparisonMetricTile(
    title: String,
    beforeVal: String,
    afterVal: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ConsoleRecess)
            .border(1.dp, CardBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Before: $beforeVal",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "After: $afterVal",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
