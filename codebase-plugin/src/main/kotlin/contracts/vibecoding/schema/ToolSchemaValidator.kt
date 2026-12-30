package contracts.vibecoding.schema

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

public data class SchemaViolation(
    val path: String,
    val message: String,
)

public sealed interface ToolArgumentsResult {
    public data class Valid(
        val arguments: JsonObject,
    ) : ToolArgumentsResult

    public data class Invalid(
        val violations: List<SchemaViolation>,
    ) : ToolArgumentsResult
}

/**
 * Valide et normalise les arguments bruts d'un appel d'outil contre un
 * [ToolSchema].
 *
 * - les arguments d'origine ne sont jamais mutés (la coercition écrit dans une copie) ;
 * - les champs optionnels avec valeur par défaut sont insérés si absents ;
 * - les champs inconnus sont rejetés sauf `allowUnknownFields = true` ;
 * - coercition tolérante (LLM) : `"42"` → `42`, `"true"` → `true`, nombres → texte.
 */
public object ToolSchemaValidator {
    public fun validate(
        schema: ToolSchema,
        raw: JsonObject,
    ): ToolArgumentsResult {
        val violations = mutableListOf<SchemaViolation>()
        val coerced = LinkedHashMap<String, JsonElement>()

        raw.keys
            .filter { it !in schema.fields }
            .sorted()
            .forEach { key ->
                if (schema.allowUnknownFields) {
                    coerced[key] = raw.getValue(key)
                } else {
                    violations.add(SchemaViolation(key, "unknown field '$key'"))
                }
            }

        for ((name, field) in schema.fields) {
            val value = raw[name]
            if (value == null || value is JsonNull) {
                if (field.required) {
                    violations.add(SchemaViolation(name, "required field '$name' is missing"))
                } else {
                    defaultValue(field.type)?.let { coerced[name] = it }
                }
                continue
            }
            coerce(name, field.type, value, violations)?.let { coerced[name] = it }
        }

        return if (violations.isEmpty()) {
            ToolArgumentsResult.Valid(JsonObject(coerced))
        } else {
            ToolArgumentsResult.Invalid(violations)
        }
    }

    private fun defaultValue(type: ToolFieldType): JsonElement? =
        when (type) {
            is ToolFieldType.Text -> type.defaultValue?.let { JsonPrimitive(it) }
            is ToolFieldType.Integer -> type.defaultValue?.let { JsonPrimitive(it) }
            is ToolFieldType.Decimal -> type.defaultValue?.let { JsonPrimitive(it) }
            is ToolFieldType.Bool -> type.defaultValue?.let { JsonPrimitive(it) }
            is ToolFieldType.TextList -> null
        }

    private fun coerce(
        name: String,
        type: ToolFieldType,
        value: JsonElement,
        violations: MutableList<SchemaViolation>,
    ): JsonElement? =
        when (type) {
            is ToolFieldType.Text -> coerceText(name, type, value, violations)
            is ToolFieldType.Integer -> coerceInteger(name, type, value, violations)
            is ToolFieldType.Decimal -> coerceDecimal(name, type, value, violations)
            is ToolFieldType.Bool -> coerceBool(name, type, value, violations)
            is ToolFieldType.TextList -> coerceTextList(name, type, value, violations)
        }

    private fun coerceText(
        name: String,
        type: ToolFieldType.Text,
        value: JsonElement,
        violations: MutableList<SchemaViolation>,
    ): JsonElement? {
        val primitive = value as? JsonPrimitive
        if (primitive == null) {
            violations.add(SchemaViolation(name, "expected text"))
            return null
        }
        val text = primitive.content
        if (type.enumValues.isNotEmpty() && text !in type.enumValues) {
            violations.add(SchemaViolation(name, "must be one of ${type.enumValues}"))
            return null
        }
        if (type.minLength != null && text.length < type.minLength) {
            violations.add(SchemaViolation(name, "length must be >= ${type.minLength}"))
            return null
        }
        if (type.maxLength != null && text.length > type.maxLength) {
            violations.add(SchemaViolation(name, "length must be <= ${type.maxLength}"))
            return null
        }
        if (type.pattern != null && !matchesPattern(type.pattern, text, name, violations)) {
            return null
        }
        return JsonPrimitive(text)
    }

