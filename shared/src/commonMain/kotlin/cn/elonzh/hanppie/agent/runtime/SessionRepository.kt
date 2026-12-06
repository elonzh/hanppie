@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package cn.elonzh.hanppie.agent.runtime

import ai.koog.agents.core.agent.execution.AgentExecutionInfo
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import androidx.room3.RoomDatabase
import androidx.room3.withWriteTransaction
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val sessionRepoLogger = KotlinLogging.logger {}

/** Appends Session facts first and maintains a disposable runtime-owned read model. */
internal class SessionRepository(
    private val events: SessionEventStore,
    private val dao: SessionProjectionDao,
    private val database: RoomDatabase,
    private val clock: Clock = Clock.System,
    private val ownsRuntime: Boolean = true,
) : SessionHistory {
    private val json = Json { encodeDefaults = true }
    private val writer = Mutex()

    override suspend fun initialize() {
        // Non-owning secondary instances must never quarantine journals or mutate projections (R4-AGENT P1-5).
        if (!ownsRuntime) return
        val sourceIds = events.sessionIds().toSet()
        dao.sessionIds().filterNot(sourceIds::contains).forEach { orphanedId ->
            database.withWriteTransaction {
                clearProjection(orphanedId)
                dao.deleteSession(orphanedId)
            }
        }
        sourceIds.forEach { sessionId ->
            try {
                val stream = events.read(sessionId)
                if (stream.events.isEmpty()) return@forEach
                rebuildIfNeeded(sessionId, stream)
                rejectUnfinishedApprovals(sessionId, stream.events)
                recoverUnfinishedTools(sessionId, stream.events)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Isolate a corrupt session journal so healthy sessions still load cleanly.
                sessionRepoLogger.warn {
                    "Skipping unreadable session journal $sessionId: ${error::class.simpleName}"
                }
            }
        }
        dao.unfinishedRuns().forEach { run ->
            try {
                val executionInfo = AgentExecutionInfo(null, "processRestartRecovery")
                append(run.sessionId, MessageEvent(
                    eventId = eventId(),
                    runId = run.id,
                    timestamp = now(),
                    executionInfo = executionInfo,
                    message = prompt("process-restart-recovery") { system(PROCESS_RESTART_NOTICE) }.messages.single(),
                ))
                append(run.sessionId, AgentExecutionFailedEvent(
                    eventId = eventId(),
                    runId = run.id,
                    timestamp = now(),
                    executionInfo = executionInfo,
                    failure = "ProcessRestart",
                ))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                sessionRepoLogger.warn {
                    "Could not recover unfinished run ${run.id} in session ${run.sessionId}: ${error::class.simpleName}"
                }
            }
        }
    }

    override suspend fun create(title: String): AgentSession {
        check(ownsRuntime) { "Agent runtime directory is owned by another active instance" }
        val id = Uuid.random().toString()
        append(id, SessionCreatedEvent(eventId(), now(), title.normalizedTitle()))
        return requireNotNull(dao.find(id)).toAgentSession()
    }

    override suspend fun list(): List<AgentSession> = dao.sessions().map(SessionProjectionEntity::toAgentSession)
    override suspend fun find(id: String): AgentSession? = dao.find(id)?.toAgentSession()
    override suspend fun records(sessionId: String): List<SessionMessage> =
        dao.messages(sessionId).map { it.toRecord() }

    override suspend fun recentRecords(sessionId: String, limit: Int): List<SessionMessage> =
        dao.recentMessages(sessionId, limit).asReversed().map { it.toRecord() }

    private fun SessionMessageProjection.toRecord() =
        SessionMessage(eventId, runId, json.decodeFromString<Message>(messageJson), incompleteReason?.let(IncompleteReason::valueOf))

    override suspend fun completedToolIds(sessionId: String, runId: String): Set<String> =
        dao.runMessages(sessionId, runId).flatMap { row ->
            json.decodeFromString<Message>(row.messageJson).parts.filterIsInstance<MessagePart.Tool.Result>().mapNotNull { it.id }
        }.toSet()

    override suspend fun rename(sessionId: String, title: String) {
        check(ownsRuntime) { "Agent runtime directory is owned by another active instance" }
        append(sessionId, SessionRenamedEvent(eventId(), now(), title.normalizedTitle()))
    }

    override suspend fun delete(sessionId: String) {
        check(ownsRuntime) { "Agent runtime directory is owned by another active instance" }
        writer.withLock {
            events.delete(sessionId)
            database.withWriteTransaction {
                clearProjection(sessionId)
                dao.deleteSession(sessionId)
            }
        }
    }

    override suspend fun append(sessionId: String, event: SessionEvent): SessionEvent = writer.withLock {
        check(ownsRuntime) { "Agent runtime directory is owned by another active instance" }
        val stream = events.appendAtTail(sessionId, event)
        database.withWriteTransaction { catchUpProjectionUnlocked(sessionId, stream.events) }
        event
    }

    suspend fun rebuild(sessionId: String) {
        check(ownsRuntime) { "Agent runtime directory is owned by another active instance" }
        writer.withLock { rebuildUnlocked(sessionId) }
    }

    private suspend fun rebuildUnlocked(sessionId: String) {
        val source = events.read(sessionId).events
        database.withWriteTransaction {
            clearProjection(sessionId)
            dao.deleteSession(sessionId)
            source.forEachIndexed { index, event -> project(sessionId, event, index.toLong() + 1L) }
        }
    }

    /**
     * Advances the SQLite projection to match [source] atomically inside the active write transaction.
     *
     * Handles both idempotent retries (no-op when checkpoint already matches tail) and prior partial
     * projection failures (replays all missing journal events in order rather than skipping gaps).
     */
    private suspend fun catchUpProjectionUnlocked(sessionId: String, source: List<SessionEvent>) {
        if (source.isEmpty()) return
        val checkpoint = dao.checkpoint(sessionId)
        val tailId = source.last().eventId
        if (checkpoint != null && checkpoint.lastEventId == tailId && checkpoint.eventCount == source.size.toLong()) {
            return
        }
        val startIndex = if (checkpoint != null) {
            val cursorIndex = source.indexOfFirst { it.eventId == checkpoint.lastEventId }
            if (cursorIndex >= 0 && checkpoint.eventCount == cursorIndex.toLong() + 1L) {
                cursorIndex + 1
            } else {
                -1
            }
        } else {
            -1
        }
        if (startIndex < 0) {
            clearProjection(sessionId)
            dao.deleteSession(sessionId)
            source.forEachIndexed { index, item -> project(sessionId, item, index.toLong() + 1L) }
        } else {
            for (index in startIndex until source.size) {
                project(sessionId, source[index], index.toLong() + 1L)
            }
        }
    }

    private suspend fun rebuildIfNeeded(sessionId: String, source: SessionEventStream) {
        if (source.events.isEmpty()) return
        val checkpoint = dao.checkpoint(sessionId)
        val expectedMessages = source.events.count { it is MessageEvent || it is AgentStartingEvent || it is AgentExecutionFailedEvent && it.partial != null }
        val projected = dao.messages(sessionId)
        val projectedMessages = projected.size
        val missingSessionRow = dao.find(sessionId) == null
        if (checkpoint?.lastEventId != source.lastEventId ||
            checkpoint?.eventCount != source.events.size.toLong() ||
            projectedMessages != expectedMessages || projected.any { it.runId == null } ||
            missingSessionRow
        ) {
            writer.withLock {
                database.withWriteTransaction {
                    clearProjection(sessionId)
                    dao.deleteSession(sessionId)
                    source.events.forEachIndexed { index, event -> project(sessionId, event, index.toLong() + 1L) }
                }
            }
        }
    }

    private suspend fun recoverUnfinishedTools(sessionId: String, source: List<SessionEvent>) {
        val finished = source.filterIsInstance<MessageEvent>().flatMap { event ->
            event.message.parts.filterIsInstance<MessagePart.Tool.Result>()
                .mapNotNull { result -> result.id?.let { event.runId to it } }
        }.toSet()
        source.filterIsInstance<ToolCallStartingEvent>()
            .filter { event -> event.toolCall.id?.let { (event.runId to it) !in finished } ?: false }
            .forEach { event ->
                val toolCallId = requireNotNull(event.toolCall.id)
                val notice = toolOutcomeUnknownNotice(event.toolCall.tool)
                val result = prompt("tool-outcome-recovery") {
                    user { toolResult(MessagePart.Tool.Result(toolCallId, event.toolCall.tool, notice, isError = true)) }
                }.messages.single()
                append(sessionId, MessageEvent(eventId(), event.runId, now(), event.executionInfo, result))
                append(sessionId, MessageEvent(
                    eventId(), event.runId, now(), event.executionInfo,
                    prompt("tool-outcome-recovery-notice") { system(notice) }.messages.single(),
                ))
            }
    }

    private suspend fun rejectUnfinishedApprovals(sessionId: String, source: List<SessionEvent>) {
        val resolved = source.filterIsInstance<ToolApprovalResolvedEvent>()
            .map { it.runId to it.toolCallId }
            .toSet()
        val started = source.filterIsInstance<ToolCallStartingEvent>()
            .mapNotNull { event -> event.toolCall.id?.let { event.runId to it } }
            .toSet()
        val existingResults = source.filterIsInstance<MessageEvent>().flatMap { event ->
            event.message.parts.filterIsInstance<MessagePart.Tool.Result>()
                .mapNotNull { result -> result.id?.let { event.runId to it } }
        }.toSet()
        source.filterIsInstance<ToolApprovalRequestedEvent>()
            .filter { event ->
                val key = event.toolCall.id?.let { event.runId to it } ?: return@filter false
                key !in resolved && key !in started
            }
            .forEach { event ->
                val toolCallId = requireNotNull(event.toolCall.id)
                append(sessionId, ToolApprovalResolvedEvent(
                    eventId(), event.runId, now(), event.executionInfo,
                    toolCallId, accepted = false,
                ))
                if ((event.runId to toolCallId) !in existingResults) {
                    val canceledResult = prompt("tool-approval-recovery") {
                        user {
                            toolResult(
                                MessagePart.Tool.Result(
                                    toolCallId,
                                    event.toolCall.tool,
                                    TOOL_CANCELED_BEFORE_START_NOTICE,
                                    isError = false,
                                ),
                            )
                        }
                    }.messages.single()
                    append(sessionId, MessageEvent(eventId(), event.runId, now(), event.executionInfo, canceledResult))
                }
            }
    }

    private suspend fun clearProjection(sessionId: String) {
        dao.deleteMessages(sessionId)
        dao.deleteRuns(sessionId)
        dao.deleteCheckpoint(sessionId)
    }

    private suspend fun project(sessionId: String, event: SessionEvent, position: Long) {
        val current = dao.find(sessionId)
        when (event) {
            is SessionCreatedEvent -> dao.putSession(SessionProjectionEntity(
                sessionId, event.title, event.timestamp, event.timestamp, event.eventId, "",
            ))
            is SessionRenamedEvent -> current?.let {
                dao.putSession(it.copy(title = event.title, updatedAtEpochMillis = event.timestamp,
                    latestEventId = event.eventId))
            }
            is AgentStartingEvent -> {
                dao.putRun(AgentRunProjection(
                    event.runId, sessionId, event.model.provider.id, event.model.id,
                    event.timestamp, null, null, null,
                ))
                putMessage(sessionId, event.eventId, position, event.timestamp, event.message, current, event.runId)
            }
            is MessageEvent -> putMessage(sessionId, event.eventId, position, event.timestamp, event.message, current, event.runId)
            is AgentCompletedEvent -> dao.finishRun(event.runId, event.timestamp, "COMPLETED", null)
            is AgentExecutionFailedEvent -> {
                event.partial?.let { putMessage(sessionId, event.eventId, position, event.timestamp, it, current, event.runId, event.incompleteReason) }
                dao.finishRun(event.runId, event.timestamp, event.incompleteReason?.name ?: "FAILED", event.failure)
            }
            is AgentExecutionCancelledEvent -> dao.finishRun(event.runId, event.timestamp, "CANCELLED", null)
            is ToolApprovalRequestedEvent,
            is ToolApprovalResolvedEvent,
            is ToolCallStartingEvent,
            -> Unit
        }
        if (event !is SessionCreatedEvent) dao.touchSession(sessionId, event.timestamp, event.eventId)
        dao.putCheckpoint(SessionProjectionCheckpoint(sessionId, event.eventId, position))
    }

    private suspend fun putMessage(
        sessionId: String,
        eventId: String,
        position: Long,
        timestamp: Long,
        message: Message,
        current: SessionProjectionEntity?,
        runId: String,
        incompleteReason: IncompleteReason? = null,
    ) {
        val text = message.textContent()
        dao.putMessage(SessionMessageProjection(
            eventId, sessionId, position, projectedRole(message), text,
            json.encodeToString<Message>(message), runId, incompleteReason?.name, timestamp,
        ))
        current?.let {
            dao.putSession(it.copy(
                updatedAtEpochMillis = timestamp,
                latestEventId = eventId,
                lastMessagePreview = text.trim().takeIf(String::isNotEmpty)
                    ?.takeUnless { preview -> message is Message.System && isRecoveryNotice(preview) }
                    ?.take(160) ?: it.lastMessagePreview,
            ))
        }
    }

    private fun projectedRole(message: Message): String = when {
        message.parts.any { it is MessagePart.Tool.Result } -> "TOOL"
        message.parts.any { it is MessagePart.Tool.Call } -> "TOOL_CALL"
        else -> message.role.name.uppercase()
    }

    private fun String.normalizedTitle() = trim().replace(Regex("\\s+"), " ").take(80).ifBlank { "新对话" }
    private fun isRecoveryNotice(text: String) =
        text == RUN_INTERRUPTED_NOTICE || text == PROCESS_RESTART_NOTICE || toolNameFromUnknownNotice(text) != null
    private fun eventId() = Uuid.random().toString()
    private fun now() = clock.now().toEpochMilliseconds()
}

internal data class SessionMessage(val id: String, val runId: String?, val message: Message, val incompleteReason: IncompleteReason? = null)

internal interface SessionHistory {
    suspend fun initialize()
    suspend fun create(title: String = "新对话"): AgentSession
    suspend fun list(): List<AgentSession>
    suspend fun find(id: String): AgentSession?
    suspend fun records(sessionId: String): List<SessionMessage>
    suspend fun recentRecords(sessionId: String, limit: Int): List<SessionMessage>
    suspend fun messages(sessionId: String): List<Message> = records(sessionId).map { it.message }
    suspend fun completedToolIds(sessionId: String, runId: String): Set<String>
    suspend fun rename(sessionId: String, title: String)
    suspend fun delete(sessionId: String)
    suspend fun append(sessionId: String, event: SessionEvent): SessionEvent
}
