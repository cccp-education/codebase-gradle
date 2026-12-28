package codebase.scenarios

import codebase.i18n.LlmTranslator
import codebase.i18n.ResilientTranslationService
import codebase.i18n.TranslationRetryPolicy
import codebase.koog.llm.FakeLlmProvider
import contracts.i18n.TranslationRequest
import contracts.i18n.TranslationResult
import contracts.i18n.TranslationService
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TranslationSafetySteps(
    private val world: TranslationSafetyWorld,
) {
    private class ScriptedDelegate(
        private val results: List<TranslationResult>,
    ) : TranslationService {
        private var index: Int = 0

        override fun translate(request: TranslationRequest): TranslationResult {
            val result = results.getOrElse(index) { results.last() }
            if (index < results.size - 1) index++
            return result
        }
    }

    @Given("translation-safety an LlmTranslator backed by a FakeLlmProvider returning {string}")
    fun `llm translator returning`(response: String) {
        world.reset()
        val provider = FakeLlmProvider().apply { nextResponse = response }
        world.translator = LlmTranslator(provider)
    }

    @Given("translation-safety a ResilientTranslationService whose delegate fails once with {string} then succeeds with {string}")
    fun `resilient translator retry script`(
        failure: String,
        success: String,
    ) {
        world.reset()
        val delegate =
            ScriptedDelegate(
                listOf(
                    TranslationResult.Failure(failure),
                    TranslationResult.Success(success),
                ),
            )
        world.translator = ResilientTranslationService(delegate, TranslationRetryPolicy(maxAttempts = 2))
    }

    @When("translation-safety I request translation of {string} from {string} to {string}")
    fun `request translation`(
        sourceText: String,
        sourceLanguage: String,
        targetLanguage: String,
    ) {
        world.execute(sourceText, sourceLanguage, targetLanguage)
    }

    @Then("translation-safety the translation result is a failure")
    fun `result is failure`() {
        assertNotNull(world.result, "result should not be null")
        assertIs<TranslationResult.Failure>(world.result)
    }

    @Then("translation-safety the translation result is a success")
    fun `result is success`() {
        assertNotNull(world.result, "result should not be null")
        assertIs<TranslationResult.Success>(world.result)
    }

    @Then("translation-safety the failure reason contains {string}")
    fun `failure reason contains`(expected: String) {
        val result = world.result
        assertNotNull(result, "result should not be null")
        assertIs<TranslationResult.Failure>(result)
        assertTrue(result.reason.contains(expected), "reason '${result.reason}' should contain '$expected'")
    }

    @Then("translation-safety the translated text is {string}")
    fun `translated text`(expected: String) {
        val result = world.result
        assertNotNull(result, "result should not be null")
        assertIs<TranslationResult.Success>(result)
        assertEquals(expected, result.translatedText)
    }
}
