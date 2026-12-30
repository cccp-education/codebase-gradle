package codebase.scenarios

import contracts.vibecoding.registry.ToolBatchExecutor
import contracts.vibecoding.registry.ToolBatchResult
import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolProgressObserver
import contracts.vibecoding.registry.ToolProgressPhase
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.registry.TypedToolHandler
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
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolBatchSteps {
    private lateinit var registry: ToolRegistry
    private lateinit var tempDir: File
    private var batchResult: ToolBatchResult? = null
    private val completedTools: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val peaks: MutableList<AtomicInteger> = mutableListOf()
    private var gate: CountDownLatch? = null

    @Before("@tool_batch")
    fun reset() {
        tempDir = Files.createTempDirectory("tool-batch-").toFile()
        registry = ToolRegistry()
        batchResult = null
        completedTools.clear()
        peaks.clear()
        gate = null
    }

    private fun spec(
        name: String,
        serial: Boolean = false,
    ): ToolSpec =
        ToolSpec(
            name = name,
            description = name,
            effect = ToolEffect.READ,
            schema = ToolSchema(mapOf("text" to ToolField("text", ToolFieldType.Text(), required = false))),
            requiresSerialExecution = serial,
        )

    private fun call(
        id: String,
        name: String,
        text: String = "",
    ): ToolCall =
        ToolCall(
            id = id,
            name = name,
            arguments = JsonObject(mapOf("text" to JsonPrimitive(text))),
        )

    private fun registerEcho() {
        registry.register(spec("echo"))
        registry.registerHandler("echo") { arguments, _ ->
            "echo:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
    }

    @Given("a tool batch registry with an echo tool")
    fun `registry with echo tool`() {
        registerEcho()
    }

    @Given("a tool batch registry with an echo tool and a serial tool")
    fun `registry with echo and serial tool`() {
        registry.register(spec("echo"))
        registry.register(spec("serial_tool", serial = true))
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        peaks.add(peak)
        val handler: TypedToolHandler = { arguments, _ ->
            val now = active.incrementAndGet()
            peak.accumulateAndGet(now) { current, value -> maxOf(current, value) }
            Thread.sleep(25)
            active.decrementAndGet()
            "ok:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
        registry.registerHandler("echo", handler)
        registry.registerHandler("serial_tool", handler)
    }

    @Given("a tool batch registry with an echo tool and a gated slow tool")
    fun `registry with echo and gated slow tool`() {
        registry.register(spec("echo"))
        registry.register(spec("slow"))
        val latch = CountDownLatch(1)
        gate = latch
        registry.registerHandler("slow") { arguments, _ ->
            val text = (arguments.getValue("text") as JsonPrimitive).content
            if (!latch.await(3, TimeUnit.SECONDS)) "slow-timeout" else "slow:$text"
        }
        registry.registerHandler("echo") { arguments, _ ->
            "echo:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
    }

    @Given("a tool batch registry with an echo tool and a failing tool")
    fun `registry with echo and failing tool`() {
        registerEcho()
        registry.register(spec("boom"))
        registry.registerHandler("boom") { _, _ -> throw RuntimeException("boom") }
    }

    @When("a parallel batch calls echo with {string}, {string} and {string}")
    fun `parallel batch three echoes`(
        a: String,
        b: String,
        c: String,
    ) {
        val executor = ToolBatchExecutor(registry, parallelism = 3)
        batchResult =
            executor.execute(
                listOf(call("c1", "echo", a), call("c2", "echo", b), call("c3", "echo", c)),
                tempDir.absolutePath,
            )
    }

    @When("a parallel batch calls echo and serial tool")
    fun `parallel batch echo and serial`() {
        val executor = ToolBatchExecutor(registry, parallelism = 4)
        batchResult =
            executor.execute(
                listOf(call("c1", "echo", "a"), call("c2", "serial_tool", "b")),
                tempDir.absolutePath,
            )
    }

    @When("a parallel batch calls the slow tool then echo")
    fun `parallel batch slow then echo`() {
        val executor = ToolBatchExecutor(registry, parallelism = 2)
        val observer =
            ToolProgressObserver { event ->
                if (event.phase == ToolProgressPhase.COMPLETED) {
                    completedTools.add(event.toolName)
                    if (event.callId == "second") {
                        gate?.countDown()
                    }
                }
            }
        batchResult =
            executor.execute(
                calls = listOf(call("first", "slow", "first"), call("second", "echo", "second")),
                workspaceRoot = tempDir.absolutePath,
                observer = observer,
            )
    }

    @When("a parallel batch calls a ghost tool, the failing tool and echo")
    fun `parallel batch failing mix`() {
        val executor = ToolBatchExecutor(registry, parallelism = 3)
        batchResult =
            executor.execute(
                listOf(call("c1", "ghost"), call("c2", "boom"), call("c3", "echo", "ok")),
                tempDir.absolutePath,
            )
    }

    @Then("the batch results are ordered {word}, {word}, {word}")
    fun `results ordered three`(
        first: String,
        second: String,
        third: String,
    ) {
        val result = batchResult ?: error("no batch executed")
        assertEquals(listOf(first, second, third), result.results.map { it.callId })
    }

    @Then("the batch results are ordered {word}, {word}")
    fun `results ordered two`(
        first: String,
        second: String,
    ) {
        val result = batchResult ?: error("no batch executed")
        assertEquals(listOf(first, second), result.results.map { it.callId })
    }

    @Then("the batch was not serialized")
    fun `batch not serialized`() {
        val result = batchResult ?: error("no batch executed")
        assertFalse(result.executedSerially)
    }

    @Then("the batch was serialized")
    fun `batch serialized`() {
        val result = batchResult ?: error("no batch executed")
        assertTrue(result.executedSerially)
    }

    @Then("the batch maximum concurrency is {int}")
    fun `batch max concurrency`(expected: Int) {
        val peak = peaks.maxOfOrNull { it.get() } ?: 0
        assertEquals(expected, peak)
    }

    @Then("the completion events are ordered {word}, {word}")
    fun `completion events ordered`(
        first: String,
        second: String,
    ) {
        assertEquals(listOf(first, second), completedTools.toList())
    }

    @Then("the batch results have outcomes {word}, {word}, {word}")
    fun `batch outcomes`(
        first: String,
        second: String,
        third: String,
    ) {
        val result = batchResult ?: error("no batch executed")
        val outcomes =
            result.results.map { callResult ->
                when (val outcome = callResult.outcome) {
                    is ToolOutcome.Success -> "OK"
                    is ToolOutcome.Failure -> outcome.kind.name
                }
            }
        assertEquals(listOf(first, second, third), outcomes)
    }
}
