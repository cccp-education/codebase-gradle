package codebase.koog.llm.stream

/**
 * Stateful, line-oriented Server-Sent Events decoder.
 *
 * Lines are fed incrementally via [feed]; a blank line dispatches the accumulated
 * event (nothing is dispatched when both data and event name are absent). Lines
 * starting with `:` are comments, unknown fields are ignored, a line without
 * `:` is a field with an empty value, and a trailing `\r` is stripped so CRLF
 * streams decode identically.
 */
public class SseDecoder {
    private var eventName: String? = null
    private var idValue: String? = null
    private val dataLines: MutableList<String> = mutableListOf()

    /**
     * Feeds a single line and returns every event completed by this line.
     */
    public fun feed(line: String): List<SseEvent> {
        val normalized = line.removeSuffix("\r")
        if (normalized.isEmpty()) {
            return dispatch()
        }
        if (normalized.startsWith(":")) {
            return emptyList()
        }
        val separator = normalized.indexOf(':')
        val field: String
        val rawValue: String
        if (separator >= 0) {
            field = normalized.substring(0, separator)
            rawValue = normalized.substring(separator + 1)
        } else {
            field = normalized
            rawValue = ""
        }
        val value = rawValue.removePrefix(" ")
        when (field) {
            "event" -> eventName = value
            "data" -> dataLines.add(value)
            "id" -> idValue = value
            else -> Unit
        }
        return emptyList()
    }

    /**
     * Flushes a trailing pending event when data was received without a final
     * blank line.
     */
    public fun finish(): List<SseEvent> {
        if (dataLines.isEmpty()) {
            reset()
            return emptyList()
        }
        return dispatch()
    }

    private fun dispatch(): List<SseEvent> {
        val data = dataLines.joinToString("\n")
        val event = eventName
        val id = idValue
        if (data.isEmpty() && event == null) {
            reset()
            return emptyList()
        }
        val dispatched = SseEvent(event = event, data = data, id = id)
        reset()
        return listOf(dispatched)
    }

    private fun reset() {
        eventName = null
        idValue = null
        dataLines.clear()
    }
}

/**
 * Convenience entry point parsing a whole SSE payload.
 */
public object SseParser {
    /**
     * Parses [text] line by line and flushes the trailing pending event.
     */
    public fun parse(text: String): List<SseEvent> {
        val decoder = SseDecoder()
        val events = mutableListOf<SseEvent>()
        for (line in text.lineSequence()) {
            events.addAll(decoder.feed(line))
        }
        events.addAll(decoder.finish())
        return events
    }
}
