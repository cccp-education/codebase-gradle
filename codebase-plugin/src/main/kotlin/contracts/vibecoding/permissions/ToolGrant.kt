package contracts.vibecoding.permissions

import contracts.vibecoding.registry.ToolEffect

/**
 * Grant de permissions figé à la création de l'hôte (CB-AK-6).
 *
 * Immutable : les collections sont copiées défensivement à la construction.
 * `observeEvents` est porté par le grant ; le câblage de l'observateur est
 * hors scope de cette US.
 */
public class ToolGrant(
    allowAll: Boolean = false,
    allowedTools: Map<String, Set<ToolEffect>> = emptyMap(),
    interceptTools: Set<String> = emptySet(),
    observeEvents: Boolean = false,
) {
    public val allowAll: Boolean = allowAll
    public val allowedTools: Map<String, Set<ToolEffect>> = allowedTools.mapValues { (_, effects) -> effects.toSet() }.toMap()
    public val interceptTools: Set<String> = interceptTools.toSet()
    public val observeEvents: Boolean = observeEvents

    public fun allows(
        toolName: String,
        effect: ToolEffect,
    ): Boolean = allowAll || allowedTools[toolName]?.contains(effect) == true

    public fun allowsIntercept(toolName: String): Boolean = allowAll || toolName in interceptTools

    public companion object {
        private val READ_ONLY_TOOL_NAMES: Set<String> = setOf("read_file", "list_directory", "exit")

        public fun all(): ToolGrant = ToolGrant(allowAll = true)

        public fun readOnly(): ToolGrant = ToolGrant(allowedTools = READ_ONLY_TOOL_NAMES.associateWith { setOf(ToolEffect.READ) })

        public fun of(
            allowedTools: Map<String, Set<ToolEffect>>,
            interceptTools: Set<String> = emptySet(),
            observeEvents: Boolean = false,
        ): ToolGrant =
            ToolGrant(
                allowedTools = allowedTools,
                interceptTools = interceptTools,
                observeEvents = observeEvents,
            )
    }
}
