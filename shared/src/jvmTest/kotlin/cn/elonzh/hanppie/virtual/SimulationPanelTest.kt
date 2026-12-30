package cn.elonzh.hanppie.virtual

import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import cn.elonzh.hanppie.ui.design.WorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SimulationPanelTest {
    @Test fun compactEnglish() = exercise(432, 440, "en")
    @Test fun regularChinese() = exercise(478, 838, "zh")

    private fun exercise(width: Int, height: Int, language: String) =
        runDesktopComposeUiTest(width = width, height = height) {
            val previous = Localization.choice
            val system = Localization.systemLanguageTag
            val sim = Simulation()
            sim.attach(this)
            fun click(tag: String) = onNodeWithTag("sim-$tag").performScrollTo().assertIsDisplayed().performClick()
            try {
                Localization.initialize(language, language)
                setContent { WorkbenchTheme { SimulationPanel(sim, false, false, false) {} } }
                onNodeWithText(if (language == "en") "Pause" else "暂停").assertExists()
                click("low-battery")
                runOnIdle { assertEquals(8, sim.state.value.conditions.battery) }
                click("pause")
                click("step")
                runOnIdle { assertEquals(1L, sim.state.value.tick) }
                click("video")
                runOnIdle { assertTrue(sim.state.value.conditions.videoLost) }
                click("record")
                click("pause")
                click("step")
                click("record")
                click("reset")
                runOnIdle { assertFalse(sim.state.value.conditions.videoLost) }
                click("replay")
                onNodeWithTag("sim-video").assertIsNotEnabled()
                click("pause")
                click("step")
                runOnIdle {
                    assertTrue(sim.state.value.conditions.videoLost)
                    assertTrue(sim.state.value.paused)
                    assertEquals(RunMode.LIVE, sim.state.value.mode)
                }
            } finally {
                Localization.initialize(system, previous)
            }
        }
}
