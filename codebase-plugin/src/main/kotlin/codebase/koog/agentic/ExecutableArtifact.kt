package codebase.koog.agentic

public sealed class ArtifactPayload {
    public abstract val toolName: String?

    public data class PreHookPayload(
        override val toolName: String,
        val forbiddenPatterns: List<String>,
        val allowedPattern: String? = null,
    ) : ArtifactPayload()

    public data class PostHookPayload(
        override val toolName: String,
        val forbiddenPatterns: List<String>,
        val allowedPattern: String? = null,
    ) : ArtifactPayload()

    public data class GradleTaskPayload(
        override val toolName: String? = "exec_gradle",
        val taskName: String,
        val group: String? = null,
        val description: String? = null,
    ) : ArtifactPayload()

    public data class ValidationPayload(
        override val toolName: String? = "exec_gradle",
        val checkDescription: String,
    ) : ArtifactPayload()

    public data class ConstraintPayload(
        override val toolName: String? = "exec_gradle",
        val constraintDescription: String,
        val maxTokens: Int? = null,
        val maxLines: Int? = null,
    ) : ArtifactPayload()

    public data class MetadataPayload(
        override val toolName: String? = null,
        val metadataKey: String,
        val metadataValue: String,
    ) : ArtifactPayload()

    public data class PromptTemplatePayload(
        override val toolName: String? = null,
        val templateName: String,
        val promptText: String,
    ) : ArtifactPayload()
}

public data class ExecutionResult(
    val allowed: Boolean,
    val ruleId: String? = null,
    val reason: String? = null,
)

public data class ExecutableArtifact(
    val compiledArtifact: CompiledArtifact,
    val payload: ArtifactPayload,
) {
    public fun execute(
        toolName: String,
        arguments: Map<String, String>,
    ): ExecutionResult =
        when (payload) {
            is ArtifactPayload.PreHookPayload,
            is ArtifactPayload.PostHookPayload,
            -> executePreHook(toolName, arguments, payload)
            is ArtifactPayload.ConstraintPayload,
            is ArtifactPayload.ValidationPayload,
            -> executeValidation(toolName, arguments, payload)
            else -> ExecutionResult(allowed = true)
        }

    private fun executePreHook(
        toolName: String,
        arguments: Map<String, String>,
        payload: ArtifactPayload,
    ): ExecutionResult {
        val (toolNamePayload, forbiddenPatterns, allowedPattern) =
            when (payload) {
                is ArtifactPayload.PreHookPayload ->
                    Triple(payload.toolName, payload.forbiddenPatterns, payload.allowedPattern)
                is ArtifactPayload.PostHookPayload ->
                    Triple(payload.toolName, payload.forbiddenPatterns, payload.allowedPattern)
                else -> return ExecutionResult(allowed = true)
            }
        if (toolNamePayload != toolName) return ExecutionResult(allowed = true)

        val taskArg = arguments["task"] ?: arguments["command"] ?: return ExecutionResult(allowed = true)

        for (pattern in forbiddenPatterns) {
            val forbiddenMatches = pattern.toRegex(RegexOption.IGNORE_CASE).containsMatchIn(taskArg)
            if (!forbiddenMatches) continue

            if (allowedPattern != null) {
                val allowedMatches = allowedPattern.toRegex(RegexOption.IGNORE_CASE).containsMatchIn(taskArg)
                if (allowedMatches) continue
            }

            return ExecutionResult(
                allowed = false,
                ruleId = compiledArtifact.sourceChunkId,
                reason = compiledArtifact.description,
            )
        }

        return ExecutionResult(allowed = true)
    }

    private fun executeValidation(
        toolName: String,
        arguments: Map<String, String>,
        payload: ArtifactPayload,
    ): ExecutionResult {
        val expectedTool =
            when (payload) {
                is ArtifactPayload.ValidationPayload -> payload.toolName
                is ArtifactPayload.ConstraintPayload -> payload.toolName
                else -> null
            }
        if (expectedTool != null && expectedTool != toolName) {
            return ExecutionResult(allowed = true)
        }

        val taskArg = arguments["task"] ?: arguments["command"] ?: return ExecutionResult(allowed = true)
        val description =
            when (payload) {
                is ArtifactPayload.ValidationPayload -> payload.checkDescription
                is ArtifactPayload.ConstraintPayload -> payload.constraintDescription
                else -> ""
            }

        return if (taskArg.contains(description, ignoreCase = true)) {
            ExecutionResult(allowed = true)
        } else {
            ExecutionResult(allowed = false, ruleId = compiledArtifact.sourceChunkId, reason = description)
        }
    }
}
