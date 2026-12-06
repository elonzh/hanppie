package cn.elonzh.hanppie

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.content.IntentFilter
import android.provider.Settings
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import androidx.test.platform.app.InstrumentationRegistry

/** Exercises only local UI; never discovers, connects to, or moves a robot. */
class PhoneUiTest {
    private val localeRule = TestLocaleRule()
    val rule = createAndroidComposeRule<MainActivity>()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(localeRule).around(rule)

    @Test fun phonePagesAndKeyboard() {
        rule.onNodeWithTag("device-page").assertIsDisplayed()
        rule.onNodeWithTag("bottom-navigation").assertIsDisplayed()
        rule.onNodeWithText("自动连接").assertIsDisplayed()
        screenshot("device")
        rule.onNodeWithContentDescription("设置").performClick()
        rule.onNodeWithTag("bottom-navigation").assertIsDisplayed()
        rule.onNodeWithTag("settings-category-general").performClick()
        rule.onNodeWithTag("language-selector").performClick()
        rule.onNodeWithTag("language-en").performScrollTo().performClick()
        rule.onNodeWithText("Language", substring=false).assertIsDisplayed()
        screenshot("settings-english")
        rule.onNodeWithTag("language-selector").performClick()
        rule.onNodeWithTag("language-zh").performScrollTo().performClick()
        rule.onNodeWithText("语言", substring=false).assertIsDisplayed()
        rule.onNodeWithContentDescription("脚本").performClick()
        rule.onNodeWithTag("script-new").performClick()
        rule.onNodeWithTag("script-editor").performTextReplacement("def start():\n    print('Hello robot')")
        rule.onNodeWithText("新脚本 · 未保存").assertExists()
        screenshot("script-keyboard")
        rule.runOnUiThread { rule.activity.window.insetsController?.hide(android.view.WindowInsets.Type.ime()) }
        rule.waitUntil(5000) { rule.onAllNodesWithTag("navigate-4").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("navigate-4").performClick()
        rule.onNodeWithTag("settings-category-about").performScrollTo().performClick()
        rule.onNodeWithTag("about-diagnostics").performClick()
        rule.onNodeWithText("暂无记录").assertIsDisplayed()
        screenshot("diagnostics")
        rule.onNodeWithTag("debug-back").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithTag("navigate-3").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("navigate-3").performClick()
        if (rule.onAllNodesWithTag("chat-index-start").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("chat-index-start").performClick()
        }
        rule.onNodeWithTag("chat-input").assertIsDisplayed()
        rule.onNodeWithContentDescription("语音输入").assertDoesNotExist()
        screenshot("chat")
        if (rule.onAllNodesWithTag("chat-back").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("chat-back").performClick()
        }
        rule.waitUntil(5000) { rule.onAllNodesWithTag("navigate-1").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("navigate-1").performClick()
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        rule.waitUntil(5000) { rule.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        rule.onNodeWithText("新脚本 · 未保存").assertExists()
        rule.onNodeWithTag("script-editor").assertIsDisplayed()
        screenshot("script-landscape")
        rule.runOnUiThread { rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    @Test fun directModeOpensSystemWifiSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        rule.onNodeWithTag("connection-status").performClick()
        rule.onNodeWithTag("connection-guide").assertIsDisplayed().performClick()
        rule.onNodeWithTag("direct-mode").performClick()
        rule.onNodeWithText("切换为直连模式").assertIsDisplayed()
        val monitor = instrumentation.addMonitor(IntentFilter(Settings.ACTION_WIFI_SETTINGS), null, true)
        try {
            rule.onNodeWithTag("open-wifi-settings").performScrollTo().performClick()
            rule.waitUntil(5_000) { monitor.hits == 1 }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test fun systemBackReturnsFromUnmodifiedPresetWithoutDiscardDialog() {
        rule.onNodeWithContentDescription("脚本").performClick()
        rule.onNodeWithTag("script-preset-music-sprinkler").performScrollTo().performClick()
        rule.onNodeWithTag("script-editor").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.onNodeWithTag("script-library").assertIsDisplayed()
        rule.onNodeWithText("替换未保存的脚本？").assertDoesNotExist()
    }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        // Compose idle does not wait for SurfaceFlinger rotation/page animations.
        Thread.sleep(700)
        rule.waitForIdle()
        captureActivityScreenshot(name)
    }
}
