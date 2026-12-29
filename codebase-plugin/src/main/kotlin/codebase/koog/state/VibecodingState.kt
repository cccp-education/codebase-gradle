package codebase.koog.state

import contracts.agent.Plan
import contracts.context.CompositeContext

/**
 * État mutable du vibecoding agent.
 * Data class pure — extraite de codebase.koog dans N0 pour partage N1→N2 sans violation DAG.
 */
public data class VibecodingState(
    val intention: String,
    val workspaceRoot: String,
    val dryRun: Boolean = false,
    val maxActions: Int = 10,
    val sessionTimeoutSeconds: Int = 300,
    val sessionStartTimeMs: Long = System.currentTimeMillis(),
    val iteration: Int = 0,
    val planJson: String = "",
    val plan: Plan? = null,
    val classification: String = "",
    val lastToolResult: String = "",
    val error: String? = null,
    val finished: Boolean = false,
    val executedTasks: List<String> = emptyList(),
    val currentTaskDescription: String = "",
    /** V-6 Feedback Loop: compteur de retry pour erreurs récupérables */
    val retryCount: Int = 0,
    /** V-6 Feedback Loop: nombre maximum de retry avant abandon */
    val maxRetries: Int = 3,
    /** X-4 RollbackStrategy: STOP_ON_ERROR | REVERT_AND_CONTINUE | MARK_SKIPPED | FALLBACK_HUMAN */
    val rollbackStrategy: String = "STOP_ON_ERROR",
    /** Z-5 Autofocus: niveau de zoom courant (BIG_PICTURE | ARCHITECTURE | MODULE | IMPLEMENTATION) */
    val focusLevel: String? = null,
    /** Z-5 Autofocus: contexte composite brut (RAG/EAGER/Graphify/Docs) — transient, non persisté */
    val compositeContext: CompositeContext? = null,
    /** Z-5 Autofocus: contexte zoomé filtré par niveau — transient, non persisté */
    val zoomedContext: CompositeContext? = null,
) {
    val isFinal: Boolean get() = finished || iteration >= maxActions

    public fun nextIteration(): VibecodingState = copy(iteration = iteration + 1)

    public fun withPlan(
        planJson: String,
        plan: Plan?,
        classification: String,
    ): VibecodingState = copy(planJson = planJson, plan = plan, classification = classification)

    public fun finish(): VibecodingState = copy(finished = true)

    /** V-6: avec retryCount, l'erreur est récupérable (ne force pas finished) */
    public fun withRecoverableError(error: String): VibecodingState = copy(error = error, retryCount = retryCount + 1, finished = false)

    /** Erreur fatale: termine la session */
    public fun withError(error: String): VibecodingState = copy(error = error, finished = true)

    /** V-6: clear l'erreur après un retry réussi */
    public fun clearError(): VibecodingState = copy(error = null)

    /** V-6: incrémente le compteur de retry sans erreur (comptabilité) */
    public fun incrementRetry(): VibecodingState = copy(retryCount = retryCount + 1)
}
