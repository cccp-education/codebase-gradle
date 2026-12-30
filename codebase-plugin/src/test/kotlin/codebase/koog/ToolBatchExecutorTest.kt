package codebase.koog

import contracts.vibecoding.registry.ToolBatchExecutor
import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolFailureKind
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolPreHookDecision
import contracts.vibecoding.registry.ToolProgressEvent
import contracts.vibecoding.registry.ToolProgressObserver
import contracts.vibecoding.registry.ToolProgressPhase
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ToolBatchExecutorTest {
    private fun echoSpec(
        name: String = "echo",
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
        name: String = "echo",
        text: String = "",
    ): ToolCall =
        ToolCall(
            id = id,
            name = name,
            arguments = JsonObject(mapOf("text" to JsonPrimitive(text))),
        )

    private fun registryWithEcho(): ToolRegistry =
        ToolRegistry().apply {
            register(echoSpec())
            registerHandler("echo") { arguments, _ ->
                "echo:${(arguments.getValue("text") as JsonPrimitive).content}"
            }
        }

    @Test
    fun `parallel batch runs calls concurrently`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(echoSpec())
        val bothStarted = CountDownLatch(2)
        registry.registerHandler("echo") { arguments, _ ->
            bothStarted.countDown()
            val text = (arguments.getValue("text") as JsonPrimitive).content
            if (!bothStarted.await(3, TimeUnit.SECONDS)) "timeout:$text" else "echo:$text"
        }
        val executor = ToolBatchExecutor(registry, parallelism = 2)

        val batch = executor.execute(listOf(call("c1", text = "a"), call("c2", text = "b")), tempDir.absolutePath)

        assertFalse(batch.executedSerially)
        assertTrue(batch.allSucceeded, "both calls should succeed: ${batch.results}")
        assertEquals(listOf("c1", "c2"), batch.results.map { it.callId })
        assertEquals("echo:a", (batch.results[0].outcome as ToolOutcome.Success).output)
        assertEquals("echo:b", (batch.results[1].outcome as ToolOutcome.Success).output)
    }

    @Test
    fun `results keep call order and completion events follow actual completion order`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(echoSpec())
        registry.register(echoSpec("slow"))
        val completedTools = Collections.synchronizedList(mutableListOf<String>())
        val completedOrders = Collections.synchronizedList(mutableListOf<Int>())
        val fastCompleted = CountDownLatch(1)
        val observer =
            ToolProgressObserver { event ->
                if (event.phase == ToolProgressPhase.COMPLETED) {
                    completedTools.add(event.toolName)
                    completedOrders.add(event.completionOrder)
                    if (event.callId == "c2") fastCompleted.countDown()
                }
            }
        registry.registerHandler("slow") { arguments, _ ->
            val text = (arguments.getValue("text") as JsonPrimitive).content
            if (!fastCompleted.await(3, TimeUnit.SECONDS)) "slow-timeout" else "slow:$text"
        }
        registry.registerHandler("echo") { arguments, _ ->
            "echo:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
        val executor = ToolBatchExecutor(registry, parallelism = 2)

        val batch =
            executor.execute(
                calls = listOf(call("c1", name = "slow", text = "first"), call("c2", name = "echo", text = "second")),
                workspaceRoot = tempDir.absolutePath,
                observer = observer,
            )

        assertEquals(listOf("c1", "c2"), batch.results.map { it.callId }, "results stay in call order")
        assertEquals("slow:first", (batch.results[0].outcome as ToolOutcome.Success).output)
        assertEquals("echo:second", (batch.results[1].outcome as ToolOutcome.Success).output)
        assertEquals(listOf("echo", "slow"), completedTools, "completion events follow completion order")
        assertEquals(listOf(1, 2), completedOrders)
    }

    @Test
    fun `a tool requiring serial execution serializes the whole batch`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(echoSpec())
        registry.register(echoSpec("serial_tool", serial = true))
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val handler: (JsonObject, String) -> String = { arguments, _ ->
            val now = active.incrementAndGet()
            peak.accumulateAndGet(now) { current, value -> maxOf(current, value) }
            Thread.sleep(25)
            active.decrementAndGet()
            "ok:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
        registry.registerHandler("echo", handler)
        registry.registerHandler("serial_tool", handler)
        val executor = ToolBatchExecutor(registry, parallelism = 4)

        val batch =
            executor.execute(
                listOf(call("c1", text = "a"), call("c2", name = "serial_tool", text = "b"), call("c3", text = "c")),
                tempDir.absolutePath,
            )

        assertTrue(batch.executedSerially, "one serial tool serializes the whole batch")
        assertEquals(1, peak.get(), "no two calls may run concurrently in a serial batch")
        assertTrue(batch.allSucceeded)
        assertEquals(listOf("c1", "c2", "c3"), batch.results.map { it.callId })
    }

    @Test
    fun `force serial serializes an otherwise parallel batch`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(echoSpec())
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        registry.registerHandler("echo") { arguments, _ ->
            val now = active.incrementAndGet()
            peak.accumulateAndGet(now) { current, value -> maxOf(current, value) }
            Thread.sleep(25)
            active.decrementAndGet()
            "echo:${(arguments.getValue("text") as JsonPrimitive).content}"
        }
        val executor = ToolBatchExecutor(registry, parallelism = 4)

        val batch = executor.execute(listOf(call("c1", text = "a"), call("c2", text = "b")), tempDir.absolutePath, forceSerial = true)

        assertTrue(batch.executedSerially)
        assertEquals(1, peak.get())
    }

    @Test
    fun `parallelism of one runs the batch serialized`(
        @TempDir tempDir: File,
    ) {
        val registry = registryWithEcho()
        val executor = ToolBatchExecutor(registry, parallelism = 1)

        val batch = executor.execute(listOf(call("c1", text = "a"), call("c2", text = "b")), tempDir.absolutePath)

        assertTrue(batch.executedSerially)
        assertEquals(2, batch.results.size)
    }

    @Test
    fun `every call gets a result including unknown tool thrown handler and blocked hook`(
        @TempDir tempDir: File,
    ) {
        val registry = registryWithEcho()
        registry.register(echoSpec("boom"))
        registry.registerHandler("boom") { _, _ -> throw RuntimeException("kaboom") }
        registry.addPreHook { call, _ ->
            if (call.name == "echo") {
                ToolPreHookDecision.Block("blocked by policy")
            } else {
                ToolPreHookDecision.Proceed(call.arguments)
            }
        }
        val executor = ToolBatchExecutor(registry, parallelism = 2)

        val batch =
            executor.execute(
                listOf(call("c1", name = "ghost"), call("c2", name = "boom"), call("c3", name = "echo")),
                tempDir.absolutePath,
            )

        assertEquals(listOf("c1", "c2", "c3"), batch.results.map { it.callId })
        assertEquals(ToolFailureKind.UNKNOWN_TOOL, (batch.results[0].outcome as ToolOutcome.Failure).kind)
        assertEquals(ToolFailureKind.FAILED, (batch.results[1].outcome as ToolOutcome.Failure).kind)
        assertEquals(ToolFailureKind.BLOCKED, (batch.results[2].outcome as ToolOutcome.Failure).kind)
        assertFalse(batch.allSucceeded)
        assertNull(registry.specOrNull("ghost"), "unknown tool has no spec")
    }

    @Test
    fun `observer failure does not interrupt the batch`(
        @TempDir tempDir: File,
    ) {
        val registry = registryWithEcho()
        val executor = ToolBatchExecutor(registry, parallelism = 2)
        val failingObserver =
            ToolProgressObserver { _: ToolProgressEvent ->
                throw RuntimeException("observer exploded")
            }

        val batch =
            executor.execute(
                listOf(call("c1", text = "a"), call("c2", text = "b")),
                tempDir.absolutePath,
                observer = failingObserver,
            )

        assertTrue(batch.allSucceeded, "observer errors must be isolated: ${batch.results}")
    }

    @Test
    fun `dry run applies to every call of the batch`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()
        registry.register(echoSpec())
        var invoked = false
        registry.registerHandler("echo") { _, _ ->
            invoked = true
            "ran"
        }
        val executor = ToolBatchExecutor(registry, parallelism = 2)

        val batch = executor.execute(listOf(call("c1", text = "a"), call("c2", text = "b")), tempDir.absolutePath, dryRun = true)

        assertTrue(batch.results.all { (it.outcome as ToolOutcome.Success).output.startsWith("DRY RUN:") })
        assertFalse(invoked)
    }

    @Test
    fun `empty batch returns an empty serial result`(
        @TempDir tempDir: File,
    ) {
        val executor = ToolBatchExecutor(registryWithEcho(), parallelism = 2)

        val batch = executor.execute(emptyList(), tempDir.absolutePath)

        assertTrue(batch.results.isEmpty())
        assertTrue(batch.executedSerially)
        assertTrue(batch.allSucceeded)
    }
}
