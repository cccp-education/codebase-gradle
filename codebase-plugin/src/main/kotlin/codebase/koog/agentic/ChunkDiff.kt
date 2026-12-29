package codebase.koog.agentic

public data class ChunkDiff(
    val added: List<String>,
    val modified: List<String>,
    val removed: List<String>,
    val unchanged: List<String>,
) {
    public fun chunksToIngest(): List<String> = added + modified

    public fun hasChanges(): Boolean = added.isNotEmpty() || modified.isNotEmpty() || removed.isNotEmpty()
}
