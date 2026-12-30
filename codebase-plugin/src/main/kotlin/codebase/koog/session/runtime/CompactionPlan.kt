package codebase.koog.session.runtime

public data class CompactionPlan(
    val summarized: List<SessionLogEntry>,
    val kept: List<SessionLogEntry>,
    val keptTokens: Int,
    val fits: Boolean,
)
