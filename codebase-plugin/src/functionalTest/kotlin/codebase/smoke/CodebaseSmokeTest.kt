package codebase.smoke

import codebase.rag.CompositeContextEntries
import codebase.store.DocumentChunk
import codebase.store.DoubtMetadata
import codebase.store.DoubtPolicy
import codebase.store.RagVectorStore
import codebase.store.RetrieveResult
import io.r2dbc.postgresql.PostgresqlConnectionConfiguration
import io.r2dbc.postgresql.PostgresqlConnectionFactory
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.testcontainers.containers.PostgreSQLContainer
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * GBL-019 US-6 — deliverable smoke of the RAG retrieve (rollout).
 *
 * The smoke replays the **production** N1 domain on a reduced, versioned
 * fixture of three chunks (one carries the OCR `[ILLISIBLE]` marker, one has no
 * page provenance): [DoubtPolicy] derives the doubt, [RagVectorStore] ingests
 * the chunks into a real pgvector (testcontainers + real ONNX embeddings) and
 * the retrieval usage properties are asserted: results found, similarity above
 * the floor, page provenance exposed, doubt transported, legacy page-free chunk
 * still readable and the Docs channel exposition carrying `pages`.
 *
 * No network/LLM is involved. If Docker is unavailable the harness records an
 * actionable FAIL check (never a silent skip) so the report still lands on disk.
 *
 * The verdict is recorded as TSV in the `smoke.checksFile` system property file;
 * `writeSmokeReport` derives the verdict and writes `build/smoke/report.json`.
 */
@Tag("smoke")
class CodebaseSmokeTest {
    @field:TempDir
    lateinit var workDir: File

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `reduced chunk fixture is retrievable with page provenance and transported doubt`() {
        val started = System.currentTimeMillis()
        val checks = mutableListOf<Check>()
        var failure: Throwable? = null
        try {
            produce(checks)
        } catch (e: Throwable) {
            checks += Check(id = "smoke-harness", passed = false, detail = "${e.javaClass.simpleName}: ${e.message}")
            failure = e
        } finally {
            writeChecks(checks, System.currentTimeMillis() - started)
        }
        failure?.let { throw it }

        assertEquals(emptyList(), checks.filterNot { it.passed }, "every smoke check must pass")
    }

    private fun produce(checks: MutableList<Check>) {
        val raw = fixture("smoke/chunks.json").readText()
        val chunks = json.decodeFromString<List<DocumentChunk>>(raw)
        checks += Check(id = "fixture-loaded", passed = chunks.size == EXPECTED_CHUNKS, detail = "chunks=${chunks.size}")
        checks +=
            Check(
                id = "fixture-defect",
                passed = chunks.any { it.content.contains(DoubtPolicy.ILLISIBLE_MARKER) },
                detail = "marker='${DoubtPolicy.ILLISIBLE_MARKER}' present in fixture",
            )

        val chunksFile = workDir.resolve("chunks.json")
        chunksFile.writeText(json.encodeToString(chunks))
        val reloaded = json.decodeFromString<List<DocumentChunk>>(chunksFile.readText())
        checks +=
            Check(
                id = "chunks-json-roundtrip",
                passed = reloaded.map { it.id to it.pages } == chunks.map { it.id to it.pages },
                detail = "chunks.json reloaded=${reloaded.size}/${chunks.size}",
            )

        val doubtful = DoubtPolicy.mark(chunks)
        val doubtfulOnly = doubtful.filter { it.doubt.doubtful }
        checks +=
            Check(
                id = "doubt-policy",
                passed =
                    doubtfulOnly.size == 1 &&
                        doubtfulOnly.single().doubt.confidence == DoubtPolicy.ILLISIBLE_CONFIDENCE &&
                        doubtful.any { !it.doubt.doubtful && it.doubt.confidence == DoubtMetadata.MAX_CONFIDENCE },
                detail = "doubtful=${doubtfulOnly.size} confidence=${doubtfulOnly.map { it.doubt.confidence }}",
            )

        val container = PostgreSQLContainer<Nothing>("pgvector/pgvector:pg17")
        container.withDatabaseName("codebase_smoke")
        container.withUsername("codebase")
        container.withPassword("codebase")
        container.withStartupTimeout(Duration.ofMinutes(2))
        var started = false
        try {
            container.start()
            started = true
            val store =
                RagVectorStore(
                    host = container.host,
                    port = container.getMappedPort(5432),
                    database = container.databaseName,
                    username = container.username,
                    password = container.password,
                )
            // Idempotent schema bootstrap (CREATE TABLE IF NOT EXISTS).
            runBlocking { store.ingestWithDoubt(emptyList()) }
            deleteSmokeRows(container)
            val ingested = runBlocking { store.ingestWithDoubt(doubtful) }
            checks += Check(id = "ingest-documents", passed = ingested == 1, detail = "documents=$ingested")

            val matched = mutableListOf<RetrieveResult>()
            doubtful.forEachIndexed { index, entry ->
                val hits = store.searchWithDoubtBlocking(entry.chunk.content, topK = 5)
                val hit = hits.firstOrNull { it.sourceDocument == SOURCE_DOCUMENT && it.chunkIndex == index }
                if (hit == null) {
                    checks += Check(id = "retrieve-chunk-$index", passed = false, detail = "not found for ${entry.chunk.id} in topK=5")
                } else {
                    matched += hit
                }
            }
            checks +=
                Check(
                    id = "retrieve-results",
                    passed = matched.size == chunks.size,
                    detail = "retrieved=${matched.size}/${chunks.size}",
                )

            if (matched.size == chunks.size) {
                verifyUsageProperties(matched, checks)
            } else {
                checks += Check(id = "usage-properties", passed = false, detail = "not all fixture chunks were retrieved")
            }
        } finally {
            if (started) {
                try {
                    deleteSmokeRows(container)
                } catch (_: Exception) {
                    // Best effort cleanup: the throwaway container is stopped next.
                }
                container.stop()
            }
        }
    }

