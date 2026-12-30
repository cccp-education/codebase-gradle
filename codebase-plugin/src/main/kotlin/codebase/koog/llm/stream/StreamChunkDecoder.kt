package codebase.koog.llm.stream

/**
 * Decodes one [SseEvent] into zero or more [ModelStreamChunk]s.
 *
 * Implementations must ignore malformed payloads (return an empty list) and
 * never throw on invalid JSON.
 */
public fun interface StreamChunkDecoder {
    public fun decode(event: SseEvent): List<ModelStreamChunk>
}
