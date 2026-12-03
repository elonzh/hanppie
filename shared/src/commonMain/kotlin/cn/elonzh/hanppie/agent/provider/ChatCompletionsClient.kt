package cn.elonzh.hanppie.agent.provider

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.http.client.ktor.KtorKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.openai.OpenAIChatParams
import ai.koog.prompt.executor.clients.openai.OpenAIClientSettings
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.prompt.streaming.StreamFrame
import cn.elonzh.hanppie.ui.settings.*
import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.*

internal fun chatParams(config: ModelSettings) = OpenAIChatParams(
    maxTokens = config.maxOutputTokens,
    reasoningEffort = config.thinkingDepth.effort,
    parallelToolCalls = false,
)

internal fun chatExecutor(config: ModelSettings, http: HttpClient) =
    MultiLLMPromptExecutor(config.llModel.provider to ChatCompletionsClient(config, http))

internal class ContextLimitException : IllegalStateException("Model context length exceeded")

/** Reuse Koog's message and tool-schema encoders. The endpoint owns generation options and SSE termination. */
private class ChatCompletionsClient(
    private val config: ModelSettings,
    private val transport: HttpClient,
) : OpenAILLMClient(config.apiKey, OpenAIClientSettings(), KtorKoogHttpClient.Factory(transport)) {
    override fun executeStreaming(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): Flow<StreamFrame> = channelFlow {
        val body = requestBody(prompt, model, tools)
        transport.preparePost(config.endpoint.trimEnd('/') + "/chat/completions") {
            bearerAuth(config.apiKey)
            accept(ContentType.Text.EventStream)
            contentType(ContentType.Application.Json)
            setBody(body)
        }.execute { response ->
            if (!response.status.isSuccess()) {
                if (response.status.value in setOf(400, 413, 422)) {
                    if (isContextError(response.bodyAsText()))
                        throw ContextLimitException()
                }
                throw SafeProviderException("ProviderHttpError", response.status.value)
            }
            var finish: String? = null
            var meta = ResponseMetaInfo.Empty
            val done = try {
                response.bodyAsChannel().readEvents { event ->
                    val json = Json.parseToJsonElement(event).jsonObject
                    val error = json["error"]
                    if (error != null && error != JsonNull) {
                        if (isContextError(error.toString())) throw ContextLimitException()
                        throw IllegalStateException("Provider reported a stream error")
                    }
                    val choice = json["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                    if (choice != null) {
                        check(finish == null) { "Unexpected choice after completion" }
                        choice["delta"]?.takeUnless { it == JsonNull }?.jsonObject?.let { delta ->
                            delta.toFrames().forEach { send(it) }
                        }
                        finish = choice.string("finish_reason")
                    }
                    (json["usage"] as? JsonObject)?.let { usage ->
                        meta = ResponseMetaInfo.create(clock, totalTokensCount = usage.int("total_tokens"),
                            inputTokensCount = usage.int("prompt_tokens"), outputTokensCount = usage.int("completion_tokens"))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: ContextLimitException) {
                throw e
            } catch (_: Exception) {
                // A malformed trailer cannot turn a confirmed limit/filter into an unrelated network error.
                // A damaged stream must never authorize calls, even after an otherwise successful choice.
                val unsuccessfulFinish = finish?.trim()?.lowercase()?.takeUnless { it == "stop" || it == "tool_calls" }
                send(StreamFrame.End(unsuccessfulFinish ?: "unexpected_eof", meta))
                return@execute
            }
            send(StreamFrame.End(finish ?: if (done) "done_without_reason" else "unexpected_eof", meta))
        }
    }
    private fun requestBody(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): String {
        val base = serializeProviderChatRequest(convertPromptToMessages(prompt, model), model,
            tools.map { it.toOpenAIChatTool() }, prompt.params.toolChoice?.toOpenAIToolChoice(), prompt.params, true)
        val body = Json.parseToJsonElement(base).jsonObject.toMutableMap()
        body.remove("max_tokens")
        body.remove("max_completion_tokens")
        body.remove("reasoning_effort")
        val host = Url(config.endpoint).host.lowercase()
        val glm = host == "api.z.ai" || host == "open.bigmodel.cn"
        val deepSeek = config.provider == ModelProviderPreset.DEEPSEEK || host == "api.deepseek.com"
        val legacyLimit = deepSeek || glm
        config.maxOutputTokens?.let { body[if (legacyLimit) "max_tokens" else "max_completion_tokens"] = JsonPrimitive(it) }
        val dashScope = config.provider == ModelProviderPreset.DASHSCOPE || host in setOf("dashscope.aliyuncs.com", "dashscope-intl.aliyuncs.com", "dashscope-us.aliyuncs.com")
        val qwen = dashScope && config.model.startsWith("qwen", ignoreCase = true)
        val kimiLegacyToggle = host in setOf("api.moonshot.cn", "api.moonshot.ai") &&
            config.model.startsWith("kimi-k2.", ignoreCase = true)
        val mimo = config.provider == ModelProviderPreset.MIMO || host == "api.xiaomimimo.com"
        when (val depth = config.thinkingDepth) {
            ThinkingDepth.MODEL_DEFAULT -> Unit
            ThinkingDepth.OFF -> when {
                qwen -> body["enable_thinking"] = JsonPrimitive(false)
                deepSeek || glm || mimo || kimiLegacyToggle -> body["thinking"] = buildJsonObject { put("type", "disabled") }
                else -> body["reasoning_effort"] = JsonPrimitive("none")
            }
            else -> body["reasoning_effort"] = JsonPrimitive(requireNotNull(depth.effort).name.lowercase())
        }
        return JsonObject(body).toString()
    }
}

private fun JsonObject.string(key: String) = this[key]?.jsonPrimitive?.contentOrNull

private fun isContextError(body: String): Boolean {
    val error = body.lowercase()
    return "context_length_exceeded" in error || "context length" in error || "context window" in error
}

private fun JsonObject.int(key: String) = this[key]?.jsonPrimitive?.intOrNull

private fun JsonObject.toFrames(): List<StreamFrame> = buildList {
    string("content")?.let { add(StreamFrame.TextDelta(it)) }
    (string("reasoning_content") ?: string("reasoning"))?.let { add(StreamFrame.ReasoningDelta(text = it, index = 0)) }
    this@toFrames["tool_calls"]?.takeUnless { it == JsonNull }?.jsonArray?.forEach { part ->
        val call = part.jsonObject
        val function = call["function"]?.jsonObject
        add(StreamFrame.ToolCallDelta(call.string("id"), function?.string("name"), function?.string("arguments"), call.int("index")))
    }
}

/** Only blank-line-delimited SSE data is committed. A transport EOF cannot complete an unterminated event. */
private suspend fun ByteReadChannel.readEvents(consume: suspend (String) -> Unit): Boolean {
    val data = mutableListOf<String>()
    while (true) {
        val line = readLine() ?: return false
        when {
            line.isEmpty() && data.isNotEmpty() -> {
                val event = data.joinToString("\n")
                data.clear()
                if (event == "[DONE]") return true
                consume(event)
            }
            line == "data" || line.startsWith("data:") -> data += line.substringAfter(':', "").removePrefix(" ")
        }
    }
}
