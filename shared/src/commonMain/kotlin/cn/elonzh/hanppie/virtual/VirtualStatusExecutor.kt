package cn.elonzh.hanppie.virtual

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import ai.koog.prompt.streaming.StreamFrame
import cn.elonzh.hanppie.agent.tools.RobotStatusTool
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.chat.OfflinePromptExecutor
import cn.elonzh.hanppie.ui.i18n.tr
import kotlin.uuid.Uuid
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json

/** Offline conversation exercise. The normal agent still runs the read-only status tool and persists its result. */
internal class VirtualStatusExecutor : OfflinePromptExecutor() {
    override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = flow {
        val parts = prompt.messages.last().parts
        val result = parts.filterIsInstance<MessagePart.Tool.Result>().firstOrNull()
        delay(250)
        if (result == null) {
            emit(StreamFrame.ToolCallComplete(id = Uuid.random().toString(), name = RobotStatusTool.NAME, content = "{}", index = 0))
            emit(StreamFrame.End("tool_calls"))
            return@flow
        }
        val status = if (result.isError) null else Json.decodeFromString<RobotStatusTool.Result>(result.output)
        val reply = when {
            status == null -> tr(Res.string.virtual_unavailable)
            !status.connected -> tr(Res.string.virtual_offline)
            status.batteryPercent == null -> tr(Res.string.virtual_connecting)
            else -> tr(Res.string.virtual_battery, status.batteryPercent)
        }
        for (part in reply.chunked(3)) {
            emit(StreamFrame.TextDelta(part))
            delay(65)
        }
        emit(StreamFrame.TextComplete(reply))
        emit(StreamFrame.End("stop"))
    }
    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Message.Assistant = unavailable()
    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult = unavailable()
    override fun close() = Unit
}
