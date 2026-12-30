package codebase.koog.llm.cache

import codebase.koog.llm.LlmProvider
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CachingLlmProviderTest {
    private class CountingDelegate(
        private val failure: IllegalStateException? = null,
        private val response: (Int) -> String = { count -> "response-$count" },
    ) : LlmProvider {
        var invocations: Int = 0

        override suspend fun call(prompt: String): String {
            invocations += 1
            failure?.let { throw it }
            return response(invocations)
        }
    }

    @Test
    fun `a miss calls the delegate once and a second identical call returns the cached value`() =
        runBlocking {
            val delegate = CountingDelegate()
            val cache = InMemoryLlmResponseCache()
            val provider = CachingLlmProvider(delegate, cache, modelKey = "model-a")

            val first = provider.call("hello")
            val second = provider.call("hello")

            assertEquals("response-1", first)
            assertEquals("response-1", second)
            assertEquals(1, delegate.invocations)
            assertEquals(1, cache.stats().hits)
            assertEquals(1, cache.stats().misses)
        }

    @Test
    fun `different prompts call the delegate separately`() =
        runBlocking {
            val delegate = CountingDelegate()
            val provider = CachingLlmProvider(delegate, InMemoryLlmResponseCache(), modelKey = "model-a")

            assertEquals("response-1", provider.call("first"))
            assertEquals("response-2", provider.call("second"))
            assertEquals(2, delegate.invocations)
        }

    @Test
    fun `different model keys do not share cache entries`() =
        runBlocking {
            val delegate = CountingDelegate()
            val cache = InMemoryLlmResponseCache()
            val providerA = CachingLlmProvider(delegate, cache, modelKey = "model-a")
            val providerB = CachingLlmProvider(delegate, cache, modelKey = "model-b")

            assertEquals("response-1", providerA.call("hello"))
            assertEquals("response-2", providerB.call("hello"))
            assertEquals(2, delegate.invocations)
            assertEquals(2, cache.stats().misses)
            assertEquals(0, cache.stats().hits)
        }

    @Test
    fun `delegate exception propagates and is not cached so the next call retries`() =
        runBlocking {
            val failingDelegate = CountingDelegate(failure = IllegalStateException("boom"))
            val cache = InMemoryLlmResponseCache()
            val failingProvider = CachingLlmProvider(failingDelegate, cache, modelKey = "model-a")

            val error =
                assertFailsWith<IllegalStateException> {
                    failingProvider.call("hello")
                }
            assertEquals("boom", error.message)
            assertEquals(1, failingDelegate.invocations)
            assertEquals(0, cache.stats().size)

            val retryDelegate = CountingDelegate()
            val retryProvider = CachingLlmProvider(retryDelegate, cache, modelKey = "model-a")
            assertEquals("response-1", retryProvider.call("hello"))
            assertEquals(1, retryDelegate.invocations)
            assertEquals(2, cache.stats().misses)
            assertEquals(0, cache.stats().hits)
        }

    @Test
    fun `parameters participate in the cache key`() =
        runBlocking {
            val delegate = CountingDelegate()
            val cache = InMemoryLlmResponseCache()
            val cold = CachingLlmProvider(delegate, cache, modelKey = "model-a", parameters = mapOf("temperature" to "0"))
            val hot = CachingLlmProvider(delegate, cache, modelKey = "model-a", parameters = mapOf("temperature" to "1"))

            assertEquals("response-1", cold.call("hello"))
            assertEquals("response-2", hot.call("hello"))
            assertEquals(2, delegate.invocations)
            assertEquals(2, cache.stats().size)
        }

    @Test
    fun `blank responses are cached exactly as returned by the delegate`() =
        runBlocking {
            val delegate = CountingDelegate(response = { "" })
            val cache = InMemoryLlmResponseCache()
            val provider = CachingLlmProvider(delegate, cache, modelKey = "model-a")

            assertEquals("", provider.call("hello"))
            assertEquals("", provider.call("hello"))
            assertEquals(1, delegate.invocations)
            assertEquals(1, cache.stats().hits)
        }
}
