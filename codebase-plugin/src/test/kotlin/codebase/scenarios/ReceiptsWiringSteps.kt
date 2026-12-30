package codebase.scenarios

import codebase.koog.state.VibecodingState
import codebase.koog.svo.AutonomousSessionTask
import contracts.agent.Epic
import contracts.agent.GradleTask
import contracts.agent.Plan
import contracts.agent.UserStory
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceiptsWiringSteps {
    private lateinit var tempDir: File
    private var task: AutonomousSessionTask? = null
    private var failing: Boolean = false
    private var invocations: Int = 0
    private var lastResult: VibecodingState? = null
    private var receiptCount: Int = 0

    @Before("@receipts_wiring")
    fun reset() {
        tempDir = Files.createTempDirectory("receipts-wiring-").toFile()
        task = null
        failing = false
        invocations = 0
        lastResult = null
        receiptCount = 0
    }

    private fun createTask(receipts: Boolean?): AutonomousSessionTask {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        project.pluginManager.apply(codebase.CodebasePlugin::class.java)
        val registered = project.tasks.findByName("autonomousSession") as AutonomousSessionTask
        registered.workspaceRoot.set(tempDir)
        if (receipts != null) registered.receipts.set(receipts)
        return registered
    }

    private fun currentTask(): AutonomousSessionTask = task ?: error("No receipts wiring task configured")

    private fun runPlan(
        gradleTasks: List<String>,
        dryRun: Boolean,
    ) {
        val loop = currentTask().buildVibecodingLoop(tempDir)
        loop.toolRegistry.registerHandler("exec_gradle") { _, _, _ ->
            invocations += 1
            if (failing) throw RuntimeException("boom")
            "BUILD SUCCESSFUL #$invocations"
        }
        val plan =
            Plan(
                title = "receipts-wiring",
                epics =
                    listOf(
                        Epic(
                            name = "E1",
                            description = "test",
                            points = 1,
                            userStories =
                                listOf(
                                    UserStory(
                                        description = "US1",
                                        tasks =
                                            gradleTasks.mapIndexed { index, gradleTask ->
                                                GradleTask(
                                                    description = "step-${index + 1}-$gradleTask",
                                                    gradleTask = gradleTask,
                                                )
                                            },
                                    ),
                                ),
                        ),
                    ),
                totalPoints = 1,
                estimatedSessions = "1",
            )
        val state =
            VibecodingState(
                intention = "receipts wiring",
                workspaceRoot = tempDir.absolutePath,
                dryRun = dryRun,
                maxActions = 10,
                maxRetries = 1,
                plan = plan,
            )
        lastResult = loop.execute(state)
        receiptCount = loop.receiptLedger?.all()?.size ?: 0
    }

    @Given("a receipts wiring workspace")
    fun `receipts wiring workspace`() {
        tempDir.mkdirs()
    }

    @Given("a receipts wiring task with default receipts")
    fun `receipts wiring task with default receipts`() {
        task = createTask(null)
    }

    @Given("a receipts wiring task with receipts false")
    fun `receipts wiring task with receipts false`() {
        task = createTask(false)
    }

    @Given("a receipts wiring task with receipts true")
    fun `receipts wiring task with receipts true`() {
        task = createTask(true)
    }

    @Given("a receipts wiring failing handler")
    fun `receipts wiring failing handler`() {
        failing = true
    }

    @When("the receipts wiring graph runs a plan with identical task {string} twice")
    fun `receipts wiring graph runs identical plan twice`(gradleTask: String) {
        runPlan(listOf(gradleTask, gradleTask), dryRun = false)
    }

    @When("the receipts wiring graph runs a plan with tasks {string} then {string}")
    fun `receipts wiring graph runs distinct tasks`(
        first: String,
        second: String,
    ) {
        runPlan(listOf(first, second), dryRun = false)
    }

    @When("the receipts wiring graph dry runs a plan with identical task {string} twice")
    fun `receipts wiring graph dry runs identical plan twice`(gradleTask: String) {
        runPlan(listOf(gradleTask, gradleTask), dryRun = true)
    }

    @Then("the receipts wiring handler was invoked {int} times")
    fun `receipts wiring handler invocations`(expected: Int) {
        assertEquals(expected, invocations)
    }

    @Then("the receipts wiring handler was invoked {int} time")
    fun `receipts wiring handler invocations singular`(expected: Int) {
        assertEquals(expected, invocations)
    }

    @Then("the receipts wiring last tool result is {string}")
    fun `receipts wiring last tool result`(expected: String) {
        assertEquals(expected, lastResult?.lastToolResult)
    }

    @Then("the receipts wiring last tool result contains {string}")
    fun `receipts wiring last tool result contains`(expected: String) {
        val value = lastResult?.lastToolResult ?: ""
        assertTrue(value.contains(expected), "Expected '$expected' in '$value'")
    }

    @Then("the receipts wiring error contains {string}")
    fun `receipts wiring error contains`(expected: String) {
        val error = lastResult?.error ?: ""
        assertTrue(error.contains(expected), "Expected '$expected' in '$error'")
    }

    @Then("the receipts wiring ledger receipt count is {int}")
    fun `receipts wiring ledger receipt count`(expected: Int) {
        assertEquals(expected, receiptCount)
    }
}
