package codebase.koog.llm.stream

/**
 * One decoded Server-Sent Events event.
 */
public data class SseEvent(
    public val event: String? = null,
    public val data: String,
    public val id: String? = null,
)
