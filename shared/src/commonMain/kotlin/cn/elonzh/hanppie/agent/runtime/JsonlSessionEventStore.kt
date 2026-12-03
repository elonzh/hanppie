package cn.elonzh.hanppie.agent.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** File-ordered Session event log following the same cursor contract used by DTEmpower. */
internal class JsonlSessionEventStore(private val directory: JournalDirectory) : SessionEventStore {
    private val json = Json { encodeDefaults = true; explicitNulls = false }

    // Accessed under the journal directory lock. Retain at most one active session.
    private data class Validated(val file: String, val bytes: ByteArray, val stream: SessionEventStream)
    private var validated: Validated? = null

    override suspend fun append(sessionId: String, expectedLastEventId: String?, event: SessionEvent) {
        appendChecked(sessionId, event) { current ->
            if (current.lastEventId != expectedLastEventId)
                throw SessionCursorConflictException(expectedLastEventId, current.lastEventId)
        }
    }

    override suspend fun appendAtTail(sessionId: String, event: SessionEvent): SessionEventStream =
        appendChecked(sessionId, event) {}

    private suspend fun appendChecked(sessionId: String, event: SessionEvent, checkCursor: (SessionEventStream) -> Unit) =
        withSessionLock(sessionId) {
            val current = readValidatedFile(sessionId)
            validateEvent(event)
            val stored = current.events.firstOrNull { it.eventId == event.eventId }
            if (stored != null) {
                if (stored != event) throw SessionEventIdConflictException(event.eventId)
                return@withSessionLock current
            }
            checkCursor(current)
            directory.append(path(sessionId), (json.encodeToString(SessionEvent.serializer(), event) + "\n").encodeToByteArray())
            SessionEventStream(current.events + event)
        }

    override suspend fun read(sessionId: String, afterEventId: String?): SessionEventStream =
        withSessionLock(sessionId) {
            val stream = readValidatedFile(sessionId)
            if (afterEventId == null) return@withSessionLock stream
            val cursorIndex = stream.events.indexOfFirst { event -> event.eventId == afterEventId }
            if (cursorIndex < 0) throw SessionCursorNotFoundException(afterEventId)
            SessionEventStream(stream.events.drop(cursorIndex + 1))
        }

    override suspend fun sessionIds(): List<String> = withContext(Dispatchers.IO) {
        directory.names().filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }.filter(::validId)
    }

    override suspend fun delete(sessionId: String) = withSessionLock(sessionId) {
        if (validated?.file == path(sessionId)) validated = null
        directory.delete(path(sessionId))
        directory.delete(corruptTailPath(sessionId))
        // The directory lock survives session deletion, preserving its inode for all contenders.
        Unit
    }

    private fun readValidatedFile(sessionId: String): SessionEventStream {
        val file = path(sessionId)
        val raw = directory.read(file) ?: byteArrayOf()
        val bytes = committedBytes(file, raw)
        val prefix = validated?.takeIf { prior ->
            prior.file == file && prior.bytes.size <= bytes.size &&
                prior.bytes.indices.all { i -> bytes[i] == prior.bytes[i] }
        }
        val offset = prefix?.bytes?.size ?: 0
        if (prefix != null && bytes.size == offset) return prefix.stream
        val events = prefix?.stream?.events.orEmpty().toMutableList()
        val ids = events.mapTo(mutableSetOf()) { it.eventId }
        if (bytes.size > offset) {
            for (line in bytes.decodeToString(offset, bytes.size - 1).lineSequence()) {
                val number = events.size + 1
                if (line.isBlank()) throw SessionEventCorruptionException("Session event log contains a blank line at $number: $file")
                val event = try {
                    json.decodeFromString(SessionEvent.serializer(), line)
                } catch (error: Exception) {
                    throw SessionEventCorruptionException("Cannot read Session event at line $number: $file", error)
                }
                validateEvent(event)
                if (!ids.add(event.eventId)) throw SessionEventCorruptionException("Duplicate Session event ID: ${event.eventId}")
                events += event
            }
        }
        return SessionEventStream(events).also { validated = Validated(file, bytes, it) }
    }

    /** A line is committed only when its newline is durable; any other tail is quarantined and truncated. */
    private fun committedBytes(file: String, bytes: ByteArray): ByteArray {
        if (bytes.isEmpty() || bytes.last() == '\n'.code.toByte()) return bytes
        val tailStart = bytes.indexOfLast { it == '\n'.code.toByte() } + 1
        directory.append(corruptTailPath(file.removeSuffix(SUFFIX)),
            bytes.copyOfRange(tailStart, bytes.size) + byteArrayOf('\n'.code.toByte()))
        directory.truncate(file, tailStart.toLong())
        return bytes.copyOf(tailStart)
    }

    private fun validateEvent(event: SessionEvent) {
        if (event.eventId.isBlank()) throw SessionEventCorruptionException("Session event ID must not be blank")
        if (event.timestamp < 0) throw SessionEventCorruptionException("Session event timestamp must not be negative")
        if (event is AgentRunEvent) {
            if (event.runId.isBlank()) throw SessionEventCorruptionException("Session event runId must not be blank")
            if (event.executionInfo.partName.isBlank()) {
                throw SessionEventCorruptionException("Session event executionInfo.partName must not be blank")
            }
        }
    }

    private suspend fun <T> withSessionLock(sessionId: String, action: () -> T): T =
        withContext(Dispatchers.IO) {
            require(validId(sessionId)) { "Invalid session id" }
            directory.locked(action)
        }

    private fun path(sessionId: String) = sessionId + SUFFIX
    private fun corruptTailPath(sessionId: String) = sessionId + CORRUPT_TAIL_SUFFIX
    private fun validId(value: String) = ID.matches(value)

    private companion object {
        val ID = Regex("[0-9a-fA-F-]{36}")
        const val SUFFIX = ".jsonl"
        const val CORRUPT_TAIL_SUFFIX = ".jsonl.tail.corrupt"
    }
}
