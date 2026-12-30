package codebase.scenarios

import codebase.koog.llm.LlmProvider
import codebase.koog.llm.cache.CachingLlmProvider
import codebase.koog.llm.cache.InMemoryLlmResponseCache
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.runBlocking
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LlmCacheSteps {
    private var now: Instant = Instant.parse("2026-12-30T12:00:00Z")
    private var invocations: Int = 0
    private var failing: Boolean = false
    private lateinit var cache: InMemoryLlmResponseCache
    private var provider: CachingLlmProvider? = null
    private val providers: MutableMap<String, CachingLlmProvider> = mutableMapOf()
    private var lastResponse: String? = null

    @Before("@llm_cache")
    fun reset() {
        now = Instant.parse("2026-12-30T12:00:00Z")
        invocations = 0
        failing = false
        cache = InMemoryLlmResponseCache(clock = { now })
        provider = null
        providers.clear()
        lastResponse = null
    }

    private fun countingDelegate(): LlmProvider =
        LlmProvider { _ ->
            invocations += 1
            if (failing) throw IllegalStateException("boom")
            "response-$invocations"
        }

    private fun createCacheAndProvider() {
        cache = InMemoryLlmResponseCache(clock = { now })
        provider = CachingLlmProvider(countingDelegate(), cache, modelKey = "model-a")
    }

    private fun currentProvider(): CachingLlmProvider = assertNotNull(provider, "expected a configured cached provider")

    @Given("a llm cache with a counting delegate")
    fun `llm cache counting delegate`() {
        createCacheAndProvider()
    }

    @Given("a llm cache with a counting delegate and a controllable clock")
    fun `llm cache counting delegate controllable clock`() {
        createCacheAndProvider()
    }

    @Given("a llm cache with a failing delegate")
    fun `llm cache failing delegate`() {
        failing = true
        createCacheAndProvider()
    }

    @Given("a llm cached provider for model {string}")
    fun `llm cached provider for model`(model: String) {
        providers[model] = CachingLlmProvider(countingDelegate(), cache, modelKey = model)
    }

    @When("the llm cached provider receives prompt {string} twice")
    fun `llm cached provider receives prompt twice`(prompt: String) {
        val current = currentProvider()
        runBlocking {
            repeat(2) {
                lastResponse = current.call(prompt)
            }
        }
    }

    @When("the llm cached provider receives prompt {string}")
    fun `llm cached provider receives prompt`(prompt: String) {
        lastResponse = runBlocking { currentProvider().call(prompt) }
    }

    @When("the llm cached provider receives prompt {string} again")
    fun `llm cached provider receives prompt again`(prompt: String) {
        lastResponse = runBlocking { currentProvider().call(prompt) }
    }

    @When("the llm cached provider receives prompt {string} and fails")
    fun `llm cached provider receives prompt and fails`(prompt: String) {
        val current = currentProvider()
        try {
            runBlocking { current.call(prompt) }
        } catch (_: IllegalStateException) {
            // Expected: the delegate exception must propagate and must not be cached.
        }
    }

    @When("the llm cached provider receives prompt {string} and fails again")
    fun `llm cached provider receives prompt and fails again`(prompt: String) {
        val current = currentProvider()
        try {
            runBlocking { current.call(prompt) }
        } catch (_: IllegalStateException) {
            // Expected: retry hits the delegate again because the failure was not cached.
        }
    }

    @When("each llm cached provider receives prompt {string}")
    fun `each llm cached provider receives prompt`(prompt: String) {
        runBlocking {
            for (candidate in providers.values) {
                lastResponse = candidate.call(prompt)
            }
        }
    }

    @When("the llm controlled clock advances by {int} minutes")
    fun `llm controlled clock advances`(minutes: Int) {
        now = now.plus(Duration.ofMinutes(minutes.toLong()))
    }

    @Then("the llm delegate was invoked {int} time")
    fun `llm delegate invoked one time`(expected: Int) {
        assertEquals(expected, invocations)
    }

    @Then("the llm delegate was invoked {int} times")
    fun `llm delegate invoked times`(expected: Int) {
        assertEquals(expected, invocations)
    }

    @Then("the llm cached response is {string}")
    fun `llm cached response`(expected: String) {
        assertEquals(expected, assertNotNull(lastResponse, "expected a cached response"))
    }

    @Then("the llm cache hit count is {int}")
    fun `llm cache hit count`(expected: Int) {
        assertEquals(expected.toLong(), cache.stats().hits)
    }

    @Then("the llm cache miss count is {int}")
    fun `llm cache miss count`(expected: Int) {
        assertEquals(expected.toLong(), cache.stats().misses)
    }

    @Then("the llm cache size is {int}")
    fun `llm cache size`(expected: Int) {
        assertEquals(expected, cache.stats().size)
    }
}
