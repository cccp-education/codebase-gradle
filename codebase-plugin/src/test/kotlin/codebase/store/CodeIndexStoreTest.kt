package codebase.store

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.testcontainers.containers.PostgreSQLContainer
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * GBL-034 US-2 — the code-index store is R2DBC-only. The integration test owns
 * its PostgreSQL container: the historical `documents` / `chunks` tables are
 * shared with the legacy JDBC store tests, which drop them in `@BeforeEach`
 * when Gradle runs test classes in parallel forks. A dedicated container keeps
 * this proof deterministic without renaming the production tables.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CodeIndexStoreTest {
    private val container =
        PostgreSQLContainer<Nothing>("pgvector/pgvector:pg17").apply {
            withDatabaseName("code_index_test")
            withUsername("codebase")
            withPassword("codebase")
            withStartupTimeout(java.time.Duration.ofMinutes(2))
            start()
        }

    private val store =
        CodeIndexStore(
            host = container.host,
            port = container.getMappedPort(5432),
            database = container.databaseName,
            username = container.username,
            password = container.password,
        )

    @AfterAll
    fun stop() {
        container.stop()
    }

    @Test
    fun `store can be instantiated without a database`() {
        assertNotNull(CodeIndexStore("db", 5433, "code", "user", "pass"))
    }

    @Test
    fun `the store exposes the suspend and blocking contracts`() {
        val methods =
            CodeIndexStore::class
                .java
                .methods
                .map { it.name }
                .toSet()
        assertTrue("insertDocument" in methods)
        assertTrue("insertDocumentBlocking" in methods)
        assertTrue("querySimilar" in methods)
        assertTrue("querySimilarBlocking" in methods)
        assertTrue("initSchema" in methods)
    }

    @Test
    fun `document ingestion and filtered retrieval round-trip on pgvector`() {
        runBlocking { store.ensureSchema() }
        val id = UUID.randomUUID().toString().take(8)
        val extension = "gbl034$id"
        val fileName = "code-index-$id.$extension"
        val packageName = "example.gbl034.$id"
        val token = "unique-marker-$id"
        val vector = List(384) { if (it == 0) "1.0" else "0.0" }.joinToString(",", "[", "]")

        val docId =
            runBlocking {
                store.insertDocument(
                    fileName = fileName,
                    filePath = "src/$fileName",
                    fileSize = 42,
                    chunks = listOf("$token first chunk", "$token second chunk"),
                    packageName = packageName,
                    className = "Example",
                    repoName = "codebase-gradle",
                )
            }
        assertTrue(docId > 0)

        val found = runBlocking { store.findByPackage(packageName) }
        assertEquals(1, found.size)
        assertEquals(fileName, found.single().fileName)

        assertTrue(store.countChunks() >= 2, "chunks should be inserted")
        val chunks = runBlocking { store.fetchAllChunks() }.filter { it.second.contains(token) }
        assertEquals(2, chunks.size)
        chunks.forEach { (chunkId, _) -> runBlocking { store.updateEmbedding(chunkId, vector) } }

        val matches = runBlocking { store.querySimilar(vector, topK = 5, fileExtension = extension) }
        assertTrue(matches.isNotEmpty())
        assertTrue(matches.all { it.text.contains(token) })

        assertTrue(store.countDocuments() > 0)
        assertTrue(!store.hasOrphanChunks())
        assertTrue(store.allEmbeddingsNonNull())
        assertTrue(store.allEmbeddingsDimension(384))
    }
}
