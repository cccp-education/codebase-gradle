package codebase.scenarios

import contracts.i18n.TranslationRequest
import contracts.i18n.TranslationResult
import contracts.i18n.TranslationService

class TranslationSafetyWorld {
    var translator: TranslationService? = null
    var result: TranslationResult? = null
    var caughtException: Throwable? = null

    fun reset() {
        translator = null
        result = null
        caughtException = null
    }

    fun execute(
        sourceText: String,
        sourceLanguage: String,
        targetLanguage: String,
    ) {
        val request = TranslationRequest(sourceText, sourceLanguage, targetLanguage)
        try {
            result = translator!!.translate(request)
        } catch (e: Throwable) {
            caughtException = e
        }
    }
}
