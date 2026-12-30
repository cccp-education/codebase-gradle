package codebase.store

import arrow.core.Either
import arrow.fx.coroutines.resourceScope
import codebase.store.policy.BatchOperationRunner
import codebase.store.policy.MemoryBatchResult
import codebase.store.policy.MemoryFailurePolicy
import codebase.store.policy.MemoryOperationReport
import dev.langchain4j.data.segment.TextSegment
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration
import io.r2dbc.postgresql.PostgresqlConnectionFactory
import io.r2dbc.spi.Connection
import io.r2dbc.spi.ConnectionFactory
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux

// LANGCHAIN4J-COMPLEMENT: in-JVM ONNX MiniLM embeddings (Koog has no in-JVM ONNX, D2; store R2DBC justified GBL-034)

/**
 * Public contract for semantic search over the codex document corpus.
 *
 * Verbatim migration of `codex.store.CodexVectorStore` into `codebase.store`
 * as `RagVectorStore` (EPIC CDX-RAG-1, Brooklyn → Queens, N2 → N1). The
 * store belongs to the N1 socle — codebase is the canonical home of the
 * RAG infrastructure, codex delegates to it (RAG-3).
 *
 * Decoupled from Gradle tasks — usable by the N3 engine and any JVM
 * consumer. Manages its own ONNX embedding model and R2DBC pgvector
 * connection. Tables `codex_documents` / `codex_chunks` stay unchanged
 * (backward compat total, zéro re-vectorisation — Loi de l'Économie d'Encre).
 *
 * @property host PostgreSQL host (default: "localhost")
 * @property port PostgreSQL port (default: 5432)
 * @property database database name (default: "codex")
 * @property username PostgreSQL username (default: "codex")
 * @property password PostgreSQL password (default: "codex")
 */
