package codebase.arch

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Architecture guard for the Koog-primary / LangChain4j-complement doctrine
 * (CB-DOCTRINE-4, `.agents/CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc`, rules D1/D2/D4).
 *
 * Pure repository file scan (no Gradle model, no test execution). The frozen
 * baseline `src/test/resources/arch/langchain4j-baseline.txt` lists every main
 * source file allowed to reference `dev.langchain4j` (adapters + documented
 * complements). This guard kills four drift modes:
 * 1. a new main source file importing `dev.langchain4j` outside the baseline;
 * 2. a stale baseline entry (missing file or no remaining reference);
 * 3. a complement file missing the `LANGCHAIN4J-COMPLEMENT:` marker;
 * 4. a main source importing the abandoned LangChain4j pgvector store (GBL-034).
 */
class LangChain4jBoundaryTest {
    private val repoRoot: File =
        run {
            var dir = File(System.getProperty("user.dir")).absoluteFile
            while (dir.parentFile != null && !dir.resolve(".github/workflows/test.yml").isFile) {
                dir = dir.parentFile
            }
            check(dir.resolve(".github/workflows/test.yml").isFile) {
                "test.yml not found above ${System.getProperty("user.dir")}"
            }
            dir
        }

    private val mainSourcesDir = repoRoot.resolve("codebase-plugin/src/main/kotlin")
    private val baselineFile =
        repoRoot.resolve("codebase-plugin/src/test/resources/arch/langchain4j-baseline.txt")

    private val adapters =
        setOf(
            "codebase/koog/llm/adapter/LlmProviderChatModelAdapter.kt",
            "codebase/koog/llm/GeminiLlmProvider.kt",
            "codebase/koog/llm/GeminiVisionProvider.kt",
            "codebase/rag/EmbeddingPipeline.kt",
        )

    private val referencePattern =
        Regex("""(^\s*import\s+dev\.langchain4j\.|dev\.langchain4j\.)""", RegexOption.MULTILINE)

    private fun mainSources(): Map<String, String> =
        mainSourcesDir
            .walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .associate { it.relativeTo(mainSourcesDir).invariantSeparatorsPath to it.readText() }

    private fun referencesLangChain4j(content: String): Boolean = referencePattern.containsMatchIn(content)

    private fun baselineEntries(): List<String> =
        baselineFile
            .readLines()
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }

    @Test
    fun `every main source referencing LangChain4j is frozen in the baseline`() {
        val sources = mainSources()
        val referencing = sources.filterValues { referencesLangChain4j(it) }.keys
        assertThat(referencing)
            .describedAs("the scan must find LangChain4j usages (anti-vacuous)")
            .isNotEmpty()

        val baseline = baselineEntries().toSet()
        val unexpected =
            referencing
                .filterNot { it in baseline }
                .sorted()
        assertThat(unexpected)
            .describedAs(
                "new LangChain4j usage is forbidden: Koog is primary — see CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc",
            ).isEmpty()
    }

    @Test
    fun `every baseline entry still exists and still references LangChain4j`() {
        val sources = mainSources()
        val stale =
            baselineEntries().filter { entry ->
                val content = sources[entry]
                content == null || !referencesLangChain4j(content)
            }
        assertThat(stale)
            .describedAs("baseline entries must exist and still reference dev.langchain4j (no stale entries)")
            .isEmpty()
    }

    @Test
    fun `every non-adapter LangChain4j usage carries the complement marker`() {
        val sources = mainSources()
        val offenders =
            sources
                .filter { (path, content) -> path !in adapters && referencesLangChain4j(content) }
                .filterValues { content -> !content.contains("LANGCHAIN4J-COMPLEMENT:") }
                .keys
                .sorted()
        assertThat(offenders)
            .describedAs("non-adapter LangChain4j files must declare // LANGCHAIN4J-COMPLEMENT: <reason>")
            .isEmpty()
    }

    @Test
    fun `no beta ai koog dependency is declared in the build`() {
        val catalog = repoRoot.resolve("codebase-plugin/gradle/libs.versions.toml").readText()
        val buildScript = repoRoot.resolve("codebase-plugin/build.gradle.kts").readText()
        val forbidden =
            (catalog + "\n" + buildScript)
                .lines()
                .filter { line ->
                    val declaresKoog = line.contains("ai.koog") || line.contains("koog-agents") || line.contains("koog =")
                    declaresKoog && line.contains("beta", ignoreCase = true)
                }
        assertThat(forbidden)
            .describedAs("beta ai.koog dependencies are forbidden without an explicit pilot decision (D5)")
            .isEmpty()
    }

    @Test
    fun `no main source imports the abandoned LangChain4j pgvector store`() {
        val sources = mainSources()
        val offenders =
            sources
                .filterValues { content ->
                    content.contains("dev.langchain4j.store") ||
                        content.contains("PgVectorEmbeddingStore")
                }.keys
                .sorted()
        assertThat(offenders)
            .describedAs("LangChain4j pgvector is abandoned (GBL-034 R2DBC-only)")
            .isEmpty()
    }
}
