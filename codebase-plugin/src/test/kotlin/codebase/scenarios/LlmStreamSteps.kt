package codebase.scenarios

import codebase.koog.llm.stream.ModelStreamChunk
import codebase.koog.llm.stream.ModelStreamRequest
import codebase.koog.llm.stream.SseDecoder
import codebase.koog.llm.stream.SseEvent
import codebase.koog.llm.stream.SseModelStream
import codebase.koog.llm.stream.SseTransport
import codebase.koog.llm.stream.StreamProtocol
import codebase.koog.llm.stream.StreamingTextCollector
import io.cucumber.java.Before
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LlmStreamSteps {
    private var decoder: SseDecoder = SseDecoder()
    private var events: MutableList<SseEvent> = mutableListOf()
    private var transportLines: Map<String, List<String>> = emptyMap()
    private var chunks: List<ModelStreamChunk> = emptyList()
    private var requestProtocol: StreamProtocol? = null

    @Before("@llm_stream")
    fun reset() {
        decoder = SseDecoder()
        events = mutableListOf()
        transportLines = emptyMap()
        chunks = emptyList()
        requestProtocol = null
    }

    @Given("a fresh llm stream SSE decoder")
    fun `fresh sse decoder`() {
        decoder = SseDecoder()
        events = mutableListOf()
    }

    @When("llm stream SSE line {string} is fed")
    fun `feed sse line`(line: String) {
        events.addAll(decoder.feed(line))
    }

    @Given("an injectable llm stream transport returns for protocol {string} the SSE lines:")
    fun `transport returns lines`(
        protocol: String,
        lines: String,
    ) {
        transportLines = transportLines + (protocol to lines.lines())
    }

    @When("the llm stream runs a request for protocol {string}")
    fun `run stream request`(protocol: String) {
        val streamProtocol = StreamProtocol.valueOf(protocol)
        val transport =
            SseTransport { request ->
                requestProtocol = request.protocol
                transportLines.getValue(request.protocol.name).asSequence()
            }
        val stream = SseModelStream(transport)
        chunks =
            stream
                .stream(ModelStreamRequest(protocol = streamProtocol, model = "test-model", prompt = "test-prompt"))
                .toList()
    }

    @Then("the llm stream SSE event count is {int}")
    fun `sse event count`(expected: Int) {
        assertEquals(expected, events.size)
    }

    @Then("the llm stream SSE event {int} has event {string}")
    fun `sse event name`(
        index: Int,
        expected: String,
    ) {
        assertEquals(expected, events[index].event)
    }

    @Then("the llm stream SSE event {int} has {int} data lines")
    fun `sse event data line count`(
        index: Int,
        expected: Int,
    ) {
        assertEquals(expected, events[index].data.split("\n").size)
    }

    @Then("the llm stream SSE event {int} data line {int} is {string}")
    fun `sse event data line`(
        eventIndex: Int,
        lineIndex: Int,
        expected: String,
    ) {
        assertEquals(expected, events[eventIndex].data.split("\n")[lineIndex])
    }

    @Then("the llm stream chunk count is {int}")
    fun `chunk count`(expected: Int) {
        assertEquals(expected, chunks.size)
    }

    @Then("the llm stream chunk {int} is a text delta {string}")
    fun `chunk is text delta`(
        index: Int,
        expected: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.TextDelta, "expected text delta at $index")
        assertEquals(expected, chunk.text)
    }

    @Then("the llm stream chunk {int} is a reasoning delta {string}")
    fun `chunk is reasoning delta`(
        index: Int,
        expected: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.ReasoningDelta, "expected reasoning delta at $index")
        assertEquals(expected, chunk.text)
    }

    @Then("the llm stream chunk {int} is done with stop reason {string}")
    fun `chunk is done`(
        index: Int,
        expected: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.Done, "expected done at $index")
        assertEquals(expected, chunk.stopReason)
    }

    @Then("the llm stream chunk {int} is a retryable error {string}")
    fun `chunk is retryable error`(
        index: Int,
        expected: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.Error, "expected error at $index")
        assertEquals(expected, chunk.message)
        assertEquals(true, chunk.retryable)
    }

    @Then("the llm stream chunk {int} is a tool call with id {string} and name {string}")
    fun `chunk is tool call with name`(
        index: Int,
        expectedId: String,
        expectedName: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.ToolCallDelta, "expected tool call at $index")
        assertEquals(expectedId, chunk.id)
        assertEquals(expectedName, chunk.name)
    }

    @Then("the llm stream chunk {int} is a tool call with id {string} and arguments {string}")
    fun `chunk is tool call with arguments`(
        index: Int,
        expectedId: String,
        expectedArguments: String,
    ) {
        val chunk = assertNotNull(chunks[index] as? ModelStreamChunk.ToolCallDelta, "expected tool call at $index")
        assertEquals(expectedId, chunk.id)
        assertEquals(expectedArguments, chunk.argumentsDelta)
    }

    @Then("the llm stream collected text is {string}")
    fun `collected text`(expected: String) {
        assertEquals(expected, StreamingTextCollector.collectText(chunks))
    }

    @Then("the llm stream transport request protocol was {string}")
    fun `transport request protocol`(expected: String) {
        assertEquals(expected, requestProtocol?.name)
    }
}
