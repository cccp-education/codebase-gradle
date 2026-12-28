@translation_safety
Feature: Translation safety wrapper — shared LLM output validation (CB-I18N-SAFETY)
  As a cross-borough translation consumer (document, bakery, plantuml)
  I want a shared pure wrapper that rejects invalid LLM outputs
  So that a refusal, source residue, lost placeholder, truncation or preserve-rule violation never becomes a translated block

  @translation_safety_refusal
  Scenario: LLM refusal is rejected and becomes a failure
    Given translation-safety an LlmTranslator backed by a FakeLlmProvider returning "I'm sorry, I cannot translate this text."
    When translation-safety I request translation of "Bonjour le monde" from "fr" to "en"
    Then translation-safety the translation result is a failure
    And translation-safety the failure reason contains "refusal"

  @translation_safety_language
  Scenario: source-language residue is rejected
    Given translation-safety an LlmTranslator backed by a FakeLlmProvider returning "Le chat est dans la maison"
    When translation-safety I request translation of "Le chat dort dans la maison" from "fr" to "en"
    Then translation-safety the translation result is a failure
    And translation-safety the failure reason contains "language-mismatch"

  @translation_safety_placeholder
  Scenario: missing placeholder is rejected
    Given translation-safety an LlmTranslator backed by a FakeLlmProvider returning "Value here"
    When translation-safety I request translation of "Valeur __PLT0__ ici" from "fr" to "en"
    Then translation-safety the translation result is a failure
    And translation-safety the failure reason contains "placeholder-missing"

  @translation_safety_truncated
  Scenario: truncated output is rejected
    Given translation-safety an LlmTranslator backed by a FakeLlmProvider returning "Hello"
    When translation-safety I request translation of "Bonjour le monde, ceci est une phrase suffisamment longue pour detecter une troncature." from "fr" to "en"
    Then translation-safety the translation result is a failure
    And translation-safety the failure reason contains "truncated"

  @translation_safety_preserve
  Scenario: preserve rule violation is rejected
    Given translation-safety an LlmTranslator backed by a FakeLlmProvider returning "See tik::[] here"
    When translation-safety I request translation of "Voir toc::[] ici" from "fr" to "en"
    Then translation-safety the translation result is a failure
    And translation-safety the failure reason contains "preserve-rule-violation"

  @translation_safety_retry
  Scenario: resilient translator retries a failure then returns the success
    Given translation-safety a ResilientTranslationService whose delegate fails once with "quota" then succeeds with "Hello"
    When translation-safety I request translation of "Bonjour" from "fr" to "en"
    Then translation-safety the translation result is a success
    And translation-safety the translated text is "Hello"
