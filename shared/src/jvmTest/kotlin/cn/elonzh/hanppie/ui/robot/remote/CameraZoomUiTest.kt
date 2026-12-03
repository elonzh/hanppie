package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import cn.elonzh.hanppie.robot.media.*
import cn.elonzh.hanppie.robot.session.*
import cn.elonzh.hanppie.robot.tracking.*
import cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry
import cn.elonzh.hanppie.ui.robot.remote.input.AimGyroscope
import cn.elonzh.hanppie.ui.robot.remote.input.LocalAimGyroscope
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.robot.display.displayFixtureVideo
import cn.elonzh.hanppie.ui.settings.AppearanceController
import cn.elonzh.hanppie.ui.settings.AppearanceSettings
import cn.elonzh.hanppie.ui.settings.NightMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

private class CameraFixture : RobotCameraService {
    override val state = MutableStateFlow(CameraState(100))
    var fail = false
    var requests = emptyList<Int>()
    override suspend fun takePhoto() { error("unused") }
    override suspend fun setRecording(active: Boolean) { error("unused") }
    override suspend fun formatStorage() { error("unused") }
    override suspend fun getAntiFlicker(): Int = error("unused")
    override suspend fun setAntiFlicker(mode: AntiFlicker): Int = error("unused")
    override suspend fun getDate(): CameraDate? = error("unused")
    override suspend fun syncClock(): CameraDate = error("unused")
    override suspend fun setPhotoSize(size: cn.elonzh.hanppie.robot.media.CameraPhotoSize) = error("unused")
    override suspend fun setTransmissionRate(rate: cn.elonzh.hanppie.robot.media.VideoTransmissionRate) = error("unused")
    override suspend fun switchCamera(index: Int) = error("unused")
    override suspend fun requestKeyFrame() = error("unused")
    override suspend fun setZoom(hundredths: Int, smooth: Boolean) {
        assertFalse(smooth)
        requests += hundredths
        if (fail) throw RobotRequestException(RequestProblem.REJECTED)
        state.value = CameraState(hundredths, state.value.revision + 1)
    }
}

class CameraZoomUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun canReturnToOneXAfterARejectedZoomAndMissingStatusWithNoCachedImage() {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        val camera = CameraFixture()
        model.state.value = model.state.value.copy(connected = true)
        model.remoteEnabled.value = true
        model.cameraZoom.attach(camera)
        val controller = object : ConsoleController by model {
            override fun drive(x: Double, y: Double, z: Double, pitch: Double, yaw: Double) {}
            override fun startObjectTracking(): cn.elonzh.hanppie.ui.i18n.UiText? {
                model.tracking.value = TrackingState(TrackingPhase.SEARCHING)
                return null
            }
            override fun stopObjectTracking() { model.tracking.value = TrackingState() }
        }
        try {
            rule.setContent { TestWorkbenchTheme {
                LaunchedEffect(Unit) {
                    while (true) { model.videoFrames.recordLiveFrame(null); delay(50) }
                }
                RemotePage(controller, videoContent = {}, manageSession = false)
            } }
            rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("camera-zoom") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("camera-zoom").performClick()
            val slider = rule.onNodeWithTag("camera-zoom-slider")
            slider.performTouchInput { down(Offset(6f, center.y)); moveTo(Offset(width - 1f, center.y)) }
            rule.onNodeWithTag("camera-zoom-target").assertIsDisplayed()
            assertTrue(camera.requests.isEmpty())
            slider.performTouchInput { up() }
            rule.waitUntil(3_000) { camera.state.value.zoomHundredths == 400 && !model.cameraZoom.state.value.busy }
            rule.onNodeWithTag("cockpit-tools").performClick()
            rule.onNodeWithTag("tracking-start").assertIsNotEnabled()
            rule.onNodeWithTag("tools-zoom-reset").performClick()
            rule.waitUntil(3_000) { camera.state.value.zoomHundredths == 100 && !model.cameraZoom.state.value.busy }
            rule.onNodeWithTag("tracking-start").assertIsEnabled().performClick()
            rule.onNodeWithTag("tracking-stop").performClick()
            camera.fail = true
            rule.onNodeWithTag("camera-zoom").performClick()
            rule.onNodeWithTag("camera-zoom-two").performClick()
            rule.waitUntil(3_000) { model.cameraZoom.state.value.error != null }
            rule.onNodeWithTag("camera-zoom-error").assertIsDisplayed()
            assertEquals(100, model.cameraZoom.state.value.hundredths)
            camera.state.value = CameraState(revision = 4)
            rule.waitUntil(3_000) { model.cameraZoom.state.value.hundredths == null }
            rule.onNodeWithTag("camera-zoom-two").assertIsNotEnabled()
            rule.onNodeWithTag("camera-zoom-reset").assertIsEnabled()
            camera.fail = false
            rule.onNodeWithTag("camera-zoom-reset").performClick()
            rule.waitUntil(3_000) { camera.state.value.zoomHundredths == 100 && !model.cameraZoom.state.value.busy }
            rule.onNodeWithTag("camera-zoom-error").assertDoesNotExist()
            assertEquals(listOf(400, 100, 200, 100), camera.requests)
            model.cameraZoom.clear()
            assertEquals(CameraZoomState(), model.cameraZoom.state.value.copy(connection = 0))
        } finally { model.close() }
    }
}

