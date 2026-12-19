package codebase.scenarios

import codebase.infrastructure.R2dbcTestSupport
import codebase.infrastructure.exec
import codebase.infrastructure.query
import codebase.rag.YamlConfigAnonymizer
import codebase.store.ChunkTokenizer
import io.cucumber.java.en.And
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.slf4j.LoggerFactory

class ConfigIndexingSteps {
    private val log = LoggerFactory.getLogger(ConfigIndexingSteps::class.java)
    private val ctx = PgVectorTestContext

    private val knownSecrets =
        mapOf(
            "codebase_config.yml" to
                listOf(
                    "sk-ant-api03-abc123def456ghijk789",
                    "sk-ant-stg-xyz987",
                    "AIzaSyD_abc123def456ghijklmn",
                    "s3cr3t_db_p4ss!",
                    "ghp_abc123def456ghijklmn7890",
                    "npm_xyz789abc",
                ),
            "app_config.json" to
                listOf(
                    "sk-ant-api03-json-secret-key-12345",
                    "AIzaSyD_json_abc123def456",
                    "json_s3cr3t_p4ss",
                    "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...",
                    "dGhpcyBpcyBhIHJlZnJlc2ggdG9rZW4...",
                ),
        )

    private fun createSchema() {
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
        }
    }

    private fun indexConfigFiles(extensions: List<String>) {
        createSchema()
        val datasetDir = java.io.File(ctx.DATASETS_DIR)
        val configFiles =
            datasetDir
                .listFiles { f ->
                    f.isFile && extensions.any { ext -> f.name.endsWith(".$ext") }
                }?.sortedBy { it.name } ?: emptyList()

        ctx.fileChunks.clear()
        for (file in configFiles) {
            val rawText = file.readText()
            val ext = file.name.substringAfterLast('.', "")
            val anonymizedText = YamlConfigAnonymizer.anonymize(rawText, ext)
            val chunks = ChunkTokenizer.splitIntoSentenceLevelChunks(anonymizedText)
            ctx.fileChunks[file.name] = chunks
            log.info("${file.name}: raw=${rawText.length}c anon=${anonymizedText.length}c → ${chunks.size} chunk(s)")
        }

        R2dbcTestSupport.withConnection { conn ->
            for (fileName in ctx.fileChunks.keys.sorted()) {
                val file = java.io.File(datasetDir, fileName)
                val chunksForFile = ctx.fileChunks[fileName] ?: continue

                val docId =
                    conn
                        .query(
                            "INSERT INTO documents (file_name, file_path, file_size, chunk_count, package_name, class_name, repo_name) VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING id",
                            fileName,
                            file.path,
                            file.length(),
                            chunksForFile.size,
                            null,
                            null,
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
                log.info("Inserted config doc '$fileName' with ${chunksForFile.size} chunks")
            }
        }
    }

    @When("I tokenize each YAML config file in the dataset directory after anonymization")
    fun tokenizeYAMLConfigFilesAfterAnonymization() {
        indexConfigFiles(listOf("yml", "yaml"))
    }

    @And("I insert the anonymized YAML configs and chunks into the pgvector database")
    fun insertAnonymizedYAMLConfigsAndChunks() {
    }

    @Then("the documents table includes YAML config files")
    fun documentsTableIncludesYAMLConfigFiles() {
        val count =
            R2dbcTestSupport.withConnection { conn ->
                conn
                    .query(
                        "SELECT count(*) AS n FROM documents WHERE file_name LIKE '%.yml' OR file_name LIKE '%.yaml'",
                    ) { row, _ -> (row.get("n") as Number).toInt() }
                    .first()
            }
        assert(count > 0) { "No YAML config files found in documents table" }
        log.info("Documents table contains $count YAML config file(s)")
    }

    @Then("no YAML chunk text contains unmasked secrets")
    fun noYAMLChunkTextContainsUnmaskedSecrets() {
        assertNoSecret(
            sql =
                "SELECT c.chunk_text, d.file_name FROM chunks c JOIN documents d ON c.document_id = d.id " +
                    "WHERE d.file_name LIKE '%.yml' OR d.file_name LIKE '%.yaml'",
            label = "YAML",
        )
    }

    @When("I tokenize each JSON config file in the dataset directory after anonymization")
    fun tokenizeJSONConfigFilesAfterAnonymization() {
        indexConfigFiles(listOf("json"))
    }

    @And("I insert the anonymized JSON configs and chunks into the pgvector database")
    fun insertAnonymizedJSONConfigsAndChunks() {
    }

    @Then("the documents table includes JSON config files")
    fun documentsTableIncludesJSONConfigFiles() {
        val count =
            R2dbcTestSupport.withConnection { conn ->
                conn
                    .query("SELECT count(*) AS n FROM documents WHERE file_name LIKE '%.json'") { row, _ ->
                        (row.get("n") as Number).toInt()
                    }.first()
            }
        assert(count > 0) { "No JSON config files found in documents table" }
        log.info("Documents table contains $count JSON config file(s)")
    }

    @Then("no JSON chunk text contains unmasked secrets")
    fun noJSONChunkTextContainsUnmaskedSecrets() {
        assertNoSecret(
            sql =
                "SELECT c.chunk_text, d.file_name FROM chunks c JOIN documents d ON c.document_id = d.id " +
                    "WHERE d.file_name LIKE '%.json'",
            label = "JSON",
        )
    }

    @When("I tokenize all config files in the dataset directory after anonymization")
    fun tokenizeAllConfigFilesAfterAnonymization() {
        indexConfigFiles(listOf("yml", "yaml", "json"))
    }

    @And("I insert all anonymized configs and chunks into the pgvector database")
    fun insertAllAnonymizedConfigsAndChunks() {
    }

    @Then("the vector store contains zero chunks with unmasked sensitive values")
    fun vectorStoreContainsZeroChunksWithUnmaskedSensitiveValues() {
        assertNoSecret(
            sql =
                "SELECT c.chunk_text, d.file_name FROM chunks c JOIN documents d ON c.document_id = d.id " +
                    "WHERE d.file_name LIKE '%.yml' OR d.file_name LIKE '%.yaml' OR d.file_name LIKE '%.json'",
            label = "all config",
        )
    }

    private fun assertNoSecret(
        sql: String,
        label: String,
    ) {
        val rows =
            R2dbcTestSupport.withConnection { conn ->
                conn.query(sql) { row, _ ->
                    (row.get("chunk_text", String::class.java)!!) to (row.get("file_name", String::class.java)!!)
                }
            }
        val findings =
            rows.flatMap { (text, fileName) ->
                knownSecrets[fileName]
                    .orEmpty()
                    .filter { secret -> secret.length > 3 && text.contains(secret) }
                    .map { secret -> "$fileName: found unmasked secret '${secret.take(12)}...' in chunk" }
            }
        assert(findings.isEmpty()) {
            "Found ${findings.size} unmasked secret(s) in $label chunks:\n${findings.joinToString("\n")}"
        }
        log.info("All $label chunks verified — zero unmasked secrets")
    }
}
