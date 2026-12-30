package codebase.scenarios

import codebase.koog.llm.stream.LlmStreamResolver
import codebase.koog.llm.stream.ModelStreamChunk
import codebase.koog.llm.stream.ModelStreamRequest
import codebase.koog.llm.stream.SseHttpExchange
import codebase.koog.llm.stream.SseHttpResponse
import codebase.koog.llm.stream.StreamProtocol
import codebase.koog.llm.stream.StreamRequestFactory
import codebase.koog.llm.stream.StreamingTextCollector
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.http.HttpRequest
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LlmStreamWiringSteps {
    private var request: ModelStreamRequest =
        ModelStreamRequest(
            protocol = StreamProtocol.OPENAI_RESPONSES,
            model = "model",
            prompt = "prompt",
        )
    private var body: JsonObject? = null
    private var httpRequest: HttpRequest? = null
    private var responseStatus: Int = 200
    private var responseLines: List<String> = emptyList()
    private var capturedRequests: MutableList<HttpRequest> = mutableListOf()
    private var chunks: List<ModelStreamChunk> = emptyList()
    private var failure: IllegalStateException? = null

    @Before("@llm_stream_wiring")
    fun reset() {
        request =
            ModelStreamRequest(
                protocol = StreamProtocol.OPENAI_RESPONSES,
                model = "model",
                prompt = "prompt",
            )
        body = null
        httpRequest = null
        responseStatus = 200
        responseLines = emptyList()
        capturedRequests = mutableListOf()
        chunks = emptyList()
        failure = null
    }

    private fun parsedBody(): JsonObject = assertNotNull(body, "expected a built request body")

    private fun builtHttpRequest(): HttpRequest = assertNotNull(httpRequest, "expected a built HTTP request")

    private fun capturedRequest(): HttpRequest = assertNotNull(capturedRequests.singleOrNull(), "expected exactly one captured HTTP request")

    @Given("a llm stream wiring request for protocol {string} with model {string} and prompt {string}")
    fun `build request`(
        protocol: String,
        model: String,
        prompt: String,
    ) {
        request =
            ModelStreamRequest(
                protocol = StreamProtocol.valueOf(protocol),
                model = model,
                prompt = prompt,
            )
    }

    @Given("the llm stream wiring request has system prompt {string}")
    fun `request system prompt`(systemPrompt: String) {
        request = request.copy(systemPrompt = systemPrompt)
    }

    @Given("the llm stream wiring request has max tokens {int}")
    fun `request max tokens`(maxTokens: Int) {
        request = request.copy(maxTokens = maxTokens)
    }

    @When("the llm stream wiring builds the request body")
    fun `build body`() {
        body = Json.parseToJsonElement(StreamRequestFactory.jsonBody(request)).jsonObject
    }

    @Then("the llm stream wiring body text field {string} is {string}")
    fun `body text field`(
        field: String,
        expected: String,
    ) {
        assertEquals(expected, parsedBody().getValue(field).jsonPrimitive.content)
    }

    @Then("the llm stream wiring body int field {string} is {int}")
    fun `body int field`(
        field: String,
        expected: Int,
    ) {
        assertEquals(expected.toString(), parsedBody().getValue(field).jsonPrimitive.content)
    }

    @Then("the llm stream wiring body boolean field {string} is {word}")
    fun `body boolean field`(
        field: String,
        expected: String,
    ) {
        assertEquals(
            expected.toBooleanStrict(),
            parsedBody()
                .getValue(field)
                .jsonPrimitive.content
                .toBooleanStrict(),
        )
    }

    @Then("the llm stream wiring body has no field {string}")
    fun `body has no field`(field: String) {
        assertFalse(parsedBody().containsKey(field), "expected no field '$field'")
    }

    @Then("the llm stream wiring body has a user message with content {string}")
    fun `body user message`(expectedContent: String) {
        val message =
            parsedBody()
                .getValue("messages")
                .jsonArray
                .single()
                .jsonObject
        assertEquals("user", message.getValue("role").jsonPrimitive.content)
        assertEquals(expectedContent, message.getValue("content").jsonPrimitive.content)
    }

    @When("the llm stream wiring builds an HTTP request against base url {string} with api key {string}")
    fun `build http request`(
        baseUrl: String,
        apiKey: String,
    ) {
        httpRequest = StreamRequestFactory.httpRequest(request, baseUrl, apiKey)
    }

    @Then("the llm stream wiring HTTP request method is {string}")
    fun `http request method`(expected: String) {
        assertEquals(expected, builtHttpRequest().method())
    }

    @Then("the llm stream wiring HTTP request URI is {string}")
    fun `http request uri`(expected: String) {
        assertEquals(expected, builtHttpRequest().uri().toString())
    }

    @Then("the llm stream wiring HTTP request header {string} is {string}")
    fun `http request header`(
        name: String,
        expected: String,
    ) {
        assertEquals(expected, builtHttpRequest().headers().firstValue(name).orElse(null))
    }

    @Then("the llm stream wiring HTTP request has no header {string}")
    fun `http request no header`(name: String) {
        assertFalse(builtHttpRequest().headers().firstValue(name).isPresent, "expected no header '$name'")
    }

    @Given("a llm stream wiring fake exchange returns status {int} with SSE lines:")
    fun `fake exchange returns`(
        status: Int,
        lines: String,
    ) {
        responseStatus = status
        responseLines = lines.lines()
    }

    @When("the llm stream wiring resolver streams protocol {string} against base url {string} with api key {string}")
    fun `resolver streams`(
        protocol: String,
        baseUrl: String,
        apiKey: String,
    ) {
        val streamProtocol = StreamProtocol.valueOf(protocol)
        val exchange =
            SseHttpExchange { sent ->
                capturedRequests.add(sent)
                SseHttpResponse(statusCode = responseStatus, bodyLines = responseLines)
            }
        val stream = LlmStreamResolver.create(streamProtocol, baseUrl, { apiKey }, exchange)
        try {
            chunks = stream.stream(request).toList()
            failure = null
        } catch (exception: IllegalStateException) {
            chunks = emptyList()
            failure = exception
        }
    }

    @Then("the llm stream wiring chunk count is {int}")
    fun `chunk count`(expected: Int) {
        assertEquals(expected, chunks.size)
    }

    @Then("the llm stream wiring chunk {int} is a text delta {string}")
    fun `chunk is text delta`(
        index: Int,
        expected: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.TextDelta, "expected text delta at $index")
        assertEquals(expected, chunk.text)
    }

    @Then("the llm stream wiring chunk {int} is done with stop reason {string}")
    fun `chunk is done`(
        index: Int,
        expected: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.Done, "expected done at $index")
        assertEquals(expected, chunk.stopReason)
    }

    @Then("the llm stream wiring collected text is {string}")
    fun `collected text`(expected: String) {
        assertEquals(expected, StreamingTextCollector.collectText(chunks))
    }

    @Then("the llm stream wiring captured URI is {string}")
    fun `captured uri`(expected: String) {
        assertEquals(expected, capturedRequest().uri().toString())
    }

    @Then("the llm stream wiring captured header {string} is {string}")
    fun `captured header`(
        name: String,
        expected: String,
    ) {
        assertEquals(expected, capturedRequest().headers().firstValue(name).orElse(null))
    }

    @Then("the llm stream wiring stream failed with HTTP error")
    fun `stream failed`() {
        assertTrue(chunks.isEmpty(), "expected no chunks when the HTTP status is an error")
        val error = assertNotNull(failure, "expected an IllegalStateException")
        assertTrue(error.message.orEmpty().startsWith("LLM stream HTTP "), "unexpected message '${error.message}'")
    }

    @Then("the llm stream wiring failure message contains {string}")
    fun `failure message contains`(fragment: String) {
        val message = assertNotNull(failure, "expected an IllegalStateException").message.orEmpty()
        assertTrue(message.contains(fragment), "expected '$fragment' in '$message'")
    }

    @Then("the llm stream wiring failure message does not contain {string}")
    fun `failure message does not contain`(fragment: String) {
        val message = assertNotNull(failure, "expected an IllegalStateException").message.orEmpty()
        assertFalse(message.contains(fragment), "expected no '$fragment' in '$message'")
    }
}
