package codebase.rag

public data class AnonymizationRequest(
    val sourcePath: String,
    val content: String,
    val targetFormat: String,
)

public data class AnonymizationResult(
    val anonymizedContent: String,
    val confidenceScore: Double,
    val detectedPiiCategories: List<String>,
    val replacedCount: Int,
    val summary: String,
)

public data class PiiCategory(
    val name: String,
    val level: Int,
    val examples: List<String>,
)

public enum class SensitivityLevel(
    public val level: Int,
    public val label: String,
) {
    PUBLIC(0, "niveau 0 — public"),
    INTERNAL(1, "niveau 1 — interne"),
    CONFIDENTIAL(2, "niveau 2 — confidentiel"),
    RESTRICTED(3, "niveau 3 — restreint"),
    SECRET(4, "niveau 4 — secret RGPD"),
    ;

    public companion object {
        public fun fromLevel(level: Int): SensitivityLevel = entries.firstOrNull { it.level == level } ?: PUBLIC
    }
}
