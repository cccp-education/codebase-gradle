package codebase.koog.llm.routing

/**
 * Reasoning capability level requested from a virtual model.
 *
 * Ordered from least to most capable: [OFF] < [MINIMAL] < [LOW] < [MEDIUM] < [HIGH].
 * Capability grows with [ordinal], so a target whose [ModelTarget.maxThinkingLevel]
 * has an ordinal lower than the requested level does not support the request.
 */
public enum class ThinkingLevel {
    OFF,
    MINIMAL,
    LOW,
    MEDIUM,
    HIGH,
    ;

    public companion object {
        /**
         * Parses [value] case-insensitively (trimmed). Unknown values fall back to [OFF].
         */
        public fun fromString(value: String): ThinkingLevel {
            val normalized = value.trim().uppercase()
            return entries.firstOrNull { it.name == normalized } ?: OFF
        }
    }
}
