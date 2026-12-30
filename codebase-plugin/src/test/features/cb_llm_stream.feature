@llm_stream
Feature: LLM streaming — SSE decoding and protocol stream decoders
  As a codebase-gradle developer
  I want streaming LLM responses decoded into typed chunks
  So that protocols and transports stay replaceable pure domain ports

  Scenario: SSE multi-line data and event dispatch
    Given a fresh llm stream SSE decoder
    When llm stream SSE line "event: note" is fed
    And llm stream SSE line "data: alpha" is fed
    And llm stream SSE line "data: beta" is fed
    And llm stream SSE line "" is fed
    Then the llm stream SSE event count is 1
    And the llm stream SSE event 0 has event "note"
    And the llm stream SSE event 0 has 2 data lines
    And the llm stream SSE event 0 data line 0 is "alpha"
    And the llm stream SSE event 0 data line 1 is "beta"

  Scenario: OpenAI Responses text and done
    Given an injectable llm stream transport returns for protocol "OPENAI_RESPONSES" the SSE lines:
      """
      data: {"type":"response.output_text.delta","delta":"Hello "}

      data: {"type":"response.output_text.delta","delta":"world"}

      data: {"type":"response.completed","response":{"status":"completed"}}
      """
    When the llm stream runs a request for protocol "OPENAI_RESPONSES"
    Then the llm stream chunk count is 3
    And the llm stream chunk 0 is a text delta "Hello "
    And the llm stream chunk 1 is a text delta "world"
    And the llm stream chunk 2 is done with stop reason "completed"
    And the llm stream collected text is "Hello world"

  Scenario: Anthropic text thinking and done
    Given an injectable llm stream transport returns for protocol "ANTHROPIC_MESSAGES" the SSE lines:
      """
      event: content_block_delta
      data: {"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"plan"}}

      event: content_block_delta
      data: {"type":"content_block_delta","delta":{"type":"text_delta","text":"answer"}}

      event: message_delta
      data: {"type":"message_delta","delta":{"stop_reason":"end_turn"}}

      event: message_stop
      data: {"type":"message_stop"}
      """
    When the llm stream runs a request for protocol "ANTHROPIC_MESSAGES"
    Then the llm stream chunk count is 3
    And the llm stream chunk 0 is a reasoning delta "plan"
    And the llm stream chunk 1 is a text delta "answer"
    And the llm stream chunk 2 is done with stop reason "end_turn"

  Scenario: Error event maps to a retryable error chunk
    Given an injectable llm stream transport returns for protocol "OPENAI_RESPONSES" the SSE lines:
      """
      data: {"type":"error","error":{"message":"quota exceeded"}}
      """
    When the llm stream runs a request for protocol "OPENAI_RESPONSES"
    Then the llm stream chunk count is 1
    And the llm stream chunk 0 is a retryable error "quota exceeded"

  Scenario: Injectable transport yields ordered chunks
    Given an injectable llm stream transport returns for protocol "OPENAI_RESPONSES" the SSE lines:
      """
      data: {"type":"response.output_item.added","item":{"type":"function_call","call_id":"call_1","name":"read_file"}}

      data: {"type":"response.function_call_arguments.delta","item_id":"item_1","delta":"abc"}

      data: {"type":"response.output_text.delta","delta":"done"}

      data: {"type":"response.completed","response":{"status":"completed"}}
      """
    When the llm stream runs a request for protocol "OPENAI_RESPONSES"
    Then the llm stream chunk count is 4
    And the llm stream chunk 0 is a tool call with id "call_1" and name "read_file"
    And the llm stream chunk 1 is a tool call with id "item_1" and arguments "abc"
    And the llm stream chunk 2 is a text delta "done"
    And the llm stream chunk 3 is done with stop reason "completed"
    And the llm stream transport request protocol was "OPENAI_RESPONSES"
