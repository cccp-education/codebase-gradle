package codebase.koog

import contracts.vibecoding.permissions.GrantToolAuthorizer
import contracts.vibecoding.permissions.TaskToolPermissions
import contracts.vibecoding.permissions.ToolAuthorizationDecision
import contracts.vibecoding.permissions.ToolAuthorizer
import contracts.vibecoding.permissions.ToolGrant
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class ToolRegistryWithAuthorizerTest {
    @Test
    fun `withAuthorizer returns a new instance sharing handlers and audit`(
        @TempDir tempDir: File,
    ) {
        val original = ToolRegistry()
        var invocations = 0
        original.registerHandler("write_file") { _, _, _ ->
            invocations += 1
            "written"
        }

        val authorized =
            original.withAuthorizer(GrantToolAuthorizer(TaskToolPermissions.grant(allowWrite = true, allowShell = false)))
        assertNotSame(original, authorized)

        val first =
            authorized.execute(
                "write_file",
                mapOf("path" to "first.txt", "content" to "one"),
                tempDir.absolutePath,
            )
        assertEquals("written", first)
        assertEquals(1, invocations)
        assertEquals(1, original.auditEntries().size)
        assertEquals(1, authorized.auditEntries().size)

        original.registerHandler("edit_file") { _, _, _ -> "edited" }
        val second =
            authorized.execute(
                "edit_file",
                mapOf("path" to "first.txt", "oldString" to "one", "newString" to "two"),
                tempDir.absolutePath,
            )
        assertEquals("edited", second)
        assertEquals(2, original.auditEntries().size)
    }

    @Test
    fun `withAuthorizer denies write_file without invoking the handler`(
        @TempDir tempDir: File,
    ) {
        var invoked = false
        val registry =
            ToolRegistry()
                .withAuthorizer(GrantToolAuthorizer(TaskToolPermissions.grant(allowWrite = false, allowShell = false)))
        registry.registerHandler("write_file") { _, _, _ ->
            invoked = true
            "written"
        }

        val exception =
            assertThrows(SecurityException::class.java) {
                registry.execute(
                    "write_file",
                    mapOf("path" to "note.txt", "content" to "changed"),
                    tempDir.absolutePath,
                )
            }

        assertTrue(exception.message!!.contains("AUTHORIZER DENIED [write_file]"))
        assertFalse(invoked, "handler must not be invoked when the authorizer denies")
    }

    @Test
    fun `withEnforcementHook preserves authorizer and shares handlers and audit`(
        @TempDir tempDir: File,
    ) {
        var invoked = false
        val base =
            ToolRegistry()
                .withAuthorizer(GrantToolAuthorizer(TaskToolPermissions.grant(allowWrite = false, allowShell = false)))
        base.registerHandler("write_file") { _, _, _ ->
            invoked = true
            "written"
        }

        val hooked = base.withEnforcementHook { _, _ -> null }
        assertNotSame(base, hooked)

        val exception =
            assertThrows(SecurityException::class.java) {
                hooked.execute(
                    "write_file",
                    mapOf("path" to "note.txt", "content" to "changed"),
                    tempDir.absolutePath,
                )
            }
        assertTrue(exception.message!!.contains("AUTHORIZER DENIED [write_file]"))
        assertFalse(invoked)
        assertEquals(1, base.auditEntries().size)
        assertEquals(1, hooked.auditEntries().size)

        var editInvocations = 0
        base.registerHandler("edit_file") { _, _, _ ->
            editInvocations += 1
            "edited"
        }
        val edited =
            hooked.execute(
                "edit_file",
                mapOf("path" to "note.txt", "oldString" to "a", "newString" to "b"),
                tempDir.absolutePath,
            )
        assertEquals("edited", edited)
        assertEquals(1, editInvocations)
    }

    @Test
    fun `withEnforcementHook preserves an allowing authorizer`(
        @TempDir tempDir: File,
    ) {
        val grant =
            ToolGrant.of(
                allowedTools = mapOf("write_file" to setOf(ToolEffect.WRITE)),
            )
        val base = ToolRegistry.withGrant(grant)
        base.registerHandler("write_file") { _, _, _ -> "written-through-hook" }

        val hooked = base.withEnforcementHook { _, _ -> null }

        val result =
            hooked.execute(
                "write_file",
                mapOf("path" to "out.txt", "content" to "body"),
                tempDir.absolutePath,
            )
        assertEquals("written-through-hook", result)
    }

    @Test
    fun `enforcement hook runs before authorizer when both would block`(
        @TempDir tempDir: File,
    ) {
        var authorizerCalls = 0
        val authorizer =
            ToolAuthorizer { _ ->
                authorizerCalls += 1
                ToolAuthorizationDecision.Deny("authorizer reason")
            }
        val registry =
            ToolRegistry(authorizer = authorizer).withEnforcementHook { _, _ ->
                "governance reason"
            }

        val exception =
            assertThrows(SecurityException::class.java) {
                registry.execute(
                    "exec_shell",
                    mapOf("command" to "git push origin main"),
                    tempDir.absolutePath,
                )
            }

        assertTrue(exception.message!!.contains("ENFORCEMENT BLOCKED [exec_shell]: governance reason"))
        assertEquals(0, authorizerCalls, "authorizer must not run when the enforcement hook blocks")
    }
}
