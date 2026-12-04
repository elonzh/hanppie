package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.Console
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.remote.HeadingIndicator
import cn.elonzh.hanppie.ui.robot.remote.RemotePage
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.settings.AppearanceController
import cn.elonzh.hanppie.ui.settings.AppearanceSettings
import cn.elonzh.hanppie.ui.settings.NightMode
import cn.elonzh.hanppie.ui.settings.RemoteLedColorPicker
import cn.elonzh.hanppie.ui.settings.RobotLedColor
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/** Use real test surface sizes: requiredSize alone crops oversized desktop screenshots. */
@OptIn(ExperimentalTestApi::class)
class DesignUiTest {
    @Test fun ledColorPickerAtPhoneWidth() = runDesktopComposeUiTest(width = 320, height = 640) {
        Localization.initialize("zh", null)
        val color = mutableStateOf(RobotLedColor(255, 0, 0))
        setContent { TestWorkbenchTheme {
            RemoteLedColorPicker("待机", "test-led", color.value, androidx.compose.ui.Modifier) { color.value = it }
        } }
        onNodeWithTag("test-led").performClick()
        onNodeWithTag("led-brightness").performTouchInput { swipe(center.copy(x = width - 12f, y = height - 24f), center.copy(x = width * 0.5f, y = height - 24f)) }
        onNodeWithText("取消").performClick()
        runOnIdle { assertEquals(RobotLedColor(255, 0, 0), color.value) }
        onNodeWithTag("test-led").performClick()
        onNodeWithTag("led-color-apply").assertIsDisplayed().performClick()
        runOnIdle { assertEquals(RobotLedColor(255, 0, 0), color.value) }
        onNodeWithTag("test-led").performClick()
        onNodeWithTag("led-brightness").performTouchInput { swipe(center.copy(x = width - 12f, y = height - 24f), center.copy(x = width * 0.5f, y = height - 24f)) }
        saveDesignSnapshot("led-color-picker-phone", onAllNodes(isRoot()).onLast(), 320, 640)
        onNodeWithTag("led-color-apply").performClick()
        runOnIdle {
            assertTrue(color.value.red in 1..254)
            assertEquals(0, color.value.green)
            assertEquals(0, color.value.blue)
        }
    }

