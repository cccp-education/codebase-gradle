package codebase.koog.llm.stream

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Production [SseHttpExchange] backed by the JDK [HttpClient].
 *
 * The body is read eagerly into lines with a 10-second connect timeout. This is
 * a phase-1 trade-off: the whole response is buffered before decoding so the
 * line sequence can be returned without owning a network stream lifecycle.
 */
public class JdkHttpExchange(
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
) : SseHttpExchange {
    override fun send(request: HttpRequest): SseHttpResponse {
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val lines =
            response
                .body()
                .bufferedReader()
                .use { reader -> reader.lineSequence().toList() }
        return SseHttpResponse(statusCode = response.statusCode(), bodyLines = lines)
    }
}