    private fun verifyUsageProperties(
        matched: List<RetrieveResult>,
        checks: MutableList<Check>,
    ) {
        val paged = matched[0]
        val doubtfulHit = matched[1]
        val legacy = matched[2]

        val minSimilarity = matched.minOf { it.similarity }
        checks +=
            Check(
                id = "similarity-floor",
                passed = minSimilarity >= MIN_SIMILARITY,
                detail = "minSimilarity=${"%.2f".format(minSimilarity)} (expected >= ${"%.2f".format(MIN_SIMILARITY)})",
            )
        checks +=
            Check(
                id = "pages-exposed",
                passed = paged.pages == listOf(10) && doubtfulHit.pages == listOf(11, 12),
                detail = "paged=${paged.pages} doubtful=${doubtfulHit.pages}",
            )
        checks +=
            Check(
                id = "doubt-transported",
                passed =
                    doubtfulHit.doubtful &&
                        doubtfulHit.confidence == DoubtPolicy.ILLISIBLE_CONFIDENCE &&
                        !paged.doubtful &&
                        paged.confidence == DoubtMetadata.MAX_CONFIDENCE,
                detail =
                    "doubtful=(doubtful=${doubtfulHit.doubtful}, confidence=${doubtfulHit.confidence}) " +
                        "confident=(doubtful=${paged.doubtful}, confidence=${paged.confidence})",
            )
        checks += Check(id = "legacy-pages-empty", passed = legacy.pages.isEmpty(), detail = "legacy pages=${legacy.pages}")

        val docsPaged = CompositeContextEntries.docsMetaLine(paged)
        val docsLegacy = CompositeContextEntries.docsMetaLine(legacy)
        checks +=
            Check(
                id = "docs-exposition",
                passed = docsPaged.contains("pages=[10]") && !docsLegacy.contains("pages="),
                detail = "paged='$docsPaged' legacy='$docsLegacy'",
            )
    }

    private fun deleteSmokeRows(container: PostgreSQLContainer<Nothing>) {
        runBlocking {
            val factory =
                PostgresqlConnectionFactory(
                    PostgresqlConnectionConfiguration
                        .builder()
                        .host(container.host)
                        .port(container.getMappedPort(5432))
                        .database(container.databaseName)
                        .username(container.username)
                        .password(container.password)
                        .build(),
                )
            val connection = factory.create().awaitFirst()
            try {
                connection
                    .createStatement("DELETE FROM codex_documents WHERE source_document LIKE \$1")
                    .bind(0, "$SOURCE_PREFIX%")
                    .execute()
                    .awaitFirst()
            } finally {
                connection.close().awaitFirstOrNull()
            }
        }
    }

    private fun fixture(path: String): File {
        val resource = javaClass.classLoader.getResource(path) ?: fail("fixture not found on the classpath: $path")
        return File(resource.toURI())
    }

    private fun writeChecks(
        checks: List<Check>,
        durationMs: Long,
    ) {
        val target = System.getProperty("smoke.checksFile") ?: return
        val file = File(target)
        file.parentFile?.mkdirs()
        file.writeText(
            buildString {
                appendLine("artifact=retrieve")
                appendLine("durationMs=$durationMs")
                checks.forEach { check ->
                    appendLine("${if (check.passed) "PASS" else "FAIL"}\t${check.id}\t${check.detail}")
                }
            },
        )
    }

    private data class Check(
        val id: String,
        val passed: Boolean,
        val detail: String,
    )

    private companion object {
        const val EXPECTED_CHUNKS = 3
        const val SOURCE_PREFIX = "codebase-smoke-"
        const val SOURCE_DOCUMENT = "codebase-smoke-book"
        const val MIN_SIMILARITY = 0.5
    }
}
