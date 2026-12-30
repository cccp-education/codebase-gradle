package codebase.koog.llm.stream

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Decodes OpenAI Responses API SSE events into model stream chunks.
 *
 * Unknown event types, unknown item types and malformed JSON are ignored (an
 * empty list is returned); decoding never throws.
 */
public class OpenAiResponsesStreamDecoder : StreamChunkDecoder {
    override fun decode(event: SseEvent): List<ModelStreamChunk> {
        val root = parseObject(event.data) ?: return emptyList()
        val type = root.stringField("type") ?: return emptyList()
        return when (type) {
            "response.output_text.delta" -> textDelta(root)
            "response.reasoning_summary_text.delta", "response.reasoning_text.delta" -> reasoningDelta(root)
            "response.function_call_arguments.delta" -> functionCallArgumentsDelta(root)
            "response.output_item.added" -> outputItemAdded(root)
            "response.completed" -> completed(root)
            "error", "response.failed" -> error(root)
            else -> emptyList()
        }
    }

    private fun textDelta(root: JsonObject): List<ModelStreamChunk> {
        val delta = root.stringField("delta") ?: return emptyList()
        return listOf(ModelStreamChunk.TextDelta(delta))
    }

    private fun reasoningDelta(root: JsonObject): List<ModelStreamChunk> {
        val delta = root.stringField("delta") ?: return emptyList()
        return listOf(ModelStreamChunk.ReasoningDelta(delta))
    }

    private fun functionCallArgumentsDelta(root: JsonObject): List<ModelStreamChunk> {
        val id = root.stringField("item_id") ?: root.stringField("call_id") ?: ""
        val delta = root.stringField("delta") ?: ""
        return listOf(ModelStreamChunk.ToolCallDelta(id = id, name = null, argumentsDelta = delta))
    }

    private fun outputItemAdded(root: JsonObject): List<ModelStreamChunk> {
        val item = root.objField("item") ?: return emptyList()
        if (item.stringField("type") != "function_call") {
            return emptyList()
        }
        val id = item.stringField("call_id") ?: item.stringField("id") ?: ""
        val name = item.stringField("name")
        return listOf(ModelStreamChunk.ToolCallDelta(id = id, name = name, argumentsDelta = ""))
    }

    private fun completed(root: JsonObject): List<ModelStreamChunk> {
        val response = root.objField("response") ?: return listOf(ModelStreamChunk.Done(stopReason = null))
        val status = response.stringField("status") ?: "completed"
        return listOf(ModelStreamChunk.Done(stopReason = status))
    }

    private fun error(root: JsonObject): List<ModelStreamChunk> {
        val message =
            root.objField("error")?.stringField("message")
                ?: root.objField("response")?.objField("error")?.stringField("message")
                ?: "stream error"
        return listOf(ModelStreamChunk.Error(message = message, retryable = true))
    }
}

private fun parseObject(data: String): JsonObject? =
    try {
        Json.parseToJsonElement(data) as? JsonObject
    } catch (_: Exception) {
        null
    }

private fun JsonObject.stringField(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

private fun JsonObject.objField(key: String): JsonObject? = this[key] as? JsonObject
