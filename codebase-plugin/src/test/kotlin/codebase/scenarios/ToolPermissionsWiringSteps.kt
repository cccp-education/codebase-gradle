package codebase.scenarios

import codebase.koog.VibecodingTask
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolSchema
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ToolPermissionsWiringSteps {
    private lateinit var tempDir: File
    private var task: VibecodingTask? = null

    @Before("@tool_permissions_wiring")
    fun reset() {
        tempDir = Files.createTempDirectory("tool-permissions-wiring-").toFile()
        task = null
    }

    private fun currentTask(): VibecodingTask = task ?: error("No tool wiring vibecoding task configured")

    private fun createTask(configure: (VibecodingTask) -> Unit = {}): VibecodingTask {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        return project.tasks
            .register("vibecode", VibecodingTask::class.java) {
                it.intention.set("Tool permissions wiring BDD")
                it.dryRun.set(true)
                it.maxActions.set(1)
                it.workspaceRoot.set(tempDir)
                configure(it)
            }.get()
    }

    @Given("a tool wiring workspace")
    fun `tool wiring workspace`() {
        tempDir.mkdirs()
    }

    @Given("a tool wiring workspace with file {string} containing {string}")
    fun `tool wiring workspace with file`(
        fileName: String,
        content: String,
    ) {
        File(tempDir, fileName).writeText(content)
    }

    @Given("a tool wiring workspace with file {string} containing")
    fun `tool wiring workspace with file block`(
        fileName: String,
        content: String,
    ) {
        File(tempDir, fileName).writeText(content.trimIndent())
    }

    @Given("a tool wiring vibecoding task with default permissions")
    fun `tool wiring task with default permissions`() {
        task = createTask()
    }

    @Given("a tool wiring vibecoding task with allowWrite true")
    fun `tool wiring task with allowWrite`() {
        task = createTask { it.allowWrite.set(true) }
    }

    @Given("a tool wiring vibecoding task with allowShell true")
    fun `tool wiring task with allowShell`() {
        task = createTask { it.allowShell.set(true) }
    }

    @When("the tool wiring vibecoding task executes")
    fun `tool wiring task executes`() {
        currentTask().executeVibecoding()
    }

    @When("a tool wiring fake gradle_build handler is registered")
    fun `tool wiring fake gradle handler registered`() {
        val registry = currentTask().toolRegistry
        registry.register(
            ToolSpec(
                name = "gradle_build",
                description = "fake build",
                effect = ToolEffect.PROCESS,
                schema = ToolSchema.ANY,
            ),
        )
        registry.registerHandler("gradle_build") { _, _, _ -> "fake-gradle-ok" }
    }

    @Then("the tool wiring read_file call succeeds with {string}")
    fun `tool wiring read_file succeeds`(expected: String) {
        val result =
            currentTask().toolRegistry.execute(
                "read_file",
                mapOf("path" to "note.txt"),
                tempDir.absolutePath,
            )
        assertEquals(expected, result)
    }

    @Then("the tool wiring write_file call is denied with {string}")
    fun `tool wiring write_file denied`(expected: String) {
        val exception =
            assertFailsWith<SecurityException> {
                currentTask().toolRegistry.execute(
                    "write_file",
                    mapOf("path" to "note.txt", "content" to "changed"),
                    tempDir.absolutePath,
                )
            }
        assertTrue(exception.message!!.contains(expected), "Expected '$expected' in '${exception.message}'")
    }

    @Then("the tool wiring write_file call succeeds and writes {string} to {string}")
    fun `tool wiring write_file succeeds`(
        content: String,
        path: String,
    ) {
        val result =
            currentTask().toolRegistry.execute(
                "write_file",
                mapOf("path" to path, "content" to content),
                tempDir.absolutePath,
            )
        assertTrue(result.contains("File written"))
        assertEquals(content, File(tempDir, path).readText())
    }

    @Then("the tool wiring gradle_build call succeeds with {string}")
    fun `tool wiring gradle_build succeeds`(expected: String) {
        val result = currentTask().toolRegistry.execute("gradle_build", emptyMap(), tempDir.absolutePath)
        assertEquals(expected, result)
    }

    @Then("the tool wiring exec_shell call {string} is blocked with {string}")
    fun `tool wiring exec_shell blocked`(
        command: String,
        expected: String,
    ) {
        val exception =
            assertFailsWith<SecurityException> {
                currentTask().toolRegistry.execute(
                    "exec_shell",
                    mapOf("command" to command),
                    tempDir.absolutePath,
                )
            }
        assertTrue(exception.message!!.contains(expected), "Expected '$expected' in '${exception.message}'")
    }

    @Then("the tool wiring list_tasks call succeeds and mentions {string}")
    fun `tool wiring list_tasks succeeds`(expected: String) {
        val result = currentTask().toolRegistry.execute("list_tasks", emptyMap(), tempDir.absolutePath)
        assertTrue(result.contains(expected), "Expected '$expected' in '$result'")
    }
}
