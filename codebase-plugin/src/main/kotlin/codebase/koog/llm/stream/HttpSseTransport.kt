package codebase.koog.llm.stream

/**
 * [SseTransport] performing a line-based SSE exchange through an injectable
 * [SseHttpExchange] port.
 *
 * The request is built by [StreamRequestFactory.httpRequest] with the API key
 * resolved from [apiKeyProvider] for the request protocol. Non-2xx responses
 * throw [IllegalStateException] with the status code and the first body line
 * truncated to 200 characters (headers and secrets are never echoed). Transport
 * exceptions propagate to the caller, as required by the [SseTransport]
 * contract; streaming is line-oriented SSE.
 */
public class HttpSseTransport(
    private val exchange: SseHttpExchange,
    private val baseUrl: String,
    private val apiKeyProvider: (StreamProtocol) -> String?,
) : SseTransport {
    override fun open(request: ModelStreamRequest): Sequence<String> {
        val httpRequest =
            StreamRequestFactory.httpRequest(
                request = request,
                baseUrl = baseUrl,
                apiKey = apiKeyProvider(request.protocol),
            )
        val response = exchange.send(httpRequest)
        if (response.statusCode !in 200..299) {
            val firstLine =
                response.bodyLines
                    .firstOrNull()
                    .orEmpty()
                    .take(MAX_ERROR_LINE_LENGTH)
            throw IllegalStateException("LLM stream HTTP ${response.statusCode}: $firstLine")
        }
        return response.bodyLines.asSequence()
    }

    private companion object {
        private const val MAX_ERROR_LINE_LENGTH: Int = 200
    }
}
