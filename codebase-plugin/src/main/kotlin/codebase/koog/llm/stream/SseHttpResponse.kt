package codebase.koog.llm.stream

/**
 * Line-based HTTP response returned by the injectable [SseHttpExchange] port.
 */
public data class SseHttpResponse(
    public val statusCode: Int,
    public val bodyLines: List<String>,
)
