package com.example

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.domain.model.BassProfile
import com.example.domain.model.ProtectionConfig
import com.example.dsp.BassDSPProcessor
import com.example.dsp.BiquadFilter
import com.example.dsp.BiquadType
import com.example.dsp.SpeakerProtectionEngine
import com.example.dsp.VolumeEnhancementEngine
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class BassDspVolumeEnhancementInstrumentedTest {
    @Test
    fun maxDeepBassAndHighVolumeStaySmoothWithoutScratchDistortion() {
        val protection = SpeakerProtectionEngine().apply {
            configureSampleRate(48000)
            updateConfig(ProtectionConfig(limiterEnabled = true, limiterCeilingDb = -0.5f))
        }
        val bass = BassDSPProcessor(protection).apply {
            configureSampleRate(48000)
            setSafeHighPassHz(30f, maxSafeGainDb = 16f)
            setProfile(BassProfile.ULTRA_DEEP)
            setIntensityPercent(100)
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val volume = VolumeEnhancementEngine(context).apply {
            configureSampleRate(48000)
            setEnhancedGainDb(14.0f)
            setDynamicLoudness(true)
            setAutoLevelBalance(true)
            setCompressionAmount(0.85f)
        }

        val frames = 4096
        var outLeft = DoubleArray(frames)
        var sampleIndex = 0L
        repeat(6) {
            outLeft = DoubleArray(frames) { i ->
                0.25 * sin(2.0 * PI * 60.0 * (sampleIndex + i) / 48000.0)
            }
            sampleIndex += frames
            val outRight = outLeft.copyOf()
            bass.processStereoBuffer(outLeft, outRight, frames)
            volume.processStereoBuffer(outLeft, outRight, frames)
            protection.processStereoBuffer(outLeft, outRight, frames)
        }

        val hp1 = BiquadFilter().apply {
            configure(BiquadType.HIGH_PASS, 350.0, 48000.0, q = 0.7071)
        }
        val hp2 = BiquadFilter().apply {
            configure(BiquadType.HIGH_PASS, 350.0, 48000.0, q = 0.7071)
        }
        val hpOut = DoubleArray(frames) { i -> hp2.processLeft(hp1.processLeft(outLeft[i])) }
        val totalRms = rms(outLeft)
        val scratchRms = rms(hpOut)
        val peakOut = outLeft.maxOf { abs(it) }

        assertTrue("Output peak ($peakOut) must stay cleanly guarded <= 0.96", peakOut <= 0.96)
        assertTrue("Bass+Volume output RMS ($totalRms) must remain strong and full", totalRms >= 0.45)
        assertTrue("High-frequency scratch/fuzz ratio must be < 0.5%", scratchRms / totalRms < 0.005)
    }

    private fun rms(samples: DoubleArray): Double {
        var sum = 0.0
        for (i in samples.size / 2 until samples.size) sum += samples[i] * samples[i]
        return sqrt(sum / (samples.size - samples.size / 2))
    }
}
