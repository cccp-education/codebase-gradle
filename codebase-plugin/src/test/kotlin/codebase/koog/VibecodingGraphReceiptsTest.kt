package codebase.koog

import codebase.koog.state.VibecodingState
import contracts.agent.Epic
import contracts.agent.GradleTask
import contracts.agent.Plan
import contracts.agent.UserStory
import contracts.vibecoding.receipts.InMemoryToolReceiptStore
import contracts.vibecoding.receipts.ToolReceiptLedger
import contracts.vibecoding.receipts.ToolReceiptStatus
import contracts.vibecoding.registry.ToolFailureKind
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class VibecodingGraphReceiptsTest {
    private fun planOf(vararg gradleTasks: String): Plan =
        Plan(
            title = "receipts-test",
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
                                        gradleTasks.map { gradleTask ->
                                            GradleTask(
                                                description = "step-$gradleTask",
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

    private fun registryWithCounter(onCall: (Int) -> String): ToolRegistry {
        val registry = ToolRegistry()
        var invocations = 0
        registry.registerHandler("exec_gradle") { _, _, _ ->
            invocations += 1
            onCall(invocations)
        }
        return registry
    }

    @Test
    fun `without ledger identical gradle steps execute twice`(
        @TempDir tempDir: File,
    ) {
        var invocations = 0
        val registry =
            registryWithCounter { count ->
                invocations = count
                "BUILD SUCCESSFUL #$count"
            }
        val graph = VibecodingGraph(augmentedGraph = null, toolRegistry = registry)
        val state =
            VibecodingState(
                intention = "no ledger",
                workspaceRoot = tempDir.absolutePath,
                maxActions = 10,
                maxRetries = 1,
                plan = planOf("tasks", "tasks"),
            )

        val result = graph.execute(state)

        assertEquals(2, invocations, "without a ledger each step calls the handler")
        assertEquals(2, result.executedTasks.size)
        assertEquals("BUILD SUCCESSFUL #2", result.lastToolResult)
        assertNull(result.error)
    }

    @Test
    fun `with ledger identical gradle step is replayed without re-execution`(
        @TempDir tempDir: File,
    ) {
        var invocations = 0
        val registry =
            registryWithCounter { count ->
                invocations = count
                "BUILD SUCCESSFUL #$count"
            }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry = registry, store = store, subject = "graph-test")
        val graph =
            VibecodingGraph(
                augmentedGraph = null,
                toolRegistry = registry,
                receiptLedger = ledger,
            )
        val state =
            VibecodingState(
                intention = "receipts replay",
                workspaceRoot = tempDir.absolutePath,
                maxActions = 10,
                maxRetries = 1,
                plan = planOf("tasks", "tasks"),
            )

        val result = graph.execute(state)

        assertEquals(1, invocations, "identical step must replay the recorded receipt")
        assertEquals(2, result.executedTasks.size)
        assertEquals("BUILD SUCCESSFUL #1", result.lastToolResult, "second result must equal the first recorded output")
        assertNull(result.error)
        assertEquals(1, store.all().size)
        assertEquals(ToolReceiptStatus.COMPLETED, store.all().single().status)
    }

    @Test
    fun `with ledger distinct gradle tasks execute under distinct operation ids`(
        @TempDir tempDir: File,
    ) {
        var invocations = 0
        val registry =
            registryWithCounter { count ->
                invocations = count
                "BUILD SUCCESSFUL #$count"
            }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry = registry, store = store, subject = "graph-test")
        val graph =
            VibecodingGraph(
                augmentedGraph = null,
                toolRegistry = registry,
                receiptLedger = ledger,
            )
        val state =
            VibecodingState(
                intention = "receipts distinct tasks",
                workspaceRoot = tempDir.absolutePath,
                maxActions = 10,
                maxRetries = 1,
                plan = planOf("tasks", "help"),
            )

        val result = graph.execute(state)

        assertEquals(2, invocations, "distinct gradle tasks are distinct operations and must execute")
        assertEquals(2, store.all().size)
        assertNull(result.error)
        assertEquals(2, result.executedTasks.size)
        assertEquals("BUILD SUCCESSFUL #2", result.lastToolResult)
    }

    @Test
    fun `with ledger failure outcome is recorded and replayed with task failure conversion`(
        @TempDir tempDir: File,
    ) {
        var invocations = 0
        val registry = ToolRegistry()
        registry.registerHandler("exec_gradle") { _, _, _ ->
            invocations += 1
            throw RuntimeException("boom")
        }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry = registry, store = store, subject = "graph-test")
        val graph =
            VibecodingGraph(
                augmentedGraph = null,
                toolRegistry = registry,
                receiptLedger = ledger,
            )
        val state =
            VibecodingState(
                intention = "receipts failure",
                workspaceRoot = tempDir.absolutePath,
                maxActions = 10,
                maxRetries = 1,
                plan = planOf("tasks"),
            )

        val result = graph.execute(state)

        assertEquals(1, invocations, "the recorded failure must replay instead of re-executing")
        assertTrue(result.error?.contains("TaskFailed") == true, "error must contain TaskFailed: ${result.error}")
        assertTrue(result.error?.contains("FAILED: boom") == true, "error must contain failure kind/message: ${result.error}")
        assertEquals("Failed: FAILED: boom", result.lastToolResult)
        val receipt = store.all().single()
        assertEquals(ToolReceiptStatus.COMPLETED, receipt.status)
        assertEquals(ToolOutcome.Failure(ToolFailureKind.FAILED, "boom"), receipt.outcome)
    }

    @Test
    fun `with ledger dry run creates no receipt and invokes no handler`(
        @TempDir tempDir: File,
    ) {
        var invocations = 0
        val registry =
            registryWithCounter { count ->
                invocations = count
                "BUILD SUCCESSFUL #$count"
            }
        val store = InMemoryToolReceiptStore()
        val ledger = ToolReceiptLedger(registry = registry, store = store, subject = "graph-test")
        val graph =
            VibecodingGraph(
                augmentedGraph = null,
                toolRegistry = registry,
                receiptLedger = ledger,
            )
        val state =
            VibecodingState(
                intention = "receipts dry run",
                workspaceRoot = tempDir.absolutePath,
                dryRun = true,
                maxActions = 10,
                maxRetries = 1,
                plan = planOf("tasks", "tasks"),
            )

        val result = graph.execute(state)

        assertEquals(0, invocations)
        assertTrue(store.all().isEmpty(), "dry run must not create receipts")
        assertNull(result.error)
    }
}