    private fun matchesPattern(
        pattern: String,
        text: String,
        name: String,
        violations: MutableList<SchemaViolation>,
    ): Boolean {
        val regex =
            try {
                Regex(pattern)
            } catch (e: IllegalArgumentException) {
                violations.add(SchemaViolation(name, "invalid pattern '$pattern': ${e.message}"))
                return false
            }
        if (!regex.containsMatchIn(text)) {
            violations.add(SchemaViolation(name, "must match pattern '$pattern'"))
            return false
        }
        return true
    }

    private fun coerceInteger(
        name: String,
        type: ToolFieldType.Integer,
        value: JsonElement,
        violations: MutableList<SchemaViolation>,
    ): JsonElement? {
        val primitive = value as? JsonPrimitive
        if (primitive == null) {
            violations.add(SchemaViolation(name, "expected integer"))
            return null
        }
        val number = primitive.content.toLongOrNull()
        if (number == null) {
            violations.add(SchemaViolation(name, "expected integer"))
            return null
        }
        if (type.minimum != null && number < type.minimum) {
            violations.add(SchemaViolation(name, "must be >= ${type.minimum}"))
            return null
        }
        if (type.maximum != null && number > type.maximum) {
            violations.add(SchemaViolation(name, "must be <= ${type.maximum}"))
            return null
        }
        return JsonPrimitive(number)
    }

    private fun coerceDecimal(
        name: String,
        type: ToolFieldType.Decimal,
        value: JsonElement,
        violations: MutableList<SchemaViolation>,
    ): JsonElement? {
        val primitive = value as? JsonPrimitive
        if (primitive == null) {
            violations.add(SchemaViolation(name, "expected decimal"))
            return null
        }
        val number = primitive.content.toDoubleOrNull()
        if (number == null || number.isNaN() || number.isInfinite()) {
            violations.add(SchemaViolation(name, "expected decimal"))
            return null
        }
        if (type.minimum != null && number < type.minimum) {
            violations.add(SchemaViolation(name, "must be >= ${type.minimum}"))
            return null
        }
        if (type.maximum != null && number > type.maximum) {
            violations.add(SchemaViolation(name, "must be <= ${type.maximum}"))
            return null
        }
        return JsonPrimitive(number)
    }

    private fun coerceBool(
        name: String,
        type: ToolFieldType.Bool,
        value: JsonElement,
        violations: MutableList<SchemaViolation>,
    ): JsonElement? {
        val primitive = value as? JsonPrimitive
        if (primitive == null) {
            violations.add(SchemaViolation(name, "expected boolean"))
            return null
        }
        val boolean =
            when (primitive.content.lowercase()) {
                "true" -> true
                "false" -> false
                else -> null
            }
        if (boolean == null) {
            violations.add(SchemaViolation(name, "expected boolean"))
            return null
        }
        return JsonPrimitive(boolean)
    }

    private fun coerceTextList(
        name: String,
        type: ToolFieldType.TextList,
        value: JsonElement,
        violations: MutableList<SchemaViolation>,
    ): JsonElement? {
        val array = value as? JsonArray
        if (array == null) {
            violations.add(SchemaViolation(name, "expected list of text"))
            return null
        }
        if (type.minItems != null && array.size < type.minItems) {
            violations.add(SchemaViolation(name, "must contain at least ${type.minItems} items"))
            return null
        }
        if (type.maxItems != null && array.size > type.maxItems) {
            violations.add(SchemaViolation(name, "must contain at most ${type.maxItems} items"))
            return null
        }
        val items = mutableListOf<JsonElement>()
        for (element in array) {
            val primitive = element as? JsonPrimitive
            if (primitive == null) {
                violations.add(SchemaViolation(name, "expected list of text"))
                return null
            }
            items.add(JsonPrimitive(primitive.content))
        }
        return JsonArray(items)
    }
}
