package codebase.koog.governance

import codebase.graph.GraphifyContextProvider
import codebase.graph.LensConfig
import contracts.session.AgentContext
import java.io.File

/**
 * Charge les fichiers de gouvernance agentique textuels (EAGER) d'un projet
 * et les expose dans un [AgentContext] utilisable par la boucle vibecoding locale.
 *
 * Fichiers recherchés (par ordre de priorité) :
 * - AGENT.adoc
 * - .agents/INDEX.adoc
 * - PROMPT_REPRISE.adoc
 * - .agents/SESSIONS_HISTORY.adoc
 * - .agents/TEST_COVERAGE_ANALYSIS.adoc
 * - BACKLOG.adoc (racine ou sous-module)
 *
 * Le loader cherche à la racine du projet puis dans le premier niveau
 * de sous-répertoires (ex: codebase-plugin/ pour les plugins Gradle).
 *
 * EPIC SUBGRAPH US-3 : un [graphFile] optionnel alimente `graphRelations`
 * avec le sous-graphe réel (rendu par [GraphifyContextProvider]) au lieu
 * d'une chaîne vide. Absent → `""` (backward compat).
 */
public class GovernanceContextLoader(
    private val graphFile: File? = null,
    private val lensConfig: LensConfig = LensConfig(),
) {
    public companion object {
        public val EAGER_FILE_NAMES: List<String> =
            listOf(
                "AGENT.adoc",
                ".agents/INDEX.adoc",
                "PROMPT_REPRISE.adoc",
                ".agents/SESSIONS_HISTORY.adoc",
                ".agents/TEST_COVERAGE_ANALYSIS.adoc",
            )

        public val BACKLOG_FILE_NAMES: List<String> =
            listOf(
                "BACKLOG.adoc",
                ".agents/BACKLOG.adoc",
            )
    }

    public fun load(projectDir: File): AgentContext {
        require(projectDir.isDirectory) { "Project dir must be a directory: $projectDir" }

        val eagerRules =
            buildString {
                EAGER_FILE_NAMES.forEach { relativePath ->
                    val file = resolveFile(projectDir, relativePath)
                    if (file != null && file.exists()) {
                        appendLine("== ${file.name} ==")
                        appendLine(file.readText(Charsets.UTF_8))
                        appendLine()
                    }
                }
            }.trim()

        val backlogItems =
            BACKLOG_FILE_NAMES
                .mapNotNull { relativePath ->
                    resolveFile(projectDir, relativePath)
                }.filter { it.exists() }
                .flatMap { file ->
                    file
                        .readText(Charsets.UTF_8)
                        .lines()
                        .filter { line ->
                            line.startsWith("* [") || line.startsWith("* [x]") || line.startsWith("* [ ]")
                        }.map { it.trim() }
                }.distinct()

        return AgentContext(
            eagerRules = eagerRules,
            backlogItems = backlogItems,
            graphRelations = graphFile?.let { GraphifyContextProvider(it, lensConfig).provide() } ?: "",
            ragChunks = emptyList(),
        )
    }

    /**
     * Résout un chemin relatif soit à la racine, soit dans un sous-répertoire
     * direct (utile pour les multi-modules Gradle où AGENT/INDEX sont dans
     * le sous-projet plugin).
     */
    private fun resolveFile(
        projectDir: File,
        relativePath: String,
    ): File? {
        val rootCandidate = File(projectDir, relativePath)
        if (rootCandidate.exists()) return rootCandidate

        projectDir.listFiles()?.filter { it.isDirectory }?.forEach { subDir ->
            val subCandidate = File(subDir, relativePath)
            if (subCandidate.exists()) return subCandidate
        }

        return null
    }
}
