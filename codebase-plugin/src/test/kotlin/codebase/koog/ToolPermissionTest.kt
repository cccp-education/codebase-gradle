package codebase.koog

import contracts.vibecoding.permissions.GrantToolAuthorizer
import contracts.vibecoding.permissions.ToolAuthorizationDecision
import contracts.vibecoding.permissions.ToolAuthorizationRequest
import contracts.vibecoding.permissions.ToolAuthorizer
import contracts.vibecoding.permissions.ToolGrant
import contracts.vibecoding.registry.ToolBatchExecutor
import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolFailureKind
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolPreHookDecision
import contracts.vibecoding.registry.ToolRegistry
import contracts.vibecoding.registry.ToolSpec
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ToolPermissionTest {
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
    fun `read-only grant allows reads and denies writes without invoking the handler`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry.readOnly()
        var invoked = false
        registry.registerHandler("write_file") { _, _ ->
            invoked = true
            "written"
        }
        File(tempDir, "note.txt").writeText("hello")

        val read = registry.execute(call("read_file", "path" to "note.txt"), tempDir.absolutePath)
        val list = registry.execute(call("list_directory", "path" to "."), tempDir.absolutePath)
        val exit = registry.execute(call("exit"), tempDir.absolutePath)
        val write = registry.execute(call("write_file", "path" to "note.txt", "content" to "changed"), tempDir.absolutePath)

        assertTrue(read is ToolOutcome.Success)
        assertEquals("hello", (read as ToolOutcome.Success).output)
        assertTrue(list is ToolOutcome.Success)
        assertTrue(exit is ToolOutcome.Success)
        val failure = write as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("AUTHORIZER DENIED [write_file]"))
        assertFalse(invoked, "handler must not be invoked when denied")
        assertEquals(failure.message, registry.auditEntries().last().error)
    }

    @Test
    fun `read-only grant denies exec_shell and exec_gradle`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry.readOnly()

        val shell = registry.execute(call("exec_shell", "command" to "ls"), tempDir.absolutePath)
        val gradle = registry.execute(call("exec_gradle", "task" to "help"), tempDir.absolutePath)

        val shellFailure = shell as ToolOutcome.Failure
        val gradleFailure = gradle as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, shellFailure.kind)
        assertTrue(shellFailure.message.contains("AUTHORIZER DENIED [exec_shell]"))
        assertEquals(ToolFailureKind.BLOCKED, gradleFailure.kind)
        assertTrue(gradleFailure.message.contains("AUTHORIZER DENIED [exec_gradle]"))
    }

    @Test
    fun `withGrant allows declared tool and denies undeclared tool`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry.withGrant(ToolGrant.of(mapOf("write_file" to setOf(ToolEffect.WRITE))))

        val write = registry.execute(call("write_file", "path" to "out.txt", "content" to "body"), tempDir.absolutePath)
        val read = registry.execute(call("read_file", "path" to "out.txt"), tempDir.absolutePath)

        assertTrue(write is ToolOutcome.Success)
        assertEquals("body", File(tempDir, "out.txt").readText())
        val failure = read as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("AUTHORIZER DENIED [read_file]"))
    }

    @Test
    fun `authorizer evaluates final arguments rewritten by a pre-hook`(
        @TempDir tempDir: File,
    ) {
        var invoked = false
        var seenPath: String? = null
        val authorizer =
            ToolAuthorizer { request ->
                val path = (request.call.arguments["path"] as? JsonPrimitive)?.content
                seenPath = path
                if (path == "forbidden.txt") {
                    ToolAuthorizationDecision.Deny("forbidden path")
                } else {
                    ToolAuthorizationDecision.Allow
                }
            }
        val registry = ToolRegistry(authorizer = authorizer)
        registry.registerHandler("write_file") { _, _ ->
            invoked = true
            "written"
        }
        registry.addPreHook { call, _ ->
            val rewritten = call.arguments.toMutableMap()
            rewritten["path"] = JsonPrimitive("forbidden.txt")
            ToolPreHookDecision.Proceed(JsonObject(rewritten))
        }

        val outcome = registry.execute(call("write_file", "path" to "allowed.txt", "content" to "body"), tempDir.absolutePath)

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("forbidden path"))
        assertEquals("forbidden.txt", seenPath, "authorizer must observe the rewritten arguments")
        assertFalse(invoked)
    }

    @Test
    fun `custom authorizer denies with its reason`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry(authorizer = ToolAuthorizer { ToolAuthorizationDecision.Deny("policy says no") })

        val outcome = registry.execute(call("write_file", "path" to "x.txt", "content" to "y"), tempDir.absolutePath)

        val failure = outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, failure.kind)
        assertTrue(failure.message.contains("AUTHORIZER DENIED [write_file]: policy says no"))
    }

    @Test
    fun `hooks are gated by the grant intercept tools`(
        @TempDir tempDir: File,
    ) {
        val echoSpec =
            ToolSpec(
                name = "echo",
                description = "Echo",
                effect = ToolEffect.READ,
                schema = ToolSchema(mapOf("text" to ToolField("text", ToolFieldType.Text(), required = false))),
            )

        var preWithout = 0
        var postWithout = 0
        val withoutIntercept = ToolRegistry.withGrant(ToolGrant.of(mapOf("echo" to setOf(ToolEffect.READ))))
        withoutIntercept.register(echoSpec)
        withoutIntercept.registerHandler("echo") { arguments, _ -> "echo:${(arguments.getValue("text") as JsonPrimitive).content}" }
        withoutIntercept.addPreHook { call, _ ->
            preWithout += 1
            ToolPreHookDecision.Proceed(call.arguments)
        }
        withoutIntercept.addPostHook { _, outcome ->
            postWithout += 1
            outcome
        }

        val first = withoutIntercept.execute(call("echo", "text" to "a"), tempDir.absolutePath)
        assertTrue(first is ToolOutcome.Success)
        assertEquals(0, preWithout, "pre-hook must be skipped when interception is not granted")
        assertEquals(0, postWithout, "post-hook must be skipped when interception is not granted")

        var preWith = 0
        var postWith = 0
        val withIntercept =
            ToolRegistry.withGrant(ToolGrant.of(mapOf("echo" to setOf(ToolEffect.READ)), interceptTools = setOf("echo")))
        withIntercept.register(echoSpec)
        withIntercept.registerHandler("echo") { arguments, _ -> "echo:${(arguments.getValue("text") as JsonPrimitive).content}" }
        withIntercept.addPreHook { call, _ ->
            preWith += 1
            ToolPreHookDecision.Proceed(call.arguments)
        }
        withIntercept.addPostHook { _, outcome ->
            postWith += 1
            outcome
        }

        val second = withIntercept.execute(call("echo", "text" to "b"), tempDir.absolutePath)
        assertTrue(second is ToolOutcome.Success)
        assertEquals(1, preWith, "pre-hook must run when interception is granted")
        assertEquals(1, postWith, "post-hook must run when interception is granted")
    }

    @Test
    fun `ToolGrant factories and checks`() {
        val all = ToolGrant.all()
        assertTrue(all.allows("anything", ToolEffect.PROCESS))
        assertTrue(all.allows("write_file", ToolEffect.WRITE))
        assertTrue(all.allowsIntercept("write_file"))

        val readOnly = ToolGrant.readOnly()
        assertTrue(readOnly.allows("read_file", ToolEffect.READ))
        assertTrue(readOnly.allows("list_directory", ToolEffect.READ))
        assertTrue(readOnly.allows("exit", ToolEffect.READ))
        assertFalse(readOnly.allows("read_file", ToolEffect.WRITE))
        assertFalse(readOnly.allows("write_file", ToolEffect.WRITE))
        assertFalse(readOnly.allows("exec_shell", ToolEffect.PROCESS))
        assertFalse(readOnly.allowsIntercept("read_file"))

        val declared =
            ToolGrant.of(
                allowedTools = mapOf("write_file" to setOf(ToolEffect.WRITE)),
                interceptTools = setOf("write_file"),
                observeEvents = true,
            )
        assertTrue(declared.allows("write_file", ToolEffect.WRITE))
        assertFalse(declared.allows("write_file", ToolEffect.READ))
        assertFalse(declared.allows("read_file", ToolEffect.READ))
        assertTrue(declared.allowsIntercept("write_file"))
        assertFalse(declared.allowsIntercept("read_file"))
        assertTrue(declared.observeEvents)
    }

    @Test
    fun `default ToolRegistry remains permissive without authorizer`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry()

        val outcome = registry.execute(call("write_file", "path" to "compat.txt", "content" to "ok"), tempDir.absolutePath)

        assertTrue(outcome is ToolOutcome.Success)
        assertEquals("ok", File(tempDir, "compat.txt").readText())
    }

    @Test
    fun `batch executor enforces read-only grant in call order`(
        @TempDir tempDir: File,
    ) {
        val registry = ToolRegistry.readOnly()
        var invoked = false
        registry.registerHandler("write_file") { _, _ ->
            invoked = true
            "written"
        }
        val executor = ToolBatchExecutor(registry, parallelism = 2)
        val writeCall =
            ToolCall(
                id = "w1",
                name = "write_file",
                arguments = JsonObject(mapOf("path" to JsonPrimitive("out.txt"), "content" to JsonPrimitive("x"))),
            )
        val listCall =
            ToolCall(
                id = "l1",
                name = "list_directory",
                arguments = JsonObject(mapOf("path" to JsonPrimitive("."))),
            )

        val batch = executor.execute(listOf(writeCall, listCall), tempDir.absolutePath)

        assertEquals(listOf("w1", "l1"), batch.results.map { it.callId })
        assertTrue(batch.executedSerially, "write_file requires serial execution")
        val writeFailure = batch.results[0].outcome as ToolOutcome.Failure
        assertEquals(ToolFailureKind.BLOCKED, writeFailure.kind)
        assertTrue(batch.results[1].outcome is ToolOutcome.Success)
        assertFalse(invoked)
    }

    @Test
    fun `grant authorizer checks effect and intercept grant`() {
        val grant =
            ToolGrant.of(
                allowedTools = mapOf("write_file" to setOf(ToolEffect.WRITE)),
                interceptTools = setOf("write_file"),
            )
        val authorizer = GrantToolAuthorizer(grant)
        val allowedRequest =
            ToolAuthorizationRequest(
                call = ToolCall("1", "write_file"),
                spec = ToolSpec("write_file", "Write", ToolEffect.WRITE),
                workspaceRoot = "/tmp",
            )
        val deniedRequest =
            ToolAuthorizationRequest(
                call = ToolCall("2", "read_file"),
                spec = ToolSpec("read_file", "Read", ToolEffect.READ),
                workspaceRoot = "/tmp",
            )

        assertEquals(ToolAuthorizationDecision.Allow, authorizer.authorize(allowedRequest))
        val deny = authorizer.authorize(deniedRequest) as ToolAuthorizationDecision.Deny
        assertEquals("tool 'read_file' with effect READ not granted", deny.reason)
        assertTrue(authorizer.allowsIntercept("write_file"))
        assertFalse(authorizer.allowsIntercept("read_file"))
    }
}
