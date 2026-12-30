package codebase.koog.svo

import codebase.koog.state.VibecodingState
import contracts.agent.Epic
import contracts.agent.GradleTask
import contracts.agent.Plan
import contracts.agent.UserStory
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AutonomousSessionReceiptsTest {
    private fun taskWithPlugin(
        tempDir: File,
        configure: (AutonomousSessionTask) -> Unit = {},
    ): AutonomousSessionTask {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        project.pluginManager.apply(codebase.CodebasePlugin::class.java)
        val task = project.tasks.findByName("autonomousSession") as AutonomousSessionTask
        task.workspaceRoot.set(tempDir)
        configure(task)
        return task
    }

    private fun identicalTasksPlan(): Plan =
        Plan(
            title = "receipts-session",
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
                                        listOf(
                                            GradleTask(description = "step-1", gradleTask = "tasks"),
                                            GradleTask(description = "step-2", gradleTask = "tasks"),
                                        ),
                                ),
                            ),
                    ),
                ),
            totalPoints = 1,
            estimatedSessions = "1",
        )

    @Test
    fun `receipts property defaults to false`(
        @TempDir tempDir: File,
    ) {
        val task = taskWithPlugin(tempDir)

        assertFalse(task.receipts.get(), "receipts must be opt-in (default false)")
    }

    @Test
    fun `codebase receipts gradle property sets task receipts`(
        @TempDir tempDir: File,
    ) {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        project.gradle.startParameter.projectProperties = mapOf("codebase.receipts" to "true")
        project.pluginManager.apply(codebase.CodebasePlugin::class.java)

        val task = project.tasks.findByName("autonomousSession") as AutonomousSessionTask

        assertTrue(task.receipts.get(), "-Pcodebase.receipts=true must enable receipts")
    }

    @Test
    fun `receipts disabled builds a graph without ledger and executes identical steps twice`(
        @TempDir tempDir: File,
    ) {
        val task = taskWithPlugin(tempDir) { it.receipts.set(false) }
        val loop = task.buildVibecodingLoop(tempDir)
        var invocations = 0
        loop.toolRegistry.registerHandler("exec_gradle") { _, _, _ ->
            invocations += 1
            "BUILD SUCCESSFUL #$invocations"
        }
        val state =
            VibecodingState(
                intention = "receipts disabled",
                workspaceRoot = tempDir.absolutePath,
                maxActions = 10,
                maxRetries = 1,
                plan = identicalTasksPlan(),
            )

        val result = loop.execute(state)

        assertNull(loop.receiptLedger, "receipts disabled → no receipt ledger")
        assertEquals(2, invocations)
        assertEquals(2, result.executedTasks.size)
        assertEquals("BUILD SUCCESSFUL #2", result.lastToolResult)
    }

    @Test
    fun `receipts enabled shares one ledger across the chained loop and replays identical steps`(
        @TempDir tempDir: File,
    ) {
        val task = taskWithPlugin(tempDir) { it.receipts.set(true) }
        val loop = task.buildVibecodingLoop(tempDir)
        var invocations = 0
        loop.toolRegistry.registerHandler("exec_gradle") { _, _, _ ->
            invocations += 1
            "BUILD SUCCESSFUL #$invocations"
        }
        val state =
            VibecodingState(
                intention = "receipts enabled",
                workspaceRoot = tempDir.absolutePath,
                maxActions = 10,
                maxRetries = 1,
                plan = identicalTasksPlan(),
            )

        val firstSession = loop.execute(state)
        val secondSession = loop.execute(state)

        assertNotNull(loop.receiptLedger, "receipts enabled → shared receipt ledger")
        assertEquals(1, invocations, "identical steps replay across two chained sessions")
        assertEquals(2, firstSession.executedTasks.size)
        assertEquals(2, secondSession.executedTasks.size)
        assertEquals("BUILD SUCCESSFUL #1", firstSession.lastToolResult)
        assertEquals("BUILD SUCCESSFUL #1", secondSession.lastToolResult)
        assertEquals(1, loop.receiptLedger?.all()?.size, "one shared receipt for the identical operation")
    }
}
