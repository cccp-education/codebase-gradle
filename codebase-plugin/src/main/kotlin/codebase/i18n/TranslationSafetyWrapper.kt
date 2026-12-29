package codebase.i18n

import contracts.i18n.PreserveCatalog
import contracts.i18n.TranslationRequest
import contracts.i18n.TranslationResult

/**
 * CB-I18N-SAFETY (CB-SAFE-1) — shared N1 validation of an LLM translation output.
 *
 * Pure domain: no I/O, no Gradle logging, no LLM call. The N2 adapters (document,
 * bakery, plantuml) call [check] / [guard] after the model answered so that a
 * refusal, a source-language residue, a lost placeholder, a truncated response or
 * a `PreserveRule` violation never becomes a `TranslationResult.Success`.
 *
 * The heuristics are deliberately conservative (measured signals, never a bare
 * politeness word): false positives would block valid translations.
 */
public object TranslationSafetyWrapper {
    private const val MIN_LENGTH_RATIO: Double = 0.35
    private const val MIN_TRUNCATION_SOURCE_CHARS: Int = 40
    private const val MIN_STOPWORD_WORDS: Int = 4
    private const val STOPWORD_RATIO: Double = 0.30
    private const val MIN_NON_LATIN_WORDS: Int = 2

    private val WORD = Regex("[\\p{L}\\p{N}]+")
    private val PLACEHOLDER = Regex("""@@PRESERVE_\d+@@|__[A-Z][A-Z0-9_]*__""")
    private val WHITESPACE = Regex("\\s+")

    private val REFUSAL_MARKERS =
        listOf(
            "please provide the text you would like me to translate",
            "please provide the text you want translated",
            "i'm sorry, but i can't",
            "i'm sorry, i cannot",
            "i cannot translate",
            "i can't translate",
            "as an ai language model",
            "je ne peux pas traduire",
            "veuillez fournir le texte",
            "désolé, je ne peux pas",
            "por favor, proporciona el texto",
            "no puedo traducir",
            "bitte geben sie den text an",
            "non posso tradurre",
        )

