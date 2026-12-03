package cn.elonzh.hanppie.agent.runtime

import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.base.OpenAICompatibleToolDescriptorSchemaGenerator
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.Message
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString

/** Unknown endpoints decide their own context limit. Known limits include the system, skills and available tools. */
internal fun exceedsContextBudget(model: LLModel, messages: List<Message>, output: Int?, tools: ToolRegistry): Boolean {
    val window = model.contextLength ?: return false
    val messagesSize = messages.sumOf { message -> Json.encodeToString(message.parts).length.toLong() }
    val schemas = OpenAICompatibleToolDescriptorSchemaGenerator()
    val toolsSize = tools.tools.sumOf { tool ->
        (tool.name.length + tool.descriptor.description.length + schemas.generate(tool.descriptor).toString().length).toLong()
    }
    val reserve = output?.toLong() ?: minOf(window / 8, model.maxOutputTokens ?: window)
    return (messagesSize + toolsSize + 2) / 3 + reserve > window
}
