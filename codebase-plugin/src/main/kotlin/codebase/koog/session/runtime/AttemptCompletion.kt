package codebase.koog.session.runtime

/**
 * Outcome of completing a session attempt.
 */
public sealed interface AttemptCompletion {
    /** The current attempt completed naturally; [followUps] are the drained queued follow-ups. */
    public data class Completed(
        public val followUps: List<String>,
    ) : AttemptCompletion

    /** The attempt is no longer current; nothing was drained and the current run is untouched. */
    public data object StaleAttempt : AttemptCompletion
}
