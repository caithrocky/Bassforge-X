package com.example

import com.example.domain.model.BassProfile
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.ProtectionTelemetry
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

    @Test
    fun `bassEngine headroom preEq limiter and bassBoost formulas match spec exactly`() {
        val boost01 = 0.8f
        val centerHz = 70f

        val inputGain = com.example.audio.BassEngine.computeInputGainDb(boost01)
        assertEquals(-(9f * boost01 * 0.6f), inputGain, 0.001f)

        val bands = com.example.audio.BassEngine.computePreEqBands(boost01, centerHz)
        assertEquals(4, bands.size)
        assertEquals(70f, bands[0].cutoffHz, 0.01f)
        assertEquals(9f * boost01, bands[0].gainDb, 0.01f)
        assertEquals(70f * 2.2f, bands[1].cutoffHz, 0.01f)
        assertEquals(4.5f * boost01, bands[1].gainDb, 0.01f)
        assertEquals(350f, bands[2].cutoffHz, 0.01f)
        assertEquals(-1.5f * boost01, bands[2].gainDb, 0.01f)
        assertEquals(20000f, bands[3].cutoffHz, 0.01f)
        assertEquals(0f, bands[3].gainDb, 0.01f)

        val bbMax = com.example.audio.BassEngine.computeBassBoostStrength(1.0f)
        assertEquals(600.toShort(), bbMax)
        val bbMid = com.example.audio.BassEngine.computeBassBoostStrength(0.5f)
        assertEquals(300.toShort(), bbMid)
    }

    @Test
    fun `bassEngine fallback Equalizer maps by frequency range without hardcoded band indexes`() {
        val bassGain = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 30f,
            bandMaxHz = 120f,
            boost01 = 1.0f,
            centerHz = 70f
        )
        val vocalClearGain = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 300f,
            bandMaxHz = 450f,
            boost01 = 1.0f,
            centerHz = 70f
        )
        assertTrue("Low band covering 70 Hz must receive positive boost ($bassGain)", bassGain > 6.0f)
        assertTrue("350 Hz vocal band must receive negative mud clearance ($vocalClearGain)", vocalClearGain < -0.5f)
        assertEquals(9, com.example.domain.model.BassFrequencyBand.entries.size)
    }

    @Test
    fun `bassEngine headroom caps combined boost and extra volume safely for Bluetooth A2DP`() {
        val highGain = com.example.audio.BassEngine.computeInputGainDb(boost01 = 1.0f, extraVolumeGainDb = 10.5f)
        val noBassHighVol = com.example.audio.BassEngine.computeInputGainDb(boost01 = 0f, extraVolumeGainDb = 10.5f)
        assertTrue("High boost + high volume inputGain ($highGain dB) must stay safely capped <= 3.8 dB", highGain <= 3.8f)
        assertTrue("No-bass high volume inputGain ($noBassHighVol dB) must stay safely capped <= 3.8 dB", noBassHighVol <= 3.8f)
    }

    @Test
    fun `speakerExcursionPhysics reacts to live bass vocals volume and before-after tune`() {
        val activeFrame = com.example.domain.model.VisualizerFrame(
            bassLevel = 0.65f,
            midLevel = 0.45f,
            trebleLevel = 0.25f,
            outputLevelDb = -5f,
            isSignalActive = true,
            source = com.example.domain.model.VisualizerSource.SYSTEM_VISUALIZER
        )
        val lowVol = com.example.domain.model.VolumeEngineState(
            systemVolumeCurrent = 4,
            systemVolumeMax = 15,
            enhancedGainDb = 0f,
            volumeBoosterPercent = 40
        )
        val highVol = com.example.domain.model.VolumeEngineState(
            systemVolumeCurrent = 15,
            systemVolumeMax = 15,
            enhancedGainDb = 16f,
            volumeBoosterPercent = 180
        )
        val bassOn = com.example.domain.model.BassEngineState(isEnabled = true, intensityPercent = 85)
        val bassOff = com.example.domain.model.BassEngineState(isEnabled = false, intensityPercent = 85)

        val snapLow = com.example.ui.screens.SpeakerExcursionPhysics.compute(
            bassState = bassOn,
            volumeState = lowVol,
            protectionTelemetry = ProtectionTelemetry(),
            visualizerFrame = activeFrame,
            calibrationState = com.example.dsp.CalibrationState()
        )
        val snapHigh = com.example.ui.screens.SpeakerExcursionPhysics.compute(
            bassState = bassOn,
            volumeState = highVol,
            protectionTelemetry = ProtectionTelemetry(),
            visualizerFrame = activeFrame,
            calibrationState = com.example.dsp.CalibrationState()
        )
        val snapOff = com.example.ui.screens.SpeakerExcursionPhysics.compute(
            bassState = bassOff,
            volumeState = highVol,
            protectionTelemetry = ProtectionTelemetry(),
            visualizerFrame = activeFrame,
            calibrationState = com.example.dsp.CalibrationState()
        )
        val snapIdle = com.example.ui.screens.SpeakerExcursionPhysics.compute(
            bassState = bassOn,
            volumeState = highVol,
            protectionTelemetry = ProtectionTelemetry(),
            visualizerFrame = com.example.domain.model.VisualizerFrame(),
            calibrationState = com.example.dsp.CalibrationState()
        )

        assertTrue("After Bass Tune must exceed Before Tune", snapHigh.afterWooferMm > snapHigh.beforeWooferMm)
        assertTrue("Vocal driver must move with live vocals", snapHigh.afterVocalMm > 0f)
        assertTrue("Higher volume must increase speaker excursion", snapHigh.afterWooferMm > snapLow.afterWooferMm)
        assertEquals("Bypassed mode must leave Before == After", snapOff.beforeWooferMm, snapOff.afterWooferMm, 0.001f)
        assertEquals("Idle signal must rest at 0.0 mm", 0f, snapIdle.afterWooferMm, 0.001f)
    }

    @Test
    fun `groundShakerMode delivers deeper sub-bass anchor and stronger 350Hz vocal clearance smoothly`() {
        val boost01 = 1.0f
        val stdBands = com.example.audio.BassEngine.computePreEqBands(boost01, 100f, groundShakerMode = false)
        val gsBands = com.example.audio.BassEngine.computePreEqBands(boost01, 100f, groundShakerMode = true)

        assertTrue("Ground Shaker sub anchor (${gsBands[0].cutoffHz} Hz) must sit deep <= 48 Hz", gsBands[0].cutoffHz <= 48f)
        assertTrue("Ground Shaker main sub gain (${gsBands[0].gainDb} dB) must exceed standard (${stdBands[0].gainDb} dB)", gsBands[0].gainDb > stdBands[0].gainDb)
        assertTrue("Ground Shaker 350Hz vocal clearance (${gsBands[2].gainDb} dB) must be deeper than standard (${stdBands[2].gainDb} dB)", gsBands[2].gainDb < stdBands[2].gainDb)

        val gsInputGain = com.example.audio.BassEngine.computeInputGainDb(boost01, groundShakerMode = true)
        assertTrue("Ground Shaker input headroom ($gsInputGain dB) must stay negative to prevent Bluetooth clipping", gsInputGain < -6.0f)

        val protection = SpeakerProtectionEngine().apply { configureSampleRate(48000) }
        val bass = BassDSPProcessor(protection).apply {
            configureSampleRate(48000)
            setSafeHighPassHz(28f, maxSafeGainDb = 22.5f)
            setProfile(BassProfile.DEEP_BASS)
            setIntensityPercent(85)
        }
        val frames = 4096
        val dry = DoubleArray(frames) { i -> 0.16 * sin(2.0 * PI * 48.0 * i / 48000.0) }
        val stdBuf = dry.copyOf()
        bass.processStereoBuffer(stdBuf, stdBuf.copyOf(), frames)
        val stdRms = rms(stdBuf, frames)

        bass.resetFilterStates()
        bass.setGroundShakerMode(true)
        val gsBuf = dry.copyOf()
        bass.processStereoBuffer(gsBuf, gsBuf.copyOf(), frames)
        val gsRms = rms(gsBuf, frames)

        assertTrue("Ground Shaker 48Hz sub-bass output ($gsRms) must exceed standard mode ($stdRms)", gsRms > stdRms * 1.08)
    }

    @Test
    fun `bassEngine never attaches DynamicsProcessing to global session 0`() {
        val engine = com.example.audio.BassEngine()
        engine.updateConfiguration(
            enabled = true,
            boost01 = 0.8f,
            centerHz = 70f,
            immediate = true
        )
        val telemetry = engine.telemetry.value
        assertFalse(
            "DynamicsProcessing must never attach to global session 0 to avoid muting AudioFlinger output",
            telemetry.usingDynamicsProcessing
        )
        engine.disableAndReleaseAll()
        assertFalse(engine.telemetry.value.isActive)
        assertTrue(engine.telemetry.value.attachedSessions.isEmpty())
    }

    @Test
    fun `effectiveBassBoostStrength pushes groundShaker and deepBass far higher while respecting caps`() {
        val standardMax = com.example.audio.BassEngine.computeEffectiveBassBoostStrength(1.0f)
        val deepMax = com.example.audio.BassEngine.computeEffectiveBassBoostStrength(
            boost01 = 1.0f,
            deepProfileBoost = true
        )
        val gsWiredMax = com.example.audio.BassEngine.computeEffectiveBassBoostStrength(
            boost01 = 1.0f,
            groundShakerMode = true,
            isBluetoothOutput = false
        )
        val gsBtBoostMax = com.example.audio.BassEngine.computeEffectiveBassBoostStrength(
            boost01 = 1.0f,
            groundShakerMode = true,
            volumeBoosterPercent = 200,
            isBluetoothOutput = true
        )

        assertEquals(650.toShort(), standardMax)
        assertEquals(900.toShort(), deepMax)
        assertEquals(1000.toShort(), gsWiredMax)
        assertEquals(950.toShort(), gsBtBoostMax)
    }

    @Test
    fun `loudnessTargetGainMb gives unmistakable volume booster lift and enforces hardware caps`() {
        val at100 = com.example.audio.BassEngine.computeLoudnessTargetGainMb(
            volumeBoosterPercent = 100,
            enhancedGainDb = 0f,
            boost01 = 0.8f
        )
        val at150 = com.example.audio.BassEngine.computeLoudnessTargetGainMb(
            volumeBoosterPercent = 150,
            enhancedGainDb = 0f,
            boost01 = 0.8f
        )
        val at200 = com.example.audio.BassEngine.computeLoudnessTargetGainMb(
            volumeBoosterPercent = 200,
            enhancedGainDb = 0f,
            boost01 = 0.8f
        )
        val btCap = com.example.audio.BassEngine.computeLoudnessTargetGainMb(
            volumeBoosterPercent = 200,
            enhancedGainDb = 12f,
            boost01 = 1.0f,
            groundShakerMode = true,
            isBluetoothOutput = true
        )
        val wiredCap = com.example.audio.BassEngine.computeLoudnessTargetGainMb(
            volumeBoosterPercent = 200,
            enhancedGainDb = 12f,
            boost01 = 1.0f,
            groundShakerMode = true,
            isBluetoothOutput = false
        )

        assertEquals(0, at100)
        assertEquals(750, at150)
        assertEquals(1500, at200)
        assertEquals(com.example.audio.BassEngine.MAX_BT_LOUDNESS_GAIN_MB, btCap)
        assertEquals(com.example.audio.BassEngine.MAX_LOUDNESS_GAIN_MB, wiredCap)
    }

    @Test
    fun `groundShaker and deepBass hardware curves anchor deeper with stronger sub lift and vocal clearance`() {
        val deepBands = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 100f,
            deepProfileBoost = true
        )
        val gsBands = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 100f,
            groundShakerMode = true
        )
        val gsFallbackSub = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 30f,
            bandMaxHz = 90f,
            boost01 = 1.0f,
            centerHz = 70f,
            groundShakerMode = true
        )
        val gsFallbackVocal = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 300f,
            bandMaxHz = 450f,
            boost01 = 1.0f,
            centerHz = 70f,
            groundShakerMode = true
        )

        assertTrue("Deep Bass anchor (${deepBands[0].cutoffHz} Hz) must sit <= 54 Hz", deepBands[0].cutoffHz <= 54f)
        assertTrue("Deep Bass main gain (${deepBands[0].gainDb} dB) must be >= 13.5 dB", deepBands[0].gainDb >= 13.5f)
        assertTrue("Ground Shaker anchor (${gsBands[0].cutoffHz} Hz) must sit <= 42 Hz", gsBands[0].cutoffHz <= 42f)
        assertTrue("Ground Shaker main gain (${gsBands[0].gainDb} dB) must exceed Deep Bass", gsBands[0].gainDb > deepBands[0].gainDb)
        assertTrue("Ground Shaker fallback sub band ($gsFallbackSub dB) must drive >= 14.5 dB", gsFallbackSub >= 14.5f)
        assertTrue("Ground Shaker fallback vocal band ($gsFallbackVocal dB) must stay deeply cleared < -2.0 dB", gsFallbackVocal < -2.0f)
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
