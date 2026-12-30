package codebase.koog.llm.routing

import codebase.koog.llm.pool.OllamaInstanceFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class VirtualModelRouterTest {
    private fun target(
        id: String,
        maxThinkingLevel: ThinkingLevel = ThinkingLevel.HIGH,
        maxContextTokens: Long? = 100_000,
        costRank: Int = 0,
    ): ModelTarget =
        ModelTarget(
            id = id,
            provider = "ollama",
            model = "model-$id",
            baseUrl = "http://localhost:11437",
            maxThinkingLevel = maxThinkingLevel,
            maxContextTokens = maxContextTokens,
            costRank = costRank,
        )

    private fun routedTarget(decision: ModelRoutingDecision): ModelTarget {
        val routed = assertInstanceOf(ModelRoutingDecision.Routed::class.java, decision)
        return routed.target
    }

    private fun failureReason(decision: ModelRoutingDecision): ModelRoutingFailure {
        val failed = assertInstanceOf(ModelRoutingDecision.RoutingFailed::class.java, decision)
        return failed.reason
    }

    @Test
    fun `high thinking routes to the capable target even with a higher cost rank while off routes to the cheaper target`() {
        val capable = target("capable", maxThinkingLevel = ThinkingLevel.HIGH, costRank = 10)
        val cheap = target("cheap", maxThinkingLevel = ThinkingLevel.MEDIUM, costRank = 0)
        val router = VirtualModelRouter(mapOf("auto" to listOf(cheap, capable)))

        assertEquals(capable, routedTarget(router.route(ModelRoutingRequest("auto", ThinkingLevel.HIGH))))
        assertEquals(cheap, routedTarget(router.route(ModelRoutingRequest("auto", ThinkingLevel.OFF))))
    }

    @Test
    fun `selection breaks ties deterministically by cost rank then id`() {
        val b = target("b-target", costRank = 1)
        val a = target("a-target", costRank = 1)
        val cheaper = target("z-target", costRank = 0)
        val router = VirtualModelRouter(mapOf("auto" to listOf(b, a, cheaper)))

        assertEquals(cheaper, routedTarget(router.route(ModelRoutingRequest("auto"))))
        val tiedRouter = VirtualModelRouter(mapOf("auto" to listOf(b, a)))
        assertEquals(a, routedTarget(tiedRouter.route(ModelRoutingRequest("auto"))))
    }

    @Test
    fun `unknown or blank virtual model fails with no virtual model`() {
        val router = VirtualModelRouter(mapOf("auto" to listOf(target("t1"))))

        assertEquals(ModelRoutingFailure.NO_VIRTUAL_MODEL, failureReason(router.route(ModelRoutingRequest("ghost"))))
        assertEquals(ModelRoutingFailure.NO_VIRTUAL_MODEL, failureReason(router.route(ModelRoutingRequest("   "))))
    }

    @Test
    fun `empty target list fails with no approved targets`() {
        val router = VirtualModelRouter(mapOf("auto" to emptyList()))

        assertEquals(ModelRoutingFailure.NO_APPROVED_TARGETS, failureReason(router.route(ModelRoutingRequest("auto"))))
    }

    @Test
    fun `thinking level above every target fails with no target supports thinking level`() {
        val router =
            VirtualModelRouter(
                mapOf("auto" to listOf(target("low", maxThinkingLevel = ThinkingLevel.LOW))),
            )

        assertEquals(
            ModelRoutingFailure.NO_TARGET_SUPPORTS_THINKING_LEVEL,
            failureReason(router.route(ModelRoutingRequest("auto", ThinkingLevel.HIGH))),
        )
    }

    @Test
    fun `budget filters out a target too small and picks the one that fits while zero budget ignores capacity`() {
        val small = target("small", maxContextTokens = 8_000, costRank = 0)
        val large = target("large", maxContextTokens = 32_000, costRank = 2)
        val router = VirtualModelRouter(mapOf("auto" to listOf(small, large)))

        assertEquals(
            large,
            routedTarget(router.route(ModelRoutingRequest("auto", requiredTokens = 16_000))),
        )
        assertEquals(small, routedTarget(router.route(ModelRoutingRequest("auto", requiredTokens = 0))))
    }

    @Test
    fun `unknown context capacity fails closed when a positive budget is required`() {
        val unknownCapacity = target("unknown", maxContextTokens = null)
        val router = VirtualModelRouter(mapOf("auto" to listOf(unknownCapacity)))

        assertEquals(
            ModelRoutingFailure.NO_TARGET_FITS_BUDGET,
            failureReason(router.route(ModelRoutingRequest("auto", requiredTokens = 1))),
        )
        assertEquals(
            unknownCapacity,
            routedTarget(router.route(ModelRoutingRequest("auto", requiredTokens = 0))),
        )
    }

    @Test
    fun `ollama default router covers the 29 pool ports with authorized models only`() {
        val router = OllamaModelRouting.defaultRouter()
        val targets = router.targetsFor("auto")

        assertEquals(listOf("auto"), router.virtualModels())
        assertEquals(29, targets.size)
        assertEquals(11437..11465, OllamaInstanceFactory.DEFAULT_PORT_RANGE)
        assertTrue(targets.all { it.provider == "ollama" }, "provider must be ollama")
        assertTrue(targets.all { it.model in OllamaInstanceFactory.AUTHORIZED_MODELS }, "only authorized models")
        assertTrue(targets.all { it.maxContextTokens == null }, "context capacity is unknown, never invented")
        val ports = targets.map { it.baseUrl.removePrefix("http://localhost:").toInt() }.toSet()
        assertEquals((11437..11465).toSet(), ports)
        assertTrue(targets.all { it.baseUrl.startsWith("http://localhost:114") }, "base URLs in pool range")

        val high = routedTarget(router.route(ModelRoutingRequest("auto", ThinkingLevel.HIGH)))
        assertEquals("gpt-oss:120b-cloud", high.model)
        val off = routedTarget(router.route(ModelRoutingRequest("auto", ThinkingLevel.OFF)))
        assertEquals("gemma4:31b-cloud", off.model)
        assertEquals(
            ModelRoutingFailure.NO_TARGET_FITS_BUDGET,
            failureReason(router.route(ModelRoutingRequest("auto", requiredTokens = 1_000))),
        )
    }

    @Test
    fun `thinking level parsing is case insensitive falls back to off and keeps ordinal ordering`() {
        assertEquals(ThinkingLevel.HIGH, ThinkingLevel.fromString(" high "))
        assertEquals(ThinkingLevel.MEDIUM, ThinkingLevel.fromString("Medium"))
        assertEquals(ThinkingLevel.OFF, ThinkingLevel.fromString("unknown-level"))
        assertEquals(ThinkingLevel.OFF, ThinkingLevel.fromString(""))

        val ordered = ThinkingLevel.entries.sortedBy { it.ordinal }
        assertEquals(
            listOf(
                ThinkingLevel.OFF,
                ThinkingLevel.MINIMAL,
                ThinkingLevel.LOW,
                ThinkingLevel.MEDIUM,
                ThinkingLevel.HIGH,
            ),
            ordered,
        )
        assertTrue(ThinkingLevel.OFF.ordinal < ThinkingLevel.MINIMAL.ordinal)
        assertTrue(ThinkingLevel.MINIMAL.ordinal < ThinkingLevel.LOW.ordinal)
        assertTrue(ThinkingLevel.LOW.ordinal < ThinkingLevel.MEDIUM.ordinal)
        assertTrue(ThinkingLevel.MEDIUM.ordinal < ThinkingLevel.HIGH.ordinal)
    }

    @Test
    fun `router defensively copies routes so caller mutation does not affect routing`() {
        val mutableTargets = mutableListOf(target("kept"))
        val mutableRoutes = mutableMapOf<String, List<ModelTarget>>("auto" to mutableTargets)
        val router = VirtualModelRouter(mutableRoutes)

        mutableTargets.add(target("injected"))
        mutableTargets.clear()
        mutableRoutes["auto"] = listOf(target("replaced"))
        mutableRoutes["other"] = listOf(target("other"))

        assertEquals(listOf("auto"), router.virtualModels())
        assertEquals(listOf("kept"), router.targetsFor("auto").map { it.id })
        assertEquals("kept", routedTarget(router.route(ModelRoutingRequest("auto"))).id)
        assertEquals(ModelRoutingFailure.NO_VIRTUAL_MODEL, failureReason(router.route(ModelRoutingRequest("other"))))
    }
}
