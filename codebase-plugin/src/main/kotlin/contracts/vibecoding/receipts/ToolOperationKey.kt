package contracts.vibecoding.receipts

import contracts.vibecoding.registry.ToolEffect
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.nio.file.Paths
import java.security.MessageDigest

public data class ToolOperationKey(
    val subject: String,
    val target: String,
    val toolName: String,
    val toolVersion: String,
    val effect: ToolEffect,
    val signature: String,
    val operationId: String = "",
) {
    public fun sameNamespace(other: ToolOperationKey): Boolean =
        subject == other.subject &&
            target == other.target &&
            toolName == other.toolName &&
            toolVersion == other.toolVersion &&
            effect == other.effect &&
            operationId == other.operationId

    public companion object {
        public fun of(
            subject: String,
            target: String,
            toolName: String,
            toolVersion: String,
            effect: ToolEffect,
            arguments: JsonObject,
            operationId: String = "",
        ): ToolOperationKey {
            val normalizedTarget = normalizeTarget(target)
            val canonical = canonicalJson(arguments)
            val signature = sha256Hex("${effect.name}|$canonical")
            return ToolOperationKey(subject, normalizedTarget, toolName, toolVersion, effect, signature, operationId)
        }

        private fun normalizeTarget(target: String): String =
            try {
                Paths.get(target).normalize().toString()
            } catch (_: Exception) {
                target
            }

        private fun canonicalJson(element: JsonElement): String =
            when (element) {
                is JsonObject ->
                    element.keys.sorted().joinToString(prefix = "{", postfix = "}", separator = ",") { key ->
                        "${JsonPrimitive(key)}:${canonicalJson(element.getValue(key))}"
                    }
                is JsonArray -> element.joinToString(prefix = "[", postfix = "]", separator = ",") { canonicalJson(it) }
                is JsonPrimitive -> element.toString()
            }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
        }
    }
}