    private val NON_LATIN_SCRIPTS =
        mapOf(
            "ar" to Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFF]"),
            "fa" to Regex("[\\u0600-\\u06FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]"),
            "ur" to Regex("[\\u0600-\\u06FF\\uFB50-\\uFDFF\\uFE70-\\uFEFF]"),
            "zh" to Regex("[\\u3400-\\u4DBF\\u4E00-\\u9FFF]"),
            "ko" to Regex("[\\u1100-\\u11FF\\uAC00-\\uD7AF]"),
            "ru" to Regex("[\\u0400-\\u04FF]"),
            "hi" to Regex("[\\u0900-\\u097F]"),
            "bn" to Regex("[\\u0980-\\u09FF]"),
            "th" to Regex("[\\u0E00-\\u0E7F]"),
            "el" to Regex("[\\u0370-\\u03FF]"),
        )

    private val FRENCH_STOPWORDS =
        setOf(
            "le",
            "la",
            "les",
            "des",
            "du",
            "un",
            "une",
            "et",
            "est",
            "pour",
            "avec",
            "sans",
            "dans",
            "sur",
            "par",
            "que",
            "qui",
            "ne",
            "pas",
            "ce",
            "cette",
            "au",
            "aux",
            "en",
            "il",
            "elle",
            "nous",
            "vous",
            "ils",
            "sont",
            "mais",
            "ou",
            "où",
            "dont",
            "être",
            "avoir",
        )

    private val ENGLISH_STOPWORDS =
        setOf(
            "the",
            "and",
            "of",
            "to",
            "is",
            "in",
            "that",
            "for",
            "with",
            "on",
            "as",
            "are",
            "this",
            "be",
            "it",
            "from",
            "at",
            "by",
            "or",
            "an",
            "not",
            "was",
            "were",
            "has",
            "have",
            "had",
            "will",
            "would",
            "can",
            "could",
        )

    private val LANGUAGE_STOPWORDS: Map<String, Set<String>> =
        mapOf("fr" to FRENCH_STOPWORDS, "en" to ENGLISH_STOPWORDS)

    /**
     * Validates [translatedText] against the [sourceText] / language pair.
     */
    public fun check(
        sourceText: String,
        translatedText: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): TranslationSafetyVerdict {
        val source = normalizeLanguage(sourceLanguage)
        val target = normalizeLanguage(targetLanguage)
        val output = translatedText.trim()

        if (output.isEmpty()) {
            return TranslationSafetyVerdict.Rejected(TranslationSafetyReason.EMPTY_OUTPUT, "translated text is blank")
        }
        if (containsRefusal(output)) {
            return TranslationSafetyVerdict.Rejected(TranslationSafetyReason.REFUSAL, "LLM refusal marker detected")
        }
        if (source != target && isSourceLanguageResidue(source, target, output)) {
            return TranslationSafetyVerdict.Rejected(
                TranslationSafetyReason.LANGUAGE_MISMATCH,
                "output is still in source language '$source'",
            )
        }
        firstMissingPlaceholder(sourceText, output)?.let { placeholder ->
            return TranslationSafetyVerdict.Rejected(
                TranslationSafetyReason.PLACEHOLDER_MISSING,
                "placeholder '$placeholder' missing from output",
            )
        }
        if (isTruncated(sourceText, output, source, target)) {
            return TranslationSafetyVerdict.Rejected(TranslationSafetyReason.TRUNCATED, "output looks truncated")
        }
        violatedPreserveRule(sourceText, output)?.let { violation ->
            return TranslationSafetyVerdict.Rejected(TranslationSafetyReason.PRESERVE_RULE_VIOLATION, violation)
        }
        return TranslationSafetyVerdict.Safe
    }

    /**
     * Converts the verdict into the N0 result: a rejection is always a
     * [TranslationResult.Failure], never a silent success.
     */
    public fun guard(
        request: TranslationRequest,
        translatedText: String,
    ): TranslationResult {
        val output = translatedText.trim()
        return when (
            val verdict =
                check(
                    sourceText = request.sourceText,
                    translatedText = output,
                    sourceLanguage = request.sourceLanguage,
                    targetLanguage = request.targetLanguage,
                )
        ) {
            TranslationSafetyVerdict.Safe -> TranslationResult.Success(output)
            is TranslationSafetyVerdict.Rejected -> {
                val suffix = if (verdict.detail.isBlank()) "" else ": ${verdict.detail}"
                TranslationResult.Failure("translation safety [${verdict.reason.code}]$suffix")
            }
        }
    }

    private fun normalizeLanguage(language: String): String = language.trim().lowercase().substringBefore('-')

    private fun containsRefusal(output: String): Boolean {
        val haystack = output.lowercase()
        return REFUSAL_MARKERS.any { marker -> haystack.contains(marker) }
    }

    private fun isSourceLanguageResidue(
        source: String,
        target: String,
        output: String,
    ): Boolean {
        val targetScript = NON_LATIN_SCRIPTS[target]
        if (targetScript != null) {
            val letterWords = output.split(WHITESPACE).count { token -> token.any(Char::isLetter) }
            if (letterWords >= MIN_NON_LATIN_WORDS && !targetScript.containsMatchIn(output)) {
                return true
            }
        }
        val profile = LANGUAGE_STOPWORDS[source] ?: return false
        val words = WORD.findAll(output.lowercase()).map { it.value }.toList()
        if (words.size < MIN_STOPWORD_WORDS) return false
        val hits = words.count { it in profile }
        return hits.toDouble() / words.size >= STOPWORD_RATIO
    }

    private fun firstMissingPlaceholder(
        sourceText: String,
        output: String,
    ): String? =
        PLACEHOLDER
            .findAll(sourceText)
            .map { it.value }
            .distinct()
            .firstOrNull { placeholder -> !output.contains(placeholder) }

    private fun isTruncated(
        sourceText: String,
        output: String,
        source: String,
        target: String,
    ): Boolean {
        val sourceTicks = sourceText.count { it == '`' }
        val outputTicks = output.count { it == '`' }
        if (sourceTicks % 2 == 0 && outputTicks % 2 != 0) return true

        val bothLatin = !NON_LATIN_SCRIPTS.containsKey(source) && !NON_LATIN_SCRIPTS.containsKey(target)
        if (!bothLatin) return false
        val sourceChars = sourceText.count { !it.isWhitespace() }
        val outputChars = output.count { !it.isWhitespace() }
        return sourceChars >= MIN_TRUNCATION_SOURCE_CHARS &&
            outputChars < (sourceChars * MIN_LENGTH_RATIO).toInt()
    }

    private fun violatedPreserveRule(
        sourceText: String,
        output: String,
    ): String? {
        val preserved = PreserveCatalog.mask(sourceText)
        return preserved.fragments.firstOrNull { fragment -> !output.contains(fragment.original) }?.let { fragment ->
            "rule ${fragment.ruleId}: '${fragment.original.take(40)}' missing from output"
        }
    }
}
