package codebase.store.policy

/**
 * Mutable accumulator used while applying a [MemoryFailurePolicy] to a
 * memory / RAG batch (EPIC CB-STATE-POLICY).
 *
 * Keeps exact counters and a bounded error list; [report] returns an
 * immutable [MemoryOperationReport].
 *
 * @property policy policy associated with the operation
 * @property maxErrors maximum error entries kept (default [MemoryOperationReport.MAX_ERRORS])
 */
public class MemoryOperationAccumulator(
    public val policy: MemoryFailurePolicy,
    private val maxErrors: Int = MemoryOperationReport.MAX_ERRORS,
) {
    init {
        require(maxErrors >= 0) { "maxErrors must be >= 0, was $maxErrors" }
    }

    /** Number of items processed successfully. */
    public var succeeded: Int = 0
        private set

    /** Number of items that failed. */
    public var failed: Int = 0
        private set

    /** Number of items voluntarily skipped. */
    public var skipped: Int = 0
        private set

    private val errors: MutableList<MemoryOperationError> = mutableListOf()

    /** Defensive snapshot of the bounded error entries recorded so far. */
    public val errorsSnapshot: List<MemoryOperationError>
        get() = errors.toList()

    /** Records one successful item. */
    public fun recordSuccess() {
        succeeded += 1
    }

    /** Records one voluntarily skipped item. */
    public fun recordSkipped() {
        skipped += 1
    }

    /** Records one failed item from [error], returns the bounded entry. */
    public fun recordFailure(
        index: Int?,
        id: String? = null,
        error: Throwable,
    ): MemoryOperationError = recordFailure(index = index, id = id, message = error.message ?: error.javaClass.simpleName)

    /** Records one failed item from [message], returns the bounded entry. */
    public fun recordFailure(
        index: Int?,
        id: String? = null,
        message: String,
    ): MemoryOperationError {
        failed += 1
        val entry = MemoryOperationError.of(index = index, id = id, message = message)
        if (errors.size < maxErrors) errors.add(entry)
        return entry
    }

    /** True when at least one item failed. */
    public fun hasFailures(): Boolean = failed > 0

    /** Builds an immutable report snapshot. */
    public fun report(): MemoryOperationReport =
        MemoryOperationReport(
            policy = policy,
            succeeded = succeeded,
            failed = failed,
            skipped = skipped,
            errors = errors.toList(),
        )
}
