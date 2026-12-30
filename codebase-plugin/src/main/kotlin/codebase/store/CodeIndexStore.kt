package codebase.store

import arrow.core.Either
import arrow.fx.coroutines.resourceScope
import codebase.store.policy.BatchOperationRunner
import codebase.store.policy.MemoryBatchResult
import codebase.store.policy.MemoryFailurePolicy
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration
import io.r2dbc.postgresql.PostgresqlConnectionFactory
import io.r2dbc.spi.Connection
import io.r2dbc.spi.ConnectionFactory
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import reactor.core.publisher.Flux

/**
 * GBL-034 — R2DBC implementation of the **code-index** store (workspace source
 * code). It replaces the legacy JDBC `codebase.rag.VectorStore` while keeping
 * the same tables (`documents` / `chunks`) and semantics (package/class/repo
 * metadata). It is distinct from [RagVectorStore], which owns the document
 * corpus (`codex_documents` / `codex_chunks`).
 *
 * The suspend API is the primary contract; the `*Blocking` wrappers keep the
 * Gradle task boundary explicit (`runBlocking` never leaks into the domain).
 * PostgreSQL access is R2DBC-only (pilot decision 2026-12-19).
 */
public open class CodeIndexStore(
    private val host: String = "localhost",
    private val port: Int = 5432,
    private val database: String = "codebase_rag",
    private val username: String = "codebase",
    private val password: String = "codebase",
) {
    private val log = LoggerFactory.getLogger(CodeIndexStore::class.java)

    public fun initSchema(): Unit = runBlocking { ensureSchema() }

    public fun clean(): Unit = runBlocking { reset() }

    public suspend fun ensureSchema() {
        withConnection { conn ->
            CodeIndexStatements.schema().forEach { conn.createStatement(it).execute().awaitFirst() }
        }
    }

    public suspend fun reset() {
        withConnection { conn ->
            CodeIndexStatements.clean().forEach { conn.createStatement(it).execute().awaitFirst() }
        }
    }

    public fun insertDocumentBlocking(
        fileName: String,
        filePath: String,
        fileSize: Long,
        chunks: List<String>,
        packageName: String? = null,
        className: String? = null,
        repoName: String? = null,
    ): Long =
        runBlocking {
            insertDocument(fileName, filePath, fileSize, chunks, packageName, className, repoName)
        }

    public open suspend fun insertDocument(
        fileName: String,
        filePath: String,
        fileSize: Long,
        chunks: List<String>,
        packageName: String? = null,
        className: String? = null,
        repoName: String? = null,
    ): Long =
        withConnection { conn ->
            val docStatement = conn.createStatement(CodeIndexStatements.insertDocument())
            docStatement
                .bind(0, fileName)
                .bind(1, filePath)
                .bind(2, fileSize)
                .bind(3, chunks.size)
            if (packageName != null) docStatement.bind(4, packageName) else docStatement.bindNull(4, String::class.java)
            if (className != null) docStatement.bind(5, className) else docStatement.bindNull(5, String::class.java)
            if (repoName != null) docStatement.bind(6, repoName) else docStatement.bindNull(6, String::class.java)
            val docId =
                docStatement
                    .execute()
                    .awaitFirst()
                    .map { row, _ -> row.get("id", Long::class.java)!! }
                    .awaitFirst()

            chunks.forEachIndexed { index, text ->
                conn
                    .createStatement(CodeIndexStatements.insertChunk())
                    .bind(0, docId)
                    .bind(1, index)
                    .bind(2, text)
                    .bind(3, ChunkTokenizer.estimateTokenCount(text))
                    .execute()
                    .awaitFirst()
                    .map { row, _ -> row.get("id", Long::class.java)!! }
                    .awaitFirst()
            }
            docId
        }

    /**
     * Policy-aware document insertion (EPIC CB-STATE-POLICY, additive).
     *
     * Inserts the document row then processes its chunks under [policy]:
     * [MemoryFailurePolicy.FAIL_FAST] propagates the first chunk error,
     * [MemoryFailurePolicy.LOG_AND_CONTINUE] continues with the remaining
     * chunks and returns an explicit report (partial document writes are
     * possible, no schema/DDL change). Blank chunks are skipped. A failure to
     * insert the document row itself always propagates (prerequisite).
     */
    public open suspend fun insertDocumentWithPolicy(
        fileName: String,
        filePath: String,
        fileSize: Long,
        chunks: List<String>,
        packageName: String? = null,
        className: String? = null,
        repoName: String? = null,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<Long> =
        withConnection { conn ->
            val docStatement = conn.createStatement(CodeIndexStatements.insertDocument())
            docStatement
                .bind(0, fileName)
                .bind(1, filePath)
                .bind(2, fileSize)
                .bind(3, chunks.size)
            if (packageName != null) docStatement.bind(4, packageName) else docStatement.bindNull(4, String::class.java)
            if (className != null) docStatement.bind(5, className) else docStatement.bindNull(5, String::class.java)
            if (repoName != null) docStatement.bind(6, repoName) else docStatement.bindNull(6, String::class.java)
            val docId =
                docStatement
                    .execute()
                    .awaitFirst()
                    .map { row, _ -> row.get("id", Long::class.java)!! }
                    .awaitFirst()

            val batchResult =
                BatchOperationRunner.run(
                    items = chunks,
                    policy = policy,
                    idOf = { index -> null },
                ) { index, text ->
                    if (text.isBlank()) return@run null
                    conn
                        .createStatement(CodeIndexStatements.insertChunk())
                        .bind(0, docId)
                        .bind(1, index)
                        .bind(2, text)
                        .bind(3, ChunkTokenizer.estimateTokenCount(text))
                        .execute()
                        .awaitFirst()
                        .map { row, _ -> row.get("id", Long::class.java)!! }
                        .awaitFirst()
                }
            if (batchResult.report.hasFailures()) {
                log.warn(
                    "[code-index] ingest policy={} succeeded={} failed={} skipped={} errors={}",
                    batchResult.report.policy,
                    batchResult.report.succeeded,
                    batchResult.report.failed,
                    batchResult.report.skipped,
                    batchResult.report.errors.size,
                )
            }
            batchResult
        }

    public fun updateEmbeddingBlocking(
        chunkId: Long,
        vector: String,
    ): Unit = runBlocking { updateEmbedding(chunkId, vector) }

    public open suspend fun updateEmbedding(
        chunkId: Long,
        vector: String,
    ) {
        withConnection { conn ->
            conn.createStatement(CodeIndexStatements.updateEmbedding(vector, chunkId)).execute().awaitFirst()
        }
    }

    public fun fetchAllChunksBlocking(): List<Pair<Long, String>> = runBlocking { fetchAllChunks() }

    public open suspend fun fetchAllChunks(): List<Pair<Long, String>> =
        withConnection { conn ->
            val result =
                conn
                    .createStatement("SELECT id, chunk_text FROM chunks ORDER BY id")
                    .execute()
                    .awaitFirst()
            Flux
                .from(
                    result.map { row, _ ->
                        row.get("id", Long::class.java)!! to row.get("chunk_text", String::class.java)!!
                    },
                ).collectList()
                .awaitFirst()
        }

    public fun querySimilarBlocking(
        queryVector: String,
        topK: Int = 5,
        fileExtension: String? = null,
    ): List<CodeIndexMatch> = runBlocking { querySimilar(queryVector, topK, fileExtension) }

    public open suspend fun querySimilar(
        queryVector: String,
        topK: Int = 5,
        fileExtension: String? = null,
    ): List<CodeIndexMatch> =
        withConnection { conn ->
            val statement = conn.createStatement(CodeIndexStatements.querySimilar(fileExtension != null))
            statement.bind(0, queryVector)
            if (fileExtension != null) {
                statement.bind(1, "%.$fileExtension")
                statement.bind(2, topK)
            } else {
                statement.bind(1, topK)
            }
            val result = statement.execute().awaitFirst()
            Flux
                .from(
                    result.map { row, _ ->
                        @Suppress("UNCHECKED_CAST")
                        CodeIndexMatch(
                            chunkId = row.get("id", Long::class.java)!!,
                            text = "(${row.get("file_name", String::class.java)}) ${row.get("chunk_text", String::class.java)}",
                            similarity = (row.get("similarity") as Number).toDouble(),
                        )
                    },
                ).collectList()
                .awaitFirst()
        }

    public fun countDocuments(): Int = runBlocking { scalarLong(CodeIndexStatements.countDocuments()).toInt() }

    public fun countChunks(): Int = runBlocking { scalarLong(CodeIndexStatements.countChunks()).toInt() }

    public fun hasOrphanChunks(): Boolean = runBlocking { scalarLong(CodeIndexStatements.orphanChunks()) > 0 }

    public fun allEmbeddingsNonNull(): Boolean = runBlocking { scalarLong(CodeIndexStatements.nullEmbeddings()) == 0L }

    public fun allEmbeddingsDimension(expectedDim: Int): Boolean =
        runBlocking {
            withConnection { conn ->
                val result =
                    conn
                        .createStatement(CodeIndexStatements.wrongDimension())
                        .bind(0, expectedDim)
                        .execute()
                        .awaitFirst()
                Flux
                    .from(result.map { row, _ -> (row.get("n") as Number).toLong() })
                    .awaitFirst()
            } == 0L
        }

    public fun findByPackageBlocking(packageName: String): List<CodeIndexDocument> = runBlocking { findByPackage(packageName) }

    public open suspend fun findByPackage(packageName: String): List<CodeIndexDocument> =
        withConnection { conn ->
            val result =
                conn
                    .createStatement(CodeIndexStatements.findByPackage())
                    .bind(0, packageName)
                    .execute()
                    .awaitFirst()
            Flux
                .from(
                    result.map { row, _ ->
                        CodeIndexDocument(
                            id = row.get("id", Long::class.java)!!,
                            fileName = row.get("file_name", String::class.java)!!,
                            filePath = row.get("file_path", String::class.java)!!,
                            fileSize = row.get("file_size", Long::class.java)!!,
                            packageName = row.get("package_name", String::class.java),
                            className = row.get("class_name", String::class.java),
                            repoName = row.get("repo_name", String::class.java),
                        )
                    },
                ).collectList()
                .awaitFirst()
        }

    private suspend fun scalarLong(sql: String): Long =
        withConnection { conn ->
            val result = conn.createStatement(sql).execute().awaitFirst()
            Flux.from(result.map { row, _ -> (row.get("n") as Number).toLong() }).awaitFirst()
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

    private suspend fun <A> withConnection(block: suspend (Connection) -> A): A =
        resourceScope {
            val connection =
                install({ buildConnectionFactory().create().awaitFirst() }) { conn, _ ->
                    Either.catch { conn.close().awaitFirst() }.onLeft { log.warn("[code-index] close failed", it) }
                }
            block(connection)
        }

    public companion object {
        /**
         * GBL-034 — URL-based construction kept for the Gradle/CLI boundary. The
         * scheme is irrelevant (`r2dbc:` or the historical `jdbc:`): only the
         * authority and database are read. PostgreSQL is R2DBC-only; no JDBC
         * driver is involved.
         */
        public fun fromUrl(
            url: String,
            username: String,
            password: String,
        ): CodeIndexStore {
            val authorityAndPath = url.substringAfter("://", url)
            val authority = authorityAndPath.substringBefore('/')
            val database = authorityAndPath.substringAfter('/', "codebase_rag").substringBefore('?')
            val host = authority.substringBefore(':').ifBlank { "localhost" }
            val port = authority.substringAfter(':', "5432").toIntOrNull() ?: 5432
            return CodeIndexStore(
                host = host,
                port = port,
                database = database.ifBlank { "codebase_rag" },
                username = username,
                password = password,
            )
        }
    }
}

public data class CodeIndexDocument(
    val id: Long,
    val fileName: String,
    val filePath: String,
    val fileSize: Long,
    val packageName: String? = null,
    val className: String? = null,
    val repoName: String? = null,
)

public data class CodeIndexMatch(
    val chunkId: Long,
    val text: String,
    val similarity: Double,
)
