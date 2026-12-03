package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import cn.elonzh.hanppie.robot.product.*
import cn.elonzh.hanppie.robot.telemetry.ChassisAttitude
import cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry
import cn.elonzh.hanppie.ui.app.Console
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.robot.remote.LocalVideoStreamEnabled
import cn.elonzh.hanppie.ui.robot.remote.RemoteMediaController
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.settings.AppearanceController
import cn.elonzh.hanppie.ui.settings.AppearanceSettings
import cn.elonzh.hanppie.ui.settings.ConnectionMode
import cn.elonzh.hanppie.ui.settings.ConnectionPreferences
import cn.elonzh.hanppie.ui.settings.NightMode
import cn.elonzh.hanppie.ui.settings.RememberedRobot
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.TestTimeSource

@OptIn(ExperimentalTestApi::class)
class CockpitEntryUiTest {
    @Test fun roundTripKeepsOneDecoderAndWaitsForVideoBeforeRevealingControls() = runDesktopComposeUiTest(width = 900, height = 550) {
        mainClock.autoAdvance = false
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(connected = true)
        val timeSource = TestTimeSource()
        val controller = object : ConsoleController by model {
            override fun enableRemote() { model.remoteEnabled.value = true }
        }
        var media: RemoteMediaController? = null
        var starts = 0
        var stops = 0
        var cockpit = false
        var stream = false
        try {
            setContent {
                val state by model.state.collectAsState()
                TestWorkbenchTheme {
                    RobotExperience(controller, state, false, Modifier.fillMaxSize(), { cockpit = it }, video = {
                        stream = LocalVideoStreamEnabled.current
                        media = it
                        DisposableEffect(Unit) { starts++; onDispose { stops++ } }
                    })
                }
            }
            waitForIdle()
            assertEquals(1, starts, "Connected home must prewarm the decoder without enabling control")
            assertFalse(model.remoteEnabled.value)
            onNodeWithTag("remote-surface").assertDoesNotExist()
            onNodeWithTag("enter-remote").performClick()
            mainClock.advanceTimeBy(400)
            waitForIdle()
            assertEquals(1, starts)
            assertTrue(model.remoteEnabled.value, "Remote preparation should run during entry, not after HUD reveal")
            onNodeWithTag("cockpit-entry-transition").assertExists()
            // Hidden cockpit keys cannot inject motion while video is preparing.
            onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.W); keyUp(Key.W) }
            assertTrue(model.remoteInput.value.all { it == 0.0 })
            val activeMedia = requireNotNull(media)
            runOnUiThread { activeMedia.videoReady(true) }
            mainClock.advanceTimeBy(400)
            onNodeWithTag("cockpit-entry-transition").assertExists()
            runOnUiThread { model.videoFrames.recordLiveFrame(null, timeSource.markNow()) }
            mainClock.advanceTimeBy(600)
            waitForIdle()
            onNodeWithTag("remote-video-toggle").assertIsEnabled()
            onNodeWithTag("cockpit-entry-transition").assertDoesNotExist()
            assertTrue(cockpit)
            onNodeWithTag("remote-video-toggle").performTouchInput { click(center) }
            assertEquals(1L, activeMedia.requests.value.video)
            runOnUiThread { activeMedia.state.value = activeMedia.state.value.copy(playing = false, videoReady = false) }
            mainClock.advanceTimeBy(50)
            onNodeWithTag("remote-video-toggle").assertIsEnabled().performTouchInput { click(center) }
            assertEquals(2L, activeMedia.requests.value.video, "A stopped stream must not disable its own restart button")
            runOnUiThread { activeMedia.state.value = activeMedia.state.value.copy(playing = true); activeMedia.videoReady(true) }
            mainClock.advanceTimeBy(50)
            onNodeWithTag("remote-audio-toggle").performTouchInput { click(center) }
            onNodeWithTag("remote-photo").performTouchInput { click(center) }
            onNodeWithTag("remote-record").performTouchInput { click(center) }
            assertEquals(1L, activeMedia.requests.value.robotMicrophone)
            assertEquals(1L, activeMedia.requests.value.photo)
            assertEquals(1L, activeMedia.requests.value.recording)

