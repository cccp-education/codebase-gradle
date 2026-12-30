package codebase.scenarios

import codebase.koog.llm.LlmProviderResolver
import codebase.koog.llm.routing.ModelRoutingException
import codebase.koog.llm.routing.ThinkingLevel
import contracts.llmpool.LlmInstance
import io.cucumber.java.Before
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelRoutingWiringSteps {
    private var instance: LlmInstance? = null
    private var failure: ModelRoutingException? = null

    @Before("@model_routing_wiring")
    fun reset() {
        instance = null
        failure = null
    }

    private fun resolve(
        thinkingLevel: ThinkingLevel,
        requiredTokens: Long = 0,
        virtualModel: String = "auto",
    ) {
        instance = null
        failure = null
        try {
            instance = LlmProviderResolver.resolveRoutedTarget(thinkingLevel, requiredTokens, virtualModel)
        } catch (exception: ModelRoutingException) {
            failure = exception
        }
    }

    private fun resolvedInstance(): LlmInstance = assertNotNull(instance, "expected a routed instance")

    @When("model routing wiring resolves thinking level {string}")
    fun `resolve thinking level`(level: String) {
        resolve(thinkingLevel = ThinkingLevel.fromString(level))
    }

    @When("model routing wiring resolves thinking level {string} and budget {long}")
    fun `resolve thinking level and budget`(
        level: String,
        budget: Long,
    ) {
        resolve(thinkingLevel = ThinkingLevel.fromString(level), requiredTokens = budget)
    }

    @When("model routing wiring resolves unknown virtual model {string}")
    fun `resolve unknown virtual model`(virtualModel: String) {
        resolve(thinkingLevel = ThinkingLevel.OFF, virtualModel = virtualModel)
    }

    @Then("model routing wiring instance model is {string}")
    fun `instance model`(expectedModel: String) {
        assertEquals(expectedModel, resolvedInstance().model)
    }

    @Then("model routing wiring instance id is {string}")
    fun `instance id`(expectedId: String) {
        assertEquals(expectedId, resolvedInstance().id)
    }

    @Then("model routing wiring instance port is in range {int} to {int}")
    fun `instance port in range`(
        lower: Int,
        upper: Int,
    ) {
        val port = resolvedInstance().baseUrl.removePrefix("http://localhost:").toInt()
        assertTrue(port in lower..upper, "expected port in $lower..$upper but was $port")
    }

    @Then("model routing wiring instance volume tag equals its id")
    fun `volume tag equals id`() {
        val routed = resolvedInstance()
        assertEquals(routed.id, routed.volumeTag)
    }

    @Then("model routing wiring routing failed with {string}")
    fun `routing failed with`(expectedReason: String) {
        assertNull(instance, "expected routing failure but got $instance")
        val exception = assertNotNull(failure, "expected a ModelRoutingException")
        assertEquals(expectedReason, exception.reason.name)
    }

    @Then("model routing wiring routing failed for virtual model {string}")
    fun `routing failed for virtual model`(expectedVirtualModel: String) {
        val exception = assertNotNull(failure, "expected a ModelRoutingException")
        assertEquals(expectedVirtualModel, exception.virtualModel)
    }
}
