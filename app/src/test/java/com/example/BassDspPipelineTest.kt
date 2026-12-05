package com.example

import com.example.domain.model.BassProfile
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.ProtectionConfig
import com.example.dsp.BassDSPProcessor
import com.example.dsp.EqualizerProcessor
import com.example.dsp.SpeakerProtectionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class BassDspPipelineTest {

    @Test
    fun `default bass profile is DEEP_BASS enabled and equalizer starts OFF`() {
        val protection = SpeakerProtectionEngine()
        val bass = BassDSPProcessor(protection)
        val eq = EqualizerProcessor()

        assertTrue(bass.state.value.isEnabled)
        assertEquals(BassProfile.DEEP_BASS, bass.state.value.activeProfile)
        assertFalse(eq.state.value.isEnabled)
    }

    @Test
    fun `bass profiles measurably alter processed audio output`() {
        val protection = SpeakerProtectionEngine()
        val bass = BassDSPProcessor(protection)
        bass.configureSampleRate(48000)
        bass.setSafeHighPassHz(30f, maxSafeGainDb = 11f)
        bass.setSmartBassAdaptation(false)

        val frames = 4096
        val dryRms = rmsOf60HzSine(frames)

        bass.setProfile(BassProfile.DEEP_BASS)
        bass.setIntensityPercent(85)
        val deepLeft = generate60HzSine(frames, 0.25)
        val deepRight = deepLeft.copyOf()
        bass.processStereoBuffer(deepLeft, deepRight, frames)
        val deepRms = rms(deepLeft, frames)

        bass.resetFilterStates()
        bass.setProfile(BassProfile.BALANCED_BASS)
        bass.setIntensityPercent(40)
        val balLeft = generate60HzSine(frames, 0.25)
        val balRight = balLeft.copyOf()
        bass.processStereoBuffer(balLeft, balRight, frames)
        val balRms = rms(balLeft, frames)

        assertTrue("Deep Bass at 85% ($deepRms) should exceed dry ($dryRms)", deepRms > dryRms * 1.2)
        assertTrue("Deep Bass ($deepRms) should exceed Balanced Bass 40% ($balRms)", deepRms > balRms * 1.1)
    }

    @Test
    fun `speaker protection prevents clipping on hot overloaded signal`() {
        val protection = SpeakerProtectionEngine()
        protection.configureSampleRate(48000)
        protection.updateConfig(ProtectionConfig(limiterEnabled = true, limiterCeilingDb = -0.8f))

        val frames = 2048
        val left = DoubleArray(frames) { i -> 2.4 * sin(2.0 * PI * 75.0 * i / 48000.0) }
        val right = left.copyOf()

        protection.processStereoBuffer(left, right, frames)
        val peakOut = left.maxOf { abs(it) }
        val telemetry = protection.telemetry.value

        assertTrue("Output peak ($peakOut) must be guarded below 1.0", peakOut <= 0.95)
        assertTrue("Limiter must engage", telemetry.isLimiting)
        assertTrue("Gain reduction must be negative dB", telemetry.gainReductionDb < -1.0f)
    }

    @Test
    fun `equalizer conflict guard compensates low band boost when bass engine active`() {
        val eq = EqualizerProcessor()
        eq.notifyBassEngineActive(true)
        eq.setEnabled(true)
        eq.setBandMode(EqBandMode.TEN_BAND)
        eq.selectPreset(EqPreset.EDM) // boosts 31Hz +5dB and 62Hz +4.5dB

        val state = eq.state.value
        assertTrue(state.isEnabled)
        assertTrue(state.conflictGuardActive)
        assertTrue(state.conflictCompensationDb < 0f)
    }

    @Test
    fun `ultra deep delivers strong low-end gain`() {
        val protection = SpeakerProtectionEngine()
        protection.configureSampleRate(48000)
        val bass = BassDSPProcessor(protection)
        bass.configureSampleRate(48000)
        bass.setSafeHighPassHz(30f, maxSafeGainDb = 16f)
        bass.setProfile(BassProfile.ULTRA_DEEP)
        bass.setIntensityPercent(100)

        val frames = 4096
        val dry = generate60HzSine(frames, 0.25)
        val dryRms = rms(dry, frames)
        val left = dry.copyOf()
        val right = dry.copyOf()
        bass.processStereoBuffer(left, right, frames)
        val bassRms = rms(left, frames)

        assertTrue("Ultra Deep at 100% ($bassRms) should boost 60Hz dramatically over dry ($dryRms)", bassRms > dryRms * 2.2)


    }

    @Test
    fun `max deep bass and high volume produce silky smooth sub bass without scratch distortion`() {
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
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val volume = com.example.dsp.VolumeEnhancementEngine(ctx).apply {
            configureSampleRate(48000)
            setEnhancedGainDb(14.0f)
            setDynamicLoudness(true)
            setAutoLevelBalance(true)
            setCompressionAmount(0.85f)
        }

        val frames = 4096
        var outLeft = DoubleArray(frames)
        var outRight = DoubleArray(frames)
        var sampleIndex = 0L

        // Run 6 continuous-phase buffers so all smoothers & lookahead settle completely
        repeat(6) {
            outLeft = DoubleArray(frames) { i ->
                0.25 * sin(2.0 * PI * 60.0 * (sampleIndex + i) / 48000.0)
            }
            sampleIndex += frames
            outRight = outLeft.copyOf()
            bass.processStereoBuffer(outLeft, outRight, frames)
            volume.processStereoBuffer(outLeft, outRight, frames)
            protection.processStereoBuffer(outLeft, outRight, frames)
        }

        // Measure >350Hz scratch/buzz energy via 4th-order (cascaded 2x Butterworth) 350Hz HPF
        val hp1 = com.example.dsp.BiquadFilter().apply {
            configure(com.example.dsp.BiquadType.HIGH_PASS, 350.0, 48000.0, q = 0.7071)
        }
        val hp2 = com.example.dsp.BiquadFilter().apply {
            configure(com.example.dsp.BiquadType.HIGH_PASS, 350.0, 48000.0, q = 0.7071)
        }
        val hpOut = DoubleArray(frames) { i -> hp2.processLeft(hp1.processLeft(outLeft[i])) }

        val totalRms = rms(outLeft, frames)
        val scratchRms = rms(hpOut, frames)
        val peakOut = outLeft.maxOf { abs(it) }

        assertTrue("Output peak ($peakOut) must stay cleanly guarded <= 0.96", peakOut <= 0.96)
        assertTrue("Bass+Volume output RMS ($totalRms) must remain strong and full", totalRms >= 0.45)
        assertTrue(
            "High-frequency scratch/fuzz ratio (${scratchRms / totalRms}) must be < 0.5%",
            scratchRms / totalRms < 0.005
        )
    }

    private fun generate60HzSine(frames: Int, amp: Double): DoubleArray {
        return DoubleArray(frames) { i -> amp * sin(2.0 * PI * 60.0 * i / 48000.0) }
    }

    private fun rmsOf60HzSine(frames: Int): Double {
        val arr = generate60HzSine(frames, 0.25)
        return rms(arr, frames)
    }

    private fun rms(samples: DoubleArray, frames: Int): Double {
        var sum = 0.0
        for (i in frames / 2 until frames) {
            sum += samples[i] * samples[i]
        }
        return sqrt(sum / (frames - frames / 2))
    }
}
