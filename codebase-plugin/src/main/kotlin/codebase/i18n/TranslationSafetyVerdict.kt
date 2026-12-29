package codebase.i18n

/**
 * CB-I18N-SAFETY (CB-SAFE-1) — deterministic reasons for rejecting an LLM
 * translation output. The codes are stable identifiers consumed by the N2
 * adapters (document, bakery, plantuml) to mark blocks `PENDING` instead of
 * publishing a fake `TRANSLATED`.
 */
public enum class TranslationSafetyReason(
    public val code: String,
) {
    EMPTY_OUTPUT("empty-output"),
    REFUSAL("refusal"),
    LANGUAGE_MISMATCH("language-mismatch"),
    PLACEHOLDER_MISSING("placeholder-missing"),
    TRUNCATED("truncated"),
    PRESERVE_RULE_VIOLATION("preserve-rule-violation"),
}

/**
 * Pure, Gradle-free verdict of [TranslationSafetyWrapper.check].
 */
public sealed class TranslationSafetyVerdict {
    public object Safe : TranslationSafetyVerdict()

    public data class Rejected(
        val reason: TranslationSafetyReason,
        val detail: String = "",
    ) : TranslationSafetyVerdict()
}
