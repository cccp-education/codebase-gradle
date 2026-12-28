package codebase.i18n

import contracts.i18n.TranslationRequest
import contracts.i18n.TranslationResult
import contracts.i18n.TranslationService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ResilientTranslationServiceTest {
    private class ScriptedTranslator(
        private val results: List<TranslationResult>,
    ) : TranslationService {
        var calls: Int = 0
        private var index: Int = 0

        override fun translate(request: TranslationRequest): TranslationResult {
            calls++
            val result = results.getOrElse(index) { results.last() }
            if (index < results.size - 1) index++
            return result
        }
    }

    private val request = TranslationRequest("Bonjour", "fr", "en")

    @Test
    fun `success on first attempt calls the delegate once`() {
        val delegate = ScriptedTranslator(listOf(TranslationResult.Success("Hello")))
        val service = ResilientTranslationService(delegate, TranslationRetryPolicy(maxAttempts = 2))

        val result = service.translate(request)

        assertIs<TranslationResult.Success>(result)
        assertEquals("Hello", result.translatedText)
        assertEquals(1, delegate.calls)
    }

    @Test
    fun `failure is retried then success returned`() {
        val delegate =
            ScriptedTranslator(
                listOf(
                    TranslationResult.Failure("quota"),
                    TranslationResult.Success("Hello"),
                ),
            )
        val service = ResilientTranslationService(delegate, TranslationRetryPolicy(maxAttempts = 2))

        val result = service.translate(request)

        assertIs<TranslationResult.Success>(result)
        assertEquals("Hello", result.translatedText)
        assertEquals(2, delegate.calls)
    }

    @Test
    fun `exhausted attempts return the last failure as-is`() {
        val delegate =
            ScriptedTranslator(
                listOf(
                    TranslationResult.Failure("first"),
                    TranslationResult.Failure("last"),
                    TranslationResult.Success("never"),
                ),
            )
        val service = ResilientTranslationService(delegate, TranslationRetryPolicy(maxAttempts = 2))

        val result = service.translate(request)

        assertIs<TranslationResult.Failure>(result)
        assertEquals("last", result.reason)
        assertEquals(2, delegate.calls)
    }

    @Test
    fun `max attempts is bounded`() {
        val service = ResilientTranslationService(ScriptedTranslator(listOf(TranslationResult.Failure("x"))), TranslationRetryPolicy(maxAttempts = 2))
        val result = service.translate(request)
        assertIs<TranslationResult.Failure>(result)
        assertTrue(result.reason == "x")
    }

    @Test
    fun `policy rejects out of range attempts`() {
        assertFailsWith<IllegalArgumentException> { TranslationRetryPolicy(maxAttempts = 0) }
        assertFailsWith<IllegalArgumentException> { TranslationRetryPolicy(maxAttempts = 6) }
    }
}
