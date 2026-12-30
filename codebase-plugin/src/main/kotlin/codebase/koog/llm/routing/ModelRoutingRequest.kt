package codebase.koog.llm.routing

/**
 * Request to route a [virtualModel] to an approved physical target.
 *
 * @property virtualModel logical model name registered in the router
 * @property thinkingLevel minimum reasoning capability required
 * @property requiredTokens context budget in tokens; `<= 0` ignores the budget
 */
public data class ModelRoutingRequest(
    public val virtualModel: String,
    public val thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
    public val requiredTokens: Long = 0,
)
