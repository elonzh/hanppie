package cn.elonzh.hanppie.ui.chat

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIChatParams
import ai.koog.prompt.executor.clients.openai.base.models.ReasoningEffort
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.streaming.StreamFrame
import cn.elonzh.hanppie.agent.runtime.*
import cn.elonzh.hanppie.agent.tools.*
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.i18n.AppLanguage
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.settings.ModelSettings
import cn.elonzh.hanppie.ui.settings.ThinkingDepth
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*

class ChatAgentTest {
    private val config = ModelSettings(apiKey = "test-not-a-secret")
    private class Fake(
        private val onFrame: suspend (StreamFrame) -> Unit = {},
        private val respond: suspend (Prompt) -> List<StreamFrame>,
    ) : PromptExecutor() {
        val prompts = mutableListOf<Prompt>()
        override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>) = flow {
            prompts += prompt
            respond(prompt).forEach { emit(it); onFrame(it) }
        }
        // Only streaming is used now: no request exists for anything but the conversation itself.
        override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant =
            error("Must stream")
        override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = error("Unused")
        override fun close() {}
    }
    private fun text(value: String) = listOf(StreamFrame.TextDelta(value), StreamFrame.TextComplete(value), StreamFrame.End("stop"))
    private fun call(name: String, args: String = "{}", id: String = "call-1") =
        listOf(StreamFrame.ToolCallComplete(id, name, args), StreamFrame.End("tool_calls"))
    private suspend fun ChatAgent.finished() = withTimeout(5000) { state.first { !it.running } }
    private suspend fun ChatAgent.ready() = withTimeout(5000) { state.first { it.ready } }
    private fun testTools(
        status: suspend () -> RobotStatusTool.Result = { testStatus("未连接") },
        readSkill: suspend (String, String) -> ReadSkillTool.Result = { _, path -> testReference(path) },
        listLabScripts: suspend () -> ListLabScriptsTool.Result = { ListLabScriptsTool.Result(emptyList()) },
        readLabScript: suspend (String) -> ReadLabScriptTool.Result = {
            ReadLabScriptTool.Result(it, "旧巡检", "script:$it", 1, 1, ReadLabScriptTool.Status.FOUND)
        },
        saveLabScript: suspend (String?, String, String) -> SaveLabScriptTool.Result = { original, name, source ->
            SaveLabScriptTool.Result("script-1", name, original == null, source.length, 1)
        },
        deleteLabScript: suspend (String) -> DeleteLabScriptTool.Result = {
            DeleteLabScriptTool.Result(it, "旧巡检", DeleteLabScriptTool.Status.DELETED)
        },
        loadScript: suspend (String) -> cn.elonzh.hanppie.ui.scripts.StoredScript = {
            cn.elonzh.hanppie.ui.scripts.StoredScript(it, "测试脚本", "def start(): pass", 1, 1)
        },
        execute: suspend (String) -> ExecuteLabPythonTool.Result = {
            ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, "run-1")
        },
        stopRobot: suspend () -> StopLabTool.Result = {
            StopLabTool.Result(StopLabTool.Status.STOP_COMMAND_SENT)
        },
    ) = ToolRegistry {
        tool(RobotStatusTool(status))
        tool(ReadSkillTool(readSkill))
        tool(ListLabScriptsTool(listLabScripts))
        tool(ReadLabScriptTool(readLabScript))
        tool(SaveLabScriptTool(saveLabScript))
        tool(DeleteLabScriptTool({ "旧巡检" }, deleteLabScript))
        tool(ExecuteLabPythonTool(loadScript) { execute(it.source) })
        tool(StopLabTool(stopRobot))
    }

    private fun agent(
        status: () -> String,
        execute: suspend (String) -> String,
        stopRobot: suspend () -> String,
        executor: PromptExecutor,
        sessions: SessionHistory = TestSessionHistory(),
        operationTimeoutMillis: Long = 120_000,
        scriptSource: String = "def start(): pass",
    ) = ChatAgent(
        toolRegistry = testTools(
            status = { testStatus(status()) },
            loadScript = { cn.elonzh.hanppie.ui.scripts.StoredScript(it, "测试脚本", scriptSource, 1, 1) },
            execute = { ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, execute(it)) },
            stopRobot = {
                stopRobot()
                StopLabTool.Result(StopLabTool.Status.STOP_COMMAND_SENT)
            },
        ),
        createHttpClient = { error("HTTP client must not be created when a test executor is injected") },
        sessions = sessions,
        executorOverride = executor,
        operationTimeoutMillis = operationTimeoutMillis,
    )

    private fun testStatus(value: String) = RobotStatusTool.Result(
        connected = value == "已连接",
        script = RobotStatusTool.ScriptRun(phase = ScriptRunPhase.IDLE, recentMessages = listOf(value)),
    )

    private fun testReference(path: String) = ReadSkillTool.Result("reference:$path")

    @Test fun missingScriptReturnsAnExpectedOutcomeAndAllowsTheConversationToContinue() = runBlocking {
        var requests = 0
        val fake = Fake {
            if (requests++ == 0) call(ReadLabScriptTool.NAME, """{"scriptId":"missing"}""")
            else text("脚本不存在，请重新选择。")
        }
        ChatAgent(
            toolRegistry = testTools(readLabScript = { id ->
                ReadLabScriptTool.Result(id, status = ReadLabScriptTool.Status.NOT_FOUND)
            }),
            createHttpClient = { error("No HTTP expected") },
            sessions = TestSessionHistory(), executorOverride = fake,
        ).use { agent ->
            agent.ready()
            agent.send("读取脚本", config)
            val completed = agent.finished()
            assertNull(completed.error)
            val result = completed.lines.mapNotNull { it.toolResult }.single()
            assertFalse(result.isError)
            val payload = Json.parseToJsonElement(result.output).jsonObject
            assertEquals("NOT_FOUND", payload.getValue("status").jsonPrimitive.content)
            assertEquals("missing", payload.getValue("id").jsonPrimitive.content)
            assertTrue(completed.lines.any { it.role == ChatRole.ASSISTANT && it.text == "脚本不存在，请重新选择。" })
            assertEquals(2, requests)
        }
    }

    @Test fun reasoningStreamsWithoutDuplicationAndSurvivesReopening() = runBlocking {
        val delivered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val fake = Fake(onFrame = { frame ->
            if (frame is StreamFrame.ReasoningDelta && frame.text == "先检查") {
                delivered.complete(Unit)
                resume.await()
            }
        }) {
            listOf(StreamFrame.ReasoningDelta(text = "先检查", index = 0),
                StreamFrame.ReasoningDelta(text = "连接状态。", index = 0),
                StreamFrame.ReasoningComplete(null, listOf("先检查连接状态。"), index = 0)) + text("检查完成")
        }
        val sessions = TestSessionHistory()
        agent({ "未连接" }, { error("No execution") }, { error("No stop") }, fake, sessions).use { agent ->
            agent.ready()
            agent.send("检查一下", config)
            withTimeout(5_000) { delivered.await() }
            assertEquals("先检查", agent.state.value.streamingReasoning)
            assertEquals("", agent.state.value.streaming)
            resume.complete(Unit)
            val completed = agent.finished()
            assertEquals("", completed.streamingReasoning)
            assertEquals(listOf("先检查连接状态。"), completed.lines.filter { it.role == ChatRole.REASONING }.map { it.text })
            val id = checkNotNull(completed.sessionId)
            agent.newSession()
            agent.ready()
            agent.openSession(id)
            val reopened = agent.ready()
            assertEquals(listOf("先检查连接状态。"), reopened.lines.filter { it.role == ChatRole.REASONING }.map { it.text })
            assertEquals("检查完成", reopened.lines.last().text)
        }
    }

    @Test fun reasoningSummaryIsReadableButEncryptedReasoningIsNotDisplayed() = runBlocking {
        val fake = Fake { listOf(
            StreamFrame.ReasoningComplete("summary", emptyList(), summary = listOf("检查", "前置", "条件"), encrypted = "opaque-secret"),
            StreamFrame.ReasoningComplete("encrypted-only", emptyList(), encrypted = "opaque-only"),
        ) + text("完成") }
        agent({ "未连接" }, { error("No execution") }, { error("No stop") }, fake).use { agent ->
            agent.ready()
            agent.send("检查", config)
            val completed = agent.finished()
            assertNull(completed.error)
            assertEquals(listOf("检查前置条件"), completed.lines.filter { it.role == ChatRole.REASONING }.map { it.text.trim() })
            assertFalse(completed.lines.any { "opaque" in it.text })
        }
    }

    @Test fun reasoningIsSeparatedAcrossToolRounds() = runBlocking {
        var round = 0
        val fake = Fake {
            if (round++ == 0) listOf(
                StreamFrame.ReasoningDelta(summary = "先读取状态", index = 0),
                StreamFrame.ReasoningComplete(null, emptyList(), summary = listOf("先读取状态"), index = 0),
            ) + call(RobotStatusTool.NAME)
            else listOf(StreamFrame.ReasoningComplete(null, listOf("根据结果回答"), index = 0)) + text("未连接")
        }
        agent({ "未连接" }, { error("No execution") }, { error("No stop") }, fake).use { agent ->
            agent.ready()
            agent.send("读取状态", config)
            val completed = agent.finished()
            assertNull(completed.error)
            assertEquals(listOf("先读取状态", "根据结果回答"),
                completed.lines.filter { it.role == ChatRole.REASONING }.map { it.text })
            assertEquals(listOf(ChatRole.USER, ChatRole.REASONING, ChatRole.TOOL, ChatRole.REASONING, ChatRole.ASSISTANT),
                completed.lines.map { it.role })
        }
    }

    @Test fun reasoningChunksPreserveOnlyProviderWhitespace() = runBlocking {
        val delivered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val chunks = listOf("先", "检查", " ", "状态。\n", "再回答。")
        val fake = Fake(onFrame = { frame ->
            if (frame is StreamFrame.ReasoningDelta && frame.index == 4) {
                delivered.complete(Unit)
                resume.await()
            }
        }) {
            chunks.mapIndexed { index, chunk -> StreamFrame.ReasoningDelta(text = chunk, index = index) } +
                chunks.mapIndexed { index, chunk -> StreamFrame.ReasoningComplete(null, listOf(chunk), index = index) } + text("完成")
        }
        agent({ "未连接" }, { error("No execution") }, { error("No stop") }, fake).use { agent ->
            agent.ready()
            agent.send("检查", config)
            withTimeout(5_000) { delivered.await() }
            withTimeout(5000) { agent.state.first { it.streamingReasoning == "先检查 状态。\n再回答。" } }
            resume.complete(Unit)
            val completed = agent.finished()
            assertEquals("先检查 状态。\n再回答。", completed.lines.single { it.role == ChatRole.REASONING }.text)
            agent.newSession()
            agent.ready()
            agent.openSession(checkNotNull(completed.sessionId))
            assertEquals("先检查 状态。\n再回答。", agent.ready().lines.single { it.role == ChatRole.REASONING }.text)
        }
    }

    @Test fun canceledReasoningDoesNotLeakIntoTheNextRun() = runBlocking {
        val delivered = CompletableDeferred<Unit>()
        val fake = Fake(onFrame = { frame ->
            if (frame is StreamFrame.ReasoningDelta) { delivered.complete(Unit); awaitCancellation() }
        }) { listOf(StreamFrame.ReasoningDelta(text = "未完成的思考")) }
        agent({ "未连接" }, { error("No execution") }, { error("No stop") }, fake).use { agent ->
            agent.ready()
            agent.send("开始", config)
            withTimeout(5_000) { delivered.await() }
            assertEquals("未完成的思考", agent.state.value.streamingReasoning)
            agent.cancelAndJoin()
            assertEquals("", agent.state.value.streamingReasoning)
            agent.newSession()
            assertEquals("", agent.ready().streamingReasoning)
        }
    }

    @Test fun theConfiguredThinkingDepthReachesTheConversationRequest(): Unit = runBlocking {
        val fake = Fake { text("好") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, TestSessionHistory()).use { agent ->
            agent.ready()
            agent.send("思考一下", config.copy(thinkingDepth = ThinkingDepth.HIGH))
            agent.finished()
            val params = fake.prompts.last().params as OpenAIChatParams
            assertEquals(ReasoningEffort.HIGH, params.reasoningEffort)
        }
    }

    @Test fun theProviderDefaultSendsNoReasoningEffort(): Unit = runBlocking {
        val fake = Fake { text("好") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, TestSessionHistory()).use { agent ->
            agent.ready()
            agent.send("直接回答", config)
            agent.finished()
            val params = fake.prompts.last().params as OpenAIChatParams
            assertNull(params.reasoningEffort)
        }
    }

    private class FailingCreateHistory(
        private val delegate: TestSessionHistory = TestSessionHistory(),
    ) : SessionHistory by delegate {
        override suspend fun create(title: String): AgentSession = error("storage is full")
    }

    @Test fun aSessionCreateFailureLeavesTheComposerUsable() = runBlocking {
        val fake = Fake { text("unused") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, FailingCreateHistory()).use { agent ->
            agent.ready()
            agent.send("第一条消息", config)
            val failed = withTimeout(5_000) { agent.state.first { state -> state.error != null } }
            assertFalse(failed.running, "a storage failure must not leave the conversation running")
            assertTrue(failed.ready, "the composer has to stay usable after a storage failure")
            assertNull(failed.sessionId)
            assertEquals(Res.string.conversation_history_operation_failed, failed.error?.resource)
            assertContains(failed.error!!.arguments.single().toString(), "storage is full")
        }
    }

    @Test fun historyFailureChangesLanguageWithoutRepeatingWorkAndDismissesOnlyFeedback(): Unit = runBlocking {
        Localization.initialize("zh", "zh")
        val failure = IllegalStateException("EIO / 原始诊断 / détails")
        var initializationCalls = 0
        val sessions = object : SessionHistory by TestSessionHistory() {
            override suspend fun initialize(): Unit { initializationCalls++; throw failure }
        }
        val fake = Fake { error("No model request expected") }
        try {
            agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, sessions).use { agent ->
                val failed = withTimeout(5_000) { agent.state.first { it.ready && it.error != null } }
                val feedback = assertNotNull(failed.error)
                assertEquals(Res.string.conversation_history_could_not_be_loaded, feedback.resource)
                assertEquals(listOf(failure.toString()), feedback.arguments)
                agent.updateDraft("Keep this draft")
                for (language in AppLanguage.entries) {
                    Localization.select(language.preference)
                    assertSame(feedback, agent.state.value.error)
                    assertEquals(tr(Res.string.conversation_history_could_not_be_loaded, failure.toString()), feedback.resolve())
                }
                val before = agent.state.value
                agent.dismissError()
                assertEquals(before.copy(error = null), agent.state.value)
                assertEquals(1, initializationCalls)
                assertTrue(fake.prompts.isEmpty())
            }
        } finally { Localization.initialize("zh", null) }
    }

    @Test fun inputValidationKeepsResourceIdentityAndNeverStartsARequest(): Unit = runBlocking {
        val fake = Fake { error("No model request expected") }
        val history = TestSessionHistory()
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, history).use { agent ->
            agent.ready()
            assertFalse(agent.send("hello", config.copy(endpoint = "http://private-user:private-password@example.test")))
            assertEquals(Res.string.enter_an_https_api_endpoint, agent.state.value.error?.resource)
            assertTrue(agent.state.value.error!!.arguments.isEmpty())
            assertFalse(agent.send("hello", config.copy(apiKey = "")))
            assertEquals(Res.string.enter_a_model_and_api_key, agent.state.value.error?.resource)
            assertFalse(agent.send("x".repeat(12001), config))
            assertEquals(Res.string.message_too_long, agent.state.value.error?.resource)
            assertTrue(agent.state.value.ready)
            assertTrue(history.events.isEmpty())
            assertTrue(fake.prompts.isEmpty())
        }
    }

    @Test fun unknownContextLetsTheProviderDecideTheLimit(): Unit = runBlocking {
        val fake = Fake { text("A".repeat(192000)) }
        val small = config.copy(model = "offline-unknown-context")
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake).use { agent ->
            agent.ready()
            assertTrue(agent.send("first", small))
            assertNull(agent.finished().error)
            assertTrue(agent.send("next", small))
            assertNull(agent.finished().error)
            assertEquals(2, fake.prompts.size)
        }
    }

    @Test fun timedOutModelRequestKeepsLocalizedFeedbackAndReturnsToIdle(): Unit = runBlocking {
        val fake = Fake { awaitCancellation() }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake,
            operationTimeoutMillis = 100).use { agent ->
            agent.ready()
            assertTrue(agent.send("timeout", config))
            val finished = agent.finished()
            assertEquals(ChatPhase.IDLE, finished.phase)
            assertEquals(Res.string.model_or_tool_operation_timed_out_review_tool_history, finished.error?.resource)
            assertEquals(1, fake.prompts.size)
        }
    }

    /** The title a conversation carries: its first message, and nothing else. */
    @Test fun theTitleIsTheFirstMessageAndStaysThatWay(): Unit = runBlocking {
        val sessions = TestSessionHistory()
        val fake = Fake { text("记住了") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, sessions).use { agent ->
            agent.ready()
            agent.send("记住口令：蓝色", config)
            agent.finished()
            delay(200)
            assertEquals("记住口令：蓝色", sessions.list().first().title)
        }
    }

    @Test fun continuousConversationUsesCompletedPrompt(): Unit = runBlocking {
        val fake = Fake { text("记住了") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake).use { agent ->
            agent.ready()
            agent.send("记住口令：蓝色", config); assertNull(agent.finished().error)
            agent.send("口令是什么？", config); assertNull(agent.finished().error)
            assertTrue(fake.prompts.last().messages.toString().contains("蓝色"))
            assertEquals(1, fake.prompts.last().messages.filterIsInstance<Message.System>().size)
            assertNotNull(agent.state.value.firstTokenMs)
        }
    }
    @Test fun sideEffectResultEndsRunAfterExactScriptApproval() = runBlocking {
        var requests = 0; var executions = 0
        val source = "def start():\n    print('test')"
        val history = TestSessionHistory()
        val fake = Fake {
            check(requests++ == 0) { "Side-effect result must not trigger another model request" }
            call("execute_lab_python", "{\"scriptId\":\"script-1\"}")
        }
        agent({ "已连接" }, { assertEquals(source, it); executions++; "启动命令已发送" }, { "停止命令已发送" }, fake, history, scriptSource = source).use { agent ->
            agent.ready()
            agent.send("打印 test", config)
            withTimeout(5000) { agent.state.first { it.approval != null || !it.running } }
            assertNull(agent.state.value.error)
            assertEquals(source, agent.state.value.approval?.preview)
            assertEquals("测试脚本", agent.state.value.approval?.scriptInfo?.name)
            assertEquals(0, executions)
            agent.approve(true); agent.finished()
            assertEquals(1, executions)
            assertEquals(1, requests)
            assertContains(agent.state.value.lastReply, "START_COMMAND_SENT")
            assertContains(agent.state.value.lastReply, "启动命令已发送")
            val approval = history.events.filterIsInstance<ToolApprovalRequestedEvent>().single()
            val started = history.events.filterIsInstance<ToolCallStartingEvent>().single()
            val result = history.events.filterIsInstance<MessageEvent>()
                .flatMap { it.message.parts }.filterIsInstance<MessagePart.Tool.Result>().single()
            assertEquals("call-1", approval.toolCall.id)
            assertEquals(approval.toolCall.id, started.toolCall.id)
            assertEquals(started.toolCall.id, result.id)
            val structuredResult = Json.parseToJsonElement(result.output).jsonObject
            assertEquals("START_COMMAND_SENT", structuredResult.getValue("status").jsonPrimitive.content)
            assertEquals("启动命令已发送", structuredResult.getValue("runId").jsonPrimitive.content)
            assertEquals(1, agent.state.value.lines.count { it.role == ChatRole.TOOL })
            assertFalse(agent.state.value.lines.any {
                it.role == ChatRole.ASSISTANT && it.text == "启动命令已发送"
            })
        }
    }

    @Test fun savedScriptAndAudioAreFrozenForTheApprovedCall() = runBlocking {
        val packets = byteArrayOf(4, 0, 1, 2, 3, 4)
        var saved = cn.elonzh.hanppie.ui.scripts.StoredScript("audio-script", "音乐脚本",
            "def start():\n    media_ctrl.play_sound(rm_define.media_custom_audio_0)", 1, 1,
            audioClips = listOf(cn.elonzh.hanppie.robot.lab.LabAudioClip(0, "音乐", 20, packets)))
        val original = saved
        var executed: cn.elonzh.hanppie.ui.scripts.StoredScript? = null
        var loads = 0
        val fake = Fake { call(ExecuteLabPythonTool.NAME, "{\"scriptId\":\"audio-script\"}") }
        ChatAgent(toolRegistry = ToolRegistry {
            tool(ExecuteLabPythonTool({ id ->
                assertEquals("audio-script", id)
                loads++
                saved
            }) {
                executed = it
                ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, "audio-run")
            })
        }, createHttpClient = { error("No network") }, sessions = TestSessionHistory(), executorOverride = fake).use { agent ->
            agent.ready()
            agent.send("执行音乐脚本", config)
            withTimeout(5_000) { agent.state.first { it.approval != null || !it.running } }
            val approval = assertNotNull(agent.state.value.approval)
            assertEquals(original.source, approval.preview)
            assertEquals(ScriptPreviewInfo("音乐脚本", listOf(ScriptPreviewInfo.Audio(0, "音乐", 20))), approval.scriptInfo)
            assertNull(executed)
            saved = saved.copy(source = "def start(): pass", audioClips = emptyList())
            packets[2] = 99 // Even mutable repository buffers cannot alter the approved payload.
            agent.approve(true)
            assertNull(agent.finished().error)
            assertEquals(1, loads)
            val shown = agent.state.value.lines.single { it.role == ChatRole.SCRIPT }
            assertEquals(original.source, shown.text)
            assertEquals(approval.scriptInfo, shown.scriptInfo)
            val uploaded = assertNotNull(executed)
            assertEquals(original.id, uploaded.id)
            assertEquals(original.source, uploaded.source)
            assertContentEquals(byteArrayOf(4, 0, 1, 2, 3, 4), uploaded.audioClips.single().packets)
        }
    }

    @Test fun missingScriptFailsBeforeApprovalOrExecution() = runBlocking {
        val fake = Fake { call(ExecuteLabPythonTool.NAME, "{\"scriptId\":\"missing\"}") }
        ChatAgent(toolRegistry = testTools(loadScript = { error("Saved script not found") },
            execute = { error("Must not execute") }), createHttpClient = { error("No network") },
            sessions = TestSessionHistory(), executorOverride = fake).use { agent ->
            agent.ready()
            agent.send("执行", config)
            val result = agent.finished()
            assertNull(result.approval)
            assertContains(result.lastReply, "Saved script not found")
        }
    }

    @Test fun sideEffectCompletionImmediatelyAcceptsTheNextMessage() = runBlocking {
        var requests = 0
        val source = "def start(): pass"
        val history = TestSessionHistory()
        val fake = Fake {
            if (requests++ == 0) {
                call("execute_lab_python", "{\"scriptId\":\"script-1\"}")
            } else {
                text("可以继续")
            }
        }
        agent({ "已连接" }, { "启动命令已发送" }, { "停止命令已发送" }, fake, history).use { agent ->
            agent.ready()
            assertTrue(agent.send("执行", config))
            withTimeout(5000) { agent.state.first { it.approval != null || !it.running } }
            agent.approve(true)
            assertNull(agent.finished().error)
            assertEquals(ChatPhase.IDLE, agent.state.value.phase)

            assertTrue(agent.send("继续", config))
            assertNull(agent.finished().error)
            assertEquals(2, history.events.filterIsInstance<AgentStartingEvent>().size)
            assertEquals("可以继续", agent.state.value.lastReply)
        }
    }

    @Test fun cancelDuringSideEffectRecordsTheExactToolResultAsUnknown() = runBlocking {
        val history = TestSessionHistory()
        val fake = Fake { call("stop_lab") }
        agent({ "已连接" }, { error("No script") }, { awaitCancellation() }, fake, history).use { agent ->
            agent.ready()
            agent.send("停止", config)
            withTimeout(5000) {
                while (history.events.none { it is ToolCallStartingEvent }) yield()
            }
            agent.cancelAndJoin()

            val result = history.events.filterIsInstance<MessageEvent>()
                .flatMap { it.message.parts }.filterIsInstance<MessagePart.Tool.Result>().single()
            assertEquals("call-1", result.id)
            assertEquals("stop_lab", result.tool)
            assertEquals("stop_lab", toolNameFromUnknownNotice(result.output))
        }
    }

    @Test fun closeCallbackRunsAfterActiveToolGetsADurableTerminalEvent() = runBlocking {
        val history = TestSessionHistory()
        val fake = Fake { call("stop_lab") }
        val agent = agent({ "已连接" }, { error("No script") }, { awaitCancellation() }, fake, history)
        try {
            agent.ready()
            agent.send("停止", config)
            withTimeout(5000) {
                while (history.events.none { it is ToolCallStartingEvent }) yield()
            }
            val settled = CompletableDeferred<Unit>()
            agent.closeWhenSettled { settled.complete(Unit) }
            withTimeout(5000) { settled.await() }

            assertTrue(history.events.filterIsInstance<MessageEvent>()
                .flatMap { it.message.parts }.filterIsInstance<MessagePart.Tool.Result>()
                .any { toolNameFromUnknownNotice(it.output) == "stop_lab" })
            assertTrue(history.events.last() is AgentExecutionCancelledEvent)
        } finally {
            agent.close()
        }
    }
    @Test fun cancellationNeverExecutesAndDoesNotReplayASyntheticAssistantMessage() = runBlocking {
        var requests = 0; var executions = 0
        val history = TestSessionHistory()
        val fake = Fake { if (requests++ == 0) call("execute_lab_python", "{\"scriptId\":\"script-1\"}") else text("好的") }
        agent({ "已连接" }, { executions++; "sent" }, { "stop" }, fake, history).use { agent ->
            agent.ready()
            agent.send("准备脚本", config)
            withTimeout(5000) { agent.state.first { it.approval != null || !it.running } }
            agent.cancelAndJoin(); assertEquals(0, executions); assertNull(agent.state.value.approval)
            agent.send("继续聊", config); agent.finished()
            assertFalse(fake.prompts.last().messages.toString().contains("上一轮中断"))
            assertTrue(fake.prompts.last().messages.filterNot { it is Message.System }
                .flatMap { it.parts }.filterIsInstance<MessagePart.Tool.Call>().isEmpty())
            assertTrue(history.events.filterIsInstance<MessageEvent>()
                .any { it.message is Message.System && it.message.textContent() == RUN_INTERRUPTED_NOTICE })
        }
    }
    @Test fun denialIsReturnedToModelWithoutExecuting() = runBlocking {
        var requests = 0
        val history = TestSessionHistory()
        val fake = Fake {
            check(requests++ == 0) { "Rejected side effect must not trigger another model request" }
            call("execute_lab_python", "{\"scriptId\":\"script-1\"}")
        }
        agent({ "已连接" }, { error("Must not execute") }, { error("Must not stop") }, fake, history).use { agent ->
            agent.ready()
            agent.send("生成脚本", config)
            withTimeout(5000) { agent.state.first { it.approval != null || !it.running } }
            agent.approve(false); agent.finished()
            assertNull(agent.state.value.error)
            assertEquals(1, requests)
            assertContains(agent.state.value.lastReply, "USER_REJECTED")
            assertTrue(history.events.none { event -> event is ToolCallStartingEvent })
        }
    }
    @Test fun truncatedToolStreamIsNeverExecuted(): Unit = runBlocking {
        val fake = Fake { listOf(StreamFrame.ToolCallComplete("c", "stop_lab", "{}"), StreamFrame.End("length")) }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake).use { agent ->
            agent.ready()
            agent.send("停", config); assertNotNull(agent.finished().error)
        }
    }

    @Test fun failedRunIsTraceableInternallyAndImmediatelyAcceptsTheNextMessage(): Unit = runBlocking {
        var requests = 0
        val history = TestSessionHistory()
        val fake = Fake {
            if (requests++ == 0) {
                listOf(StreamFrame.ToolCallComplete("c", "stop_lab", "{}"), StreamFrame.End("length"))
            } else {
                text("恢复完成")
            }
        }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, history).use { agent ->
            agent.ready()
            assertTrue(agent.send("停", config))
            val error = requireNotNull(agent.finished().error).resolve()
            val failedRun = history.events.filterIsInstance<AgentStartingEvent>().single().runId
            assertFalse(error.contains(failedRun))
            val failure = history.events.filterIsInstance<AgentExecutionFailedEvent>().single()
            assertEquals(failedRun, failure.runId)
            assertContains(failure.failure, "Model output was truncated")
            assertEquals(ChatPhase.IDLE, agent.state.value.phase)

            assertTrue(agent.send("继续", config))
            assertNull(agent.finished().error)
            assertEquals("恢复完成", agent.state.value.lastReply)
        }
    }

    @Test fun busyRuntimeRejectsACommandWithoutExposingAnInternalReference(): Unit = runBlocking {
        val fake = Fake { text("unused") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake).use { agent ->
            agent.ready()
            agent.state.value = agent.state.value.copy(phase = ChatPhase.MANAGING)

            assertFalse(agent.send("不会丢失", config))
            val error = requireNotNull(agent.state.value.error).resolve()
            assertContains(error, ChatPhase.MANAGING.name)
            assertFalse(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}").containsMatchIn(error))
        }
    }
    @Test fun runawayReadOnlyToolLoopFailsAtTheModelRequestLimit(): Unit = runBlocking {
        var requests = 0
        var statusReads = 0
        val fake = Fake {
            requests++
            listOf(
                StreamFrame.ToolCallComplete("call-$requests", "robot_status", "{}"),
                StreamFrame.End("tool_calls"),
            )
        }
        val history = TestSessionHistory()
        agent({ statusReads++; "已连接" }, { error("No script") }, { error("No stop") }, fake, history).use { agent ->
            agent.ready()
            agent.send("持续读取", config)

            val error = requireNotNull(agent.finished().error).resolve()
            assertEquals(tr(Res.string.agent_model_request_limit_reached), error)
            assertEquals(8, requests)
            assertEquals(8, statusReads)
            assertTrue(agent.state.value.lastReply.isEmpty())
            assertContains(
                history.events.filterIsInstance<AgentExecutionFailedEvent>().single().failure,
                ModelRequestLimitExceededException::class.simpleName!!,
            )
        }
    }

    @Test fun stopResultEndsRunWithoutAnotherModelRequest(): Unit = runBlocking {
        var requests = 0
        var stops = 0
        val fake = Fake {
            check(requests++ == 0) { "Stop result must not trigger another model request" }
            call("stop_lab")
        }
        agent({ "已连接" }, { error("No script") }, { stops++; "停止命令已发送；未获得机内停止确认。" }, fake).use { agent ->
            agent.ready()
            agent.send("停止", config)

            assertNull(agent.finished().error)
            assertEquals(1, requests)
            assertEquals(1, stops)
            assertContains(agent.state.value.lastReply, "STOP_COMMAND_SENT")
            assertFalse(agent.state.value.lastReply.contains("robotStopConfirmed"))
        }
    }

    @Test fun sendingAtTheVisibleLineLimitStillAdvancesTheUserMessageRevision(): Unit = runBlocking {
        val history = TestSessionHistory()
        val session = history.create("满记录")
        repeat(250) { index ->
            val message = if (index % 2 == 0) {
                prompt("history-$index") { user("用户历史 $index") }.messages.single()
            } else {
                prompt("history-$index") { assistant("回复历史 $index") }.messages.single()
            }
            history.append(session.id, MessageEvent(
                eventId = "history-event-$index",
                runId = "history-run",
                timestamp = index.toLong(),
                executionInfo = ai.koog.agents.core.agent.execution.AgentExecutionInfo(null, "test"),
                message = message,
            ))
        }
        val releaseModel = CompletableDeferred<Unit>()
        val fake = Fake {
            releaseModel.await()
            text("完成")
        }
        ChatAgent(
            toolRegistry = testTools(),
            createHttpClient = { error("unused") },
            sessions = history,
            executorOverride = fake,
        ).use { agent ->
            agent.ready()
            assertEquals(250, agent.state.value.lines.size)
            val revision = agent.state.value.userMessageRevision
            agent.updateDraft("第 251 条")
            assertTrue(agent.send("第 251 条", config))

            withTimeout(5_000) { agent.state.first { it.userMessageRevision > revision } }
            assertEquals(250, agent.state.value.lines.size)
            assertEquals(ChatRole.USER, agent.state.value.lines.last().role)
            assertEquals("第 251 条", agent.state.value.lines.last().text)

            releaseModel.complete(Unit)
            assertNull(agent.finished().error)
        }
    }

    @Test fun discoveredSkillCanBeReadBeforeAScriptIsSavedWithoutRunningIt(): Unit = runBlocking {
        var requests = 0
        val referenceQueries = mutableListOf<String>()
        var saved: Triple<String?, String, String>? = null
        var executions = 0
        val history = TestSessionHistory()
        val source = "def start():\n    log_ctrl.print_msg('ready')"
        val fake = Fake {
            when (requests++) {
                0 -> listOf(
                    StreamFrame.ToolCallDelta("reference-index-call", "read_skill", "", index = 0),
                    StreamFrame.ToolCallComplete("reference-index-call", "read_skill", "", index = 0),
                    StreamFrame.ToolCallDelta(null, null, "{\"name\":", index = 0),
                    StreamFrame.ToolCallComplete(null, "", "{\"name\":", index = 0),
                    StreamFrame.ToolCallDelta(null, null, "\"lab-python\"}", index = 0),
                    StreamFrame.ToolCallComplete(null, "", "\"lab-python\"}", index = 0),
                    StreamFrame.End("tool_calls"),
                )
                1 -> call(
                    "save_lab_script",
                    buildJsonObject {
                        put("name", "状态脚本")
                        put("source", source)
                    }.toString(),
                    "save-call",
                )
                else -> text("已保存，尚未运行。")
            }
        }
        ChatAgent(
            toolRegistry = testTools(
                status = { testStatus("已连接") },
                readSkill = { name, path -> referenceQueries += name; testReference(path) },
                saveLabScript = { original, name, savedSource ->
                    saved = Triple(original, name, savedSource)
                    SaveLabScriptTool.Result("script-1", name, original == null, savedSource.length, 1)
                },
                execute = {
                    executions++
                    ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, "run-1")
                },
            ),
            createHttpClient = { error("unused") },
            sessions = history,
            executorOverride = fake,
            skillsPrompt = { ai.koog.skills.prompt.generateSkillsPrompt(
                listOf(ai.koog.skills.model.Skill("lab-python", "Lab Python", "unused")),
                ai.koog.skills.prompt.SkillsPromptFormat.XML, includeLocation = false,
            ) },
        ).use { agent ->
            agent.ready()
            agent.send("编写并保存状态脚本", config)

            assertNull(agent.finished().error)
            val system = fake.prompts.first().messages.filterIsInstance<Message.System>().single().textContent()
            assertTrue(system.contains("<available_skills>"))
            assertTrue(system.contains("<name>lab-python</name>"))
            assertFalse(system.contains("chassis_ctrl.move_with_time"))
            assertEquals(listOf("lab-python"), referenceQueries)
            assertEquals(Triple(null, "状态脚本", source), saved)
            assertEquals(0, executions)
            assertEquals("已保存，尚未运行。", agent.state.value.lastReply)
            assertEquals(2, agent.state.value.lines.count { it.role == ChatRole.TOOL })
            assertFalse(agent.state.value.lines.any { it.text.contains("reference:SKILL.md") })
            val toolResults = history.events.filterIsInstance<MessageEvent>()
                .flatMap { it.message.parts }.filterIsInstance<MessagePart.Tool.Result>()
            assertEquals(2, toolResults.size)
            val reference = Json.parseToJsonElement(toolResults.first().output).jsonObject
            assertEquals(setOf("content"), reference.keys)
            assertEquals("reference:SKILL.md", reference.getValue("content").jsonPrimitive.content)
            val save = Json.parseToJsonElement(toolResults.last().output).jsonObject
            assertEquals("状态脚本", save.getValue("name").jsonPrimitive.content)
            assertEquals("script-1", save.getValue("id").jsonPrimitive.content)
            assertEquals(source.length, save.getValue("sourceLength").jsonPrimitive.int)
        }

        agent(
            status = { "已连接" },
            execute = { error("Reopening history must not execute a script") },
            stopRobot = { error("Reopening history must not stop the robot") },
            executor = Fake { error("Reopening history must not call the model") },
            sessions = history,
        ).use { reopened ->
            val lines = reopened.ready().lines
            val toolLines = lines.filter { it.role == ChatRole.TOOL }
            assertEquals(2, toolLines.size)
            assertTrue(toolLines.all { it.toolCall != null && it.toolResult != null })
            assertFalse(lines.any { it.text.contains("reference:SKILL.md") })
        }
    }

    @Test fun deletingASavedScriptRequiresDurableApproval(): Unit = runBlocking {
        var requests = 0
        var deleted: String? = null
        val history = TestSessionHistory()
        val fake = Fake {
            if (requests++ == 0) {
                call("delete_lab_script", "{\"scriptId\":\"script-1\"}", "delete-call")
            } else {
                text("已删除旧巡检。")
            }
        }
        ChatAgent(
            toolRegistry = testTools(
                status = { testStatus("已连接") },
                deleteLabScript = { name ->
                    deleted = name
                    DeleteLabScriptTool.Result(name, "旧巡检", DeleteLabScriptTool.Status.DELETED)
                },
            ),
            createHttpClient = { error("unused") },
            sessions = history,
            executorOverride = fake,
        ).use { agent ->
            agent.ready()
            agent.send("删除旧巡检", config)
            withTimeout(5_000) { agent.state.first { it.approval != null || !it.running } }

            assertEquals("delete_lab_script", agent.state.value.approval?.toolCall?.tool)
            assertEquals("旧巡检", agent.state.value.approval?.preview)
            assertNull(deleted)
            agent.approve(true)
            assertNull(agent.finished().error)
            assertEquals("script-1", deleted)
            assertEquals("delete-call", history.events.filterIsInstance<ToolApprovalRequestedEvent>().single().toolCall.id)
            assertTrue(history.events.filterIsInstance<ToolApprovalResolvedEvent>().single().accepted)
        }
    }

    @Test fun generatedLabScriptsRejectImportsBeforeApproval(): Unit = runBlocking {
        var executions = 0
        val fake = Fake {
            call("execute_lab_python", "{\"scriptId\":\"script-1\"}")
        }
        agent({ "已连接" }, { executions++; "executed" }, { "stopped" }, fake, scriptSource = "import time\ndef start(): pass").use { agent ->
            agent.ready()
            agent.send("运行", config)

            assertNull(agent.finished().error)
            assertContains(agent.state.value.lastReply, "import")
            assertEquals(0, executions)
            assertNull(agent.state.value.approval)
        }
    }

    @Test fun approvalWaitDoesNotConsumeModelOrToolTimeout(): Unit = runBlocking {
        var executions = 0
        val fake = Fake { call("execute_lab_python", "{\"scriptId\":\"script-1\"}") }
        agent(
            status = { "已连接" },
            execute = { executions++; "启动命令已发送" },
            stopRobot = { error("No stop") },
            executor = fake,
            operationTimeoutMillis = 100,
        ).use { agent ->
            agent.ready()
            agent.send("执行", config)
            withTimeout(5000) { agent.state.first { it.approval != null || !it.running } }
            delay(200)
            assertTrue(agent.state.value.running)

            agent.approve(true)
            assertNull(agent.finished().error)
            assertEquals(1, executions)
        }
    }
    @Test fun secretAndInvalidUrlNeverLeak() {
        assertFalse(config.toString().contains(config.apiKey))
        assertFails { config.copy(endpoint = "http://example.com").validate() }
        assertFails { config.copy(endpoint = "https://secret@example.com").validate() }
        assertFails { config.copy(endpoint = "https://example.com?debug=true").validate() }
        assertFails { config.copy(endpoint = "https://example.com/#fragment").validate() }
    }
    @Test fun providerExceptionPreservesSafeDiagnosticsAndRedactsSecrets(): Unit = runBlocking {
        val fake = Fake { throw ai.koog.http.client.KoogHttpClientException(statusCode = 401,
            errorBody = "Authorization: Bearer provider-secret raw-body-secret",
            message = "request-private-content Bearer ${config.apiKey} Authorization: Bearer provider-secret") }
        val history = TestSessionHistory()
        agent({ "disconnected" }, { error("Must not execute") }, { error("Must not stop") }, fake, history).use { agent ->
            agent.ready()
            agent.send("hello", config)
            val error = requireNotNull(agent.finished().error).resolve()
            val runId = history.events.filterIsInstance<AgentStartingEvent>().single().runId
            assertFalse(error.contains(runId))
            assertContains(error, "ProviderHttpError")
            assertContains(error, "401")
            assertFalse(error.contains("request-private-content"), "Arbitrary gateway text must not leak into UI error: $error")
            assertFalse(error.contains("provider-secret"), "Provider secret must be omitted from UI error: $error")
            assertFalse(error.contains(config.apiKey), "Configured API key must be omitted from UI error: $error")
            assertFalse(error.contains("raw-body-secret"), "Raw HTTP error body must be omitted from UI error: $error")
            val failure = history.events.filterIsInstance<AgentExecutionFailedEvent>().single().failure
            assertContains(failure, "ProviderHttpError")
            assertContains(failure, "401")
            assertFalse(failure.contains("request-private-content"), "Arbitrary gateway text must not leak into failure record: $failure")
            assertFalse(failure.contains("provider-secret"), "Provider secret must be omitted from failure record: $failure")
            assertFalse(failure.contains(config.apiKey), "Configured API key must be omitted from failure record: $failure")
            assertFalse(failure.contains("raw-body-secret"), "Raw HTTP error body must be omitted from failure record: $failure")
        }
    }

    @Test fun completedRunPersistsKoogMessagesButNotTransportFrames() = runBlocking {
        val history = TestSessionHistory()
        val fake = Fake { text("完成") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, history).use { agent ->
            agent.ready()
            agent.send("你好", config)
            assertNull(agent.finished().error)
            assertTrue(history.events.first() is AgentStartingEvent)
            assertEquals(1, history.events.filterIsInstance<MessageEvent>().size)
            assertEquals(3, history.events.size)
            assertTrue(history.events.last() is AgentCompletedEvent)
        }
    }

    @Test fun anEmptyComposerStoresNothingUntilAMessageIsSent() = runBlocking {
        val fake = Fake { text("unused") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, TestSessionHistory()).use { agent ->
            val ready = agent.ready()
            assertNull(ready.sessionId, "an unused new chat must not create a session")
            assertTrue(ready.sessions.isEmpty())
            agent.newSession()
            assertNull(agent.state.value.sessionId)
            assertTrue(agent.state.value.sessions.isEmpty())
        }
    }

    @Test fun theFirstMessageCreatesTheSessionAndTheListKeepsTheTitle() = runBlocking {
        val fake = Fake { text("unused") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, TestSessionHistory()).use { agent ->
            agent.ready()
            agent.send("看看电量", config)
            agent.finished()
            val created = withTimeout(5_000) { agent.state.first { it.sessionId != null } }
            val sessionId = requireNotNull(created.sessionId)
            assertEquals(1, created.sessions.size)
            assertEquals("看看电量", created.sessions.single { it.id == sessionId }.title)

            agent.renameSession(sessionId, "巡检")
            withTimeout(5_000) { agent.state.first { state -> state.sessions.any { it.id == sessionId && it.title == "巡检" } } }
            agent.deleteSession(sessionId)
            withTimeout(5_000) { agent.state.first { state -> state.sessions.none { it.id == sessionId } } }
            // Deleting the open conversation falls back to an empty composer, not to a new stored session.
            assertNull(agent.state.value.sessionId)
        }
    }

    @Test fun draftsAreScopedToConversationAndClearedOnceSent() = runBlocking {
        val fake = Fake { text("完成") }
        agent({ "未连接" }, { error("No robot") }, { error("No robot") }, fake, TestSessionHistory()).use { agent ->
            agent.ready()
            agent.updateDraft("第一个会话的草稿")
            assertEquals("第一个会话的草稿", agent.state.value.draft)

            agent.send("第一个会话的草稿", config)
            agent.finished()
            val first = requireNotNull(agent.state.value.sessionId)
            assertEquals("", agent.state.value.draft, "a sent draft is cleared")

            agent.updateDraft("第一个会话的新草稿")
            agent.newSession()
            withTimeout(5_000) { agent.state.first { it.sessionId == null } }
            assertEquals("", agent.state.value.draft)

            agent.openSession(first)
            withTimeout(5_000) { agent.state.first { it.sessionId == first } }
            assertEquals("第一个会话的新草稿", agent.state.value.draft)
        }
    }

    @Test fun firstSendMigratesOnlyItsOwnDraftGeneration() = runBlocking {
        for (switchToNew in listOf(false, true)) {
            val storage = TestSessionHistory()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val delayed = object : SessionHistory by storage {
                override suspend fun create(title: String): AgentSession {
                    entered.complete(Unit)
                    release.await()
                    return storage.create(title)
                }
            }
            val fake = Fake { text("ok") }
            ChatAgent(ToolRegistry {}, { error("offline") }, delayed, fake).use { chat ->
                chat.ready()
                chat.updateDraft("first")
                assertTrue(chat.send("first", config))
                withTimeout(5000) { entered.await() }
                chat.updateDraft("follow-up")
                if (switchToNew) {
                    val generation = chat.state.value.draftGeneration
                    assertTrue(chat.newSession())
                    withTimeout(5000) { chat.state.first { it.draftGeneration > generation } }
                    chat.updateDraft("separate draft")
                }
                release.complete(Unit)
                val settled = chat.finished()
                if (switchToNew) {
                    assertNull(settled.sessionId)
                    assertEquals("separate draft", settled.draft)
                    assertTrue(chat.openSession(storage.list().single().id))
                }
                assertEquals("follow-up", chat.ready().draft)
            }
        }
    }

    @Test fun interruptedToolIdsAndVisibleCardsBelongToTheirOwnRun() = runBlocking {
        val history = TestSessionHistory()
        val entered = CompletableDeferred<Unit>()
        var runs = 0
        val fake = Fake { call("stop_lab", id = "reused-id") }
        agent({ "offline" }, { error("unused") }, {
            if (++runs == 2) { entered.complete(Unit); awaitCancellation() }
            "test result"
        }, fake, history).use { chat ->
            chat.ready()
            chat.send("one", config)
            assertNull(chat.finished().error)
            chat.send("two", config)
            withTimeout(5000) { entered.await() }
            chat.cancelAndJoin()
            val id = chat.state.value.sessionId!!
            for (iteration in 0..1) {
                val lines = chat.state.value.lines.filter { it.role == ChatRole.TOOL }
                assertEquals(2, lines.size)
                assertEquals(2, lines.map { it.runId }.distinct().size)
                assertEquals(2, lines.map { it.id }.distinct().size)
                assertFalse(lines.first().toolResult!!.isError)
                assertEquals("stop_lab", toolNameFromUnknownNotice(lines.last().toolResult!!.output))
                assertFalse(lines.last().canceled)
                assertTrue(chat.openSession(id))
                chat.ready()
            }
        }
    }

    @Test fun historyPagingPreservesIdsSourceWhitespaceAndCompleteModelContext() = runBlocking {
        val history = TestSessionHistory()
        val id = history.create("old").id
        val execution = ai.koog.agents.core.agent.execution.AgentExecutionInfo(null, "test")
        repeat(275) { i ->
            val original = when (i) {
                0 -> "    original  \n"
                1 -> RUN_INTERRUPTED_NOTICE
                else -> "line $i"
            }
            val message = prompt("seed") { user(original) }.messages.single()
            history.append(id, MessageEvent("event-$i", "r", i.toLong(), execution, message))
        }
        val fake = Fake { text("    result  \n") }
        ChatAgent(ToolRegistry {}, { error("offline") }, history, fake).use { chat ->
            val small = chat.ready()
            assertTrue(small.hasOlderMessages)
            assertTrue(chat.loadOlderMessages())
            val full = chat.ready()
            assertFalse(full.hasOlderMessages)
            assertEquals("    original  \n", full.lines.first().text)
            assertEquals(RUN_INTERRUPTED_NOTICE, full.lines[1].text)
            assertNull(full.lines[1].uiText)
            assertEquals(small.lines.map { it.id }, full.lines.takeLast(250).map { it.id })
            assertTrue(chat.send("send", config))
            val live = chat.finished()
            assertEquals("    result  \n", live.lines.last().text)
            assertTrue(fake.prompts.single().messages.any { it.textContent() == "    original  \n" })
            chat.openSession(id)
            assertEquals(live.lines.last(), chat.ready().lines.last())
        }
    }

    @Test fun knownContextAccountsForSystemSkillsAndRequestedOutputBeforeCreatingSession() = runBlocking {
        val history = TestSessionHistory()
        val fake = Fake { text("unexpected") }
        ChatAgent(ToolRegistry {}, { error("offline") }, history, fake, skillsPrompt = { "S".repeat(6000) }).use { chat ->
            chat.ready()
            chat.updateDraft("retained")
            assertTrue(chat.send("retained", config.copy(model = "qwen3.8-flash", maxOutputTokens = 999_000)))
            assertEquals(Res.string.context_full_start_a_new_chat, chat.finished().error?.resource)
            assertTrue(fake.prompts.isEmpty())
            assertTrue(history.list().isEmpty())
            assertEquals("retained", chat.state.value.draft)
        }
    }

    @Test fun backgroundFinishCannotOverwriteOrDuplicateAnOpeningSession() = runBlocking {
        val history = TestSessionHistory()
        val a = history.create("A").id
        val b = history.create("B").id
        val reading = CompletableDeferred<Unit>()
        val finishRead = CompletableDeferred<Unit>()
        val request = CompletableDeferred<Unit>()
        val finishRequest = CompletableDeferred<Unit>()
        var block = false
        val store = object : SessionHistory by history {
            override suspend fun recentRecords(sessionId: String, limit: Int): List<SessionMessage> {
                val snapshot = history.recentRecords(sessionId, limit)
                if (block && sessionId == a) { reading.complete(Unit); finishRead.await() }
                return snapshot
            }
        }
        val fake = Fake {
            request.complete(Unit); finishRequest.await()
            listOf(StreamFrame.TextDelta("partial"), StreamFrame.End("length"))
        }
        ChatAgent(ToolRegistry {}, { error("offline") }, store, fake).use { chat ->
            chat.ready(); chat.openSession(a); chat.ready()
            chat.send("hi", config)
            withTimeout(5000) { request.await() }
            chat.openSession(b)
            withTimeout(5000) { chat.state.first { it.sessionId == b } }
            block = true
            chat.openSession(a)
            withTimeout(5000) { reading.await() }
            finishRequest.complete(Unit)
            finishRead.complete(Unit)
            val settled = chat.finished()
            assertEquals(a, settled.errorSessionId)
            assertEquals(listOf("partial"), settled.lines.filter { it.role == ChatRole.ASSISTANT }.map { it.text })
            assertEquals(settled.lines.size, settled.lines.distinctBy { it.id }.size)
        }
    }

    @Test fun partialAnswerStaysVisibleWhenTheFinalWriteFails() = runBlocking {
        val history = object : SessionHistory by TestSessionHistory() {
            override suspend fun append(sessionId: String, event: SessionEvent): SessionEvent {
                if (event is AgentExecutionFailedEvent) error("disk full")
                return event
            }
        }
        val fake = Fake { listOf(StreamFrame.TextDelta("retained"), StreamFrame.End("length")) }
        ChatAgent(ToolRegistry {}, { error("offline") }, history, fake).use { chat ->
            chat.ready()
            assertTrue(chat.send("request", config))
            val result = chat.finished()
            assertEquals(Res.string.conversation_history_operation_failed, result.error?.resource)
            assertEquals("retained", result.lines.single { it.role == ChatRole.ASSISTANT }.text)
            assertNull(result.continuationRunId)
        }
    }

    @Test fun largeImmediateStreamPublishesBatchedSnapshotsAndKeepsEveryCharacter() = runBlocking {
        val reply = ModelReply()
        var updates = 0
        val frames = flow {
            repeat(20_000) { emit(StreamFrame.TextDelta("x")) }
            emit(StreamFrame.End("stop"))
        }
        reply.read(frames, 10_000) { _, _ -> updates++ }
        assertEquals("x".repeat(20_000), reply.finish(emptySet()).textContent())
        assertTrue(updates in 1..1000)
    }
}
