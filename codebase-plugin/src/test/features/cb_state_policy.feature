@state_policy
Feature: Memory failure policies — explicit FAIL_FAST and LOG_AND_CONTINUE

  Scenario: FAIL_FAST stops at the first failing item and propagates the error
    Given a memory policy batch of 3 items where item at index 1 fails
    When the memory policy batch is processed with policy "FAIL_FAST"
    Then the memory policy processing throws "item-1 failed"
    And the memory policy attempted count is 2

  Scenario: LOG_AND_CONTINUE continues past the failing item and returns an explicit report
    Given a memory policy batch of 3 items where item at index 1 fails
    When the memory policy batch is processed with policy "LOG_AND_CONTINUE"
    Then the memory policy processing throws nothing
    And the memory policy attempted count is 3
    And the memory policy report succeeded count is 2
    And the memory policy report failed count is 1
    And the memory policy report has failures
    And the memory policy report errors count is 1
    And the memory policy first error message is "item-1 failed"

  Scenario: The default policy is FAIL_FAST and keeps the existing behaviour
    Given a memory policy batch of 3 items where item at index 1 fails
    When the memory policy batch is processed with the default policy
    Then the memory policy processing throws "item-1 failed"
    And the memory policy attempted count is 2

  Scenario: An empty batch produces an empty report with no failure
    Given an empty memory policy batch
    When the memory policy batch is processed with policy "LOG_AND_CONTINUE"
    Then the memory policy processing throws nothing
    And the memory policy attempted count is 0
    And the memory policy report succeeded count is 0
    And the memory policy report failed count is 0
    And the memory policy report has no failures
    And the memory policy report errors count is 0
