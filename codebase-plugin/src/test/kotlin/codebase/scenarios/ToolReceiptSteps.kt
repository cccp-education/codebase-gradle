package codebase.scenarios

import contracts.vibecoding.receipts.InMemoryToolReceiptStore
import contracts.vibecoding.receipts.ToolOperationKey
import contracts.vibecoding.receipts.ToolReceiptLedger
import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolOutcome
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

class ToolReceiptSteps {
    private lateinit var registry: ToolRegistry
    private lateinit var store: InMemoryToolReceiptStore
    private lateinit var ledger: ToolReceiptLedger
    private lateinit var tempDir: File
    private var writeInvocations: Int = 0
    private var readInvocations: Int = 0
    private var lastOutcome: ToolOutcome? = null
    private var outcomes: MutableList<ToolOutcome> = mutableListOf()

    @Before("@tool_receipts")
    fun reset() {
        tempDir = Files.createTempDirectory("tool-receipts-").toFile()
        registry = ToolRegistry()
        store = InMemoryToolReceiptStore()
        ledger = ToolReceiptLedger(registry, store)
        writeInvocations = 0
        readInvocations = 0
        lastOutcome = null
        outcomes = mutableListOf()
    }

    private fun registerWrite() {
        registry.register(
            ToolSpec(
                name = "writer",
                description = "Write a file",
                effect = ToolEffect.WRITE,
                schema =
                    ToolSchema(
                        mapOf(
                            "path" to ToolField("path", ToolFieldType.Text(), required = true),
                            "content" to ToolField("content", ToolFieldType.Text(), required = true),
                        ),
                    ),
                version = "1",
            ),
        )
        registry.registerHandler("writer") { arguments, _ ->
            writeInvocations += 1
            val path = (arguments.getValue("path") as JsonPrimitive).content
            "written:$path"
        }
    }

    private fun registerRead() {
        registry.register(
            ToolSpec(
                name = "reader",
                description = "Read a file",
                effect = ToolEffect.READ,
                schema = ToolSchema(mapOf("path" to ToolField("path", ToolFieldType.Text(), required = true))),
            ),
        )
        registry.registerHandler("reader") { arguments, _ ->
            readInvocations += 1
            val path = (arguments.getValue("path") as JsonPrimitive).content
            "read:$path"
        }
    }

    private fun writeArguments(
        path: String,
        content: String,
    ): JsonObject =
        JsonObject(
            mapOf(
                "path" to JsonPrimitive(path),
                "content" to JsonPrimitive(content),
            ),
        )

    private fun writeCall(
        path: String,
        content: String,
    ): ToolCall = ToolCall(id = "w1", name = "writer", arguments = writeArguments(path, content))

    private fun readCall(path: String): ToolCall =
        ToolCall(
            id = "r1",
            name = "reader",
            arguments = JsonObject(mapOf("path" to JsonPrimitive(path))),
        )

    private fun keyFor(
        path: String,
        content: String,
    ): ToolOperationKey =
        ToolOperationKey.of(
            "default",
            tempDir.absolutePath,
            "writer",
            "1",
            ToolEffect.WRITE,
            writeArguments(path, content),
            operationId = "w1",
        )

    @Given("a receipts ledger with a write tool counting invocations")
    fun `ledger with write tool`() {
        registerWrite()
    }

    @Given("a receipts ledger with a read tool counting invocations")
    fun `ledger with read tool`() {
        registerRead()
    }

    @When("the receipts ledger executes the write call with path {string} and content {string}")
    fun `execute write call`(
        path: String,
        content: String,
    ) {
        val outcome = ledger.execute(writeCall(path, content), tempDir.absolutePath)
        lastOutcome = outcome
        outcomes.add(outcome)
    }

    @When("the receipts ledger executes the write call with path {string} and content {string} in dry run")
    fun `execute write call in dry run`(
        path: String,
        content: String,
    ) {
        val outcome = ledger.execute(writeCall(path, content), tempDir.absolutePath, dryRun = true)
        lastOutcome = outcome
        outcomes.add(outcome)
    }

    @When("the receipts ledger executes the read call with path {string}")
    fun `execute read call`(path: String) {
        val outcome = ledger.execute(readCall(path), tempDir.absolutePath)
        lastOutcome = outcome
        outcomes.add(outcome)
    }

    @When("the receipts ledger marks the write receipt unknown for path {string} and content {string}")
    fun `mark write receipt unknown`(
        path: String,
        content: String,
    ) {
        ledger.markUnknown(keyFor(path, content), "lost")
    }

    @When("the receipts ledger reconciles the write receipt for path {string} and content {string} with output {string}")
    fun `reconcile write receipt`(
        path: String,
        content: String,
        output: String,
    ) {
        ledger.reconcile(keyFor(path, content), ToolOutcome.Success(output))
    }

    @Then("the receipts outcomes are successes with output {string}")
    fun `outcomes are successes`(expected: String) {
        assertEquals(2, outcomes.size)
        outcomes.forEach { outcome ->
            assertTrue(outcome is ToolOutcome.Success, "expected success: $outcome")
            assertEquals(expected, outcome.output)
        }
    }

    @Then("the receipts last outcome is a success with output {string}")
    fun `last outcome success`(expected: String) {
        val outcome = lastOutcome
        assertTrue(outcome is ToolOutcome.Success, "expected success: $outcome")
        assertEquals(expected, outcome.output)
    }

    @Then("the receipts last outcome is a failure of kind {string}")
    fun `last outcome failure kind`(kind: String) {
        val failure = lastOutcome as? ToolOutcome.Failure
        assertNotNull(failure, "expected failure but was $lastOutcome")
        assertEquals(kind, failure.kind.name)
    }

    @Then("the receipts failure message contains {string}")
    fun `failure message contains`(fragment: String) {
        val failure = lastOutcome as? ToolOutcome.Failure
        assertNotNull(failure, "expected failure but was $lastOutcome")
        assertTrue(failure.message.contains(fragment), failure.message)
    }

    @Then("the receipts outcome is a success")
    fun `outcome is a success`() {
        assertTrue(lastOutcome is ToolOutcome.Success, "expected success: $lastOutcome")
    }

    @Then("the receipts outcome output starts with {string}")
    fun `outcome output starts with`(prefix: String) {
        val success = lastOutcome as? ToolOutcome.Success
        assertNotNull(success, "expected success but was $lastOutcome")
        assertTrue(success.output.startsWith(prefix), success.output)
    }

    @Then("the receipts write invocation count is {int}")
    fun `write invocation count`(expected: Int) {
        assertEquals(expected, writeInvocations)
    }

    @Then("the receipts read invocation count is {int}")
    fun `read invocation count`(expected: Int) {
        assertEquals(expected, readInvocations)
    }

    @Then("the receipts store is empty")
    fun `store is empty`() {
        assertTrue(store.all().isEmpty(), "expected empty store: ${store.all()}")
    }

    @Then("the receipts receipt for path {string} and content {string} is {word}")
    fun `receipt status`(
        path: String,
        content: String,
        status: String,
    ) {
        val receipt = store.lookup(keyFor(path, content))
        assertNotNull(receipt, "expected a receipt for $path")
        assertEquals(status, receipt.status.name)
    }
}
