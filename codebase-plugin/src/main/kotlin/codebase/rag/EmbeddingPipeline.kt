package codebase.rag

import codebase.store.CodeIndexStore
import dev.langchain4j.data.segment.TextSegment
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel

public class EmbeddingPipeline(
    private val vectorStore: CodeIndexStore,
) {
    public val model: AllMiniLmL6V2EmbeddingModel by lazy { AllMiniLmL6V2EmbeddingModel() }

    public fun dimension(): Int = model.dimension()

    public fun embedAndStore(
        chunkId: Long,
        text: String,
    ) {
        val embedding = model.embed(TextSegment.from(text)).content()
        vectorStore.updateEmbeddingBlocking(chunkId, embedding.vector().joinToString(",", "[", "]"))
    }

    public fun embedAll(chunks: List<Pair<Long, String>>) {
        for ((id, text) in chunks) {
            embedAndStore(id, text)
        }
    }

    public fun embedQuery(text: String): String {
        val embedding = model.embed(TextSegment.from(text)).content()
        return embedding.vector().joinToString(",", "[", "]")
    }
}
