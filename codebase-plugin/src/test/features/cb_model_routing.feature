@model_routing
Feature: Virtual model routing — choose an approved physical target by thinking level and budget
  As a codebase-gradle developer
  I want virtual model requests routed to an approved physical target
  So that reasoning capability and context budget never fall back to an unapproved target

  Scenario: High thinking routes to the capable target even with a higher cost rank
    Given a routing router with virtual model "auto" and targets:
      | id      | maxThinking | maxContextTokens | costRank |
      | cheap   | MEDIUM      | 1000             | 0        |
      | capable | HIGH        | 1000             | 10       |
    When the routing request for virtual model "auto" asks for thinking level "HIGH" and budget 0
    Then the routing target id is "capable"
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 0
    Then the routing target id is "cheap"

  Scenario: Unknown, blank or empty virtual model fails explicitly
    Given a routing router with virtual model "auto" and targets:
      | id  | maxThinking | maxContextTokens | costRank |
      | one | HIGH        | 1000             | 0        |
    When the routing request for virtual model "ghost" asks for thinking level "OFF" and budget 0
    Then the routing decision fails with "NO_VIRTUAL_MODEL"
    When the routing request for virtual model "   " asks for thinking level "OFF" and budget 0
    Then the routing decision fails with "NO_VIRTUAL_MODEL"
    Given a routing router with virtual model "empty" and targets:
      | id | maxThinking | maxContextTokens | costRank |
    When the routing request for virtual model "empty" asks for thinking level "OFF" and budget 0
    Then the routing decision fails with "NO_APPROVED_TARGETS"

  Scenario: Thinking level above every approved target fails
    Given a routing router with virtual model "auto" and targets:
      | id  | maxThinking | maxContextTokens | costRank |
      | low | LOW         | 1000             | 0        |
    When the routing request for virtual model "auto" asks for thinking level "HIGH" and budget 0
    Then the routing decision fails with "NO_TARGET_SUPPORTS_THINKING_LEVEL"

  Scenario: Budget filters out targets too small and unknown capacity fails closed
    Given a routing router with virtual model "auto" and targets:
      | id    | maxThinking | maxContextTokens | costRank |
      | small | HIGH        | 8000             | 0        |
      | large | HIGH        | 32000            | 2        |
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 16000
    Then the routing target id is "large"
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 0
    Then the routing target id is "small"
    Given a routing router with virtual model "auto" and targets:
      | id      | maxThinking | maxContextTokens | costRank |
      | unknown | HIGH        | unknown          | 0        |
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 1000
    Then the routing decision fails with "NO_TARGET_FITS_BUDGET"

  Scenario: Deterministic selection breaks ties by cost rank then id
    Given a routing router with virtual model "auto" and targets:
      | id       | maxThinking | maxContextTokens | costRank |
      | b-target | HIGH        | 1000             | 1        |
      | a-target | HIGH        | 1000             | 1        |
      | cheaper  | HIGH        | 1000             | 0        |
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 0
    Then the routing target id is "cheaper"
    Given a routing router with virtual model "auto" and targets:
      | id       | maxThinking | maxContextTokens | costRank |
      | b-target | HIGH        | 1000             | 1        |
      | a-target | HIGH        | 1000             | 1        |
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 0
    Then the routing target id is "a-target"

  Scenario: Ollama default router exposes the pool targets and enforces capabilities
    Given the ollama routing default router
    Then the routing target count is 29
    When the routing request for virtual model "auto" asks for thinking level "HIGH" and budget 0
    Then the routing selected model is "gpt-oss:120b-cloud"
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 0
    Then the routing selected model is "gemma4:31b-cloud"
    When the routing request for virtual model "auto" asks for thinking level "OFF" and budget 1000
    Then the routing decision fails with "NO_TARGET_FITS_BUDGET"
