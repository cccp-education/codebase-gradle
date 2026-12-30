package codebase.store.policy

/**
 * Bounded error entry collected by a memory / RAG batch operation
 * (EPIC CB-STATE-POLICY).
 *
 * [message] is truncated to [MAX_MESSAGE_LENGTH] characters by [of] so a
 * report never leaks unbounded content or PII; callers must not pass raw
 * prompts, secrets or chunk content. [index] is the item position in the
 * submitted batch, [id] an optional safe identifier (e.g. a chunk id).
 *
 * @property index position of the failing item in the batch (null when unknown)
 * @property id optional safe identifier of the failing item
 * @property message bounded error message (≤ [MAX_MESSAGE_LENGTH] characters)
 */
public data class MemoryOperationError(
    val index: Int? = null,
    val id: String? = null,
    val message: String,
) {
    public companion object {
        /** Maximum length kept for an error message. */
        public const val MAX_MESSAGE_LENGTH: Int = 300

        private const val ELLIPSIS: String = "..."

        /** Builds a bounded error entry, truncating [message] when needed. */
        public fun of(
            index: Int? = null,
            id: String? = null,
            message: String,
        ): MemoryOperationError =
            MemoryOperationError(
                index = index,
                id = id,
                message = truncate(message),
            )

        /** Builds a bounded error entry from [error]. */
        public fun of(
            index: Int? = null,
            id: String? = null,
            error: Throwable,
        ): MemoryOperationError =
            of(
                index = index,
                id = id,
                message = error.message ?: error.javaClass.simpleName,
            )

        /** Truncates [message] to [MAX_MESSAGE_LENGTH] characters. */
        public fun truncate(message: String): String {
            val singleLine = message.replace('\n', ' ').replace('\r', ' ')
            if (singleLine.length <= MAX_MESSAGE_LENGTH) return singleLine
            return singleLine.take(MAX_MESSAGE_LENGTH - ELLIPSIS.length) + ELLIPSIS
        }
    }
}
