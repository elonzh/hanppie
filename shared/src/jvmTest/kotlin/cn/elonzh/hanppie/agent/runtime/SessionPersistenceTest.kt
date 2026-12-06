package cn.elonzh.hanppie.agent.runtime

import ai.koog.agents.core.agent.execution.AgentExecutionInfo
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import androidx.room3.Room
import cn.elonzh.hanppie.ui.scripts.DirectoryScriptRepository
import cn.elonzh.hanppie.ui.scripts.StoredScript
import cn.elonzh.hanppie.ui.settings.ModelSettings
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.StandardOpenOption.APPEND
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SessionPersistenceTest {
    private val executionInfo = AgentExecutionInfo(null, "test")
    private val model = ModelSettings(apiKey = "unused").llModel

    @Test
    fun sessionChurnKeepsOneStableLockAndLeavesUnrelatedFilesIntact() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-locks-")
        val existingId = "11111111-1111-1111-1111-111111111111"
        try {
            val first = SessionCreatedEvent("event-1", 1, "保留")
            JsonlSessionEventStore(JvmJournalDirectory(directory)).append(existingId, null, first)
            val lock = directory.resolve(".sessions.lock")
            val identity =
                Files.readAttributes(lock, java.nio.file.attribute.BasicFileAttributes::class.java)
                    .fileKey()
            val unrelated = directory.resolve("unrelated.lock")
            Files.writeString(unrelated, "keep")
            val store = JsonlSessionEventStore(JvmJournalDirectory(directory))
            assertEquals(listOf(first), store.read(existingId).events)
            repeat(20) {
                val id = java.util.UUID.randomUUID().toString()
                store.read(id)
                store.append(id, null, SessionCreatedEvent("created", 1, "临时"))
                store.delete(id)
            }
            store.delete(existingId)
            assertEquals(emptyList(), store.sessionIds())
            assertEquals("keep", Files.readString(unrelated))
            assertEquals(
                setOf(".sessions.lock", "unrelated.lock"),
                Files.list(directory)
                    .use { paths -> paths.map { it.fileName.toString() }.toList().toSet() })
            assertEquals(
                identity,
                Files.readAttributes(lock, java.nio.file.attribute.BasicFileAttributes::class.java)
                    .fileKey()
            )
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun corruptSessionJournalDoesNotBlockHealthySessionsDuringInitialize() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-corrupt-iso-")
        val db = openRuntime(directory.resolve("runtime.db"))
        try {
            val eventStore = JsonlSessionEventStore(JvmJournalDirectory(directory.resolve("events")))
            val repository = SessionRepository(eventStore, db.sessionProjectionDao(), db)
            val healthy = repository.create("健康会话")
            val brokenId = "55555555-5555-5555-5555-555555555555"
            Files.writeString(directory.resolve("events/$brokenId.jsonl"), "{not-json}\n")

            repository.initialize()
            assertEquals(listOf(healthy.id), repository.list().map { it.id })
        } finally {
            db.close()
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun competingStoreInstancesCannotBothAppendAtTheSameCursor() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-concurrent-")
        val sessionId = "33333333-3333-3333-3333-333333333333"
        try {
            val stores = List(8) { JsonlSessionEventStore(JvmJournalDirectory(directory)) }
            val results = stores.mapIndexed { index, store ->
                async {
                    try {
                        store.append(
                            sessionId,
                            null,
                            SessionCreatedEvent("event-$index", 1, "竞争")
                        )
                        true
                    } catch (_: SessionCursorConflictException) {
                        false
                    }
                }
            }.awaitAll()
            assertEquals(1, results.count { it })
            assertEquals(1, stores.first().read(sessionId).events.size)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun uncommittedJsonlTailIsQuarantinedBeforeNextAppend() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-tail-")
        val sessionId = "22222222-2222-2222-2222-222222222222"
        try {
            val first = SessionCreatedEvent("event-1", 1, "一")
            JsonlSessionEventStore(JvmJournalDirectory(directory)).append(sessionId, null, first)
            Files.writeString(directory.resolve("$sessionId.jsonl"), "{\"eventType\":", APPEND)

            val reopened = JsonlSessionEventStore(JvmJournalDirectory(directory))
            assertEquals(listOf(first), reopened.read(sessionId).events)
            val second = SessionRenamedEvent("event-2", 2, "二")
            reopened.append(sessionId, first.eventId, second)

            assertEquals(listOf("event-1", "event-2"), reopened.read(sessionId).events.map { it.eventId })
            assertEquals("{\"eventType\":\n",
                Files.readString(directory.resolve("$sessionId.jsonl.tail.corrupt")))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun malformedCommittedJsonlLineIsReported(): Unit = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-corrupt-")
        val sessionId = "55555555-5555-5555-5555-555555555555"
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(directory))
            store.append(sessionId, null, SessionCreatedEvent("event-1", 1, "一"))
            Files.writeString(directory.resolve("$sessionId.jsonl"), "{not-json}\n", APPEND)

            assertFailsWith<SessionEventCorruptionException> { store.read(sessionId) }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun appendRequiresTheExactLastEventCursor() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-cursor-")
        val sessionId = "99999999-9999-9999-9999-999999999999"
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(directory))
            store.append(sessionId, null, SessionCreatedEvent("event-1", 1, "一"))

            val error = assertFailsWith<SessionCursorConflictException> {
                store.append(sessionId, null, SessionRenamedEvent("event-2", 2, "二"))
            }
            assertEquals(null, error.expectedLastEventId)
            assertEquals("event-1", error.actualLastEventId)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun duplicateEventIdIsIdempotentOnlyForIdenticalContent(): Unit = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-id-")
        val sessionId = "88888888-8888-8888-8888-888888888888"
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(directory))
            val event = SessionCreatedEvent("event-1", 1, "一")
            store.append(sessionId, null, event)
            store.append(sessionId, "stale-cursor-is-ignored-for-idempotency", event)
            assertEquals(1, store.read(sessionId).events.size)

            assertFailsWith<SessionEventIdConflictException> {
                store.append(sessionId, event.eventId, event.copy(title = "二"))
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun runtimeDatabaseAndScriptStorageHaveIndependentLifecycles() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-storage-boundary-")
        val runtimePath = directory.resolve("agent-runtime.db")
        var runtimeStorage: AgentRuntimeStorage? = null
        try {
            val scriptRepo = DirectoryScriptRepository(
                userDirectory = io.github.vinceglb.filekit.PlatformFile(directory.resolve("scripts").toString()),
                presetsDirectory = io.github.vinceglb.filekit.PlatformFile(directory.resolve("presets").toString()),
                enablePresetSync = false,
            )
            scriptRepo.insert(
                StoredScript("script", "保留脚本", "def start(): pass", 1, 1),
            )
            runtimeStorage = openAgentRuntimeStorage(runtimePath, directory.resolve("events"))
            val session = runtimeStorage.sessions.create("独立会话")

            assertTrue(Files.exists(runtimePath))
            assertEquals("保留脚本", scriptRepo.all().single().name)
            assertEquals(session.id, runtimeStorage.sessions.list().single().id)
        } finally {
            runtimeStorage?.close()
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun jsonlIsSourceOfTruthAndSqliteProjectionCanBeRebuilt() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-session-")
        var database: AgentRuntimeDatabase? = null
        try {
            database = openRuntime(directory.resolve("agent-runtime.db"))
            val eventStore = JsonlSessionEventStore(JvmJournalDirectory(directory.resolve("events")))
            val repository = SessionRepository(eventStore, database.sessionProjectionDao(), database)
            val session = repository.create("测试会话")
            val runId = "11111111-1111-1111-1111-111111111111"
            val user = prompt("test") { user("检查状态") }.messages.single() as Message.User
            val assistant = prompt("test") { assistant("目前未连接") }.messages.single()
            repository.append(session.id, AgentStartingEvent(
                "event-start", runId, 2, executionInfo, user,
                ModelSettings(apiKey = "must-not-be-recorded").llModel,
            ))
            repository.append(session.id, MessageEvent("event-message", runId, 3, executionInfo, assistant))
            val toolResult = prompt("test-tool-result") {
                user {
                    toolResult(MessagePart.Tool.Result(
                        "call-1",
                        "execute_lab_python",
                        "{\"status\":\"START_COMMAND_SENT\",\"runId\":\"run-1\"}",
                    ))
                }
            }.messages.single()
            repository.append(session.id, MessageEvent("event-tool-result", runId, 4, executionInfo, toolResult))
            repository.append(session.id, AgentCompletedEvent("event-complete", runId, 5, executionInfo))

            assertEquals(listOf(user, assistant, toolResult), repository.messages(session.id))
            assertEquals("目前未连接", repository.list().single().lastMessagePreview)
            val jsonl = Files.readString(directory.resolve("events/${session.id}.jsonl"))
            assertTrue(jsonl.contains("AgentStarting"))
            assertTrue(jsonl.contains("Message"))
            assertFalse(jsonl.contains("StreamFrame"))
            assertTrue(jsonl.contains("检查状态"))
            assertFalse(jsonl.contains("must-not-be-recorded"))

            database.sessionProjectionDao().deleteMessages(session.id)
            assertTrue(database.sessionProjectionDao().messages(session.id).isEmpty())
            repository.rebuild(session.id)
            assertEquals(listOf(user, assistant, toolResult), repository.messages(session.id))

            repository.rename(session.id, "重命名")
            assertEquals("重命名", repository.list().single().title)
            val last = eventStore.read(session.id).lastEventId
            assertEquals(last, repository.find(session.id)?.latestEventId)

            database.close()
            database = openRuntime(directory.resolve("agent-runtime.db"))
            val reopened = SessionRepository(eventStore, database.sessionProjectionDao(), database)
            reopened.initialize()
            assertEquals(listOf(user, assistant, toolResult), reopened.messages(session.id))
            assertEquals("目前未连接", reopened.list().single().lastMessagePreview)
        } finally {
            database?.close()
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun unfinishedRunIsMarkedFailedDuringStartupRecovery() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-run-recovery-")
        val database = openRuntime(directory.resolve("agent-runtime.db"))
        try {
            val eventStore = JsonlSessionEventStore(JvmJournalDirectory(directory.resolve("events")))
            val repository = SessionRepository(eventStore, database.sessionProjectionDao(), database)
            val session = repository.create("恢复")
            val runId = "33333333-3333-3333-3333-333333333333"
            repository.append(session.id, AgentStartingEvent(
                "event-start", runId, 2, executionInfo,
                prompt("test") { user("继续") }.messages.single() as Message.User, model,
            ))

            repository.initialize()

            assertTrue(database.sessionProjectionDao().unfinishedRuns().isEmpty())
            val failed = eventStore.read(session.id).events.filterIsInstance<AgentExecutionFailedEvent>().single()
            assertEquals("ProcessRestart", failed.failure)
            assertTrue(repository.messages(session.id).any { it.textContent() == PROCESS_RESTART_NOTICE })
        } finally {
            database.close()
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun unfinishedSideEffectGetsAKoogToolResultWithoutReexecution() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-tool-recovery-")
        val database = openRuntime(directory.resolve("agent-runtime.db"))
        try {
            val eventStore = JsonlSessionEventStore(JvmJournalDirectory(directory.resolve("events")))
            val repository = SessionRepository(eventStore, database.sessionProjectionDao(), database)
            val session = repository.create("工具恢复")
            val runId = "66666666-6666-6666-6666-666666666666"
            repository.append(session.id, AgentStartingEvent(
                "event-start", runId, 2, executionInfo,
                prompt("test") { user("执行") }.messages.single() as Message.User, model,
            ))
            repository.append(session.id, ToolCallStartingEvent(
                "event-tool", runId, 3, executionInfo,
                MessagePart.Tool.Call("call-side-effect", "execute_lab_python", "{}"),
            ))

            repository.initialize()

            val result = repository.messages(session.id).flatMap { it.parts }
                .filterIsInstance<MessagePart.Tool.Result>().single()
            assertEquals("call-side-effect", result.id)
            assertEquals("execute_lab_python", toolNameFromUnknownNotice(result.output))
            assertTrue(result.isError)
            assertEquals("ProcessRestart",
                eventStore.read(session.id).events.filterIsInstance<AgentExecutionFailedEvent>().single().failure)
        } finally {
            database.close()
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun pendingApprovalIsSafelyRejectedDuringRestartRecovery() = runBlocking {
        val directory = Files.createTempDirectory("hanppie-approval-recovery-")
        val database = openRuntime(directory.resolve("agent-runtime.db"))
        try {
            val eventStore = JsonlSessionEventStore(JvmJournalDirectory(directory.resolve("events")))
            val repository = SessionRepository(eventStore, database.sessionProjectionDao(), database)
            val session = repository.create("审批恢复")
            val runId = "77777777-7777-7777-7777-777777777777"
            repository.append(session.id, AgentStartingEvent(
                "event-start", runId, 2, executionInfo,
                prompt("test") { user("执行") }.messages.single() as Message.User, model,
            ))
            repository.append(session.id, ToolApprovalRequestedEvent(
                "event-approval", runId, 3, executionInfo,
                MessagePart.Tool.Call("call-pending", "execute_lab_python", "{\"source\":\"def start(): pass\"}"),
            ))

            repository.initialize()

            val resolved = eventStore.read(session.id).events.filterIsInstance<ToolApprovalResolvedEvent>().single()
            assertEquals("call-pending", resolved.toolCallId)
            assertFalse(resolved.accepted)
        } finally {
            database.close()
            directory.toFile().deleteRecursively()
        }
    }

    @Test fun incompleteReplyRebuildsFromOneJournalFactAndEnumerationFailurePreservesProjection() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-partial")
        val db = openRuntime(dir.resolve("runtime.db"))
        try {
            val journals = JvmJournalDirectory(dir.resolve("events"))
            val store = JsonlSessionEventStore(journals)
            val dao = db.sessionProjectionDao()
            val repository = SessionRepository(store, dao, db)
            val id = repository.create("conversation").id
            val user = prompt("user") { user("test") }.messages.single() as Message.User
            repository.append(id, AgentStartingEvent("start", "run", 1, executionInfo, user, model))
            val partial = prompt("partial") { assistant("  incomplete  ") }.messages.single() as Message.Assistant
            val limit = AgentExecutionFailedEvent("limit", "run", 2, executionInfo, "length", IncompleteReason.LENGTH, partial)
            repository.append(id, limit)
            repository.append(id, limit)
            repository.rebuild(id)
            assertEquals(SessionMessage("limit", "run", partial, IncompleteReason.LENGTH), repository.records(id).last())
            assertTrue(dao.unfinishedRuns().isEmpty())
            val failing = object : JournalDirectory by journals {
                override fun names(): List<String> = error("unavailable")
            }
            assertFailsWith<IllegalStateException> {
                SessionRepository(JsonlSessionEventStore(failing), dao, db).initialize()
            }
            assertEquals(2, repository.records(id).size)
        } finally { db.close(); dir.toFile().deleteRecursively() }
    }

    @Test fun canonicalDirectoryLeaseHasOnlyOneOwnerAndReleasesExactlyOnce() {
        val first = requireNotNull(RuntimeDirectoryOwners.acquire("same"))
        assertEquals(null, RuntimeDirectoryOwners.acquire("same"))
        first.close()
        val next = requireNotNull(RuntimeDirectoryOwners.acquire("same"))
        first.close()
        assertEquals(null, RuntimeDirectoryOwners.acquire("same"))
        next.close()
    }

    @Test fun repositoryAppendReadsTheJournalOnceIncludingIdempotentRetry() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-journal-reads")
        val db = openRuntime(dir.resolve("runtime.db"))
        try {
            val directory = JvmJournalDirectory(dir.resolve("events"))
            var reads = 0
            val counting = object : JournalDirectory by directory {
                override fun read(name: String): ByteArray? {
                    reads++
                    return directory.read(name)
                }
            }
            val history = SessionRepository(JsonlSessionEventStore(counting), db.sessionProjectionDao(), db)
            val id = history.create("one").id
            val event = SessionRenamedEvent("two", 2, "two")
            repeat(2) {
                reads = 0
                history.append(id, event)
                assertEquals(1, reads)
            }
        } finally { db.close(); dir.toFile().deleteRecursively() }
    }

    @Test fun cachedJournalReusesOnlyAnIdenticalCommittedPrefix() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-journal-prefix")
        val id = java.util.UUID.randomUUID().toString()
        try {
            val store = JsonlSessionEventStore(JvmJournalDirectory(dir))
            val first = SessionCreatedEvent("first", 1, "old")
            store.append(id, null, first)
            val original = store.read(id).events.single()
            val other = JsonlSessionEventStore(JvmJournalDirectory(dir))
            other.append(id, first.eventId, SessionRenamedEvent("second", 2, "second"))
            val extended = store.read(id).events
            kotlin.test.assertSame(original, extended.first())
            assertEquals("second", extended.last().eventId)
            val file = dir.resolve("$id.jsonl")
            Files.writeString(file, Files.readString(file).replace("old", "new"))
            assertEquals(first.copy(title = "new"), store.read(id).events.first())
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun versionOneProjectionMigratesAndRebuildsRunOwnershipFromTheJournal() = runBlocking {
        val dir = Files.createTempDirectory("hanppie-runtime-migration")
        val path = dir.resolve("runtime.db")
        val journal = JsonlSessionEventStore(JvmJournalDirectory(dir.resolve("events")))
        try {
            val originalDb = openRuntime(path)
            val sessionId = try {
                val db = originalDb
                val history = SessionRepository(journal, db.sessionProjectionDao(), db)
                val id = history.create("history").id
                val message = prompt("fixture") { user("  old text  ") }.messages.single() as Message.User
                history.append(id, AgentStartingEvent("start", "old-run", 1, executionInfo, message, model))
                history.append(id, AgentCompletedEvent("end", "old-run", 2, executionInfo))
                id
            } finally { originalDb.close() }
            // Recreate the released v1 projection schema and Room identity with its rows intact.
            androidx.sqlite.driver.bundled.BundledSQLiteDriver().open(path.toString()).use { connection ->
                for (sql in listOf(
                    "ALTER TABLE session_messages DROP COLUMN runId",
                    "ALTER TABLE session_messages DROP COLUMN incompleteReason",
                    "UPDATE room_master_table SET identity_hash = '390ca04b537c15a19e0398a1c91db2ad' WHERE id = 42",
                    "PRAGMA user_version = 1",
                )) connection.prepare(sql).use { it.step() }
            }
            val db = openRuntime(path)
            try {
                val history = SessionRepository(journal, db.sessionProjectionDao(), db)
                history.initialize()
                val restored = history.records(sessionId).single()
                assertEquals("start", restored.id)
                assertEquals("old-run", restored.runId)
                assertEquals("  old text  ", restored.message.textContent())
            } finally { db.close() }
        } finally { dir.toFile().deleteRecursively() }
    }

    private fun openRuntime(path: java.nio.file.Path): AgentRuntimeDatabase = buildAgentRuntimeDatabase(
        Room.databaseBuilder<AgentRuntimeDatabase>(name = path.toString()),
    )
}
