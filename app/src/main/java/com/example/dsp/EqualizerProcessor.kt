package com.example.dsp

import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.EqualizerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.min

/**
 * Dedicated Graphic Equalizer Processor.
 * - Strictly OFF by default.
 * - Supports 5-band, 10-band, and 20-band configurations in real-time PCM DSP.
 * - Coordinates with BassDSPProcessor to prevent low-frequency double-stacking overload.
 */
class EqualizerProcessor {
    private val _state = MutableStateFlow(EqualizerState(isEnabled = false))
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    private val filters = Array(20) { BiquadFilter() }
    private var sampleRateHz = 48000
    private var dirtyFilters = true
    private var bassEngineCurrentlyActive = true

    init {
        configureSampleRate(48000)
    }

    fun configureSampleRate(rateHz: Int) {
        sampleRateHz = max(8000, rateHz)
        dirtyFilters = true
    }

    fun setHardwareBandCount(count: Int) {
        _state.value = _state.value.copy(hardwareBandCount = count)
    }

    fun setEnabled(enabled: Boolean) {
        _state.value = _state.value.copy(isEnabled = enabled)
        updateConflictGuardState()
        dirtyFilters = true
    }

    fun setBandMode(mode: EqBandMode) {
        val current = _state.value
        val newGains = if (current.activePreset == EqPreset.CUSTOM) {
            remapCustomGains(current.bandGainsDb, current.bandMode.frequenciesHz, mode.frequenciesHz)
        } else {
            current.activePreset.gainsForMode(mode)
        }
        _state.value = current.copy(bandMode = mode, bandGainsDb = newGains)
        updateConflictGuardState()
        dirtyFilters = true
    }

    fun selectPreset(preset: EqPreset) {
        val mode = _state.value.bandMode
        val gains = if (preset == EqPreset.CUSTOM) {
            _state.value.bandGainsDb
        } else {
            preset.gainsForMode(mode)
        }
        _state.value = _state.value.copy(activePreset = preset, bandGainsDb = gains)
        updateConflictGuardState()
        dirtyFilters = true
    }

    fun setBandGain(index: Int, gainDb: Float) {
        val current = _state.value
        if (index !in current.bandGainsDb.indices) return
        val updated = current.bandGainsDb.toMutableList()
        updated[index] = gainDb.coerceIn(-12f, 12f)
        _state.value = current.copy(
            activePreset = EqPreset.CUSTOM,
            bandGainsDb = updated
        )
        updateConflictGuardState()
        dirtyFilters = true
    }

    fun applyProfileConfig(
        enabled: Boolean,
        preset: EqPreset,
        bandMode: EqBandMode,
        gainsDb: List<Float>
    ) {
        val normalizedGains = if (gainsDb.size == bandMode.bandCount) {
            gainsDb.map { it.coerceIn(-12f, 12f) }
        } else {
            preset.gainsForMode(bandMode)
        }
        _state.value = _state.value.copy(
            isEnabled = enabled,
            activePreset = preset,
            bandMode = bandMode,
            bandGainsDb = normalizedGains
        )
        updateConflictGuardState()
        dirtyFilters = true
    }

    fun notifyBassEngineActive(active: Boolean) {
        if (bassEngineCurrentlyActive != active) {
            bassEngineCurrentlyActive = active
            updateConflictGuardState()
            dirtyFilters = true
        }
    }

    fun resetFilterStates() {
        filters.forEach { it.resetState() }
    }

    private fun updateConflictGuardState() {
        val st = _state.value
        if (!st.isEnabled || !bassEngineCurrentlyActive) {
            _state.value = st.copy(conflictGuardActive = false, conflictCompensationDb = 0f)
            return
        }
        val freqs = st.bandMode.frequenciesHz
        var maxLowBoost = 0f
        for (i in freqs.indices) {
            if (freqs[i] <= 160f && i < st.bandGainsDb.size) {
                maxLowBoost = max(maxLowBoost, st.bandGainsDb[i])
            }
        }
        val compensation = if (maxLowBoost > 1.5f) {
            -min(4.5f, (maxLowBoost - 1.5f) * 0.65f)
        } else 0f

        _state.value = st.copy(
            conflictGuardActive = compensation < -0.1f,
            conflictCompensationDb = compensation
        )
    }

