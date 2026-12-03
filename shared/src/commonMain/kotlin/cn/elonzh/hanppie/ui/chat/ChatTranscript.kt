package cn.elonzh.hanppie.ui.chat

import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import cn.elonzh.hanppie.agent.runtime.*
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.i18n.uiText

internal fun IncompleteReason.feedback(visible: Boolean) = uiText(when (this) {
    IncompleteReason.LENGTH -> if (visible) Res.string.reply_length_limit else Res.string.reply_reasoning_limit
    IncompleteReason.FILTERED -> Res.string.reply_filtered
    IncompleteReason.INTERRUPTED -> Res.string.reply_stream_interrupted
    IncompleteReason.UNCONFIRMED -> Res.string.reply_unconfirmed
    IncompleteReason.UNKNOWN -> Res.string.reply_unknown_finish
})

internal fun MutableList<ChatLine>.appendRecord(record: SessionMessage, activeRunId: String?) {
    val message = record.message
    val reasoning = message.parts.filterIsInstance<MessagePart.Reasoning>()
        .joinToString("") { it.content.joinToString("").ifEmpty { it.summary.orEmpty().joinToString("") } }
    fun addPart(line: ChatLine) { if (none { it.id == line.id }) add(line) }
    if (reasoning.isNotEmpty()) addPart(ChatLine(ChatRole.REASONING, reasoning, id = "${record.id}/reasoning", runId = record.runId))
    val text = message.parts.filterIsInstance<MessagePart.Text>().joinToString("") { it.text }
    val role = when (message) {
        is Message.User -> ChatRole.USER
        is Message.Assistant -> ChatRole.ASSISTANT
        else -> ChatRole.SYSTEM
    }
    val notice = if (message is Message.System) when (text) {
        RUN_INTERRUPTED_NOTICE -> uiText(Res.string.previous_run_interrupted)
        PROCESS_RESTART_NOTICE -> uiText(Res.string.previous_run_interrupted_after_restart)
        else -> toolNameFromUnknownNotice(text)?.let { uiText(Res.string.value_started_result_unknown, it) }
    } else null
    if (text.isNotEmpty()) addPart(ChatLine(role, text, id = "${record.id}/text", runId = record.runId, uiText = notice))
    message.parts.forEachIndexed { index, part ->
        val id = "${record.id}/$index"
        when (part) {
            is MessagePart.Tool.Call -> addPart(ChatLine(ChatRole.TOOL, toolCall = part, id = id, runId = record.runId,
                canceled = record.runId != activeRunId))
            is MessagePart.Tool.Result -> {
                val position = indexOfLast { it.runId == record.runId && it.toolCall?.let { call ->
                    call.id == part.id || call.id == null && call.tool == part.tool
                } == true }
                if (position >= 0) this[position] = this[position].copy(toolResult = part, canceled = false)
                else addPart(ChatLine(ChatRole.TOOL, toolResult = part, id = id, runId = record.runId))
            }
            else -> Unit
        }
    }
    record.incompleteReason?.let { reason ->
        addPart(ChatLine(ChatRole.SYSTEM, id = "${record.id}/notice", runId = record.runId,
            uiText = reason.feedback(text.isNotBlank())))
    }
}
