package codebase.koog.agentic

public data class EnforcementRule(
    val sourceChunkId: String,
    val verb: TaxonomyVerb,
    val forbiddenPattern: String,
    val allowedPattern: String?,
    val toolName: String,
    val description: String,
)

public data class EnforcementResult(
    val allowed: Boolean,
    val blockedBy: String?,
    val reason: String?,
) {
    public companion object {
        public fun allowed(): EnforcementResult = EnforcementResult(true, null, null)

        public fun blocked(
            ruleId: String,
            reason: String,
        ): EnforcementResult = EnforcementResult(false, ruleId, reason)
    }
}
