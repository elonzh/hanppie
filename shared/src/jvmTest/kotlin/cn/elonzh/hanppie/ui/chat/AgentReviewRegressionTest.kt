package cn.elonzh.hanppie.ui.chat

import ai.koog.agents.core.agent.execution.AgentExecutionInfo
import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.streaming.StreamFrame
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.room3.Room
import cn.elonzh.hanppie.agent.provider.ProviderErrorSanitizer
import cn.elonzh.hanppie.agent.provider.SafeProviderException
import cn.elonzh.hanppie.agent.provider.modelCatalogUrl
import cn.elonzh.hanppie.agent.runtime.*
import cn.elonzh.hanppie.agent.tools.ExecuteLabPythonTool
import cn.elonzh.hanppie.agent.tools.RobotStatusTool
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.scripts.StoredScript
import cn.elonzh.hanppie.ui.settings.ModelProviderPreset
import cn.elonzh.hanppie.ui.settings.ModelSettings
import cn.elonzh.hanppie.ui.speech.SpeechInput
import cn.elonzh.hanppie.ui.speech.SpeechInputState
import java.nio.file.Files
import kotlin.test.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalTestApi::class)
class AgentReviewRegressionTest {
    private val modelConfig = ModelSettings(
        provider = ModelProviderPreset.CUSTOM,
        endpoint = "https://gateway.example.test/openai/v1",
        model = "test-model",
        apiKey = "test-secret-key-999",
    )

    @Test
    fun customEndpointPreservesPathPrefixForModelCatalog() {
        assertEquals(
            "https://gateway.example.test/openai/v1/models",
            modelCatalogUrl(modelConfig),
        )
        assertEquals(
            "https://gateway.example.test/openai/v1/models",
            modelCatalogUrl(modelConfig.copy(endpoint = "https://gateway.example.test/openai/v1/")),
        )
        assertEquals(
            "https://dashscope.aliyuncs.com/api/v1/models",
            modelCatalogUrl(ModelSettings(provider = ModelProviderPreset.DASHSCOPE)),
        )
    }

