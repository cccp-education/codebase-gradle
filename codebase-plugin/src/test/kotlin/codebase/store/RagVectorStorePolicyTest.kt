package codebase.store

import codebase.rag.EmbeddingPipeline
import codebase.store.policy.MemoryFailurePolicy
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * EPIC CB-STATE-POLICY — wiring contract on [RagVectorStore] (pure, offline).
 *
 * The real R2DBC persistence path is covered by the existing testcontainers
 * suites (`@Tag("integration")`, CI-only); here we verify the additive policy
 * surface, the unchanged [RagVectorStore.ingestWithDoubt] contract and the
 * empty-batch paths that never open a connection, plus a lightweight fake
 * exercising the shared policy runner.
 */
class RagVectorStorePolicyTest {
    @Test
    fun `existing ingestWithDoubt contract is unchanged`() {
        val store = RagVectorStore()
        val method = store.javaClass.declaredMethods.firstOrNull { it.name == "ingestWithDoubt" }
        assertNotNull(method, "ingestWithDoubt should exist on RagVectorStore")
        assertEquals(Int::class.javaPrimitiveType, method.returnType)
    }

    @Test
    fun `ingestWithPolicy empty batch returns a fail fast report without a connection`() {
        val store = RagVectorStore()
        val result = runBlocking { store.ingestWithPolicy(emptyList()) }
        assertTrue(result.items.isEmpty())
        assertEquals(MemoryFailurePolicy.FAIL_FAST, result.report.policy)
        assertEquals(0, result.report.succeeded)
        assertEquals(0, result.report.failed)
        assertEquals(0, result.report.skipped)
        assertTrue(result.report.errors.isEmpty())
        assertFalse(result.report.hasFailures())
    }

    @Test
    fun `searchBatchWithPolicy empty batch returns a log and continue report without a connection`() {
        val store = RagVectorStore()
        val result =
            runBlocking {
                store.searchBatchWithPolicy(
                    queries = emptyList(),
                    policy = MemoryFailurePolicy.LOG_AND_CONTINUE,
                )
            }
        assertTrue(result.items.isEmpty())
        assertEquals(MemoryFailurePolicy.LOG_AND_CONTINUE, result.report.policy)
        assertEquals(0, result.report.succeeded)
        assertEquals(0, result.report.failed)
        assertTrue(result.report.errors.isEmpty())
    }

    @Test
    fun `searchWithDoubtWithPolicy empty batch returns an empty report without a connection`() {
        val store = RagVectorStore()
        val result =
            runBlocking {
                store.searchWithDoubtBatchWithPolicy(
                    queries = emptyList(),
                    policy = MemoryFailurePolicy.FAIL_FAST,
                )
            }
        assertTrue(result.items.isEmpty())
        assertEquals(MemoryFailurePolicy.FAIL_FAST, result.report.policy)
        assertFalse(result.report.hasFailures())
    }

    @Test
    fun `embedAllWithPolicy empty batch returns an empty report without loading the model`() {
        val pipeline = EmbeddingPipeline(CodeIndexStore())
        val result = pipeline.embedAllWithPolicy(emptyList(), MemoryFailurePolicy.LOG_AND_CONTINUE)
        assertTrue(result.items.isEmpty())
        assertEquals(MemoryFailurePolicy.LOG_AND_CONTINUE, result.report.policy)
        assertFalse(result.report.hasFailures())
    }

    @Test
    fun `policy methods are present on the public surface`() {
        val store = RagVectorStore()
        val names =
            store.javaClass.methods
                .map { it.name }
                .toSet()
        assertTrue(names.contains("ingestWithPolicy"))
        assertTrue(names.contains("searchWithPolicy"))
        assertTrue(names.contains("searchBatchWithPolicy"))
        assertTrue(names.contains("searchWithDoubtWithPolicy"))
        assertTrue(names.contains("searchWithDoubtBatchWithPolicy"))
    }

    @Test
    fun `lightweight fake ingestion continues past a failing chunk in log and continue mode`() =
        runBlocking {
            val attempted: MutableList<String> = mutableListOf()
            val fake =
                object {
                    suspend fun ingest(
                        chunks: List<DoubtfulChunk>,
                        policy: MemoryFailurePolicy,
                    ) = codebase.store.policy.BatchOperationRunner.run(
                        items = chunks,
                        policy = policy,
                        idOf = { chunk -> chunk.chunk.id },
                    ) { _, entry ->
                        attempted.add(entry.chunk.id)
                        if (entry.chunk.id == "chk-2") throw IllegalStateException("embedding failed")
                        entry.chunk.id
                    }
                }
            val chunks = listOf("chk-1", "chk-2", "chk-3").map { chunkId(chunkId = it) }

            val continued = fake.ingest(chunks, MemoryFailurePolicy.LOG_AND_CONTINUE)
            assertEquals(listOf("chk-1", "chk-3"), continued.items)
            assertEquals(2, continued.report.succeeded)
            assertEquals(1, continued.report.failed)
            assertEquals(1, continued.report.errors.size)
            assertEquals(
                "chk-2",
                continued.report.errors
                    .first()
                    .id,
            )
            assertEquals(listOf("chk-1", "chk-2", "chk-3"), attempted)

            attempted.clear()
            val failed =
                kotlin
                    .runCatching { fake.ingest(chunks, MemoryFailurePolicy.FAIL_FAST) }
                    .exceptionOrNull()
            assertNotNull(failed)
            assertEquals("embedding failed", failed.message)
            assertEquals(listOf("chk-1", "chk-2"), attempted)
        }

    private fun chunkId(chunkId: String): DoubtfulChunk =
        DoubtfulChunk(
            chunk =
                DocumentChunk(
                    id = chunkId,
                    sourceDocument = "doc",
                    sectionPath = "Section",
                    headingLevel = 1,
                    content = "content of $chunkId",
                ),
        )
}
