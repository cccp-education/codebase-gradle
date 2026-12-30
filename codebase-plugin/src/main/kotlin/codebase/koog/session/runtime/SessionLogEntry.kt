package codebase.koog.session.runtime

public data class SessionLogEntry(
    val seq: Long,
    val kind: SessionLogKind,
    val attemptId: AttemptId? = null,
    val content: String = "",
    val estimatedTokens: Int = 0,
)
