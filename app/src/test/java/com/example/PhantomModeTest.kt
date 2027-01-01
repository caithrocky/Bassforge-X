package com.example

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import com.example.domain.model.BassEngineState
import com.example.domain.model.ExternalMediaSessionState
import com.example.phantom.PhantomCapabilityProbe
import com.example.phantom.PhantomCapabilityReport
import com.example.phantom.PhantomGesture
import com.example.phantom.PhantomGestureClassifier
import com.example.phantom.PhantomHardwareSupport
import com.example.phantom.PhantomModeController
import com.example.ui.screens.PhantomModeScreen
import com.example.ui.theme.BassForgeTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhantomModeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `gesture classifier maps all four swipes accurately and ignores micro-drags`() {
        assertEquals(PhantomGesture.SWIPE_LEFT, PhantomGestureClassifier.classifySwipe(-200f, 15f, 100f))
        assertEquals(PhantomGesture.SWIPE_RIGHT, PhantomGestureClassifier.classifySwipe(200f, -10f, 100f))
        assertEquals(PhantomGesture.SWIPE_UP, PhantomGestureClassifier.classifySwipe(12f, -220f, 100f))
        assertEquals(PhantomGesture.SWIPE_DOWN, PhantomGestureClassifier.classifySwipe(-18f, 210f, 100f))
        assertNull(PhantomGestureClassifier.classifySwipe(20f, 18f, 100f))
        assertNull(PhantomGestureClassifier.classifySwipe(-40f, 0f, 100f))
    }

    @Test
    fun `controller starts asleep wakes briefly and restarts timer on consecutive gestures`() = runTest {
        val controller = PhantomModeController(
            scope = this,
            defaultDisplayMs = 2500L,
            wakeDisplayMs = 2800L
        )

        assertFalse(controller.state.value.isAwake)
        assertNull(controller.state.value.activeGesture)

        // First gesture wakes display for 2.5s
        controller.triggerGesture(PhantomGesture.SWIPE_RIGHT)
        assertTrue(controller.state.value.isAwake)
        assertEquals(PhantomGesture.SWIPE_RIGHT, controller.state.value.activeGesture)
        assertEquals(1L, controller.state.value.eventSequence)

        // After 2.0s a new gesture restarts the 2.5s timer cleanly
        advanceTimeBy(2000L)
        runCurrent()
        assertTrue(controller.state.value.isAwake)

        controller.triggerGesture(PhantomGesture.SWIPE_UP)
        assertEquals(PhantomGesture.SWIPE_UP, controller.state.value.activeGesture)
        assertEquals(2L, controller.state.value.eventSequence)

        // 1.5s after second gesture (3.5s total) must STILL be awake because timer restarted
        advanceTimeBy(1500L)
        runCurrent()
        assertTrue(controller.state.value.isAwake)

        // Past full 2.5s from second gesture -> returns automatically to sleep
        advanceTimeBy(1100L)
        runCurrent()
        assertFalse(controller.state.value.isAwake)
    }

    @Test
    fun `capability probe clearly distinguishes hardware support from black screen alternative`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val report = PhantomCapabilityProbe.probe(context)
        assertTrue(
            report.support == PhantomHardwareSupport.OEM_RESTRICTED ||
                report.support == PhantomHardwareSupport.SOFTWARE_ALTERNATIVE
        )
        assertTrue(report.summary.isNotBlank())
        assertTrue(report.activeModeLabel.isNotBlank())
    }

    @Test
    fun `phantom screen starts black handles all gestures fades back to black automatically`() {
        var prevCount = 0
        var nextCount = 0
        var pauseCount = 0
        var playCount = 0
        var exitCount = 0

        val testScope = TestScope()
        val controller = PhantomModeController(
            scope = testScope,
            defaultDisplayMs = 2500L,
            wakeDisplayMs = 2800L
        )
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            BassForgeTheme {
                PhantomModeScreen(
                    controller = controller,
                    capabilityReport = PhantomCapabilityReport(support = PhantomHardwareSupport.OEM_RESTRICTED),
                    externalMediaState = ExternalMediaSessionState(
                        title = "Midnight Sub",
                        artist = "Audio Lab",
                        appName = "Spotify",
                        isPlaying = true,
                        hasActiveSession = true
                    ),
                    bassState = BassEngineState(isEnabled = true, centerHz = 40f),
                    hapticsEnabled = false,
                    onMediaPrev = { prevCount++ },
                    onMediaNext = { nextCount++ },
                    onMediaPause = { pauseCount++ },
                    onMediaPlay = { playCount++ },
                    onExit = { exitCount++ }
                )
            }
        }

        // 1. Initial sleeping state: completely black, no visible controls or track text
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        assertTrue(composeTestRule.onAllNodesWithTag("phantom_overlay_symbol").fetchSemanticsNodes().isEmpty())
        assertTrue(composeTestRule.onAllNodesWithTag("phantom_wake_panel").fetchSemanticsNodes().isEmpty())

        // 2. Swipe Left -> Previous track with self-drawing animated glyph
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput { swipeLeft() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        testScope.runCurrent()
        composeTestRule.waitForIdle()
        assertEquals(1, prevCount)
        composeTestRule.onNodeWithTag("phantom_animated_glyph").assertIsDisplayed()
        composeTestRule.onNodeWithText("PREVIOUS").assertIsDisplayed()

        // 3. Rapid Swipe Right -> Next track (restarts timer & self-drawing animation without freezing)
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput { swipeRight() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        testScope.runCurrent()
        composeTestRule.waitForIdle()
        assertEquals(1, nextCount)
        composeTestRule.onNodeWithTag("phantom_animated_glyph").assertIsDisplayed()
        composeTestRule.onNodeWithText("NEXT").assertIsDisplayed()

        // 4. Swipe Up -> Pause
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput { swipeUp() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        testScope.runCurrent()
        composeTestRule.waitForIdle()
        assertEquals(1, pauseCount)
        composeTestRule.onNodeWithTag("phantom_animated_glyph").assertIsDisplayed()
        composeTestRule.onNodeWithText("PAUSED").assertIsDisplayed()

        // 5. Swipe Down -> Resume
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput { swipeDown() }
        composeTestRule.mainClock.advanceTimeBy(450L)
        testScope.runCurrent()
        composeTestRule.waitForIdle()
        assertEquals(1, playCount)
        composeTestRule.onNodeWithTag("phantom_animated_glyph").assertIsDisplayed()
        composeTestRule.onNodeWithText("RESUMED").assertIsDisplayed()

        // 6. Auto-sleep returns completely black after timeout + fade-out
        testScope.advanceTimeBy(2600L)
        testScope.runCurrent()
        composeTestRule.mainClock.advanceTimeBy(800L)
        composeTestRule.waitForIdle()
        assertFalse(controller.state.value.isAwake)
        assertTrue(composeTestRule.onAllNodesWithTag("phantom_overlay_symbol").fetchSemanticsNodes().isEmpty())

        // 7. Double Tap -> Immediately disables Phantom Mode without staying stuck on wake panel
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput {
            doubleClick(position = Offset(centerX, centerY))
        }
        composeTestRule.mainClock.advanceTimeBy(100L)
        composeTestRule.waitForIdle()
        assertEquals(1, exitCount)
        assertFalse(controller.state.value.isAwake)
    }

    @Test
    fun `screenOffReceiver triggers phantom callbacks strictly on sleep and unlock`() {
        var screenOffCalls = 0
        var screenOnCalls = 0
        var unlockCalls = 0
        val receiver = com.example.phantom.PhantomScreenOffReceiver(
            onScreenOff = { screenOffCalls++ },
            onScreenOn = { screenOnCalls++ },
            onUserUnlocked = { unlockCalls++ }
        )
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

        receiver.onReceive(context, android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
        receiver.onReceive(context, android.content.Intent(android.content.Intent.ACTION_SCREEN_ON))
        receiver.onReceive(context, android.content.Intent(android.content.Intent.ACTION_USER_PRESENT))

        assertEquals(1, screenOffCalls)
        assertEquals(1, screenOnCalls)
        assertEquals(1, unlockCalls)
    }

    @Test
    fun `formatDeviceName avoids duplicating manufacturer prefix like TECNO TECNO KL4`() {
        assertEquals("TECNO KL4", PhantomCapabilityProbe.formatDeviceName("TECNO", "TECNO KL4"))
        assertEquals("Pixel 8", PhantomCapabilityProbe.formatDeviceName("Google", "Google Pixel 8").removePrefix("Google ").ifBlank { "Pixel 8" })
        assertEquals("Google Pixel 8", PhantomCapabilityProbe.formatDeviceName("Google", "Pixel 8"))
        assertEquals("TECNO KL4", PhantomCapabilityProbe.formatDeviceName("tecno", "TECNO KL4"))
    }

    @Test
    fun `capability report statusBadge reflects overlay permission accurately`() {
        val report = PhantomCapabilityReport(manufacturer = "TECNO", model = "TECNO KL4")
        assertEquals("TECNO KL4", report.displayDeviceName)
        assertEquals("READY • OVERLAY ON", report.statusBadge(overlayGranted = true))
        assertEquals("ALLOW OVERLAY", report.statusBadge(overlayGranted = false))
    }

    @Test
    fun `sensorWakeFilter accepts quick wave ignores pocket cover and enforces cooldown`() {
        val filter = com.example.phantom.PhantomSensorWakeFilter
        assertTrue(filter.shouldTriggerWaveWake(coverDurationMs = 350L, timeSinceLastWakeMs = 2500L))
        assertFalse("Brief flicker (<120ms) ignored", filter.shouldTriggerWaveWake(coverDurationMs = 60L, timeSinceLastWakeMs = 2500L))
        assertFalse("Pocket cover (>950ms) ignored", filter.shouldTriggerWaveWake(coverDurationMs = 1500L, timeSinceLastWakeMs = 2500L))
        assertFalse("Cooldown blocks double-fire", filter.shouldTriggerWaveWake(coverDurationMs = 350L, timeSinceLastWakeMs = 600L))
        assertTrue(filter.shouldTriggerMotionWake(timeSinceLastWakeMs = 2000L))
        assertFalse(filter.shouldTriggerMotionWake(timeSinceLastWakeMs = 500L))
    }

    @Test
    fun `inactivityScheduler triggers after 15s resets on activity and re-triggers after resume`() = runTest {
        var triggers = 0
        val scheduler = com.example.phantom.PhantomInactivityScheduler(
            scope = this,
            initialTimeoutSeconds = 15,
            onTimeout = { triggers++ }
        )

        scheduler.start()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, triggers)

        // User touch resets the 15s countdown
        scheduler.notifyActivity()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(0, triggers)

        // Remaining 5s passes -> triggers Phantom Mode
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, triggers)
        assertTrue(scheduler.isPaused)

        // After double-tap / power dismiss, resume restarts full 15s countdown
        scheduler.resume()
        advanceTimeBy(14_000L)
        runCurrent()
        assertEquals(1, triggers)

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(2, triggers)
    }

    @Test
    fun `inactivityScheduler supports adjustable timeouts and clamps bounds`() = runTest {
        var triggers = 0
        val scheduler = com.example.phantom.PhantomInactivityScheduler(
            scope = this,
            initialTimeoutSeconds = 15,
            onTimeout = { triggers++ }
        )

        assertEquals(5, com.example.phantom.PhantomInactivityScheduler.clampTimeout(1))
        assertEquals(120, com.example.phantom.PhantomInactivityScheduler.clampTimeout(300))
        assertEquals("15s", com.example.phantom.PhantomInactivityScheduler.formatTimeout(15))
        assertEquals("1m", com.example.phantom.PhantomInactivityScheduler.formatTimeout(60))

        scheduler.start(30)
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(0, triggers)

        // Adjusting down to 5s restarts countdown immediately with 5s
        scheduler.updateTimeout(5)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, triggers)
    }

    @Test
    fun `sleep phantom arming rules cover system music foreground and default touch awake`() {
        assertTrue(
            "Keep touch ready defaults to true so sleep gestures register without hardware panel off",
            com.example.data.AppSettings().phantomKeepTouchAwakeEnabled
        )
        assertTrue(
            PhantomCapabilityProbe.shouldArmSleepPhantom(
                isAppOpened = true,
                sleepTriggerEnabled = true,
                bassEnabled = false,
                mediaSessionPlaying = false,
                systemMusicActive = true,
                inAppForeground = false,
                inAppPhantomOpen = false
            )
        )
        assertTrue(
            PhantomCapabilityProbe.shouldArmSleepPhantom(
                isAppOpened = true,
                sleepTriggerEnabled = true,
                bassEnabled = false,
                mediaSessionPlaying = false,
                systemMusicActive = false,
                inAppForeground = true,
                inAppPhantomOpen = false
            )
        )
        assertFalse(
            PhantomCapabilityProbe.shouldArmSleepPhantom(
                isAppOpened = true,
                sleepTriggerEnabled = true,
                bassEnabled = false,
                mediaSessionPlaying = false,
                systemMusicActive = false,
                inAppForeground = false,
                inAppPhantomOpen = false
            )
        )
        assertFalse(
            PhantomCapabilityProbe.shouldArmSleepPhantom(
                isAppOpened = true,
                sleepTriggerEnabled = false,
                bassEnabled = true,
                mediaSessionPlaying = true,
                systemMusicActive = true,
                inAppForeground = true,
                inAppPhantomOpen = true
            )
        )
        assertTrue(
            com.example.phantom.PhantomSensorWakeFilter.shouldTriggerLiftWake(
                accelDeltaMps2 = 3.2f,
                timeSinceLastWakeMs = 2000L
            )
        )
        assertFalse(
            com.example.phantom.PhantomSensorWakeFilter.shouldTriggerLiftWake(
                accelDeltaMps2 = 1.0f,
                timeSinceLastWakeMs = 2000L
            )
        )
    }

    @Test
    fun `PhantomGestureActivity stays alive on sleep launch holds keepScreenOn and closes on unlock`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sleepIntent = android.content.Intent(context, com.example.phantom.PhantomGestureActivity::class.java).apply {
            putExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_SLEEP_TRIGGER, true)
            putExtra(com.example.phantom.PhantomGestureActivity.EXTRA_KEEP_TOUCH_BLACK, true)
            putExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_INACTIVITY, false)
        }
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.phantom.PhantomGestureActivity::class.java,
            sleepIntent
        ).create().start().resume()

        val activity = controller.get()
        assertFalse(
            "Sleep launch must not prematurely finish during Android lock-delay grace window",
            activity.isFinishing
        )
        val hasKeepScreenOn = (activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        assertTrue("Pure-black sleep touch mode must keep touch screen active", hasKeepScreenOn)
        assertTrue(activity.window.attributes.screenBrightness <= 0.02f)

        // Unlock broadcast dismisses sleep-triggered PhantomGestureActivity cleanly
        activity.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_USER_PRESENT))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("Unlocking device must dismiss sleep Phantom Mode", activity.isFinishing)
    }

    @Test
    fun `PhantomGestureActivity sleep and inactivity intents carry proper lockscreen and touch extras`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

        val sleepIntent = com.example.phantom.PhantomGestureActivity.createSleepIntent(
            context = context,
            fromSensorWake = true,
            keepTouchBlack = true
        )
        assertTrue(sleepIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_SLEEP_TRIGGER, false))
        assertTrue(sleepIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_SENSOR_WAKE, false))
        assertTrue(sleepIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_KEEP_TOUCH_BLACK, false))
        assertFalse(sleepIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_INACTIVITY, false))

        val inactivityIntent = com.example.phantom.PhantomGestureActivity.createInactivityIntent(context)
        assertTrue(inactivityIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_INACTIVITY, false))
        assertFalse(inactivityIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_FROM_SLEEP_TRIGGER, false))
        assertTrue(inactivityIntent.getBooleanExtra(com.example.phantom.PhantomGestureActivity.EXTRA_KEEP_TOUCH_BLACK, false))

        // Verify BAL-safe PendingIntent launch path executes cleanly without throwing
        com.example.phantom.PhantomGestureActivity.launchForSleep(context, fromSensorWake = false, keepTouchBlack = true)
        com.example.phantom.PhantomGestureActivity.launchForInactivity(context)
    }

    @Test
    fun `edge brush filter blocks side fingerprint bezel drags while allowing full swipes`() {
        val width = 1080f
        // Thumb sliding rightward onto right-edge power/fingerprint sensor (86% -> 99%, dx = +140px)
        assertTrue(
            PhantomGestureClassifier.shouldIgnoreEdgeBrush(
                startX = width * 0.86f,
                endX = width * 0.99f,
                totalDx = width * 0.13f,
                containerWidthPx = width
            )
        )
        // Left bezel palm brush
        assertTrue(
            PhantomGestureClassifier.shouldIgnoreEdgeBrush(
                startX = width * 0.02f,
                endX = width * 0.14f,
                totalDx = width * 0.12f,
                containerWidthPx = width
            )
        )
        // Genuine swipe from middle across to right edge must NOT be ignored
        assertFalse(
            PhantomGestureClassifier.shouldIgnoreEdgeBrush(
                startX = width * 0.35f,
                endX = width * 0.92f,
                totalDx = width * 0.57f,
                containerWidthPx = width
            )
        )
    }

    @Test
    fun `phantom screen ignores right-edge fingerprint brushes and unlocking touches`() {
        var nextCount = 0
        var exitCount = 0
        var unlocking = false
        val testScope = TestScope()
        val controller = PhantomModeController(scope = testScope)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            BassForgeTheme {
                PhantomModeScreen(
                    controller = controller,
                    capabilityReport = PhantomCapabilityReport(support = PhantomHardwareSupport.OEM_RESTRICTED),
                    externalMediaState = ExternalMediaSessionState(isPlaying = true, hasActiveSession = true),
                    bassState = BassEngineState(isEnabled = true),
                    hapticsEnabled = false,
                    isUnlocking = { unlocking },
                    onMediaPrev = {},
                    onMediaNext = { nextCount++ },
                    onMediaPause = {},
                    onMediaPlay = {},
                    onExit = { exitCount++ }
                )
            }
        }

        // Right-edge short thumb brush toward side fingerprint sensor must NOT trigger Next
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput {
            down(Offset(width * 0.87f, centerY))
            moveTo(Offset(width * 0.99f, centerY))
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(150L)
        testScope.runCurrent()
        assertEquals(0, nextCount)

        // Multi-touch grip while unlocking must NOT trigger Next
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput {
            down(0, Offset(width * 0.3f, centerY))
            down(1, Offset(width * 0.88f, centerY))
            moveTo(0, Offset(width * 0.92f, centerY))
            up(0)
            up(1)
        }
        composeTestRule.mainClock.advanceTimeBy(150L)
        testScope.runCurrent()
        assertEquals(0, nextCount)

        // Mid-unlock swipe aborts Next and exits cleanly
        unlocking = true
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput { swipeRight() }
        composeTestRule.mainClock.advanceTimeBy(150L)
        testScope.runCurrent()
        assertEquals(0, nextCount)
        assertEquals(1, exitCount)
    }

    @Test
    fun `PhantomGestureActivity survives initial screen-off broadcast and dismisses on unlock even from inactivity`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val sleepIntent = com.example.phantom.PhantomGestureActivity.createSleepIntent(
            context = context,
            fromSensorWake = false,
            keepTouchBlack = true
        )
        val sleepController = org.robolectric.Robolectric.buildActivity(
            com.example.phantom.PhantomGestureActivity::class.java,
            sleepIntent
        ).create().start().resume()
        val sleepActivity = sleepController.get()

        // Immediate/delayed initial ACTION_SCREEN_OFF during sleep settle window must NOT kill activity
        sleepActivity.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertFalse("Initial sleep broadcast must not terminate PhantomGestureActivity", sleepActivity.isFinishing)

        // Also test inactivity-launched PhantomGestureActivity dismisses if device unlocks (e.g. via fingerprint)
        val inactivityIntent = com.example.phantom.PhantomGestureActivity.createInactivityIntent(context)
        val inactController = org.robolectric.Robolectric.buildActivity(
            com.example.phantom.PhantomGestureActivity::class.java,
            inactivityIntent
        ).create().start().resume()
        val inactActivity = inactController.get()
        assertFalse(inactActivity.isFinishing)

        inactActivity.sendBroadcast(android.content.Intent(android.content.Intent.ACTION_USER_PRESENT))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertTrue("Fingerprint/user unlock must dismiss inactivity PhantomGestureActivity cleanly", inactActivity.isFinishing)
    }

    @Test
    fun `volume gesture math scales with vertical direction and speed`() {
        val math = com.example.phantom.PhantomVolumeGestureMath

        val upSlow = math.computeVolumeFractionDelta(dyPx = -60f, dtMs = 100L, density = 2f)
        val upFast = math.computeVolumeFractionDelta(dyPx = -60f, dtMs = 15L, density = 2f)
        val downFast = math.computeVolumeFractionDelta(dyPx = 60f, dtMs = 15L, density = 2f)

        assertTrue("Sliding up must increase volume", upSlow > 0f)
        assertTrue("Faster upward slide must increase more than slow slide", upFast > upSlow)
        assertTrue("Sliding down must decrease volume", downFast < 0f)
        assertEquals(upFast, -downFast, 0.0001f)

        assertTrue(math.computeSignedSpeedNormalized(dyPx = -60f, dtMs = 15L, density = 2f) > 0f)
        assertTrue(math.computeSignedSpeedNormalized(dyPx = 60f, dtMs = 15L, density = 2f) < 0f)

        assertEquals(0f, math.computeHoldChargeProgress(0L), 0.0001f)
        assertEquals(0f, math.computeHoldChargeProgress(math.CHARGE_SHOW_DELAY_MS - 1L), 0.0001f)
        assertTrue(math.computeHoldChargeProgress(1200L) in 0.4f..0.6f)
        assertEquals(1f, math.computeHoldChargeProgress(math.HOLD_ACTIVATE_MS), 0.0001f)
    }

    @Test
    fun `controller holds awake during volume gesture and resumes dark 1s after release`() = runTest {
        val controller = PhantomModeController(scope = this)

        controller.beginVolumeGesture()
        assertTrue(controller.state.value.isAwake)
        assertTrue(controller.state.value.isVolumeGestureActive)

        // Remains awake indefinitely while finger is held on screen
        advanceTimeBy(6000L)
        runCurrent()
        assertTrue(controller.state.value.isAwake)
        assertTrue(controller.state.value.isVolumeGestureActive)

        // Release schedules resume to pure-black Phantom Mode after 1000ms
        controller.scheduleVolumeResume(1000L)
        advanceTimeBy(800L)
        runCurrent()
        assertTrue(controller.state.value.isAwake)

        advanceTimeBy(250L)
        runCurrent()
        assertFalse(controller.state.value.isAwake)
        assertFalse(controller.state.value.isVolumeGestureActive)
    }

    @Test
    fun `phantom screen activates volume overlay after 2s hold adjusts volume on slide and sleeps 1s after release`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 5, 0)
        val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(10)

        var volumeCallbacks = 0
        val testScope = TestScope()
        val controller = PhantomModeController(scope = testScope)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.setContent {
            BassForgeTheme {
                PhantomModeScreen(
                    controller = controller,
                    capabilityReport = PhantomCapabilityReport(support = PhantomHardwareSupport.OEM_RESTRICTED),
                    externalMediaState = ExternalMediaSessionState(isPlaying = true, hasActiveSession = true),
                    bassState = BassEngineState(isEnabled = true),
                    hapticsEnabled = false,
                    onMediaPrev = {},
                    onMediaNext = {},
                    onMediaPause = {},
                    onMediaPlay = {},
                    onVolumeChanged = { volumeCallbacks++ },
                    onExit = {}
                )
            }
        }

        // Hold down for 2s without moving -> activates procedural volume overlay
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput {
            down(Offset(centerX, centerY))
        }
        composeTestRule.mainClock.advanceTimeBy(2200L)
        testScope.runCurrent()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        assertTrue("Volume gesture must activate after 2s hold", controller.state.value.isVolumeGestureActive)
        composeTestRule.onNodeWithTag("phantom_volume_overlay").assertIsDisplayed()

        // Slide UP without releasing finger -> volume increases
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput {
            moveBy(Offset(0f, -120f), delayMillis = 20L)
            moveBy(Offset(0f, -120f), delayMillis = 20L)
        }
        composeTestRule.mainClock.advanceTimeBy(120L)
        composeTestRule.waitForIdle()

        val afterUp = audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        assertTrue("Sliding up must raise stream volume (was 5, now $afterUp, max=$maxVol)", afterUp > 5)
        assertTrue("onVolumeChanged callback must fire", volumeCallbacks > 0)

        // Release finger -> stays visible briefly, then resumes pure-black after 1s
        composeTestRule.onNodeWithTag("phantom_screen_root").performTouchInput {
            up()
        }
        testScope.advanceTimeBy(500L)
        testScope.runCurrent()
        assertTrue(controller.state.value.isAwake)

        testScope.advanceTimeBy(600L)
        testScope.runCurrent()
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        assertFalse(controller.state.value.isAwake)
        assertFalse(controller.state.value.isVolumeGestureActive)
    }

    @Test
    fun `PhantomGestureActivity ignores immediate onNewIntent relaunch after user double-tap exit`() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent = com.example.phantom.PhantomGestureActivity.createInactivityIntent(context)
        val actController = org.robolectric.Robolectric.buildActivity(
            com.example.phantom.PhantomGestureActivity::class.java,
            intent
        ).create().start().resume()
        val activity = actController.get()
        assertFalse(activity.isFinishing)

        // Simulate user double-tap exit via BassForgeContainer suppression window
        val app = context as BassForgeApplication
        app.container.onPhantomDismissed(exitedByUser = true, wakeFromSleep = false)
        assertTrue("Re-entry must be suppressed right after user exit", app.container.isPhantomReentrySuppressed())

        // Sending a fresh launch intent during the suppression window must immediately finish
        actController.newIntent(com.example.phantom.PhantomGestureActivity.createSleepIntent(context))
        assertTrue("Immediate relaunch during exit suppression must finish activity", activity.isFinishing)
    }
}

