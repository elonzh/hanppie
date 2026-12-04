package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import kotlin.test.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class RemoteHudUiTest {
    @get:Rule val rule = createComposeRule()

    @Before fun initializeLanguage() { Localization.initialize("zh", "zh") }

    @Test fun gearButtonPreviewsDragAndCommitsOnReleaseOrExplicitTap() {
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(connected = true)
        model.remoteEnabled.value = true
        try {
            rule.setContent { TestWorkbenchTheme {
                Box(Modifier.requiredSize(740.dp, 480.dp)) { RemotePage(model, videoContent = {}, manageSession = false) }
            } }
            val gear = rule.onNodeWithTag("remote-gear").assertHasClickAction().assertHeightIsAtLeast(48.dp)
            gear.performTouchInput { down(center); moveTo(center + Offset(3 * width.toFloat(), 0f)) }
            rule.onNodeWithTag("remote-gear-picker").assertIsDisplayed()
            assertEquals(3, model.driveGear.value)
            gear.performTouchInput { up() }
            assertEquals(4, model.driveGear.value)
            rule.onNodeWithTag("remote-gear-picker").assertDoesNotExist()
            gear.performTouchInput { click(center) }
            rule.onNodeWithTag("remote-gear-2").performTouchInput { click(center) }
            assertEquals(2, model.driveGear.value)
        } finally { model.close() }
    }

    @Test fun telemetryWidthIsStableAcrossSignalChanges() {
        val model = testConsoleModel()
        try {
            rule.setContent { TestWorkbenchTheme {
                Box(Modifier.requiredSize(740.dp, 480.dp)) { RemotePage(model, videoContent = {}, manageSession = false) }
            } }
            val telemetry = rule.onNodeWithTag("remote-telemetry")
            val width = telemetry.fetchSemanticsNode().boundsInRoot.width
            val initialGap = rule.onNodeWithTag("recenter-gimbal").fetchSemanticsNode().boundsInRoot.left -
                rule.onNodeWithTag("remote-signal").fetchSemanticsNode().boundsInRoot.right
            for ((raw, label) in listOf(null to "未知", 9 to "弱", 29 to "中", 60 to "强", 100 to "强")) {
                rule.runOnIdle { model.state.value = model.state.value.copy(signalQuality = raw) }
                rule.onNodeWithTag("remote-signal").assertContentDescriptionEquals("信号强度 $label")
                rule.onNodeWithText(label).assertDoesNotExist()
                rule.onNodeWithTag("remote-signal").assertWidthIsEqualTo(18.dp)
                val signal = rule.onNodeWithTag("remote-signal").fetchSemanticsNode().boundsInRoot
                val heading = rule.onNodeWithTag("recenter-gimbal").fetchSemanticsNode().boundsInRoot
                assertEquals(initialGap, heading.left - signal.right)
                assertEquals(width, telemetry.fetchSemanticsNode().boundsInRoot.width)
            }
            for ((battery, yaw) in listOf(null to null, 5 to 0.0, 42 to -9.0, 100 to 180.0, 99 to -359.0)) {
                rule.runOnIdle {
                    model.state.value = model.state.value.copy(
                        connected = battery != null,
                        battery = battery,
                        gimbal = yaw?.let { cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry(0.0, 0.0, it, 0.0, 0) },
                    )
                }
                rule.waitForIdle()
                assertEquals(width, telemetry.fetchSemanticsNode().boundsInRoot.width)
            }
        } finally { model.close() }
    }

    @Test fun fireOnlyHighlightsWhilePressedAndInactiveButtonsKeepTheirColors() {
        val model = testConsoleModel()
        val controller = object : ConsoleController by model {
            override fun startFiring() = Unit
            override fun fireSelected() = Unit
        }
        try {
            rule.setContent { TestWorkbenchTheme {
                Box(Modifier.requiredSize(740.dp, 480.dp)) { RemotePage(controller, videoContent = {}, manageSession = false) }
            } }
            rule.runOnIdle { model.remoteEnabled.value = true }
            val fire = rule.onNodeWithContentDescription("红外开火")
            val ammo = rule.onNodeWithContentDescription("切换弹药")
            fun color(node: SemanticsNodeInteraction) = node.captureToImage().toPixelMap().let { it[it.width / 2 + 14, it.height / 2] }
            val idle = color(fire)
            val idleAmmo = color(ammo)
            val fireBounds = fire.fetchSemanticsNode().boundsInRoot
            val ammoBounds = ammo.fetchSemanticsNode().boundsInRoot
            assertEquals(ammoBounds.width, ammoBounds.height)
            assertTrue(ammoBounds.center.x > 740f * .6f, "Ammo should sit to the right of the muzzle")
            assertTrue(ammoBounds.bottom + 20f <= fireBounds.top || ammoBounds.right + 20f <= fireBounds.left, "Ammo should be separated from firing")
            fire.performTouchInput { down(center) }
            assertNotEquals(idle, color(fire))
            fire.performTouchInput { up() }
            assertEquals(idle, color(fire))
            rule.runOnIdle { model.setForeground(false) }
            fire.assertIsNotEnabled(); ammo.assertIsNotEnabled()
            assertEquals(idle, color(fire))
            assertEquals(idleAmmo, color(ammo))
            rule.runOnIdle { model.setForeground(true); model.remoteEnabled.value = true }
            val before = ammo.captureToImage().toPixelMap()
            ammo.performClick()
            assertTrue(model.gelSelected.value)
            val after = ammo.captureToImage().toPixelMap()
            assertTrue((0 until before.width).any { x -> (0 until before.height).any { y -> before[x,y] != after[x,y] } })
            rule.onNodeWithText("红外").assertDoesNotExist()
            rule.onNodeWithText("水弹").assertDoesNotExist()
        } finally { model.close() }
    }

    @Test fun compactPhoneLandscapeHudHasNoOverlaps() {
        for ((width, height) in listOf(640 to 360, 822 to 369)) {
            val model = testConsoleModel()
            model.state.value = model.state.value.copy(connected = true, battery = 74, signalQuality = 80)
            try {
                rule.setContent { TestWorkbenchTheme {
                    Box(Modifier.requiredSize(width.dp, height.dp)) {
                        RemotePage(model, onBack = {}, videoContent = {}, manageSession = false)
                    }
                } }
                rule.runOnIdle { model.remoteEnabled.value = true }
                val telemetry = rule.onNodeWithTag("remote-telemetry").fetchSemanticsNode().boundsInRoot
                val media = rule.onNodeWithTag("remote-media-hud").fetchSemanticsNode().boundsInRoot
                val record = rule.onNodeWithTag("remote-record").fetchSemanticsNode().boundsInRoot
                val zoom = rule.onNodeWithTag("camera-zoom").fetchSemanticsNode().boundsInRoot
                val leftTouch = rule.onNodeWithTag("remote-touch-left").fetchSemanticsNode().boundsInRoot
                val rightTouch = rule.onNodeWithTag("remote-touch-right").fetchSemanticsNode().boundsInRoot
                val ammo = rule.onNodeWithTag("remote-ammo").fetchSemanticsNode().boundsInRoot
                val fire = rule.onNodeWithContentDescription("红外开火").fetchSemanticsNode().boundsInRoot
                assertTrue(telemetry.right <= media.left, "${width}x$height: telemetry overlaps media")
                assertEquals(telemetry.center.y, record.center.y, 1f)
                assertEquals(telemetry.center.y, zoom.center.y, 1f)
                assertFalse(record.overlaps(leftTouch), "${width}x$height: record overlaps left touch controls")
                assertFalse(zoom.overlaps(rightTouch), "${width}x$height: zoom overlaps right touch controls")
                rule.onNodeWithTag("onboard-capture-open").assertDoesNotExist()
                rule.onNodeWithTag("tracking-controls").assertDoesNotExist()
                assertTrue(leftTouch.left >= 40f, "${width}x$height: left stick too close to edge (${leftTouch.left})")
                assertTrue(width - rightTouch.right >= 40f, "${width}x$height: right stick too close to edge")
                assertTrue(ammo.right + 20f <= fire.left, "${width}x$height: ammo too close to fire")
                assertTrue(leftTouch.bottom <= height && rightTouch.bottom <= height, "${width}x$height: touch clipped")
            } finally { model.close() }
        }
    }

    @Test fun bottomButtonsStayFixedAcrossNoticesAndToolsPanelStaysCompact() {
        val speaker = object : SpeakerInput {
            override fun start(onReady: () -> Unit, onError: (Throwable) -> Unit) = Unit
            override suspend fun finish() = byteArrayOf()
            override fun cancel() = Unit
        }
        val gyro = object : cn.elonzh.hanppie.ui.robot.remote.input.AimGyroscope {
            override val available = true
            override fun start() = Unit
            override fun read() = null
            override fun stop() = Unit
        }
        val model = testConsoleModel(speakerInput = speaker)
        model.state.value = model.state.value.copy(connected = true, battery = 88, signalQuality = 80)
        model.remoteEnabled.value = true
        try {
            rule.setContent {
                androidx.compose.runtime.CompositionLocalProvider(
                    cn.elonzh.hanppie.ui.robot.remote.input.LocalAimGyroscope provides { gyro },
                ) {
                    TestWorkbenchTheme {
                        Box(Modifier.requiredSize(1024.dp, 600.dp)) {
                            RemotePage(model, onBack = {}, videoContent = {}, manageSession = false)
                        }
                    }
                }
            }
            val telemetry = rule.onNodeWithTag("remote-telemetry").fetchSemanticsNode().boundsInRoot
            assertEquals(512f, telemetry.center.x, 8f, "Telemetry should sit dead-center when wide bar has space")

            // Video toggle is removed from the cockpit top bar; zoom button matches circular HUD icons (48x48 touch box).
            rule.onNodeWithTag("remote-video-toggle").assertDoesNotExist()
            val zoomBounds = rule.onNodeWithTag("camera-zoom").fetchSemanticsNode().boundsInRoot
            assertEquals(zoomBounds.width, zoomBounds.height, 1f, "Zoom button should match circular HUD icon dimensions")

            // Gyro toggle lives inside the Tools menu instead of cluttering the bottom-right area.
            rule.onNodeWithTag("aim-gyro-toggle").assertDoesNotExist()
            val micBefore = rule.onNodeWithTag("push-to-talk-button").fetchSemanticsNode().boundsInRoot

            rule.runOnIdle {
                model.gunCooling.value = cn.elonzh.hanppie.robot.remote.GunCoolingState(heatRaw = 800, fresh = true)
            }
            rule.onNodeWithTag("gun-cooling").assertIsDisplayed()
            assertEquals(micBefore, rule.onNodeWithTag("push-to-talk-button").fetchSemanticsNode().boundsInRoot)

            rule.onNodeWithTag("cockpit-tools").performClick()
            val toolsPanel = rule.onNodeWithTag("cockpit-tools-panel").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(toolsPanel.width <= 230f, "Tools panel should stay compact instead of stretching to 360dp, got ${toolsPanel.width}")
            rule.onNodeWithTag("aim-gyro-toggle").assertIsDisplayed()
            // Tapping blank space dismisses the open popover.
            rule.onNodeWithTag("cockpit-overlay-scrim").performTouchInput { click(Offset(100f, 200f)) }
            rule.onNodeWithTag("cockpit-tools-panel").assertDoesNotExist()
        } finally { model.close() }
    }
}
