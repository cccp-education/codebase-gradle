package codebase.store.policy

/**
 * Explicit failure policy for memory / RAG batch operations
 * (EPIC CB-STATE-POLICY).
 *
 * - [FAIL_FAST] is the default and reproduces the historical behaviour:
 *   the first error is propagated to the caller.
 * - [LOG_AND_CONTINUE] processes the remaining items, counts successes,
 *   failures and skipped items, and returns an explicit report (never
 *   silent).
 */
public enum class MemoryFailurePolicy {
    FAIL_FAST,
    LOG_AND_CONTINUE,
}
