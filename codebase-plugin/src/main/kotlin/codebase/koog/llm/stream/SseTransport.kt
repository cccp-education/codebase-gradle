package codebase.koog.llm.stream

/**
 * Port opening a line stream for [request].
 *
 * The transport owns all I/O and network concerns; the domain only consumes
 * lines. Exceptions thrown by [open] or while iterating its lines propagate to
 * the caller of [SseModelStream.stream].
 */
public fun interface SseTransport {
    public fun open(request: ModelStreamRequest): Sequence<String>
}
