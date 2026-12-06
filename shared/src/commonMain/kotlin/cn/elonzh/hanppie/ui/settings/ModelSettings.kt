package cn.elonzh.hanppie.ui.settings

import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.executor.clients.openai.base.models.ReasoningEffort
import ai.koog.prompt.llm.LLModel
import cn.elonzh.hanppie.resources.invalid_output_budget
import cn.elonzh.hanppie.resources.Res
import org.jetbrains.compose.resources.StringResource
import cn.elonzh.hanppie.resources.enter_a_model_and_api_key
import cn.elonzh.hanppie.resources.thinking_depth_default
import cn.elonzh.hanppie.resources.thinking_depth_off
import cn.elonzh.hanppie.resources.thinking_depth_low
import cn.elonzh.hanppie.resources.thinking_depth_medium
import cn.elonzh.hanppie.resources.thinking_depth_high
import cn.elonzh.hanppie.resources.enter_an_https_api_endpoint
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.uiText
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.serialization.Serializable

@Serializable
internal data class ModelSettings(
    val provider: ModelProviderPreset = ModelProviderPreset.DASHSCOPE,
    val endpoint: String = "https://dashscope.aliyuncs.com/compatible-mode/v1",
    val model: String = "deepseek-v4.1-flash-1017",
    val thinkingDepth: ThinkingDepth = ThinkingDepth.MODEL_DEFAULT,
    val apiKey: String = "",
    val maxOutputTokens: Int? = null,
) {
    val llModel: LLModel get() = ModelCatalog.resolve(provider, model)

    fun validationError(requireModel: Boolean = true): UiText? {
        val validEndpoint = runCatching { Url(endpoint) }.getOrNull()?.let { url ->
            url.protocolOrNull == URLProtocol.HTTPS &&
                url.host.isNotBlank() &&
                url.user == null &&
                url.password == null &&
                url.parameters.isEmpty() &&
                url.fragment.isEmpty() &&
                !url.trailingQuery
        } == true
        return when {
            maxOutputTokens != null && maxOutputTokens <= 0 -> uiText(Res.string.invalid_output_budget)
            !validEndpoint -> uiText(Res.string.enter_an_https_api_endpoint)
            (requireModel && model.isBlank()) || apiKey.isBlank() -> uiText(Res.string.enter_a_model_and_api_key)
            else -> null
        }
    }

    fun validate() {
        validationError()?.let { throw IllegalArgumentException(it.resolve()) }
    }

    /** Updates endpoint and clears any bound API key whenever scheme, host, or port changes (R2-ARCH-6). */
    fun withEndpoint(nextEndpoint: String): ModelSettings {
        val originChanged = normalizedEndpointOrigin(endpoint) != normalizedEndpointOrigin(nextEndpoint)
        return copy(
            endpoint = nextEndpoint,
            apiKey = if (originChanged) "" else apiKey,
        )
    }

    override fun toString() = "ModelSettings(provider=$provider, endpoint=$endpoint, model=$model, apiKey=[redacted])"
}

/** Normalized `scheme://host:port` origin used to bind model credentials to their intended target host. */
internal fun normalizedEndpointOrigin(endpoint: String): String? = runCatching {
    val trimmed = endpoint.trim()
    if (trimmed.isEmpty()) return null
    val url = Url(trimmed)
    val protocol = url.protocolOrNull ?: return null
    val host = url.host.lowercase().takeIf { it.isNotBlank() } ?: return null
    "${protocol.name.lowercase()}://$host:${url.port}"
}.getOrNull()

/**
 * How much hidden reasoning the model may spend, sent to the provider as the OpenAI-compatible
 * `reasoning_effort`. `MODEL_DEFAULT` sends nothing so the model keeps its own default.
 */
@Serializable
internal enum class ThinkingDepth(val effort: ReasoningEffort?, val label: StringResource) {
    MODEL_DEFAULT(null, Res.string.thinking_depth_default),
    OFF(ReasoningEffort.NONE, Res.string.thinking_depth_off),
    LOW(ReasoningEffort.LOW, Res.string.thinking_depth_low),
    MEDIUM(ReasoningEffort.MEDIUM, Res.string.thinking_depth_medium),
    HIGH(ReasoningEffort.HIGH, Res.string.thinking_depth_high),
}

