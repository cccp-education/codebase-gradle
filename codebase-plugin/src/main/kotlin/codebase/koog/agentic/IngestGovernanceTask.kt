package codebase.koog.agentic

import contracts.vibecoding.registry.EnforcementHook
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import org.slf4j.LoggerFactory
import java.io.File

@DisableCachingByDefault(because = "Ingest governance — in-memory stub, non-deterministic chunk ids")
public abstract class IngestGovernanceTask : DefaultTask() {
    private val log = LoggerFactory.getLogger(IngestGovernanceTask::class.java)

    @get:Internal
    public abstract val workspaceRoot: RegularFileProperty

    @get:OutputFile
    @get:Optional
    @get:Option(option = "outputFile", description = "Fichier de sortie rapport ingestion JSON")
    public abstract val outputFile: RegularFileProperty

    @get:Internal
    @get:Option(option = "strictValidation", description = "Échoue la tâche si des chunks invalides sont détectés")
    public abstract val strictValidation: Property<Boolean>

    @get:Internal
    public abstract val governanceConfig: Property<GovernanceSummaryConfig>

    @get:Internal
    public var lastIngestionReport: IngestionReport? = null

    @get:Internal
    public var chunkValidator: ChunkValidator = ChunkValidator()
        internal set

    @get:Internal
    public var lastExecutor: AgenticExecutor? = null
        private set

    @get:Internal
    public var lastRegisteredTaskNames: List<String> = emptyList()
        private set

    @get:Internal
    public var lastIncrementalReport: IncrementalReport? = null
        private set

    @get:Internal
    public var lastChunkIncrementalReport: ChunkIncrementalReport? = null
        private set

    /**
     * Hook de blocage utilisable par [contracts.vibecoding.registry.ToolRegistry].
     * Retourne `null` tant que l'ingestion n'a pas produit d'executables PRE_HOOK.
     */
    public fun buildEnforcementHook(): EnforcementHook? {
        val executor = lastExecutor ?: return null
        return { toolName, arguments ->
            val result = executor.check(toolName, arguments)
            if (result.allowed) null else formatEnforcementResult(result)
        }
    }

    private fun formatEnforcementResult(result: ExecutionResult): String =
        listOfNotNull(
            result.reason,
            result.ruleId?.let { "ruleId=$it" },
        ).joinToString(" | ")

    init {
        group = "generate"
        description = "Ingest governance EAGER files (AGENT.adoc, INDEX.adoc, BACKLOG.adoc) into AgenticIngestor (in-memory stub)"
        strictValidation.convention(false)
        governanceConfig.convention(GovernanceSummaryConfig())
    }

    @TaskAction
    public fun executeIngest() {
        val root =
            workspaceRoot.asFile.getOrNull()
                ?: error("workspaceRoot must be set")
        val config = governanceConfig.getOrElse(GovernanceSummaryConfig())
        val output =
            when {
                outputFile.asFile.isPresent -> outputFile.asFile.orNull
                config.outputEnabled ->
                    project.layout.buildDirectory
                        .file("reports/ingest-governance.json")
                        .get()
                        .asFile
                else -> null
            }
        executeIngest(root, config, output)
    }

    /**
     * Point d'entrée DDD indépendant des propriétés Gradle.
     * Permet l'appel programmatique depuis [GovernanceEnforcementWirer] et les tests.
     *
     * Version rétrocompatible sans [GovernanceSummaryConfig] : strictValidation est lu
     * depuis la propriété Gradle interne.
     */
    public fun executeIngest(
        root: File,
        output: File?,
    ) {
        val baseConfig = governanceConfig.getOrElse(GovernanceSummaryConfig())
        val config =
            baseConfig.copy(
                strictValidation = strictValidation.getOrElse(false) || baseConfig.strictValidation,
            )
        executeIngest(root, config, output)
    }

