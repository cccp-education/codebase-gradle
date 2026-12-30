package codebase.store.policy

import kotlin.coroutines.cancellation.CancellationException

/**
 * Pure indexed batch runner applying a [MemoryFailurePolicy]
 * (EPIC CB-STATE-POLICY, no Gradle API, no DB).
 *
 * - [MemoryFailurePolicy.FAIL_FAST]: the first exception is rethrown unchanged.
 * - [MemoryFailurePolicy.LOG_AND_CONTINUE]: exceptions are caught per item,
 *   counted as failures, collected as bounded [MemoryOperationError] entries
 *   and reported via [onFailure]; remaining items continue.
 *
 * A block returning null marks the item as voluntarily skipped (`skipped`)
 * — distinct from `failed`. [CancellationException] is always rethrown.
 */
public object BatchOperationRunner {
    /**
     * Runs [block] over [items] under [policy].
     *
     * @param items indexed items to process
     * @param policy failure policy (default [MemoryFailurePolicy.FAIL_FAST])
     * @param maxErrors maximum error entries kept (default [MemoryOperationReport.MAX_ERRORS])
     * @param idOf optional provider for a safe item identifier (never raw content)
     * @param onFailure invoked for each failure in LOG_AND_CONTINUE mode
     * @param block suspend item operation; null result marks the item skipped
     * @return successful items paired with the explicit report
     * @param T item type
     * @param R successful result type
     */
    public suspend fun <T, R> run(
        items: List<T>,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
        maxErrors: Int = MemoryOperationReport.MAX_ERRORS,
        idOf: (T) -> String? = { null },
        onFailure: (MemoryOperationError) -> Unit = {},
        block: suspend (index: Int, item: T) -> R?,
    ): MemoryBatchResult<R> {
        val accumulator = MemoryOperationAccumulator(policy = policy, maxErrors = maxErrors)
        val results: MutableList<R> = mutableListOf()
        items.forEachIndexed { index, item ->
            try {
                val result = block(index, item)
                if (result == null) {
                    accumulator.recordSkipped()
                } else {
                    results.add(result)
                    accumulator.recordSuccess()
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                val entry = accumulator.recordFailure(index = index, id = idOf(item), error = error)
                if (policy == MemoryFailurePolicy.FAIL_FAST) throw error
                onFailure(entry)
            }
        }
        return MemoryBatchResult(items = results, report = accumulator.report())
    }
}
