package codebase.store

/**
 * GBL-034 — SQL templates of the **code-index** store (workspace source code,
 * distinct from the document corpus of [StoreStatements]).
 *
 * The tables keep their historical names (`documents` / `chunks`) so a
 * migration can reuse an existing index without re-vectorisation (Loi de
 * l'Économie d'Encre). All values are bound with R2DBC positional parameters
 * (`$1`, `$2`…), except the pgvector literals documented in
 * [updateEmbedding] (same R2DBC limitation as the corpus store).
 */
public object CodeIndexStatements {
    public fun schema(): List<String> =
        listOf(
            "CREATE EXTENSION IF NOT EXISTS vector",
            """
            CREATE TABLE IF NOT EXISTS documents (
                id BIGSERIAL PRIMARY KEY,
                file_name TEXT NOT NULL,
                file_path TEXT NOT NULL,
                file_size BIGINT NOT NULL,
                chunk_count INTEGER NOT NULL,
                package_name TEXT,
                class_name TEXT,
                repo_name TEXT,
                created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
            )
            """.trimIndent(),
            """
            CREATE TABLE IF NOT EXISTS chunks (
                id BIGSERIAL PRIMARY KEY,
                document_id BIGINT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
                chunk_index INTEGER NOT NULL,
                chunk_text TEXT NOT NULL,
                token_count INTEGER,
                embedding vector(384),
                created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
            )
            """.trimIndent(),
        )

    /** Destructive reset, test-only (never on a production path). */
    public fun clean(): List<String> =
        listOf(
            "CREATE EXTENSION IF NOT EXISTS vector",
            "DROP TABLE IF EXISTS chunks CASCADE",
            "DROP TABLE IF EXISTS documents CASCADE",
        ) + schema().drop(1)

    public fun insertDocument(): String =
        "INSERT INTO documents (file_name, file_path, file_size, chunk_count, package_name, class_name, repo_name) " +
            "VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING id"

    public fun insertChunk(): String = "INSERT INTO chunks (document_id, chunk_index, chunk_text, token_count) VALUES ($1, $2, $3, $4) RETURNING id"

    /**
     * R2DBC/pgvector has no implicit `text → vector` cast in assignment and
     * rejects a bound `$n::vector` together with a bound Long on some driver
     * versions. Both values are safe literals: the vector comes from the ONNX
     * model, the id from PostgreSQL. Mirrors [StoreStatements.updateEmbedding].
     */
    public fun updateEmbedding(
        vectorLiteral: String,
        chunkId: Long,
    ): String = "UPDATE chunks SET embedding = '[${vectorLiteral.trim('[', ']')}]'::vector WHERE id = $chunkId"

    public fun querySimilar(withExtension: Boolean): String {
        val filter = if (withExtension) "AND d.file_name LIKE $2" else ""
        val limit = if (withExtension) "$3" else "$2"
        return """
            SELECT c.id, c.chunk_text, d.file_name,
                   1 - (c.embedding <=> $1::vector) AS similarity
            FROM chunks c
            JOIN documents d ON c.document_id = d.id
            WHERE c.embedding IS NOT NULL
            $filter
            ORDER BY c.embedding <=> $1::vector
            LIMIT $limit
            """.trimIndent()
    }

    public fun countDocuments(): String = "SELECT count(*) AS n FROM documents"

    public fun countChunks(): String = "SELECT count(*) AS n FROM chunks"

    public fun orphanChunks(): String = "SELECT COUNT(*) AS n FROM chunks c LEFT JOIN documents d ON c.document_id = d.id WHERE d.id IS NULL"

    public fun nullEmbeddings(): String = "SELECT COUNT(*) AS n FROM chunks WHERE embedding IS NULL"

    public fun wrongDimension(): String = "SELECT COUNT(*) AS n FROM chunks WHERE vector_dims(embedding) != $1"

    public fun findByPackage(): String =
        "SELECT id, file_name, file_path, file_size, package_name, class_name, repo_name " +
            "FROM documents WHERE package_name = $1"
}
