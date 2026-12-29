package codebase.koog.agentic

public data class GovernanceFileDiff(
    val added: List<String>,
    val modified: List<String>,
    val removed: List<String>,
    val unchanged: List<String>,
) {
    public fun pathsToIngest(): List<String> = added + modified

    public fun hasChanges(): Boolean = added.isNotEmpty() || modified.isNotEmpty() || removed.isNotEmpty()
}
