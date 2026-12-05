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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Real-time Audio Visualizer & Spectrum Analyzer.
 * - For Internal Offline Player: Computes genuine Radix-2 FFT + waveform + Bass/Mid/Treble meters
 *   directly from the processed PCM buffer (requires ZERO permissions).
 * - For External Apps: Uses Android's Visualizer API on session 0 ONLY when RECORD_AUDIO permission
 *   is explicitly granted and supported by the device HAL.
 * - Never generates fake random animations when idle.
 */
class AudioVisualizer(context: Context) {
    private val appContext = context.applicationContext

    private val _frame = MutableStateFlow(VisualizerFrame())
    val frame: StateFlow<VisualizerFrame> = _frame.asStateFlow()

    private val fftSize = 256
    private val real = DoubleArray(fftSize)
    private val imag = DoubleArray(fftSize)
    private val hannWindow = DoubleArray(fftSize) { i ->
        0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))
    }
    private val smoothedBands = FloatArray(24)

    private var androidVisualizer: Visualizer? = null
    private var isExternalCaptureEnabled = false

    @Volatile
    var isUiForeground: Boolean = true

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Feeds real processed PCM samples from OfflineMusicPlayer into the FFT analyzer.
     * Skips heavy FFT math when UI is in background to save battery.
     */
    fun processInternalPcmFrame(left: DoubleArray, right: DoubleArray, frameCount: Int, sampleRateHz: Int) {
        if (frameCount <= 0 || !isUiForeground) return

        val step = max(1, frameCount / fftSize)
        var peakAbs = 1e-5
        for (i in 0 until fftSize) {
            val srcIdx = min(frameCount - 1, i * step)
            val mono = 0.5 * (left[srcIdx] + right[srcIdx])
            peakAbs = max(peakAbs, kotlin.math.abs(mono))
            real[i] = mono * hannWindow[i]
            imag[i] = 0.0
        }

        fftInPlace(real, imag, fftSize)

        val nyquist = sampleRateHz / 2.0
        val binHz = sampleRateHz.toDouble() / fftSize
        val bands = List(24) { bandIdx ->
            val fLow = 28.0 * Math.pow(nyquist / 28.0, bandIdx / 24.0)
            val fHigh = 28.0 * Math.pow(nyquist / 28.0, (bandIdx + 1) / 24.0)
            val binStart = (fLow / binHz).toInt().coerceIn(1, fftSize / 2 - 1)
            val binEnd = (fHigh / binHz).toInt().coerceIn(binStart, fftSize / 2 - 1)

            var maxMag = 0.0
            for (b in binStart..binEnd) {
                val mag = hypot(real[b], imag[b]) / (fftSize * 0.25)
                if (mag > maxMag) maxMag = mag
            }
            val dbNorm = ((20.0 * log10(max(1e-4, maxMag)) + 54.0) / 54.0).toFloat().coerceIn(0f, 1f)
            smoothedBands[bandIdx] = smoothedBands[bandIdx] * 0.45f + dbNorm * 0.55f
            smoothedBands[bandIdx]
        }

        val waveStep = max(1, frameCount / 64)
        val waveform = List(64) { i ->
            val idx = min(frameCount - 1, i * waveStep)
            (0.5 * (left[idx] + right[idx])).toFloat().coerceIn(-1f, 1f)
        }

        val bassLevel = bands.subList(0, 7).average().toFloat()
        val midLevel = bands.subList(7, 16).average().toFloat()
        val trebleLevel = bands.subList(16, 24).average().toFloat()
        val outDb = (20.0 * log10(peakAbs)).toFloat().coerceIn(-60f, 0f)

        _frame.value = VisualizerFrame(
            spectrumBands = bands,
            waveform = waveform,
            bassLevel = bassLevel,
            midLevel = midLevel,
            trebleLevel = trebleLevel,
            outputLevelDb = outDb,
            source = VisualizerSource.INTERNAL_DSP
        )
    }

    fun startExternalSessionVisualizer(enabled: Boolean) {
        isExternalCaptureEnabled = enabled
        if (!enabled || !hasRecordAudioPermission()) {
            stopExternalVisualizer()
            return
        }
        if (androidVisualizer != null) return

        runCatching {
            val vis = Visualizer(0).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(512)
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveformBytes: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (waveformBytes == null || waveformBytes.isEmpty()) return
                            val step = max(1, waveformBytes.size / 64)
                            var peak = 1e-4
                            val wave = List(64) { i ->
                                val unsigned = waveformBytes[min(waveformBytes.lastIndex, i * step)].toInt() and 0xFF
                                val norm = (unsigned - 128) / 128f
                                peak = max(peak, kotlin.math.abs(norm.toDouble()))
                                norm
                            }
                            val db = (20.0 * log10(peak)).toFloat().coerceIn(-60f, 0f)
                            _frame.value = _frame.value.copy(
                                waveform = wave,
                                outputLevelDb = db,
                                source = VisualizerSource.SYSTEM_VISUALIZER
                            )
                        }

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft == null || fft.size < 4) return
                            val bands = List(24) { idx ->
                                val fftIdx = ((idx + 1) * (fft.size / 2 - 1) / 24).coerceIn(1, fft.size / 2 - 1)
                                val re = fft[fftIdx * 2].toDouble()
                                val im = fft[fftIdx * 2 + 1].toDouble()
                                val mag = hypot(re, im) / 128.0
                                val norm = ((20.0 * log10(max(1e-3, mag)) + 42.0) / 42.0).toFloat().coerceIn(0f, 1f)
                                smoothedBands[idx] = smoothedBands[idx] * 0.45f + norm * 0.55f
                                smoothedBands[idx]
                            }
                            _frame.value = _frame.value.copy(
                                spectrumBands = bands,
                                bassLevel = bands.subList(0, 7).average().toFloat(),
                                midLevel = bands.subList(7, 16).average().toFloat(),
                                trebleLevel = bands.subList(16, 24).average().toFloat(),
                                source = VisualizerSource.SYSTEM_VISUALIZER
                            )
                        }
                    },
                    Visualizer.getMaxCaptureRate() / 2,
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
    }

    fun emitIdle() {
        if (androidVisualizer != null) return
        smoothedBands.fill(0f)
        _frame.value = VisualizerFrame(source = VisualizerSource.IDLE)
    }

    private fun fftInPlace(re: DoubleArray, im: DoubleArray, n: Int) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tmpR = re[i]; re[i] = re[j]; re[j] = tmpR
                val tmpI = im[i]; im[i] = im[j]; im[j] = tmpI
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenR = cos(ang)
            val wLenI = sin(ang)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until len / 2) {
                    val uR = re[i + k]
                    val uI = im[i + k]
                    val vR = re[i + k + len / 2] * wR - im[i + k + len / 2] * wI
                    val vI = re[i + k + len / 2] * wI + im[i + k + len / 2] * wR
                    re[i + k] = uR + vR
                    im[i + k] = uI + vI
                    re[i + k + len / 2] = uR - vR
                    im[i + k + len / 2] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }
}
