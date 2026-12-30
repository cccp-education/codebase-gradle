package contracts.vibecoding.permissions

import contracts.vibecoding.registry.ToolEffect

/**
 * Grant de permissions figé à la création de l'hôte (CB-AK-6, câblage CB-AKW-1).
 *
 * Immutable : les collections sont copiées défensivement à la construction.
 * `allows(toolName, effect)` autorise un appel si `allowAll` est vrai, si le nom
 * exact figure dans [allowedTools] avec cet effet, ou si le nom commence par un
 * préfixe de [allowedPrefixes] portant cet effet (ex. `gradle_` en `PROCESS`).
 * `observeEvents` est porté par le grant ; le câblage de l'observateur est hors
 * scope de cette US.
 */
public class ToolGrant(
    allowAll: Boolean = false,
    allowedTools: Map<String, Set<ToolEffect>> = emptyMap(),
    interceptTools: Set<String> = emptySet(),
    observeEvents: Boolean = false,
    allowedPrefixes: Map<String, Set<ToolEffect>> = emptyMap(),
) {
    public val allowAll: Boolean = allowAll
    public val allowedTools: Map<String, Set<ToolEffect>> = allowedTools.mapValues { (_, effects) -> effects.toSet() }.toMap()
    public val interceptTools: Set<String> = interceptTools.toSet()
    public val observeEvents: Boolean = observeEvents
    public val allowedPrefixes: Map<String, Set<ToolEffect>> =
        allowedPrefixes.mapValues { (_, effects) -> effects.toSet() }.toMap()

    public fun allows(
        toolName: String,
        effect: ToolEffect,
    ): Boolean =
        allowAll ||
            allowedTools[toolName]?.contains(effect) == true ||
            allowedPrefixes.any { (prefix, effects) -> toolName.startsWith(prefix) && effect in effects }

    public fun allowsIntercept(toolName: String): Boolean = allowAll || toolName in interceptTools

    public companion object {
        private val READ_ONLY_TOOL_NAMES: Set<String> = setOf("read_file", "list_directory", "exit")

        public fun all(): ToolGrant = ToolGrant(allowAll = true)

        public fun readOnly(): ToolGrant = ToolGrant(allowedTools = READ_ONLY_TOOL_NAMES.associateWith { setOf(ToolEffect.READ) })

        public fun of(
            allowedTools: Map<String, Set<ToolEffect>>,
            interceptTools: Set<String> = emptySet(),
            observeEvents: Boolean = false,
            allowedPrefixes: Map<String, Set<ToolEffect>> = emptyMap(),
        ): ToolGrant =
            ToolGrant(
                allowedTools = allowedTools,
                interceptTools = interceptTools,
                observeEvents = observeEvents,
                allowedPrefixes = allowedPrefixes,
            )
    }
}
