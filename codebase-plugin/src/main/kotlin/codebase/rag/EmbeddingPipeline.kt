package codebase.rag

import codebase.store.CodeIndexStore
import codebase.store.policy.BatchOperationRunner
import codebase.store.policy.MemoryBatchResult
import codebase.store.policy.MemoryFailurePolicy
import codebase.store.policy.MemoryOperationReport
import dev.langchain4j.data.segment.TextSegment
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

// LANGCHAIN4J-COMPLEMENT: adapter — in-JVM ONNX MiniLM embeddings (Koog has no in-JVM ONNX, D2)
public class EmbeddingPipeline(
    private val vectorStore: CodeIndexStore,
) {
    private val log = LoggerFactory.getLogger(EmbeddingPipeline::class.java)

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

    /**
     * Policy-aware embedding batch (EPIC CB-STATE-POLICY, additive).
     *
     * [MemoryFailurePolicy.FAIL_FAST] preserves [embedAll] exception semantics;
     * [MemoryFailurePolicy.LOG_AND_CONTINUE] continues with remaining chunks
     * and returns an explicit report. Blank texts are skipped. No schema or
     * DDL change.
     */
    public fun embedAllWithPolicy(
        chunks: List<Pair<Long, String>>,
        policy: MemoryFailurePolicy = MemoryFailurePolicy.FAIL_FAST,
    ): MemoryBatchResult<Long> {
        if (chunks.isEmpty()) return MemoryBatchResult(emptyList(), MemoryOperationReport.empty(policy))
        val batchResult =
            runBlocking {
                BatchOperationRunner.run(
                    items = chunks,
                    policy = policy,
                    idOf = { it.first.toString() },
                ) { _, (id, text) ->
                    if (text.isBlank()) return@run null
                    embedAndStore(id, text)
                    id
                }
            }
        if (batchResult.report.hasFailures()) {
            log.warn(
                "[embedding] policy={} succeeded={} failed={} skipped={} errors={}",
                batchResult.report.policy,
                batchResult.report.succeeded,
                batchResult.report.failed,
                batchResult.report.skipped,
                batchResult.report.errors.size,
            )
        }
        return batchResult
    }

    public fun embedQuery(text: String): String {
        val embedding = model.embed(TextSegment.from(text)).content()
        return embedding.vector().joinToString(",", "[", "]")
    }
}
