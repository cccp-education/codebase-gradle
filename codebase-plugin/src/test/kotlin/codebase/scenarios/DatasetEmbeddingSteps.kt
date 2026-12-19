package codebase.scenarios

import codebase.infrastructure.R2dbcTestSupport
import codebase.infrastructure.exec
import codebase.infrastructure.query
import dev.langchain4j.data.segment.TextSegment
import io.cucumber.java.en.And
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.slf4j.LoggerFactory

class DatasetEmbeddingSteps {
    private val log = LoggerFactory.getLogger(DatasetEmbeddingSteps::class.java)
    private val ctx = PgVectorTestContext

    @Given("a pgvector container is running")
    fun aPgvectorContainerIsRunning() {
        log.info("pgvector container ready (PostgresFixture)")
    }

    @When("I tokenize each dataset file into sentence-level chunks of approximately 512 tokens")
    fun tokenizeDatasetFilesIntoSentenceLevelChunks() {
        val datasetDir = java.io.File(ctx.DATASETS_DIR)
        val ktFiles =
            datasetDir.listFiles { f -> f.isFile && f.name.endsWith(".kt") }?.sortedBy { it.name }
                ?: throw AssertionError("No .kt files found in ${ctx.DATASETS_DIR}")

        ctx.fileChunks.clear()
        for (file in ktFiles) {
            val text = file.readText()
            val chunks = ctx.splitIntoSentenceLevelChunks(text)
            ctx.fileChunks[file.name] = chunks
            log.info("${file.name}: ${chunks.size} chunk(s) produced")
        }
        val total = ctx.fileChunks.values.sumOf { it.size }
        log.info("Total chunks across all files: $total")
    }

