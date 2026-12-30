package codebase.koog.llm

import codebase.koog.llm.pool.OllamaLlmProvider
import codebase.koog.llm.routing.ModelRoutingException
import codebase.koog.llm.routing.ModelRoutingFailure
import codebase.koog.llm.routing.ModelTarget
import codebase.koog.llm.routing.ThinkingLevel
import codebase.koog.llm.routing.VirtualModelRouter
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LlmProviderResolverRoutedTest {
    private fun customTarget(
        id: String,
        model: String,
        maxThinkingLevel: ThinkingLevel,
        maxContextTokens: Long?,
        costRank: Int,
    ): ModelTarget =
        ModelTarget(
            id = id,
            provider = "ollama",
            model = model,
            baseUrl = "http://localhost:11437",
            maxThinkingLevel = maxThinkingLevel,
            maxContextTokens = maxContextTokens,
            costRank = costRank,
        )

    @Test
    fun `resolveRoutedTarget HIGH selects the capable gpt-oss target in the pool range`() {
        val instance = LlmProviderResolver.resolveRoutedTarget(thinkingLevel = ThinkingLevel.HIGH)

        assertEquals("gpt-oss:120b-cloud", instance.model)
        val port = instance.baseUrl.removePrefix("http://localhost:").toInt()
        assertTrue(port in 11437..11465, "port $port must be in 11437..11465")
        assertEquals("ollama-$port", instance.id)
        assertEquals(instance.id, instance.volumeTag)
        assertEquals("http://localhost:$port", instance.baseUrl)
    }

    @Test
    fun `resolveRoutedTarget OFF selects the cheaper gemma4 target`() {
        val instance = LlmProviderResolver.resolveRoutedTarget(thinkingLevel = ThinkingLevel.OFF)

        assertEquals("gemma4:31b-cloud", instance.model)
        assertEquals("ollama-11438", instance.id)
        assertEquals("http://localhost:11438", instance.baseUrl)
        assertEquals(instance.id, instance.volumeTag)
    }

    @Test
    fun `resolveRoutedTarget with a positive budget on the default router fails closed with NO_TARGET_FITS_BUDGET`() {
        val exception =
            assertFailsWith<ModelRoutingException> {
                LlmProviderResolver.resolveRoutedTarget(requiredTokens = 1_000)
            }

        assertEquals(ModelRoutingFailure.NO_TARGET_FITS_BUDGET, exception.reason)
        assertEquals("auto", exception.virtualModel)
    }

    @Test
    fun `resolveRoutedTarget with an unknown virtual model fails explicitly with NO_VIRTUAL_MODEL`() {
        val exception =
            assertFailsWith<ModelRoutingException> {
                LlmProviderResolver.resolveRoutedTarget(virtualModel = "unknown")
            }

        assertEquals(ModelRoutingFailure.NO_VIRTUAL_MODEL, exception.reason)
        assertEquals("unknown", exception.virtualModel)
    }

    @Test
    fun `resolveRoutedTarget with a custom router picks the fitting target and never selects an incapable one`() {
        val small = customTarget("small", "model-small", ThinkingLevel.HIGH, maxContextTokens = 1_000, costRank = 0)
        val capable = customTarget("capable", "model-capable", ThinkingLevel.HIGH, maxContextTokens = 10_000, costRank = 1)
        val lowOnly = customTarget("low-only", "model-low-only", ThinkingLevel.LOW, maxContextTokens = 100_000, costRank = 0)
        val router = VirtualModelRouter(mapOf("auto" to listOf(small, capable, lowOnly)))

        val fitting =
            LlmProviderResolver.resolveRoutedTarget(
                thinkingLevel = ThinkingLevel.HIGH,
                requiredTokens = 5_000,
                router = router,
            )
        assertEquals("capable", fitting.id)
        assertEquals("model-capable", fitting.model)

        val capableWithoutBudget =
            LlmProviderResolver.resolveRoutedTarget(
                thinkingLevel = ThinkingLevel.HIGH,
                requiredTokens = 0,
                router = router,
            )
        assertEquals("capable", capableWithoutBudget.id)

        val budgetFailure =
            assertFailsWith<ModelRoutingException> {
                LlmProviderResolver.resolveRoutedTarget(
                    thinkingLevel = ThinkingLevel.HIGH,
                    requiredTokens = 50_000,
                    router = router,
                )
            }
        assertEquals(ModelRoutingFailure.NO_TARGET_FITS_BUDGET, budgetFailure.reason)
    }

    @Test
    fun `resolveRouted MEDIUM returns an OllamaLlmProvider without performing network calls`() {
        val provider = LlmProviderResolver.resolveRouted(thinkingLevel = ThinkingLevel.MEDIUM)

        assertIs<OllamaLlmProvider>(provider)
    }
}