    @Test fun cameraFixedTopViews() = runDesktopComposeUiTest(width = 640, height = 160) {
        setContent {
            TestWorkbenchTheme {
                androidx.compose.foundation.layout.Row(
                    androidx.compose.ui.Modifier
                        .background(HanppieDesignTokens.RemoteHudSurface).fillMaxSize(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    HeadingIndicator(90.0)
                    HeadingIndicator(0.0)
                    HeadingIndicator(-90.0)
                }
            }
        }
        saveDesignSnapshot("camera-fixed-top-views", onRoot(), 640, 160)
    }

    @Test fun desktopNavigationConnectionAndScrollableLogs() = runDesktopComposeUiTest(width = 1040, height = 700) {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            busy = true,
            connecting = true,
            statusMessage = uiText(Res.string.automatically_finding_robot),
            logs = (0..150).map { "测试日志 $it" },
        )
        try {
            setContent { TestWorkbenchTheme { Console(model, mutableStateOf(EditorDocument())) } }
            onNodeWithTag("connection-status").assertTextContains("连接中")
            onNodeWithTag("cancel-connect").assertIsDisplayed()
            onNodeWithText("正在自动识别并连接机器人…", substring = false).assertDoesNotExist()
            saveDesignSnapshot("desktop-device-connecting", onRoot(), 1040, 700)
            runOnIdle { model.state.value = model.state.value.copy(
                busy = false,
                connecting = false,
                statusMessage = uiText(Res.string.disconnected),
            ) }
            waitForIdle()
            for (index in listOf(0, 1, 3, 5, 4)) {
                onNodeWithTag("navigate-$index").assertIsDisplayed()
            }
            onNodeWithTag("companion-stage").assertIsDisplayed()
            onNodeWithTag("connection-status").performClick()
            onNodeWithText("连接状态").assertIsDisplayed()
            runOnIdle { model.state.value = model.state.value.copy(connected = true, statusMessage = uiText(Res.string.connected), connectedAddress = "192.0.2.1", battery = 72, signalQuality = 80) }
            waitUntil(timeoutMillis = 3_000) { onAllNodesWithText("192.0.2.1").fetchSemanticsNodes().isNotEmpty() }
            saveDesignSnapshot("connection-details", onAllNodes(isRoot()).onLast(), 1040, 700)
            runOnIdle { model.state.value = model.state.value.copy(connected = false, statusMessage = uiText(Res.string.disconnected), connectedAddress = null, battery = null, signalQuality = null) }
            waitUntil(timeoutMillis = 3_000) { onAllNodesWithText("添加或更换机器人").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("connection-manual").assertDoesNotExist()
            onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(4f, 4f)) }
            onNodeWithContentDescription("脚本").performClick()
            onNodeWithTag("connection-status").performClick()
            onNodeWithText("连接状态").assertIsDisplayed()
            onAllNodesWithText("添加或更换机器人").onLast().assertIsDisplayed()
            onAllNodes(isRoot()).onLast().performTouchInput { click(Offset(4f, 4f)) }
            onNodeWithTag("navigate-2").assertDoesNotExist()
            onNodeWithTag("navigate-4").performClick()
            onNodeWithTag("settings-category-about").performScrollTo().performClick()
            onNodeWithTag("about-diagnostics").assertIsDisplayed().performClick()
            onNodeWithTag("debug-back").assertIsDisplayed()
            onNodeWithTag("diagnostic-scrollbar").assertIsDisplayed()
            onNodeWithTag("diagnostic-output").performScrollToIndex(150)
            onNodeWithText("测试日志 150").assertIsDisplayed()
            saveDesignSnapshot("desktop-scrollable-logs", onRoot(), 1040, 700)
        } finally { model.close() }
    }

    @Test fun headingChangesNeverResizeTelemetry() = runDesktopComposeUiTest(width = 740, height = 393) {
        val model = testConsoleModel()
        try {
            setContent { TestWorkbenchTheme { RemotePage(model) } }
            val original = onNodeWithTag("remote-telemetry").fetchSemanticsNode().boundsInRoot
            for (angle in listOf(0.0, 9.0, -10.0, 180.0, -359.0)) {
                runOnIdle { model.state.value = model.state.value.copy(gimbal = cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry(0.0, 0.0, angle, 0.0, 0)) }
                waitForIdle()
                assertEquals(original.width, onNodeWithTag("remote-telemetry").fetchSemanticsNode().boundsInRoot.width)
            }
        } finally { model.close() }
    }

    @Test fun minimumDesktopContentFits() = runDesktopComposeUiTest(width = 900, height = 572) {
        val model = testConsoleModel()
        try {
            setContent { TestWorkbenchTheme { Console(model, mutableStateOf(EditorDocument())) } }
            onNodeWithTag("connection-guide").assertDoesNotExist()
            onNodeWithContentDescription("设置").performClick()
            onNodeWithTag("settings-category-control").performScrollTo().performClick()
            onNodeWithTag("gimbal-sensitivity-selector").performScrollTo().assertIsDisplayed()
            saveDesignSnapshot("desktop-minimum-settings", onRoot(), 900, 572)
            onNodeWithContentDescription("设备").performClick()
            saveDesignSnapshot("desktop-minimum-device", onRoot(), 900, 572)
        } finally { model.close() }
    }

    @Test fun compactLandscapeWithLargeEnglishText() = runDesktopComposeUiTest(width = 740, height = 393) {
        Localization.initialize("en", null)
        val model = testConsoleModel()
        try {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.3f)) {
                    TestWorkbenchTheme(AppearanceController(AppearanceSettings(NightMode.LIGHT))) {
                        Console(model, mutableStateOf(EditorDocument()))
                    }
                }
            }
            onNodeWithTag("connection-guide").assertDoesNotExist()
            onNodeWithTag("manual-connect").assertDoesNotExist()
            assertTrue(onNodeWithTag("connection-status").fetchSemanticsNode().boundsInRoot.right <= 724f)
            saveDesignSnapshot("design-landscape-large-text", onRoot(), 740, 393)
            onNodeWithTag("connection-status").performClick()
            onNodeWithTag("connection-diagnostics").performClick()
            onNodeWithTag("manual-connect").assertIsDisplayed()
            onNode(hasContentDescription("Chat") and hasClickAction()).performClick()
            onNodeWithText("What would you like to do?").assertIsDisplayed()
            saveDesignSnapshot("design-chat-landscape-large-text", onRoot(), 740, 393)
        } finally { model.close(); Localization.initialize("zh", null) }
    }

    @Test fun wideDesktopKeepsContentCenteredInBothModes() = runDesktopComposeUiTest(width = 1440, height = 900) {
        Localization.initialize("en", null)
        val model = testConsoleModel()
        val appearance = AppearanceController(AppearanceSettings(NightMode.LIGHT))
        try {
            setContent { TestWorkbenchTheme(appearance) { Console(model, mutableStateOf(EditorDocument())) } }
            val page = onNodeWithTag("device-page").fetchSemanticsNode().boundsInRoot
            assertTrue(page.width <= HanppieDesignTokens.PageMaxWidth.value, "Wide home content stays within max readable width")
            assertTrue(page.left > 80f, "Wide home content sits beside the navigation rail and stays centered")
            saveDesignSnapshot("design-desktop-1440-light", onRoot(), 1440, 900)
            runOnIdle { appearance.update(AppearanceSettings(NightMode.DARK)) }
            saveDesignSnapshot("design-desktop-1440-dark", onRoot(), 1440, 900)
        } finally { model.close(); Localization.initialize("zh", null) }
    }

    @Test fun phonePortraitNavigationAndShortLandscapeRailAllDestinationsFit() = runDesktopComposeUiTest(width = 369, height = 822) {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(connected = true, battery = 77)
        try {
            setContent { TestWorkbenchTheme { Console(model, mutableStateOf(EditorDocument())) } }
            onNodeWithTag("device-page").assertIsDisplayed()
            onNodeWithTag("companion-stage").assertIsDisplayed()
            onNodeWithTag("enter-remote").assertIsDisplayed()
            onNodeWithTag("bottom-navigation").assertIsDisplayed()
            for (index in listOf(0, 1, 3, 5, 4)) {
                onNodeWithTag("navigate-$index").assertIsDisplayed()
            }
            saveDesignSnapshot("phone-portrait-home", onRoot(), 369, 822)
            onNodeWithTag("navigate-4").performClick()
            onNodeWithTag("bottom-navigation").assertIsDisplayed()
            onNodeWithTag("navigate-2").assertDoesNotExist()
            for (index in listOf(0, 1, 3, 5, 4)) {
                onNodeWithTag("navigate-$index").assertIsDisplayed()
            }
            onNodeWithTag("settings-category-general").assertIsDisplayed()
            onNodeWithTag("settings-category-control").assertIsDisplayed()
            saveDesignSnapshot("phone-portrait-settings", onRoot(), 369, 822)
            onNodeWithTag("settings-category-about").performScrollTo().performClick()
            onNodeWithTag("about-diagnostics").assertIsDisplayed().performClick()
            onNodeWithTag("debug-tabs").assertIsDisplayed()
            onNodeWithTag("debug-back").assertIsDisplayed().performClick()
            onNodeWithTag("about-diagnostics").assertIsDisplayed()
            onNodeWithContentDescription("对话").performClick()
            onNodeWithTag("chat-session-index").assertIsDisplayed()
            onNodeWithTag("bottom-navigation").assertIsDisplayed()
            onNodeWithTag("chat-input").assertDoesNotExist()
            saveDesignSnapshot("phone-portrait-chat-index", onRoot(), 369, 822)
            onNodeWithTag("new-conversation").performClick()
            onNodeWithTag("chat-input").assertIsDisplayed()
            onNodeWithTag("bottom-navigation").assertDoesNotExist()
            saveDesignSnapshot("phone-portrait-chat", onRoot(), 369, 822)
            onNodeWithTag("chat-back").performClick()
            onNodeWithTag("bottom-navigation").assertIsDisplayed()
            onNodeWithContentDescription("脚本").performClick()
            onNodeWithTag("script-library").assertIsDisplayed()
            saveDesignSnapshot("phone-portrait-script", onRoot(), 369, 822)
        } finally { model.close() }
    }

    @Test fun shortLandscapePhoneNavigationRailShowsAllFiveLabeledDestinations() = runDesktopComposeUiTest(width = 822, height = 369) {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        try {
            setContent { TestWorkbenchTheme { Console(model, mutableStateOf(EditorDocument())) } }
            onNodeWithTag("navigate-4").performClick()
            onNodeWithTag("navigate-2").assertDoesNotExist()
            for (index in listOf(0, 1, 3, 5, 4)) {
                val item = onNodeWithTag("navigate-$index").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(item.top >= 0f && item.bottom <= 369f, "Rail item $index clipped: $item")
            }
            saveDesignSnapshot("phone-landscape-settings-rail", onRoot(), 822, 369)
        } finally { model.close() }
    }

    @Test fun semanticTextColorsMeetWcagAaContrast() {
        fun relativeLuminance(color: androidx.compose.ui.graphics.Color): Double {
            fun linear(c: Float): Double = if (c <= 0.03928f) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
            return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
        }
        fun contrastRatio(fg: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color): Double {
            val l1 = maxOf(relativeLuminance(fg), relativeLuminance(bg))
            val l2 = minOf(relativeLuminance(fg), relativeLuminance(bg))
            return (l1 + 0.05) / (l2 + 0.05)
        }
        val light = hanppieSemanticColors(dark = false)
        val dark = hanppieSemanticColors(dark = true)
        assertTrue(contrastRatio(light.accentText, GraphiteOrangeLightColors.background) >= 4.5)
        assertTrue(contrastRatio(light.accentText, GraphiteOrangeLightColors.surfaceContainer) >= 4.5)
        assertTrue(contrastRatio(light.accentText, GraphiteOrangeLightColors.primaryVariant) >= 4.5)
        assertTrue(contrastRatio(light.accentText, GraphiteOrangeLightColors.secondaryContainer) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeLightColors.onSurface, GraphiteOrangeLightColors.background) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeLightColors.onSurfaceVariantSummary, GraphiteOrangeLightColors.background) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeLightColors.onSurface, light.stageWell) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeLightColors.onSurfaceVariantSummary, light.stageWell) >= 4.5)
        assertTrue(contrastRatio(dark.accentText, GraphiteOrangeDarkColors.background) >= 4.5)
        assertTrue(contrastRatio(dark.accentText, GraphiteOrangeDarkColors.surfaceContainer) >= 4.5)
        assertTrue(contrastRatio(dark.accentText, GraphiteOrangeDarkColors.primaryVariant) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeDarkColors.onSurface, GraphiteOrangeDarkColors.background) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeDarkColors.onSurfaceVariantSummary, GraphiteOrangeDarkColors.background) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeDarkColors.onSurface, dark.stageWell) >= 4.5)
        assertTrue(contrastRatio(GraphiteOrangeDarkColors.onSurfaceVariantSummary, dark.stageWell) >= 4.5)
    }
}

private fun saveDesignSnapshot(name: String, node: SemanticsNodeInteraction, width: Int, height: Int) {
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
