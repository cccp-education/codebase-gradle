package codebase.koog

import contracts.vibecoding.permissions.TaskToolPermissions
import contracts.vibecoding.permissions.ToolGrant
import contracts.vibecoding.registry.ToolEffect
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TaskToolPermissionsTest {
    @Test
    fun `default grant allows read tools and denies write and process tools`() {
        val grant = TaskToolPermissions.grant(allowWrite = false, allowShell = false)

        assertTrue(grant.allows("read_file", ToolEffect.READ))
        assertTrue(grant.allows("list_directory", ToolEffect.READ))
        assertTrue(grant.allows("exit", ToolEffect.READ))
        assertTrue(grant.allows("list_tasks", ToolEffect.READ))

        assertFalse(grant.allows("write_file", ToolEffect.WRITE))
        assertFalse(grant.allows("edit_file", ToolEffect.WRITE))
        assertFalse(grant.allows("exec_shell", ToolEffect.PROCESS))
        assertFalse(grant.allows("exec_gradle", ToolEffect.PROCESS))
        assertFalse(grant.allows("gradle_build", ToolEffect.PROCESS))
    }

    @Test
    fun `allowWrite opens write tools but keeps shell tools denied`() {
        val grant = TaskToolPermissions.grant(allowWrite = true, allowShell = false)

        assertTrue(grant.allows("write_file", ToolEffect.WRITE))
        assertTrue(grant.allows("edit_file", ToolEffect.WRITE))
        assertFalse(grant.allows("exec_shell", ToolEffect.PROCESS))
        assertFalse(grant.allows("exec_gradle", ToolEffect.PROCESS))
        assertFalse(grant.allows("gradle_build", ToolEffect.PROCESS))
    }

    @Test
    fun `allowShell opens shell tools and gradle prefix but keeps writes denied`() {
        val grant = TaskToolPermissions.grant(allowWrite = false, allowShell = true)

        assertTrue(grant.allows("exec_shell", ToolEffect.PROCESS))
        assertTrue(grant.allows("exec_gradle", ToolEffect.PROCESS))
        assertTrue(grant.allows("gradle_build", ToolEffect.PROCESS))
        assertTrue(grant.allows("gradle_test", ToolEffect.PROCESS))
        assertFalse(grant.allows("write_file", ToolEffect.WRITE))
        assertFalse(grant.allows("edit_file", ToolEffect.WRITE))
        assertTrue(grant.allows("read_file", ToolEffect.READ))
    }

    @Test
    fun `allowWrite and allowShell combined grant all declared tools`() {
        val grant = TaskToolPermissions.grant(allowWrite = true, allowShell = true)

        assertTrue(grant.allows("write_file", ToolEffect.WRITE))
        assertTrue(grant.allows("edit_file", ToolEffect.WRITE))
        assertTrue(grant.allows("exec_shell", ToolEffect.PROCESS))
        assertTrue(grant.allows("exec_gradle", ToolEffect.PROCESS))
        assertTrue(grant.allows("gradle_compileKotlin", ToolEffect.PROCESS))
        assertFalse(grant.allows("unknown_tool", ToolEffect.READ))
    }

    @Test
    fun `task grant uses allowed tool names as intercept tools`() {
        val grant = TaskToolPermissions.grant(allowWrite = true, allowShell = true)

        assertTrue(grant.allowsIntercept("read_file"))
        assertTrue(grant.allowsIntercept("write_file"))
        assertTrue(grant.allowsIntercept("exec_shell"))
        assertFalse(grant.allowsIntercept("gradle_build"))
        assertFalse(grant.observeEvents)
    }

    @Test
    fun `allowedPrefixes matches prefix and effect and denies non matching effect`() {
        val grant =
            ToolGrant.of(
                allowedTools = emptyMap(),
                allowedPrefixes = mapOf("gradle_" to setOf(ToolEffect.PROCESS)),
            )

        assertTrue(grant.allows("gradle_build", ToolEffect.PROCESS))
        assertFalse(grant.allows("gradle_build", ToolEffect.READ))
        assertFalse(grant.allows("gradle_build", ToolEffect.WRITE))
        assertFalse(grant.allows("exec_gradle", ToolEffect.PROCESS))
    }

    @Test
    fun `factory of defensively copies allowed tools intercept tools and prefixes`() {
        val allowedTools = mutableMapOf<String, MutableSet<ToolEffect>>("read_file" to mutableSetOf(ToolEffect.READ))
        val interceptTools = mutableSetOf("read_file")
        val allowedPrefixes = mutableMapOf<String, MutableSet<ToolEffect>>("gradle_" to mutableSetOf(ToolEffect.PROCESS))

        val grant =
            ToolGrant.of(
                allowedTools = allowedTools,
                interceptTools = interceptTools,
                observeEvents = true,
                allowedPrefixes = allowedPrefixes,
            )

        allowedTools["write_file"] = mutableSetOf(ToolEffect.WRITE)
        allowedTools.getValue("read_file").add(ToolEffect.WRITE)
        allowedPrefixes["exec_"] = mutableSetOf(ToolEffect.PROCESS)
        allowedPrefixes.getValue("gradle_").add(ToolEffect.READ)
        interceptTools.add("write_file")

        assertFalse(grant.allows("write_file", ToolEffect.WRITE))
        assertFalse(grant.allows("read_file", ToolEffect.WRITE))
        assertFalse(grant.allows("exec_shell", ToolEffect.PROCESS))
        assertFalse(grant.allows("gradle_build", ToolEffect.READ))
        assertFalse(grant.allowsIntercept("write_file"))
        assertTrue(grant.allows("gradle_build", ToolEffect.PROCESS))
        assertTrue(grant.observeEvents)
    }

    @Test
    fun `constructor defensively copies allowed prefixes`() {
        val prefixes = mutableMapOf<String, MutableSet<ToolEffect>>("gradle_" to mutableSetOf(ToolEffect.PROCESS))
        val grant = ToolGrant(allowedPrefixes = prefixes)

        prefixes["exec_"] = mutableSetOf(ToolEffect.PROCESS)
        prefixes.getValue("gradle_").add(ToolEffect.WRITE)

        assertTrue(grant.allows("gradle_build", ToolEffect.PROCESS))
        assertFalse(grant.allows("gradle_build", ToolEffect.WRITE))
        assertFalse(grant.allows("exec_shell", ToolEffect.PROCESS))
    }
}
