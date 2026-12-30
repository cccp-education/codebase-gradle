package codebase.koog.llm.pool

import ai.koog.prompt.executor.clients.ConnectionTimeoutConfig
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import codebase.koog.llm.LlmProvider
import contracts.llmpool.LlmInstance
import contracts.llmpool.LlmInstancePool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

internal class OllamaPromptTarget(
    internal val executor: PromptExecutor,
    internal val model: LLModel,
)

/**
 * Ollama provider backed by an instance pool with automatic rotation.
 *
 * Each pool instance maps to a distinct Ollama endpoint (base URL + model).
 * Rotation happens in [OllamaPoolKeyAdapter] when quota or connectivity fails.
 *
 * Uses the Koog prompt executor (`OllamaClient` under the hood) — Koog is
 * primary (CB-DOCTRINE-2, `ai.koog:koog-agents:1.3.0`).
 *
 * No API key or SSH token is ever read or logged here; auth lives on the
 * Ollama container side. Timeout: 60s per LLM call.
 */
public class OllamaLlmProvider(
    private val pool: LlmInstancePool,
) : LlmProvider {
    private val log = LoggerFactory.getLogger(OllamaLlmProvider::class.java)
    private val timeoutConfig =
        ConnectionTimeoutConfig(
            requestTimeoutMillis = TIMEOUT_MILLIS,
            connectTimeoutMillis = TIMEOUT_MILLIS,
            socketTimeoutMillis = TIMEOUT_MILLIS,
        )

    /** Cache of Koog prompt executors per (baseUrl, model) — thread-safe */
    private val targetCache = ConcurrentHashMap<String, OllamaPromptTarget>()

    /** Resilient wrapper — proactive rotation on quota / connection failure. */
    private val adapter = OllamaPoolKeyAdapter(pool)

    override suspend fun call(prompt: String): String {
        if (pool.size() == 0) {
            throw IllegalStateException("Ollama pool is empty — no instances configured")
        }

        return adapter.callWithRotation { instance ->
            runBlocking { callOnInstance(instance, prompt) }
        }
    }

    private suspend fun callOnInstance(
        instance: LlmInstance,
        prompt: String,
    ): String {
        log.info(
            "[OllamaLlmProvider] Selected instance: id={}, baseUrl={}, model={}",
            instance.id,
            instance.baseUrl,
            instance.model,
        )
        val target = getOrCreateTarget(instance)
        log.info("[OllamaLlmProvider] Calling Ollama (Koog): model={}, promptLength={}", instance.model, prompt.length)

        val request =
            ai.koog.prompt.dsl.prompt("ollama-chat") {
                user(prompt)
            }
        val response =
            withContext(Dispatchers.IO) {
                target.executor.execute(request, target.model).textContent()
            }
        log.info("[OllamaLlmProvider] Ollama response received: length={}", response.length)
        return response
    }

    private fun getOrCreateTarget(instance: LlmInstance): OllamaPromptTarget {
        val cacheKey = cacheKey(instance)
        return targetCache.getOrPut(cacheKey) {
            log.info(
                "[OllamaLlmProvider] Creating Koog Ollama prompt executor: baseUrl={}, model={}",
                instance.baseUrl,
                instance.model,
            )
            val executor =
                PromptExecutor
                    .builder()
                    .ollama(
                        baseUrl = instance.baseUrl,
                        timeoutConfig = timeoutConfig,
                    ).build()
            val model =
                LLModel(
                    provider = LLMProvider.Ollama,
                    id = instance.model,
                    capabilities = listOf(LLMCapability.Temperature),
                )
            OllamaPromptTarget(executor = executor, model = model)
        }
    }

    /** Exposed for tests (package-visible). */
    internal fun getCachedModel(instance: LlmInstance): OllamaPromptTarget = getOrCreateTarget(instance)

    private fun cacheKey(instance: LlmInstance): String = "${instance.baseUrl}|${instance.model}"

    private companion object {
        private const val TIMEOUT_MILLIS: Long = 60_000L
    }
}
