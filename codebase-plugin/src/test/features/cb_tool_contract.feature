@tool_contract
Feature: Typed tool contract — schema, effects and hooks
  As a codebase-gradle developer
  I want tool calls validated against a typed schema with effects and ordered hooks
  So that invalid or unauthorized tool calls never reach execution

  Scenario: Invalid arguments are rejected before the handler runs
    Given a typed tool contract registry with an integer "count" field
    And a typed handler recording invocations
    When the tool is called with count "not-a-number"
    Then the tool contract outcome is a failure of kind "INVALID_ARGUMENTS"
    And the typed handler was not invoked

  Scenario: A pre-hook rewrites arguments and the rewrite is re-validated
    Given a typed tool contract registry with an integer "count" field
    And a typed handler recording invocations
    And a pre-hook rewriting count to "5"
    When the tool is called with count "1"
    Then the tool contract outcome is a success
    And the typed handler saw count "5"

  Scenario: A pre-hook rewrite to invalid arguments is rejected
    Given a typed tool contract registry with an integer "count" field
    And a typed handler recording invocations
    And a pre-hook rewriting count to "bad"
    When the tool is called with count "1"
    Then the tool contract outcome is a failure of kind "INVALID_ARGUMENTS"
    And the typed handler was not invoked

  Scenario: A post-hook cannot turn a failure into a success
    Given a typed tool contract registry with a failing handler
    And a post-hook returning a fake success with diagnostic "post-diag"
    When the tool is called with count "1"
    Then the tool contract outcome is a failure of kind "FAILED"
    And the failure diagnostics contain "post-diag"

  Scenario: A read-only effect policy blocks a write tool
    Given a typed tool contract registry under a read-only effect policy
    When write_file is called with path "notes.txt" and content "hello"
    Then the tool contract outcome is a failure of kind "BLOCKED"
