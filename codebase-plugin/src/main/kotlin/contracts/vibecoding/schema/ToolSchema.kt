package contracts.vibecoding.schema

/**
 * Sous-ensemble JSON Schema des types d'outils vibecoding.
 *
 * Reimplémentation propre des principes du module `schema` d'AutoDev 4
 * (MPL 2.0, aucun code copié) adaptée à l'API publique de codebase-plugin :
 * seuls les types réellement utilisés par les outils sont modélisés.
 */
public sealed interface ToolFieldType {
    public data class Text(
        val enumValues: List<String> = emptyList(),
        val minLength: Int? = null,
        val maxLength: Int? = null,
        val pattern: String? = null,
        val defaultValue: String? = null,
    ) : ToolFieldType

    public data class Integer(
        val minimum: Long? = null,
        val maximum: Long? = null,
        val defaultValue: Long? = null,
    ) : ToolFieldType

    public data class Decimal(
        val minimum: Double? = null,
        val maximum: Double? = null,
        val defaultValue: Double? = null,
    ) : ToolFieldType

    public data class Bool(
        val defaultValue: Boolean? = null,
    ) : ToolFieldType

    public data class TextList(
        val minItems: Int? = null,
        val maxItems: Int? = null,
    ) : ToolFieldType
}

public data class ToolField(
    val description: String = "",
    val type: ToolFieldType = ToolFieldType.Text(),
    val required: Boolean = false,
)

public data class ToolSchema(
    val fields: Map<String, ToolField> = emptyMap(),
    val allowUnknownFields: Boolean = false,
) {
    public fun requiredFields(): Set<String> = fields.filterValues { it.required }.keys

    public fun field(name: String): ToolField? = fields[name]

    public companion object {
        public val ANY: ToolSchema = ToolSchema(allowUnknownFields = true)
    }
}
