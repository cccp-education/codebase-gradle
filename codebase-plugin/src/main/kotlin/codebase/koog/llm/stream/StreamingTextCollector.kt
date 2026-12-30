package codebase.koog.llm.stream

/**
 * Concatenates text deltas in order.
 */
public object StreamingTextCollector {
    /**
     * Returns the concatenation of all [ModelStreamChunk.TextDelta] texts in
     * emission order; other chunk kinds are ignored.
     */
    public fun collectText(chunks: List<ModelStreamChunk>): String =
        chunks.filterIsInstance<ModelStreamChunk.TextDelta>().joinToString("") { chunk -> chunk.text }
}
