@session_runtime
Feature: Session runtime semantics — attempts, queues, journal and compaction

  Scenario: A stop only affects the current attempt
    Given a session runtime with a started attempt
    When the current session attempt is stopped
    Then the stop succeeded for the current attempt
    And no session attempt is current

  Scenario: A stale attempt cannot stop the new run
    Given a session runtime with an attempt captured as stale
    When the stale attempt is sent now with confirmation
    And the stale attempt is stopped
    Then the stale stop is rejected
    And the new session attempt is still current

  Scenario: Steering and queued follow-ups are distinct channels
    Given a session runtime with a started attempt
    When the session queue receives steering "focus on tests"
    And the session queue receives follow-up "write the report"
    Then the session queue reports a pending steering count of 1
    And the session queue reports a queued follow-up count of 1
    When the session queue takes steering messages
    Then the taken steering messages are "focus on tests"
    And the session queue reports a queued follow-up count of 1
    And the session queue reports a pending steering count of 0

  Scenario: sendNow requires confirmation before replacing the run
    Given a session runtime with a started attempt
    When the session send now request "urgent task" is not confirmed
    Then the send now outcome requires confirmation
    And the original session attempt is still current
    When the session send now request "urgent task" is confirmed
    Then the send now outcome started a new attempt
    And the previous session attempt is no longer current

  Scenario: Journal writes before visibility and writer failure leaves nothing visible
    Given a session journal with a recording writer
    When the journal appends a "ATTEMPT_STARTED" entry "hello" with 7 estimated tokens
    Then the journal committed entry count is 1
    And the writer was called before the observer
    And the committed entry has sequence 1 and 7 estimated tokens
    When the session journal writer fails on the next entry
    Then the journal append fails with an exception
    And the journal committed entry count is 1
    And the observer was not called for the failed entry

  Scenario: Compaction keeps recent entries within budget
    Given a session journal with 4 entries of 100 estimated tokens each
    When compaction plans with context window 400, reserve 50 and keep recent 200
    Then the compaction keeps 2 entries and summarizes 2 entries
    And the compaction fits the budget
    When compaction plans with context window 400, reserve 50 and keep recent 0
    Then the compaction keeps 0 entries and summarizes 4 entries
    And the compaction fits the budget