    /**
     * Enregistre les artefacts compilés comme tâches Gradle dynamiques.
     * Exposé pour tests et pour câblage dans [CodebasePlugin].
     */
    public fun registerCompiledTasks(executables: List<ExecutableArtifact>): List<String> {
        val registrar = AgenticGradleTaskRegistrar()
        val names = registrar.register(project, executables)
        lastRegisteredTaskNames = names
        return names
    }

    private fun executeIngest(
        root: File,
        config: GovernanceSummaryConfig,
        output: File?,
    ) {
        val scanAgent = ScanAgent()
        val scanned = scanAgent.scan(root)
        val currentSnapshot = GovernanceFileSnapshot.fromScanned(scanned)

        val stateStore =
            JsonGovernanceStateStore(
                project.layout.buildDirectory
                    .file("governance/governance-state.json")
                    .get()
                    .asFile,
            )

        val pathsToIngest: Set<String>
        val incrementalReport: IncrementalReport?

        if (config.incremental) {
            val previous = stateStore.load() ?: GovernanceFileSnapshot.empty()
            val detector = GovernanceFileChangeDetector()
            val diff = detector.diff(previous, currentSnapshot)
            pathsToIngest = diff.pathsToIngest().toSet()
            incrementalReport =
                IncrementalReport(
                    added = diff.added,
                    modified = diff.modified,
                    removed = diff.removed,
                    unchanged = diff.unchanged,
                    skippedDueToIncremental = diff.unchanged,
                )
            log.info(
                "[IngestGovernance] Incremental — added={}, modified={}, removed={}, unchanged={}, toIngest={}",
                diff.added.size,
                diff.modified.size,
                diff.removed.size,
                diff.unchanged.size,
                pathsToIngest.size,
            )
        } else {
            pathsToIngest = scanned.map { it.relativePath }.toSet()
            incrementalReport = null
        }

        val result =
            if (config.incremental && pathsToIngest.isEmpty()) {
                log.info("[IngestGovernance] Incremental mode — no file changes detected, skipping ingestion")
                GovernanceIngestor.IngestResult(IngestionReport(0, 0, 0, 0, 0), null, ChunkSnapshot.empty())
            } else if (config.incremental) {
                GovernanceIngestor(chunkValidator).ingestFiltered(root, pathsToIngest)
            } else {
                GovernanceIngestor(chunkValidator).ingest(root)
            }

        lastIngestionReport = result.report
        lastExecutor = result.executor
        lastIncrementalReport = incrementalReport

        val chunkIncrementalReport: ChunkIncrementalReport? =
            if (config.chunkIncremental) {
                val chunkStateStore =
                    JsonChunkStateStore(
                        project.layout.buildDirectory
                            .file("governance/chunk-state.json")
                            .get()
                            .asFile,
                    )
                val previousChunkSnapshot = chunkStateStore.load() ?: ChunkSnapshot.empty()
                val currentChunkSnapshot = mergeChunkSnapshots(previousChunkSnapshot, result.chunkSnapshot, incrementalReport)
                val chunkDetector = ChunkChangeDetector()
                val chunkDiff = chunkDetector.diff(previousChunkSnapshot, currentChunkSnapshot)
                val report = ChunkIncrementalReport.from(chunkDiff)
                chunkStateStore.save(currentChunkSnapshot)
                log.info(
                    "[IngestGovernance] Chunk Incremental — added={}, modified={}, removed={}, unchanged={}",
                    report.chunksAdded.size,
                    report.chunksModified.size,
                    report.chunksRemoved.size,
                    report.chunksUnchanged.size,
                )
                report
            } else {
                null
            }
        lastChunkIncrementalReport = chunkIncrementalReport

        val taskNames = registerCompiledTasks(result.report.executables)
        if (taskNames.isNotEmpty()) {
            log.info("[IngestGovernance] Registered tasks: {}", taskNames)
        }

        log.info(
            "[IngestGovernance] Report — scanned={}, added={}, skipped={}, modified={}, compiled={}",
            result.report.filesScanned,
            result.report.chunksAdded,
            result.report.chunksSkipped,
            result.report.chunksModified,
            result.report.artifactsCompiled,
        )
        if (result.report.sectionsAdded.isNotEmpty()) {
            log.info("[IngestGovernance] Sections added: {}", result.report.sectionsAdded)
        }
        if (result.report.sectionsTotal.isNotEmpty()) {
            log.info("[IngestGovernance] Sections total: {}", result.report.sectionsTotal)
        }

        stateStore.save(currentSnapshot)

        val effectiveStrict = config.strictValidation || strictValidation.getOrElse(false)
        if (effectiveStrict && result.report.invalidChunks.isNotEmpty()) {
            throw GradleException(
                "IngestGovernance failed strict validation: ${result.report.invalidChunks.size} invalid chunk(s) detected. " +
                    "See report for details (error types: ${result.report.validationErrors.groupingBy { it.errorType }.eachCount()})",
            )
        }

        if (config.outputEnabled && output != null) {
            output.parentFile.mkdirs()
            output.writeText(buildReportJson(result.report, incrementalReport, chunkIncrementalReport), Charsets.UTF_8)
            log.info("[IngestGovernance] Report written to {}", output.absolutePath)
        }
    }

