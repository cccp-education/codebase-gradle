@tool_permissions
Feature: Tool permissions — fixed grant, authorizer on final arguments and read-only default
  As a codebase-gradle developer
  I want tool calls authorized against a fixed grant
  So that a read-only default blocks writes and hooks only intercept granted tools

  Scenario: A read-only grant allows reads and denies writes without invoking the handler
    Given a permissions registry with a read-only grant
    And a permissions write handler counting invocations
    And a permissions file "note.txt" containing "hello"
    When the permissions tool "read_file" is executed with path "note.txt"
    Then the permissions outcome is a success
    When the permissions tool "list_directory" is executed with path "."
    Then the permissions outcome is a success
    When the permissions tool "exit" is executed without arguments
    Then the permissions outcome is a success
    When the permissions tool "write_file" is executed with path "note.txt" and content "changed"
    Then the permissions outcome is a failure of kind "BLOCKED"
    And the permissions failure message contains "AUTHORIZER DENIED [write_file]"
    And the permissions write handler invocation count is 0

  Scenario: A read-only grant denies shell and gradle process tools
    Given a permissions registry with a read-only grant
    When the permissions tool "exec_shell" is executed with command "ls"
    Then the permissions outcome is a failure of kind "BLOCKED"
    And the permissions failure message contains "AUTHORIZER DENIED [exec_shell]"
    When the permissions tool "exec_gradle" is executed with task "help"
    Then the permissions outcome is a failure of kind "BLOCKED"
    And the permissions failure message contains "AUTHORIZER DENIED [exec_gradle]"

  Scenario: A declared grant allows the declared tool and denies undeclared tools
    Given a permissions registry with a grant allowing "write_file" effect "WRITE"
    When the permissions tool "write_file" is executed with path "out.txt" and content "body"
    Then the permissions outcome is a success
    When the permissions tool "read_file" is executed with path "out.txt"
    Then the permissions outcome is a failure of kind "BLOCKED"
    And the permissions failure message contains "AUTHORIZER DENIED [read_file]"

  Scenario: The authorizer evaluates final arguments rewritten by a pre-hook
    Given a permissions denying authorizer for rewritten path "forbidden.txt"
    And a permissions write handler counting invocations
    And a permissions pre-hook rewriting path to "forbidden.txt"
    When the permissions tool "write_file" is executed with path "allowed.txt" and content "body"
    Then the permissions outcome is a failure of kind "BLOCKED"
    And the permissions failure message contains "forbidden path"
    And the permissions write handler invocation count is 0

  Scenario: Hooks are gated by the grant intercept tools
    Given a permissions registry with an echo grant without intercept
    And a permissions echo tool registered
    And a permissions counting pre-hook and post-hook
    When the permissions echo tool is executed with text "a"
    Then the permissions outcome is a success
    And the permissions pre-hook invocation count is 0
    And the permissions post-hook invocation count is 0
    Given a permissions registry with an echo grant with intercept
    And a permissions echo tool registered
    And a permissions counting pre-hook and post-hook
    When the permissions echo tool is executed with text "b"
    Then the permissions outcome is a success
    And the permissions pre-hook invocation count is 1
    And the permissions post-hook invocation count is 1
