package codebase.i18n

import contracts.i18n.TranslationRequest
import contracts.i18n.TranslationResult
import contracts.i18n.TranslationService

/**
 * CB-I18N-SAFETY (CB-SAFE-3) — bounded retry policy shared by the N2 adapters
 * (document, bakery, plantuml). Pure value object: no I/O, no logging.
 */
public data class TranslationRetryPolicy(
    val maxAttempts: Int = 2,
) {
    init {
        require(maxAttempts in MIN_ATTEMPTS..MAX_ATTEMPTS) {
            "maxAttempts must be in $MIN_ATTEMPTS..$MAX_ATTEMPTS (was $maxAttempts)"
        }
    }

    public companion object {
        public const val MIN_ATTEMPTS: Int = 1
        public const val MAX_ATTEMPTS: Int = 5
    }
}

/**
 * CB-I18N-SAFETY (CB-SAFE-3) — [TranslationService] decorator with a bounded
 * retry on [TranslationResult.Failure]. After [TranslationRetryPolicy.maxAttempts]
 * the last failure is returned as-is: explicit degradation, never a fabricated
 * success (the caller marks the block `PENDING`).
 */
public class ResilientTranslationService(
    private val delegate: TranslationService,
    private val policy: TranslationRetryPolicy = TranslationRetryPolicy(),
) : TranslationService {
    override fun translate(request: TranslationRequest): TranslationResult {
        var attempt = 1
        while (true) {
            val result = delegate.translate(request)
            if (result !is TranslationResult.Failure || attempt >= policy.maxAttempts) return result
            attempt++
        }
    }
}
