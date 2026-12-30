package codebase.koog.session.runtime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CompactionPlannerTest {
    private fun entry(
        seq: Long,
        tokens: Int,
    ): SessionLogEntry = SessionLogEntry(seq = seq, kind = SessionLogKind.USER_PROMPT, content = "entry-$seq", estimatedTokens = tokens)

    private fun entries(vararg tokens: Int): List<SessionLogEntry> = tokens.mapIndexed { index, value -> entry(index.toLong() + 1L, value) }

    @Test
    fun `keeps newest entries up to keep recent tokens and summarizes older ones`() {
        val plan = CompactionPlanner.plan(entries(100, 100, 100, 100), contextWindowTokens = 600, reserveTokens = 50, keepRecentTokens = 200)

        assertEquals(listOf(3L, 4L), plan.kept.map { it.seq })
        assertEquals(listOf(1L, 2L), plan.summarized.map { it.seq })
        assertEquals(200, plan.keptTokens)
        assertTrue(plan.fits)
    }

    @Test
    fun `always keeps at least the newest entry when keep recent tokens is positive`() {
        val plan = CompactionPlanner.plan(entries(100, 100, 100), contextWindowTokens = 500, reserveTokens = 0, keepRecentTokens = 1)

        assertEquals(listOf(3L), plan.kept.map { it.seq })
        assertEquals(listOf(1L, 2L), plan.summarized.map { it.seq })
        assertEquals(100, plan.keptTokens)
    }

    @Test
    fun `keep recent tokens of zero summarizes every entry`() {
        val plan = CompactionPlanner.plan(entries(10, 20, 30), contextWindowTokens = 100, reserveTokens = 0, keepRecentTokens = 0)

        assertTrue(plan.kept.isEmpty())
        assertEquals(listOf(1L, 2L, 3L), plan.summarized.map { it.seq })
        assertEquals(0, plan.keptTokens)
        assertTrue(plan.fits)
    }

    @Test
    fun `fits depends on kept tokens against context window minus reserve`() {
        val fits = CompactionPlanner.plan(entries(100, 100, 100), contextWindowTokens = 300, reserveTokens = 100, keepRecentTokens = 200)
        val doesNotFit = CompactionPlanner.plan(entries(100, 100, 100), contextWindowTokens = 300, reserveTokens = 120, keepRecentTokens = 150)

        assertEquals(200, fits.keptTokens)
        assertTrue(fits.fits)
        assertEquals(200, doesNotFit.keptTokens)
        assertFalse(doesNotFit.fits)
    }

    @Test
    fun `invalid budget arguments throw illegal argument exception`() {
        val journal = entries(10)

        assertThrows(IllegalArgumentException::class.java) {
            CompactionPlanner.plan(journal, contextWindowTokens = 0, reserveTokens = 0, keepRecentTokens = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CompactionPlanner.plan(journal, contextWindowTokens = 100, reserveTokens = -1, keepRecentTokens = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CompactionPlanner.plan(journal, contextWindowTokens = 100, reserveTokens = 0, keepRecentTokens = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CompactionPlanner.plan(journal, contextWindowTokens = 100, reserveTokens = 60, keepRecentTokens = 50)
        }
    }

    @Test
    fun `summarized and kept lists preserve original relative order`() {
        val plan = CompactionPlanner.plan(entries(50, 50, 50, 50, 50), contextWindowTokens = 500, reserveTokens = 0, keepRecentTokens = 120)

        assertEquals(listOf(1L, 2L), plan.summarized.map { it.seq })
        assertEquals(listOf(3L, 4L, 5L), plan.kept.map { it.seq })
    }

    @Test
    fun `empty journal produces an empty fitting plan`() {
        val plan = CompactionPlanner.plan(emptyList(), contextWindowTokens = 100, reserveTokens = 10, keepRecentTokens = 50)

        assertTrue(plan.summarized.isEmpty())
        assertTrue(plan.kept.isEmpty())
        assertEquals(0, plan.keptTokens)
        assertTrue(plan.fits)
    }
}
