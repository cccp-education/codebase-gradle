@llm_stream_wiring
Feature: LLM stream wiring — pure request builder and injectable SSE transport

  Scenario: OpenAI Responses request factory builds body and headers
    Given a llm stream wiring request for protocol "OPENAI_RESPONSES" with model "gpt-test" and prompt "hello"
    And the llm stream wiring request has system prompt "be brief"
    And the llm stream wiring request has max tokens 256
    When the llm stream wiring builds the request body
    Then the llm stream wiring body text field "model" is "gpt-test"
    And the llm stream wiring body text field "input" is "hello"
    And the llm stream wiring body text field "instructions" is "be brief"
    And the llm stream wiring body int field "max_output_tokens" is 256
    And the llm stream wiring body boolean field "stream" is true
    When the llm stream wiring builds an HTTP request against base url "https://api.openai.com/v1/" with api key "test-key"
    Then the llm stream wiring HTTP request method is "POST"
    And the llm stream wiring HTTP request URI is "https://api.openai.com/v1/responses"
    And the llm stream wiring HTTP request header "Content-Type" is "application/json"
    And the llm stream wiring HTTP request header "Authorization" is "Bearer test-key"

  Scenario: Anthropic Messages request factory defaults max tokens and sends protocol headers
    Given a llm stream wiring request for protocol "ANTHROPIC_MESSAGES" with model "claude-test" and prompt "hi"
    And the llm stream wiring request has system prompt "system text"
    When the llm stream wiring builds the request body
    Then the llm stream wiring body text field "model" is "claude-test"
    And the llm stream wiring body int field "max_tokens" is 1024
    And the llm stream wiring body boolean field "stream" is true
    And the llm stream wiring body text field "system" is "system text"
    And the llm stream wiring body has a user message with content "hi"
    And the llm stream wiring body has no field "instructions"
    When the llm stream wiring builds an HTTP request against base url "https://api.anthropic.com/v1" with api key "test-key"
    Then the llm stream wiring HTTP request URI is "https://api.anthropic.com/v1/messages"
    And the llm stream wiring HTTP request header "x-api-key" is "test-key"
    And the llm stream wiring HTTP request header "anthropic-version" is "2023-06-01"
    And the llm stream wiring HTTP request has no header "Authorization"

  Scenario: Fake exchange streams OpenAI Responses lines through LlmStreamResolver
    Given a llm stream wiring fake exchange returns status 200 with SSE lines:
      """
      event: response.output_text.delta
      data: {"type":"response.output_text.delta","delta":"Hello "}

      data: {"type":"response.output_text.delta","delta":"world"}

      data: {"type":"response.completed","response":{"status":"completed"}}
      """
    When the llm stream wiring resolver streams protocol "OPENAI_RESPONSES" against base url "https://api.openai.com/v1" with api key "test-key"
    Then the llm stream wiring chunk count is 3
    And the llm stream wiring chunk 0 is a text delta "Hello "
    And the llm stream wiring chunk 1 is a text delta "world"
    And the llm stream wiring chunk 2 is done with stop reason "completed"
    And the llm stream wiring collected text is "Hello world"
    And the llm stream wiring captured URI is "https://api.openai.com/v1/responses"
    And the llm stream wiring captured header "Authorization" is "Bearer test-key"

  Scenario: HTTP error status surfaces as an explicit exception
    Given a llm stream wiring fake exchange returns status 401 with SSE lines:
      """
      invalid api key
      """
    When the llm stream wiring resolver streams protocol "OPENAI_RESPONSES" against base url "https://api.openai.com/v1" with api key "test-key"
    Then the llm stream wiring stream failed with HTTP error
    And the llm stream wiring failure message contains "401"
    And the llm stream wiring failure message contains "invalid api key"
    And the llm stream wiring failure message does not contain "test-key"