    private fun effectiveBandGain(freqHz: Float, rawGainDb: Float, state: EqualizerState): Double {
        return if (state.conflictGuardActive && freqHz <= 160f && rawGainDb > 0f) {
            (rawGainDb + state.conflictCompensationDb).coerceAtLeast(0f).toDouble()
        } else {
            rawGainDb.toDouble()
        }
    }

    private fun rebuildFilters() {
        val st = _state.value
        val freqs = st.bandMode.frequenciesHz
        val q = when (st.bandMode) {
            EqBandMode.FIVE_BAND -> 1.15
            EqBandMode.TEN_BAND -> 1.41
            EqBandMode.TWENTY_BAND -> 2.15
        }
        for (i in freqs.indices) {
            val gain = effectiveBandGain(freqs[i], st.bandGainsDb.getOrElse(i) { 0f }, st)
            filters[i].configure(
                BiquadType.PEAKING,
                freqs[i].toDouble(),
                sampleRateHz.toDouble(),
                q,
                gain,
                smoothTransition = true
            )
        }
        dirtyFilters = false
    }

    fun processStereoBuffer(left: DoubleArray, right: DoubleArray, frameCount: Int) {
        if (frameCount <= 0) return
        val st = _state.value
        if (!st.isEnabled) return

        if (dirtyFilters) {
            rebuildFilters()
        }

        val activeBandCount = st.bandMode.bandCount
        for (i in 0 until frameCount) {
            var l = left[i]
            var r = right[i]
            for (band in 0 until activeBandCount) {
                filters[band].stepCoefficientRamp()
                l = filters[band].processLeft(l)
                r = filters[band].processRight(r)
            }
            left[i] = l
            right[i] = r
        }
    }

    fun magnitudeDbAt(freqHz: Double, sampleRate: Double = 48000.0): Double {
        val st = _state.value
        if (!st.isEnabled) return 0.0
        val freqs = st.bandMode.frequenciesHz
        val q = when (st.bandMode) {
            EqBandMode.FIVE_BAND -> 1.15
            EqBandMode.TEN_BAND -> 1.41
            EqBandMode.TWENTY_BAND -> 2.15
        }
        var sum = 0.0
        for (i in freqs.indices) {
            val gain = effectiveBandGain(freqs[i], st.bandGainsDb.getOrElse(i) { 0f }, st)
            if (kotlin.math.abs(gain) > 0.05) {
                val f = BiquadFilter().apply {
                    configure(BiquadType.PEAKING, freqs[i].toDouble(), sampleRate, q, gain)
                }
                sum += f.magnitudeDbAt(freqHz, sampleRate)
            }
        }
        return sum
    }

    private fun remapCustomGains(
        oldGains: List<Float>,
        oldFreqs: List<Float>,
        newFreqs: List<Float>
    ): List<Float> {
        if (oldGains.isEmpty() || oldFreqs.isEmpty()) return List(newFreqs.size) { 0f }
        return newFreqs.map { target ->
            when {
                target <= oldFreqs.first() -> oldGains.first()
                target >= oldFreqs.last() -> oldGains.last()
                else -> {
                    var result = 0f
                    for (i in 0 until oldFreqs.lastIndex) {
                        val f0 = oldFreqs[i]
                        val f1 = oldFreqs[i + 1]
                        if (target in f0..f1) {
                            val t = (kotlin.math.ln(target) - kotlin.math.ln(f0)) /
                                (kotlin.math.ln(f1) - kotlin.math.ln(f0))
                            result = oldGains[i] + (oldGains[i + 1] - oldGains[i]) * t
                            break
                        }
                    }
                    result
                }
            }
        }
    }
}
