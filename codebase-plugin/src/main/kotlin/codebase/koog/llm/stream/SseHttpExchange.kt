package codebase.koog.llm.stream

import java.net.http.HttpRequest

/**
 * Injectable HTTP exchange port backing [HttpSseTransport].
 *
 * The pure domain never performs network I/O: production wires [JdkHttpExchange]
 * while tests inject a fake implementation.
 */
public fun interface SseHttpExchange {
    public fun send(request: HttpRequest): SseHttpResponse
}