    @Test
    fun repositoryAppendCatchesUpMissingProjectionEventsAndIsIdempotent() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-repo-catchup-")
        val database = buildAgentRuntimeDatabase(Room.databaseBuilder<AgentRuntimeDatabase>(name = dir.resolve("runtime.db").toString()))
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(dir.resolve("events")))
            val repo = SessionRepository(store, database.sessionProjectionDao(), database)
            val session = repo.create("同步测试")
            val runId = "11111111-1111-1111-1111-111111111111"
            val info = AgentExecutionInfo(null, "test")
            val userMsg = prompt("u") { user("第一句") }.messages.single() as Message.User
            val assistantMsg = prompt("a") { assistant("第二句") }.messages.single()

            // Simulate an event written to JSONL whose SQLite projection previously failed before commit.
            val startEvent = AgentStartingEvent("ev-start", runId, 2, info, userMsg, modelConfig.llModel)
            val beforeLast = store.read(session.id).lastEventId
            store.append(session.id, beforeLast, startEvent)
            assertTrue(repo.messages(session.id).isEmpty(), "SQLite projection should lag behind JSONL before catch-up")

            // Next repository.append must catch up ev-start AND project ev-reply atomically.
            val replyEvent = MessageEvent("ev-reply", runId, 3, info, assistantMsg)
            repo.append(session.id, replyEvent)
            assertEquals(listOf(userMsg, assistantMsg), repo.messages(session.id))

            // Retrying an identical eventId must be a no-op on SQLite count/messages.
            repo.append(session.id, replyEvent)
            assertEquals(listOf(userMsg, assistantMsg), repo.messages(session.id))
            assertEquals(3L, database.sessionProjectionDao().checkpoint(session.id)?.eventCount)
        } finally {
            database.close()
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun restartRecoveryScopesToolCallIdsByRunAndProjectsCanceledApprovals() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-run-scope-")
        val database = buildAgentRuntimeDatabase(Room.databaseBuilder<AgentRuntimeDatabase>(name = dir.resolve("runtime.db").toString()))
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(dir.resolve("events")))
            val repo = SessionRepository(store, database.sessionProjectionDao(), database)
            val session = repo.create("跨轮次")
            val info = AgentExecutionInfo(null, "test")
            val run1 = "11111111-1111-1111-1111-111111111111"
            val run2 = "22222222-2222-2222-2222-222222222222"

            // Run 1 finishes tool call with provider ID "call_1".
            repo.append(session.id, AgentStartingEvent("e1", run1, 1, info, prompt("u1") { user("一") }.messages.single() as Message.User, modelConfig.llModel))
            repo.append(session.id, ToolCallStartingEvent("e2", run1, 2, info, MessagePart.Tool.Call("call_1", "stop_lab", "{}")))
            repo.append(session.id, MessageEvent("e3", run1, 3, info, prompt("r1") { user { toolResult(MessagePart.Tool.Result("call_1", "stop_lab", "{}")) } }.messages.single()))
            repo.append(session.id, AgentCompletedEvent("e4", run1, 4, info, "done"))

            // Run 2 reuses provider ID "call_1" for a started tool AND has a pending approval "call_2".
            repo.append(session.id, AgentStartingEvent("e5", run2, 5, info, prompt("u2") { user("二") }.messages.single() as Message.User, modelConfig.llModel))
            repo.append(session.id, ToolCallStartingEvent("e6", run2, 6, info, MessagePart.Tool.Call("call_1", "execute_lab_python", "{}")))
            repo.append(session.id, ToolApprovalRequestedEvent("e7", run2, 7, info, MessagePart.Tool.Call("call_2", "execute_lab_python", "{}")))

            repo.initialize()

            val results = repo.messages(session.id).flatMap { it.parts }.filterIsInstance<MessagePart.Tool.Result>()
            assertTrue(
                results.any { it.id == "call_1" && toolNameFromUnknownNotice(it.output) == "execute_lab_python" },
                "Run 2 unfinished tool with reused call_1 must still be recovered",
            )
            assertTrue(
                results.any { it.id == "call_2" && it.output == TOOL_CANCELED_BEFORE_START_NOTICE },
                "Pending approval aborted by restart must project a canceled-before-start result",
            )
        } finally {
            database.close()
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun failedSessionCreateDoesNotLeakRunJobAndNextSendSucceeds() = runBlocking {
        var failCreate = true
        val delegate = TestSessionHistory()
        val flaky = object : SessionHistory by delegate {
            override suspend fun create(title: String): AgentSession {
                if (failCreate) throw IllegalStateException("disk busy")
                return delegate.create(title)
            }
        }
        val executor = StaticPromptExecutor {
            listOf(
                StreamFrame.TextDelta("恢复成功"),
                StreamFrame.TextComplete("恢复成功"),
                StreamFrame.End("stop"),
            )
        }
        ChatAgent(ToolRegistry {}, { error("no net") }, flaky, executorOverride = executor).use { agent ->
            withTimeout(5_000) { agent.state.first { it.ready } }
            assertTrue(agent.send("第一次发送", modelConfig))
            withTimeout(5_000) { agent.state.first { !it.running && it.error != null } }
            assertEquals(ChatPhase.IDLE, agent.state.value.phase)

            failCreate = false
            assertTrue(agent.send("第二次发送", modelConfig))
            val finished = withTimeout(5_000) { agent.state.first { !it.running && it.replyRevision > 0 } }
            assertNull(finished.error)
            assertEquals("恢复成功", finished.lastReply)
        }
    }

    @Test
    fun terminalToolBatchedWithAnotherToolIsRejectedBeforeExecution() = runBlocking {
        var statusCalls = 0
        var executeCalls = 0
        val registry = ToolRegistry {
            tool(RobotStatusTool {
                statusCalls++
                RobotStatusTool.Result(
                    connected = true,
                    script = RobotStatusTool.ScriptRun(phase = cn.elonzh.hanppie.robot.lab.ScriptRunPhase.IDLE),
                )
            })
            tool(ExecuteLabPythonTool({ StoredScript("s1", "S1", "def start(): pass", 1, 1) }) {
                executeCalls++
                ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, "r1")
            })
        }
        val executor = StaticPromptExecutor {
            listOf(
                StreamFrame.ToolCallComplete(id = "c1", name = RobotStatusTool.NAME, content = "{}", index = 0),
                StreamFrame.ToolCallComplete(id = "c2", name = ExecuteLabPythonTool.NAME, content = "{\"scriptId\":\"s1\"}", index = 1),
                StreamFrame.End("tool_calls"),
            )
        }
        ChatAgent(registry, { error("no net") }, TestSessionHistory(), executorOverride = executor).use { agent ->
            withTimeout(5_000) { agent.state.first { it.ready } }
            agent.send("查状态并执行", modelConfig)
            val finished = withTimeout(5_000) { agent.state.first { !it.running && it.error != null } }
            assertNotNull(finished.error)
            assertEquals(0, statusCalls, "Non-terminal sibling tool must not execute in a rejected terminal batch")
            assertEquals(0, executeCalls, "Terminal tool must not execute in a multi-tool batch")
        }
    }

    @Test
    fun completedContextAtomicallyDropsIncompleteAndOrphanedToolResults() = runBlocking {
        ChatAgent(ToolRegistry {}, { error("no net") }, TestSessionHistory()).use { agent ->
            val u1 = prompt("u1") { user("hi") }.messages.single()
            val orphanResult = prompt("orphan") {
                user { toolResult(MessagePart.Tool.Result("orphan-1", "robot_status", "{}")) }
            }.messages.single()
            val partialCall = Message.Assistant(
                parts = listOf(
                    MessagePart.Tool.Call("a1", "robot_status", "{}"),
                    MessagePart.Tool.Call("a2", "list_lab_scripts", "{}"),
                ),
                metaInfo = ai.koog.prompt.message.ResponseMetaInfo.Empty,
            )
            val partialResult = prompt("partial") {
                user { toolResult(MessagePart.Tool.Result("a1", "robot_status", "{}")) }
            }.messages.single()
            val u2 = prompt("u2") { user("next") }.messages.single()

            val cleaned = agent.completedContext(listOf(u1, orphanResult, partialCall, partialResult, u2))
            assertEquals(listOf(u1, u2), cleaned)
        }
    }

    @Test
    fun browsingOtherSessionsWorksWhileARunIsActiveAndProtectsActiveSessionFromDeletion() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val history = TestSessionHistory()
        val sessionA = history.create("对话 A")
        val sessionB = history.create("对话 B")
        val executor = StaticPromptExecutor {
            gate.await()
            listOf(
                StreamFrame.TextDelta("来自 A 的回复"),
                StreamFrame.TextComplete("来自 A 的回复"),
                StreamFrame.End("stop"),
            )
        }
        ChatAgent(ToolRegistry {}, { error("no net") }, history, executorOverride = executor).use { agent ->
            withTimeout(5_000) { agent.state.first { it.ready } }
            agent.openSession(sessionA.id)
            withTimeout(5_000) { agent.state.first { it.ready && it.sessionId == sessionA.id } }

            assertTrue(agent.send("执行任务", modelConfig))
            withTimeout(5_000) { agent.state.first { it.running && it.activeRunSessionId == sessionA.id } }

            // Must be able to open session B while A is still running.
            assertTrue(agent.openSession(sessionB.id))
            val browsing = withTimeout(5_000) { agent.state.first { it.sessionId == sessionB.id } }
            assertTrue(browsing.running)
            assertFalse(browsing.viewingActiveRun)
            assertEquals(sessionA.id, browsing.activeRunSessionId)
            assertFalse(agent.deleteSession(sessionA.id), "Cannot delete the actively running conversation")

            // Complete A in the background; B's visible lines must remain untouched.
            gate.complete(Unit)
            withTimeout(5_000) { agent.state.first { !it.running } }
            assertEquals(sessionB.id, agent.state.value.sessionId)
            assertTrue(agent.state.value.lines.isEmpty())

            // Returning to A shows A's completed reply.
            assertTrue(agent.openSession(sessionA.id))
            val backToA = withTimeout(5_000) { agent.state.first { it.sessionId == sessionA.id && it.lines.isNotEmpty() } }
            assertTrue(backToA.lines.any { it.role == ChatRole.ASSISTANT && it.text == "来自 A 的回复" })
        }
    }

    @Test
    fun deleteConversationConfirmsAndSpeechDictationCancelsOnSessionSwitch() = runDesktopComposeUiTest(width = 1000, height = 700) {
        Localization.initialize("en", "en")
        val history = TestSessionHistory()
        val s1 = runBlocking { history.create("First chat") }
        val s2 = runBlocking { history.create("Second chat") }
        var cancelCalls = 0
        val speech = object : SpeechInput {
            override val state = MutableStateFlow(SpeechInputState())
            override fun start() { state.value = state.value.copy(active = true, processing = false) }
            override fun finish() { state.value = state.value.copy(processing = true) }
            override fun cancel() { cancelCalls++; state.value = state.value.copy(active = false, processing = false) }
            override fun consumeResult() { state.value = state.value.copy(result = "") }
            override fun dismissError() { state.value = state.value.copy(error = null) }
            override fun close() = cancel()
        }
        val model = testConsoleModel(sessionHistory = history, voiceInput = speech)
        try {
            setContent {
                TestWorkbenchTheme {
                    ChatPage(model, Modifier.fillMaxSize(), onVoiceInput = { speech.start() })
                }
            }
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.ready && model.chat.state.value.sessions.size == 2 }
            val initialId = model.chat.state.value.sessionId
            val other = if (initialId == s1.id) s2 else s1

            // Start voice dictation in initial session, then switch conversation -> dictation must cancel and late result discarded.
            onNodeWithTag("voice-input").performClick()
            waitForIdle()
            assertTrue(speech.state.value.active)

            onNodeWithText(other.title).performClick()
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.sessionId == other.id }
            assertTrue(cancelCalls >= 1, "Switching conversations must cancel active speech dictation")

            runOnUiThread { speech.state.value = speech.state.value.copy(result = "stale dictation", resultId = 1) }
            waitForIdle()
            assertEquals("", model.chat.state.value.draft, "Stale dictation result from prior session must not leak into new session")

            // Deleting a conversation must show confirmation dialog first.
            onAllNodesWithContentDescription(tr(Res.string.conversation_actions)).onFirst().performClick()
            onNodeWithText(tr(Res.string.delete)).performClick()
            onNodeWithTag("chat-delete-confirm").assertIsDisplayed()
            assertEquals(2, model.chat.state.value.sessions.size, "Conversation must not be deleted before confirmation")
            onNodeWithTag("chat-delete-confirm").performClick()
            waitUntil(timeoutMillis = 5_000) { model.chat.state.value.sessions.size == 1 }
        } finally {
            model.close()
        }
    }

    @Test
    fun providerErrorWrapperDropsCauseAndArbitraryPayload() {
        val raw = IllegalStateException(
            "gateway rejected sk-live-secret-999 body={\"token\":\"abc\"}",
            RuntimeException("cause-secret-xyz"),
        )
        val wrapped = ProviderErrorSanitizer.wrapProviderThrowable(raw)
        assertIs<SafeProviderException>(wrapped)
        assertNull(wrapped.cause)
        assertEquals("IllegalStateException", wrapped.message)
        assertFalse(wrapped.toString().contains("sk-live-secret-999"))
        assertFalse(wrapped.toString().contains("cause-secret-xyz"))
    }

    @Test
    fun staleApprovalTokenCannotSettleSubsequentApproval() = runBlocking {
        var executions = 0
        var deletions = 0
        var turn = 0
        val registry = ToolRegistry {
            tool(cn.elonzh.hanppie.agent.tools.DeleteLabScriptTool({ id -> "Script $id" }) { id ->
                deletions++
                cn.elonzh.hanppie.agent.tools.DeleteLabScriptTool.Result(
                    id, "Script $id", cn.elonzh.hanppie.agent.tools.DeleteLabScriptTool.Status.DELETED,
                )
            })
            tool(ExecuteLabPythonTool({ id -> StoredScript(id, id, "def start(): pass", 1, 1) }) {
                executions++
                ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, "r-$executions")
            })
        }
        val executor = StaticPromptExecutor {
            when (turn++) {
                0 -> listOf(
                    StreamFrame.ToolCallComplete(id = "c1", name = cn.elonzh.hanppie.agent.tools.DeleteLabScriptTool.NAME, content = "{\"scriptId\":\"s1\"}", index = 0),
                    StreamFrame.End("tool_calls"),
                )
                1 -> listOf(
                    StreamFrame.ToolCallComplete(id = "c2", name = ExecuteLabPythonTool.NAME, content = "{\"scriptId\":\"s2\"}", index = 0),
                    StreamFrame.End("tool_calls"),
                )
                else -> listOf(
                    StreamFrame.TextDelta("完成"),
                    StreamFrame.TextComplete("完成"),
                    StreamFrame.End("stop"),
                )
            }
        }
        ChatAgent(registry, { error("no net") }, TestSessionHistory(), executorOverride = executor).use { agent ->
            withTimeout(5_000) { agent.state.first { it.ready } }
            agent.send("先拒删除再确认执行", modelConfig)

            val first = withTimeout(5_000) { agent.state.mapNotNull { it.approval }.first() }
            // Reject the first approval so the model moves on and requests a second approval.
            assertTrue(agent.approve(first.id, false))
            assertEquals(0, deletions)

            val second = withTimeout(5_000) { agent.state.mapNotNull { it.approval }.first { it.id != first.id } }
            // Stale token from the first approval must NOT settle the second approval.
            assertFalse(agent.approve(first.id, true))
            assertEquals(second.id, agent.state.value.approval?.id)
            assertEquals(0, executions)

            assertTrue(agent.approve(second.id, true))
            withTimeout(5_000) { agent.state.first { !it.running } }
            assertEquals(1, executions)
            assertEquals(0, deletions)
        }
    }

    @Test
    fun completedContextDropsDuplicateToolResults() = runBlocking {
        ChatAgent(ToolRegistry {}, { error("no net") }, TestSessionHistory()).use { agent ->
            val u1 = prompt("u1") { user("hi") }.messages.single()
            val call = Message.Assistant(
                parts = listOf(MessagePart.Tool.Call("a1", "robot_status", "{}")),
                metaInfo = ai.koog.prompt.message.ResponseMetaInfo.Empty,
            )
            val r1 = prompt("r1") { user { toolResult(MessagePart.Tool.Result("a1", "robot_status", "ok")) } }.messages.single()
            val r2 = prompt("r2") { user { toolResult(MessagePart.Tool.Result("a1", "robot_status", "dup")) } }.messages.single()
            val u2 = prompt("u2") { user("next") }.messages.single()

            val cleaned = agent.completedContext(listOf(u1, call, r1, r2, u2))
            assertEquals(listOf(u1, u2), cleaned, "Duplicate tool results for one call must be dropped atomically")
        }
    }

    @Test
    fun unsentNewChatDraftSurvivesViewingActiveRunAndDictationRejectsStaleGeneration(): Unit = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val history = TestSessionHistory()
        val sessionA = history.create("运行中对话")
        val executor = StaticPromptExecutor {
            gate.await()
            listOf(
                StreamFrame.TextDelta("完成"),
                StreamFrame.TextComplete("完成"),
                StreamFrame.End("stop"),
            )
        }
        ChatAgent(ToolRegistry {}, { error("no net") }, history, executorOverride = executor).use { agent ->
            withTimeout(5_000) { agent.state.first { it.ready } }
            agent.openSession(sessionA.id)
            withTimeout(5_000) { agent.state.first { it.sessionId == sessionA.id } }

            assertTrue(agent.send("执行任务", modelConfig))
            withTimeout(5_000) { agent.state.first { it.running && it.activeRunSessionId == sessionA.id } }

            // Start drafting a new conversation while A runs, then jump back to A, then return to new draft.
            assertTrue(agent.newSession())
            val draftState = withTimeout(5_000) { agent.state.first { it.sessionId == null } }
            val originalGen = draftState.draftGeneration
            agent.updateDraft("未发送的新草稿")
            assertEquals("未发送的新草稿", agent.state.value.draft)

            assertTrue(agent.openSession(sessionA.id))
            withTimeout(5_000) { agent.state.first { it.sessionId == sessionA.id } }

            assertTrue(agent.newSession())
            val returned = withTimeout(5_000) { agent.state.first { it.sessionId == null } }
            assertEquals("未发送的新草稿", returned.draft, "Unsent new-chat draft must survive viewing the active run")
            // Stale dictation generation captured before switching away must be rejected.
            assertFalse(agent.acceptDictation(null, originalGen, "过期的语音识别"))
            assertEquals("未发送的新草稿", agent.state.value.draft)
            // Current generation is accepted.
            assertTrue(agent.acceptDictation(null, returned.draftGeneration, "有效语音"))
            assertEquals("未发送的新草稿\n有效语音", agent.state.value.draft)

            gate.complete(Unit)
            withTimeout(5_000) { agent.state.first { !it.running } }
        }
    }

    @Test
    fun enterInComposerWhileViewingActiveRunDoesNotCancelGeneration() = runDesktopComposeUiTest(width = 1000, height = 700) {
        Localization.initialize("en", "en")
        val gate = CompletableDeferred<Unit>()
        val executor = StaticPromptExecutor {
            gate.await()
            listOf(
                StreamFrame.TextDelta("完整回复"),
                StreamFrame.TextComplete("完整回复"),
                StreamFrame.End("stop"),
            )
        }
        val base = testConsoleModel()
        val customChat = ChatAgent(ToolRegistry {}, { error("no net") }, TestSessionHistory(), executorOverride = executor)
        val controller = object : cn.elonzh.hanppie.ui.app.ConsoleController by base {
            override val chat: ChatAgent = customChat
            override val modelSettings = MutableStateFlow(modelConfig)
        }
        try {
            setContent {
                TestWorkbenchTheme {
                    ChatPage(controller, Modifier.fillMaxSize())
                }
            }
            waitUntil(timeoutMillis = 5_000) { customChat.state.value.ready }
            assertTrue(customChat.send("启动任务", modelConfig))
            waitUntil(timeoutMillis = 5_000) { customChat.state.value.viewingActiveRun }

            onNodeWithTag("chat-input").performTextInput("下一条消息")
            onNodeWithTag("chat-input").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertTrue(customChat.state.value.viewingActiveRun, "Pressing Enter in composer must not cancel active run")
            assertEquals("下一条消息", customChat.state.value.draft)

            gate.complete(Unit)
            waitUntil(timeoutMillis = 5_000) { !customChat.state.value.running }
            assertEquals("完整回复", customChat.state.value.lastReply)
        } finally {
            gate.complete(Unit)
            customChat.close()
            base.close()
        }
    }

    @Test
    fun repositoryRebuildsMissingProjectionRowOnInitialize() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-repo-missing-row-")
        val database = buildAgentRuntimeDatabase(Room.databaseBuilder<AgentRuntimeDatabase>(name = dir.resolve("runtime.db").toString()))
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(dir.resolve("events")))
            val repo = SessionRepository(store, database.sessionProjectionDao(), database)
            val session = repo.create("修复测试")
            val info = AgentExecutionInfo(null, "test")
            val userMsg = prompt("u") { user("你好") }.messages.single() as Message.User
            repo.append(session.id, AgentStartingEvent("ev1", "11111111-1111-1111-1111-111111111111", 2, info, userMsg, modelConfig.llModel))
            repo.append(session.id, AgentCompletedEvent("ev2", "11111111-1111-1111-1111-111111111111", 3, info, "done"))

            // Simulate corrupted projection where checkpoint exists but messages were lost.
            database.sessionProjectionDao().deleteMessages(session.id)
            assertTrue(repo.messages(session.id).isEmpty())

            repo.initialize()
            assertEquals(listOf(userMsg), repo.messages(session.id), "initialize() must rebuild lagging SQLite message rows")
        } finally {
            database.close()
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun secondaryStorageInstanceRejectsWritesWhilePrimaryHoldsOwnerLock(): Unit = runBlocking {
        val dir = Files.createTempDirectory("hanppie-dual-lock-")
        val primary = cn.elonzh.hanppie.agent.runtime.openAgentRuntimeStorage(dir.resolve("runtime.db"), dir.resolve("events"))
        val secondary = cn.elonzh.hanppie.agent.runtime.openAgentRuntimeStorage(dir.resolve("runtime.db"), dir.resolve("events"))
        try {
            primary.sessions.initialize()
            secondary.sessions.initialize()
            val created = primary.sessions.create("Primary")
            assertEquals("Primary", created.title)
            // Secondary instance without the owner lock must reject mutations (R3-AGENT P1-5).
            assertFailsWith<IllegalStateException> {
                secondary.sessions.create("Secondary")
            }
        } finally {
            secondary.close()
            primary.close()
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun chatSendRejectsMismatchedSessionOrDraftGeneration(): Unit = runBlocking {
        val chat = ChatAgent(
            toolRegistry = ToolRegistry {},
            createHttpClient = { error("no net") },
            sessions = TestSessionHistory(),
            executorOverride = StaticPromptExecutor { listOf(StreamFrame.TextDelta("ok"), StreamFrame.End("stop")) },
        )
        try {
            withTimeout(5_000) { while (!chat.state.value.ready) delay(10) }
            val state = chat.state.value
            assertFalse(
                chat.send(
                    text = "wrong-session",
                    config = modelConfig,
                    expectedSessionId = "non-existent-session-id",
                    expectedDraftGeneration = state.draftGeneration,
                ),
            )
            assertFalse(
                chat.send(
                    text = "stale-draft",
                    config = modelConfig,
                    expectedSessionId = state.sessionId,
                    expectedDraftGeneration = state.draftGeneration + 1L,
                ),
            )
        } finally {
            chat.close()
        }
    }

    @Test
    fun failingToolExecutionDoesNotLeakScriptSourceIntoErrorLogs(): Unit = runBlocking {
        val secretMarker = "SECRET_SCRIPT_TOKEN_987654321"
        val originalErr = System.err
        val captured = java.io.ByteArrayOutputStream()
        System.setErr(java.io.PrintStream(captured, true, Charsets.UTF_8))
        val registry = ToolRegistry {
            tool(cn.elonzh.hanppie.agent.tools.SaveLabScriptTool { _, _, _ ->
                throw IllegalArgumentException("Duplicate script name")
            })
        }
        var turn = 0
        val executor = StaticPromptExecutor {
            if (turn++ == 0) {
                listOf(
                    StreamFrame.ToolCallComplete(
                        id = "call-save-1",
                        name = "save_lab_script",
                        content = """{"name":"Test","source":"def start():\n    # $secretMarker\n    pass\n"}""",
                        index = 0,
                    ),
                    StreamFrame.End("tool_calls"),
                )
            } else {
                listOf(StreamFrame.TextDelta("handled"), StreamFrame.TextComplete("handled"), StreamFrame.End("stop"))
            }
        }
        val chat = ChatAgent(
            toolRegistry = registry,
            createHttpClient = { error("no net") },
            sessions = TestSessionHistory(),
            executorOverride = executor,
        )
        try {
            withTimeout(5_000) { while (!chat.state.value.ready) delay(10) }
            assertTrue(chat.send("save script", modelConfig))
            withTimeout(5_000) { while (chat.state.value.running || chat.state.value.lastReply != "handled") delay(20) }
            val stderrText = captured.toString(Charsets.UTF_8)
            assertFalse(stderrText.contains(secretMarker), "Failing tool execution must never leak script source to stderr logs (R3-AGENT P1-7)")
        } finally {
            System.setErr(originalErr)
            chat.close()
        }
    }
}

private class StaticPromptExecutor(
    private val frames: suspend () -> List<StreamFrame>,
) : PromptExecutor() {
    override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = flow {
        frames().forEach { emit(it) }
    }

    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant =
        error("Streaming path expected")

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
        error("Moderation not used")

    override fun close() = Unit
}
