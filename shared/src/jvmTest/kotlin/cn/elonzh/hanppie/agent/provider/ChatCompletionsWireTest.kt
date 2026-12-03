package cn.elonzh.hanppie.agent.provider

import ai.koog.agents.core.tools.ToolRegistry
import cn.elonzh.hanppie.agent.runtime.*
import cn.elonzh.hanppie.agent.tools.ReadSkillTool
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.chat.*
import cn.elonzh.hanppie.ui.settings.*
import com.sun.net.httpserver.HttpServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import kotlin.test.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*

class ChatCompletionsWireTest {
    private class Endpoint : AutoCloseable {
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val responses = LinkedBlockingQueue<Pair<Int, String>>()
        val requests = LinkedBlockingQueue<JsonObject>()
        init {
            server.createContext("/") { exchange ->
                exchange.use {
                    check(it.requestURI.path.endsWith("/chat/completions") && it.requestMethod == "POST")
                    requests.add(Json.parseToJsonElement(it.requestBody.bufferedReader().readText()).jsonObject)
                    val (status, body) = responses.poll() ?: (500 to "unexpected retry")
                    it.responseHeaders.add("Content-Type", if (status == 200) "text/event-stream" else "application/json")
                    it.sendResponseHeaders(status, 0)
                    it.responseBody.write(body.toByteArray())
                }
            }
            server.start()
        }

        fun client() = HttpClient(OkHttp) {
            engine { addInterceptor { chain ->
                val request = chain.request()
                val local = request.url.newBuilder().scheme("http").host("127.0.0.1").port(server.address.port).build()
                chain.proceed(request.newBuilder().url(local).build())
            } }
        }

        override fun close() = server.stop(0)
    }

    private val config = ModelSettings(provider = ModelProviderPreset.CUSTOM, endpoint = "https://custom.invalid/v1",
        model = "discovered-model", apiKey = "local-fixture")
    private fun chunk(delta: String, finish: String? = null) =
        "data: {\"choices\":[{\"index\":0,\"delta\":$delta,\"finish_reason\":${finish?.let { JsonPrimitive(it) } ?: "null"}}]}\r\n\r\n"

    private suspend fun ChatAgent.settled() = withTimeout(6000) { state.first { it.ready } }

