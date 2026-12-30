package contracts.vibecoding.permissions

import contracts.vibecoding.registry.ToolEffect

/**
 * Fabrique le grant de permissions des tâches agentiques Gradle (CB-AKW-1).
 *
 * Politique par défaut : lecture seule. Les outils de lecture (`read_file`,
 * `list_directory`, `exit`, `list_tasks`) sont toujours autorisés en `READ`.
 * `allowWrite` ouvre `write_file`/`edit_file` en `WRITE` ; `allowShell` ouvre
 * `exec_shell`/`exec_gradle` en `PROCESS` et le préfixe `gradle_` en `PROCESS`
 * (outils dynamiques découverts par tâche). Les noms autorisés servent aussi
 * de `interceptTools` : les hooks pré/post ne s'appliquent donc qu'aux noms
 * explicitement listés, jamais aux outils `gradle_*` couverts par le préfixe.
 * `observeEvents` reste désactivé.
 */
public object TaskToolPermissions {
    private val ALWAYS_ALLOWED_READ_TOOLS: Set<String> = setOf("read_file", "list_directory", "exit", "list_tasks")
    private val WRITE_TOOLS: Set<String> = setOf("write_file", "edit_file")
    private val SHELL_TOOLS: Set<String> = setOf("exec_shell", "exec_gradle")
    private const val GRADLE_TOOL_PREFIX: String = "gradle_"

    public fun grant(
        allowWrite: Boolean,
        allowShell: Boolean,
    ): ToolGrant {
        val allowedTools: MutableMap<String, Set<ToolEffect>> = linkedMapOf()
        for (toolName in ALWAYS_ALLOWED_READ_TOOLS) {
            allowedTools[toolName] = setOf(ToolEffect.READ)
        }
        if (allowWrite) {
            for (toolName in WRITE_TOOLS) {
                allowedTools[toolName] = setOf(ToolEffect.WRITE)
            }
        }
        val allowedPrefixes: Map<String, Set<ToolEffect>> =
            if (allowShell) {
                for (toolName in SHELL_TOOLS) {
                    allowedTools[toolName] = setOf(ToolEffect.PROCESS)
                }
                mapOf(GRADLE_TOOL_PREFIX to setOf(ToolEffect.PROCESS))
            } else {
                emptyMap()
            }
        return ToolGrant.of(
            allowedTools = allowedTools,
            interceptTools = allowedTools.keys.toSet(),
            observeEvents = false,
            allowedPrefixes = allowedPrefixes,
        )
    }
}
