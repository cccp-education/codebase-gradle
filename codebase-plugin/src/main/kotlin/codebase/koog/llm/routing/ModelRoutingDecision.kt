package codebase.koog.llm.routing

/**
 * Result of routing a virtual model request.
 */
public sealed interface ModelRoutingDecision {
    /** The request was routed to an approved physical [target]. */
    public data class Routed(
        public val target: ModelTarget,
    ) : ModelRoutingDecision

    /** No approved physical target satisfies the request. */
    public data class RoutingFailed(
        public val reason: ModelRoutingFailure,
    ) : ModelRoutingDecision
}