    private fun buildReportJson(
        report: IngestionReport,
        incremental: IncrementalReport? = null,
        chunkIncremental: ChunkIncrementalReport? = null,
    ): String =
        buildString {
            appendLine("{")
            appendLine("  \"filesScanned\": ${report.filesScanned},")
            appendLine("  \"chunksAdded\": ${report.chunksAdded},")
            appendLine("  \"chunksSkipped\": ${report.chunksSkipped},")
            appendLine("  \"chunksModified\": ${report.chunksModified},")
            appendLine("  \"chunksInvalid\": ${report.chunksInvalid},")
            appendLine("  \"artifactsCompiled\": ${report.artifactsCompiled},")
            appendLine("  \"sectionsAdded\": ${mapToJson(report.sectionsAdded)},")
            appendLine("  \"sectionsTotal\": ${mapToJson(report.sectionsTotal)},")
            appendLine("  \"validationErrorsByType\": ${validationErrorsByTypeToJson(report.validationErrors)},")
            appendLine("  \"validationErrors\": ${validationErrorsToJson(report.validationErrors)},")
            appendLine("  \"invalidChunks\": ${invalidChunksToJson(report.invalidChunks)}")
            if (incremental != null) {
                appendLine(",")
                appendLine("  \"incremental\": ${incrementalToJson(incremental)}")
            } else if (chunkIncremental == null) {
                appendLine()
            } else {
                appendLine(",")
            }
            if (chunkIncremental != null) {
                appendLine("  \"chunkIncremental\": ${chunkIncrementalToJson(chunkIncremental)}")
            }
            appendLine("}")
        }

    private fun incrementalToJson(report: IncrementalReport): String =
        buildString {
            appendLine("{")
            appendLine("    \"added\": ${stringListToJson(report.added)},")
            appendLine("    \"modified\": ${stringListToJson(report.modified)},")
            appendLine("    \"removed\": ${stringListToJson(report.removed)},")
            appendLine("    \"unchanged\": ${stringListToJson(report.unchanged)},")
            appendLine("    \"skippedDueToIncremental\": ${stringListToJson(report.skippedDueToIncremental)}")
            append("  }")
        }

    private fun chunkIncrementalToJson(report: ChunkIncrementalReport): String =
        buildString {
            appendLine("{")
            appendLine("    \"chunksAdded\": ${stringListToJson(report.chunksAdded)},")
            appendLine("    \"chunksModified\": ${stringListToJson(report.chunksModified)},")
            appendLine("    \"chunksRemoved\": ${stringListToJson(report.chunksRemoved)},")
            appendLine("    \"chunksUnchanged\": ${stringListToJson(report.chunksUnchanged)}")
            append("  }")
        }

