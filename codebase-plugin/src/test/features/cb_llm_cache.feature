@llm_cache
Feature: LLM response cache — opt-in in-memory response cache

  Scenario: A cache miss calls the delegate and a subsequent identical call hits the cache
    Given a llm cache with a counting delegate
    When the llm cached provider receives prompt "hello" twice
    Then the llm delegate was invoked 1 time
    And the llm cached response is "response-1"
    And the llm cache hit count is 1
    And the llm cache miss count is 1

  Scenario: An expired cache entry is treated as a miss
    Given a llm cache with a counting delegate and a controllable clock
    When the llm cached provider receives prompt "hello"
    When the llm controlled clock advances by 11 minutes
    When the llm cached provider receives prompt "hello" again
    Then the llm delegate was invoked 2 times
    And the llm cache hit count is 0
    And the llm cache miss count is 2

  Scenario: Different model keys do not share cache entries
    Given a llm cache with a counting delegate
    And a llm cached provider for model "model-a"
    And a llm cached provider for model "model-b"
    When each llm cached provider receives prompt "hello"
    Then the llm delegate was invoked 2 times
    And the llm cache miss count is 2

  Scenario: A delegate exception is not cached and the next call retries
    Given a llm cache with a failing delegate
    When the llm cached provider receives prompt "hello" and fails
    And the llm cached provider receives prompt "hello" and fails again
    Then the llm delegate was invoked 2 times
    And the llm cache miss count is 2
    And the llm cache size is 0
