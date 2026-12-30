package codebase.koog.session.runtime

/**
 * Pure deterministic compaction planner for a session journal.
 *
 * Recent entries are kept from the newest backwards until the kept token sum
 * reaches [keepRecentTokens] (always keeping at least the newest entry when the
 * journal is non-empty, except when [keepRecentTokens] is zero: all entries are
 * summarized). Older entries are summarized. Both lists preserve original order.
 */
public object CompactionPlanner {
    public fun plan(
        entries: List<SessionLogEntry>,
        contextWindowTokens: Int,
        reserveTokens: Int,
        keepRecentTokens: Int,
    ): CompactionPlan {
        require(contextWindowTokens > 0) { "contextWindowTokens must be positive" }
        require(reserveTokens >= 0) { "reserveTokens must be non-negative" }
        require(keepRecentTokens >= 0) { "keepRecentTokens must be non-negative" }
        require(reserveTokens.toLong() + keepRecentTokens.toLong() <= contextWindowTokens.toLong()) {
            "reserveTokens + keepRecentTokens must fit contextWindowTokens"
        }
        if (entries.isEmpty()) {
            return CompactionPlan(
                summarized = emptyList(),
                kept = emptyList(),
                keptTokens = 0,
                fits = true,
            )
        }
        val keptFrom =
            if (keepRecentTokens == 0) {
                entries.size
            } else {
                var index = entries.size - 1
                var tokens = 0
                while (index >= 0) {
                    tokens += entries[index].estimatedTokens
                    if (tokens >= keepRecentTokens) {
                        break
                    }
                    index -= 1
                }
                if (index < 0) 0 else index
            }
        val summarized = entries.subList(0, keptFrom).toList()
        val kept = entries.subList(keptFrom, entries.size).toList()
        val keptTokens = kept.sumOf { entry -> entry.estimatedTokens }
        return CompactionPlan(
            summarized = summarized,
            kept = kept,
            keptTokens = keptTokens,
            fits = keptTokens <= contextWindowTokens - reserveTokens,
        )
    }
}
