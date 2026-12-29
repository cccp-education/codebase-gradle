package codebase.quality

public fun interface QualityChecker {
    public fun check(
        output: String,
        config: QualityGateConfig,
    ): QualityCheckResult
}
