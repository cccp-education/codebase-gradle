package codebase.scenarios

import contracts.vibecoding.permissions.ToolAuthorizationDecision
import contracts.vibecoding.permissions.ToolAuthorizer
import contracts.vibecoding.permissions.ToolGrant
import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ToolPermissionSteps {
    private lateinit var registry: ToolRegistry
    private lateinit var tempDir: File
    private var outcome: ToolOutcome? = null
    private var writeInvocations: Int = 0
    private var preHookCalls: Int = 0
    private var postHookCalls: Int = 0
    private var callCounter: Int = 0

    @Before("@tool_permissions")
    fun reset() {
        tempDir = Files.createTempDirectory("tool-permissions-").toFile()
        registry = ToolRegistry()
        outcome = null
        writeInvocations = 0
        preHookCalls = 0
        postHookCalls = 0
        callCounter = 0
    }

    private fun install(newRegistry: ToolRegistry) {
        registry = newRegistry
        preHookCalls = 0
        postHookCalls = 0
    }

    private fun call(
        name: String,
        arguments: Map<String, JsonPrimitive> = emptyMap(),
    ): ToolCall {
        callCounter += 1
        return ToolCall(id = "permissions-$callCounter", name = name, arguments = JsonObject(arguments))
    }

    @Given("a permissions registry with a read-only grant")
    fun `registry with read-only grant`() {
        install(ToolRegistry.readOnly())
    }

    @Given("a permissions registry with a grant allowing {string} effect {string}")
    fun `registry with declared grant`(
        toolName: String,
        effect: String,
    ) {
        install(ToolRegistry.withGrant(ToolGrant.of(mapOf(toolName to setOf(ToolEffect.valueOf(effect))))))
    }

    @Given("a permissions denying authorizer for rewritten path {string}")
    fun `denying authorizer for rewritten path`(forbiddenPath: String) {
        val authorizer =
            ToolAuthorizer { request ->
                val path = (request.call.arguments["path"] as? JsonPrimitive)?.content
                if (path == forbiddenPath) {
                    ToolAuthorizationDecision.Deny("forbidden path")
                } else {
                    ToolAuthorizationDecision.Allow
                }
            }
        install(ToolRegistry(authorizer = authorizer))
    }

    @Given("a permissions write handler counting invocations")
    fun `write handler counting invocations`() {
        registry.registerHandler("write_file") { _, _ ->
            writeInvocations += 1
            "written"
        }
    }

    @Given("a permissions file {string} containing {string}")
    fun `file containing`(
        name: String,
        content: String,
    ) {
        File(tempDir, name).writeText(content)
    }

    @Given("a permissions pre-hook rewriting path to {string}")
    fun `pre-hook rewriting path`(newPath: String) {
        registry.addPreHook { call, _ ->
            val rewritten = call.arguments.toMutableMap()
            rewritten["path"] = JsonPrimitive(newPath)
            ToolPreHookDecision.Proceed(JsonObject(rewritten))
        }
    }

    @Given("a permissions registry with an echo grant without intercept")
    fun `registry with echo grant without intercept`() {
        install(ToolRegistry.withGrant(ToolGrant.of(mapOf("echo" to setOf(ToolEffect.READ)))))
    }

    @Given("a permissions registry with an echo grant with intercept")
    fun `registry with echo grant with intercept`() {
        install(
            ToolRegistry.withGrant(
                ToolGrant.of(
                    allowedTools = mapOf("echo" to setOf(ToolEffect.READ)),
                    interceptTools = setOf("echo"),
                ),
            ),
        )
    }

    @Given("a permissions echo tool registered")
    fun `echo tool registered`() {
        registry.register(
            ToolSpec(
                name = "echo",
                description = "Echo",
                effect = ToolEffect.READ,
                schema = ToolSchema(mapOf("text" to ToolField("text", ToolFieldType.Text(), required = false))),
            ),
        )
        registry.registerHandler("echo") { arguments, _ ->
            "echo:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
    }

    @Given("a permissions counting pre-hook and post-hook")
    fun `counting pre-hook and post-hook`() {
        registry.addPreHook { call, _ ->
            preHookCalls += 1
            ToolPreHookDecision.Proceed(call.arguments)
        }
        registry.addPostHook { _, result ->
            postHookCalls += 1
            result
        }
    }

    @When("the permissions tool {string} is executed without arguments")
    fun `execute tool without arguments`(name: String) {
        outcome = registry.execute(call(name), tempDir.absolutePath)
    }

    @When("the permissions tool {string} is executed with path {string}")
    fun `execute tool with path`(
        name: String,
        path: String,
    ) {
        outcome = registry.execute(call(name, mapOf("path" to JsonPrimitive(path))), tempDir.absolutePath)
    }

    @When("the permissions tool {string} is executed with path {string} and content {string}")
    fun `execute tool with path and content`(
        name: String,
        path: String,
        content: String,
    ) {
        outcome =
            registry.execute(
                call(name, mapOf("path" to JsonPrimitive(path), "content" to JsonPrimitive(content))),
                tempDir.absolutePath,
            )
    }

    @When("the permissions tool {string} is executed with command {string}")
    fun `execute tool with command`(
        name: String,
        command: String,
    ) {
        outcome = registry.execute(call(name, mapOf("command" to JsonPrimitive(command))), tempDir.absolutePath)
    }

    @When("the permissions tool {string} is executed with task {string}")
    fun `execute tool with task`(
        name: String,
        task: String,
    ) {
        outcome = registry.execute(call(name, mapOf("task" to JsonPrimitive(task))), tempDir.absolutePath)
    }

    @When("the permissions echo tool is executed with text {string}")
    fun `execute echo tool`(text: String) {
        outcome = registry.execute(call("echo", mapOf("text" to JsonPrimitive(text))), tempDir.absolutePath)
    }

    @Then("the permissions outcome is a success")
    fun `outcome is a success`() {
        assertTrue(outcome is ToolOutcome.Success, "expected success: $outcome")
    }

    @Then("the permissions outcome is a failure of kind {string}")
    fun `outcome is a failure`(kind: String) {
        val failure = outcome as? ToolOutcome.Failure
        assertNotNull(failure, "expected failure but was $outcome")
        assertEquals(kind, failure.kind.name)
    }

    @Then("the permissions failure message contains {string}")
    fun `failure message contains`(fragment: String) {
        val failure = outcome as? ToolOutcome.Failure
        assertNotNull(failure, "expected failure but was $outcome")
        assertTrue(failure.message.contains(fragment), failure.message)
    }

    @Then("the permissions write handler invocation count is {int}")
    fun `write invocation count`(expected: Int) {
        assertEquals(expected, writeInvocations)
    }

    @Then("the permissions pre-hook invocation count is {int}")
    fun `pre-hook invocation count`(expected: Int) {
        assertEquals(expected, preHookCalls)
    }

    @Then("the permissions post-hook invocation count is {int}")
    fun `post-hook invocation count`(expected: Int) {
        assertEquals(expected, postHookCalls)
    }
}
