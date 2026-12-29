package codebase.koog.agentic

public enum class ChunkType {
    RULE,
    CONCEPT,
    PROCEDURE,
    METADATA,
    CONSTRAINT,
}

public enum class TaxonomyVerb {
    GENERER,
    COLLECTER,
    TRANSFORMER,
    DEPLOYER,
    INTERDIRE,
    VALIDER,
}

public enum class DagLevel(
    public val level: Int,
) {
    N0(0),
    N1(1),
    N2(2),
    N3(3),
    N4(4),
    ;

    public companion object {
        public fun fromString(s: String): DagLevel? =
            entries.firstOrNull {
                it.name.equals(s.trim(), ignoreCase = true)
            }
    }
}

public data class AgenticChunk(
    val id: String,
    val sourceFile: String,
    val sourceLines: String,
    val chunkType: ChunkType,
    val content: String,
    val verb: TaxonomyVerb?,
    val domain: String?,
    val dagLevel: DagLevel?,
    val circle: Int?,
    val weight: Double,
    val checksum: String,
)
