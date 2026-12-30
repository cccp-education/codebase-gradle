@model_routing_wiring
Feature: Model routing wiring — resolve routed targets through LlmProviderResolver

  Scenario: High thinking level routes to the gpt-oss target
    When model routing wiring resolves thinking level "HIGH"
    Then model routing wiring instance model is "gpt-oss:120b-cloud"
    And model routing wiring instance port is in range 11437 to 11465
    And model routing wiring instance volume tag equals its id

  Scenario: Off thinking level routes to the cheaper gemma4 target
    When model routing wiring resolves thinking level "OFF"
    Then model routing wiring instance model is "gemma4:31b-cloud"
    And model routing wiring instance id is "ollama-11438"

  Scenario: A positive budget on the default router fails closed
    When model routing wiring resolves thinking level "OFF" and budget 1000
    Then model routing wiring routing failed with "NO_TARGET_FITS_BUDGET"
    And model routing wiring routing failed for virtual model "auto"

  Scenario: An unknown virtual model fails explicitly
    When model routing wiring resolves unknown virtual model "unknown"
    Then model routing wiring routing failed with "NO_VIRTUAL_MODEL"
    And model routing wiring routing failed for virtual model "unknown"
