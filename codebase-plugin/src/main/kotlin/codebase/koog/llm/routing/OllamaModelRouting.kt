package codebase.koog.llm.routing

import codebase.koog.llm.pool.OllamaInstanceFactory

/**
 * Adapter that builds a [VirtualModelRouter] over the existing Ollama pool
 * constants (ports 11437-11465), with no network access.
 *
 * Capability map (no invented context numbers):
 * - `gpt-oss:120b-cloud`: `maxThinkingLevel = HIGH`, `costRank = 1`
 * - `gemma4:31b-cloud`: `maxThinkingLevel = MEDIUM`, `costRank = 0`
 * - `maxContextTokens = null` for both (unknown capacity, so a positive budget
 *   fails closed)
 *
 * Models absent from the capability map get [ThinkingLevel.OFF] and `costRank = 0`
 * defensively.
 */
public object OllamaModelRouting {
    private const val DEFAULT_VIRTUAL_MODEL: String = "auto"
    private const val OLLAMA_PROVIDER: String = "ollama"

    private data class ModelCapability(
        val maxThinkingLevel: ThinkingLevel,
        val costRank: Int,
    )

    private val capabilityByModel: Map<String, ModelCapability> =
        mapOf(
            "gpt-oss:120b-cloud" to ModelCapability(maxThinkingLevel = ThinkingLevel.HIGH, costRank = 1),
            "gemma4:31b-cloud" to ModelCapability(maxThinkingLevel = ThinkingLevel.MEDIUM, costRank = 0),
        )

    /**
     * Builds the default router exposing the virtual model `"auto"` whose
     * approved targets are one [ModelTarget] per [OllamaInstanceFactory.create] instance.
     */
    public fun defaultRouter(portRange: IntRange = OllamaInstanceFactory.DEFAULT_PORT_RANGE): VirtualModelRouter {
        val targets =
            OllamaInstanceFactory.create(portRange).map { instance ->
                val capability = capabilityByModel[instance.model]
                ModelTarget(
                    id = instance.id,
                    provider = OLLAMA_PROVIDER,
                    model = instance.model,
                    baseUrl = instance.baseUrl,
                    maxThinkingLevel = capability?.maxThinkingLevel ?: ThinkingLevel.OFF,
                    maxContextTokens = null,
                    costRank = capability?.costRank ?: 0,
                )
            }
        return VirtualModelRouter(mapOf(DEFAULT_VIRTUAL_MODEL to targets))
    }

    /**
     * Convenience route on the default router for the virtual model `"auto"`.
     */
    public fun defaultRoute(
        thinkingLevel: ThinkingLevel,
        requiredTokens: Long = 0,
        portRange: IntRange = OllamaInstanceFactory.DEFAULT_PORT_RANGE,
    ): ModelRoutingDecision =
        defaultRouter(portRange).route(
            ModelRoutingRequest(
                virtualModel = DEFAULT_VIRTUAL_MODEL,
                thinkingLevel = thinkingLevel,
                requiredTokens = requiredTokens,
            ),
        )
}
