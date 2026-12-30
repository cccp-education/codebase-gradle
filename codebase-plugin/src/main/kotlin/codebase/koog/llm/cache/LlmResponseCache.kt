package codebase.koog.llm.cache

/**
 * Thread-safe response cache port for LLM calls.
 *
 * Implementations must count [get] calls as hits or misses (absent or expired
 * entries are misses) and must never expose the raw prompt through cache keys.
 */
public interface LlmResponseCache {
    public fun get(key: LlmResponseCacheKey): String?

    public fun put(
        key: LlmResponseCacheKey,
        value: String,
    )

    public fun clear()

    public fun stats(): LlmCacheStats
}
