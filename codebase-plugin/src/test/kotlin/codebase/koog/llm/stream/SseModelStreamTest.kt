package codebase.koog.llm.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SseModelStreamTest {
    private fun transportOf(lines: List<String>): SseTransport = SseTransport { lines.asSequence() }

    @Test
    fun `openai responses stream yields ordered text deltas ending with done`() {
        val lines =
            listOf(
                "event: response.output_text.delta",
                """data: {"type":"response.output_text.delta","delta":"Hello "}""",
                "",
                """data: {"type":"response.output_text.delta","delta":"world"}""",
                "",
                """data: {"type":"response.completed","response":{"status":"completed"}}""",
                "",
            )
        val stream = SseModelStream(transportOf(lines))
        val request = ModelStreamRequest(StreamProtocol.OPENAI_RESPONSES, "model", "prompt")

        val chunks = stream.stream(request).toList()

        assertEquals(
            listOf(
                ModelStreamChunk.TextDelta("Hello "),
                ModelStreamChunk.TextDelta("world"),
                ModelStreamChunk.Done(stopReason = "completed"),
            ),
            chunks,
        )
        assertEquals("Hello world", StreamingTextCollector.collectText(chunks))
    }

    @Test
    fun `anthropic messages stream yields text thinking and done with stop reason`() {
        val lines =
            listOf(
                "event: content_block_delta",
                """data: {"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"plan"}}""",
                "",
                "event: content_block_delta",
                """data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"answer"}}""",
                "",
                "event: message_delta",
                """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""",
                "",
                "event: message_stop",
                """data: {"type":"message_stop"}""",
                "",
            )
        val stream = SseModelStream(transportOf(lines))
        val request = ModelStreamRequest(StreamProtocol.ANTHROPIC_MESSAGES, "claude", "prompt")

        val chunks = stream.stream(request).toList()

        assertEquals(
            listOf(
                ModelStreamChunk.ReasoningDelta("plan"),
                ModelStreamChunk.TextDelta("answer"),
                ModelStreamChunk.Done(stopReason = "end_turn"),
            ),
            chunks,
        )
    }

    @Test
    fun `trailing event without blank line is flushed by finish`() {
        val lines =
            listOf(
                """data: {"type":"response.output_text.delta","delta":"tail"}""",
            )
        val stream = SseModelStream(transportOf(lines))
        val request = ModelStreamRequest(StreamProtocol.OPENAI_RESPONSES, "model", "prompt")

        val chunks = stream.stream(request).toList()

        assertEquals(listOf(ModelStreamChunk.TextDelta("tail")), chunks)
    }

    @Test
    fun `empty stream yields no chunks`() {
        val stream = SseModelStream(transportOf(emptyList()))
        val request = ModelStreamRequest(StreamProtocol.OPENAI_RESPONSES, "model", "prompt")

        assertTrue(stream.stream(request).toList().isEmpty())
    }

    @Test
    fun `collector concatenates text deltas and ignores other chunk kinds`() {
        val chunks =
            listOf(
                ModelStreamChunk.TextDelta("a"),
                ModelStreamChunk.ReasoningDelta("r"),
                ModelStreamChunk.ToolCallDelta(id = "t", name = "tool", argumentsDelta = "{}"),
                ModelStreamChunk.TextDelta("b"),
                ModelStreamChunk.Done(stopReason = "end_turn"),
            )

        assertEquals("ab", StreamingTextCollector.collectText(chunks))
        assertEquals("", StreamingTextCollector.collectText(emptyList()))
    }

    @Test
    fun `decoder state does not leak across stream calls on the same instance`() {
        val lines =
            listOf(
                """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}""",
                "",
                """data: {"type":"message_stop"}""",
                "",
            )
        val stream = SseModelStream(transportOf(lines))
        val request = ModelStreamRequest(StreamProtocol.ANTHROPIC_MESSAGES, "claude", "prompt")

        assertEquals(listOf(ModelStreamChunk.Done(stopReason = "end_turn")), stream.stream(request).toList())
        assertEquals(listOf(ModelStreamChunk.Done(stopReason = "end_turn")), stream.stream(request).toList())
    }
}
