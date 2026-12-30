package codebase.koog.llm.stream

/**
 * Request sent to the injectable streaming transport.
 */
public data class ModelStreamRequest(
    public val protocol: StreamProtocol,
    public val model: String,
    public val prompt: String,
    public val systemPrompt: String? = null,
    public val maxTokens: Int? = null,
)
