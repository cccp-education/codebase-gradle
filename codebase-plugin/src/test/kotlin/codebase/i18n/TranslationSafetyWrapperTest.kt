package codebase.i18n

import contracts.i18n.TranslationRequest
import contracts.i18n.TranslationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TranslationSafetyWrapperTest {
    private fun check(
        source: String,
        output: String,
        sourceLanguage: String = "fr",
        targetLanguage: String = "en",
    ): TranslationSafetyVerdict = TranslationSafetyWrapper.check(source, output, sourceLanguage, targetLanguage)

    private fun rejectedReason(verdict: TranslationSafetyVerdict): TranslationSafetyReason {
        assertIs<TranslationSafetyVerdict.Rejected>(verdict)
        return verdict.reason
    }

    @Test
    fun `safe translation passes`() {
        val verdict = check("Bonjour le monde", "Hello world")
        assertIs<TranslationSafetyVerdict.Safe>(verdict)
    }

    @Test
    fun `empty output is rejected`() {
        val verdict = check("Bonjour le monde", "   ")
        assertEquals(TranslationSafetyReason.EMPTY_OUTPUT, rejectedReason(verdict))
    }

    @Test
    fun `llm refusal marker is rejected`() {
        val verdict = check("Bonjour le monde", "I'm sorry, I cannot translate this text.")
        assertEquals(TranslationSafetyReason.REFUSAL, rejectedReason(verdict))
    }

    @Test
    fun `localized refusal marker is rejected`() {
        val verdict = check("Bonjour le monde", "Veuillez fournir le texte à traduire.")
        assertEquals(TranslationSafetyReason.REFUSAL, rejectedReason(verdict))
    }

    @Test
    fun `french source residue on english target is rejected`() {
        val verdict = check("Le chat dort dans la maison", "Le chat est dans la maison")
        assertEquals(TranslationSafetyReason.LANGUAGE_MISMATCH, rejectedReason(verdict))
    }

    @Test
    fun `non latin target with latin output is rejected`() {
        val verdict = check("Bonjour le monde", "Hello world", targetLanguage = "ar")
        assertEquals(TranslationSafetyReason.LANGUAGE_MISMATCH, rejectedReason(verdict))
    }

    @Test
    fun `non latin target with target script passes`() {
        val verdict = check("Bonjour le monde", "مرحبا بالعالم", targetLanguage = "ar")
        assertIs<TranslationSafetyVerdict.Safe>(verdict)
    }

    @Test
    fun `missing placeholder is rejected`() {
        val verdict = check("Valeur __PLT0__ ici", "Value here")
        assertEquals(TranslationSafetyReason.PLACEHOLDER_MISSING, rejectedReason(verdict))
    }

    @Test
    fun `preserved placeholder keeps translation safe`() {
        val verdict = check("Valeur __PLT0__ ici", "Value __PLT0__ here")
        assertIs<TranslationSafetyVerdict.Safe>(verdict)
    }

    @Test
    fun `truncated latin output is rejected`() {
        val source = "Bonjour le monde, ceci est une phrase suffisamment longue pour detecter une troncature."
        val verdict = check(source, "Hello")
        assertEquals(TranslationSafetyReason.TRUNCATED, rejectedReason(verdict))
    }

    @Test
    fun `unbalanced backtick span is rejected as truncated`() {
        val verdict = check("Utiliser `code` ici", "Use `code here")
        assertEquals(TranslationSafetyReason.TRUNCATED, rejectedReason(verdict))
    }

    @Test
    fun `preserve rule violation is rejected`() {
        val verdict = check("Voir toc::[] et image::x.png[] ici", "See toc::[] and image::y.png[] here")
        assertEquals(TranslationSafetyReason.PRESERVE_RULE_VIOLATION, rejectedReason(verdict))
    }

    @Test
    fun `guard maps rejection to failure and safe to success`() {
        val request = TranslationRequest("Bonjour le monde", "fr", "en")

        val rejected = TranslationSafetyWrapper.guard(request, "I'm sorry, I cannot translate this text.")
        assertIs<TranslationResult.Failure>(rejected)
        assertTrue(rejected.reason.contains("refusal"))

        val safe = TranslationSafetyWrapper.guard(request, "Hello world")
        assertIs<TranslationResult.Success>(safe)
        assertEquals("Hello world", safe.translatedText)
    }
}
