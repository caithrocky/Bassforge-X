package com.example.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import com.example.domain.model.VisualizerFrame
import com.example.domain.model.VisualizerSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Real-time System Audio Visualizer & Logarithmic 24-Band Spectrum Analyzer.
 * Uses Android's Visualizer API on global mix session 0 when RECORD_AUDIO is granted,
 * with logarithmic sub-bass bin mapping (30 Hz - 16 kHz) and live protection telemetry hook.
 * Never generates fake random animations when idle.
 */
class AudioVisualizer(context: Context) {
    private val appContext = context.applicationContext

    private val _frame = MutableStateFlow(VisualizerFrame())
    val frame: StateFlow<VisualizerFrame> = _frame.asStateFlow()

    private val smoothedBands = FloatArray(24)
    private var lastWaveEmitMs: Long = 0L
    private var lastFftEmitMs: Long = 0L
    private var lastTelemetryEmitMs: Long = 0L

    private var androidVisualizer: Visualizer? = null
    private var isExternalCaptureEnabled = true

    @Volatile
    var isUiForeground: Boolean = true

    @Volatile
    var onTelemetrySample: ((bassLoad: Float, outputDb: Float, isSignalActive: Boolean) -> Unit)? = null

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startExternalSessionVisualizer(enabled: Boolean) {
        isExternalCaptureEnabled = enabled
        if (!enabled || !hasRecordAudioPermission()) {
            stopExternalVisualizer()
            return
        }
        if (androidVisualizer != null) {
            runCatching {
                if (androidVisualizer?.enabled == false) {
                    androidVisualizer?.enabled = true
                }
            }
            return
        }

        runCatching {
            val sizeRange = Visualizer.getCaptureSizeRange()
            val minCap = sizeRange[0].coerceAtLeast(128)
            val maxCap = sizeRange[1].coerceAtLeast(minCap)
            val desiredCap = 1024.coerceIn(minCap, maxCap)

            val vis = Visualizer(0).apply {
                captureSize = desiredCap
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveformBytes: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (waveformBytes == null || waveformBytes.isEmpty() || !isUiForeground) return
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastWaveEmitMs < 40L) return
                            lastWaveEmitMs = now
                            val step = max(1, waveformBytes.size / 64)
                            var peak = 1e-4
                            val wave = List(64) { i ->
                                val unsigned = waveformBytes[min(waveformBytes.lastIndex, i * step)].toInt() and 0xFF
                                val norm = (unsigned - 128) / 128f
                                peak = max(peak, abs(norm.toDouble()))
                                norm
                            }
                            val db = (20.0 * log10(peak)).toFloat().coerceIn(-60f, 0f)
                            val active = peak > 0.008
                            val cur = _frame.value
                            _frame.value = cur.copy(
                                waveform = wave,
                                outputLevelDb = db,
                                isSignalActive = active || cur.bassLevel > 0.03f,
                                source = if (active || cur.bassLevel > 0.03f) {
                                    VisualizerSource.SYSTEM_VISUALIZER
                                } else {
                                    VisualizerSource.IDLE
                                }
                            )
                            if (now - lastTelemetryEmitMs >= 150L) {
                                lastTelemetryEmitMs = now
                                onTelemetrySample?.invoke(
                                    cur.bassLevel,
                                    db,
                                    active || cur.bassLevel > 0.03f
                                )
                            }
                        }

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft == null || fft.size < 4 || !isUiForeground) return
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastFftEmitMs < 40L) return
                            lastFftEmitMs = now
                            // Android Visualizer passes samplingRate in milliHertz (e.g. 48000000 -> 48000 Hz)
                            val sampleRateHz = if (samplingRate > 200_000) {
                                (samplingRate / 1000.0).coerceIn(8000.0, 192000.0)
                            } else {
                                samplingRate.toDouble().coerceIn(8000.0, 192000.0)
                            }
                            val fftSize = fft.size
                            val maxBin = (fftSize / 2) - 1
                            val nyquist = (sampleRateHz / 2.0).coerceAtMost(18000.0)
                            val binHz = sampleRateHz / fftSize

                            var peakMag = 0.0
                            val bands = List(24) { idx ->
                                val fLow = 30.0 * (nyquist / 30.0).pow(idx / 24.0)
                                val fHigh = 30.0 * (nyquist / 30.0).pow((idx + 1) / 24.0)
                                val binStart = (fLow / binHz).toInt().coerceIn(1, maxBin)
                                val binEnd = (fHigh / binHz).toInt().coerceIn(binStart, maxBin)

                                var maxBinMag = 0.0
                                for (b in binStart..binEnd) {
                                    val re = fft[b * 2].toDouble()
                                    val im = fft[b * 2 + 1].toDouble()
                                    val mag = hypot(re, im) / 96.0
                                    if (mag > maxBinMag) maxBinMag = mag
                                }
                                if (maxBinMag > peakMag) peakMag = maxBinMag

                                val norm = if (maxBinMag <= 0.002) {
                                    0f
                                } else {
                                    ((20.0 * log10(maxBinMag) + 46.0) / 46.0).toFloat().coerceIn(0f, 1f)
                                }
                                smoothedBands[idx] = smoothedBands[idx] * 0.38f + norm * 0.62f
                                smoothedBands[idx]
                            }

                            val bassLevel = bands.subList(0, 7).average().toFloat()
                            val midLevel = bands.subList(7, 16).average().toFloat()
                            val trebleLevel = bands.subList(16, 24).average().toFloat()
                            val active = peakMag > 0.004 || bassLevel > 0.04f

                            val cur = _frame.value
                            _frame.value = cur.copy(
                                spectrumBands = bands,
                                bassLevel = bassLevel,
                                midLevel = midLevel,
                                trebleLevel = trebleLevel,
                                isSignalActive = active || cur.outputLevelDb > -48f,
                                source = if (active || cur.outputLevelDb > -48f) {
                                    VisualizerSource.SYSTEM_VISUALIZER
                                } else {
                                    VisualizerSource.IDLE
                                }
                            )
                            if (now - lastTelemetryEmitMs >= 150L) {
                                lastTelemetryEmitMs = now
                                val totalEnergy = (bassLevel + midLevel + trebleLevel).coerceAtLeast(0.01f)
                                val bassDominance = ((bassLevel / totalEnergy) * 1.45f).coerceIn(0f, 1f)
                                onTelemetrySample?.invoke(
                                    max(bassLevel, bassDominance),
                                    cur.outputLevelDb,
                                    active || cur.outputLevelDb > -48f
                                )
                            }
                        }
                    },
                    (Visualizer.getMaxCaptureRate() / 2).coerceAtMost(20000),
                    true,
                    true
                )
                this.enabled = true
            }
            androidVisualizer = vis
        }
    }

    fun stopExternalVisualizer() {
        runCatching {
            androidVisualizer?.enabled = false
            androidVisualizer?.release()
        }
        androidVisualizer = null
        emitIdle()
    }

    fun emitIdle() {
        if (androidVisualizer != null) return
        smoothedBands.fill(0f)
        _frame.value = VisualizerFrame(source = VisualizerSource.IDLE)
    }
}
