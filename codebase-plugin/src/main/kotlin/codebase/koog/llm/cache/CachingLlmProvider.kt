package codebase.koog.llm.cache

import codebase.koog.llm.LlmProvider

/**
 * Opt-in decorator caching successful responses of a delegate [LlmProvider].
 *
 * - hits return the cached response without calling the delegate;
 * - misses delegate to [LlmProvider.call] and store the exact returned string
 *   (including blank values);
 * - delegate exceptions propagate unchanged and are never cached, so the next
 *   call retries the delegate;
 * - the cache key is derived from [modelKey], optional [parameters] and the
 *   prompt (SHA-256 only, raw prompt never exposed).
 */
public class CachingLlmProvider(
    private val delegate: LlmProvider,
    private val cache: LlmResponseCache,
    private val modelKey: String,
    parameters: Map<String, String> = emptyMap(),
) : LlmProvider {
    private val parameters: Map<String, String> = parameters.toMap()

    init {
        require(modelKey.isNotBlank()) { "modelKey must not be blank" }
    }

    public override suspend fun call(prompt: String): String {
        val key = LlmCacheKeyFactory.key(modelKey = modelKey, prompt = prompt, parameters = parameters)
        val cached = cache.get(key)
        if (cached != null) return cached
        val response = delegate.call(prompt)
        cache.put(key, response)
        return response
    }

    public fun stats(): LlmCacheStats = cache.stats()
}
