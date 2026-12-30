package codebase.koog.llm.routing

import contracts.llmpool.LlmInstance

/**
 * Thrown when a virtual model request cannot be routed to an approved physical target.
 *
 * The exception carries the requested [virtualModel] and the [reason] reported by the
 * [VirtualModelRouter]. Callers must fail explicitly: routing never falls back to a target
 * outside the router's approved set.
 */
public class ModelRoutingException(
    public val virtualModel: String,
    public val reason: ModelRoutingFailure,
) : IllegalStateException("Virtual model '$virtualModel' routing failed: $reason")

/**
 * Pure adapter from a [VirtualModelRouter] decision to a physical [LlmInstance].
 *
 * No network, no Gradle: routing delegates to [VirtualModelRouter.route] and converts
 * a [ModelRoutingDecision.RoutingFailed] into an explicit [ModelRoutingException].
 */
public object RoutedModelResolver {
    /**
     * Resolves [request] through [router] and returns the routed [ModelTarget].
     *
     * @throws ModelRoutingException when the router reports a [ModelRoutingDecision.RoutingFailed]
     */
    public fun resolve(
        router: VirtualModelRouter,
        request: ModelRoutingRequest,
    ): ModelTarget =
        when (val decision = router.route(request)) {
            is ModelRoutingDecision.Routed -> decision.target
            is ModelRoutingDecision.RoutingFailed -> throw ModelRoutingException(request.virtualModel, decision.reason)
        }

    /**
     * Maps an approved [ModelTarget] to the physical [LlmInstance] contract.
     */
    public fun toLlmInstance(target: ModelTarget): LlmInstance =
        LlmInstance(
            id = target.id,
            baseUrl = target.baseUrl,
            model = target.model,
            volumeTag = target.id,
        )
}
