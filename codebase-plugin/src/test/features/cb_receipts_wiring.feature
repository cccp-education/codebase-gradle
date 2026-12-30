@receipts_wiring
Feature: Receipts wiring — opt-in idempotent operation receipts in autonomousSession
  As a codebase-gradle developer
  I want the autonomousSession task to optionally share a ToolReceiptLedger
  So that replayed operations across chained sessions are not re-executed unless opted out

  Scenario: Default autonomousSession executes identical steps twice without receipts
    Given a receipts wiring workspace
    And a receipts wiring task with default receipts
    When the receipts wiring graph runs a plan with identical task "tasks" twice
    Then the receipts wiring handler was invoked 2 times
    And the receipts wiring last tool result is "BUILD SUCCESSFUL #2"

  Scenario: With receipts enabled a replayed identical step is not re-executed
    Given a receipts wiring workspace
    And a receipts wiring task with receipts true
    When the receipts wiring graph runs a plan with identical task "tasks" twice
    Then the receipts wiring handler was invoked 1 time
    And the receipts wiring last tool result is "BUILD SUCCESSFUL #1"
    And the receipts wiring ledger receipt count is 1

  Scenario: With receipts enabled distinct gradle tasks run as distinct operations
    Given a receipts wiring workspace
    And a receipts wiring task with receipts true
    When the receipts wiring graph runs a plan with tasks "tasks" then "help"
    Then the receipts wiring handler was invoked 2 times
    And the receipts wiring last tool result is "BUILD SUCCESSFUL #2"
    And the receipts wiring ledger receipt count is 2

  Scenario: A failure outcome is recorded and replayed consistently
    Given a receipts wiring workspace
    And a receipts wiring task with receipts true
    And a receipts wiring failing handler
    When the receipts wiring graph runs a plan with identical task "tasks" twice
    Then the receipts wiring handler was invoked 1 time
    And the receipts wiring error contains "MaxRetriesExhausted"
    And the receipts wiring last tool result contains "Failed: FAILED: boom"

  Scenario: With receipts enabled a dry run creates no receipt
    Given a receipts wiring workspace
    And a receipts wiring task with receipts true
    When the receipts wiring graph dry runs a plan with identical task "tasks" twice
    Then the receipts wiring handler was invoked 0 times
    And the receipts wiring ledger receipt count is 0
