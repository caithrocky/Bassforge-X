package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.BassForgeDatabase
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.BassProfile
import com.example.domain.model.OutputDeviceType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BassForgeIntegrationTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `home screen renders BASSFORGE X and navigates tabs cleanly`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("BASSFORGE X").assertIsDisplayed()
        composeTestRule.onNodeWithTag("main_bass_power_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_ground_shaker_chip").performScrollTo().assertIsDisplayed()

        // Navigate to Equalizer and verify OFF default
        composeTestRule.onNodeWithTag("nav_equalizer").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("GRAPHIC EQUALIZER").assertIsDisplayed()
        composeTestRule.onNodeWithTag("equalizer_master_switch").assertIsDisplayed()

        // Navigate to Bass Engine
        composeTestRule.onNodeWithTag("nav_bass_engine").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("DEEP BASS ENGINE").assertIsDisplayed()

        // Navigate to Speaker excursion monitor
        composeTestRule.onNodeWithTag("nav_speaker").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("speaker_screen_title").assertIsDisplayed()
        composeTestRule.onNodeWithTag("speaker_mode_compare").assertIsDisplayed()
        composeTestRule.onNodeWithTag("speaker_mode_after").assertIsDisplayed()
        composeTestRule.onNodeWithTag("speaker_mode_before").assertIsDisplayed()
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("speaker_ground_shaker_toggle").performScrollTo().assertIsDisplayed()

        // Navigate to Devices (regression check for unique LazyColumn keys)
        composeTestRule.onNodeWithTag("nav_devices").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("BLUETOOTH & AUDIO ROUTING").assertIsDisplayed()

        // Navigate to Settings
        composeTestRule.onNodeWithTag("nav_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("PERMISSIONS & ANDROID ACCESS").assertIsDisplayed()
    }

    @Test
    fun `persistent notification stays ongoing with single on-off action button`() {
        val service = org.robolectric.Robolectric.buildService(com.example.service.BassForgeAudioService::class.java)
            .create()
            .get()

        val activeNotification = service.buildNotification(
            title = "BASSFORGE X • ON",
            subtitle = "Deep Bass • Phone Speaker",
            bassEnabled = true
        )
        assertEquals(1, activeNotification.actions.size)
        assertEquals("OFF", activeNotification.actions[0].title.toString())
        assertEquals(
            android.app.Notification.FLAG_ONGOING_EVENT,
            activeNotification.flags and android.app.Notification.FLAG_ONGOING_EVENT
        )

        val inactiveNotification = service.buildNotification(
            title = "BASSFORGE X • OFF",
            subtitle = "Enhancement deactivated",
            bassEnabled = false
        )
        assertEquals(1, inactiveNotification.actions.size)
        assertEquals("ON", inactiveNotification.actions[0].title.toString())
    }

    @Test
    fun `speaker profile manager persists separate configs for C15 bluetooth speaker and phone speaker`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = BassForgeDatabase.getInstance(context)
        val manager = com.example.data.SpeakerProfileManager(db.speakerProfileDao())

        val c15 = AudioDeviceSnapshot(
            deviceKey = "bt_c15",
            deviceName = "C15",
            deviceType = OutputDeviceType.BLUETOOTH_SPEAKER,
            isBluetooth = true
        )
        val phone = AudioDeviceSnapshot(
            deviceKey = "phone_speaker",
            deviceName = "Phone Speaker (Tecno Pop 9)",
            deviceType = OutputDeviceType.PHONE_SPEAKER,
            isBluetooth = false
        )

        manager.loadOrCreateForDevice(c15)
        manager.saveCurrentProfileUpdate {
            it.copy(bassProfile = BassProfile.ULTRA_DEEP, bassIntensityPercent = 82)
        }

        val phoneLoaded = manager.loadOrCreateForDevice(phone)
        assertEquals(BassProfile.DEEP_BASS, phoneLoaded.bassProfile)

        val c15Restored = manager.loadOrCreateForDevice(c15)
        assertEquals(BassProfile.ULTRA_DEEP, c15Restored.bassProfile)
        assertEquals(82, c15Restored.bassIntensityPercent)
    }

    @Test
    fun `tapping off kills all bass volume enhancer booster and equalizer effects`() {
        val compat = com.example.audio.AudioCompatibilityManager()
        val syncOff = compat.syncExternalEffects(
            bassState = com.example.domain.model.BassEngineState(isEnabled = false, intensityPercent = 100),
            eqState = com.example.domain.model.EqualizerState(isEnabled = true),
            volumeState = com.example.domain.model.VolumeEngineState(
                enhancedGainDb = 20f,
                volumeBoosterPercent = 200,
                dynamicLoudnessEnabled = true,
                autoLevelBalanceEnabled = true
            ),
            protectionConfig = com.example.domain.model.ProtectionConfig(limiterEnabled = true)
        )

        assertEquals(0f, syncOff.appliedBoostDb, 0.001f)
        assertEquals(0f, syncOff.configuredBassLoad, 0.001f)
        org.junit.Assert.assertFalse(syncOff.isLimitingActive)
    }

    @Test
    fun `app starts off and closing app stops engine and effects until reopened`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val container = (context as BassForgeApplication).container

        // Opening app initializes engines in OFF state (never auto-activates)
        container.onAppOpened()
        org.junit.Assert.assertFalse(container.bassDspProcessor.state.value.isEnabled)

        // User turns ON, then closes app
        container.toggleBassEnabled(true)
        org.junit.Assert.assertTrue(container.bassDspProcessor.state.value.isEnabled)

        container.onAppClosed()
        org.junit.Assert.assertFalse(container.isAppOpened)
        org.junit.Assert.assertFalse(container.bassDspProcessor.state.value.isEnabled)
    }

    @Test
    fun `audioSessionReceiver tracks EXTRA_AUDIO_SESSION open and close and rejects invalid sessions`() {
        val opened = mutableListOf<Int>()
        val closed = mutableListOf<Int>()
        val receiver = com.example.audio.AudioSessionReceiver(
            onSessionOpened = { sid, _ -> opened.add(sid) },
            onSessionClosed = { sid, _ -> closed.add(sid) }
        )
        val context = ApplicationProvider.getApplicationContext<Context>()

        receiver.onReceive(
            context,
            android.content.Intent(android.media.audiofx.AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, 4242)
        )
        receiver.onReceive(
            context,
            android.content.Intent(android.media.audiofx.AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, 0)
        )
        receiver.onReceive(
            context,
            android.content.Intent(android.media.audiofx.AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                .putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, 4242)
        )

        assertEquals(listOf(4242), opened)
        assertEquals(listOf(4242), closed)
    }

    @Test
    fun `navigating to test tone screen shows 20-200 Hz sweep and frequency chips`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_open_test_tone_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("TEST TONE & SWEEP LAB").assertIsDisplayed()
        composeTestRule.onNodeWithText("20–200 HZ SINE SWEEP").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("test_tone_sweep_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("freq_chip_40").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("freq_chip_4000").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `home screen opens phantom mode asleep with no permanent chrome`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_open_phantom_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("phantom_screen_root").assertIsDisplayed()
        org.junit.Assert.assertTrue(
            composeTestRule.onAllNodesWithTag("phantom_overlay_symbol").fetchSemanticsNodes().isEmpty()
        )
        org.junit.Assert.assertTrue(
            composeTestRule.onAllNodesWithTag("phantom_wake_panel").fetchSemanticsNodes().isEmpty()
        )
        org.junit.Assert.assertTrue(
            composeTestRule.onAllNodesWithTag("nav_home").fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun `100 percent volume level delivers stronger bass and clean loudness lift in Deep Bass and Ground Shaker`() {
        val compat = com.example.audio.AudioCompatibilityManager()
        val deepSync = compat.syncExternalEffects(
            bassState = com.example.domain.model.BassEngineState(
                isEnabled = true,
                activeProfile = BassProfile.DEEP_BASS,
                intensityPercent = 85,
                groundShakerMode = false
            ),
            eqState = com.example.domain.model.EqualizerState(isEnabled = false),
            volumeState = com.example.domain.model.VolumeEngineState(
                normalGainPercent = 100,
                enhancedGainDb = 5.0f,
                volumeBoosterPercent = 100
            )
        )
        val gsSync = compat.syncExternalEffects(
            bassState = com.example.domain.model.BassEngineState(
                isEnabled = true,
                activeProfile = BassProfile.DEEP_BASS,
                intensityPercent = 85,
                groundShakerMode = true
            ),
            eqState = com.example.domain.model.EqualizerState(isEnabled = false),
            volumeState = com.example.domain.model.VolumeEngineState(
                normalGainPercent = 100,
                enhancedGainDb = 5.0f,
                volumeBoosterPercent = 100
            )
        )

        org.junit.Assert.assertTrue(
            "Deep Bass 100% appliedBoostDb (${deepSync.appliedBoostDb}) must be >= 18.0 dB",
            deepSync.appliedBoostDb >= 18.0f
        )
        org.junit.Assert.assertTrue(
            "Ground Shaker 100% appliedBoostDb (${gsSync.appliedBoostDb}) must exceed Deep Bass (${deepSync.appliedBoostDb})",
            gsSync.appliedBoostDb > deepSync.appliedBoostDb
        )
        compat.releaseEffects()
    }
}
