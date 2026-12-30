package codebase.koog

import codebase.koog.discovery.TaskDiscoveryRegistrar
import codebase.koog.discovery.TaskSchemaScanner
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolSchema
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class VibecodingTaskPermissionsTest {
    private fun vibecodingTask(
        tempDir: File,
        configure: (VibecodingTask) -> Unit = {},
    ): VibecodingTask {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        return project.tasks
            .register("vibecode", VibecodingTask::class.java) {
                it.intention.set("Permissions wiring test")
                it.dryRun.set(true)
                it.maxActions.set(1)
                it.workspaceRoot.set(tempDir)
                configure(it)
            }.get()
    }

    @Test
    fun `default vibecoding task registry is read-only after execution`(
        @TempDir tempDir: File,
    ) {
        File(tempDir, "note.txt").writeText("hello")
        val task = vibecodingTask(tempDir)

        task.executeVibecoding()

        assertEquals(
            "hello",
            task.toolRegistry.execute("read_file", mapOf("path" to "note.txt"), tempDir.absolutePath),
        )
        val listed = task.toolRegistry.execute("list_tasks", emptyMap(), tempDir.absolutePath)
        assertTrue(listed.contains("gradle_vibecode"))

        val writeException =
            assertThrows(SecurityException::class.java) {
                task.toolRegistry.execute(
                    "write_file",
                    mapOf("path" to "note.txt", "content" to "changed"),
                    tempDir.absolutePath,
                )
            }
        assertTrue(writeException.message!!.contains("AUTHORIZER DENIED [write_file]"))

        task.toolRegistry.register(
            ToolSpec(
                name = "gradle_build",
                description = "fake build",
                effect = ToolEffect.PROCESS,
                schema = ToolSchema.ANY,
            ),
        )
        val gradleException =
            assertThrows(SecurityException::class.java) {
                task.toolRegistry.execute("gradle_build", emptyMap(), tempDir.absolutePath)
            }
        assertTrue(gradleException.message!!.contains("AUTHORIZER DENIED [gradle_build]"))
        assertEquals("hello", File(tempDir, "note.txt").readText())
    }

    @Test
    fun `allowWrite lets write_file execute into the workspace`(
        @TempDir tempDir: File,
    ) {
        val task = vibecodingTask(tempDir) { it.allowWrite.set(true) }

        task.executeVibecoding()

        val result =
            task.toolRegistry.execute(
                "write_file",
                mapOf("path" to "out.txt", "content" to "written-by-agent"),
                tempDir.absolutePath,
            )
        assertTrue(result.contains("File written"))
        assertEquals("written-by-agent", File(tempDir, "out.txt").readText())
    }

    @Test
    fun `allowShell lets gradle prefix tools pass the authorizer`(
        @TempDir tempDir: File,
    ) {
        val task = vibecodingTask(tempDir) { it.allowShell.set(true) }

        task.executeVibecoding()
        task.toolRegistry.register(
            ToolSpec(
                name = "gradle_build",
                description = "fake build",
                effect = ToolEffect.PROCESS,
                schema = ToolSchema.ANY,
            ),
        )
        task.toolRegistry.registerHandler("gradle_build") { _, _, _ -> "fake-gradle-ok" }

        val result = task.toolRegistry.execute("gradle_build", emptyMap(), tempDir.absolutePath)
        assertEquals("fake-gradle-ok", result)
    }

    @Test
    fun `task discovery registrar registers dynamic gradle tools with PROCESS effect`(
        @TempDir tempDir: File,
    ) {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        project.tasks.register("build") { task ->
            task.group = "build"
            task.description = "fake build task"
        }
        val registry = ToolRegistry()
        val scanner = TaskSchemaScanner(project)
        val registrar = TaskDiscoveryRegistrar(scanner, registry)

        registrar.registerAll()

        val spec = registry.spec("gradle_build")
        assertEquals(ToolEffect.PROCESS, spec.effect)
        assertEquals("gradle_build", registry.get("gradle_build").name)
        assertEquals(1, registrar.registeredCount())
    }
}
