package codebase.rag

import codebase.store.CodeIndexStore

/**
 * GBL-034 — compatibility facade over [CodeIndexStore] (R2DBC).
 *
 * The historical class was a JDBC store. It is kept (same constructor and
 * method names) so existing callers migrate without a flag day, but it no
 * longer touches `java.sql`: every operation delegates to the R2DBC store.
 * New code should depend on [CodeIndexStore] directly; US-5 renames/removes
 * this facade once the call sites are migrated.
 *
 * The URL may keep its historical `scheme://host:port/database` shape (the
 * scheme itself is irrelevant): only the authority and database are read.
 */
class VectorStore(
    url: String,
    user: String,
    password: String,
) {
    private val delegate: CodeIndexStore

    init {
        val (host, port, database) = parse(url)
        delegate = CodeIndexStore(host = host, port = port, database = database, username = user, password = password)
    }

    fun initSchema() = delegate.initSchema()

    fun ensureSchema() = delegate.initSchema()

    /** Destructive reset, test-only. */
    fun clean() = delegate.clean()

    fun insertDocument(
        fileName: String,
        filePath: String,
        fileSize: Long,
        chunks: List<String>,
        packageName: String? = null,
        className: String? = null,
        repoName: String? = null,
    ): Long = delegate.insertDocumentBlocking(fileName, filePath, fileSize, chunks, packageName, className, repoName)

    fun updateEmbedding(
        chunkId: Long,
        vectorStr: String,
    ) = delegate.updateEmbeddingBlocking(chunkId, vectorStr)

    fun fetchAllChunks(): List<Pair<Long, String>> = delegate.fetchAllChunksBlocking()

    fun querySimilar(
        queryVectorStr: String,
        topK: Int = 5,
        fileExtension: String? = null,
    ): List<QueryResult> =
        delegate
            .querySimilarBlocking(queryVectorStr, topK, fileExtension)
            .map { QueryResult(chunkId = it.chunkId, text = it.text, similarity = it.similarity) }

    fun countDocuments(): Int = delegate.countDocuments()

    fun countChunks(): Int = delegate.countChunks()

    fun hasOrphanChunks(): Boolean = delegate.hasOrphanChunks()

    fun allEmbeddingsNonNull(): Boolean = delegate.allEmbeddingsNonNull()

    fun allEmbeddingsDimension(expectedDim: Int): Boolean = delegate.allEmbeddingsDimension(expectedDim)

    fun findByPackage(packageName: String): List<DocRecord> =
        delegate
            .findByPackageBlocking(packageName)
            .map {
                DocRecord(
                    id = it.id,
                    fileName = it.fileName,
                    filePath = it.filePath,
                    fileSize = it.fileSize,
                    packageName = it.packageName,
                    className = it.className,
                    repoName = it.repoName,
                )
            }

    private companion object {
        fun parse(url: String): Triple<String, Int, String> {
            val authorityAndPath = url.substringAfter("://", url)
            val authority = authorityAndPath.substringBefore('/')
            val database = authorityAndPath.substringAfter('/', "codebase_rag").substringBefore('?')
            val host = authority.substringBefore(':').ifBlank { "localhost" }
            val port = authority.substringAfter(':', "5432").toIntOrNull() ?: 5432
            return Triple(host, port, database.ifBlank { "codebase_rag" })
        }
    }
}

data class DocRecord(
    val id: Long,
    val fileName: String,
    val filePath: String,
    val fileSize: Long,
    val packageName: String? = null,
    val className: String? = null,
    val repoName: String? = null,
)

data class QueryResult(
    val chunkId: Long,
    val text: String,
    val similarity: Double,
)
