@tool_permissions_wiring
Feature: Tool permissions wiring — read-only default and opt-in write/shell grants
  As a codebase-gradle developer
  I want agentic Gradle tasks to wire the tool permission grant by default
  So that write and shell tools stay denied unless explicitly opted in

  Scenario: Vibecoding task is read-only by default
    Given a tool wiring workspace with file "note.txt" containing "hello"
    And a tool wiring vibecoding task with default permissions
    When the tool wiring vibecoding task executes
    Then the tool wiring read_file call succeeds with "hello"
    And the tool wiring write_file call is denied with "AUTHORIZER DENIED [write_file]"

  Scenario: allowWrite opens write_file
    Given a tool wiring workspace with file "note.txt" containing "hello"
    And a tool wiring vibecoding task with allowWrite true
    When the tool wiring vibecoding task executes
    Then the tool wiring write_file call succeeds and writes "changed" to "note.txt"

  Scenario: allowShell opens gradle prefix tool
    Given a tool wiring workspace
    And a tool wiring vibecoding task with allowShell true
    When the tool wiring vibecoding task executes
    And a tool wiring fake gradle_build handler is registered
    Then the tool wiring gradle_build call succeeds with "fake-gradle-ok"

  Scenario: Governance enforcement still blocks exec_shell before the authorizer
    Given a tool wiring workspace with file "AGENT.adoc" containing
      """
      = Agent

      * NE DOIT JAMAIS git push sans permission explicite.
      """
    And a tool wiring vibecoding task with allowShell true
    When the tool wiring vibecoding task executes
    Then the tool wiring exec_shell call "git push origin main" is blocked with "ENFORCEMENT BLOCKED [exec_shell]"

  Scenario: list_tasks stays allowed
    Given a tool wiring workspace
    And a tool wiring vibecoding task with default permissions
    When the tool wiring vibecoding task executes
    Then the tool wiring list_tasks call succeeds and mentions "vibecode"
