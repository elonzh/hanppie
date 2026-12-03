@file:OptIn(kotlin.uuid.ExperimentalUuidApi::class)

package cn.elonzh.hanppie.agent.runtime

import ai.koog.prompt.message.Message
import kotlin.time.Clock
import kotlin.uuid.Uuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class TestSessionHistory : SessionHistory {
    private val entries = linkedMapOf<String, AgentSession>()
    private val storedMessages = mutableMapOf<String, MutableList<SessionMessage>>()
    private val eventState = MutableStateFlow<List<SessionEvent>>(emptyList())
    val events: List<SessionEvent> get() = eventState.value

    override suspend fun initialize() = Unit

    override suspend fun create(title: String): AgentSession {
        val now = Clock.System.now().toEpochMilliseconds()
        val session = AgentSession(Uuid.random().toString(), title, now, now, null, "")
        entries[session.id] = session
        storedMessages[session.id] = mutableListOf()
        return session
    }

    override suspend fun list() = entries.values.sortedByDescending { it.updatedAtEpochMillis }
    override suspend fun find(id: String) = entries[id]
    override suspend fun records(sessionId: String): List<SessionMessage> = storedMessages[sessionId].orEmpty().toList()

    override suspend fun recentRecords(sessionId: String, limit: Int) = records(sessionId).takeLast(limit)

    override suspend fun completedToolIds(sessionId: String, runId: String) = records(sessionId).filter { it.runId == runId }
        .flatMap { it.message.parts.filterIsInstance<ai.koog.prompt.message.MessagePart.Tool.Result>().mapNotNull { part -> part.id } }.toSet()

    override suspend fun rename(sessionId: String, title: String) {
        entries[sessionId]?.let { entries[sessionId] = it.copy(title = title) }
    }

    override suspend fun delete(sessionId: String) {
        entries.remove(sessionId)
        storedMessages.remove(sessionId)
    }

    override suspend fun append(sessionId: String, event: SessionEvent): SessionEvent {
        eventState.update { it + event }
        val message = when (event) {
            is AgentStartingEvent -> event.message
            is MessageEvent -> event.message
            is AgentExecutionFailedEvent -> event.partial
            else -> null
        }
        message?.let { storedMessages.getOrPut(sessionId) { mutableListOf() } += SessionMessage(event.eventId, (event as AgentRunEvent).runId, it, (event as? AgentExecutionFailedEvent)?.incompleteReason) }
        entries[sessionId]?.let { session ->
            entries[sessionId] = session.copy(
                updatedAtEpochMillis = event.timestamp,
                latestEventId = event.eventId,
                lastMessagePreview = message?.textContent()?.trim()?.take(160) ?: session.lastMessagePreview,
            )
        }
        return event
    }
}
