package codebase.quality

public enum class QualityVerdict(
    public val severity: Int,
) {
    PASS(0),
    NEEDS_FIX(1),
    FAIL(2),
    ;

    public companion object {
        public fun worse(
            a: QualityVerdict,
            b: QualityVerdict,
        ): QualityVerdict = if (a.severity >= b.severity) a else b

        public fun worst(verdicts: List<QualityVerdict>): QualityVerdict = verdicts.maxByOrNull { it.severity } ?: PASS
    }
}
