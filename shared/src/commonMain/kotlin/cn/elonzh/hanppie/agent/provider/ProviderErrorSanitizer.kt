package cn.elonzh.hanppie.agent.provider

import ai.koog.http.client.KoogHttpClientException
import kotlinx.coroutines.CancellationException

/**
 * Provider failure stripped of raw HTTP response bodies, authorization headers, arbitrary gateway
 * text, and upstream exception causes so neither Koog internal loggers nor UI/DB persistence can
 * leak credentials or sensitive gateway payloads.
 */
internal class SafeProviderException(
    val category: String,
    val statusCode: Int? = null,
) : RuntimeException(if (statusCode != null) "$category(HTTP $statusCode)" else category, null)

/**
 * Shared provider/runtime error sanitizer.
 *
 * Uses strict allowlisting for provider failures (category + HTTP status code only) while keeping
 * secret redaction for generic host/storage exceptions.
 */
internal object ProviderErrorSanitizer {
    private val authHeaderPattern = Regex("(?i)(Authorization\\s*:\\s*Bearer\\s+)\\S+")
    private val bearerTokenPattern = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._\\-+/=]{6,}")
    private val secretAssignmentPattern = Regex("(?i)((?:api[_-]?key|x-api-key|access[_-]?token|secret)\\s*[:=]\\s*[\"']?)[^\\s\"',;}{]+([\"']?)")

    fun redactSecrets(text: String, configuredApiKey: String? = null): String {
        var result = text
        if (!configuredApiKey.isNullOrBlank()) {
            result = result.replace(configuredApiKey, "[redacted]")
        }
        result = authHeaderPattern.replace(result, "$1[redacted]")
        result = bearerTokenPattern.replace(result, "$1[redacted]")
        result = secretAssignmentPattern.replace(result, "$1[redacted]$2")
        return result
    }

    /**
     * Wraps provider-boundary failures BEFORE Koog's internal graph/node loggers can emit them.
     * Preserves CancellationException untouched.
     */
    fun wrapProviderThrowable(error: Throwable): Throwable {
        if (error is CancellationException || error is SafeProviderException || error is ContextLimitException) return error
        val httpError = findHttpClientException(error)
        if (httpError != null) {
            return SafeProviderException("ProviderHttpError", httpError.statusCode)
        }
        val category = error::class.simpleName?.takeIf(String::isNotBlank) ?: "ProviderError"
        return SafeProviderException(category)
    }

    /** Compact allowlisted summary safe for user-facing banners. */
    fun sanitizeUserSummary(error: Throwable, configuredApiKey: String? = null): String {
        if (error is SafeProviderException) {
            return error.message ?: error.category
        }
        val httpError = findHttpClientException(error)
        if (httpError != null) {
            return "ProviderHttpError(HTTP ${httpError.statusCode})"
        }
        val type = error::class.simpleName ?: "Exception"
        // Allowlist only non-HTTP local diagnostic categories; never reflect arbitrary HTTP bodies.
        val redacted = redactSecrets(error.message.orEmpty(), configuredApiKey)
            .lineSequence()
            .map(String::trim)
            .filter(String::isNotBlank)
            .firstOrNull()
            .orEmpty()
            .take(160)
        return if (redacted.isNotBlank() && !looksLikeHttpPayload(redacted)) "$type: $redacted" else type
    }

    /** Diagnostic record safe for structured logs and persisted failure events. */
    fun sanitizeFailureRecord(error: Throwable, configuredApiKey: String? = null): String {
        val header = sanitizeUserSummary(error, configuredApiKey)
        val frames = error.stackTraceToString()
            .lineSequence()
            .drop(1)
            .map(String::trimStart)
            .filter { line -> line.startsWith("at cn.elonzh.hanppie.") }
            .take(8)
            .joinToString("\n")
        return if (frames.isBlank()) header else "$header\n$frames"
    }

    private fun looksLikeHttpPayload(text: String): Boolean =
        text.contains("Error body", ignoreCase = true) ||
            text.contains("Status code", ignoreCase = true) ||
            text.contains("Error from client", ignoreCase = true) ||
            text.startsWith("{") ||
            text.startsWith("<")

    private fun findHttpClientException(error: Throwable): KoogHttpClientException? {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth++ < 8) {
            if (current is KoogHttpClientException) return current
            current = current.cause
        }
        return null
    }
}
