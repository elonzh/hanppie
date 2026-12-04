package cn.elonzh.hanppie.ui.chat

import ai.koog.agents.core.agent.execution.AgentExecutionInfo
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.MessagePart
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.*
import cn.elonzh.hanppie.agent.runtime.*
import cn.elonzh.hanppie.agent.tools.ExecuteLabPythonTool
import cn.elonzh.hanppie.ui.scripts.StoredScript
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.Console
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.*
import cn.elonzh.hanppie.ui.settings.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalTestApi::class)
class ChatPresentationUiTest {
    private val longReply = """
        # 会话记录 / [阅读指南](https://example.org/guide)

        一次对话可以包含正文、推理和工具结果。下面以离线记录为例，说明如何阅读并继续一条未完成的回答。

        ## 消息与状态

        > 输出达到长度上限时，已生成的正文仍然可以阅读和复制。

        ### 检查记录

        1. 展开思考过程，查看模型的说明。
        2. 在历史记录中找到对应的会话。

        #### 字段说明

        | 阶段 | 读取来源 | 持久化内容 | 状态说明 | 操作 |
        | --- | --- | --- | --- | --- |
        | 流式输出 | 当前会话 | 已确认的回答 | 接收模型返回的每一段文本 | 阅读 |
        | 恢复历史 | 本地记录 | 原始消息 | 重新打开后仍可阅读全文 | 继续生成 |

        ##### 示范代码

        ```python
        def summarize(records):
            return [record.title for record in records]
        ```

        ###### 阅读备注

        - 使用 `title` 查找本次对话的标题。
        - 旧消息可以从列表顶部加载。
    """.trimIndent()

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    @Test fun markdownLayoutAndDesktopReadingSample() = runDesktopComposeUiTest(width = 1240, height = 920) {
        Localization.initialize("zh", "zh")
        val model = testConsoleModel()
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready }
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(lines = listOf(ChatLine(ChatRole.ASSISTANT, longReply))) }
            setContent { TestWorkbenchTheme {
                Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.background).padding(20.dp)) { ChatPage(model) }
            } }
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("阅读备注", substring = true).fetchSemanticsNodes().isNotEmpty() }
            val titles = listOf("会话记录 /", "消息与状态", "检查记录", "字段说明", "示范代码", "阅读备注")
            val layouts = titles.map { onNodeWithText(it, substring = true, useUnmergedTree = true).textLayout() }
            assertEquals(listOf(20,18,16,15,14,13).map { it.sp }, layouts.map { it.layoutInput.style.fontSize })
            assertEquals(listOf(28,25,22,21,20,19).map { it.sp }, layouts.map { it.layoutInput.style.lineHeight })
            val body = onNodeWithText("一次对话可以包含", substring = true, useUnmergedTree = true).textLayout()
            assertEquals(14.sp, body.layoutInput.style.fontSize)
            assertEquals(22.sp, body.layoutInput.style.lineHeight)
            val heading = layouts.first().layoutInput.text
            val link = heading.getLinkAnnotations(0, heading.length).single()
            assertEquals(TextUnit.Unspecified, link.item.styles?.style?.fontSize)
            assertTrue(heading.spanStyles.filter { it.start < link.end && it.end > link.start }
                .all { it.item.fontSize == TextUnit.Unspecified || it.item.fontSize == 20.sp })
            val code = onNodeWithText("def summarize", substring = true, useUnmergedTree = true).textLayout()
            assertEquals(13.5.sp, code.layoutInput.style.fontSize)
            assertEquals(20.sp, code.layoutInput.style.lineHeight)
            val bitmap = onRoot().captureToImage()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.readPixels(pixels)
            val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
            val path = File("build/reports/ui/chat-markdown-reading-desktop.png")
            path.parentFile.mkdirs()
            assertTrue(ImageIO.write(image, "png", path))
        } finally { model.close(); Localization.initialize("zh", null) }
    }

    @Test fun streamingReplacesShrinksClearsAndStartsANewStream() = runDesktopComposeUiTest {
        var content by mutableStateOf("Original")
        var stream by mutableIntStateOf(1)
        setContent { TestWorkbenchTheme { StreamingReply(content, stream) } }
        for (next in listOf("Original", "Orig", "Different", "", "Again", "Again plus")) {
            runOnIdle { content = next }
            if (next.isEmpty()) onNodeWithText("Different").assertDoesNotExist()
            else waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(next, useUnmergedTree = true).fetchSemanticsNodes().size == 1 }
            onNodeWithText("Originalent").assertDoesNotExist()
        }
        runOnIdle { stream++; content = "Independent" }
        onNodeWithText("Independent").assertExists()
        onNodeWithText("Again plus").assertDoesNotExist()
    }

    @Test fun rawSourceIsIdenticalInApprovalAcceptedAndToolDetailViews() = runDesktopComposeUiTest {
        val source = "def start():\n    value = \"\"\"first\n```\n[reference](https://example.org)\n\"\"\"\n\n    return value  \n\n"
        val args = buildJsonObject { put("source", source) }.toString()
        val model = testConsoleModel()
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready }
            setContent { TestWorkbenchTheme { ChatPage(model) } }
            val script = StoredScript("script", "Snapshot", source, 1, 1)
            val tool = ExecuteLabPythonTool({ script }) { error("A preview must not execute the script") }
            val prepared = runBlocking { tool.prepareApproval(ExecuteLabPythonTool.Args(script.id)) }
            val call = MessagePart.Tool.Call("call", ExecuteLabPythonTool.NAME, """{"scriptId":"script"}""")
            fun checkSource() {
                val layout = onNodeWithTag("chat-python-source", useUnmergedTree = true).textLayout()
                assertEquals(source, layout.layoutInput.text.text)
                assertTrue(layout.layoutInput.text.spanStyles.isNotEmpty())
                assertTrue(layout.layoutInput.text.getLinkAnnotations(0, source.length).isEmpty())
            }
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(
                phase = ChatPhase.RUNNING, approval = ToolApproval(call, prepared.preview, scriptInfo = prepared.scriptInfo)) }
            onNodeWithText("Snapshot").assertIsDisplayed()
            checkSource()
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(
                phase = ChatPhase.IDLE, approval = null, lines = listOf(ChatLine(ChatRole.SCRIPT, prepared.preview, scriptInfo = prepared.scriptInfo))) }
            checkSource()
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(lines = listOf(ChatLine(ChatRole.TOOL, toolCall = MessagePart.Tool.Call("save", "save_lab_script", args)))) }
            onNodeWithTag("tool-message-header-save_lab_script").performClick()
            checkSource()
        } finally { model.close() }
    }

    @Test fun reasoningExpansionSurvivesTheFinalMessageAndASecondRoundStartsCollapsed() = runDesktopComposeUiTest {
        val model = testConsoleModel()
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready }
            setContent { TestWorkbenchTheme { ChatPage(model) } }
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(phase = ChatPhase.RUNNING,
                streamSequence = 1, streamMessageId = "event", streamingReasoning = "first thought") }
            onNodeWithTag("chat-reasoning-toggle").assertHeightIsAtLeast(48.dp).performClick()
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(phase = ChatPhase.IDLE,
                streamingReasoning = "", lines = listOf(ChatLine(ChatRole.REASONING, "first thought", id = "event/reasoning"))) }
            onNodeWithText("first thought").assertIsDisplayed()
            runOnIdle { model.chat.state.value = model.chat.state.value.copy(phase = ChatPhase.RUNNING,
                streamSequence = 2, streamMessageId = "next", streamingReasoning = "second thought") }
            onNodeWithText("first thought").assertIsDisplayed()
            onNodeWithText("second thought").assertDoesNotExist()
        } finally { model.close() }
    }

    @Test fun pagingPreservesTheFirstReadingRowAndContinuationUsesTheSourceSession() = runDesktopComposeUiTest(width = 900, height = 620) {
        val history = TestSessionHistory()
        val info = AgentExecutionInfo(null, "fixture")
        val id = runBlocking {
            val id = history.create("Reading session").id
            repeat(255) { i -> history.append(id, MessageEvent("event-$i","prior",i.toLong(),info,
                prompt("history") { system("Row $i") }.messages.single())) }
            history.append(id, AgentExecutionFailedEvent("partial","previous",256,info,"length",IncompleteReason.LENGTH,
                prompt("partial") { assistant("partial answer") }.messages.single() as ai.koog.prompt.message.Message.Assistant))
            id
        }
        var requests = 0
        val model = testConsoleModel(sessionHistory = history, createAgentHttpClient = {
            HttpClient(MockEngine) { engine { addHandler {
                requests++
                respond("data: {\"choices\":[{\"delta\":{\"content\":\"continued\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n",
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.EventStream.toString()))
            } } }
        })
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready && !model.settingsBusy.value }
            var settingsOpened = false
            setContent { TestWorkbenchTheme { ChatPage(model, onSettings = { settingsOpened = true }) } }
            onNodeWithTag("chat-continue").performClick()
            assertTrue(settingsOpened)
            assertEquals(0, requests)
            runOnIdle { model.modelSettings.value = ModelSettings(apiKey = "offline-fixture") }
            val list = onNodeWithTag("chat-messages")
            list.performScrollToIndex(0)
            val anchor = model.chat.state.value.lines.first().text
            val previousTop = onNodeWithText(anchor).fetchSemanticsNode().boundsInRoot.top
            onNodeWithTag("chat-load-older").assertHeightIsAtLeast(48.dp).performClick()
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready && !model.chat.state.value.hasOlderMessages }
            val restoredTop = onNodeWithText(anchor).fetchSemanticsNode().boundsInRoot.top
            assertEquals(previousTop, restoredTop, 2f)
            list.performScrollToIndex(0)
            onNodeWithText("Row 0").assertIsDisplayed()
            list.performScrollToKey("chat-continue")
            onNodeWithTag("chat-continue").assertHeightIsAtLeast(48.dp).performClick()
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready && model.chat.state.value.continuationRunId == null }
            assertEquals(id, model.chat.state.value.sessionId)
            assertEquals(1, requests)
            onNodeWithText("continued").assertExists()
        } finally { model.close() }
    }

    @Test fun shortcutsResizeAndBackgroundErrorOpenTheRightConversation() = runDesktopComposeUiTest(width = 1080, height = 650) {
        val history = TestSessionHistory()
        val source = runBlocking { history.create("Source conversation") }
        val other = runBlocking { history.create("Other conversation") }
        val model = testConsoleModel(sessionHistory = history)
        var width by mutableStateOf(840.dp)
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready }
            setContent { TestWorkbenchTheme { Box(Modifier.width(width)) { ChatPage(model) } } }
            onNodeWithTag("conversation-list").assertIsDisplayed()
            fun toggle(key: Key) = onNodeWithTag("chat-surface").requestFocus().performKeyInput {
                keyDown(key); pressKey(Key.B); keyUp(key)
            }
            toggle(Key.CtrlLeft)
            onNodeWithTag("conversation-list").assertDoesNotExist()
            runOnIdle { width = 839.dp }
            onNodeWithTag("conversation-list").assertDoesNotExist()
            runOnIdle { width = 840.dp }
            toggle(Key.MetaLeft)
            onNodeWithTag("conversation-list").assertIsDisplayed()
            runOnIdle {
                model.chat.state.value = model.chat.state.value.copy(sessionId = other.id, errorSessionId = source.id,
                    error = uiText(Res.string.reply_stream_interrupted))
            }
            onNodeWithTag("chat-error").assertTextContains(source.title, substring = true)
            onNodeWithTag("chat-error-jump").performClick()
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready && model.chat.state.value.sessionId == source.id }
            onNodeWithTag("chat-error-jump").assertDoesNotExist()
            onNodeWithTag("chat-error").assertTextEquals(tr(Res.string.reply_stream_interrupted))
        } finally { model.close() }
    }

    @Test fun sendingWithoutApiKeyPromptsAndOpensModelSettings() = runDesktopComposeUiTest(width = 1080, height = 700) {
        Localization.initialize("zh", "zh")
        val model = testConsoleModel()
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready && !model.settingsBusy.value }
            setContent { TestWorkbenchTheme { Console(model, remember { mutableStateOf(EditorDocument()) }) } }
            onNodeWithContentDescription(tr(Res.string.chat)).performClick()
            onNodeWithTag("chat-input").performTextReplacement("帮我跳个舞")
            onNodeWithContentDescription(tr(Res.string.send)).performClick()
            // Must show a clear prompt instead of silently jumping to Settings, and preserve the draft.
            onNodeWithText(tr(Res.string.chat_api_key_required_title)).assertIsDisplayed()
            onNodeWithTag("settings-detail-model").assertDoesNotExist()
            assertEquals("帮我跳个舞", model.chat.state.value.draft)
            onNodeWithText(tr(Res.string.cancel)).performClick()
            onNodeWithText(tr(Res.string.chat_api_key_required_title)).assertDoesNotExist()
            assertEquals("帮我跳个舞", model.chat.state.value.draft)
            // Confirming navigates directly into Model Service settings.
            onNodeWithContentDescription(tr(Res.string.send)).performClick()
            onNodeWithTag("chat-configure-model").performClick()
            onNodeWithTag("settings-detail-model").assertIsDisplayed()
            // Returning to Chat and triggering again must still land on Model Service even after visiting another category.
            onNodeWithTag("settings-category-general").performClick()
            onNodeWithTag("settings-detail-general").assertIsDisplayed()
            onNodeWithContentDescription(tr(Res.string.chat)).performClick()
            onNodeWithContentDescription(tr(Res.string.send)).performClick()
            onNodeWithTag("chat-configure-model").performClick()
            onNodeWithTag("settings-detail-model").assertIsDisplayed()
        } finally { model.close(); Localization.initialize("zh", null) }
    }

    @Test fun narrowConversationListShowsCreationTimeWithoutLeadingIcon() = runDesktopComposeUiTest(width = 390, height = 780) {
        Localization.initialize("zh", "zh")
        val history = TestSessionHistory()
        val first = runBlocking { history.create("帮我写一个周五狂欢舞脚本") }
        val second = runBlocking { history.create("排查云台回中偏航") }
        val model = testConsoleModel(sessionHistory = history)
        try {
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready }
            setContent { TestWorkbenchTheme { Console(model, remember { mutableStateOf(EditorDocument()) }) } }
            onNodeWithContentDescription(tr(Res.string.chat)).performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("chat-session-index").fetchSemanticsNodes().isNotEmpty() }
            val firstTime = formatLocalDateTime(first.createdAtEpochMillis, DateTimeStyle.SHORT)
            val secondTime = formatLocalDateTime(second.createdAtEpochMillis, DateTimeStyle.SHORT)
            onNodeWithText(first.title).assertIsDisplayed()
            onNodeWithText(second.title).assertIsDisplayed()
            onAllNodesWithText(firstTime).onFirst().assertIsDisplayed()
            onAllNodesWithText(secondTime).onFirst().assertIsDisplayed()
            val bitmap = onRoot().captureToImage()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.readPixels(pixels)
            val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
            val path = File("build/reports/ui/phone-portrait-chat-list.png")
            path.parentFile.mkdirs()
            ImageIO.write(image, "png", path)
        } finally { model.close(); Localization.initialize("zh", null) }
    }

    @Test fun smallChinesePortrait() = paste(320, 680, "zh", 1.4f, true)
    @Test fun phoneEnglishPortrait() = paste(393, 740, "en", 1f, false)
    @Test fun shortEnglishLandscape() = paste(844, 390, "en", 1.4f, true)

    private fun paste(width: Int, height: Int, language: String, scale: Float, dark: Boolean) =
        runDesktopComposeUiTest(width = width, height = height) {
            Localization.initialize(language, language)
            val model = testConsoleModel()
            val theme = AppearanceController(AppearanceSettings(if (dark) NightMode.DARK else NightMode.LIGHT))
            try {
                waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready }
                setContent { TestWorkbenchTheme(theme) {
                    CompositionLocalProvider(LocalDensity provides Density(1f, scale)) { ChatPage(model) }
                } }
                runOnIdle {
                    val table = longReply.substringAfter("#### 字段说明\n\n").substringBefore("\n\n#####")
                    model.chat.state.value = model.chat.state.value.copy(lines = listOf(ChatLine(ChatRole.ASSISTANT, table)))
                }
                waitUntil(timeoutMillis = 5_000) { onAllNodesWithText("阶段", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
                val cell = onNodeWithText("阶段", substring = true, useUnmergedTree = true).textLayout()
                assertFalse(cell.hasVisualOverflow)
                assertEquals(14.sp, cell.layoutInput.style.fontSize)
                val input = onNodeWithTag("chat-input")
                val pasted = "x".repeat(MAX_CHAT_INPUT_LENGTH + 1)
                input.performTextReplacement(pasted)
                onNodeWithTag("chat-input-limit").assertIsDisplayed().assertTextEquals(tr(Res.string.message_too_long))
                assertEquals(pasted, model.chat.state.value.draft)
                onNodeWithContentDescription(tr(Res.string.send)).assertIsNotEnabled()
                input.performTextReplacement("valid")
                onNodeWithTag("chat-input-limit").assertDoesNotExist()
                onNodeWithContentDescription(tr(Res.string.send)).assertIsEnabled()
            } finally { model.close(); Localization.initialize("zh", null) }
        }
}
