package codebase.koog.session.runtime

public enum class SessionLogKind {
    ATTEMPT_STARTED,
    USER_PROMPT,
    ASSISTANT_MESSAGE,
    TOOL_CALL,
    TOOL_RESULT,
    STEERING,
    FOLLOW_UP,
    COMPACTION_SUMMARY,
    ATTEMPT_STOPPED,
}
