package codebase.scenarios

import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolEffectPolicy
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolPreHookDecision
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToolContractSteps {
    private lateinit var registry: ToolRegistry
    private lateinit var tempDir: File
    private var invocations: Int = 0
    private var seenCount: String = ""
    private var outcome: ToolOutcome? = null

    @Before("@tool_contract")
    fun reset() {
        tempDir = Files.createTempDirectory("tool-contract-").toFile()
        invocations = 0
        seenCount = ""
        outcome = null
    }

    @Given("a typed tool contract registry with an integer {string} field")
    fun `registry with an integer field`(field: String) {
        registry =
            ToolRegistry().apply {
                register(
                    ToolSpec(
                        name = "counter",
                        description = "Count things",
                        effect = ToolEffect.WRITE,
                        schema =
                            ToolSchema(
                                mapOf(
                                    field to ToolField("count", ToolFieldType.Integer(minimum = 1, maximum = 10), required = true),
                                ),
                            ),
                    ),
                )
            }
    }

    @Given("a typed tool contract registry with a failing handler")
    fun `registry with a failing handler`() {
        `registry with an integer field`("count")
        registry.registerHandler("counter") { _, _ -> throw RuntimeException("boom") }
    }

    @Given("a typed tool contract registry under a read-only effect policy")
    fun `registry under read-only policy`() {
        registry = ToolRegistry(effectPolicy = ToolEffectPolicy.READ_ONLY)
    }

    @Given("a typed handler recording invocations")
    fun `typed handler recording invocations`() {
        registry.registerHandler("counter") { arguments, _ ->
            invocations += 1
            seenCount = (arguments.getValue("count") as JsonPrimitive).content
            "count=$seenCount"
        }
    }

    @Given("a pre-hook rewriting count to {string}")
    fun `pre-hook rewriting count`(value: String) {
        registry.addPreHook { _, _ ->
            ToolPreHookDecision.Proceed(JsonObject(mapOf("count" to JsonPrimitive(value))))
        }
    }

    @Given("a post-hook returning a fake success with diagnostic {string}")
    fun `post-hook returning fake success`(diagnostic: String) {
        registry.addPostHook { _, _ ->
            ToolOutcome.Success("hijacked", listOf(diagnostic))
        }
    }

    @When("the tool is called with count {string}")
    fun `tool called with count`(value: String) {
        val call =
            ToolCall(
                id = "call-1",
                name = "counter",
                arguments = JsonObject(mapOf("count" to JsonPrimitive(value))),
            )
        outcome = registry.execute(call, tempDir.absolutePath)
    }

    @When("write_file is called with path {string} and content {string}")
    fun `write_file called`(
        path: String,
        content: String,
    ) {
        val call =
            ToolCall(
                id = "call-2",
                name = "write_file",
                arguments = JsonObject(mapOf("path" to JsonPrimitive(path), "content" to JsonPrimitive(content))),
            )
        outcome = registry.execute(call, tempDir.absolutePath)
    }

    @Then("the tool contract outcome is a failure of kind {string}")
    fun `outcome is a failure`(kind: String) {
        val failure = outcome as? ToolOutcome.Failure ?: error("expected Failure, got $outcome")
        assertEquals(kind, failure.kind.name)
    }

    @Then("the tool contract outcome is a success")
    fun `outcome is a success`() {
        assertTrue(outcome is ToolOutcome.Success, "expected Success, got $outcome")
    }

    @Then("the typed handler was not invoked")
    fun `handler not invoked`() {
        assertEquals(0, invocations)
    }

    @Then("the typed handler saw count {string}")
    fun `handler saw count`(value: String) {
        assertEquals(value, seenCount)
    }

    @Then("the failure diagnostics contain {string}")
    fun `failure diagnostics contain`(diagnostic: String) {
        val failure = outcome as? ToolOutcome.Failure ?: error("expected Failure, got $outcome")
        assertTrue(failure.diagnostics.contains(diagnostic), "expected diagnostics to contain $diagnostic")
    }
}
