package codebase.koog.llm.routing

/**
 * Reason why a virtual model routing request could not be satisfied.
 */
public enum class ModelRoutingFailure {
    /** The requested virtual model is blank or not registered. */
    NO_VIRTUAL_MODEL,

    /** The virtual model has no approved physical targets. */
    NO_APPROVED_TARGETS,

    /** No approved target supports the requested [ThinkingLevel]. */
    NO_TARGET_SUPPORTS_THINKING_LEVEL,

    /** No approved target has a known context capacity fitting the requested budget. */
    NO_TARGET_FITS_BUDGET,
}
