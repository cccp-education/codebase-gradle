package codebase.koog.agentic

public data class ChunkSnapshotEntry(
    val id: String,
    val sourceFile: String,
    val sourceLines: String,
    val checksum: String,
)

public data class ChunkSnapshot(
    val entries: List<ChunkSnapshotEntry>,
) {
    public fun ids(): Set<String> = entries.map { it.id }.toSet()

    public fun entryOf(id: String): ChunkSnapshotEntry? = entries.firstOrNull { it.id == id }

    public fun checksumOf(id: String): String? = entryOf(id)?.checksum

    public companion object {
        public fun empty(): ChunkSnapshot = ChunkSnapshot(emptyList())

        public fun fromChunks(chunks: List<AgenticChunk>): ChunkSnapshot =
            ChunkSnapshot(chunks.map { ChunkSnapshotEntry(it.id, it.sourceFile, it.sourceLines, it.checksum) })
    }
}