    @Test fun budgetAndReasoningUseTheConfiguredEndpointContract() = runBlocking {
        Endpoint().use { endpoint ->
            ChatAgent(ToolRegistry {}, endpoint::client, TestSessionHistory()).use { chat ->
                chat.settled()
                val cases = listOf(
                    Triple(config, null, null),
                    Triple(config.copy(maxOutputTokens = 7821, thinkingDepth = ThinkingDepth.MEDIUM), "max_completion_tokens", "medium"),
                    Triple(config.copy(provider = ModelProviderPreset.OPENAI, maxOutputTokens = 7821, thinkingDepth = ThinkingDepth.LOW), "max_completion_tokens", "low"),
                    Triple(config.copy(provider = ModelProviderPreset.DEEPSEEK, maxOutputTokens = 7821, thinkingDepth = ThinkingDepth.HIGH), "max_tokens", "high"),
                    Triple(config.copy(endpoint = "https://open.bigmodel.cn/v1", maxOutputTokens = 7821), "max_tokens", null),
                    Triple(config.copy(endpoint = "https://api.moonshot.cn/v1", maxOutputTokens = 7821, thinkingDepth = ThinkingDepth.OFF), "max_completion_tokens", "none"),
                    Triple(config.copy(endpoint = "https://api.moonshot.cn/v1", model = "kimi-k2.6", thinkingDepth = ThinkingDepth.OFF), null, null),
                    Triple(config.copy(endpoint = "https://api.z.ai/api/paas/v4", thinkingDepth = ThinkingDepth.OFF), null, null),
                    Triple(config.copy(provider = ModelProviderPreset.MIMO, thinkingDepth = ThinkingDepth.OFF), null, null),
                    Triple(config.copy(provider = ModelProviderPreset.DEEPSEEK, thinkingDepth = ThinkingDepth.OFF), null, null),
                    Triple(config.copy(provider = ModelProviderPreset.DASHSCOPE, model = "qwen3.8-flash", thinkingDepth = ThinkingDepth.MEDIUM), null, "medium"),
                    Triple(config.copy(provider = ModelProviderPreset.DASHSCOPE, model = "qwen3.8-flash", thinkingDepth = ThinkingDepth.OFF), null, null),
                )
                for ((settings, budgetField, effort) in cases) {
                    endpoint.responses.add(200 to (chunk("""{"content":"ok"}""", "stop") + "data: [DONE]\n\n"))
                    assertTrue(chat.send("hello", settings))
                    assertNull(chat.settled().error)
                    val body = endpoint.requests.remove()
                    assertEquals(listOfNotNull(budgetField), body.keys.filter { it == "max_tokens" || it == "max_completion_tokens" })
                    budgetField?.let { assertEquals(7821, body.getValue(it).jsonPrimitive.int) }
                    assertEquals(effort, body["reasoning_effort"]?.jsonPrimitive?.content)
                    val qwenOff = settings.provider == ModelProviderPreset.DASHSCOPE && settings.thinkingDepth == ThinkingDepth.OFF
                    val nativeOff = settings.thinkingDepth == ThinkingDepth.OFF && !qwenOff && effort == null
                    assertEquals(false.takeIf { qwenOff }, body["enable_thinking"]?.jsonPrimitive?.boolean)
                    assertEquals("disabled".takeIf { nativeOff }, body["thinking"]?.jsonObject?.get("type")?.jsonPrimitive?.content)
                }
            }
        }
    }

    @Test fun incompleteStreamsKeepExactTextAndNeverDispatchToolArguments() = runBlocking {
        Endpoint().use { endpoint ->
            var calls = 0
            val registry = ToolRegistry { tool(ReadSkillTool { _, _ -> calls++; ReadSkillTool.Result("local") }) }
            val history = TestSessionHistory()
            ChatAgent(registry, endpoint::client, history).use { chat ->
                chat.settled()
                for (reason in listOf("length", "max_tokens", "max_output_tokens", "content_filter", "unrecognized", null, "DONE")) {
                    val answer = "    indented  \n"
                    val response = chunk("""{"reasoning":"A"}""") + chunk("""{"reasoning_content":" "}""") +
                        chunk("""{"reasoning_content":"\n"}""") + chunk("""{"reasoning":"B"}""") +
                        chunk(buildJsonObject { put("content", answer) }.toString()) +
                        chunk("""{"tool_calls":[{"index":0,"id":"repeat","function":{"name":"read_skill","arguments":"{\"name\":\"example\"}"}}]}""",
                            reason.takeUnless { it == "DONE" }) + if (reason == "DONE") "data: [DONE]\n\n" else ""
                    endpoint.responses.add(200 to response)
                    assertTrue(chat.send("test", config))
                    val result = chat.settled()
                    assertNotNull(result.error)
                    val event = history.events.filterIsInstance<AgentExecutionFailedEvent>().last()
                    assertNotNull(event.incompleteReason)
                    assertEquals(0, calls)
                    assertTrue(chat.openSession(result.sessionId!!))
                    val reopened = chat.settled()
                    assertEquals(answer, reopened.lines.last { it.role == ChatRole.ASSISTANT }.text)
                    assertEquals("A \nB", reopened.lines.last { it.role == ChatRole.REASONING }.text)
                    assertEquals(result.error, reopened.lines.last().uiText)
                    if (event.incompleteReason == IncompleteReason.LENGTH) {
                        assertEquals(event.runId, reopened.continuationRunId)
                        assertFalse(chat.continueReply(config, "stale"))
                        endpoint.responses.add(200 to chunk("""{"content":"continued"}""", "stop"))
                        assertTrue(chat.continueReply(config, event.runId))
                        assertNull(chat.settled().continuationRunId)
                        val next = endpoint.requests.last()["messages"]!!.jsonArray
                        assertTrue(next.any { it.jsonObject["role"]?.jsonPrimitive?.content == "assistant" && it.jsonObject["content"]?.toString()?.contains("indented") == true })
                        assertFalse(next.any { it.jsonObject.containsKey("tool_calls") && it.jsonObject["tool_calls"] != JsonNull })
                    }
                }
            }
        }
    }

