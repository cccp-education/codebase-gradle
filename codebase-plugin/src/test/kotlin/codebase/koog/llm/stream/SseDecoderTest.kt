package codebase.koog.llm.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SseDecoderTest {
    @Test
    fun `event and data are dispatched on a blank line`() {
        val decoder = SseDecoder()

        assertTrue(decoder.feed("event: response.output_text.delta").isEmpty())
        assertTrue(decoder.feed("data: {\"delta\":\"hi\"}").isEmpty())
        assertTrue(decoder.feed("id: 42").isEmpty())
        val events = decoder.feed("")

        assertEquals(
            listOf(SseEvent(event = "response.output_text.delta", data = "{\"delta\":\"hi\"}", id = "42")),
            events,
        )
    }

    @Test
    fun `multiple data lines are joined with newlines`() {
        val decoder = SseDecoder()

        decoder.feed("data: line one")
        decoder.feed("data: line two")
        decoder.feed("data: line three")
        val events = decoder.feed("")

        assertEquals(listOf(SseEvent(event = null, data = "line one\nline two\nline three", id = null)), events)
    }

    @Test
    fun `comment lines are ignored`() {
        val decoder = SseDecoder()

        assertTrue(decoder.feed(": keep-alive comment").isEmpty())
        decoder.feed("data: payload")
        val events = decoder.feed("")

        assertEquals(listOf(SseEvent(event = null, data = "payload", id = null)), events)
    }

    @Test
    fun `CRLF line endings decode the same as LF`() {
        val decoder = SseDecoder()

        decoder.feed("event: ping\r")
        decoder.feed("data: pong\r")
        val events = decoder.feed("\r")

        assertEquals(listOf(SseEvent(event = "ping", data = "pong", id = null)), events)
    }

    @Test
    fun `a line without colon is a field with an empty value`() {
        val decoder = SseDecoder()

        decoder.feed("data: first")
        decoder.feed("event")
        val events = decoder.feed("")

        assertEquals(listOf(SseEvent(event = "", data = "first", id = null)), events)
    }

    @Test
    fun `unknown fields are ignored`() {
        val decoder = SseDecoder()

        decoder.feed("retry: 1000")
        decoder.feed("data: kept")
        val events = decoder.feed("")

        assertEquals(listOf(SseEvent(event = null, data = "kept", id = null)), events)
    }

    @Test
    fun `finish dispatches a trailing pending event`() {
        val decoder = SseDecoder()

        decoder.feed("event: done")
        decoder.feed("data: trailing")

        assertEquals(listOf(SseEvent(event = "done", data = "trailing", id = null)), decoder.finish())
        assertTrue(decoder.finish().isEmpty())
    }

    @Test
    fun `blank line without data or event name dispatches nothing`() {
        val decoder = SseDecoder()

        assertTrue(decoder.feed("").isEmpty())
        decoder.feed("id: orphan")
        assertTrue(decoder.feed("").isEmpty())
    }

    @Test
    fun `SseParser parse handles multiple events and trailing data`() {
        val payload =
            listOf(
                "event: a",
                "data: one",
                "",
                ": comment",
                "data: two",
                "data: three",
                "",
                "data: tail",
            ).joinToString("\n")

        val events = SseParser.parse(payload)

        assertEquals(
            listOf(
                SseEvent(event = "a", data = "one", id = null),
                SseEvent(event = null, data = "two\nthree", id = null),
                SseEvent(event = null, data = "tail", id = null),
            ),
            events,
        )
    }
}
