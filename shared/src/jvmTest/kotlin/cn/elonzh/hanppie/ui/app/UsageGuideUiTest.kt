package cn.elonzh.hanppie.ui.app

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.guide.*
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.settings.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Real Console routes and controllers. The home GPU renderer is omitted; no robot is connected. */
@OptIn(ExperimentalTestApi::class)
class UsageGuideUiTest {
    @Test fun compactLandscape() = scenario(844, 390, "zh", 1f, false)
    @Test fun mediumDarkLandscape() = scenario(1024, 768, "zh", 1f, true)
    @Test fun desktopLandscape() = scenario(1280, 720, "zh", 1f, false)
    @Test fun largeChineseLandscape() = scenario(844, 390, "zh", 1.4f, true)
    @Test fun largeEnglishLandscape() = scenario(844, 390, "en", 1.4f, true)

    @Test fun destinationActionsUseExistingRoutesWithoutStartingControl() = runDesktopComposeUiTest(width = 1024, height = 768) {
        Localization.initialize("zh", "zh")
        val model = testConsoleModel()
        data class DestinationCase(val topic: GuideTopic, val target: String, val page: String, val back: String?)
        val destinations = listOf(
            DestinationCase(GuideTopic.CONNECTION, "CONNECTION", "connection-guide-page", "connection-guide-back"),
            DestinationCase(GuideTopic.DRIVING, "ROBOT", "device-page", null),
            DestinationCase(GuideTopic.MEDIA, "ALBUM", "robot-album-page", "album-back"),
            DestinationCase(GuideTopic.SCRIPTS, "SCRIPTS", "script-library", null),
            DestinationCase(GuideTopic.MAINTENANCE, "HEALTH", "settings-detail-robot", null),
            DestinationCase(GuideTopic.MAINTENANCE, "ADDRESSING", "robot-addressing-page", "addressing-back"),
            DestinationCase(GuideTopic.MAINTENANCE, "CALIBRATION", "robot-calibration-page", "calibration-back"),
            DestinationCase(GuideTopic.MAINTENANCE, "FIRMWARE", "robot-firmware-page", "firmware-back"),
            DestinationCase(GuideTopic.MAINTENANCE, "ARM", "arm-page", "arm-back"),
        )
        try {
            waitUntil(timeoutMillis = 5_000) { !model.settingsBusy.value }
            setContent { TestWorkbenchTheme { Console(model, remember { mutableStateOf(EditorDocument()) }) } }
            for (destination in destinations) {
                onNodeWithTag("home-user-guide").performClick()
                onNodeWithTag("usage-guide-topic-${destination.topic.name}").performScrollTo().performClick()
                onNodeWithTag("usage-guide-open-${destination.target}").performScrollTo().performClick()
                onNodeWithTag(destination.page).assertIsDisplayed()
                assertFalse(model.remoteEnabled.value)
                assertFalse(model.state.value.connected)
                if (destination.back != null) {
                    onNodeWithTag(destination.back).performClick()
                    onNodeWithTag("usage-guide-page").assertIsDisplayed()
                    onNodeWithTag("usage-guide-back").performClick()
                } else if (destination.target != "ROBOT") {
                    onNodeWithTag("navigate-0").performClick()
                }
                onNodeWithTag("home-user-guide").assertIsDisplayed()
            }
        } finally { model.close(); Localization.initialize("zh", null) }
    }

    private fun scenario(width: Int, height: Int, language: String, scale: Float, dark: Boolean) =
        runDesktopComposeUiTest(width = width, height = height) {
            Localization.initialize(language, language)
            val model = testConsoleModel()
            val document = mutableStateOf(EditorDocument(source = "print('retained draft')"))
            val appearance = AppearanceController(AppearanceSettings(if (dark) NightMode.DARK else NightMode.LIGHT))
            val prefix = "guides-$width-$height-$language-$scale-${if (dark) "dark" else "light"}"
            val wide = width - 32 >= 720 * scale
            fun capture(name: String) {
                waitForIdle()
                val image = onRoot().captureToImage()
                val pixels = IntArray(image.width * image.height); image.readPixels(pixels)
                val bitmap = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
                bitmap.setRGB(0, 0, image.width, image.height, pixels, 0, image.width)
                val file = File("build/reports/ui/$prefix-$name.png"); file.parentFile.mkdirs(); ImageIO.write(bitmap, "png", file)
            }
            try {
                waitUntil(timeoutMillis = 5_000) { !model.settingsBusy.value }
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                        TestWorkbenchTheme(appearance) { Console(model, document) }
                    }
                }
                onNodeWithTag("home-user-guide").assertIsDisplayed(); capture("home")
                onNodeWithTag("home-user-guide").performClick()
                onNodeWithTag("usage-guide-page").assertIsDisplayed(); capture("index")
                for (topic in GuideTopic.entries) {
                    onNodeWithTag("usage-guide-topic-${topic.name}").performScrollTo().performClick()
                    topic.sections.forEachIndexed { idx, section ->
                        onNodeWithTag("usage-guide-section-title-$idx").performScrollTo().assertTextEquals(tr(section.title))
                        onNodeWithTag("usage-guide-section-body-$idx").performScrollTo().assertTextEquals(tr(section.body))
                        section.destination?.let { target ->
                            onNodeWithTag("usage-guide-open-${target.name}").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                        }
                    }
                    if (topic == GuideTopic.CONNECTION) {
                        capture("connection")
                        onNodeWithTag("usage-guide-open-CONNECTION").performScrollTo().performClick()
                        onNodeWithTag("connection-guide-page").assertIsDisplayed(); capture("connection-handoff")
                        onNodeWithTag("connection-guide-back").performClick()
                        onNodeWithTag("usage-guide-page").assertIsDisplayed()
                    }
                    if (topic == GuideTopic.MAINTENANCE) capture("maintenance")
                    if (!wide) onNodeWithTag("usage-guide-back").performClick()
                }
                onNodeWithTag("usage-guide-back").performClick()
                onNodeWithTag("home-user-guide").assertIsDisplayed()
                onNodeWithTag("navigate-4").performClick()
                onNodeWithTag("settings-category-about").performScrollTo().performClick()
                onNodeWithTag("about-user-guide").assertIsDisplayed(); capture("about-entry")
                onNodeWithTag("about-user-guide").performClick()
                onNodeWithTag("usage-guide-topic-CONNECTION").assertIsDisplayed()
                onNodeWithTag("usage-guide-back").performClick()
                onNodeWithTag("about-user-guide").assertIsDisplayed()
                assertEquals("print('retained draft')", document.value.source)
                assertFalse(model.remoteEnabled.value)
                assertFalse(model.state.value.connected)
                assertTrue(model.remoteInput.value.all { it == 0.0 })
            } finally { model.close(); Localization.initialize("zh", null) }
        }
}