    private fun stringListToJson(list: List<String>): String =
        buildString {
            append("[")
            list.withIndex().forEach { (index, value) ->
                append("\"${escapeJson(value)}\"")
                if (index < list.size - 1) append(", ")
            }
            append("]")
        }

    private fun validationErrorsToJson(errors: List<ChunkValidationError>): String =
        buildString {
            append("[")
            errors.withIndex().forEach { (index, error) ->
                append("{")
                append("\"sourceFile\": \"${escapeJson(error.sourceFile)}\", ")
                append("\"sourceLines\": \"${escapeJson(error.sourceLines)}\", ")
                append("\"lineStart\": ${error.lineStart ?: "null"}, ")
                append("\"lineEnd\": ${error.lineEnd ?: "null"}, ")
                append("\"errorType\": \"${error.errorType.name}\", ")
                append("\"message\": \"${escapeJson(error.message)}\"")
                append("}")
                if (index < errors.size - 1) append(", ")
            }
            append("]")
        }

    private fun validationErrorsByTypeToJson(errors: List<ChunkValidationError>): String =
        buildString {
            val counts = errors.groupingBy { it.errorType }.eachCount()
            append("{")
            val entries = counts.entries.toList()
            for ((index, entry) in entries.withIndex()) {
                append("\"${entry.key.name}\": ${entry.value}")
                if (index < entries.size - 1) append(", ")
            }
            append("}")
        }

    private fun invalidChunksToJson(invalidChunks: List<InvalidChunk>): String =
        buildString {
            append("[")
            invalidChunks.withIndex().forEach { (index, invalidChunk) ->
                append("{")
                append("\"id\": \"${escapeJson(invalidChunk.id)}\", ")
                append("\"sourceFile\": \"${escapeJson(invalidChunk.sourceFile)}\", ")
                append("\"sourceLines\": \"${escapeJson(invalidChunk.sourceLines)}\", ")
                append("\"content\": \"${escapeJson(invalidChunk.content)}\", ")
                append("\"quarantinedAt\": \"${invalidChunk.quarantinedAt}\", ")
                append("\"errors\": ${validationErrorsToJson(invalidChunk.errors)}")
                append("}")
                if (index < invalidChunks.size - 1) append(", ")
            }
            append("]")
        }

    private fun escapeJson(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")

    private fun mapToJson(map: Map<GovernanceSection, Int>): String =
        buildString {
            append("{")
            val entries = map.entries.toList()
            for ((index, entry) in entries.withIndex()) {
                append("\"${entry.key.name}\": ${entry.value}")
                if (index < entries.size - 1) append(", ")
            }
            append("}")
        }

    /**
     * Reconstruit la snapshot de chunks courante en fusionnant l'état précédent
     * avec les chunks nouvellement ingérés.
     *
     * - En mode fichier incrémental : on retire de la snapshot précédente les
     *   chunks des fichiers modifiés/supprimés, puis on ajoute les nouveaux
     *   chunks des fichiers (ré)ingérés. Les fichiers inchangés conservent
     *   leurs chunks précédents.
     * - En mode non-incrémental fichier : tous les fichiers sont réingérés,
     *   la snapshot courante est simplement celle produite par l'ingestor.
     * - En mode chunk incrémental seul (sans fichier incrémental) : tous les
     *   fichiers sont réingérés, la snapshot est celle de l'ingestor.
     */
    private fun mergeChunkSnapshots(
        previous: ChunkSnapshot,
        current: ChunkSnapshot,
        fileIncremental: IncrementalReport?,
    ): ChunkSnapshot {
        if (fileIncremental == null) return current
        val removedPaths = fileIncremental.removed.toSet() + fileIncremental.modified.toSet()
        val kept = previous.entries.filter { it.sourceFile !in removedPaths }
        val merged = kept.associateBy { it.id }.toMutableMap()
        for (entry in current.entries) {
            merged[entry.id] = entry
        }
        return ChunkSnapshot(merged.values.toList())
    }
}
