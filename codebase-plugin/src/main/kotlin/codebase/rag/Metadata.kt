package codebase.rag

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import java.time.Instant

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
@JsonSubTypes(
    JsonSubTypes.Type(value = QuizMetadata::class, name = "Quiz"),
    JsonSubTypes.Type(value = PlanMetadata::class, name = "Plan"),
    JsonSubTypes.Type(value = PDFMetadata::class, name = "PDF"),
)
public sealed class Metadata {
    public abstract val source: String
    public abstract val type: String
    public abstract val version: String
    public abstract val generatedAt: String // ISO 8601 string
    public abstract val model: String
    public abstract val dependencies: List<String>

    public companion object {
        private val mapper: ObjectMapper =
            ObjectMapper()
                .registerKotlinModule()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)

        public fun fromJson(json: String): Metadata =
            try {
                mapper.readValue(json)
            } catch (e: Exception) {
                // Fallback for unknown metadata types from other boroughs
                val node = mapper.readTree(json)
                UnknownMetadata(
                    source = node.get("source")?.textValue() ?: "",
                    version = node.get("version")?.textValue() ?: "",
                    generatedAt = node.get("generatedAt")?.textValue() ?: "",
                    model = node.get("model")?.textValue() ?: "",
                    dependencies = node.get("dependencies")?.map { it.textValue() } ?: emptyList(),
                    type = node.get("type")?.textValue() ?: "Unknown",
                )
            }

        public fun fromFile(file: java.io.File): Metadata = fromJson(file.readText())

        public fun now(): String = Instant.now().toString()
    }
}

public data class QuizMetadata(
    override val source: String,
    override val version: String,
    override val generatedAt: String,
    override val model: String,
    override val dependencies: List<String>,
    val questions: Int,
    val bareme: Int = 20,
    val dureeMax: String = "30min",
) : Metadata() {
    override val type: String = "Quiz"
}

public data class PlanMetadata(
    override val source: String,
    override val version: String,
    override val generatedAt: String,
    override val model: String,
    override val dependencies: List<String>,
    val epics: Int,
    val totalPoints: Int,
    val classification: String,
    val estimatedSessions: String,
) : Metadata() {
    override val type: String = "Plan"
}

public data class PDFMetadata(
    override val source: String,
    override val version: String,
    override val generatedAt: String,
    override val model: String,
    override val dependencies: List<String>,
    val pages: Int,
    val taille: String = "",
    val sourceCorpus: String = "",
) : Metadata() {
    override val type: String = "PDF"
}

public data class UnknownMetadata(
    override val source: String,
    override val version: String,
    override val generatedAt: String,
    override val model: String,
    override val dependencies: List<String>,
    override val type: String,
) : Metadata()
