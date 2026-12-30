package codebase.store.policy

/**
 * Batch result pairing the successfully produced items with their explicit
 * operation report (EPIC CB-STATE-POLICY).
 *
 * @property items items successfully produced (failed or skipped items are absent)
 * @property report explicit operation report (counters + bounded errors)
 * @param T type of the produced items
 */
public data class MemoryBatchResult<T>(
    val items: List<T>,
    val report: MemoryOperationReport,
)
