package codebase.koog.llm.cache

import java.time.Duration
import java.time.Instant

/**
 * Bounded, thread-safe in-memory response cache with LRU eviction and TTL.
 *
 * - capacity is bounded by [maxSize] entries; putting beyond capacity evicts the
 *   least recently used entry (access-order [LinkedHashMap]);
 * - entries expire after [ttl] according to the injectable [clock]; an expired
 *   entry is removed on read and counts as a miss and an eviction;
 * - [clear] drops stored entries while keeping cumulative counters;
 * - only hashed keys (see [LlmCacheKeyFactory]) are stored, never raw prompts.
 */
public class InMemoryLlmResponseCache(
    private val maxSize: Int = DEFAULT_MAX_SIZE,
    private val ttl: Duration = DEFAULT_TTL,
    private val clock: () -> Instant = { Instant.now() },
) : LlmResponseCache {
    private data class Entry(
        val value: String,
        val expiresAt: Instant,
    )

    private val entries: LinkedHashMap<LlmResponseCacheKey, Entry> =
        LinkedHashMap(16, 0.75f, true)
    private var hits: Long = 0
    private var misses: Long = 0
    private var evictions: Long = 0

    init {
        require(maxSize > 0) { "maxSize must be > 0, got $maxSize" }
        require(!ttl.isZero && !ttl.isNegative) { "ttl must be positive, got $ttl" }
    }

    @Synchronized
    public override fun get(key: LlmResponseCacheKey): String? {
        val entry = entries[key]
        if (entry == null) {
            misses += 1
            return null
        }
        if (!clock().isBefore(entry.expiresAt)) {
            entries.remove(key)
            evictions += 1
            misses += 1
            return null
        }
        hits += 1
        return entry.value
    }

    @Synchronized
    public override fun put(
        key: LlmResponseCacheKey,
        value: String,
    ) {
        entries.remove(key)
        entries[key] = Entry(value = value, expiresAt = clock().plus(ttl))
        while (entries.size > maxSize) {
            val eldest = entries.keys.firstOrNull() ?: break
            entries.remove(eldest)
            evictions += 1
        }
    }

    @Synchronized
    public override fun clear() {
        entries.clear()
    }

    @Synchronized
    public override fun stats(): LlmCacheStats =
        LlmCacheStats(
            hits = hits,
            misses = misses,
            size = entries.size,
            maxSize = maxSize,
            evictions = evictions,
        )

    public companion object {
        public const val DEFAULT_MAX_SIZE: Int = 256
        public val DEFAULT_TTL: Duration = Duration.ofMinutes(10)
    }
}
