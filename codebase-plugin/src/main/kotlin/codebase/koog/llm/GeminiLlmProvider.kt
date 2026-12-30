package codebase.koog.llm

import codebase.rag.GeminiConfig
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

// LANGCHAIN4J-COMPLEMENT: adapter — Gemini chat provider; Koog Google client is 1.3.0-beta and beta ai.koog deps need a pilot decision (D5)

/**
 * Production Gemini provider wired through [GeminiConfig].
 *
 * ABSOLUTE RULE: the API key is never logged (INFO only, key excluded).
 */
public class GeminiLlmProvider(
    private val config: GeminiConfig,
) : LlmProvider {
    private val log = LoggerFactory.getLogger(GeminiLlmProvider::class.java)

    private val model: GoogleAiGeminiChatModel by lazy {
        val apiKey = config.resolveApiKey()
        log.info("[GeminiLlmProvider] Creating Gemini chat model: model={}, baseUrl={}", config.model, config.baseUrl)
        GoogleAiGeminiChatModel
            .builder()
            .apiKey(apiKey)
            .modelName(config.model)
            .build()
    }

    override suspend fun call(prompt: String): String {
        log.info("[GeminiLlmProvider] Calling Gemini: model={}, promptLength={}", config.model, prompt.length)
        val response =
            withContext(Dispatchers.IO) {
                model.chat(prompt)
            }
        log.info("[GeminiLlmProvider] Gemini response received: length={}", response.length)
        return response
    }
}
