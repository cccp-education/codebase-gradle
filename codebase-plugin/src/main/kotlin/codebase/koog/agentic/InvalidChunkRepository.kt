package codebase.koog.agentic

import java.time.Instant

/**
 * Représentation d'un chunk invalide mis en quarantaine.
 */
public data class InvalidChunk(
    val id: String,
    val sourceFile: String,
    val sourceLines: String,
    val content: String,
    val errors: List<ChunkValidationError>,
    val quarantinedAt: Instant,
)

/**
 * Port DDD de stockage des chunks invalides.
 */
public interface InvalidChunkRepository {
    public suspend fun insertQuarantine(
        chunk: AgenticChunk,
        errors: List<ChunkValidationError>,
    ): Boolean

    public suspend fun listQuarantined(limit: Int = 100): List<InvalidChunk>

    public suspend fun countQuarantined(): Int

    public suspend fun initSchema() {}
}
