package codebase.store.policy

/**
 * Explicit report returned by a memory / RAG batch operation run under a
 * [MemoryFailurePolicy] (EPIC CB-STATE-POLICY).
 *
 * Counters are always exact; [errors] is bounded by
 * [MemoryOperationReport.MAX_ERRORS] even when [failed] is larger, so the
 * report stays observable without unbounded memory growth.
 *
 * @property policy policy applied to the batch
 * @property succeeded number of items processed successfully
 * @property failed number of items that failed
 * @property skipped number of items voluntarily not processed (e.g. blank content)
 * @property errors bounded error entries (≤ [MAX_ERRORS])
 */
public data class MemoryOperationReport(
    val policy: MemoryFailurePolicy,
    val succeeded: Int,
    val failed: Int,
    val skipped: Int = 0,
    val errors: List<MemoryOperationError> = emptyList(),
) {
    init {
        require(succeeded >= 0) { "succeeded must be >= 0, was $succeeded" }
        require(failed >= 0) { "failed must be >= 0, was $failed" }
        require(skipped >= 0) { "skipped must be >= 0, was $skipped" }
    }

    /** True when at least one item failed under this policy. */
    public fun hasFailures(): Boolean = failed > 0

    public companion object {
        /** Maximum number of error entries kept in a report. */
        public const val MAX_ERRORS: Int = 50

        /** Empty report for [policy] (no item processed). */
        public fun empty(policy: MemoryFailurePolicy): MemoryOperationReport =
            MemoryOperationReport(policy = policy, succeeded = 0, failed = 0, skipped = 0, errors = emptyList())
    }
}
