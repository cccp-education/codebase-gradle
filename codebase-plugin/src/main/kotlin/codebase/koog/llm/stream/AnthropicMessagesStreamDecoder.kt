package codebase.koog.llm.stream

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Decodes Anthropic Messages API SSE events into model stream chunks.
 *
 * The decoder remembers the `message_delta` stop reason and emits a single
 * [ModelStreamChunk.Done] on `message_stop`. It is stateful and must be created
 * fresh per stream. The JSON `type` field is authoritative when present, with
 * the SSE event name as fallback. Unknown event types and malformed JSON are
 * ignored (an empty list is returned); decoding never throws.
 */
public class AnthropicMessagesStreamDecoder : StreamChunkDecoder {
    private var rememberedStopReason: String? = null

    override fun decode(event: SseEvent): List<ModelStreamChunk> {
        val root = parseAnthropicObject(event.data) ?: return emptyList()
        val type = root.stringField("type") ?: event.event ?: return emptyList()
        return when (type) {
            "content_block_delta" -> contentBlockDelta(root)
            "content_block_start" -> contentBlockStart(root)
            "message_delta" -> messageDelta(root)
            "message_stop" -> listOf(ModelStreamChunk.Done(stopReason = rememberedStopReason))
            "error" -> error(root)
            else -> emptyList()
        }
    }

    private fun contentBlockDelta(root: JsonObject): List<ModelStreamChunk> {
        val delta = root.objField("delta") ?: return emptyList()
        return when (delta.stringField("type")) {
            "text_delta" -> delta.stringField("text")?.let { text -> listOf(ModelStreamChunk.TextDelta(text)) } ?: emptyList()
            "thinking_delta" ->
                delta.stringField("thinking")?.let { text -> listOf(ModelStreamChunk.ReasoningDelta(text)) } ?: emptyList()
            "input_json_delta" -> inputJsonDelta(root, delta)
            else -> emptyList()
        }
    }

    private fun inputJsonDelta(
        root: JsonObject,
        delta: JsonObject,
    ): List<ModelStreamChunk> {
        val index = root.stringField("index") ?: "0"
        val partial = delta.stringField("partial_json") ?: ""
        return listOf(
            ModelStreamChunk.ToolCallDelta(
                id = "block-$index",
                name = null,
                argumentsDelta = partial,
            ),
        )
    }

    private fun contentBlockStart(root: JsonObject): List<ModelStreamChunk> {
        val block = root.objField("content_block") ?: return emptyList()
        if (block.stringField("type") != "tool_use") {
            return emptyList()
        }
        val id = block.stringField("id") ?: ""
        val name = block.stringField("name")
        return listOf(ModelStreamChunk.ToolCallDelta(id = id, name = name, argumentsDelta = ""))
    }

    private fun messageDelta(root: JsonObject): List<ModelStreamChunk> {
        val delta = root.objField("delta")
        val stopReason = delta?.stringField("stop_reason")
        if (stopReason != null) {
            rememberedStopReason = stopReason
        }
        return emptyList()
    }

    private fun error(root: JsonObject): List<ModelStreamChunk> {
        val message = root.objField("error")?.stringField("message") ?: "stream error"
        return listOf(ModelStreamChunk.Error(message = message, retryable = true))
    }
}

private fun parseAnthropicObject(data: String): JsonObject? =
    try {
        Json.parseToJsonElement(data) as? JsonObject
    } catch (_: Exception) {
        null
    }

private fun JsonObject.stringField(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content

private fun JsonObject.objField(key: String): JsonObject? = this[key] as? JsonObject
