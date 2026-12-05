package com.example

import com.example.domain.model.BassProfile
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.ProtectionConfig
import com.example.dsp.BassDSPProcessor
import com.example.dsp.EqualizerProcessor
import com.example.dsp.SpeakerProtectionEngine
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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
    fun `ultra deep delivers strong low-end gain and volume enhancement never attenuates normal music`() {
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

        // Verify volume enhancement lifts 0.22 amplitude music and protection guards ceiling
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val volume = com.example.dsp.VolumeEnhancementEngine(ctx)
        volume.setEnhancedGainDb(12.0f)
        volume.setAutoLevelBalance(true)
        volume.setDynamicLoudness(true)

        val vLeft = DoubleArray(frames) { i -> 0.22 * sin(2.0 * PI * 440.0 * i / 48000.0) }
        val vRight = vLeft.copyOf()
        val vDryRms = rms(vLeft, frames)
        // Warm up smoothing over 4 buffers
        repeat(4) {
            val l = vLeft.copyOf()
            val r = vRight.copyOf()
            volume.processStereoBuffer(l, r, frames)
            if (it == 3) {
                val outRms = rms(l, frames)
                assertTrue("Volume +12dB ($outRms) must boost significantly over dry ($vDryRms)", outRms > vDryRms * 2.5)
                protection.processStereoBuffer(l, r, frames)
                val peakOut = l.maxOf { abs(it) }
                assertTrue("Speaker protection must still clamp output peak ($peakOut) <= 0.99", peakOut <= 0.99)
            }
        }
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