    @And("I insert the documents and chunks into the pgvector database")
    fun insertDocumentsAndChunksIntoPgvector() {
        R2dbcTestSupport.withConnection { conn ->
            conn.exec("CREATE EXTENSION IF NOT EXISTS vector")
            conn.exec("DROP TABLE IF EXISTS chunks CASCADE")
            conn.exec("DROP TABLE IF EXISTS documents CASCADE")
            conn.exec(
                """
                CREATE TABLE documents (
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
            )
            conn.exec(
                """
                CREATE TABLE chunks (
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

            val datasetDir = java.io.File(ctx.DATASETS_DIR)
            for (fileName in ctx.fileChunks.keys.sorted()) {
                val file = java.io.File(datasetDir, fileName)
                val chunksForFile = ctx.fileChunks[fileName] ?: continue

                val (pkg, cls) =
                    if (fileName.endsWith(".kt")) {
                        extractKotlinMetadata(file.readText(), fileName)
                    } else {
                        Pair(null, null)
                    }

                val docId =
                    conn
                        .query(
                            "INSERT INTO documents (file_name, file_path, file_size, chunk_count, package_name, class_name, repo_name) VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING id",
                            fileName,
                            file.path,
                            file.length(),
                            chunksForFile.size,
                            pkg,
                            cls,
                            "test-dataset",
                        ) { row, _ -> row.get("id", Long::class.java)!! }
                        .first()

                chunksForFile.forEachIndexed { index, chunkText ->
                    conn.exec(
                        "INSERT INTO chunks (document_id, chunk_index, chunk_text, token_count) VALUES ($1, $2, $3, $4)",
                        docId,
                        index,
                        chunkText,
                        ctx.estimateTokenCount(chunkText),
                    )
                }
                log.info("Inserted document '$fileName' id=$docId with ${chunksForFile.size} chunks")
            }
        }
    }

    @Then("the documents table has exactly {int} rows")
    fun documentsTableHasExactlyNRows(expected: Int) {
        val count = count("SELECT count(*) AS n FROM documents")
        assert(count == expected) { "Expected $expected documents, got $count" }
        log.info("Documents table has $count rows")
    }

    @Then("the chunks table has more than 0 rows")
    fun chunksTableHasMoreThan0Rows() {
        val count = count("SELECT count(*) AS n FROM chunks")
        assert(count > 0) { "Chunks table should have > 0 rows, got $count" }
        log.info("Chunks table has $count rows")
    }

    @Then("each chunk has a valid foreign key to its parent document")
    fun eachChunkHasValidFK() {
        val orphans =
            count(
                "SELECT COUNT(*) AS n FROM chunks c LEFT JOIN documents d ON c.document_id = d.id WHERE d.id IS NULL",
            )
        assert(orphans == 0) { "Found $orphans orphaned chunks with no parent document" }
        log.info("All chunks have valid document foreign keys")
    }

    @When("I load the AllMiniLmL6V2 embedding model via ONNX Runtime")
    fun loadAllMiniLmL6V2Model() {
        val dim = ctx.model.dimension()
        assert(dim == 384) { "Expected dimension 384, got $dim" }
        log.info("AllMiniLmL6V2 embedding model loaded, dimension=$dim")
    }

    @When("I compute embeddings for all chunks")
    fun computeEmbeddingsForAllChunks() {
        val records =
            R2dbcTestSupport.withConnection { conn ->
                conn.query("SELECT id, chunk_text FROM chunks ORDER BY id") { row, _ ->
                    row.get("id", Long::class.java)!! to row.get("chunk_text", String::class.java)!!
                }
            }

        log.info("Computing embeddings for ${records.size} chunks...")
        for ((id, text) in records) {
            val embedding = ctx.model.embed(TextSegment.from(text)).content()
            val vectorStr = embedding.vector().joinToString(",", "[", "]")

            R2dbcTestSupport.withConnection { conn ->
                conn.exec("UPDATE chunks SET embedding = $1::vector WHERE id = $2", vectorStr, id)
            }
        }
        log.info("Embeddings computed and stored for all ${records.size} chunks")
    }

    @Then("every chunk has a non-null embedding of dimension 384")
    fun everyChunkHasNonNullEmbeddingOfDimension384() {
        val nullCount = count("SELECT count(*) AS n FROM chunks WHERE embedding IS NULL")
        assert(nullCount == 0) { "Found $nullCount chunks with null embedding" }

        val wrongDim = count("SELECT count(*) AS n FROM chunks WHERE vector_dims(embedding) != 384")
        assert(wrongDim == 0) { "Found $wrongDim chunks with non-384 dimension" }

        log.info("All chunks have valid 384-dimensional embeddings")
    }

    @When("I query with the phrase {string}")
    fun queryWithPhrase(query: String) {
        val queryEmbedding = ctx.model.embed(TextSegment.from(query)).content()
        val queryVectorStr = queryEmbedding.vector().joinToString(",", "[", "]")

        ctx.topResults =
            R2dbcTestSupport.withConnection { conn ->
                conn.query(
                    """
                    SELECT c.id, c.chunk_text, d.file_name,
                           1 - (c.embedding <=> $1::vector) AS similarity
                    FROM chunks c
                    JOIN documents d ON c.document_id = d.id
                    WHERE c.embedding IS NOT NULL
                    ORDER BY c.embedding <=> $2::vector
                    LIMIT 5
                    """.trimIndent(),
                    queryVectorStr,
                    queryVectorStr,
                ) { row, _ ->
                    PgVectorTestContext.TopResult(
                        chunkId = row.get("id", Long::class.java)!!,
                        text = "(${row.get("file_name", String::class.java)}) ${row.get("chunk_text", String::class.java)}",
                        similarity = (row.get("similarity") as Number).toDouble(),
                    )
                }
            }
        log.info("Query returned ${ctx.topResults.size} results")
        ctx.topResults.forEach { r ->
            log.info("  chunk_id=${r.chunkId} similarity=${"%.4f".format(r.similarity)} text=${r.text.take(80)}...")
        }
    }

    @Then("the top 5 results are returned ordered by cosine similarity")
    fun top5ResultsReturnedOrderedBySimilarity() {
        val results = ctx.topResults
        assert(results.size == 5) { "Expected 5 results, got ${results.size}" }
        for (i in 0 until results.size - 1) {
            assert(results[i].similarity >= results[i + 1].similarity) {
                "Results not ordered by descending similarity at index $i: " +
                    "${results[i].similarity} < ${results[i + 1].similarity}"
            }
        }
        log.info("Top 5 results correctly ordered by cosine similarity")
    }

    @Then("the highest-ranked chunk is semantically related to database task retrieval")
    fun highestRankedChunkIsAboutDatabaseTaskRetrieval() {
        val top = ctx.topResults.first()
        val relevance =
            top.text.contains("task", ignoreCase = true) ||
                top.text.contains("SELECT", ignoreCase = false) ||
                top.text.contains("tasks", ignoreCase = false) ||
                top.text.contains("TaskRepository", ignoreCase = false) ||
                top.text.contains("find", ignoreCase = true) ||
                top.text.contains("repository", ignoreCase = true) ||
                top.text.contains("database", ignoreCase = true)

        assert(relevance) {
            "Top chunk is not semantically related to task/database retrieval. " +
                "Top text excerpt: ${top.text.take(200)}"
        }
        log.info("Top chunk verified as semantically relevant: similarity=${"%.4f".format(top.similarity)}")
    }

    private fun count(sql: String): Int =
        R2dbcTestSupport.withConnection { conn ->
            conn.query(sql) { row, _ -> (row.get("n") as Number).toInt() }.first()
        }

    companion object {
        private val packageRegex = Regex("""^\s*package\s+([\w.]+)""", RegexOption.MULTILINE)
        private val typeRegex =
            Regex("""^\s*(?:data\s+)?(?:sealed\s+)?(?:open\s+)?(?:abstract\s+)?(?:enum\s+)?(?:inner\s+)?class\s+(\w+)""", RegexOption.MULTILINE)
        private val objectRegex = Regex("""^\s*(?:data\s+)?object\s+(\w+)""", RegexOption.MULTILINE)
        private val interfaceRegex = Regex("""^\s*(?:fun\s+)?interface\s+(\w+)""", RegexOption.MULTILINE)

        fun extractKotlinMetadata(
            content: String,
            fileName: String,
        ): Pair<String?, String?> {
            val pkg = packageRegex.find(content)?.groupValues?.get(1)
            val allClasses = mutableListOf<String>()
            typeRegex.findAll(content).mapTo(allClasses) { it.groupValues[1] }
            objectRegex.findAll(content).mapTo(allClasses) { it.groupValues[1] }
            interfaceRegex.findAll(content).mapTo(allClasses) { it.groupValues[1] }
            val cls =
                allClasses.lastOrNull()
                    ?: fileName.removeSuffix(".kt")
            return pkg to cls
        }
    }
}
