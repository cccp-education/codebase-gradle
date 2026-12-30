@tool_receipts
Feature: Tool operation receipts — idempotent writes and unknown outcomes require reconciliation
  As a codebase-gradle developer
  I want write and process tool operations recorded as receipts
  So that retries replay a recorded outcome and never blind-replay an unknown operation

  Scenario: A write operation records a completed receipt and replays without re-execution
    Given a receipts ledger with a write tool counting invocations
    When the receipts ledger executes the write call with path "a.txt" and content "one"
    And the receipts ledger executes the write call with path "a.txt" and content "one"
    Then the receipts outcomes are successes with output "written:a.txt"
    And the receipts write invocation count is 1
    And the receipts receipt for path "a.txt" and content "one" is COMPLETED

  Scenario: Same namespace with different arguments is refused as a receipt conflict
    Given a receipts ledger with a write tool counting invocations
    When the receipts ledger executes the write call with path "a.txt" and content "one"
    And the receipts ledger executes the write call with path "a.txt" and content "two"
    Then the receipts last outcome is a failure of kind "BLOCKED"
    And the receipts failure message contains "RECEIPT CONFLICT"
    And the receipts write invocation count is 1

  Scenario: An unknown receipt blocks retry until reconciled
    Given a receipts ledger with a write tool counting invocations
    And the receipts ledger marks the write receipt unknown for path "a.txt" and content "one"
    When the receipts ledger executes the write call with path "a.txt" and content "one"
    Then the receipts last outcome is a failure of kind "BLOCKED"
    And the receipts failure message contains "RECEIPT UNKNOWN"
    And the receipts write invocation count is 0
    When the receipts ledger reconciles the write receipt for path "a.txt" and content "one" with output "recovered"
    And the receipts ledger executes the write call with path "a.txt" and content "one"
    Then the receipts last outcome is a success with output "recovered"
    And the receipts write invocation count is 0

  Scenario: A read tool executes without creating a receipt
    Given a receipts ledger with a read tool counting invocations
    When the receipts ledger executes the read call with path "a.txt"
    Then the receipts outcome is a success
    And the receipts read invocation count is 1
    And the receipts store is empty

  Scenario: A dry run creates no receipt for a write tool
    Given a receipts ledger with a write tool counting invocations
    When the receipts ledger executes the write call with path "a.txt" and content "one" in dry run
    Then the receipts outcome is a success
    And the receipts outcome output starts with "DRY RUN:"
    And the receipts store is empty
    And the receipts write invocation count is 0
