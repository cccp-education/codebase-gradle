package codebase.koog.session.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionInteractionQueueTest {
    @Test
    fun `start attempt becomes current and can be stopped`() {
        val queue = SessionInteractionQueue()

        val attempt = queue.startAttempt("initial prompt")

        assertTrue(queue.isCurrent(attempt))
        assertEquals(attempt, queue.currentAttempt())
        assertTrue(queue.stop(attempt))
        assertNull(queue.currentAttempt())
    }

    @Test
    fun `stopping the same attempt twice returns false the second time`() {
        val queue = SessionInteractionQueue()
        val attempt = queue.startAttempt("initial prompt")

        assertTrue(queue.stop(attempt))
        assertFalse(queue.stop(attempt))
    }

    @Test
    fun `a stale attempt cannot stop a newer attempt started by send now`() {
        val queue = SessionInteractionQueue()
        val stale = queue.startAttempt("old prompt")
        val started = queue.sendNow("urgent prompt", confirmed = true) as SendNowOutcome.Started

        assertFalse(queue.stop(stale))
        assertEquals(started.attemptId, queue.currentAttempt())
    }

    @Test
    fun `an unconfirmed send now changes nothing`() {
        val queue = SessionInteractionQueue()
        val attempt = queue.startAttempt("initial prompt")
        queue.enqueue("queued follow-up")
        queue.steer("steering message")

        val outcome = queue.sendNow("urgent prompt", confirmed = false)

        assertEquals(SendNowOutcome.ConfirmationRequired, outcome)
        assertEquals(attempt, queue.currentAttempt())
        assertEquals(listOf("queued follow-up"), queue.queuedFollowUps())
        assertEquals(listOf("steering message"), queue.pendingSteering())
    }

    @Test
    fun `a confirmed send now invalidates the previous attempt and starts a new one`() {
        val queue = SessionInteractionQueue()
        val previous = queue.startAttempt("initial prompt")

        val outcome = queue.sendNow("urgent prompt", confirmed = true)

        val started = outcome as SendNowOutcome.Started
        assertNotEquals(previous, started.attemptId)
        assertEquals(started.attemptId, queue.currentAttempt())
        assertFalse(queue.isCurrent(previous))
        assertFalse(queue.stop(previous))
    }

    @Test
    fun `completing the current attempt drains queued follow-ups and clears current`() {
        val queue = SessionInteractionQueue()
        val attempt = queue.startAttempt("initial prompt")
        queue.enqueue("first follow-up")
        queue.enqueue("second follow-up")

        val completion = queue.completeAttempt(attempt)

        assertEquals(
            AttemptCompletion.Completed(listOf("first follow-up", "second follow-up")),
            completion,
        )
        assertTrue(queue.queuedFollowUps().isEmpty())
        assertNull(queue.currentAttempt())
    }

    @Test
    fun `completing a stale attempt returns stale and does not drain the queue`() {
        val queue = SessionInteractionQueue()
        val stale = queue.startAttempt("old prompt")
        val current = queue.startAttempt("new prompt")
        queue.enqueue("queued follow-up")

        val completion = queue.completeAttempt(stale)

        assertEquals(AttemptCompletion.StaleAttempt, completion)
        assertEquals(current, queue.currentAttempt())
        assertEquals(listOf("queued follow-up"), queue.queuedFollowUps())
    }

    @Test
    fun `steering messages are drained only by take steering in insertion order`() {
        val queue = SessionInteractionQueue()
        queue.startAttempt("initial prompt")
        queue.steer("first steering")
        queue.steer("second steering")

        assertEquals(listOf("first steering", "second steering"), queue.pendingSteering())
        assertEquals(listOf("first steering", "second steering"), queue.takeSteering())
        assertTrue(queue.pendingSteering().isEmpty())
        assertTrue(queue.takeSteering().isEmpty())
    }

    @Test
    fun `queued follow-ups and steering are distinct channels`() {
        val queue = SessionInteractionQueue()
        queue.startAttempt("initial prompt")

        assertEquals(1, queue.enqueue("queued one"))
        assertEquals(1, queue.steer("steered one"))
        assertEquals(2, queue.enqueue("queued two"))

        assertEquals(listOf("queued one", "queued two"), queue.queuedFollowUps())
        assertEquals(listOf("steered one"), queue.pendingSteering())
        assertEquals(listOf("steered one"), queue.takeSteering())
        assertEquals(listOf("queued one", "queued two"), queue.queuedFollowUps())
    }

    @Test
    fun `stop and complete on an unknown attempt are no-ops`() {
        val queue = SessionInteractionQueue()
        val unknown = AttemptId("unknown-attempt")
        val current = queue.startAttempt("initial prompt")
        queue.enqueue("queued follow-up")

        assertFalse(queue.stop(unknown))
        assertEquals(AttemptCompletion.StaleAttempt, queue.completeAttempt(unknown))
        assertEquals(current, queue.currentAttempt())
        assertEquals(listOf("queued follow-up"), queue.queuedFollowUps())
    }

    @Test
    fun `snapshots are defensive copies`() {
        val queue = SessionInteractionQueue()
        queue.startAttempt("initial prompt")
        queue.enqueue("queued one")
        queue.steer("steered one")

        val queuedSnapshot = queue.queuedFollowUps()
        val steeringSnapshot = queue.pendingSteering()
        queue.enqueue("queued two")
        queue.steer("steered two")
        val drained = queue.takeSteering()

        assertEquals(listOf("queued one"), queuedSnapshot)
        assertEquals(listOf("steered one"), steeringSnapshot)
        assertEquals(listOf("queued one", "queued two"), queue.queuedFollowUps())
        assertEquals(listOf("steered one", "steered two"), drained)
        assertTrue(queue.pendingSteering().isEmpty())
    }

    @Test
    fun `starting a new attempt replaces the current attempt`() {
        val queue = SessionInteractionQueue()
        val first = queue.startAttempt("first prompt")

        val second = queue.startAttempt("second prompt")

        assertNotEquals(first, second)
        assertEquals(second, queue.currentAttempt())
        assertFalse(queue.stop(first))
        assertTrue(queue.stop(second))
    }
}
