package cn.elonzh.hanppie

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain

/** Local chat behavior only; reply TTS is intentionally absent. */
class PhoneChatUiTest {
    private val localeRule = TestLocaleRule()
    val rule = createEmptyComposeRule()
    @get:Rule val rules: RuleChain = RuleChain.outerRule(localeRule).around(rule)
    private var activity: AutoCloseable? = null

    @Before fun launchActivity() { activity = launchMainActivityForTest() }
    @After fun closeActivity() { activity?.close(); activity = null }

    @Test fun chatPageAndKeyboard() {
        rule.onNodeWithTag("navigate-3").performClick()
        if (rule.onAllNodesWithTag("chat-index-start").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("chat-index-start").performClick()
        }
        rule.onNodeWithText("语音", substring = false).assertDoesNotExist()
        rule.onNodeWithContentDescription("语音输入").assertDoesNotExist()
        rule.onNodeWithTag("chat-input").assertIsDisplayed().performTextReplacement("你好，憨皮")
        rule.onNodeWithContentDescription("发送").assertIsDisplayed()
        screenshot("chat-keyboard")
        if (rule.onAllNodesWithTag("chat-back").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag("chat-back").performClick()
        }
        rule.waitUntil(5000) { rule.onAllNodesWithTag("navigate-4").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("navigate-4").performClick()
        rule.onNodeWithTag("settings-category-model").performScrollTo().performClick()
        rule.onNodeWithText("API Key").performScrollTo().assertIsDisplayed()
        screenshot("chat-settings")
        rule.onNodeWithTag("settings-back").performClick()
        rule.onNodeWithTag("settings-category-general").performScrollTo().performClick()
        rule.onNodeWithText("语音服务").assertDoesNotExist()
        rule.onNodeWithText("系统朗读设置").assertDoesNotExist()
    }

    private fun screenshot(name: String) {
        rule.waitForIdle()
        captureActivityScreenshot(name)
    }
}
