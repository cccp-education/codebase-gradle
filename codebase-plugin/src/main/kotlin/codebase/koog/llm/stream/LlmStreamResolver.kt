package codebase.koog.llm.stream

/**
 * Resolver creating a wired [ModelStream] for a protocol and base URL.
 *
 * Additive to [codebase.koog.llm.LlmProvider.call] (which stays untouched): the
 * returned [SseModelStream] re-creates its decoders per stream call and feeds
 * them lines from an [HttpSseTransport] over the injectable [SseHttpExchange].
 */
public object LlmStreamResolver {
    /**
     * Creates a [ModelStream] wired to [exchange] (defaults to [JdkHttpExchange]).
     *
     * [protocol] is the protocol the caller intends to stream; each
     * [ModelStreamRequest] still carries the protocol used to pick the request
     * shape and the decoder.
     */
    public fun create(
        protocol: StreamProtocol,
        baseUrl: String,
        apiKeyProvider: (StreamProtocol) -> String?,
        exchange: SseHttpExchange = JdkHttpExchange(),
    ): ModelStream = SseModelStream(HttpSseTransport(exchange, baseUrl, apiKeyProvider))
}
