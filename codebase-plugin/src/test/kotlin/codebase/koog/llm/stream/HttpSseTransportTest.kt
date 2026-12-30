package codebase.koog.llm.stream

import org.junit.jupiter.api.Test
import java.net.http.HttpRequest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HttpSseTransportTest {
    private class CapturingExchange(
        private val response: SseHttpResponse,
    ) : SseHttpExchange {
        val requests: MutableList<HttpRequest> = mutableListOf()

        override fun send(request: HttpRequest): SseHttpResponse {
            requests.add(request)
            return response
        }
    }

    private fun openAiRequest(): ModelStreamRequest =
        ModelStreamRequest(
            protocol = StreamProtocol.OPENAI_RESPONSES,
            model = "gpt-test",
            prompt = "hello",
        )

    @Test
    fun `openai responses lines stream ordered text deltas and done through the transport`() {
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
        val exchange = CapturingExchange(SseHttpResponse(statusCode = 200, bodyLines = lines))
        val transport = HttpSseTransport(exchange, "https://api.openai.com/v1/", { "test-key" })

        val chunks = SseModelStream(transport).stream(openAiRequest()).toList()

        assertEquals(
            listOf(
                ModelStreamChunk.TextDelta("Hello "),
                ModelStreamChunk.TextDelta("world"),
                ModelStreamChunk.Done(stopReason = "completed"),
            ),
            chunks,
        )
        val captured = exchange.requests.single()
        assertEquals("https://api.openai.com/v1/responses", captured.uri().toString())
        assertEquals("Bearer test-key", captured.headers().firstValue("Authorization").orElse(null))
        assertEquals("application/json", captured.headers().firstValue("Content-Type").orElse(null))
    }

    @Test
    fun `anthropic messages lines stream text and done with protocol headers`() {
        val lines =
            listOf(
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
        val exchange = CapturingExchange(SseHttpResponse(statusCode = 200, bodyLines = lines))
        val transport = HttpSseTransport(exchange, "https://api.anthropic.com/v1", { "test-key" })
        val request =
            ModelStreamRequest(
                protocol = StreamProtocol.ANTHROPIC_MESSAGES,
                model = "claude-test",
                prompt = "hi",
            )

        val chunks = SseModelStream(transport).stream(request).toList()

        assertEquals(
            listOf(
                ModelStreamChunk.TextDelta("answer"),
                ModelStreamChunk.Done(stopReason = "end_turn"),
            ),
            chunks,
        )
        val captured = exchange.requests.single()
        assertEquals("https://api.anthropic.com/v1/messages", captured.uri().toString())
        assertEquals("test-key", captured.headers().firstValue("x-api-key").orElse(null))
        assertEquals("2023-06-01", captured.headers().firstValue("anthropic-version").orElse(null))
    }

    @Test
    fun `non 2xx response throws with status and first body line but no secret`() {
        val exchange =
            CapturingExchange(
                SseHttpResponse(statusCode = 401, bodyLines = listOf("invalid api key", "second line")),
            )
        val transport = HttpSseTransport(exchange, "https://api.openai.com/v1", { "super-secret-key" })

        val error =
            assertFailsWith<IllegalStateException> {
                SseModelStream(transport).stream(openAiRequest()).toList()
            }

        val message = error.message ?: ""
        assertTrue(message.contains("401"), "status code must be in '$message'")
        assertTrue(message.contains("invalid api key"), "first line must be in '$message'")
        assertFalse(message.contains("second line"), "only the first line must be echoed")
        assertFalse(message.contains("super-secret-key"), "secret must never be echoed in '$message'")
    }

    @Test
    fun `null api key provider omits the authorization header`() {
        val exchange = CapturingExchange(SseHttpResponse(statusCode = 200, bodyLines = emptyList()))
        val transport = HttpSseTransport(exchange, "https://api.openai.com/v1", { null })

        val lines = transport.open(openAiRequest()).toList()

        assertTrue(lines.isEmpty())
        val captured = exchange.requests.single()
        assertFalse(captured.headers().firstValue("Authorization").isPresent)
        assertEquals("https://api.openai.com/v1/responses", captured.uri().toString())
    }

    @Test
    fun `LlmStreamResolver create returns a stream wired to the injected exchange`() {
        val lines =
            listOf(
                """data: {"type":"response.output_text.delta","delta":"wired"}""",
                "",
                """data: {"type":"response.completed","response":{"status":"completed"}}""",
                "",
            )
        val exchange = CapturingExchange(SseHttpResponse(statusCode = 200, bodyLines = lines))
        val stream =
            LlmStreamResolver.create(
                protocol = StreamProtocol.OPENAI_RESPONSES,
                baseUrl = "https://api.openai.com/v1",
                apiKeyProvider = { protocol -> if (protocol == StreamProtocol.OPENAI_RESPONSES) "test-key" else null },
                exchange = exchange,
            )

        val chunks = stream.stream(openAiRequest()).toList()

        assertEquals(
            listOf(
                ModelStreamChunk.TextDelta("wired"),
                ModelStreamChunk.Done(stopReason = "completed"),
            ),
            chunks,
        )
        val captured = exchange.requests.single()
        assertEquals("https://api.openai.com/v1/responses", captured.uri().toString())
        assertEquals("Bearer test-key", captured.headers().firstValue("Authorization").orElse(null))
    }

    @Test
    fun `non 2xx error truncates the first body line to 200 characters`() {
        val longLine = "x".repeat(300)
        val exchange =
            CapturingExchange(SseHttpResponse(statusCode = 500, bodyLines = listOf(longLine)))
        val transport = HttpSseTransport(exchange, "https://api.openai.com/v1", { "test-key" })

        val error =
            assertFailsWith<IllegalStateException> {
                transport.open(openAiRequest()).toList()
            }

        assertEquals("LLM stream HTTP 500: ${"x".repeat(200)}", error.message)
    }
}
