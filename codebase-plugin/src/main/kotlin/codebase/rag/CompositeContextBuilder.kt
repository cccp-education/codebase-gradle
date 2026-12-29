package codebase.rag

import codebase.graph.GraphifyContextProvider
import codebase.store.CodeIndexStore
import codebase.store.DoubtExposure
import codebase.store.RagVectorStore
import contracts.context.CompositeContext
import contracts.context.CompositeContextConfig
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Locale

public class CompositeContextBuilder(
    private val workspaceRoot: File,
    private val vectorStore: CodeIndexStore,
    private val embeddingPipeline: EmbeddingPipeline,
    private val config: CompositeContextConfig = CompositeContextConfig(),
    private val codexStore: RagVectorStore? = null,
    graphFile: File? = null,
) {
    private val log = LoggerFactory.getLogger(CompositeContextBuilder::class.java)
    private val queryService = VectorQueryService(vectorStore, embeddingPipeline)
    private val graphifyProvider = GraphifyContextProvider(graphFile ?: workspaceRoot.resolve("office/graph.json"))

    /** Excludes doubtful chunks from the Docs channel (EPIC OCR-QUALITY US-4). */
    public var excludeDoubtfulDocs: Boolean = false

    public fun build(ragQuestion: String): CompositeContext {
        val eagerContent = collectEagerFiles()
        return assembleContext(eagerContent, ragQuestion)
    }

    public fun buildScoped(
        boroughName: String,
        ragQuestion: String,
    ): CompositeContext {
        val eagerContent = collectEagerForBorough(boroughName)
        return assembleContext(eagerContent, ragQuestion)
    }

    private fun assembleContext(
        eagerContent: String,
        ragQuestion: String,
    ): CompositeContext {
        val truncatedEager = truncateTokens(eagerContent, config.eagerLazyTokens)

        val truncatedRag =
            try {
                val ragResults = queryService.query(ragQuestion, topK = 10)
                val ragContent =
                    ragResults.joinToString("\n") { r ->
                        "[sim=${"%.3f".format(Locale.US, r.similarity)}] ${r.text.take(300)}"
                    }
                truncateTokens(ragContent, config.ragTokens)
            } catch (e: Exception) {
                log.debug("RAG section unavailable (pgvector down?): {}", e.message)
                "[RAG] pgvector indisponible — section non generee"
            }

        val graphifyContent = graphifyProvider.provide()
        val truncatedGraphify = truncateTokens(graphifyContent, config.graphifyTokens)

        val truncatedDocs = loadDocsContext(ragQuestion)

        return CompositeContext(
            eagerSection = truncatedEager,
            ragSection = truncatedRag,
            graphifySection = truncatedGraphify,
            docsSection = truncatedDocs,
            config = config,
        )
    }

    private fun loadDocsContext(query: String): String {
        if (codexStore == null) return "[Doc] RagVectorStore non configure — corpus documentaire indisponible"
        return try {
            val results = codexStore.searchWithDoubtBlocking(query, topK = 5)
            if (results.isEmpty()) return "[Doc] Aucun resultat dans le corpus codex"
            val lines = DoubtExposure.expose(results, excludeDoubtful = excludeDoubtfulDocs)
            if (lines.isEmpty()) return "[Doc] Tous les resultats douteux ont ete exclus"
            lines.joinToString("\n\n") { line ->
                val source = results.firstOrNull { line.endsWith(it.chunkText.take(500)) }
                buildString {
                    val meta = source?.let { r -> CompositeContextEntries.docsMetaLine(r) } ?: "[Doc]"
                    appendLine(meta)
                    appendLine(line)
                }
            }
        } catch (e: Exception) {
            log.debug("Codex store query failed: {}", e.message)
            "[Doc] RagVectorStore indisponible — ${e.message}"
        }
    }

    private fun collectEagerForBorough(boroughName: String): String {
        val sb = StringBuilder()
        val agentsDir = workspaceRoot.resolve(".agents")
        if (!agentsDir.isDirectory) return ""

        for (eagerFile in listOf("INDEX.adoc")) {
            val file = agentsDir.resolve(eagerFile)
            if (!file.isFile) continue
            try {
                val content = file.readText().take(2000)
                sb.appendLine("--- $boroughName/$eagerFile ---")
                sb.appendLine(content)
                sb.appendLine()
            } catch (e: Exception) {
                log.warn("Cannot read ${file.absolutePath}: {}", e.message)
            }
        }

        val promptReprise = workspaceRoot.resolve("PROMPT_REPRISE.adoc")
        if (promptReprise.isFile) {
            try {
                val content = promptReprise.readText().take(2000)
                sb.appendLine("--- $boroughName/PROMPT_REPRISE.adoc ---")
                sb.appendLine(content)
                sb.appendLine()
            } catch (e: Exception) {
                log.warn("Cannot read ${promptReprise.absolutePath}: {}", e.message)
            }
        }
        return sb.toString()
    }

    private fun collectEagerFiles(): String {
        val sb = StringBuilder()
        val ossDir = workspaceRoot.resolve("foundry/public")
        if (!ossDir.isDirectory) return ""

        ossDir.listFiles { f -> f.isDirectory }?.sortedBy { it.name }?.forEach { projectDir ->
            val agentsDir = projectDir.resolve(".agents")
            if (!agentsDir.isDirectory) return@forEach

            for (eagerFile in listOf("INDEX.adoc", "PROMPT_REPRISE.adoc")) {
                val eagerPath =
                    if (eagerFile == "PROMPT_REPRISE.adoc") {
                        projectDir.resolve(eagerFile)
                    } else {
                        agentsDir.resolve(eagerFile)
                    }
                if (!eagerPath.isFile) continue

                try {
                    val content = eagerPath.readText().take(2000)
                    sb.appendLine("--- ${projectDir.name}/$eagerFile ---")
                    sb.appendLine(content)
                    sb.appendLine()
                } catch (e: Exception) {
                    log.warn("Cannot read ${eagerPath.absolutePath}: {}", e.message)
                }
            }
        }
        return sb.toString()
    }

    private fun truncateTokens(
        text: String,
        maxTokens: Int,
    ): String {
        val lines = text.lines()
        val result = mutableListOf<String>()
        var tokenCount = 0
        for (line in lines) {
            val lineTokens = (line.length / 3.5).toInt().coerceAtLeast(1)
            if (tokenCount + lineTokens > maxTokens) break
            result.add(line)
            tokenCount += lineTokens
        }
        return result.joinToString("\n")
    }
}
