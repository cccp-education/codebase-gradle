package codebase.koog.session.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionJournalTest {
    @Test
    fun `committed entries get monotonic one-based sequences`() {
        val journal = SessionJournal(SessionLogWriter { })

        journal.append(SessionLogKind.ATTEMPT_STARTED, "start")
        journal.append(SessionLogKind.USER_PROMPT, "hello")
        journal.append(SessionLogKind.ASSISTANT_MESSAGE, "world")

        assertEquals(listOf(1L, 2L, 3L), journal.entries().map { it.seq })
        assertEquals(3, journal.size())
        assertEquals(3L, journal.lastSeq())
    }

    @Test
    fun `writer is called before the observer`() {
        val events = mutableListOf<String>()
        val writer = SessionLogWriter { entry -> events.add("writer:${entry.seq}") }
        val observer = SessionLogObserver { entry -> events.add("observer:${entry.seq}") }
        val journal = SessionJournal(writer, observer)

        journal.append(SessionLogKind.USER_PROMPT, "hello", estimatedTokens = 5)

        assertEquals(listOf("writer:1", "observer:1"), events)
    }

    @Test
    fun `writer failure commits nothing and does not notify the observer`() {
        val observerCalls = mutableListOf<Long>()
        val writer =
            SessionLogWriter { entry ->
                if (entry.content == "boom") {
                    throw IllegalStateException("disk unavailable")
                }
            }
        val observer = SessionLogObserver { entry -> observerCalls.add(entry.seq) }
        val journal = SessionJournal(writer, observer)
        journal.append(SessionLogKind.USER_PROMPT, "ok")

        assertThrows(IllegalStateException::class.java) {
            journal.append(SessionLogKind.ASSISTANT_MESSAGE, "boom")
        }

        assertEquals(1, journal.size())
        assertEquals(1L, journal.lastSeq())
        assertEquals(listOf(1L), journal.entries().map { it.seq })
        assertEquals(listOf(1L), observerCalls)
        val retried = journal.append(SessionLogKind.ASSISTANT_MESSAGE, "retry")
        assertEquals(2L, retried.seq)
    }

    @Test
    fun `observer failure does not roll back the committed entry and later appends still work`() {
        val writer = SessionLogWriter { }
        val observer =
            SessionLogObserver { entry ->
                if (entry.seq == 1L) {
                    throw RuntimeException("observer exploded")
                }
            }
        val journal = SessionJournal(writer, observer)

        val first = journal.append(SessionLogKind.USER_PROMPT, "first")
        val second = journal.append(SessionLogKind.ASSISTANT_MESSAGE, "second")

        assertEquals(1L, first.seq)
        assertEquals(2L, second.seq)
        assertEquals(2, journal.size())
        assertEquals(listOf(1L, 2L), journal.entries().map { it.seq })
    }

    @Test
    fun `entries returns a defensive snapshot`() {
        val journal = SessionJournal(SessionLogWriter { })
        journal.append(SessionLogKind.USER_PROMPT, "first")

        val snapshot = journal.entries()
        journal.append(SessionLogKind.USER_PROMPT, "second")

        assertEquals(1, snapshot.size)
        assertEquals(2, journal.entries().size)
    }

    @Test
    fun `append preserves kind attempt content and estimated tokens`() {
        val journal = SessionJournal(SessionLogWriter { })
        val attempt = AttemptId("attempt-1")

        val entry =
            journal.append(
                kind = SessionLogKind.TOOL_RESULT,
                content = "result body",
                attemptId = attempt,
                estimatedTokens = 42,
            )

        assertEquals(1L, entry.seq)
        assertEquals(SessionLogKind.TOOL_RESULT, entry.kind)
        assertEquals(attempt, entry.attemptId)
        assertEquals("result body", entry.content)
        assertEquals(42, entry.estimatedTokens)
        assertTrue(journal.entries().contains(entry))
    }
}