/** Complete real-HUD text and task geometry, with synthetic camera status/video only. */
@OptIn(ExperimentalTestApi::class)
class CameraZoomLayoutTest {
    @Test fun compactLandscape() = layout(844, 390)
    @Test fun tabletLandscape() = layout(1024, 600, dark = true)
    @Test fun desktopLandscape() = layout(1280, 720)
    @Test fun englishLargeText() = layout(844, 390, "en", 1.4f)
    @Test fun chineseLargeText() = layout(844, 390, "zh", 1.4f, true)

    private fun layout(width: Int, height: Int, language: String = "zh", fontScale: Float = 1f, dark: Boolean = false) =
        runDesktopComposeUiTest(width = width, height = height) {
            Localization.initialize(language, null)
            val speaker = object : SpeakerInput {
                override fun start(onReady: () -> Unit, onError: (Throwable) -> Unit) = onReady()
                override suspend fun finish() = byteArrayOf()
                override fun cancel() = Unit
            }
            val gyro = object : AimGyroscope {
                override val available = true
                override fun start() = Unit
                override fun read() = null
                override fun stop() = Unit
            }
            val model = testConsoleModel(speakerInput = speaker)
            val media = RemoteMediaController().apply { videoReady(true) }
            val camera = CameraFixture().apply { state.value = CameraState(400) }
            model.state.value = model.state.value.copy(connected = true, battery = 76, signalQuality = 80,
                gimbal = GimbalTelemetry(0.0, 0.0, 28.0, 0.0, 0))
            model.remoteEnabled.value = true
            model.cameraZoom.attach(camera)
            val video = displayFixtureVideo()
            val appearance = AppearanceController(AppearanceSettings(if (dark) NightMode.DARK else NightMode.LIGHT))
            val controller = object : ConsoleController by model {
                override fun drive(x: Double, y: Double, z: Double, pitch: Double, yaw: Double) {}
            }
            fun capture(name: String) {
                waitForIdle()
                val image = onNodeWithTag("remote-surface").captureToImage()
                val pixels = IntArray(image.width * image.height); image.readPixels(pixels)
                val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
                output.setRGB(0, 0, image.width, image.height, pixels, 0, image.width)
                val file = File("build/reports/ui/hud-fit-$width-$height-$language-$fontScale-$name.png")
                file.parentFile.mkdirs(); ImageIO.write(output, "png", file)
            }
            fun assertHudFit() {
                val toolbar = onNodeWithTag("remote-toolbar").fetchSemanticsNode().boundsInRoot
                val actions = listOf("remote-telemetry", "remote-audio-toggle", "remote-photo", "remote-record", "camera-zoom", "cockpit-tools")
                for (tag in actions) {
                    val action = onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                    val bounds = action.fetchSemanticsNode().boundsInRoot
                    assertTrue(bounds.left >= 0 && bounds.right <= width && bounds.bottom <= toolbar.bottom)
                    assertEquals(toolbar.center.y, bounds.center.y, 1f)
                }
                onNodeWithTag("cockpit-tools-panel").assertDoesNotExist()
                onAllNodesWithTag("remote-stick-caption", useUnmergedTree = true).assertCountEquals(0)
            }
            try {
                setContent { TestWorkbenchTheme(appearance) {
                    CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalAimGyroscope provides { gyro }) {
                        LaunchedEffect(Unit) { while (true) { model.videoFrames.publish(null, video); delay(50) } }
                        RemotePage(controller, onBack = {}, mediaControls = media, onAlbum = {},
                            videoContent = { Image(video, "Synthetic HUD validation scene", Modifier.fillMaxSize()) }, manageSession = false)
                    }
                } }
                waitUntil(timeoutMillis = 3_000) {
                    onAllNodes(hasTestTag("camera-zoom") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                capture("4x"); assertHudFit()
                onNodeWithTag("camera-zoom").performClick()
                onNodeWithTag("camera-zoom-panel").assertIsDisplayed()
                capture("zoom")
                onNodeWithTag("camera-zoom-reset").performClick()
                waitUntil(timeoutMillis = 3_000) { model.cameraZoom.state.value.hundredths == 100 && !model.cameraZoom.state.value.busy }
                onNodeWithTag("camera-zoom").performClick()
                capture("1x"); assertHudFit()
                onNodeWithTag("push-to-talk-button").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                onNodeWithTag("aim-gyro-toggle").assertDoesNotExist()
                if (width == 844 && language == "zh" && fontScale == 1f) {
                    onNodeWithTag("remote-gear").performClick()
                    capture("gear")
                    onNodeWithTag("remote-gear-3").performClick()
                }
                onNodeWithTag("cockpit-tools").performClick()
                onNodeWithTag("tracking-start").assertIsEnabled()
                onNodeWithTag("aim-gyro-toggle").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                if (language == "en" && fontScale > 1f) {
                    onNodeWithTag("vision-tools").performClick()
                    onNodeWithTag("vision-start-aim").assertIsDisplayed()
                    onNodeWithTag("vision-start-lines").assertIsDisplayed()
                }
                capture("tools")
            } finally { model.close(); Localization.initialize("zh", null) }
        }
}
