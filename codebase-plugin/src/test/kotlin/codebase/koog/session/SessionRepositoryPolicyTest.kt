package codebase.koog.session

import codebase.koog.state.VibecodingState
import codebase.store.policy.MemoryFailurePolicy
import kotlinx.coroutines.runBlocking
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * EPIC CB-STATE-POLICY — session repository policy wiring (pure, offline fake).
 */
class SessionRepositoryPolicyTest {
    private class FakeSessionRepository(
        private val failingIds: Set<String> = emptySet(),
        private val failingStates: Set<String> = emptySet(),
        private val records: Map<String, SessionRecord> = emptyMap(),
    ) : SessionRepository {
        val created: MutableList<String> = mutableListOf()

        override suspend fun getSession(id: String): SessionRecord? {
            if (id in failingIds) throw IllegalStateException("load failed for $id")
            return records[id]
        }

        override suspend fun createSession(
            state: VibecodingState,
            confidentialityLevel: String,
        ): String {
            if (state.intention in failingStates) throw IllegalStateException("save failed for ${state.intention}")
            val id = "session-${state.intention}"
            created.add(id)
            return id
        }
    }

    private fun record(id: String): SessionRecord =
        SessionRecord(
            id = id,
            parentSessionId = null,
            workspaceRoot = "/tmp/work",
            intention = "intent-$id",
            dryRun = false,
            maxActions = 10,
            classification = "",
            planJson = null,
            promptTokens = 0L,
            completionTokens = 0L,
            cost = 0.0,
            error = null,
            finished = false,
            iterationCount = 0,
            confidentialityLevel = "INTERNAL",
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )

    @Test
    fun `getSessionsWithPolicy default fail fast rethrows the first error`() {
        val repository = FakeSessionRepository(failingIds = setOf("bad"))
        assertFailsWith<IllegalStateException> {
            runBlocking { repository.getSessionsWithPolicy(listOf("ok", "bad", "ok-2")) }
        }
    }

    @Test
    fun `getSessionsWithPolicy log and continue counts failures and skips missing ids`() =
        runBlocking {
            val repository =
                FakeSessionRepository(
                    failingIds = setOf("bad"),
                    records = mapOf("ok" to record("ok")),
                )
            val result =
                repository.getSessionsWithPolicy(
                    ids = listOf("ok", "bad", "missing"),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                )
            assertEquals(listOf("ok"), result.items.map { it.id })
            assertEquals(1, result.report.succeeded)
            assertEquals(1, result.report.failed)
            assertEquals(1, result.report.skipped)
            assertTrue(result.report.hasFailures())
            assertEquals(
                "bad",
                result.report.errors
                    .first()
                    .id,
            )
        }

    @Test
    fun `createSessionsWithPolicy default fail fast propagates the first write error`() {
        val repository = FakeSessionRepository(failingStates = setOf("bad"))
        val states =
            listOf(
                VibecodingState(intention = "ok", workspaceRoot = "/tmp/work"),
                VibecodingState(intention = "bad", workspaceRoot = "/tmp/work"),
                VibecodingState(intention = "ok-2", workspaceRoot = "/tmp/work"),
            )
        assertFailsWith<IllegalStateException> {
            runBlocking { repository.createSessionsWithPolicy(states) }
        }
        assertEquals(listOf("session-ok"), repository.created)
    }

    @Test
    fun `createSessionsWithPolicy log and continue persists remaining sessions and reports`() =
        runBlocking {
            val repository = FakeSessionRepository(failingStates = setOf("bad"))
            val states =
                listOf(
                    VibecodingState(intention = "ok", workspaceRoot = "/tmp/work"),
                    VibecodingState(intention = "bad", workspaceRoot = "/tmp/work"),
                    VibecodingState(intention = "ok-2", workspaceRoot = "/tmp/work"),
                )
            val result =
                repository.createSessionsWithPolicy(
                    states = states,
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                )
            assertEquals(listOf("session-ok", "session-ok-2"), result.items)
            assertEquals(2, result.report.succeeded)
            assertEquals(1, result.report.failed)
            assertTrue(result.report.hasFailures())
            assertEquals(listOf("session-ok", "session-ok-2"), repository.created)
        }
}
