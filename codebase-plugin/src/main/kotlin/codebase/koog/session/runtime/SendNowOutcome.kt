package codebase.koog.session.runtime

/**
 * Outcome of a send-now request.
 */
public sealed interface SendNowOutcome {
    /** Confirmation was not given; the current state is unchanged. */
    public data object ConfirmationRequired : SendNowOutcome

    /** A new attempt was started, invalidating the previous one. */
    public data class Started(
        public val attemptId: AttemptId,
    ) : SendNowOutcome
}
