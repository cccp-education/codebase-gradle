package codebase.koog.llm.routing

/**
 * Routes a virtual model request to an approved physical target.
 *
 * The approved routes are fixed at construction time (defensive copy) and the
 * model input can never widen the approved set. Routing failure never falls
 * back to an unapproved target; it always returns a [ModelRoutingDecision.RoutingFailed].
 *
 * Selection is deterministic: among eligible targets (thinking level supported,
 * then budget fitting when a positive budget is requested), the lowest
 * [ModelTarget.costRank] wins, with the lowest [ModelTarget.id] as a stable
 * lexicographic tie-break.
 */
public class VirtualModelRouter(
    routes: Map<String, List<ModelTarget>>,
) {
    private val approvedRoutes: Map<String, List<ModelTarget>> =
        routes.mapValues { (_, targets) -> targets.toList() }

    /**
     * Returns the registered virtual model names.
     */
    public fun virtualModels(): List<String> = approvedRoutes.keys.sorted()

    /**
     * Returns the approved physical targets for [virtualModel] (empty when unknown).
     */
    public fun targetsFor(virtualModel: String): List<ModelTarget> = approvedRoutes[virtualModel].orEmpty().toList()

    /**
     * Routes [request] to a single approved physical target, or reports why it failed.
     */
    public fun route(request: ModelRoutingRequest): ModelRoutingDecision {
        if (request.virtualModel.isBlank()) {
            return ModelRoutingDecision.RoutingFailed(ModelRoutingFailure.NO_VIRTUAL_MODEL)
        }
        val targets = approvedRoutes[request.virtualModel]
        if (targets == null) {
            return ModelRoutingDecision.RoutingFailed(ModelRoutingFailure.NO_VIRTUAL_MODEL)
        }
        if (targets.isEmpty()) {
            return ModelRoutingDecision.RoutingFailed(ModelRoutingFailure.NO_APPROVED_TARGETS)
        }
        val thinkingEligible =
            targets.filter { target -> request.thinkingLevel.ordinal <= target.maxThinkingLevel.ordinal }
        if (thinkingEligible.isEmpty()) {
            return ModelRoutingDecision.RoutingFailed(ModelRoutingFailure.NO_TARGET_SUPPORTS_THINKING_LEVEL)
        }
        val budgetEligible =
            if (request.requiredTokens > 0) {
                thinkingEligible.filter { target ->
                    val capacity = target.maxContextTokens
                    capacity != null && capacity >= request.requiredTokens
                }
            } else {
                thinkingEligible
            }
        if (budgetEligible.isEmpty()) {
            return ModelRoutingDecision.RoutingFailed(ModelRoutingFailure.NO_TARGET_FITS_BUDGET)
        }
        val selected = budgetEligible.minWith(compareBy<ModelTarget> { target -> target.costRank }.thenBy { target -> target.id })
        return ModelRoutingDecision.Routed(selected)
    }
}
