package codebase.koog

import contracts.vibecoding.schema.ToolArgumentsResult
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import contracts.vibecoding.schema.ToolSchemaValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolSchemaValidatorTest {
    private fun valid(result: ToolArgumentsResult): ToolArgumentsResult.Valid = result as? ToolArgumentsResult.Valid ?: error("expected Valid, got $result")

    private fun invalid(result: ToolArgumentsResult): ToolArgumentsResult.Invalid =
        result as? ToolArgumentsResult.Invalid ?: error("expected Invalid, got $result")

    @Test
    fun `missing required field is reported with its path`() {
        val schema = ToolSchema(mapOf("path" to ToolField("path", ToolFieldType.Text(), required = true)))

        val result = invalid(ToolSchemaValidator.validate(schema, JsonObject(emptyMap())))

        assertEquals(listOf("path"), result.violations.map { it.path })
        assertTrue(
            result.violations
                .single()
                .message
                .contains("required"),
        )
    }

    @Test
    fun `unknown field is rejected by default`() {
        val schema = ToolSchema(mapOf("path" to ToolField("path", ToolFieldType.Text(), required = true)))

        val result =
            invalid(
                ToolSchemaValidator.validate(
                    schema,
                    JsonObject(mapOf("path" to JsonPrimitive("a.txt"), "extra" to JsonPrimitive("1"))),
                ),
            )

        assertEquals("extra", result.violations.single().path)
        assertTrue(
            result.violations
                .single()
                .message
                .contains("unknown field"),
        )
    }

    @Test
    fun `unknown field is kept when schema allows unknown fields`() {
        val raw = JsonObject(mapOf("anything" to JsonPrimitive("kept")))

        val result = valid(ToolSchemaValidator.validate(ToolSchema.ANY, raw))

        assertEquals("kept", (result.arguments.getValue("anything") as JsonPrimitive).content)
    }

    @Test
    fun `optional field default is inserted without mutating raw arguments`() {
        val schema =
            ToolSchema(
                mapOf(
                    "path" to ToolField("path", ToolFieldType.Text(defaultValue = ".")),
                ),
            )
        val raw = JsonObject(emptyMap())

        val result = valid(ToolSchemaValidator.validate(schema, raw))

        assertEquals(".", (result.arguments.getValue("path") as JsonPrimitive).content)
        assertTrue(raw.isEmpty(), "raw arguments must stay untouched")
    }

    @Test
    fun `integer is coerced from a string and range checked`() {
        val schema =
            ToolSchema(
                mapOf("count" to ToolField("count", ToolFieldType.Integer(minimum = 1, maximum = 10), required = true)),
            )
        val raw = JsonObject(mapOf("count" to JsonPrimitive("7")))

        val result = valid(ToolSchemaValidator.validate(schema, raw))

        assertEquals("7", (result.arguments.getValue("count") as JsonPrimitive).content)
        assertEquals("7", (raw.getValue("count") as JsonPrimitive).content)
    }

    @Test
    fun `integer rejects out of range and non numeric values`() {
        val schema =
            ToolSchema(
                mapOf("count" to ToolField("count", ToolFieldType.Integer(minimum = 1, maximum = 10), required = true)),
            )

        val tooBig = invalid(ToolSchemaValidator.validate(schema, JsonObject(mapOf("count" to JsonPrimitive("11")))))
        val notNumber = invalid(ToolSchemaValidator.validate(schema, JsonObject(mapOf("count" to JsonPrimitive("abc")))))

        assertTrue(
            tooBig.violations
                .single()
                .message
                .contains("<= 10"),
        )
        assertTrue(
            notNumber.violations
                .single()
                .message
                .contains("expected integer"),
        )
    }

    @Test
    fun `decimal and boolean are coerced from strings`() {
        val schema =
            ToolSchema(
                mapOf(
                    "ratio" to ToolField("ratio", ToolFieldType.Decimal(minimum = 0.0, maximum = 1.0), required = true),
                    "strict" to ToolField("strict", ToolFieldType.Bool(), required = true),
                ),
            )

        val result =
            valid(
                ToolSchemaValidator.validate(
                    schema,
                    JsonObject(mapOf("ratio" to JsonPrimitive("0.5"), "strict" to JsonPrimitive("true"))),
                ),
            )

        assertEquals("0.5", (result.arguments.getValue("ratio") as JsonPrimitive).content)
        assertEquals("true", (result.arguments.getValue("strict") as JsonPrimitive).content)
    }

    @Test
    fun `text constraints enum pattern and length are enforced`() {
        val schema =
            ToolSchema(
                mapOf(
                    "mode" to
                        ToolField(
                            "mode",
                            ToolFieldType.Text(enumValues = listOf("fast", "full"), minLength = 4, maxLength = 4),
                            required = true,
                        ),
                    "branch" to ToolField("branch", ToolFieldType.Text(pattern = "^[a-z-]+$"), required = true),
                ),
            )

        val badEnum =
            invalid(
                ToolSchemaValidator.validate(
                    schema,
                    JsonObject(mapOf("mode" to JsonPrimitive("slow"), "branch" to JsonPrimitive("main"))),
                ),
            )
        val badPattern =
            invalid(
                ToolSchemaValidator.validate(
                    schema,
                    JsonObject(mapOf("mode" to JsonPrimitive("fast"), "branch" to JsonPrimitive("Main"))),
                ),
            )

        assertEquals("mode", badEnum.violations.single().path)
        assertEquals("branch", badPattern.violations.single().path)
    }

    @Test
    fun `text list validates items and bounds`() {
        val schema =
            ToolSchema(
                mapOf("tags" to ToolField("tags", ToolFieldType.TextList(minItems = 1, maxItems = 2), required = true)),
            )

        val ok =
            valid(
                ToolSchemaValidator.validate(
                    schema,
                    JsonObject(mapOf("tags" to JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"))))),
                ),
            )
        val tooMany =
            invalid(
                ToolSchemaValidator.validate(
                    schema,
                    JsonObject(
                        mapOf("tags" to JsonArray(listOf(JsonPrimitive("a"), JsonPrimitive("b"), JsonPrimitive("c")))),
                    ),
                ),
            )

        assertEquals(2, (ok.arguments.getValue("tags") as JsonArray).size)
        assertTrue(
            tooMany.violations
                .single()
                .message
                .contains("at most 2"),
        )
    }
}