    @Test fun incompleteEventAndMalformedChunkRetainOnlyCommittedText() = runBlocking {
        Endpoint().use { endpoint ->
            ChatAgent(ToolRegistry {}, endpoint::client, TestSessionHistory()).use { chat ->
                chat.settled()
                for (suffix in listOf(chunk("{}", "stop").trimEnd(), "data: invalid-json\n\n")) {
                    endpoint.responses.add(200 to (chunk("""{"content":"accepted"}""") + suffix))
                    assertTrue(chat.send("test", config))
                    val result = chat.settled()
                    assertEquals(Res.string.reply_stream_interrupted, result.error?.resource)
                    assertEquals("accepted", result.lines.last { it.role == ChatRole.ASSISTANT }.text)
                }
            }
        }
    }

    @Test fun aMalformedTrailerPreservesAConfirmedLengthLimit(): Unit = runBlocking {
        Endpoint().use { endpoint ->
            ChatAgent(ToolRegistry {}, endpoint::client, TestSessionHistory()).use { chat ->
                chat.settled()
                endpoint.responses.add(200 to (chunk("""{"content":"partial"}""", "length") + "data: {bad}\n\n"))
                assertTrue(chat.send("request", config))
                val result = chat.settled()
                assertEquals(Res.string.reply_length_limit, result.error?.resource)
                assertNotNull(result.continuationRunId)
            }
        }
    }

    @Test fun confirmedToolCallAndUsageTrailerContinueWithExactlyOneReadOnlyResult() = runBlocking {
        Endpoint().use { endpoint ->
            var calls = 0
            val tools = ToolRegistry { tool(ReadSkillTool { _, _ -> calls++; ReadSkillTool.Result("fixture document") }) }
            ChatAgent(tools, endpoint::client, TestSessionHistory()).use { chat ->
                chat.settled()
                endpoint.responses.add(200 to (chunk("""{"tool_calls":[{"index":0,"id":"s","function":{"name":"read_skill","arguments":"{\"name\":\"fixture\"}"}}]}""", "tool_calls")
                    + "data: {\"choices\":[],\"usage\":{\"total_tokens\":31}}\n\n" + "data: [DONE]\n\n"))
                endpoint.responses.add(200 to chunk("""{"content":"finished"}""", "stop"))
                assertTrue(chat.send("read", config))
                val result = chat.settled()
                assertNull(result.error)
                assertEquals(1, calls)
                assertEquals(2, endpoint.requests.size)
                assertEquals("finished", result.lines.last().text)
            }
        }
    }

    @Test fun reasoningOnlyLimitAndRealContextRejectionAreLocalized() = runBlocking {
        Endpoint().use { endpoint ->
            ChatAgent(ToolRegistry {}, endpoint::client, TestSessionHistory()).use { chat ->
                chat.settled()
                endpoint.responses.add(200 to chunk("""{"reasoning_content":"attempt"}""", "length"))
                assertTrue(chat.send("test", config))
                val empty = chat.settled()
                assertEquals(Res.string.reply_reasoning_limit, empty.error?.resource)
                assertNull(empty.continuationRunId)
                endpoint.responses.add(400 to """{"error":{"code":"context_length_exceeded","message":"local-fixture"}}""")
                assertTrue(chat.send("test", config))
                assertEquals(Res.string.context_full_start_a_new_chat, chat.settled().error?.resource)
            }
        }
    }
}
