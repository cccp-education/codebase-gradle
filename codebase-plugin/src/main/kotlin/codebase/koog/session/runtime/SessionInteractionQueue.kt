package codebase.koog.session.runtime

import java.util.UUID

/**
 * Thread-safe session interaction queue with attempt semantics.
 *
 * Queued follow-ups are consumed only when the current attempt naturally completes.
 * Steering messages are a distinct channel consumed at the next safe turn boundary.
 * A stale attempt identifier can never stop, complete or otherwise affect the
 * current attempt.
 */
public class SessionInteractionQueue {
    private val lock: Any = Any()
    private var current: AttemptId? = null
    private val queued: MutableList<String> = mutableListOf()
    private val steering: MutableList<String> = mutableListOf()

    public fun startAttempt(prompt: String): AttemptId =
        synchronized(lock) {
            nextAttemptId().also { id -> current = id }
        }

    public fun stop(attemptId: AttemptId): Boolean =
        synchronized(lock) {
            if (current == attemptId) {
                current = null
                true
            } else {
                false
            }
        }

    public fun completeAttempt(attemptId: AttemptId): AttemptCompletion =
        synchronized(lock) {
            if (current != attemptId) {
                AttemptCompletion.StaleAttempt
            } else {
                val followUps = queued.toList()
                queued.clear()
                current = null
                AttemptCompletion.Completed(followUps)
            }
        }

    public fun enqueue(prompt: String): Int =
        synchronized(lock) {
            queued.add(prompt)
            queued.size
        }

    public fun steer(prompt: String): Int =
        synchronized(lock) {
            steering.add(prompt)
            steering.size
        }

    public fun takeSteering(): List<String> =
        synchronized(lock) {
            val taken = steering.toList()
            steering.clear()
            taken
        }

    public fun queuedFollowUps(): List<String> =
        synchronized(lock) {
            queued.toList()
        }

    public fun pendingSteering(): List<String> =
        synchronized(lock) {
            steering.toList()
        }

    public fun sendNow(
        prompt: String,
        confirmed: Boolean,
    ): SendNowOutcome =
        synchronized(lock) {
            if (!confirmed) {
                SendNowOutcome.ConfirmationRequired
            } else {
                val id = nextAttemptId()
                current = id
                SendNowOutcome.Started(id)
            }
        }

    public fun currentAttempt(): AttemptId? =
        synchronized(lock) {
            current
        }

    public fun isCurrent(attemptId: AttemptId): Boolean =
        synchronized(lock) {
            current == attemptId
        }

    private fun nextAttemptId(): AttemptId = AttemptId(UUID.randomUUID().toString())
}
