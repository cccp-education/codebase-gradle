package codebase.koog.llm.stream

/**
 * One incremental chunk emitted by a model stream.
 */
public sealed interface ModelStreamChunk {
    /**
     * Incremental assistant text.
     */
    public data class TextDelta(
        public val text: String,
    ) : ModelStreamChunk

    /**
     * Incremental reasoning/thinking text.
     */
    public data class ReasoningDelta(
        public val text: String,
    ) : ModelStreamChunk

    /**
     * Incremental tool call information, keyed by a stable [id].
     */
    public data class ToolCallDelta(
        public val id: String,
        public val name: String? = null,
        public val argumentsDelta: String = "",
    ) : ModelStreamChunk

    /**
     * End of stream, optionally carrying the provider stop reason.
     */
    public data class Done(
        public val stopReason: String? = null,
    ) : ModelStreamChunk

    /**
     * Stream error reported by the provider.
     */
    public data class Error(
        public val message: String,
        public val retryable: Boolean = false,
    ) : ModelStreamChunk
}
