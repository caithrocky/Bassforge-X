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
    fun `vocals do not rise above dry level when bass section drops down`() {
        val protection = SpeakerProtectionEngine()
        protection.configureSampleRate(48000)
        val bass = BassDSPProcessor(protection)
        bass.configureSampleRate(48000)
        bass.setProfile(BassProfile.DEEP_BASS)
        bass.setIntensityPercent(90)
        bass.setSmartVocalClarity(true)

        val frames = 4096
        val drySample = DoubleArray(frames) { i -> 0.25 * sin(2.0 * PI * 3050.0 * i / 48000.0) }
        val dryRms = rms(drySample, frames)

        var sampleIndex = 0L
        var lastLeft = DoubleArray(frames)
        repeat(4) {
            lastLeft = DoubleArray(frames) { i ->
                0.25 * sin(2.0 * PI * 3050.0 * (sampleIndex + i) / 48000.0)
            }
            val right = lastLeft.copyOf()
            bass.processStereoBuffer(lastLeft, right, frames)
            sampleIndex += frames
        }
        val outRms = rms(lastLeft, frames)

        assertTrue(
            "Vocal presence ($outRms) should stay tucked at or below dry ($dryRms) when bass is down",
            outRms <= dryRms * 0.95
        )
    }

    @Test
    fun `volume booster 200 percent boosts both loudness and active bass above 100 percent`() {
        val protection = SpeakerProtectionEngine()
        protection.configureSampleRate(48000)
        val bass = BassDSPProcessor(protection)
        bass.configureSampleRate(48000)
        bass.setProfile(BassProfile.DEEP_BASS)
        bass.setIntensityPercent(90)

        val volume = com.example.dsp.VolumeEnhancementEngine(audioManager = null)
        volume.configureSampleRate(48000)

        val frames = 4096
        bass.setVolumeBoosterPercent(100)
        volume.setVolumeBoosterPercent(100)
        val baseLeft = DoubleArray(frames) { i -> 0.08 * sin(2.0 * PI * 60.0 * i / 48000.0) }
        val baseRight = baseLeft.copyOf()
        bass.processStereoBuffer(baseLeft, baseRight, frames)
        volume.processStereoBuffer(baseLeft, baseRight, frames)
        val rmsAt100 = rms(baseLeft, frames)

        bass.resetFilterStates()
        volume.resetState()
        bass.setVolumeBoosterPercent(200)
        volume.setVolumeBoosterPercent(200)
        val boostLeft = DoubleArray(frames) { i -> 0.08 * sin(2.0 * PI * 60.0 * i / 48000.0) }
        val boostRight = boostLeft.copyOf()
        bass.processStereoBuffer(boostLeft, boostRight, frames)
        volume.processStereoBuffer(boostLeft, boostRight, frames)
        val rmsAt200 = rms(boostLeft, frames)

        assertTrue("200% Volume Booster ($rmsAt200) must exceed 100% ($rmsAt100)", rmsAt200 > rmsAt100 * 1.5)
    }

    @Test
    fun `speaker protection external telemetry reports limiting and bass load under heavy boost`() {
        val protection = SpeakerProtectionEngine()
        protection.updateConfig(ProtectionConfig(limiterEnabled = true, limiterCeilingDb = -1.2f, bassEnergyLimitRatio = 0.72f))

        protection.updateExternalTelemetry(
            bassEnergyLoad = 0.86f,
            outputLevelDb = -1.5f,
            appliedBoostDb = 11.0f,
            isSignalActive = true,
            isLimitingHal = true
        )

        val t = protection.telemetry.value
        assertTrue("External limiting should activate", t.isLimiting)
        assertTrue("Gain reduction should be negative dB", t.gainReductionDb < -2.0f)
        assertEquals(0.86f, t.bassEnergyLoad, 0.001f)
    }

    @Test
    fun `tapping off zeroes speaker protection telemetry and marks bypassed`() {
        val protection = SpeakerProtectionEngine()
        protection.updateExternalTelemetry(
            bassEnergyLoad = 0.8f,
            outputLevelDb = -1f,
            appliedBoostDb = 12f,
            isSignalActive = true,
            isLimitingHal = true,
            engineEnabled = false
        )
        assertEquals(0f, protection.telemetry.value.gainReductionDb, 0.001f)
        assertEquals(0f, protection.telemetry.value.bassEnergyLoad, 0.001f)
        assertFalse(protection.telemetry.value.isLimiting)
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