@Serializable
internal enum class ModelProviderPreset(
    val displayName: String,
    val defaultEndpoint: String,
    val catalogPath: String,
) {
    DASHSCOPE("DashScope", "https://dashscope.aliyuncs.com/compatible-mode/v1", "/api/v1/models"),
    OPENAI("OpenAI", "https://api.openai.com/v1", "/v1/models"),
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "/v1/models"),
    MIMO("MiMo", "https://api.xiaomimimo.com/v1", "/v1/models"),
    CUSTOM("Custom", "https://api.openai.com/v1", "/v1/models"),
}

/** Maintained model evidence. Unknown model IDs keep safe baseline capabilities and unknown limits. */
internal object ModelCatalog {
    private val textTools: List<LLMCapability> = listOf(
        LLMCapability.Temperature,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
        LLMCapability.Completion,
        LLMCapability.OpenAIEndpoint.Completions,
    )
    private val visionTools: List<LLMCapability> = textTools + LLMCapability.Vision.Image
    private val structuredVisionTools: List<LLMCapability> = visionTools + LLMCapability.Schema.JSON.Standard

    val providers: List<ModelProviderPreset> = ModelProviderPreset.entries
    val models: Map<ModelProviderPreset, List<LLModel>> = mapOf(
        ModelProviderPreset.DASHSCOPE to listOf(
            LLModel(LLMProvider.Alibaba, "deepseek-v4.1-flash-1017", textTools + LLMCapability.Thinking, null, null),
            LLModel(LLMProvider.Alibaba, "qwen3.8-flash", structuredVisionTools + LLMCapability.Thinking, 1_000_000, null),
            LLModel(LLMProvider.Alibaba, "qwen3.8-max", structuredVisionTools + LLMCapability.Thinking, 1_000_000, null),
            LLModel(LLMProvider.Alibaba, "qwen3.5-plus", structuredVisionTools + LLMCapability.Thinking, 1_000_000, null),
            LLModel(LLMProvider.Alibaba, "deepseek-v4-flash", textTools + LLMCapability.Thinking, null, null),
        ),
        ModelProviderPreset.OPENAI to listOf(
            LLModel(LLMProvider.OpenAI, "gpt-5.4-mini", structuredVisionTools + LLMCapability.Thinking, 400_000, 128_000),
            LLModel(LLMProvider.OpenAI, "gpt-5.4", structuredVisionTools + LLMCapability.Thinking, 1_050_000, 128_000),
        ),
        ModelProviderPreset.DEEPSEEK to listOf(
            LLModel(LLMProvider.DeepSeek, "deepseek-v4-flash", textTools + LLMCapability.Thinking, null, null),
            LLModel(LLMProvider.DeepSeek, "deepseek-v4-pro", textTools + LLMCapability.Thinking, null, null),
        ),
        ModelProviderPreset.MIMO to listOf(
            LLModel(LLMProvider("mimo", "MiMo"), "mimo-v2.5", structuredVisionTools + LLMCapability.Thinking, 1_000_000, null),
            LLModel(LLMProvider("mimo", "MiMo"), "mimo-v2.5-pro", textTools + LLMCapability.Thinking, null, null),
        ),
    )

    fun defaults(provider: ModelProviderPreset): ModelSettings = ModelSettings(
        provider = provider,
        endpoint = provider.defaultEndpoint,
        model = models[provider]?.firstOrNull()?.id.orEmpty(),
    )

    fun knownModel(provider: ModelProviderPreset, id: String): LLModel? = models[provider]?.firstOrNull { it.id == id }

    fun resolve(provider: ModelProviderPreset, id: String): LLModel = knownModel(provider, id)
        ?: LLModel(koogProvider(provider), id, textTools, null, null)

    private fun koogProvider(provider: ModelProviderPreset): LLMProvider = when (provider) {
        ModelProviderPreset.DASHSCOPE -> LLMProvider.Alibaba
        ModelProviderPreset.OPENAI -> LLMProvider.OpenAI
        ModelProviderPreset.DEEPSEEK -> LLMProvider.DeepSeek
        ModelProviderPreset.MIMO -> LLMProvider("mimo", "MiMo")
        ModelProviderPreset.CUSTOM -> LLMProvider("custom", "Custom")
    }
}
