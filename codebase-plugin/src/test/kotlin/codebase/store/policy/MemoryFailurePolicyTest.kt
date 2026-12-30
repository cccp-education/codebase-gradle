package codebase.store.policy

import kotlinx.coroutines.runBlocking
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MemoryFailurePolicyTest {
    @Test
    fun `fail fast rethrows the first error and stops processing`() {
        val attempted: MutableList<Int> = mutableListOf()
        val error =
            assertFailsWith<IllegalStateException> {
                runBlocking {
                    BatchOperationRunner.run(
                        items = listOf("a", "b", "c"),
                        policy = MemoryFailurePolicy.FAIL_FAST,
                        idOf = { it },
                    ) { index, item ->
                        attempted.add(index)
                        if (index == 1) throw IllegalStateException("$item failed")
                        item
                    }
                }
            }
        assertEquals("b failed", error.message)
        assertEquals(listOf(0, 1), attempted)
    }

    @Test
    fun `log and continue processes every item and counts successes and failures`() {
        val result =
            runBlocking {
                BatchOperationRunner.run(
                    items = listOf("a", "b", "c"),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                    idOf = { it },
                ) { index, item ->
                    if (index == 1) throw IllegalStateException("$item failed")
                    item
                }
            }
        assertEquals(listOf("a", "c"), result.items)
        assertEquals(MemoryFailurePolicy.LOG_AND_CONTINUE, result.report.policy)
        assertEquals(2, result.report.succeeded)
        assertEquals(1, result.report.failed)
        assertEquals(0, result.report.skipped)
        assertTrue(result.report.hasFailures())
        assertEquals(1, result.report.errors.size)
        assertEquals(
            1,
            result.report.errors
                .first()
                .index,
        )
        assertEquals(
            "b",
            result.report.errors
                .first()
                .id,
        )
        assertEquals(
            "b failed",
            result.report.errors
                .first()
                .message,
        )
    }

    @Test
    fun `log and continue bounds error entries while keeping exact failed count`() {
        val result =
            runBlocking {
                BatchOperationRunner.run(
                    items = listOf("a", "b", "c", "d"),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                    maxErrors = 2,
                ) { _, item ->
                    throw IllegalStateException("$item failed")
                }
            }
        assertEquals(0, result.report.succeeded)
        assertEquals(4, result.report.failed)
        assertEquals(2, result.report.errors.size)
        assertTrue(result.items.isEmpty())
    }

    @Test
    fun `skipped items are counted separately from failures`() {
        val result =
            runBlocking {
                BatchOperationRunner.run(
                    items = listOf("ok", " ", "bad"),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                ) { _, item ->
                    when (item) {
                        " " -> null
                        "bad" -> throw IllegalStateException("boom")
                        else -> item
                    }
                }
            }
        assertEquals(listOf("ok"), result.items)
        assertEquals(1, result.report.succeeded)
        assertEquals(1, result.report.failed)
        assertEquals(1, result.report.skipped)
    }

    @Test
    fun `empty batch returns an empty report`() {
        val result =
            runBlocking {
                BatchOperationRunner.run(
                    items = emptyList<String>(),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                ) { _, item -> item }
            }
        assertTrue(result.items.isEmpty())
        assertEquals(MemoryFailurePolicy.LOG_AND_CONTINUE, result.report.policy)
        assertEquals(0, result.report.succeeded)
        assertEquals(0, result.report.failed)
        assertEquals(0, result.report.skipped)
        assertTrue(result.report.errors.isEmpty())
        assertFalse(result.report.hasFailures())
    }

    @Test
    fun `error message is truncated to the maximum length`() {
        val longMessage = "x".repeat(MemoryOperationError.MAX_MESSAGE_LENGTH + 100)
        val entry = MemoryOperationError.of(index = 3, id = "chunk-3", message = longMessage)
        assertEquals(MemoryOperationError.MAX_MESSAGE_LENGTH, entry.message.length)
        assertTrue(entry.message.endsWith("..."))
        assertEquals(3, entry.index)
        assertEquals("chunk-3", entry.id)
    }

    @Test
    fun `error without throwable message falls back to the exception class name`() {
        val entry = MemoryOperationError.of(index = 0, id = "chunk-0", error = IllegalStateException())
        assertEquals("IllegalStateException", entry.message)
    }

    @Test
    fun `accumulator tracks counters and report has failures`() {
        val accumulator = MemoryOperationAccumulator(policy = MemoryFailurePolicy.LOG_AND_CONTINUE)
        assertFalse(accumulator.hasFailures())
        accumulator.recordSuccess()
        accumulator.recordSkipped()
        accumulator.recordFailure(index = 1, id = "chunk-1", message = "boom")
        val report = accumulator.report()
        assertTrue(accumulator.hasFailures())
        assertTrue(report.hasFailures())
        assertEquals(1, report.succeeded)
        assertEquals(1, report.failed)
        assertEquals(1, report.skipped)
        assertEquals(1, report.errors.size)
        assertEquals(1, accumulator.errorsSnapshot.size)
    }

    @Test
    fun `default error list cap is fifty entries`() {
        val accumulator = MemoryOperationAccumulator(policy = MemoryFailurePolicy.LOG_AND_CONTINUE)
        repeat(55) { index ->
            accumulator.recordFailure(index = index, message = "error-$index")
        }
        val report = accumulator.report()
        assertEquals(55, report.failed)
        assertEquals(MemoryOperationReport.MAX_ERRORS, report.errors.size)
    }

    @Test
    fun `cancellation is rethrown even in log and continue mode`() {
        assertFailsWith<CancellationException> {
            runBlocking {
                BatchOperationRunner.run(
                    items = listOf("a", "b"),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                ) { _, _ ->
                    throw CancellationException("cancelled")
                }
            }
        }
    }

    @Test
    fun `default policy is fail fast`() {
        assertFailsWith<IllegalStateException> {
            runBlocking {
                BatchOperationRunner.run(items = listOf("a", "b")) { _, item ->
                    throw IllegalStateException("$item failed")
                }
            }
        }
    }

    @Test
    fun `empty report carries the requested policy`() {
        val report = MemoryOperationReport.empty(MemoryFailurePolicy.FAIL_FAST)
        assertEquals(MemoryFailurePolicy.FAIL_FAST, report.policy)
        assertEquals(0, report.succeeded)
        assertEquals(0, report.failed)
        assertEquals(0, report.skipped)
        assertFalse(report.hasFailures())
    }
}
