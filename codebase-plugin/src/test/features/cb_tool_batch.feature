@tool_batch
Feature: Tool batch executor — parallel/serial batches with ordered results and progress events
  As a codebase-gradle developer
  I want tool calls grouped in batches executed with the right concurrency
  So that parallelizable calls run concurrently while mutating tools stay ordered

  Scenario: A parallel batch returns results in call order
    Given a tool batch registry with an echo tool
    When a parallel batch calls echo with "a", "b" and "c"
    Then the batch results are ordered c1, c2, c3
    And the batch was not serialized

  Scenario: A tool requiring serial execution serializes the whole batch
    Given a tool batch registry with an echo tool and a serial tool
    When a parallel batch calls echo and serial tool
    Then the batch was serialized
    And the batch maximum concurrency is 1

  Scenario: Completion events follow actual completion order
    Given a tool batch registry with an echo tool and a gated slow tool
    When a parallel batch calls the slow tool then echo
    Then the completion events are ordered echo, slow
    And the batch results are ordered first, second

  Scenario: Every call receives a result even when tools fail
    Given a tool batch registry with an echo tool and a failing tool
    When a parallel batch calls a ghost tool, the failing tool and echo
    Then the batch results have outcomes UNKNOWN_TOOL, FAILED, OK