public open class RagVectorStore(
    private val host: String = "localhost",
    private val port: Int = 5432,
    private val database: String = "codex",
    private val username: String = "codex",
    private val password: String = "codex",
) {
    private val log = LoggerFactory.getLogger(RagVectorStore::class.java)

    private val model: AllMiniLmL6V2EmbeddingModel by lazy { AllMiniLmL6V2EmbeddingModel() }

    /**
     * Synchronous wrapper for [search]. Runs the coroutine-based search
     * in a [runBlocking] scope.
     *
     * @param query the search query text
     * @param topK number of results to return (default: 10)
     * @return list of [RetrieveResult] ordered by similarity descending
     */
    public open fun searchBlocking(
        query: String,
        topK: Int = 10,
    ): List<RetrieveResult> = runBlocking { search(query, topK) }

    /**
     * Performs a semantic search against pgvector using cosine similarity.
     *
     * @param query the search query text
     * @param topK number of results to return (default: 10)
     * @return list of [RetrieveResult] ordered by similarity descending
     */
    public open suspend fun search(
        query: String,
        topK: Int = 10,
    ): List<RetrieveResult> {
        val embedding = computeEmbedding(query)
        return searchSimilar(embedding, topK)
    }

    /**
     * Ingests chunks with doubt metadata (EPIC OCR-QUALITY US-4).
     *
     * Groups chunks by [DocumentChunk.sourceDocument], inserts the
     * document row (with `avg_confidence` derived from its chunks), then
     * each chunk row carrying its [DoubtMetadata] — using the additive
     * [StoreStatements.doubtSchema] / [StoreStatements.provenanceSchema] DDL
     * and [StoreStatements.insertChunkWithDoubt] template. The embedding
     * pipeline and the `RETURNING id` flow stay identical to the existing
     * ingestion (CB-PAGE-PROVENANCE US-1 : `pages` ride bind 8).
     *
     * @param chunks the chunks to ingest (with per-chunk doubt metadata)
     * @param batchLogger optional progress logger (defaults to no-op)
     * @return the number of documents ingested
     */
    public open suspend fun ingestWithDoubt(
        chunks: List<DoubtfulChunk>,
        batchLogger: (String) -> Unit = {},
    ): Int =
        withConnection { conn ->
            (
                StoreStatements.initSchema() +
                    StoreStatements.doubtSchema() +
                    StoreStatements.provenanceSchema()
            ).forEach { conn.createStatement(it).execute().awaitFirst() }

            var docCount = 0
            for ((source, docChunks) in chunks.groupBy { it.chunk.sourceDocument }) {
                val avgConfidence =
                    docChunks
                        .map { it.doubt.confidence }
                        .average()
                        .takeIf { !it.isNaN() } ?: DoubtMetadata.MAX_CONFIDENCE
                val docId =
                    conn
                        .createStatement(StoreStatements.insertDocument())
                        .bind(0, source)
                        .bind(1, docChunks.size)
                        .bind(2, docChunks.first().chunk.license)
                        .execute()
                        .awaitFirst()
                        .map { r, _ -> r.get("id", Long::class.java)!! }
                        .awaitFirst()

                for ((localIndex, entry) in docChunks.withIndex()) {
                    val chunkId =
                        conn
                            .createStatement(StoreStatements.insertChunkWithDoubt())
                            .bind(0, docId)
                            .bind(1, localIndex)
                            .bind(2, entry.chunk.content)
                            .bind(3, entry.chunk.sectionPath)
                            .bind(4, entry.chunk.headingLevel)
                            .bind(5, entry.doubt.confidence)
                            .bind(6, entry.doubt.doubtful)
                            .bind(7, entry.chunk.pages.joinToString(","))
                            .execute()
                            .awaitFirst()
                            .map { r, _ -> r.get("id", Long::class.java)!! }
                            .awaitFirst()

                    val vec = computeEmbedding(entry.chunk.content)
                    conn
                        .createStatement(StoreStatements.updateEmbedding(vec, chunkId))
                        .execute()
                        .awaitFirst()
                }
                docCount++
                batchLogger("$source (${docChunks.size} chunks, avg_confidence=${"%.2f".format(avgConfidence)})")
            }
            docCount
        }

    /**
     * Policy-aware ingestion (EPIC CB-STATE-POLICY, additive).
     *
     * Same document/chunk persistence as [ingestWithDoubt], but driven by an
     * explicit [MemoryFailurePolicy]: [MemoryFailurePolicy.FAIL_FAST] keeps
     * the historical exception semantics (first error propagates);
     * [MemoryFailurePolicy.LOG_AND_CONTINUE] continues with the remaining
     * chunks and returns an explicit [MemoryBatchResult] report. Blank chunk
     * contents are voluntarily skipped (`skipped`, distinct from `failed`).
     * Partial writes are possible in `LOG_AND_CONTINUE` mode (no transaction
     * in v1) and made visible by the report. No DDL change, no
     * re-vectorization.
     *
     * @param chunks the chunks to ingest
     * @param policy failure policy (default [MemoryFailurePolicy.FAIL_FAST])
     * @param batchLogger optional per-document progress logger
     * @return successfully ingested chunk ids paired with the report
     */
    public open suspend fun ingestWithPolicy(
        chunks: List<DoubtfulChunk>,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
        batchLogger: (String) -> Unit = {},
    ): MemoryBatchResult<Long> {
        if (chunks.isEmpty()) return MemoryBatchResult(emptyList(), MemoryOperationReport.empty(policy))
        return withConnection { conn ->
            (
                StoreStatements.initSchema() +
                    StoreStatements.doubtSchema() +
                    StoreStatements.provenanceSchema()
            ).forEach { conn.createStatement(it).execute().awaitFirst() }

            val nonBlankBySource =
                chunks
                    .filter { !it.chunk.content.isBlank() }
                    .groupBy { it.chunk.sourceDocument }
            val docIds: MutableMap<String, Long> = mutableMapOf()
            val docFailures: MutableMap<String, Exception> = mutableMapOf()
            val sourceIndices: MutableMap<String, Int> = mutableMapOf()

            val batchResult =
                BatchOperationRunner.run(
                    items = chunks,
                    policy = policy,
                    idOf = { it.chunk.id },
                ) { _, entry ->
                    if (entry.chunk.content.isBlank()) return@run null
                    val source = entry.chunk.sourceDocument
                    val docId =
                        docIds[source] ?: docFailures[source]?.let { throw it } ?: run {
                            try {
                                val docChunks = nonBlankBySource[source] ?: listOf(entry)
                                val avgConfidence =
                                    docChunks
                                        .map { it.doubt.confidence }
                                        .average()
                                        .takeIf { !it.isNaN() } ?: DoubtMetadata.MAX_CONFIDENCE
                                val insertedDocId =
                                    conn
                                        .createStatement(StoreStatements.insertDocument())
                                        .bind(0, source)
                                        .bind(1, docChunks.size)
                                        .bind(2, docChunks.first().chunk.license)
                                        .execute()
                                        .awaitFirst()
                                        .map { r, _ -> r.get("id", Long::class.java)!! }
                                        .awaitFirst()
                                batchLogger("$source (${docChunks.size} chunks, avg_confidence=${"%.2f".format(avgConfidence)})")
                                docIds[source] = insertedDocId
                                insertedDocId
                            } catch (error: Exception) {
                                docFailures[source] = error
                                throw error
                            }
                        }
                    val localIndex = sourceIndices.getOrDefault(source, 0)
                    sourceIndices[source] = localIndex + 1
                    val chunkId =
                        conn
                            .createStatement(StoreStatements.insertChunkWithDoubt())
                            .bind(0, docId)
                            .bind(1, localIndex)
                            .bind(2, entry.chunk.content)
                            .bind(3, entry.chunk.sectionPath)
                            .bind(4, entry.chunk.headingLevel)
                            .bind(5, entry.doubt.confidence)
                            .bind(6, entry.doubt.doubtful)
                            .bind(7, entry.chunk.pages.joinToString(","))
                            .execute()
                            .awaitFirst()
                            .map { r, _ -> r.get("id", Long::class.java)!! }
                            .awaitFirst()

                    val vec = computeEmbedding(entry.chunk.content)
                    conn
                        .createStatement(StoreStatements.updateEmbedding(vec, chunkId))
                        .execute()
                        .awaitFirst()
                    chunkId
                }
            if (batchResult.report.hasFailures()) {
                log.warn(
                    "[rag] ingest policy={} succeeded={} failed={} skipped={} errors={}",
                    batchResult.report.policy,
                    batchResult.report.succeeded,
                    batchResult.report.failed,
                    batchResult.report.skipped,
                    batchResult.report.errors.size,
                )
            }
            batchResult
        }
    }

    /**
     * Synchronous wrapper for [searchWithDoubt] — semantic search that
     * exposes the doubt metadata of each chunk (EPIC OCR-QUALITY US-4).
     *
     * @param query the search query text
     * @param topK number of results to return (default: 10)
     * @return list of [RetrieveResult] ordered by similarity descending,
     *         each carrying its `confidence` / `doubtful` metadata
     */
    public open fun searchWithDoubtBlocking(
        query: String,
        topK: Int = 10,
    ): List<RetrieveResult> = runBlocking { searchWithDoubt(query, topK) }

    /**
     * Semantic search exposing doubt metadata — same cosine similarity
     * ranking as [search], but the SELECT also reads the additive doubt
     * columns so the augmented context can weight or exclude shaky
     * passages.
     */
    public open suspend fun searchWithDoubt(
        query: String,
        topK: Int = 10,
    ): List<RetrieveResult> {
        val embedding = computeEmbedding(query)
        return searchSimilarWithDoubt(embedding, topK)
    }

    /**
     * Policy-aware single search (EPIC CB-STATE-POLICY, additive).
     *
     * In [MemoryFailurePolicy.FAIL_FAST] the historical exception semantics
     * are preserved; in [MemoryFailurePolicy.LOG_AND_CONTINUE] a failing
     * query returns an empty result list with an explicit failing report.
     */
    public open suspend fun searchWithPolicy(
        query: String,
        topK: Int = 10,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<RetrieveResult> = searchBatchWithPolicy(listOf(query), topK, policy)

    /**
     * Policy-aware batch search (EPIC CB-STATE-POLICY, additive) — granularity
     * is the query: a failing query is counted `failed` and the remaining
     * queries continue in `LOG_AND_CONTINUE` mode.
     */
    public open suspend fun searchBatchWithPolicy(
        queries: List<String>,
        topK: Int = 10,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<RetrieveResult> = searchBatchInternal(queries = queries, policy = policy) { query -> search(query, topK) }

    /** Synchronous wrapper for [searchWithPolicy]. */
    public open fun searchWithPolicyBlocking(
        query: String,
        topK: Int = 10,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<RetrieveResult> = runBlocking { searchWithPolicy(query, topK, policy) }

    /**
     * Policy-aware single doubt search (EPIC CB-STATE-POLICY, additive) —
     * mirrors [searchWithDoubt] under [policy].
     */
    public open suspend fun searchWithDoubtWithPolicy(
        query: String,
        topK: Int = 10,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<RetrieveResult> = searchWithDoubtBatchWithPolicy(listOf(query), topK, policy)

    /**
     * Policy-aware doubt batch search (EPIC CB-STATE-POLICY, additive) — same
     * query granularity as [searchBatchWithPolicy] with doubt metadata.
     */
    public open suspend fun searchWithDoubtBatchWithPolicy(
        queries: List<String>,
        topK: Int = 10,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<RetrieveResult> = searchBatchInternal(queries = queries, policy = policy) { query -> searchWithDoubt(query, topK) }

    private suspend fun searchBatchInternal(
        queries: List<String>,
        policy: MemoryFailurePolicy,
        searchOne: suspend (String) -> List<RetrieveResult>,
    ): MemoryBatchResult<RetrieveResult> {
        if (queries.isEmpty()) return MemoryBatchResult(emptyList(), MemoryOperationReport.empty(policy))
        val perQuery =
            BatchOperationRunner.run(
                items = queries,
                policy = policy,
            ) { _, query -> searchOne(query) }
        if (perQuery.report.hasFailures()) {
            log.warn(
                "[rag] search policy={} succeeded={} failed={} skipped={} errors={}",
                perQuery.report.policy,
                perQuery.report.succeeded,
                perQuery.report.failed,
                perQuery.report.skipped,
                perQuery.report.errors.size,
            )
        }
        return MemoryBatchResult(items = perQuery.items.flatten(), report = perQuery.report)
    }

    private fun buildConnectionFactory(): ConnectionFactory {
        val config =
            PostgresqlConnectionConfiguration
                .builder()
                .host(host)
                .port(port)
                .database(database)
                .username(username)
                .password(password)
                .build()
        return PostgresqlConnectionFactory(config)
    }

    /**
     * XF-FP2-5: scoped R2DBC connection. The release runs on success, failure
     * and cancellation (Arrow finalizers are `NonCancellable`); a failing
     * `close()` is captured and logged instead of being silently swallowed by
     * the historical `try/finally`.
     */
    private suspend fun <A> withConnection(block: suspend (Connection) -> A): A =
        resourceScope {
            val connection =
                install({ buildConnectionFactory().create().awaitFirst() }) { conn, _ ->
                    Either.catch { conn.close().awaitFirst() }.onLeft { log.warn("[rag] close failed", it) }
                }
            block(connection)
        }

    private fun computeEmbedding(text: String): String {
        val embedding = model.embed(TextSegment.from(text)).content()
        return embedding.vector().joinToString(",", "[", "]")
    }

    private suspend fun searchSimilar(
        vectorStr: String,
        k: Int,
    ): List<RetrieveResult> =
        withConnection { conn ->
            val sql =
                """
                SELECT
                    sub.chunk_id,
                    sub.chunk_index,
                    sub.chunk_text,
                    sub.section_path,
                    sub.heading_level,
                    sub.source_document,
                    sub.pages,
                    1.0 - sub.distance AS similarity
                FROM (
                    SELECT
                        c.id AS chunk_id,
                        c.chunk_index,
                        c.chunk_text,
                        c.section_path,
                        c.heading_level,
                        d.source_document,
                        c.pages,
                        c.embedding <=> ${'$'}1::vector AS distance
                    FROM codex_chunks c
                    JOIN codex_documents d ON c.document_id = d.id
                    WHERE c.embedding IS NOT NULL
                ) sub
                ORDER BY sub.distance ASC
                LIMIT ${'$'}2
                """.trimIndent()

            val result =
                conn
                    .createStatement(sql)
                    .bind(0, vectorStr)
                    .bind(1, k)
                    .execute()
                    .awaitFirst()

            Flux
                .from(
                    result.map { row, _ ->
                        @Suppress("UNCHECKED_CAST")
                        RetrieveResult(
                            chunkId = row.get("chunk_id", Long::class.java)!!,
                            chunkIndex = (row.get("chunk_index") as Number).toInt(),
                            chunkText = row.get("chunk_text", String::class.java)!!,
                            sectionPath = row.get("section_path", String::class.java)!!,
                            headingLevel = (row.get("heading_level") as Number).toInt(),
                            sourceDocument = row.get("source_document", String::class.java)!!,
                            similarity = row.get("similarity", Double::class.java)!!,
                            pages =
                                row
                                    .get("pages", String::class.java)
                                    ?.split(",")
                                    ?.mapNotNull { it.toIntOrNull() }
                                    ?: emptyList(),
                        )
                    },
                ).collectList()
                .awaitFirst()
        }

    /**
     * Semantic search with doubt columns — mirrors [searchSimilar] but
     * also reads the additive `confidence` / `doubtful` columns added by
     * [StoreStatements.doubtSchema] (EPIC OCR-QUALITY US-4).
     */
    private suspend fun searchSimilarWithDoubt(
        vectorStr: String,
        k: Int,
    ): List<RetrieveResult> =
        withConnection { conn ->
            val sql =
                """
                SELECT
                    sub.chunk_id,
                    sub.chunk_index,
                    sub.chunk_text,
                    sub.section_path,
                    sub.heading_level,
                    sub.source_document,
                    sub.confidence,
                    sub.doubtful,
                    sub.pages,
                    1.0 - sub.distance AS similarity
                FROM (
                    SELECT
                        c.id AS chunk_id,
                        c.chunk_index,
                        c.chunk_text,
                        c.section_path,
                        c.heading_level,
                        d.source_document,
                        c.confidence,
                        c.doubtful,
                        c.pages,
                        c.embedding <=> ${'$'}1::vector AS distance
                    FROM codex_chunks c
                    JOIN codex_documents d ON c.document_id = d.id
                    WHERE c.embedding IS NOT NULL
                ) sub
                ORDER BY sub.distance ASC
                LIMIT ${'$'}2
                """.trimIndent()

            val result =
                conn
                    .createStatement(sql)
                    .bind(0, vectorStr)
                    .bind(1, k)
                    .execute()
                    .awaitFirst()

            Flux
                .from(
                    result.map { row, _ ->
                        @Suppress("UNCHECKED_CAST")
                        RetrieveResult(
                            chunkId = row.get("chunk_id", Long::class.java)!!,
                            chunkIndex = (row.get("chunk_index") as Number).toInt(),
                            chunkText = row.get("chunk_text", String::class.java)!!,
                            sectionPath = row.get("section_path", String::class.java)!!,
                            headingLevel = (row.get("heading_level") as Number).toInt(),
                            sourceDocument = row.get("source_document", String::class.java)!!,
                            similarity = row.get("similarity", Double::class.java)!!,
                            confidence =
                                row.get("confidence", Double::class.java)
                                    ?: DoubtMetadata.MAX_CONFIDENCE,
                            doubtful = row.get("doubtful", Boolean::class.java) ?: false,
                            pages =
                                row
                                    .get("pages", String::class.java)
                                    ?.split(",")
                                    ?.mapNotNull { it.toIntOrNull() }
                                    ?: emptyList(),
                        )
                    },
                ).collectList()
                .awaitFirst()
        }
}
