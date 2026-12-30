package codebase.koog.llm.cache

/**
 * Immutable snapshot of cache counters and bounded size.
 *
 * Counters are cumulative for the lifetime of the cache instance; [size] is the
 * current number of stored entries and [maxSize] the configured capacity.
 */
public data class LlmCacheStats(
    public val hits: Long,
    public val misses: Long,
    public val size: Int,
    public val maxSize: Int,
    public val evictions: Long,
)
