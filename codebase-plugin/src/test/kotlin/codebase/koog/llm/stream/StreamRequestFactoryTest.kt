package codebase.koog.llm.stream

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamRequestFactoryTest {
    private fun parseBody(request: ModelStreamRequest): JsonObject = Json.parseToJsonElement(StreamRequestFactory.jsonBody(request)).jsonObject

    @Test
    fun `openai responses body includes model input stream and omits absent optional fields`() {
        val body =
            parseBody(
                ModelStreamRequest(
                    protocol = StreamProtocol.OPENAI_RESPONSES,
                    model = "gpt-test",
                    prompt = "hello",
                ),
            )

        assertEquals("gpt-test", body.getValue("model").jsonPrimitive.content)
        assertEquals("hello", body.getValue("input").jsonPrimitive.content)
        assertTrue(
            body
                .getValue("stream")
                .jsonPrimitive.content
                .toBoolean(),
        )
        assertFalse(body.containsKey("instructions"))
        assertFalse(body.containsKey("max_output_tokens"))
    }

    @Test
    fun `openai responses body includes instructions and max output tokens when provided`() {
        val body =
            parseBody(
                ModelStreamRequest(
                    protocol = StreamProtocol.OPENAI_RESPONSES,
                    model = "gpt-test",
                    prompt = "hello",
                    systemPrompt = "be brief",
                    maxTokens = 256,
                ),
            )

        assertEquals("be brief", body.getValue("instructions").jsonPrimitive.content)
        assertEquals("256", body.getValue("max_output_tokens").jsonPrimitive.content)
    }

    @Test
    fun `anthropic messages body defaults max tokens to 1024 and wraps prompt in user message`() {
        val body =
            parseBody(
                ModelStreamRequest(
                    protocol = StreamProtocol.ANTHROPIC_MESSAGES,
                    model = "claude-test",
                    prompt = "hi",
                ),
            )

        assertEquals("claude-test", body.getValue("model").jsonPrimitive.content)
        assertEquals("1024", body.getValue("max_tokens").jsonPrimitive.content)
        assertTrue(
            body
                .getValue("stream")
                .jsonPrimitive.content
                .toBoolean(),
        )
        val message =
            body
                .getValue("messages")
                .jsonArray
                .single()
                .jsonObject
        assertEquals("user", message.getValue("role").jsonPrimitive.content)
        assertEquals("hi", message.getValue("content").jsonPrimitive.content)
        assertFalse(body.containsKey("system"))
    }

    @Test
    fun `anthropic messages body includes system and custom max tokens when provided`() {
        val body =
            parseBody(
                ModelStreamRequest(
                    protocol = StreamProtocol.ANTHROPIC_MESSAGES,
                    model = "claude-test",
                    prompt = "hi",
                    systemPrompt = "system text",
                    maxTokens = 2048,
                ),
            )

        assertEquals("2048", body.getValue("max_tokens").jsonPrimitive.content)
        assertEquals("system text", body.getValue("system").jsonPrimitive.content)
    }

    @Test
    fun `endpoint url trims trailing slashes and appends the protocol path`() {
        assertEquals(
            "https://api.openai.com/v1/responses",
            StreamRequestFactory.endpointUrl("https://api.openai.com/v1", StreamProtocol.OPENAI_RESPONSES),
        )
        assertEquals(
            "https://api.openai.com/v1/responses",
            StreamRequestFactory.endpointUrl("https://api.openai.com/v1/", StreamProtocol.OPENAI_RESPONSES),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            StreamRequestFactory.endpointUrl("https://api.anthropic.com/v1///", StreamProtocol.ANTHROPIC_MESSAGES),
        )
    }

    @Test
    fun `openai http request uses POST content type and bearer authorization`() {
        val request =
            StreamRequestFactory.httpRequest(
                request =
                    ModelStreamRequest(
                        protocol = StreamProtocol.OPENAI_RESPONSES,
                        model = "gpt-test",
                        prompt = "hello",
                    ),
                baseUrl = "https://api.openai.com/v1/",
                apiKey = "test-key",
            )

        assertEquals("POST", request.method())
        assertEquals("https://api.openai.com/v1/responses", request.uri().toString())
        assertEquals("application/json", request.headers().firstValue("Content-Type").orElse(null))
        assertEquals("Bearer test-key", request.headers().firstValue("Authorization").orElse(null))
    }

    @Test
    fun `openai http request omits authorization when api key is null or blank`() {
        for (apiKey in listOf(null, "", "   ")) {
            val request =
                StreamRequestFactory.httpRequest(
                    request =
                        ModelStreamRequest(
                            protocol = StreamProtocol.OPENAI_RESPONSES,
                            model = "gpt-test",
                            prompt = "hello",
                        ),
                    baseUrl = "https://api.openai.com/v1",
                    apiKey = apiKey,
                )

            assertFalse(
                request.headers().firstValue("Authorization").isPresent,
                "expected no Authorization header for api key '$apiKey'",
            )
        }
    }

    @Test
    fun `anthropic http request sends x-api-key and anthropic version`() {
        val request =
            StreamRequestFactory.httpRequest(
                request =
                    ModelStreamRequest(
                        protocol = StreamProtocol.ANTHROPIC_MESSAGES,
                        model = "claude-test",
                        prompt = "hi",
                    ),
                baseUrl = "https://api.anthropic.com/v1/",
                apiKey = "test-key",
            )

        assertEquals("POST", request.method())
        assertEquals("https://api.anthropic.com/v1/messages", request.uri().toString())
        assertEquals("application/json", request.headers().firstValue("Content-Type").orElse(null))
        assertEquals("test-key", request.headers().firstValue("x-api-key").orElse(null))
        assertEquals("2023-06-01", request.headers().firstValue("anthropic-version").orElse(null))
        assertFalse(request.headers().firstValue("Authorization").isPresent)
    }

    @Test
    fun `anthropic http request omits x-api-key when key is null but keeps anthropic version`() {
        val request =
            StreamRequestFactory.httpRequest(
                request =
                    ModelStreamRequest(
                        protocol = StreamProtocol.ANTHROPIC_MESSAGES,
                        model = "claude-test",
                        prompt = "hi",
                    ),
                baseUrl = "https://api.anthropic.com/v1",
                apiKey = null,
            )

        assertFalse(request.headers().firstValue("x-api-key").isPresent)
        assertEquals("2023-06-01", request.headers().firstValue("anthropic-version").orElse(null))
    }
}
