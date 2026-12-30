package codebase.koog.llm.stream

/**
 * Default stream decoders, one per supported protocol.
 *
 * Returns fresh decoder instances so stateful decoders (Anthropic stop reason)
 * never share state across streams.
 */
public fun defaultDecoders(): Map<StreamProtocol, StreamChunkDecoder> =
    mapOf(
        StreamProtocol.OPENAI_RESPONSES to OpenAiResponsesStreamDecoder(),
        StreamProtocol.ANTHROPIC_MESSAGES to AnthropicMessagesStreamDecoder(),
    )

/**
 * [ModelStream] bridging an injectable [SseTransport] through [SseDecoder] and a
 * per-protocol [StreamChunkDecoder].
 *
 * Each [stream] call uses a fresh decoder instance for the default decoder types
 * so decoder state never leaks between streams. Exceptions thrown by the
 * transport propagate to the caller; decoder malformed payloads are ignored.
 */
public class SseModelStream(
    private val transport: SseTransport,
    private val decoders: Map<StreamProtocol, StreamChunkDecoder> = defaultDecoders(),
) : ModelStream {
    override fun stream(request: ModelStreamRequest): Sequence<ModelStreamChunk> =
        sequence {
            val decoder = decoderFor(request.protocol)
            val sseDecoder = SseDecoder()
            for (line in transport.open(request)) {
                for (event in sseDecoder.feed(line)) {
                    for (chunk in decoder.decode(event)) {
                        yield(chunk)
                    }
                }
            }
            for (event in sseDecoder.finish()) {
                for (chunk in decoder.decode(event)) {
                    yield(chunk)
                }
            }
        }

    private fun decoderFor(protocol: StreamProtocol): StreamChunkDecoder {
        val provided = decoders[protocol]
        return when (provided) {
            null -> freshDefaultDecoder(protocol)
            is OpenAiResponsesStreamDecoder -> OpenAiResponsesStreamDecoder()
            is AnthropicMessagesStreamDecoder -> AnthropicMessagesStreamDecoder()
            else -> provided
        }
    }

    private fun freshDefaultDecoder(protocol: StreamProtocol): StreamChunkDecoder =
        when (protocol) {
            StreamProtocol.OPENAI_RESPONSES -> OpenAiResponsesStreamDecoder()
            StreamProtocol.ANTHROPIC_MESSAGES -> AnthropicMessagesStreamDecoder()
        }
}
