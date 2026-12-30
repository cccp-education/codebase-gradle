package codebase.koog.llm.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OpenAiResponsesStreamDecoderTest {
    private val decoder = OpenAiResponsesStreamDecoder()

    private fun decode(data: String): List<ModelStreamChunk> = decoder.decode(SseEvent(data = data))

    @Test
    fun `output text delta maps to a text delta`() {
        val chunks = decode("""{"type":"response.output_text.delta","delta":"Hello"}""")

        assertEquals(listOf(ModelStreamChunk.TextDelta("Hello")), chunks)
    }

    @Test
    fun `reasoning summary and reasoning text deltas map to reasoning deltas`() {
        val summary = decode("""{"type":"response.reasoning_summary_text.delta","delta":"think"}""")
        val reasoning = decode("""{"type":"response.reasoning_text.delta","delta":"more"}""")

        assertEquals(listOf(ModelStreamChunk.ReasoningDelta("think")), summary)
        assertEquals(listOf(ModelStreamChunk.ReasoningDelta("more")), reasoning)
    }

    @Test
    fun `function call arguments delta uses item id then call id then empty fallback`() {
        val byItem = decode("""{"type":"response.function_call_arguments.delta","item_id":"item_1","call_id":"call_1","delta":"{"}""")
        val byCall = decode("""{"type":"response.function_call_arguments.delta","call_id":"call_9","delta":"}"}""")
        val fallback = decode("""{"type":"response.function_call_arguments.delta","delta":"x"}""")

        assertEquals(listOf(ModelStreamChunk.ToolCallDelta(id = "item_1", name = null, argumentsDelta = "{")), byItem)
        assertEquals(listOf(ModelStreamChunk.ToolCallDelta(id = "call_9", name = null, argumentsDelta = "}")), byCall)
        assertEquals(listOf(ModelStreamChunk.ToolCallDelta(id = "", name = null, argumentsDelta = "x")), fallback)
    }

    @Test
    fun `output item added function call maps to a tool call delta with name`() {
        val chunks =
            decode(
                """{"type":"response.output_item.added","item":{"type":"function_call","call_id":"call_7","name":"read_file"}}""",
            )

        assertEquals(listOf(ModelStreamChunk.ToolCallDelta(id = "call_7", name = "read_file", argumentsDelta = "")), chunks)
        assertTrue(decode("""{"type":"response.output_item.added","item":{"type":"message"}}""").isEmpty())
    }

    @Test
    fun `response completed maps to done with status and tolerates a missing response`() {
        val withStatus = decode("""{"type":"response.completed","response":{"status":"incomplete"}}""")
        val withoutStatus = decode("""{"type":"response.completed","response":{}}""")
        val withoutResponse = decode("""{"type":"response.completed"}""")

        assertEquals(listOf(ModelStreamChunk.Done(stopReason = "incomplete")), withStatus)
        assertEquals(listOf(ModelStreamChunk.Done(stopReason = "completed")), withoutStatus)
        assertEquals(listOf(ModelStreamChunk.Done(stopReason = null)), withoutResponse)
    }

    @Test
    fun `error and response failed map to a retryable error`() {
        val rootError = decode("""{"type":"error","error":{"message":"boom"}}""")
        val failed = decode("""{"type":"response.failed","response":{"error":{"message":"bad"}}}""")
        val fallback = decode("""{"type":"error"}""")

        assertEquals(listOf(ModelStreamChunk.Error(message = "boom", retryable = true)), rootError)
        assertEquals(listOf(ModelStreamChunk.Error(message = "bad", retryable = true)), failed)
        assertEquals(listOf(ModelStreamChunk.Error(message = "stream error", retryable = true)), fallback)
    }

    @Test
    fun `unknown events and malformed json are ignored`() {
        assertTrue(decode("""{"type":"response.created"}""").isEmpty())
        assertTrue(decode("""{"type":"response.output_text.delta"}""").isEmpty())
        assertTrue(decode("not json").isEmpty())
        assertTrue(decode("[]").isEmpty())
    }
}
