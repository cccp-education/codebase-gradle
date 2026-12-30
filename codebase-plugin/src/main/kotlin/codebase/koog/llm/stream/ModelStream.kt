package codebase.koog.llm.stream

/**
 * Streaming model surface, additive to [codebase.koog.llm.LlmProvider].
 */
public fun interface ModelStream {
    public fun stream(request: ModelStreamRequest): Sequence<ModelStreamChunk>
}
