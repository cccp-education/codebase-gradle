package codebase.koog.llm.stream

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import java.net.URI
import java.net.http.HttpRequest

/**
 * Pure HTTP request and body builder for the supported streaming protocols.
 *
 * No network call happens here: the factory only produces the JSON body, the
 * endpoint URL and the immutable [HttpRequest] consumed by an injectable
 * [SseHttpExchange]. The caller supplies [baseUrl] including the version prefix
 * (for example `https://api.openai.com/v1` or `https://api.anthropic.com/v1`),
 * and [endpointUrl] appends the protocol path (`/responses` or `/messages`).
 */
public object StreamRequestFactory {
    /**
     * Builds the compact JSON body for [request].
     *
     * `OPENAI_RESPONSES`: `model`, `input`, `stream: true`, and the optional
     * `instructions` (`systemPrompt`) and `max_output_tokens` (`maxTokens`).
     * `ANTHROPIC_MESSAGES`: `model`, `max_tokens` (defaults to `1024`),
     * `messages: [{"role":"user","content":prompt}]`, `stream: true`, and the
     * optional `system` (`systemPrompt`).
     */
    public fun jsonBody(request: ModelStreamRequest): String =
        when (request.protocol) {
            StreamProtocol.OPENAI_RESPONSES -> openAiResponsesBody(request)
            StreamProtocol.ANTHROPIC_MESSAGES -> anthropicMessagesBody(request)
        }

    /**
     * Trims trailing `/` from [baseUrl] and appends the protocol endpoint path.
     */
    public fun endpointUrl(
        baseUrl: String,
        protocol: StreamProtocol,
    ): String {
        val trimmed = baseUrl.trimEnd('/')
        val path =
            when (protocol) {
                StreamProtocol.OPENAI_RESPONSES -> "/responses"
                StreamProtocol.ANTHROPIC_MESSAGES -> "/messages"
            }
        return trimmed + path
    }

    /**
     * Builds the POST [HttpRequest] for [request] against [baseUrl].
     *
     * The body is `Content-Type: application/json`. For `OPENAI_RESPONSES` a
     * non-blank [apiKey] adds `Authorization: Bearer <apiKey>`. For
     * `ANTHROPIC_MESSAGES` a non-blank [apiKey] adds `x-api-key: <apiKey>` and
     * the `anthropic-version: 2023-06-01` header is always sent. A null or blank
     * key omits the auth header entirely (no fake auth); server errors surface
     * through the transport.
     */
    public fun httpRequest(
        request: ModelStreamRequest,
        baseUrl: String,
        apiKey: String?,
    ): HttpRequest {
        val builder =
            HttpRequest
                .newBuilder()
                .uri(URI.create(endpointUrl(baseUrl, request.protocol)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody(request)))
        when (request.protocol) {
            StreamProtocol.OPENAI_RESPONSES -> {
                if (!apiKey.isNullOrBlank()) {
                    builder.header("Authorization", "Bearer $apiKey")
                }
            }
            StreamProtocol.ANTHROPIC_MESSAGES -> {
                if (!apiKey.isNullOrBlank()) {
                    builder.header("x-api-key", apiKey)
                }
                builder.header("anthropic-version", "2023-06-01")
            }
        }
        return builder.build()
    }

    private fun openAiResponsesBody(request: ModelStreamRequest): String =
        buildJsonObject {
            put("model", JsonPrimitive(request.model))
            put("input", JsonPrimitive(request.prompt))
            put("stream", JsonPrimitive(true))
            request.systemPrompt?.let { systemPrompt -> put("instructions", JsonPrimitive(systemPrompt)) }
            request.maxTokens?.let { maxTokens -> put("max_output_tokens", JsonPrimitive(maxTokens)) }
        }.toString()

    private fun anthropicMessagesBody(request: ModelStreamRequest): String =
        buildJsonObject {
            put("model", JsonPrimitive(request.model))
            put("max_tokens", JsonPrimitive(request.maxTokens ?: DEFAULT_ANTHROPIC_MAX_TOKENS))
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", JsonPrimitive("user"))
                            put("content", JsonPrimitive(request.prompt))
                        },
                    )
                },
            )
            put("stream", JsonPrimitive(true))
            request.systemPrompt?.let { systemPrompt -> put("system", JsonPrimitive(systemPrompt)) }
        }.toString()

    private const val DEFAULT_ANTHROPIC_MAX_TOKENS: Int = 1024
}
