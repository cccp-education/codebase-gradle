package codebase.koog.tracking

public class TokenTracker(
    private val promptTokenEstimator: (String) -> Int = TokenTracker.Companion::defaultEstimateTokens,
    private val completionTokenEstimator: (String) -> Int = TokenTracker.Companion::defaultEstimateTokens,
) {
    public var promptTokens: Long = 0
        private set
    public var completionTokens: Long = 0
        private set
    public var totalCalls: Int = 0
        private set

    public fun reset() {
        promptTokens = 0
        completionTokens = 0
        totalCalls = 0
    }

    public fun trackPrompt(input: String): TokenTracker {
        promptTokens += promptTokenEstimator(input)
        totalCalls++
        return this
    }

    public fun <T> trackPromptAndCompletion(
        input: String,
        block: (String) -> T,
    ): T {
        promptTokens += promptTokenEstimator(input)
        val result = block(input)
        val completionText = result?.toString() ?: ""
        completionTokens += completionTokenEstimator(completionText)
        totalCalls++
        return result
    }

    public fun trackCompletion(output: String) {
        completionTokens += completionTokenEstimator(output)
    }

    public fun estimatedCost(model: String): Double = Companion.costFor(model, promptTokens, completionTokens)

    public companion object {
        public fun defaultEstimateTokens(text: String): Int {
            if (text.isEmpty()) return 0
            return maxOf(1, text.length / 4)
        }

        public val COST_PER_MILLION: Map<String, Pair<Double, Double>> =
            mapOf(
                "gpt-oss" to (1.50 to 6.00),
                "gemma4" to (0.30 to 1.20),
                "qwen3" to (0.10 to 0.40),
            )

        public fun costFor(
            model: String,
            promptTokens: Long,
            completionTokens: Long,
        ): Double {
            // Normalise les suffixes Ollama (:cloud, :latest, etc.) vers le nom canonique
            val normalizedModel = model.substringBefore(":")
            val (promptPrice, completionPrice) = COST_PER_MILLION[normalizedModel] ?: return 0.0
            val promptCost = (promptTokens.toDouble() / 1_000_000.0) * promptPrice
            val completionCost = (completionTokens.toDouble() / 1_000_000.0) * completionPrice
            return promptCost + completionCost
        }
    }
}
