package codebase.koog.llm.routing

/**
 * Approved physical target from the Ollama pool.
 *
 * A target is registered by the host when building the router; the model can
 * never invent a target nor widen the approved set.
 *
 * @property id stable unique identifier of the physical instance (e.g. `ollama-11437`)
 * @property provider provider name (e.g. `ollama`)
 * @property model physical model name served by the target
 * @property baseUrl base URL of the physical instance
 * @property maxThinkingLevel highest [ThinkingLevel] the target supports
 * @property maxContextTokens known context window, or `null` when unknown
 * @property costRank relative cost (lower is cheaper)
 */
public data class ModelTarget(
    public val id: String,
    public val provider: String,
    public val model: String,
    public val baseUrl: String,
    public val maxThinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
    public val maxContextTokens: Long? = null,
    public val costRank: Int = 0,
)
