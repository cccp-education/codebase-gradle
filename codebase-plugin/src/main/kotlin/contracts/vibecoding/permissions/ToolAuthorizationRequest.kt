package contracts.vibecoding.permissions

import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolSpec

/**
 * Demande d'autorisation évaluée sur les arguments **finaux** de l'appel
 * (après réécriture et re-validation des hooks pré-exécution).
 */
public data class ToolAuthorizationRequest(
    val call: ToolCall,
    val spec: ToolSpec,
    val workspaceRoot: String,
)
