package codebase.koog.expert

import dev.langchain4j.model.ollama.OllamaChatModel
import dev.langchain4j.service.AiServices
import dev.langchain4j.service.SystemMessage
import dev.langchain4j.service.UserMessage
import java.time.Duration

// LANGCHAIN4J-COMPLEMENT: legacy expert AiServices bridge — re-evaluate against Koog (CB-DOCTRINE-2)
public interface ExpertAgent {
    @SystemMessage(
        """
        {{systemPrompt}}
        """,
    )
    @UserMessage(
        """
        Task type: {{request.subtaskType}}
        Expected output format: {{request.expectedOutputFormat}}
        Validation criteria: {{request.validationCriteria}}
        
        Context:
        {{request.context}}
        
        Prompt:
        {{request.prompt}}
        
        Return ONLY the requested output. No additional text.
        """,
    )
    public fun call(request: ExpertCallRequest): ExpertCallResponse
}

public object ExpertAgentFactory {
    private val log = System.err

    public fun create(
        registration: ExpertRegistration,
        systemPrompt: String,
    ): ExpertAgent =
        try {
            val model =
                OllamaChatModel
                    .builder()
                    .baseUrl(registration.baseUrl)
                    .modelName(registration.modelName)
                    .timeout(Duration.ofSeconds(registration.timeoutSeconds))
                    .build()

            val agent =
                AiServices
                    .builder(ExpertAgent::class.java)
                    .chatModel(model)
                    .systemMessageProvider { _ -> systemPrompt }
                    .build()

            log.println("[EPIC-7] Expert agent created: ${registration.domain.name} @ ${registration.baseUrl}/${registration.modelName}")
            agent
        } catch (e: Exception) {
            log.println("[EPIC-7] Failed to create expert agent for ${registration.domain.name}: ${e.message?.take(80)}")
            throw e
        }
}
