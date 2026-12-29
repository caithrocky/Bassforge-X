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
        assertEquals(-(2.4f * boost01), inputGain, 0.001f)

        val bands = com.example.audio.BassEngine.computePreEqBands(boost01, centerHz)
        assertEquals(8, bands.size)
        assertEquals(68f, bands[0].cutoffHz, 0.01f)
        assertEquals(7.6f * boost01, bands[0].gainDb, 0.01f)
        assertEquals(106f, bands[1].cutoffHz, 0.01f)
        assertEquals(4.8f * boost01, bands[1].gainDb, 0.01f)
        assertEquals(155f, bands[2].cutoffHz, 0.01f)
        assertEquals(1.2f * boost01, bands[2].gainDb, 0.01f)
        assertEquals(320f, bands[3].cutoffHz, 0.01f)
        assertEquals(-1.4f * boost01, bands[3].gainDb, 0.01f)
        assertEquals(1250f, bands[4].cutoffHz, 0.01f)
        assertEquals(1.5f * boost01, bands[4].gainDb, 0.01f)
        assertEquals(3600f, bands[5].cutoffHz, 0.01f)
        assertEquals(1.8f * boost01, bands[5].gainDb, 0.01f)
        assertEquals(8400f, bands[6].cutoffHz, 0.01f)
        assertEquals(0.6f * boost01, bands[6].gainDb, 0.01f)
        assertEquals(20000f, bands[7].cutoffHz, 0.01f)
        assertEquals(1.1f * boost01, bands[7].gainDb, 0.01f)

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
        assertTrue("High boost + high volume inputGain ($highGain dB) must stay safely capped <= 2.4 dB", highGain <= 2.4f)
        assertTrue("No-bass high volume inputGain ($noBassHighVol dB) must stay safely capped <= 2.4 dB", noBassHighVol <= 2.4f)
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

        assertTrue("Ground Shaker sub anchor (${gsBands[0].cutoffHz} Hz) must sit deep <= 52 Hz", gsBands[0].cutoffHz <= 52f)
        assertTrue("Ground Shaker main sub gain (${gsBands[0].gainDb} dB) must exceed standard (${stdBands[0].gainDb} dB)", gsBands[0].gainDb > stdBands[0].gainDb)
        assertTrue("Ground Shaker sub (${gsBands[0].gainDb}) must beat upper bass (${gsBands[2].gainDb}) so tone stays deep not punchy", gsBands[0].gainDb > gsBands[2].gainDb + 6.0f)
        assertTrue("Ground Shaker 320Hz mud clearance (${gsBands[3].gainDb} dB) must be deeper than standard (${stdBands[3].gainDb} dB)", gsBands[3].gainDb < stdBands[3].gainDb)

        val gsInputGain = com.example.audio.BassEngine.computeInputGainDb(boost01, groundShakerMode = true)
        assertTrue("Ground Shaker input headroom ($gsInputGain dB) must stay negative without starving track loudness", gsInputGain in -4.5f..-2.5f)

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
    fun `bassBoost strength stays capped at 600 for clean distortion-free output`() {
        assertEquals(0.toShort(), com.example.audio.BassEngine.computeBassBoostStrength(0f))
        assertEquals(300.toShort(), com.example.audio.BassEngine.computeBassBoostStrength(0.5f))
        assertEquals(600.toShort(), com.example.audio.BassEngine.computeBassBoostStrength(1.0f))
        assertEquals(600.toShort(), com.example.audio.BassEngine.computeBassBoostStrength(1.5f))
    }

    @Test
    fun `groundShaker and deepBass curves anchor deeper while staying distortion-free`() {
        val deepBands = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 70f,
            groundShakerMode = false,
            deepBassMode = true
        )
        val gsBands = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 70f,
            groundShakerMode = true,
            deepBassMode = true
        )
        val gsFallbackSub = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 30f,
            bandMaxHz = 90f,
            boost01 = 1.0f,
            centerHz = 70f,
            groundShakerMode = true,
            deepBassMode = true
        )
        val gsFallbackVocal = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 300f,
            bandMaxHz = 450f,
            boost01 = 1.0f,
            centerHz = 70f,
            groundShakerMode = true,
            deepBassMode = true
        )

        val deepPost = com.example.audio.BassEngine.computePostEqBands(
            boost01 = 1.0f,
            groundShakerMode = false,
            deepBassMode = true
        )
        val gsPost = com.example.audio.BassEngine.computePostEqBands(
            boost01 = 1.0f,
            groundShakerMode = true,
            deepBassMode = true
        )
        assertTrue("Deep Bass anchor (${deepBands[0].cutoffHz} Hz) must sit deep <= 56 Hz", deepBands[0].cutoffHz <= 56f)
        assertTrue("Deep Bass combined sub Pre+Post lift (${deepBands[0].gainDb + deepPost[0].gainDb} dB) must be >= 14.5 dB", deepBands[0].gainDb + deepPost[0].gainDb >= 14.5f)
        assertTrue("Post-EQ must reinforce 52-84 Hz deep bass (${gsPost[1].gainDb} dB) instead of cutting it", gsPost[0].gainDb > 0f && gsPost[1].gainDb > 0f)
        assertTrue("Ground Shaker anchor (${gsBands[0].cutoffHz} Hz) must sit ultra-deep <= 52 Hz", gsBands[0].cutoffHz <= 52f)
        assertTrue("Ground Shaker sub lift (${gsBands[0].gainDb} dB) must exceed Deep Bass", gsBands[0].gainDb > deepBands[0].gainDb)
        assertTrue("Ground Shaker sub band ($gsFallbackSub dB) must be deep yet <= 15.0 dB", gsFallbackSub in 12.0f..15.0f)
        assertTrue("Ground Shaker vocal mud band ($gsFallbackVocal dB) must stay cleared < -0.5 dB", gsFallbackVocal < -0.5f)
        assertEquals(960.toShort(), com.example.audio.BassEngine.computeEffectiveBassBoostStrength(1.0f, deepBassMode = true))
        assertEquals(1000.toShort(), com.example.audio.BassEngine.computeEffectiveBassBoostStrength(1.0f, groundShakerMode = true))
        assertEquals(1000.toShort(), com.example.audio.BassEngine.computeEffectiveBassBoostStrength(1.0f, groundShakerMode = true, isBluetoothOutput = true))
        assertEquals(800.toShort(), com.example.audio.BassEngine.computeEffectiveBassBoostStrength(1.0f, groundShakerMode = true, isBluetoothOutput = true, dynamicsActive = true))
        assertEquals(0.toShort(), com.example.audio.BassEngine.computeEffectiveVirtualizerStrength(0f, deepBassMode = true))
        assertEquals(480.toShort(), com.example.audio.BassEngine.computeEffectiveVirtualizerStrength(1.0f, deepBassMode = true))
        assertEquals(540.toShort(), com.example.audio.BassEngine.computeEffectiveVirtualizerStrength(1.0f, deepBassMode = true, isBluetoothOutput = true))
        assertEquals(640.toShort(), com.example.audio.BassEngine.computeEffectiveVirtualizerStrength(1.0f, deepBassMode = true, isBluetoothOutput = true, wooferCoreEnabled = true))

        val midHarmonicLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 460f,
            bandMaxHz = 1800f,
            boost01 = 1.0f,
            vocalClarityEnabled = true
        )
        val presenceLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 1800f,
            bandMaxHz = 7000f,
            boost01 = 1.0f,
            vocalClarityEnabled = true
        )
        val mudTrim = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 240f,
            bandMaxHz = 340f,
            boost01 = 1.0f,
            vocalClarityEnabled = true
        )
        assertTrue("1kHz mid-harmonic voice band ($midHarmonicLift dB) must lift cleanly >= +2.0 dB", midHarmonicLift >= 2.0f)
        assertTrue("3500 Hz vocal band ($presenceLift dB) must lift cleanly >= +3.5 dB", presenceLift >= 3.5f)
        assertTrue("285 Hz mud band ($mudTrim dB) must trim cleanly <= -1.0 dB", mudTrim <= -1.0f)
        assertEquals(-0.8f, com.example.audio.BassEngine.DEFAULT_LIMITER_THRESHOLD_DB, 0.01f)
    }

    @Test
    fun `vocal clarity boosts 3kHz vocals over active bass without spiking in solo sections`() {
        val protection = SpeakerProtectionEngine().apply { configureSampleRate(48000) }
        val bass = BassDSPProcessor(protection).apply {
            configureSampleRate(48000)
            setSafeHighPassHz(26f, maxSafeGainDb = 23.0f)
            setProfile(BassProfile.DEEP_BASS)
            setIntensityPercent(90)
        }

        val frames = 4096
        var sampleIndex = 0L
        var lastVocalClear = DoubleArray(frames)
        // Drive rich sub-bass + vocal signal with vocal clarity ON
        bass.setSmartVocalClarity(true)
        repeat(6) {
            lastVocalClear = DoubleArray(frames) { i ->
                val t = (sampleIndex + i) / 48000.0
                0.28 * sin(2.0 * PI * 55.0 * t) + 0.12 * sin(2.0 * PI * 3050.0 * t)
            }
            val right = lastVocalClear.copyOf()
            bass.processStereoBuffer(lastVocalClear, right, frames)
            sampleIndex += frames
        }
        val clearHighFreqEnergy = highFreqRms(lastVocalClear, frames, 48000.0)

        // Compare against vocal clarity OFF under identical bass + vocal drive
        bass.resetFilterStates()
        bass.setSmartVocalClarity(false)
        sampleIndex = 0L
        var lastVocalMuted = DoubleArray(frames)
        repeat(6) {
            lastVocalMuted = DoubleArray(frames) { i ->
                val t = (sampleIndex + i) / 48000.0
                0.28 * sin(2.0 * PI * 55.0 * t) + 0.12 * sin(2.0 * PI * 3050.0 * t)
            }
            val right = lastVocalMuted.copyOf()
            bass.processStereoBuffer(lastVocalMuted, right, frames)
            sampleIndex += frames
        }
        val mutedHighFreqEnergy = highFreqRms(lastVocalMuted, frames, 48000.0)

        assertTrue(
            "Smart Vocal Clarity ON ($clearHighFreqEnergy) must project 3kHz vocals clearer than OFF ($mutedHighFreqEnergy) over heavy bass",
            clearHighFreqEnergy > mutedHighFreqEnergy * 1.2
        )
    }

    private fun highFreqRms(samples: DoubleArray, frames: Int, sampleRateHz: Double): Double {
        val hp = com.example.dsp.BiquadFilter().apply {
            configure(com.example.dsp.BiquadType.HIGH_PASS, 1600.0, sampleRateHz, 0.7071)
        }
        var sum = 0.0
        for (i in 0 until frames) {
            val y = hp.processLeft(samples[i])
            if (i >= frames / 2) sum += y * y
        }
        return sqrt(sum / (frames - frames / 2))
    }

    @Test
    fun `100 percent volume level delivers positive overall volume lift without overdrive clipping`() {
        val protection = SpeakerProtectionEngine().apply {
            configureSampleRate(48000)
            updateConfig(ProtectionConfig(limiterEnabled = true, limiterCeilingDb = -0.8f))
        }
        val bass = BassDSPProcessor(protection).apply {
            configureSampleRate(48000)
            setSafeHighPassHz(22f, maxSafeGainDb = 24f)
            setSmartBassAdaptation(false)
            setProfile(BassProfile.DEEP_BASS)
            setIntensityPercent(90)
        }
        val volume = com.example.dsp.VolumeEnhancementEngine(audioManager = null).apply {
            configureSampleRate(48000)
            applyProfileSettings(normalGainPercent = 100, enhancedGainDb = 5.0f, volumeBoosterPercent = 100)
            setDynamicLoudness(true)
            setAutoLevelBalance(false)
        }

        val frames = 8192
        val dry = DoubleArray(frames) { i ->
            0.14 * sin(2.0 * PI * 40.0 * i / 48000.0) + 0.08 * sin(2.0 * PI * 1000.0 * i / 48000.0)
        }
        val dryRms = rms(dry, frames)

        val deepL = dry.copyOf()
        val deepR = dry.copyOf()
        bass.setGroundShakerMode(false)
        bass.processStereoBuffer(deepL, deepR, frames)
        volume.processStereoBuffer(deepL, deepR, frames)
        protection.processStereoBuffer(deepL, deepR, frames)
        val deepRms = rms(deepL, frames)

        bass.resetFilterStates()
        volume.resetState()
        val gsL = dry.copyOf()
        val gsR = dry.copyOf()
        bass.setGroundShakerMode(true)
        bass.processStereoBuffer(gsL, gsR, frames)
        volume.processStereoBuffer(gsL, gsR, frames)
        protection.processStereoBuffer(gsL, gsR, frames)
        val gsRms = rms(gsL, frames)
        val gsPeak = gsL.maxOf { abs(it) }

        assertTrue("100% Deep Bass RMS ($deepRms) should lift cleanly above dry ($dryRms)", deepRms > dryRms * 1.8)
        assertTrue("100% Ground Shaker RMS ($gsRms) should exceed Deep Bass ($deepRms)", gsRms > deepRms)
        assertTrue("100% Volume engine gain (${volume.state.value.effectiveOutputHeadroomDb} dB) must be positive", volume.state.value.effectiveOutputHeadroomDb > 4.0f)
        assertTrue("Protection limiter keeps 100% peak ($gsPeak) distortion-free", gsPeak <= 0.96)
    }

    @Test
    fun `bluetooth speaker voicing delivers deep clean bass with vocal clarity and zero clipping headroom`() {
        val btDeepPre = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 40f,
            groundShakerMode = false,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        val btGsPre = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 30f,
            groundShakerMode = true,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        val btDeepPost = com.example.audio.BassEngine.computePostEqBands(
            boost01 = 1.0f,
            groundShakerMode = false,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        val btGsPost = com.example.audio.BassEngine.computePostEqBands(
            boost01 = 1.0f,
            groundShakerMode = true,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        assertEquals(8, btDeepPre.size)
        assertTrue("BT Deep Bass anchor (${btDeepPre[0].cutoffHz} Hz) sits deep 40..52 Hz", btDeepPre[0].cutoffHz in 40f..52f)
        assertTrue("BT Deep Bass rhythm body (${btDeepPre[1].cutoffHz} Hz) locks 72..86 Hz", btDeepPre[1].cutoffHz in 72f..86f)
        assertTrue("BT Deep Bass Pre+Post sub (${btDeepPre[0].gainDb + btDeepPost[0].gainDb} dB) delivers full Subwoofer Pro depth 17.5..21.5 dB", (btDeepPre[0].gainDb + btDeepPost[0].gainDb) in 17.5f..21.5f)
        assertTrue("BT Deep Bass anti-mud (${btDeepPre[3].gainDb} dB) scoops 320 Hz cleanly", btDeepPre[3].cutoffHz == 320f && btDeepPre[3].gainDb <= -2.2f)
        assertTrue("BT Deep Bass mid harmonic (${btDeepPre[4].gainDb + btDeepPost[4].gainDb} dB) opens >= +3.5 dB", (btDeepPre[4].gainDb + btDeepPost[4].gainDb) >= 3.5f)
        assertTrue("BT Deep Bass vocal clarity (${btDeepPre[5].gainDb + btDeepPost[5].gainDb} dB) opens >= +4.5 dB", (btDeepPre[5].gainDb + btDeepPost[5].gainDb) >= 4.5f)

        assertTrue("BT Ground Shaker anchor (${btGsPre[0].cutoffHz} Hz) sits ultra-deep 40..50 Hz", btGsPre[0].cutoffHz in 40f..50f)
        assertTrue("BT Ground Shaker Pre+Post sub (${btGsPre[0].gainDb + btGsPost[0].gainDb} dB) exceeds Deep Bass", (btGsPre[0].gainDb + btGsPost[0].gainDb) > (btDeepPre[0].gainDb + btDeepPost[0].gainDb))

        // Input headroom unlocks massive drive while keeping a cap <= 2.8 dB so BT doesn't hard-limit vocals
        val btInputHeadroom = com.example.audio.BassEngine.computeInputGainDb(
            boost01 = 1.0f,
            extraVolumeGainDb = 19.5f,
            groundShakerMode = true,
            isBluetoothOutput = true
        )
        assertTrue("BT input headroom ($btInputHeadroom dB) must stay capped <= 2.8 dB", btInputHeadroom <= 2.8f)

        // Fallback EQ anchors Band 0 deep >= 13.5 dB and keeps 5-band 120..460 Hz clean without mud overload
        val btBassBand = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 30f,
            bandMaxHz = 120f,
            boost01 = 1.0f,
            centerHz = 40f,
            groundShakerMode = true,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        val bt5BandMudControl = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 120f,
            bandMaxHz = 460f,
            boost01 = 1.0f,
            centerHz = 40f,
            groundShakerMode = true,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        val bt5BandVocalMudTrim = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 120f,
            bandMaxHz = 460f,
            boost01 = 1.0f,
            vocalClarityEnabled = true,
            isBluetoothOutput = true
        )
        val btMudBand = com.example.audio.BassEngine.computeFallbackBandGainDb(
            bandMinHz = 250f,
            bandMaxHz = 340f,
            boost01 = 1.0f,
            centerHz = 42f,
            deepBassMode = true,
            isBluetoothOutput = true
        )
        val btInstrumentLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 460f,
            bandMaxHz = 1800f,
            boost01 = 1.0f,
            vocalClarityEnabled = true,
            isBluetoothOutput = true
        )
        val btVocalLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 2000f,
            bandMaxHz = 5000f,
            boost01 = 1.0f,
            vocalClarityEnabled = true,
            isBluetoothOutput = true
        )
        val btAirLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(
            bandMinHz = 8000f,
            bandMaxHz = 16000f,
            boost01 = 1.0f,
            vocalClarityEnabled = true,
            isBluetoothOutput = true
        )
        assertTrue("BT sub-bass band ($btBassBand dB) must hit deep >= 13.5 dB", btBassBand >= 13.5f)
        assertTrue("BT 5-band 120..460 Hz (${bt5BandMudControl + bt5BandVocalMudTrim} dB) clears mud gently (-4.0..-1.5 dB) without hollowing warm vocals", (bt5BandMudControl + bt5BandVocalMudTrim) in -4.0f..-1.5f)
        assertTrue("BT narrow mud band (250..340 Hz, $btMudBand dB) scoops cleanly <= -1.4 dB", btMudBand <= -1.4f)
        assertTrue("BT mid-harmonic voice/instruments (460..1800 Hz, $btInstrumentLift dB) lift cleanly >= +3.2 dB", btInstrumentLift >= 3.2f)
        assertTrue("BT vocal clarity ($btVocalLift dB) projects strongly >= +5.0 dB", btVocalLift >= 5.0f)
        assertTrue("BT rhythm air ($btAirLift dB) lifts cleanly >= +3.5 dB", btAirLift >= 3.5f)

        // BassDSPProcessor Bluetooth speaker mode yields massive ultra-deep sub-bass & even heavier Ground Shaker
        val protection = SpeakerProtectionEngine().apply { configureSampleRate(48000) }
        val bass = BassDSPProcessor(protection).apply {
            configureSampleRate(48000)
            setBluetoothSpeakerMode(true)
            setSafeHighPassHz(22f, maxSafeGainDb = 26.0f)
            setProfile(BassProfile.DEEP_BASS)
            setIntensityPercent(100)
            setSmartVocalClarity(true)
        }
        val deepGainAt44Hz = bass.magnitudeDbAt(40.0)
        val deepGainAt55Hz = bass.magnitudeDbAt(55.0)
        val deepGainAt105Hz = bass.magnitudeDbAt(105.0)
        val deepGainAt20Hz = bass.magnitudeDbAt(20.0)
        assertTrue("BT Deep 40Hz sub bass (${deepGainAt44Hz} dB) must be massive >= 18.0 dB", deepGainAt44Hz >= 18.0)
        assertTrue("BT Deep 55Hz deep bass (${deepGainAt55Hz} dB) must be massive >= 18.0 dB", deepGainAt55Hz >= 18.0)
        assertTrue("BT Deep 105Hz rhythm body (${deepGainAt105Hz} dB) must stay punchy >= 7.0 dB", deepGainAt105Hz >= 7.0)
        assertTrue("BT sub-20Hz (${deepGainAt20Hz} dB) must remain rolled off relative to 40Hz (${deepGainAt44Hz} dB)", deepGainAt20Hz < deepGainAt44Hz - 2.5)

        bass.setGroundShakerMode(true)
        val gsGainAt38Hz = bass.magnitudeDbAt(38.0)
        assertTrue("BT Ground Shaker 38Hz (${gsGainAt38Hz} dB) must hit heavier than Deep 40Hz (${deepGainAt44Hz} dB)", gsGainAt38Hz > deepGainAt44Hz)
    }

    @Test
    fun wooferCoreThreeWayAcousticEngineDeliversWooferMidAndFarFieldVocals() {
        val woofer = com.example.dsp.WooferCoreProcessor().apply {
            configureSampleRate(48000)
            enabled = true
            bluetoothSpeakerMode = true
            groundShakerMode = false
            projectionPercent = 90
            bassIntensity01 = 1.0
        }
        val spec = woofer.computeCurveSpec()
        assertTrue("Ported woofer sub freq (${spec.portFreqHz} Hz) sits deep 38..50 Hz", spec.portFreqHz in 38.0..50.0)
        assertTrue("Ported woofer gain (${spec.portGainDb} dB) is strong >= 5.0 dB", spec.portGainDb >= 5.0)
        assertTrue("Chest kick gain (${spec.chestKickGainDb} dB) stays restrained <= 5.0 dB so sub depth dominates", spec.chestKickGainDb in 3.5..5.0)
        assertTrue("Crossover notch (${spec.crossoverNotchDb} dB) carves 265 Hz cleanly <= -3.5 dB", spec.crossoverNotchHz == 265.0 && spec.crossoverNotchDb <= -3.5)
        assertTrue("Mid body (${spec.midBodyGainDb} dB) lifts mid-harmonic voice >= 4.0 dB", spec.midBodyGainDb >= 4.0)
        assertTrue("Far-field vocal throw (${spec.vocalThrowGainDb} dB) projects strongly >= 5.5 dB", spec.vocalThrowGainDb >= 5.5)
        assertTrue("Open-air sheen (${spec.airSheenGainDb} dB) stays crisp >= 3.5 dB", spec.airSheenGainDb >= 3.5)

        // Heavy sub-only continuous blocks raise dynamic anti-masking pressure while staying bounded
        val frames = 2048
        var subL = DoubleArray(frames)
        var subR = DoubleArray(frames)
        var phase = 0L
        repeat(8) {
            subL = DoubleArray(frames) { i -> 0.55 * sin(2.0 * PI * 45.0 * (phase + i) / 48000.0) }
            subR = subL.copyOf()
            woofer.processStereoBuffer(subL, subR, frames)
            phase += frames
        }
        val subPressure = woofer.currentMaskingPressure()
        assertTrue("Heavy 45 Hz sub input must raise dynamic masking pressure ($subPressure > 0.5)", subPressure > 0.5)
        assertTrue("Processed woofer output must stay finite & bounded", subL.all { it.isFinite() && kotlin.math.abs(it) < 6.0 })

        // Harmonics check: pure 42 Hz input creates measurable 84/126 Hz woofer overtones
        woofer.resetState()
        var pureSubL = DoubleArray(frames)
        var pureSubR = DoubleArray(frames)
        phase = 0L
        repeat(4) {
            pureSubL = DoubleArray(frames) { i -> 0.4 * sin(2.0 * PI * 42.0 * (phase + i) / 48000.0) }
            pureSubR = pureSubL.copyOf()
            woofer.processStereoBuffer(pureSubL, pureSubR, frames)
            phase += frames
        }
        val h2Proj = (frames / 2 until frames).sumOf { i -> pureSubL[i] * sin(2.0 * PI * 84.0 * i / 48000.0) } / (frames / 2)
        val h2Cos = (frames / 2 until frames).sumOf { i -> pureSubL[i] * kotlin.math.cos(2.0 * PI * 84.0 * i / 48000.0) } / (frames / 2)
        val h2Mag = sqrt(h2Proj * h2Proj + h2Cos * h2Cos)
        assertTrue("Virtual ported enclosure must synthesize audible 2nd harmonic at 84 Hz (mag=$h2Mag)", h2Mag > 0.002)

        // Verify DynamicsProcessing 4-band MBC specs have strictly ascending cutoffs and positive mid/vocal throw
        val mbc = com.example.audio.BassEngine.computeWooferMbcBands(
            boost01 = 1.0f,
            projectionPercent = 90,
            groundShakerMode = true,
            isBluetoothOutput = true
        )
        assertEquals("MBC must expose exactly 4 bands", 4, mbc.size)
        for (i in 1 until mbc.size) {
            assertTrue("MBC cutoffs must strictly ascend", mbc[i].cutoffHz > mbc[i - 1].cutoffHz)
        }
        assertTrue("MBC Band 0 sub sustain <= 90 Hz and >= +5 dB", mbc[0].cutoffHz <= 90f && mbc[0].postGainDb >= 5.0f)
        assertTrue("MBC Band 1 crossover pocket gentle negative", mbc[1].postGainDb < 0f && mbc[1].postGainDb >= -2.0f)
        assertTrue("MBC Band 2 mid-harmonic voice >= +4 dB", mbc[2].postGainDb >= 4.0f)
        assertTrue("MBC Band 3 vocal throw >= +4.8 dB", mbc[3].postGainDb >= 4.8f)

        // Verify BassEngine WooferCore 8-band Pre-EQ, Post-EQ, & 5-band Equalizer mid-harmonic + vocal lifts beat standard mode
        val wooferPre = com.example.audio.BassEngine.computePreEqBands(
            boost01 = 1.0f,
            centerHz = 40f,
            groundShakerMode = true,
            deepBassMode = true,
            isBluetoothOutput = true,
            wooferCoreEnabled = true
        )
        val wooferPost = com.example.audio.BassEngine.computePostEqBands(
            boost01 = 1.0f,
            groundShakerMode = true,
            deepBassMode = true,
            isBluetoothOutput = true,
            wooferCoreEnabled = true,
            wooferProjectionPercent = 90
        )
        assertEquals(8, wooferPre.size)
        assertEquals(8, wooferPost.size)
        assertTrue("WooferCore GS Pre-EQ sub sits ultra-deep <= 50 Hz", wooferPre[0].cutoffHz <= 50f)
        assertTrue("WooferCore GS Pre-EQ sub >= 14 dB and stronger than upper bass", wooferPre[0].gainDb >= 14.0f && wooferPre[0].gainDb > wooferPre[2].gainDb + 10f)
        assertTrue("WooferCore GS Pre-EQ 320 Hz crossover mud cut <= -2.8 dB", wooferPre[3].cutoffHz == 320f && wooferPre[3].gainDb <= -2.8f)
        assertTrue("WooferCore Post-EQ sub+lowBass positive and 1250/3800Hz mid/vocal positive", wooferPost[0].gainDb >= 5.0f && wooferPost[1].gainDb >= 3.0f && wooferPost[4].gainDb >= 3.0f && wooferPost[5].gainDb >= 4.0f)

        val stdMidLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(460f, 1800f, 1.0f, true, isBluetoothOutput = true, wooferCoreEnabled = false)
        val wooferMidLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(460f, 1800f, 1.0f, true, isBluetoothOutput = true, wooferCoreEnabled = true, wooferProjectionPercent = 90)
        val wooferVocalLift = com.example.audio.BassEngine.computeFallbackVocalLiftDb(1800f, 7000f, 1.0f, true, isBluetoothOutput = true, wooferCoreEnabled = true, wooferProjectionPercent = 90)
        assertTrue("WooferCore mid body ($wooferMidLift dB) must exceed standard ($stdMidLift dB)", wooferMidLift > stdMidLift + 1.5f)
        assertTrue("WooferCore vocal throw ($wooferVocalLift dB) must project >= +6.0 dB", wooferVocalLift >= 6.0f)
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
