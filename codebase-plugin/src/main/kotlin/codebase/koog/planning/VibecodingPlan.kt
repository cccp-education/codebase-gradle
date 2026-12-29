package codebase.koog.planning

public enum class RollbackStrategy {
    STOP_ON_ERROR,
    REVERT_AND_CONTINUE,
    MARK_SKIPPED,
    FALLBACK_HUMAN,
}

public data class VibecodingStep(
    val description: String,
    val gradleTask: String,
    val expectedOutput: String,
    val maxRetries: Int = 3,
    val verifyHook: String? = null,
)

public data class VibecodingPlan(
    val steps: List<VibecodingStep>,
    val rollbackStrategy: RollbackStrategy = RollbackStrategy.STOP_ON_ERROR,
)
