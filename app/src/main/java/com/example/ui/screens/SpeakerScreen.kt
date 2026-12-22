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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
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
import com.example.ui.components.StudioKeycapToggle
import com.example.ui.components.StudioOpenSection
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

        val protectionClamp = if (protectionTelemetry.isLimiting) {
            (1f - (abs(protectionTelemetry.gainReductionDb) / 28f)).coerceIn(0.74f, 0.96f)
        } else 1f

        val afterBass01 = if (bassState.isEnabled) {
            (rawBassSignal * effectiveVolumeScale * protectionClamp).coerceIn(0f, 1f)
        } else {
            (rawBassSignal * sysRatio).coerceIn(0f, 1f)
        }

        val beforeBass01 = if (bassState.isEnabled) {
            ((rawBassSignal / (1f + (bassLiftRatio - 1f) * 0.52f)) * sysRatio).coerceIn(0f, afterBass01)
        } else {
            afterBass01
        }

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
    visualizerFrame: VisualizerFrame = VisualizerFrame(),
    visualizerFrameFlow: StateFlow<VisualizerFrame>? = null,
    activeDevice: AudioDeviceSnapshot,
    externalMediaState: ExternalMediaSessionState,
    calibrationState: CalibrationState,
    hasRecordAudioPermission: Boolean = true,
    onEnableVisualizer: () -> Unit = {},
    onToggleBass: (Boolean) -> Unit,
    onToggleGroundShaker: (Boolean) -> Unit = {},
    onToggleWooferCore: (Boolean) -> Unit = {},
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

    val sysVolPercent = if (volumeState.systemVolumeMax > 0) {
        ((volumeState.systemVolumeCurrent.toFloat() / volumeState.systemVolumeMax.toFloat()) * 100f).roundToInt()
    } else 0

    // Keep fallback frame for header pill without forcing the entire LazyColumn & sliders to recompose on every FFT tick
    val liveFrameState = visualizerFrameFlow?.collectAsStateWithLifecycle()

    val activeFrame = liveFrameState?.value ?: visualizerFrame
    val physics = remember(
        bassState,
        volumeState,
        protectionTelemetry,
        activeFrame,
        calibrationState
    ) {
        SpeakerExcursionPhysics.compute(
            bassState = bassState,
            volumeState = volumeState,
            protectionTelemetry = protectionTelemetry,
            visualizerFrame = activeFrame,
            calibrationState = calibrationState
        )
    }
    val animBeforeBass by animateFloatAsState(
        targetValue = physics.beforeBass01,
        animationSpec = tween(durationMillis = 60, easing = FastOutSlowInEasing),
        label = "beforeBassCone"
    )
    val animAfterBass by animateFloatAsState(
        targetValue = physics.afterBass01,
        animationSpec = tween(durationMillis = 60, easing = FastOutSlowInEasing),
        label = "afterBassCone"
    )
    val animBeforeVocal by animateFloatAsState(
        targetValue = physics.beforeVocal01,
        animationSpec = tween(durationMillis = 55, easing = FastOutSlowInEasing),
        label = "beforeVocalCone"
    )
    val animAfterVocal by animateFloatAsState(
        targetValue = physics.afterVocal01,
        animationSpec = tween(durationMillis = 55, easing = FastOutSlowInEasing),
        label = "afterVocalCone"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Open Header & Segmented Mode Selector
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
                            .padding(end = 10.dp)
                    ) {
                        Text(
                            text = "SPEAKER MONITOR",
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
                                tint = if (activeDevice.isBluetooth) SignalGreen else TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = activeDevice.deviceName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (activeDevice.isBluetooth) TextPrimary else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    ConsoleStatusPill(
                        text = when {
                            physics.isLiveSignal && bassState.isEnabled -> "LIVE • TUNED"
                            physics.isLiveSignal -> "LIVE • DRY"
                            else -> "STANDBY"
                        },
                        color = when {
                            physics.isLiveSignal && bassState.isEnabled -> SignalGreen
                            physics.isLiveSignal -> SignalAmber
                            else -> TextMuted
                        }
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Signal source bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(5.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(5.dp))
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
                            tint = if (physics.isLiveSignal) ElectricBlue else TextMuted,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                calibrationState.isPlayingTone -> "Test Pulse • ${calibrationState.activeFreqHz.roundToInt()} Hz"
                                externalMediaState.hasActiveSession && externalMediaState.isPlaying ->
                                    "${externalMediaState.title} • ${externalMediaState.appName}"
                                externalMediaState.hasActiveSession -> "${externalMediaState.title} (Paused)"
                                else -> "Play audio or run Test Pulse for live excursion"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (physics.isLiveSignal) TextPrimary else TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "SYS $sysVolPercent%",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (sysVolPercent > 0) TextSecondary else SignalRed
                    )
                }

                if (!micGranted) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        shape = RoundedCornerShape(4.dp),
                        color = ConsoleRecess,
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("speaker_permission_button")
                    ) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = "Grant audio capture permission to animate speaker cones with external music",
                                style = MaterialTheme.typography.labelSmall,
                                color = SignalAmber
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Sharp segmented view tabs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            shape = RoundedCornerShape(4.dp),
                            color = if (selected) ElevatedPanel else ConsoleRecess,
                            border = BorderStroke(1.dp, if (selected) ElectricBlue else CardBorder),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag(tag)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelSmall,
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
            }
        }

        // 2. Dual-Driver Speaker Cabinet Bay
        item {
            BassForgePanel(highlighted = physics.isLiveSignal && bassState.isEnabled) {
                ConsoleSectionHeader(
                    title = when (viewMode) {
                        SpeakerViewMode.COMPARE -> "BEFORE VS AFTER • DUAL DRIVERS"
                        SpeakerViewMode.AFTER -> "AFTER TUNE • SUB & VOCAL CONES"
                        SpeakerViewMode.BEFORE -> "BEFORE TUNE • DRY REFERENCE"
                    },
                    iconTint = if (bassState.isEnabled) ElectricBlue else MetallicSilver,
                    trailing = {
                        Text(
                            text = if (bassState.isEnabled) "${bassState.centerHz.toInt()} Hz" else "BYPASSED",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (bassState.isEnabled) ElectricBlueBright else TextMuted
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
                            title = "BEFORE",
                            subtitle = "Raw dry input",
                            bassDrive = animBeforeBass,
                            vocalDrive = animBeforeVocal,
                            wooferMm = physics.beforeWooferMm,
                            vocalMm = physics.beforeVocalMm,
                            accentColor = MetallicSilver,
                            isTuned = false,
                            isSignalActive = physics.isLiveSignal,
                            modifier = Modifier.weight(1f)
                        )
                        SpeakerCabinetColumn(
                            title = if (bassState.isEnabled) "AFTER TUNE" else "BYPASSED",
                            subtitle = if (bassState.isEnabled) "${bassState.activeProfile.displayName} • ${volumeState.volumeBoosterPercent}%" else "Unprocessed",
                            bassDrive = animAfterBass,
                            vocalDrive = animAfterVocal,
                            wooferMm = physics.afterWooferMm,
                            vocalMm = physics.afterVocalMm,
                            accentColor = if (bassState.isEnabled) ElectricBlue else TextMuted,
                            isTuned = bassState.isEnabled,
                            isSignalActive = physics.isLiveSignal,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    val showAfter = viewMode == SpeakerViewMode.AFTER
                    SpeakerCabinetColumn(
                        title = if (showAfter) "AFTER BASS TUNE" else "BEFORE BASS TUNE",
                        subtitle = if (showAfter && bassState.isEnabled) {
                            "${bassState.activeProfile.displayName} • ${bassState.centerHz.toInt()} Hz • ${volumeState.volumeBoosterPercent}%"
                        } else {
                            "Un-tuned excursion at $sysVolPercent% system volume"
                        },
                        bassDrive = if (showAfter) animAfterBass else animBeforeBass,
                        vocalDrive = if (showAfter) animAfterVocal else animBeforeVocal,
                        wooferMm = if (showAfter) physics.afterWooferMm else physics.beforeWooferMm,
                        vocalMm = if (showAfter) physics.afterVocalMm else physics.beforeVocalMm,
                        accentColor = if (showAfter && bassState.isEnabled) ElectricBlue else MetallicSilver,
                        isTuned = showAfter && bassState.isEnabled,
                        isSignalActive = physics.isLiveSignal,
                        cabinetHeightDp = 286,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(12.dp))

                Button(
                    onClick = {
                        if (calibrationState.isPlayingTone) {
                            onStopTestPulse()
                        } else {
                            onPlayTestPulse(bassState.centerHz.coerceIn(40f, 100f))
                        }
                    },
                    shape = RoundedCornerShape(5.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (calibrationState.isPlayingTone) SignalAmber else ElectricBlue,
                        contentColor = ObsidianBlack
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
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
                            "Test Cone Excursion (${bassState.centerHz.coerceIn(40f, 100f).toInt()} Hz Pulse)"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // 3. Excursion Oscilloscope & Flush Telemetry Bar (Open Section)
        item {
            val liftPct = ((physics.bassLiftRatio - 1f) * 100f).roundToInt()
            StudioOpenSection(
                title = "EXCURSION ANALYSIS",
                accentColor = CyanGlow,
                trailing = {
                    ConsoleStatusPill(
                        text = if (bassState.isEnabled) "+$liftPct% DRIVE" else "0% LIFT",
                        color = if (bassState.isEnabled) SignalGreen else TextMuted
                    )
                },
                modifier = Modifier.testTag("speaker_before_after_compare_card")
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                ) {
                    val midY = size.height / 2f
                    drawLine(
                        color = CardBorder,
                        start = Offset(0f, midY),
                        end = Offset(size.width, midY),
                        strokeWidth = 1.dp.toPx()
                    )

                    val wave = activeFrame.waveform
                    val hasWave = wave.size > 4 && physics.isLiveSignal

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
                        color = MetallicSilver.copy(alpha = 0.5f),
                        style = Stroke(
                            width = 1.25.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)
                        )
                    )
                    drawPath(
                        path = vocalPath,
                        color = SignalGreen.copy(alpha = 0.78f),
                        style = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawPath(
                        path = afterPath,
                        brush = Brush.horizontalGradient(listOf(ElectricBlue, CyanGlow, CyanAccent)),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LegendDot("Before Tune", MetallicSilver)
                    LegendDot("After Bass Tune", ElectricBlue)
                    LegendDot("Vocal Driver", SignalGreen)
                }

                Spacer(Modifier.height(12.dp))

                // Flush hairline-separated readout bar (replaces 3 nested mini-cards)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(ConsoleRecess)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ComparisonReadoutCell(
                        title = "WOOFER",
                        beforeVal = "${String.format("%.2f", physics.beforeWooferMm)} mm",
                        afterVal = "${String.format("%.2f", physics.afterWooferMm)} mm",
                        accent = ElectricBlueBright,
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider(modifier = Modifier.height(42.dp), thickness = 1.dp, color = CardBorder)
                    ComparisonReadoutCell(
                        title = "VOCAL",
                        beforeVal = "${String.format("%.2f", physics.beforeVocalMm)} mm",
                        afterVal = "${String.format("%.2f", physics.afterVocalMm)} mm",
                        accent = SignalGreen,
                        modifier = Modifier.weight(1f)
                    )
                    VerticalDivider(modifier = Modifier.height(42.dp), thickness = 1.dp, color = CardBorder)
                    ComparisonReadoutCell(
                        title = "DRIVE",
                        beforeVal = "Sys $sysVolPercent%",
                        afterVal = "x${String.format("%.2f", physics.volumeScale)}",
                        accent = CyanAccent,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Live Cone Drive & Voicing Tuner (Open Section)
        item {
            val powerColor by animateColorAsState(
                targetValue = if (bassState.isEnabled) ElectricBlue else TextMuted,
                animationSpec = tween(160),
                label = "speakerPowerColor"
            )
            StudioOpenSection(
                title = "CONE DRIVE TUNER",
                subtitle = "Real-time excursion & voicing switches",
                accentColor = powerColor,
                trailing = {
                    Surface(
                        onClick = { onToggleBass(!bassState.isEnabled) },
                        shape = RoundedCornerShape(4.dp),
                        color = if (bassState.isEnabled) ElectricBlue else ElevatedPanel,
                        border = BorderStroke(1.dp, if (bassState.isEnabled) ElectricBlue else SilverBorder),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
                            .testTag("speaker_engine_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Toggle Bass Engine",
                                tint = if (bassState.isEnabled) ObsidianBlack else TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (bassState.isEnabled) "ON" else "OFF",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (bassState.isEnabled) ObsidianBlack else TextPrimary
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("speaker_volume_impact_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudioKeycapToggle(
                        label = "Ground Shaker",
                        subLabel = "48 Hz cushion",
                        selected = bassState.groundShakerMode,
                        onClick = { onToggleGroundShaker(!bassState.groundShakerMode) },
                        ledColor = ElectricBlue,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("speaker_ground_shaker_toggle")
                    )
                    StudioKeycapToggle(
                        label = "WooferCore 3-Way",
                        subLabel = "Throw ${bassState.wooferProjectionPercent}%",
                        selected = bassState.wooferCoreEnabled,
                        onClick = { onToggleWooferCore(!bassState.wooferCoreEnabled) },
                        ledColor = SignalGreen,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("speaker_woofer_core_toggle")
                    )
                }

                Spacer(Modifier.height(14.dp))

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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("BASS TUNE INTENSITY", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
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
                            thumbColor = if (bassState.isEnabled) TextPrimary else TextMuted,
                            activeTrackColor = powerColor,
                            inactiveTrackColor = ElevatedPanel
                        ),
                        modifier = Modifier.testTag("speaker_quick_bass_slider")
                    )

                    HorizontalDivider(thickness = 1.dp, color = CardBorder)
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("VOLUME BOOSTER", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        Text(
                            text = "${volumeState.volumeBoosterPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (volumeState.volumeBoosterPercent > 100 && bassState.isEnabled) CyanGlow else TextSecondary
                        )
                    }
                    Slider(
                        value = volumeState.volumeBoosterPercent.toFloat(),
                        onValueChange = { onVolumeBoosterChange(it.roundToInt()) },
                        valueRange = 0f..200f,
                        colors = SliderDefaults.colors(
                            thumbColor = CyanGlow,
                            activeTrackColor = CyanGlow,
                            inactiveTrackColor = ElevatedPanel
                        ),
                        modifier = Modifier.testTag("speaker_quick_volume_slider")
                    )

                    HorizontalDivider(thickness = 1.dp, color = CardBorder)
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("VOLUME ENHANCER", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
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
                            thumbColor = TextPrimary,
                            activeTrackColor = ElectricBlue,
                            inactiveTrackColor = ElevatedPanel
                        ),
                        modifier = Modifier.testTag("speaker_quick_enhancer_slider")
                    )
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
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
    cabinetHeightDp: Int = 248,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ConsoleRecess)
            .border(
                width = 1.dp,
                color = if (isTuned && isSignalActive) accentColor.copy(alpha = 0.65f) else CardBorder,
                shape = RoundedCornerShape(6.dp)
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
                .clip(RoundedCornerShape(4.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            ElevatedPanel.copy(alpha = 0.65f),
                            ObsidianBlack
                        )
                    )
                )
                .border(1.dp, SilverBorder.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                .testTag("speaker_cabinet_canvas")
        ) {
            drawSpeakerEnclosure(
                bassDrive = bassDrive,
                vocalDrive = vocalDrive,
                accentColor = accentColor,
                isTuned = isTuned,
                isSignalActive = isSignalActive
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SUB ${String.format("%.1f", wooferMm)}mm",
                style = MaterialTheme.typography.labelSmall,
                color = accentColor
            )
            Text(
                text = "VOC ${String.format("%.1f", vocalMm)}mm",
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
    isSignalActive: Boolean
) {
    val w = size.width
    val h = size.height
    val cx = w / 2f

    // Brushed aluminum cabinet hex fasteners
    val boltInset = 10.dp.toPx()
    listOf(
        Offset(boltInset, boltInset),
        Offset(w - boltInset, boltInset),
        Offset(boltInset, h - boltInset),
        Offset(w - boltInset, h - boltInset)
    ).forEach { pos ->
        drawCircle(color = MetallicSilver.copy(alpha = 0.45f), radius = 2.dp.toPx(), center = pos)
    }

    // Upper vocal / tweeter driver
    val vocalCenter = Offset(cx, h * 0.25f)
    val baseVocalR = minOf(w * 0.20f, h * 0.145f)
    val vocalExcursionPx = vocalDrive * (baseVocalR * 0.18f)
    val vocalColor = if (isSignalActive) SignalGreen else MetallicSilver.copy(alpha = 0.55f)

    if (isSignalActive && vocalDrive > 0.03f) {
        drawCircle(
            color = vocalColor.copy(alpha = (vocalDrive * 0.34f).coerceIn(0.05f, 0.38f)),
            radius = baseVocalR + 5.dp.toPx() + vocalExcursionPx * 1.4f,
            center = vocalCenter,
            style = Stroke(width = 1.2.dp.toPx())
        )
    }

    drawCircle(color = ConsoleRecess, radius = baseVocalR + 4.dp.toPx(), center = vocalCenter)
    drawCircle(
        color = SilverBorder.copy(alpha = 0.7f),
        radius = baseVocalR + 4.dp.toPx(),
        center = vocalCenter,
        style = Stroke(width = 1.4.dp.toPx())
    )

    val animatedVocalRadius = baseVocalR + vocalExcursionPx * 0.52f
    val vocalConeCenter = Offset(cx, vocalCenter.y - vocalExcursionPx * 0.35f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(ElevatedPanel, ConsoleRecess, ObsidianBlack),
            center = vocalConeCenter,
            radius = animatedVocalRadius
        ),
        radius = animatedVocalRadius,
        center = vocalConeCenter
    )
    drawCircle(
        color = vocalColor.copy(alpha = if (isSignalActive) 0.78f else 0.32f),
        radius = animatedVocalRadius,
        center = vocalConeCenter,
        style = Stroke(width = 1.8.dp.toPx())
    )
    drawCircle(
        color = if (isSignalActive) vocalColor.copy(alpha = 0.85f) else MetallicSilver.copy(alpha = 0.4f),
        radius = baseVocalR * 0.34f + vocalExcursionPx * 0.38f,
        center = vocalConeCenter
    )

    // Lower subwoofer cone
    val wooferCenter = Offset(cx, h * 0.66f)
    val baseWooferR = minOf(w * 0.36f, h * 0.25f)
    val excursionPx = bassDrive * (baseWooferR * 0.24f)

    if (isSignalActive && bassDrive > 0.04f) {
        drawCircle(
            color = accentColor.copy(alpha = (bassDrive * 0.42f).coerceIn(0.08f, 0.46f)),
            radius = baseWooferR + 8.dp.toPx() + excursionPx * 1.3f,
            center = wooferCenter,
            style = Stroke(width = 1.6.dp.toPx())
        )
    }

    drawCircle(color = ObsidianBlack, radius = baseWooferR + 6.dp.toPx(), center = wooferCenter)
    drawCircle(
        color = if (isTuned) accentColor.copy(alpha = 0.6f) else SilverBorder.copy(alpha = 0.55f),
        radius = baseWooferR + 6.dp.toPx(),
        center = wooferCenter,
        style = Stroke(width = 1.8.dp.toPx())
    )

    val surroundRadius = baseWooferR + excursionPx * 0.30f
    drawCircle(
        color = ConsoleRecess,
        radius = surroundRadius,
        center = wooferCenter,
        style = Stroke(width = (7.dp.toPx() + excursionPx * 0.22f))
    )

    val coneCenter = Offset(cx, wooferCenter.y - excursionPx * 0.42f)
    val coneRadius = (baseWooferR * 0.84f) + excursionPx * 0.62f
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(ElevatedPanel, DeepSlate, ObsidianBlack),
            center = coneCenter,
            radius = coneRadius
        ),
        radius = coneRadius,
        center = coneCenter
    )

    listOf(0.76f, 0.56f).forEach { ribFrac ->
        drawCircle(
            color = accentColor.copy(alpha = if (isSignalActive) (0.20f + bassDrive * 0.40f) else 0.14f),
            radius = coneRadius * ribFrac,
            center = coneCenter,
            style = Stroke(width = 1.dp.toPx())
        )
    }

    val dustCapRadius = baseWooferR * 0.34f + excursionPx * 0.42f
    drawCircle(
        color = if (isSignalActive) accentColor.copy(alpha = (0.35f + bassDrive * 0.65f).coerceIn(0f, 1f)) else CardBorder,
        radius = dustCapRadius + 2.dp.toPx(),
        center = coneCenter,
        style = Stroke(width = 2.dp.toPx())
    )
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(MetallicSilver.copy(alpha = 0.4f), ElevatedPanel, ObsidianBlack),
            center = Offset(coneCenter.x - dustCapRadius * 0.2f, coneCenter.y - dustCapRadius * 0.2f),
            radius = dustCapRadius
        ),
        radius = dustCapRadius,
        center = coneCenter
    )

    // Reflex bass port slot
    val portWidth = w * 0.44f
    val portHeight = 4.dp.toPx()
    val portTop = h - 12.dp.toPx()
    drawRoundRect(
        color = ObsidianBlack,
        topLeft = Offset(cx - portWidth / 2f, portTop),
        size = Size(portWidth, portHeight),
        cornerRadius = CornerRadius(2f, 2f)
    )
    if (isSignalActive && bassDrive > 0.05f) {
        val pulseW = portWidth * bassDrive.coerceIn(0.08f, 1f)
        drawRoundRect(
            color = accentColor.copy(alpha = 0.85f),
            topLeft = Offset(cx - pulseW / 2f, portTop),
            size = Size(pulseW, portHeight),
            cornerRadius = CornerRadius(2f, 2f)
        )
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun ComparisonReadoutCell(
    title: String,
    beforeVal: String,
    afterVal: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = afterVal,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1
        )
        Text(
            text = "Dry $beforeVal",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            maxLines = 1
        )
    }
}
