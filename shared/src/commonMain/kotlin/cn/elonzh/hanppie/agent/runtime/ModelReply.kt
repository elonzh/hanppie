package cn.elonzh.hanppie.agent.runtime

import ai.koog.prompt.message.Message
import ai.koog.prompt.streaming.StreamFrame
import ai.koog.prompt.streaming.toMessageResponse
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class IncompleteReason {
    LENGTH, FILTERED, INTERRUPTED, UNCONFIRMED, UNKNOWN;

    companion object {
        fun fromFinish(reason: String?): IncompleteReason? = when (reason?.trim()?.lowercase()) {
            "stop", "tool_calls" -> null
            "length", "max_tokens", "max_output_tokens" -> LENGTH
            "content_filter" -> FILTERED
            null, "unexpected_eof" -> INTERRUPTED
            "done_without_reason" -> UNCONFIRMED
            else -> UNKNOWN
        }
    }
}

internal class IncompleteReply(val reason: IncompleteReason, val partial: Message.Assistant) :
    IllegalStateException(if (reason == IncompleteReason.LENGTH) "Model output was truncated" else "Model response incomplete: $reason")

private class ReasoningPart {
    val text = StringBuilder()
    val summary = StringBuilder()
    var complete: StreamFrame.ReasoningComplete? = null
    var id: String? = null
    var index: Int? = null
    fun frame() = complete ?: StreamFrame.ReasoningComplete(id, listOf(text.toString()), listOf(summary.toString()), index = index)
    fun display() = frame().let { it.content.joinToString("").ifEmpty { it.summary.orEmpty().joinToString("") } }
}

/** Keep only growing text, reasoning parts and tool assembly data. Incomplete calls never leave this boundary. */
internal class ModelReply {
    private val text = StringBuilder()
    private var completedTextLength = 0
    private val reasoning = linkedMapOf<String, ReasoningPart>()
    private val tools = mutableListOf<StreamFrame>()
    private var end: StreamFrame.End? = null
    private var dirty = false
    private fun reasoning(id: String?, index: Int?) =
        reasoning.getOrPut(index?.let { "index:$it" } ?: id ?: "default") { ReasoningPart() }.also {
            it.id = id
            it.index = index
        }

    private fun accept(frame: StreamFrame) {
        check(end == null) { "Unexpected data after model completion" }
        when (frame) {
            is StreamFrame.TextDelta -> text.append(frame.text)
            is StreamFrame.TextComplete -> {
                // A completed text part is authoritative. Koog emits it after its deltas.
                text.setLength(completedTextLength)
                text.append(frame.text)
                completedTextLength = text.length
            }
            is StreamFrame.ReasoningDelta -> reasoning(frame.id, frame.index).apply {
                text.append(frame.text.orEmpty())
                summary.append(frame.summary.orEmpty())
            }
            is StreamFrame.ReasoningComplete -> reasoning(frame.id, frame.index).complete = frame
            is StreamFrame.ToolCallDelta, is StreamFrame.ToolCallComplete -> tools += frame
            is StreamFrame.End -> end = frame
        }
        dirty = true
    }

    private fun publish(update: (String, String) -> Unit) {
        if (!dirty) return
        dirty = false
        update(text.toString(), reasoning.values.joinToString("") { it.display() })
    }

    suspend fun read(frames: Flow<StreamFrame>, timeout: Long, update: (String, String) -> Unit) {
        val lock = Mutex()
        var first = true
        try {
            withTimeout(timeout) {
                val ticker = launch {
                    while (true) {
                        delay(40)
                        lock.withLock { publish(update) }
                    }
                }
                try {
                    frames.collect { frame ->
                        lock.withLock {
                            accept(frame)
                            if (first) { publish(update); first = false }
                        }
                    }
                } finally { ticker.cancel() }
            }
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException || text.isEmpty() && reasoning.isEmpty()) throw e
            currentCoroutineContext().ensureActive()
            throw IncompleteReply(IncompleteReason.INTERRUPTED, message())
        } catch (e: Exception) {
            if (text.isEmpty() && reasoning.isEmpty() && tools.isEmpty()) throw e
            throw IncompleteReply(IncompleteReason.INTERRUPTED, message())
        }
        publish(update)
    }

    private fun message(toolFrames: List<StreamFrame> = emptyList()) = buildList {
        reasoning.values.forEach { add(it.frame()) }
        if (text.isNotEmpty()) add(StreamFrame.TextComplete(text.toString()))
        addAll(toolFrames)
        end?.let(::add)
    }.toMessageResponse()

    fun finish(noArgs: Set<String>): Message.Assistant {
        IncompleteReason.fromFinish(end?.finishReason)?.let { throw IncompleteReply(it, message()) }
        return message(tools.withUsableToolCalls(noArgs))
    }
}
