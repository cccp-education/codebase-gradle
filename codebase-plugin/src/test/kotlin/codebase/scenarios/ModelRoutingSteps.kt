package codebase.scenarios

import codebase.koog.llm.routing.ModelRoutingDecision
import codebase.koog.llm.routing.ModelRoutingRequest
import codebase.koog.llm.routing.ModelTarget
import codebase.koog.llm.routing.OllamaModelRouting
import codebase.koog.llm.routing.ThinkingLevel
import codebase.koog.llm.routing.VirtualModelRouter
import io.cucumber.datatable.DataTable
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModelRoutingSteps {
    private var router: VirtualModelRouter = VirtualModelRouter(emptyMap())
    private var decision: ModelRoutingDecision? = null

    @Before("@model_routing")
    fun reset() {
        router = VirtualModelRouter(emptyMap())
        decision = null
    }

    @Given("a routing router with virtual model {string} and targets:")
    fun `router with targets`(
        virtualModel: String,
        table: DataTable,
    ) {
        val targets =
            table.asMaps(String::class.java, String::class.java).map { row ->
                val tokens = row.getValue("maxContextTokens").trim()
                ModelTarget(
                    id = row.getValue("id"),
                    provider = "ollama",
                    model = "model-${row.getValue("id")}",
                    baseUrl = "http://localhost:11437",
                    maxThinkingLevel = ThinkingLevel.fromString(row.getValue("maxThinking")),
                    maxContextTokens = if (tokens == "unknown") null else tokens.toLong(),
                    costRank = row.getValue("costRank").toInt(),
                )
            }
        router = VirtualModelRouter(mapOf(virtualModel to targets))
        decision = null
    }

    @Given("the ollama routing default router")
    fun `ollama default router`() {
        router = OllamaModelRouting.defaultRouter()
        decision = null
    }

    @When("the routing request for virtual model {string} asks for thinking level {string} and budget {long}")
    fun `route request`(
        virtualModel: String,
        level: String,
        budget: Long,
    ) {
        decision =
            router.route(
                ModelRoutingRequest(
                    virtualModel = virtualModel,
                    thinkingLevel = ThinkingLevel.fromString(level),
                    requiredTokens = budget,
                ),
            )
    }

    @Then("the routing target id is {string}")
    fun `target id is`(expectedId: String) {
        val routed = assertNotNull(decision as? ModelRoutingDecision.Routed, "expected routed decision: $decision")
        assertEquals(expectedId, routed.target.id)
    }

    @Then("the routing selected model is {string}")
    fun `selected model is`(expectedModel: String) {
        val routed = assertNotNull(decision as? ModelRoutingDecision.Routed, "expected routed decision: $decision")
        assertEquals(expectedModel, routed.target.model)
    }

    @Then("the routing decision fails with {string}")
    fun `decision fails with`(expectedReason: String) {
        val failed = assertNotNull(decision as? ModelRoutingDecision.RoutingFailed, "expected failed decision: $decision")
        assertEquals(expectedReason, failed.reason.name)
    }

    @Then("the routing target count is {int}")
    fun `target count is`(expectedCount: Int) {
        val targets = router.targetsFor("auto")
        assertEquals(expectedCount, targets.size)
        assertTrue(targets.all { it.provider == "ollama" }, "provider must be ollama")
    }
}
