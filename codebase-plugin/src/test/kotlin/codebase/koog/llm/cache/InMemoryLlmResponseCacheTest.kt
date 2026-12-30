package codebase.koog.llm.cache

import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InMemoryLlmResponseCacheTest {
    private val keyA = LlmCacheKeyFactory.key("model-a", "prompt-a")
    private val keyB = LlmCacheKeyFactory.key("model-a", "prompt-b")
    private val keyC = LlmCacheKeyFactory.key("model-a", "prompt-c")

    @Test
    fun `key factory is deterministic and produces a sha256 hex digest`() {
        val first = LlmCacheKeyFactory.key("ollama:gpt-oss", "hello", mapOf("temperature" to "0"))
        val second = LlmCacheKeyFactory.key("ollama:gpt-oss", "hello", mapOf("temperature" to "0"))

        assertEquals(first, second)
        assertEquals(64, first.value.length)
        assertTrue(Regex("[0-9a-f]{64}").matches(first.value))
    }

    @Test
    fun `key factory is order insensitive for parameters and sensitive to their values`() {
        val ordered = LlmCacheKeyFactory.key("model", "prompt", mapOf("a" to "1", "b" to "2"))
        val reordered = LlmCacheKeyFactory.key("model", "prompt", mapOf("b" to "2", "a" to "1"))
        val changedValue = LlmCacheKeyFactory.key("model", "prompt", mapOf("a" to "1", "b" to "3"))

        assertEquals(ordered, reordered)
        assertFalse(ordered == changedValue)
    }

    @Test
    fun `key factory never exposes raw prompt or model in the key`() {
        val prompt = "very-secret-prompt-token-123"
        val key = LlmCacheKeyFactory.key("provider:model", prompt)

        assertFalse(key.value.contains(prompt))
        assertFalse(key.value.contains("provider"))
        assertEquals(64, key.value.length)
    }

    @Test
    fun `put then get returns the stored value and updates hits and misses`() {
        val cache = InMemoryLlmResponseCache()
        cache.put(keyA, "value-a")

        assertNull(cache.get(keyB))
        assertEquals("value-a", cache.get(keyA))
        val stats = cache.stats()
        assertEquals(1, stats.hits)
        assertEquals(1, stats.misses)
        assertEquals(1, stats.size)
        assertEquals(256, stats.maxSize)
        assertEquals(0, stats.evictions)
    }

    @Test
    fun `expired entries are evicted and count as a miss`() {
        var now = Instant.parse("2026-12-30T12:00:00Z")
        val cache =
            InMemoryLlmResponseCache(
                ttl = Duration.ofMinutes(10),
                clock = { now },
            )
        cache.put(keyA, "value-a")

        now = now.plus(Duration.ofMinutes(9))
        assertEquals("value-a", cache.get(keyA))

        now = now.plus(Duration.ofMinutes(2))
        assertNull(cache.get(keyA))
        val stats = cache.stats()
        assertEquals(1, stats.hits)
        assertEquals(1, stats.misses)
        assertEquals(0, stats.size)
    }

    @Test
    fun `maxSize evicts the least recently used entry`() {
        val cache = InMemoryLlmResponseCache(maxSize = 2)
        cache.put(keyA, "value-a")
        cache.put(keyB, "value-b")
        assertEquals("value-a", cache.get(keyA))

        cache.put(keyC, "value-c")

        val stats = cache.stats()
        assertEquals(2, stats.size)
        assertEquals(1, stats.evictions)
        assertNull(cache.get(keyB))
        assertEquals("value-a", cache.get(keyA))
        assertEquals("value-c", cache.get(keyC))
    }

    @Test
    fun `constructor rejects non positive maxSize and ttl`() {
        assertFailsWith<IllegalArgumentException> { InMemoryLlmResponseCache(maxSize = 0) }
        assertFailsWith<IllegalArgumentException> { InMemoryLlmResponseCache(ttl = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { InMemoryLlmResponseCache(ttl = Duration.ofSeconds(-1)) }
    }

    @Test
    fun `clear removes entries and keeps the cache usable under concurrent access`() {
        val cache = InMemoryLlmResponseCache(maxSize = 16)
        val threads =
            (1..4).map { worker ->
                Thread {
                    repeat(50) { index ->
                        val key = LlmCacheKeyFactory.key("model", "prompt-$worker-$index")
                        cache.put(key, "value-$worker-$index")
                        cache.get(key)
                    }
                }
            }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue(cache.stats().size <= 16)

        cache.clear()
        assertEquals(0, cache.stats().size)
        cache.put(keyA, "after-clear")
        assertEquals("after-clear", cache.get(keyA))
    }
}
