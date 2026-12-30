package codebase.scenarios

import codebase.store.policy.BatchOperationRunner
import codebase.store.policy.MemoryBatchResult
import codebase.store.policy.MemoryFailurePolicy
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.coroutines.runBlocking
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatePolicySteps {
    private var items: List<String> = emptyList()
    private var failingIndex: Int? = null
    private var attempted: Int = 0
    private var thrown: Throwable? = null
    private var result: MemoryBatchResult<String>? = null

    @Before("@state_policy")
    fun reset() {
        items = emptyList()
        failingIndex = null
        attempted = 0
        thrown = null
        result = null
    }

    private fun execute(policy: MemoryFailurePolicy?) {
        attempted = 0
        thrown = null
        result = null
        val block: suspend (Int, String) -> String? = { index, item ->
            attempted += 1
            if (index == failingIndex) throw IllegalStateException("$item failed")
            item
        }
        try {
            result =
                runBlocking {
                    if (policy == null) {
                        BatchOperationRunner.run(items = items, idOf = { it }, block = block)
                    } else {
                        BatchOperationRunner.run(items = items, policy = policy, idOf = { it }, block = block)
                    }
                }
        } catch (error: Exception) {
            thrown = error
        }
    }

    @Given("a memory policy batch of {int} items where item at index {int} fails")
    fun `memory policy batch with failing item`(
        count: Int,
        failing: Int,
    ) {
        items = (0 until count).map { index -> "item-$index" }
        failingIndex = failing
    }

    @Given("an empty memory policy batch")
    fun `memory policy empty batch`() {
        items = emptyList()
        failingIndex = null
    }

    @When("the memory policy batch is processed with policy {string}")
    fun `memory policy batch processed with policy`(policyName: String) {
        execute(MemoryFailurePolicy.valueOf(policyName))
    }

    @When("the memory policy batch is processed with the default policy")
    fun `memory policy batch processed with default policy`() {
        execute(null)
    }

    @Then("the memory policy processing throws {string}")
    fun `memory policy processing throws`(expectedMessage: String) {
        assertEquals(expectedMessage, assertNotNull(thrown, "expected a failure").message)
    }

    @Then("the memory policy processing throws nothing")
    fun `memory policy processing throws nothing`() {
        assertNull(thrown, "expected no failure")
        assertNotNull(result, "expected a report")
    }

    @Then("the memory policy attempted count is {int}")
    fun `memory policy attempted count`(expected: Int) {
        assertEquals(expected, attempted)
    }

    @Then("the memory policy report succeeded count is {int}")
    fun `memory policy report succeeded count`(expected: Int) {
        assertEquals(expected, currentResult().report.succeeded)
    }

    @Then("the memory policy report failed count is {int}")
    fun `memory policy report failed count`(expected: Int) {
        assertEquals(expected, currentResult().report.failed)
    }

    @Then("the memory policy report skipped count is {int}")
    fun `memory policy report skipped count`(expected: Int) {
        assertEquals(expected, currentResult().report.skipped)
    }

    @Then("the memory policy report errors count is {int}")
    fun `memory policy report errors count`(expected: Int) {
        assertEquals(expected, currentResult().report.errors.size)
    }

    @Then("the memory policy report has failures")
    fun `memory policy report has failures`() {
        assertTrue(currentResult().report.hasFailures(), "expected report failures")
    }

    @Then("the memory policy report has no failures")
    fun `memory policy report has no failures`() {
        assertEquals(false, currentResult().report.hasFailures())
    }

    @Then("the memory policy first error message is {string}")
    fun `memory policy first error message`(expected: String) {
        assertEquals(
            expected,
            currentResult()
                .report.errors
                .first()
                .message,
        )
    }

    private fun currentResult(): MemoryBatchResult<String> = assertNotNull(result, "expected a report")
}
