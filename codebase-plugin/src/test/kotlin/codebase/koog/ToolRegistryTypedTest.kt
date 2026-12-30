package codebase.koog

import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolEffectPolicy
import contracts.vibecoding.registry.ToolFailureKind
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolPreHookDecision
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import contracts.vibecoding.tools.ToolkitIsMissingException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ToolRegistryTypedTest {
    private fun counterSpec(): ToolSpec =
        ToolSpec(
            name = "counter",
            description = "Count things",
            effect = ToolEffect.WRITE,
            schema =
                ToolSchema(
                    mapOf("count" to ToolField("count", ToolFieldType.Integer(minimum = 1, maximum = 10), required = true)),
                ),
        )

    private fun call(
        name: String,
        vararg arguments: Pair<String, String>,
    ): ToolCall =
        ToolCall(
            id = "call-1",
            name = name,
            arguments = JsonObject(arguments.associate { (key, value) -> key to JsonPrimitive(value) }),
        )

    @Test
    fun `builtin specs classify effects and required fields`() {
        val registry = ToolRegistry()

        assertEquals(ToolEffect.READ, registry.spec("read_file").effect)
        assertEquals(ToolEffect.WRITE, registry.spec("write_file").effect)
        assertEquals(ToolEffect.WRITE, registry.spec("edit_file").effect)
        assertEquals(ToolEffect.PROCESS, registry.spec("exec_shell").effect)
        assertEquals(ToolEffect.PROCESS, registry.spec("exec_gradle").effect)
        assertEquals(setOf("path"), registry.spec("read_file").schema.requiredFields())
        assertEquals(setOf("path", "content"), registry.spec("write_file").schema.requiredFields())
    }

    @Test
    fun `typed handler receives coerced arguments and outcome is a success`() {
        val registry = ToolRegistry()
        registry.register(counterSpec())
        var seen = ""
        registry.registerHandler("counter") { arguments, _ ->
            seen = (arguments.getValue("count") as JsonPrimitive).content
            "count=$seen"
        }

        val outcome = registry.execute(call("counter", "count" to "2"), "/tmp")

        assertTrue(outcome is ToolOutcome.Success, "outcome should be a success: $outcome")
        assertEquals("count=2", (outcome as ToolOutcome.Success).output)
        assertEquals("2", seen)
    }

    @Test
    fun `invalid arguments fail before the handler runs`() {
        val registry = ToolRegistry()
        var invoked = false
        registry.registerHandler("write_file") { _, _ ->
            invoked = true
            "should not run"
        }

        val outcome = registry.execute(call("write_file", "path" to "notes.txt"), "/tmp")

        assertTrue(outcome is ToolOutcome.Failure)
        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.INVALID_ARGUMENTS, failure.kind)
        assertTrue(failure.message.contains("content"))
        assertFalse(invoked, "handler must not be invoked on invalid arguments")
        assertEquals(failure.message, registry.auditEntries().last().error)
    }

    @Test
    fun `unknown tool fails with unknown tool kind`() {
        val registry = ToolRegistry()

        val outcome = registry.execute(call("nope"), "/tmp")

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.UNKNOWN_TOOL, failure.kind)
    }

    @Test
    fun `pre-hook block prevents execution`() {
        val registry = ToolRegistry()
        var invoked = false
        registry.register(counterSpec())
        registry.registerHandler("counter") { _, _ ->
            invoked = true
            "ran"
        }
        registry.addPreHook { _, _ -> ToolPreHookDecision.Block("not allowed here") }

        val outcome = registry.execute(call("counter", "count" to "2"), "/tmp")

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("HOOK BLOCKED"))
        assertTrue(failure.message.contains("not allowed here"))
        assertFalse(invoked)
    }

    @Test
    fun `pre-hook rewrite is re-validated then applied`() {
        val registry = ToolRegistry()
        var seen = ""
        registry.register(counterSpec())
        registry.registerHandler("counter") { arguments, _ ->
            seen = (arguments.getValue("count") as JsonPrimitive).content
            "count=$seen"
        }
        registry.addPreHook { _, _ -> ToolPreHookDecision.Proceed(JsonObject(mapOf("count" to JsonPrimitive("5")))) }

        val outcome = registry.execute(call("counter", "count" to "1"), "/tmp")

        assertTrue(outcome is ToolOutcome.Success, "rewritten valid args should run: $outcome")
        assertEquals("5", seen)
    }

    @Test
    fun `pre-hook rewrite to invalid arguments is rejected`() {
        val registry = ToolRegistry()
        var invoked = false
        registry.register(counterSpec())
        registry.registerHandler("counter") { _, _ ->
            invoked = true
            "ran"
        }
        registry.addPreHook { _, _ -> ToolPreHookDecision.Proceed(JsonObject(mapOf("count" to JsonPrimitive("bad")))) }

        val outcome = registry.execute(call("counter", "count" to "1"), "/tmp")

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.INVALID_ARGUMENTS, failure.kind)
        assertFalse(invoked)
    }

    @Test
    fun `post-hook cannot flip a failure into a success`() {
        val registry = ToolRegistry()
        registry.register(counterSpec())
        registry.registerHandler("counter") { _, _ -> throw RuntimeException("boom") }
        registry.addPostHook { _, _ -> ToolOutcome.Success("hijacked", diagnostics = listOf("post-diag")) }

        val outcome = registry.execute(call("counter", "count" to "1"), "/tmp")

        assertTrue(outcome is ToolOutcome.Failure, "post-hook must not flip status: $outcome")
        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.FAILED, failure.kind)
        assertEquals("boom", failure.message)
        assertEquals(listOf("post-diag"), failure.diagnostics)
    }

    @Test
    fun `post-hook diagnostics enrich a success without changing output`() {
        val registry = ToolRegistry()
        registry.register(counterSpec())
        registry.registerHandler("counter") { _, _ -> "ok" }
        registry.addPostHook { _, _ -> ToolOutcome.Success("replaced", diagnostics = listOf("post-diag")) }

        val outcome = registry.execute(call("counter", "count" to "1"), "/tmp")

        val success = outcome as ToolOutcome.Success
        assertEquals("ok", success.output)
        assertEquals(listOf("post-diag"), success.diagnostics)
    }

    @Test
    fun `read-only effect policy blocks write and process tools`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry(effectPolicy = ToolEffectPolicy.READ_ONLY)

        val write =
            registry.execute(
                call("write_file", "path" to "notes.txt", "content" to "hello"),
                tempDir.absolutePath,
            )
        val shell = registry.execute(call("exec_shell", "command" to "ls"), tempDir.absolutePath)
        val exit = registry.execute(call("exit"), tempDir.absolutePath)

        val writeFailure = write as ToolOutcome.Failure
        val shellFailure = shell as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, writeFailure.kind)
        assertTrue(writeFailure.message.contains("EFFECT BLOCKED [write_file]"))
        assertEquals(ToolFailureKind.BLOCKED, shellFailure.kind)
        assertTrue(shellFailure.message.contains("EFFECT BLOCKED [exec_shell]"))
        assertTrue(exit is ToolOutcome.Success, "read tool should stay allowed: $exit")
    }

    @Test
    fun `dry run does not invoke the typed handler`() {
        val registry = ToolRegistry()
        var invoked = false
        registry.register(counterSpec())
        registry.registerHandler("counter") { _, _ ->
            invoked = true
            "ran"
        }

        val outcome = registry.execute(call("counter", "count" to "1"), "/tmp", dryRun = true)

        assertTrue(outcome is ToolOutcome.Success)
        assertTrue((outcome as ToolOutcome.Success).output.startsWith("DRY RUN:"))
        assertFalse(invoked)
    }

    @Test
    fun `legacy map execute maps invalid arguments to IllegalArgumentException`() {
        val registry = ToolRegistry()

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                registry.execute("write_file", mapOf("path" to "notes.txt"), "/tmp")
            }

        assertTrue(exception.message!!.contains("Invalid arguments for write_file"))
    }

    @Test
    fun `spec of an unknown tool throws ToolkitIsMissingException`() {
        val registry = ToolRegistry()

        assertThrows(ToolkitIsMissingException::class.java) {
            registry.spec("nope")
        }
    }
}