            runOnUiThread { model.setForeground(false) }
            mainClock.advanceTimeBy(400)
            assertTrue(cockpit)
            onNodeWithTag("remote-video-toggle").assertIsNotEnabled()
            assertTrue(stream)
            assertEquals(0, stops)
            onNodeWithContentDescription("返回设备").assertIsNotEnabled()
            runOnUiThread { model.setForeground(true) }
            mainClock.advanceTimeBy(400)
            onNodeWithTag("remote-video-toggle").assertIsEnabled()
            onNodeWithContentDescription("返回设备").performClick()
            mainClock.advanceTimeBy(120)
            assertFalse(model.remoteEnabled.value, "Exit must stop robot input before animating")
            assertEquals(0, stops, "Keep the last live video until fade completes")
            mainClock.advanceTimeBy(400)
            waitForIdle()
            assertFalse(cockpit)
            onNodeWithTag("enter-remote").assertIsDisplayed()
            assertEquals(1, starts)
            assertEquals(0, stops, "Keep live decoding warm on return to the homepage")

            runOnUiThread { activeMedia.videoReady(true) }
            onNodeWithTag("enter-remote").performClick()
            mainClock.advanceTimeBy(100)
            assertTrue(cockpit)
            runOnUiThread { model.setForeground(false) }
            mainClock.advanceTimeBy(800)
            assertEquals(0, stops, "Losing activation must retain the cockpit decoder")
            assertTrue(stream)
            onNodeWithTag("remote-video-toggle").assertIsNotEnabled()
            runOnUiThread { activeMedia.videoReady(true); model.setForeground(true) }
            mainClock.advanceTimeBy(600)
            assertTrue(cockpit)
            onNodeWithTag("remote-video-toggle").assertIsEnabled()
            assertTrue(model.remoteInput.value.all { it == 0.0 })
        } finally { model.close() }
    }

    @Test fun inactiveEntryDoesNotNavigateAwayAndDisconnectStillReleasesControl() = runDesktopComposeUiTest(width = 900, height = 550) {
        mainClock.autoAdvance = false
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(connected = true)
        val controller = object : ConsoleController by model {
            override fun enableRemote() { model.remoteEnabled.value = true }
        }
        var active = false
        try {
            setContent {
                val state by model.state.collectAsState()
                TestWorkbenchTheme {
                    RobotExperience(controller, state, false, Modifier.fillMaxSize(), { active = it }, video = {})
                }
            }
            onNodeWithTag("enter-remote").performClick()
            mainClock.advanceTimeBy(200)
            runOnUiThread { model.setForeground(false) }
            mainClock.advanceTimeBy(1_500)
            assertTrue(active, "Focus loss must preserve the in-progress cockpit entry")
            assertFalse(model.remoteEnabled.value)
            runOnUiThread { model.setForeground(true) }
            mainClock.advanceTimeBy(300)
            runOnUiThread { model.state.value = model.state.value.copy(connected = false) }
            mainClock.advanceTimeBy(1_000)
            assertFalse(active)
            assertFalse(model.remoteEnabled.value)
        } finally { model.close() }
    }

    @Test fun homepageWarmsBrieflyAndRefreshesAfterReturningFromAnotherPage() = runDesktopComposeUiTest(width = 900, height = 550) {
        mainClock.autoAdvance = false
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(connected = true, connectedAddress = "192.0.2.1")
        var showHome by mutableStateOf(true)
        var stream = false
        var controller: RemoteMediaController? = null
        val robot = object : ConsoleController by model {
            override fun enableRemote() { model.remoteEnabled.value = true }
        }
        try {
            setContent {
                val state by model.state.collectAsState()
                if (showHome) TestWorkbenchTheme {
                    RobotExperience(robot, state, false, Modifier.fillMaxSize(), {}, video = {
                        controller = it
                        stream = LocalVideoStreamEnabled.current
                        DisposableEffect(stream) {
                            if (!stream) it.videoReady(false)
                            onDispose { }
                        }
                    })
                }
            }
            mainClock.advanceTimeBy(100)
            assertTrue(stream)
            assertFalse(model.remoteEnabled.value)
            val first = controller!!
            runOnUiThread {
                first.videoReady(true)
                model.videoFrames.publish(model.state.value.connectedAddress, ImageBitmap(2, 2))
            }
            mainClock.advanceTimeBy(5_200)
            assertFalse(stream, "Idle homepage must stop requesting stream and decoding")
            assertFalse(first.state.value.videoReady)
            assertTrue(first.state.value.videoFrameAtEpochMillis > 0, "Keep one still after stopping the stream")
            runOnUiThread { first.state.value = first.state.value.copy(videoFrameAtEpochMillis = 1) }
            onNodeWithTag("enter-remote").performClick()
            mainClock.advanceTimeBy(300)
            assertTrue(stream)
            onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.W); keyUp(Key.W) }
            mainClock.advanceTimeBy(32)
            onNodeWithTag("keyboard-hints").assertDoesNotExist()
            assertTrue(model.remoteInput.value.all { it == 0.0 }, "A cached still must not unlock mechanical input")
            runOnUiThread {
                first.videoReady(true)
                model.videoFrames.publish(model.state.value.connectedAddress, ImageBitmap(2, 2))
            }
            mainClock.advanceTimeBy(500)
            onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.W); keyUp(Key.W) }
            mainClock.advanceTimeBy(32)
            onNodeWithTag("keyboard-hints").assertExists()
            runOnUiThread { showHome = false }
            mainClock.advanceTimeBy(100)
            runOnUiThread { showHome = true }
            mainClock.advanceTimeBy(100)
            assertTrue(stream)
            assertNotSame(first, controller)
            assertNotNull(model.videoFrames.image(model.state.value.connectedAddress))
            assertEquals(0, controller.state.value.videoFrameAtEpochMillis)
            runOnUiThread { model.state.value = model.state.value.copy(connectedAddress = "192.0.2.2") }
            mainClock.advanceTimeBy(100)
            assertEquals(0, controller.state.value.videoFrameAtEpochMillis)
        } finally { model.close() }
    }

    @Test fun companionStageInteractsSafelyAndReflectsLiveTelemetryAcrossThemes() = runDesktopComposeUiTest(width = 1120, height = 658) {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        val appearance = AppearanceController(AppearanceSettings(NightMode.LIGHT))
        val now = Clock.System.now().toEpochMilliseconds()
        model.connectionPreferences.value = ConnectionPreferences(
            appId = "12345678",
            robots = listOf(RememberedRobot("192.0.2.1", "12345678", "AA:BB:CC:DD:EE:FF", ConnectionMode.ROUTER)),
        )
        try {
            setContent { TestWorkbenchTheme(appearance) { Console(model, mutableStateOf(EditorDocument())) } }
            onNodeWithTag("companion-stage").assertIsDisplayed().performClick()
            assertFalse(model.remoteEnabled.value, "Tapping companion stage must never enable mechanical control")
            onNodeWithTag("companion-live-pose").assertDoesNotExist()
            captureSnapshot("home-v2-desktop-disconnected-light", onRoot(), 1120, 658)

            runOnIdle { appearance.update(AppearanceSettings(NightMode.DARK)) }
            waitForIdle()
            captureSnapshot("home-v2-desktop-disconnected-dark", onRoot(), 1120, 658)

            runOnIdle {
                val liveNow = Clock.System.now().toEpochMilliseconds()
                model.state.value = model.state.value.copy(
                    connected = true,
                    connectedAddress = "192.0.2.1",
                    battery = 84,
                    signalQuality = 78,
                    robotProduct = RobotProduct(
                        RobotModel.ROBOMASTER_S1,
                        RobotCapabilities(
                            listOf(
                                WorkingRobotDevice(RobotComponent.GIMBAL.deviceId, emptyList()),
                                WorkingRobotDevice(RobotComponent.WATER_GUN.deviceId, emptyList()),
                                WorkingRobotDevice(RobotComponent.INFRARED_GUN.deviceId, emptyList()),
                            ),
                        ),
                    ),
                    gimbal = GimbalTelemetry(0.0, 0.0, -24.0, 8.0, 0),
                    gimbalReceivedAtMillis = liveNow,
                    chassisAttitude = ChassisAttitude(35f, 0f, 0f),
                    chassisReceivedAtMillis = liveNow,
                )
            }
            waitUntil(timeoutMillis = 3_000) {
                onAllNodesWithTag("companion-live-pose").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("companion-live-pose").assertIsDisplayed()
            onNodeWithTag("enter-remote").assertIsDisplayed()
            onAllNodesWithText("84%", substring = true).assertCountEquals(1)
            onNodeWithText("水弹", substring = false).assertDoesNotExist()
            onNodeWithText("红外", substring = false).assertDoesNotExist()
            captureSnapshot("home-v2-desktop-connected-dark", onRoot(), 1120, 658)

            runOnIdle { appearance.update(AppearanceSettings(NightMode.LIGHT)) }
            waitForIdle()
            captureSnapshot("home-v2-desktop-connected-light", onRoot(), 1120, 658)
        } finally { model.close() }
    }

    @Test fun companionStagePhonePortraitAndCompactLandscapeSnapshots() = runDesktopComposeUiTest(width = 390, height = 844) {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        val appearance = AppearanceController(AppearanceSettings(NightMode.LIGHT))
        val now = Clock.System.now().toEpochMilliseconds()
        model.connectionPreferences.value = ConnectionPreferences(
            appId = "12345678",
            robots = listOf(RememberedRobot("192.0.2.1", "12345678", "AA:BB:CC:DD:EE:FF", ConnectionMode.DIRECT)),
        )
        try {
            setContent { TestWorkbenchTheme(appearance) { Console(model, mutableStateOf(EditorDocument())) } }
            onNodeWithTag("bottom-navigation").assertIsDisplayed()
            onNodeWithTag("companion-stage").assertIsDisplayed()
            captureSnapshot("home-v2-phone-portrait-disconnected-light", onRoot(), 390, 844)

            runOnIdle {
                val liveNow = Clock.System.now().toEpochMilliseconds()
                appearance.update(AppearanceSettings(NightMode.DARK))
                model.state.value = model.state.value.copy(
                    connected = true,
                    connectedAddress = "192.0.2.1",
                    battery = 68,
                    signalQuality = 60,
                    robotProduct = RobotProduct(
                        RobotModel.ROBOMASTER_S1,
                        RobotCapabilities(listOf(WorkingRobotDevice(RobotComponent.GIMBAL.deviceId, emptyList()))),
                    ),
                    gimbal = GimbalTelemetry(0.0, 0.0, 18.0, -5.0, 0),
                    gimbalReceivedAtMillis = liveNow,
                )
            }
            waitUntil(timeoutMillis = 3_000) {
                onAllNodesWithTag("companion-live-pose").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("enter-remote").assertIsDisplayed()
            onAllNodesWithText("68%", substring = true).assertCountEquals(1)
            captureSnapshot("home-v2-phone-portrait-connected-dark", onRoot(), 390, 844)
        } finally { model.close() }
    }

    @Test fun companionStageCompactLandscapeSnapshot() = runDesktopComposeUiTest(width = 822, height = 369) {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        val appearance = AppearanceController(AppearanceSettings(NightMode.DARK))
        val liveNow = Clock.System.now().toEpochMilliseconds()
        model.connectionPreferences.value = ConnectionPreferences(
            appId = "12345678",
            robots = listOf(RememberedRobot("192.0.2.1", "12345678", "AA:BB:CC:DD:EE:FF", ConnectionMode.ROUTER)),
        )
        model.state.value = model.state.value.copy(
            connected = true,
            connectedAddress = "192.0.2.1",
            battery = 76,
            signalQuality = 72,
            robotProduct = RobotProduct(
                RobotModel.ROBOMASTER_S1,
                RobotCapabilities(listOf(WorkingRobotDevice(RobotComponent.GIMBAL.deviceId, emptyList()))),
            ),
            gimbal = GimbalTelemetry(0.0, 0.0, -15.0, 6.0, 0),
            gimbalReceivedAtMillis = liveNow,
            chassisAttitude = ChassisAttitude(25f, 0f, 0f),
            chassisReceivedAtMillis = liveNow,
        )
        try {
            setContent { TestWorkbenchTheme(appearance) { Console(model, mutableStateOf(EditorDocument())) } }
            waitUntil(timeoutMillis = 3_000) {
                onAllNodesWithTag("companion-live-pose").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("enter-remote").assertIsDisplayed()
            captureSnapshot("home-v2-phone-landscape-connected-dark", onRoot(), 822, 369)
        } finally { model.close() }
    }
}

private fun captureSnapshot(name: String, node: SemanticsNodeInteraction, width: Int, height: Int) {
    val image = node.captureToImage()
    assertEquals(width, image.width)
    assertEquals(height, image.height)
    val pixels = IntArray(width * height)
    image.readPixels(pixels)
    val buffered = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    buffered.setRGB(0, 0, width, height, pixels, 0, width)
    val output = File("build/reports/ui/$name.png")
    output.parentFile.mkdirs()
    ImageIO.write(buffered, "png", output)
}
