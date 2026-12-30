package contracts.vibecoding.registry

import contracts.vibecoding.schema.ToolSchema
import kotlinx.serialization.json.JsonObject

/**
 * Effet d'un outil — classification nécessaire au grant de permissions
 * (US CB-AK-6) et à la sérialisation des lots (US CB-AK-2).
 */
public enum class ToolEffect {
    READ,
    WRITE,
    PROCESS,
}

public data class ToolSpec(
    val name: String,
    val description: String,
    val effect: ToolEffect,
    val schema: ToolSchema = ToolSchema(),
    val requiresSerialExecution: Boolean = false,
    val version: String = "1",
)

public data class ToolCall(
    val id: String,
    val name: String,
    val arguments: JsonObject = JsonObject(emptyMap()),
)

public sealed interface ToolPreHookDecision {
    public data class Proceed(
        val arguments: JsonObject,
    ) : ToolPreHookDecision

    public data class Block(
        val reason: String,
    ) : ToolPreHookDecision
}

/**
 * Hook pré-exécution : peut bloquer ou réécrire les arguments. Les arguments
 * réécrits sont re-validés contre le schéma de l'outil avant exécution.
 */
public fun interface ToolPreHook {
    public fun before(
        call: ToolCall,
        spec: ToolSpec,
    ): ToolPreHookDecision
}

/**
 * Hook post-exécution : peut seulement enrichir les diagnostics d'un résultat.
 * Le statut et le message (succès/échec) restent inchangés.
 */
public fun interface ToolPostHook {
    public fun after(
        call: ToolCall,
        outcome: ToolOutcome,
    ): ToolOutcome
}

public enum class ToolFailureKind {
    UNKNOWN_TOOL,
    INVALID_ARGUMENTS,
    BLOCKED,
    NOT_FOUND,
    SECURITY,
    FAILED,
}

public sealed interface ToolOutcome {
    public val diagnostics: List<String>

    public data class Success(
        val output: String,
        override val diagnostics: List<String> = emptyList(),
    ) : ToolOutcome

    public data class Failure(
        val kind: ToolFailureKind,
        val message: String,
        override val diagnostics: List<String> = emptyList(),
    ) : ToolOutcome
}

public typealias TypedToolHandler = (arguments: JsonObject, workspaceRoot: String) -> String

public fun interface ToolEffectPolicy {
    public fun allows(effect: ToolEffect): Boolean

    public companion object {
        public val ALLOW_ALL: ToolEffectPolicy = ToolEffectPolicy { true }
        public val READ_ONLY: ToolEffectPolicy = ToolEffectPolicy { effect -> effect == ToolEffect.READ }
    }
}
