package contracts.vibecoding.registry

import contracts.vibecoding.receipts.ToolReceiptLedger
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReferenceArray

public enum class ToolProgressPhase {
    STARTED,
    COMPLETED,
}

/**
 * Événement de progression d'un lot d'outils (CB-AK-2).
 *
 * - `STARTED` : émis juste avant l'exécution de l'appel (ordre de départ non garanti
 *   en mode parallèle) ;
 * - `COMPLETED` : émis après l'exécution, avec `completionOrder` 1..n reflétant
 *   l'ordre **réel** d'achèvement (pas l'ordre des appels).
 */
public data class ToolProgressEvent(
    val callId: String,
    val toolName: String,
    val phase: ToolProgressPhase,
    val completionOrder: Int = 0,
    val outcome: ToolOutcome? = null,
)

/**
 * Observateur de progression — peut être appelé depuis plusieurs threads en mode
 * parallèle (l'implémentation doit être thread-safe). Une exception levée par
 * l'observateur n'interrompt jamais le lot.
 */
public fun interface ToolProgressObserver {
    public fun onEvent(event: ToolProgressEvent)
}

public data class ToolCallResult(
    val callId: String,
    val toolName: String,
    val outcome: ToolOutcome,
)

public data class ToolBatchResult(
    val results: List<ToolCallResult>,
    val executedSerially: Boolean,
) {
    public val allSucceeded: Boolean get() = results.all { it.outcome is ToolOutcome.Success }
}

/**
 * Exécuteur de lots d'outils vibecoding (CB-AK-2).
 *
 * Règles (reprises des principes du runtime AutoDev 4, réimplémentation propre) :
 * - un lot est **sérialisé** si `forceSerial = true`, si `parallelism <= 1`, ou si
 *   **un** des outils du lot déclare `requiresSerialExecution = true` (tout le lot
 *   passe alors par le chemin séquentiel) ;
 * - sinon les appels sont exécutés en parallèle (pool borné à `parallelism`) ;
 * - les **résultats** sont toujours rendus dans l'**ordre des appels** ; chaque
 *   `callId` reçoit un résultat (succès, échec, outil inconnu, exception ou
 *   interruption) ;
 * - les **événements** `COMPLETED` reflètent l'ordre réel d'achèvement.
 */
public class ToolBatchExecutor(
    private val registry: ToolRegistry,
    private val parallelism: Int = DEFAULT_PARALLELISM,
    private val ledger: ToolReceiptLedger? = null,
) {
    public companion object {
        public const val DEFAULT_PARALLELISM: Int = 4
    }

    init {
        require(parallelism >= 1) { "parallelism must be >= 1 (was $parallelism)" }
    }

    public fun execute(
        calls: List<ToolCall>,
        workspaceRoot: String,
        dryRun: Boolean = false,
        forceSerial: Boolean = false,
        observer: ToolProgressObserver? = null,
    ): ToolBatchResult {
        if (calls.isEmpty()) {
            return ToolBatchResult(emptyList(), executedSerially = true)
        }
        val serial = forceSerial || parallelism <= 1 || calls.any { requiresSerial(it.name) }
        return if (serial) {
            executeSerial(calls, workspaceRoot, dryRun, observer)
        } else {
            executeParallel(calls, workspaceRoot, dryRun, observer)
        }
    }

    private fun requiresSerial(toolName: String): Boolean = registry.specOrNull(toolName)?.requiresSerialExecution == true

    private fun executeSerial(
        calls: List<ToolCall>,
        workspaceRoot: String,
        dryRun: Boolean,
        observer: ToolProgressObserver?,
    ): ToolBatchResult {
        val completion = AtomicInteger(0)
        val results = mutableListOf<ToolCallResult>()
        for (call in calls) {
            notify(observer, ToolProgressEvent(call.id, call.name, ToolProgressPhase.STARTED))
            val outcome = runOne(call, workspaceRoot, dryRun)
            notify(
                observer,
                ToolProgressEvent(
                    callId = call.id,
                    toolName = call.name,
                    phase = ToolProgressPhase.COMPLETED,
                    completionOrder = completion.incrementAndGet(),
                    outcome = outcome,
                ),
            )
            results.add(ToolCallResult(call.id, call.name, outcome))
        }
        return ToolBatchResult(results, executedSerially = true)
    }

    private fun executeParallel(
        calls: List<ToolCall>,
        workspaceRoot: String,
        dryRun: Boolean,
        observer: ToolProgressObserver?,
    ): ToolBatchResult {
        val completion = AtomicInteger(0)
        val slots = AtomicReferenceArray<ToolCallResult?>(calls.size)
        val executor = Executors.newFixedThreadPool(minOf(parallelism, calls.size))
        val futures = mutableListOf<Future<*>>()
        try {
            for ((index, call) in calls.withIndex()) {
                futures.add(
                    executor.submit {
                        notify(observer, ToolProgressEvent(call.id, call.name, ToolProgressPhase.STARTED))
                        val outcome = runOne(call, workspaceRoot, dryRun)
                        notify(
                            observer,
                            ToolProgressEvent(
                                callId = call.id,
                                toolName = call.name,
                                phase = ToolProgressPhase.COMPLETED,
                                completionOrder = completion.incrementAndGet(),
                                outcome = outcome,
                            ),
                        )
                        slots.set(index, ToolCallResult(call.id, call.name, outcome))
                    },
                )
            }
            for (future in futures) {
                try {
                    future.get()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    futures.forEach { it.cancel(true) }
                    break
                } catch (_: ExecutionException) {
                    // runOne captures Exception; an Error escapes the task and leaves the slot empty.
                }
            }
        } finally {
            executor.shutdownNow()
        }
        val results =
            List(calls.size) { index ->
                val call = calls[index]
                slots.get(index)
                    ?: ToolCallResult(
                        call.id,
                        call.name,
                        ToolOutcome.Failure(ToolFailureKind.FAILED, "Tool call did not complete"),
                    )
            }
        return ToolBatchResult(results, executedSerially = false)
    }

    private fun runOne(
        call: ToolCall,
        workspaceRoot: String,
        dryRun: Boolean,
    ): ToolOutcome =
        try {
            if (ledger != null) {
                ledger.execute(call, workspaceRoot, dryRun)
            } else {
                registry.execute(call, workspaceRoot, dryRun)
            }
        } catch (e: Exception) {
            ToolOutcome.Failure(ToolFailureKind.FAILED, e.message ?: e.javaClass.simpleName)
        }

    private fun notify(
        observer: ToolProgressObserver?,
        event: ToolProgressEvent,
    ) {
        if (observer == null) return
        try {
            observer.onEvent(event)
        } catch (_: Exception) {
        }
    }
}
