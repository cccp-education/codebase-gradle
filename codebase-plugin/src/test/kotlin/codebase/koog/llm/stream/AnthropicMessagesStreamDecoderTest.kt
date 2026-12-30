package codebase.koog.llm.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnthropicMessagesStreamDecoderTest {
    private fun decode(
        decoder: AnthropicMessagesStreamDecoder,
        data: String,
        event: String? = null,
    ): List<ModelStreamChunk> = decoder.decode(SseEvent(event = event, data = data))

    @Test
    fun `text delta maps to a text delta`() {
        val chunks =
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hello"}}""",
            )

        assertEquals(listOf(ModelStreamChunk.TextDelta("Hello")), chunks)
    }

    @Test
    fun `thinking delta maps to a reasoning delta`() {
        val chunks =
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"type":"content_block_delta","index":0,"delta":{"type":"thinking_delta","thinking":"hmm"}}""",
            )

        assertEquals(listOf(ModelStreamChunk.ReasoningDelta("hmm")), chunks)
    }

    @Test
    fun `input json delta maps to a tool call delta with a stable block id`() {
        val chunks =
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"type":"content_block_delta","index":2,"delta":{"type":"input_json_delta","partial_json":"{\"a\":1}"}}""",
            )

        assertEquals(listOf(ModelStreamChunk.ToolCallDelta(id = "block-2", name = null, argumentsDelta = "{\"a\":1}")), chunks)
    }

    @Test
    fun `content block start tool use maps to a tool call delta with name`() {
        val chunks =
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"read_file"}}""",
            )

        assertEquals(listOf(ModelStreamChunk.ToolCallDelta(id = "toolu_1", name = "read_file", argumentsDelta = "")), chunks)
        assertTrue(
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
            ).isEmpty(),
        )
    }

    @Test
    fun `message delta remembers stop reason and message stop emits done`() {
        val decoder = AnthropicMessagesStreamDecoder()

        val deltaChunks =
            decode(
                decoder,
                """{"type":"message_delta","delta":{"stop_reason":"end_turn"}}""",
            )
        val stopChunks = decode(decoder, """{"type":"message_stop"}""")

        assertTrue(deltaChunks.isEmpty())
        assertEquals(listOf(ModelStreamChunk.Done(stopReason = "end_turn")), stopChunks)
    }

    @Test
    fun `message stop without remembered stop reason emits done with null`() {
        val chunks = decode(AnthropicMessagesStreamDecoder(), """{"type":"message_stop"}""")

        assertEquals(listOf(ModelStreamChunk.Done(stopReason = null)), chunks)
    }

    @Test
    fun `error maps to a retryable error`() {
        val chunks =
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"type":"error","error":{"type":"overloaded_error","message":"overloaded"}}""",
            )

        assertEquals(listOf(ModelStreamChunk.Error(message = "overloaded", retryable = true)), chunks)
        assertEquals(
            listOf(ModelStreamChunk.Error(message = "stream error", retryable = true)),
            decode(AnthropicMessagesStreamDecoder(), """{"type":"error"}"""),
        )
    }

    @Test
    fun `event name is used when the json type is absent and unknown or malformed payloads are ignored`() {
        val byEvent =
            decode(
                AnthropicMessagesStreamDecoder(),
                """{"delta":{"type":"text_delta","text":"via event"}}""",
                event = "content_block_delta",
            )

        assertEquals(listOf(ModelStreamChunk.TextDelta("via event")), byEvent)
        assertTrue(decode(AnthropicMessagesStreamDecoder(), """{"type":"ping"}""").isEmpty())
        assertTrue(decode(AnthropicMessagesStreamDecoder(), "not json").isEmpty())
        assertTrue(decode(AnthropicMessagesStreamDecoder(), "[]").isEmpty())
    }
}
