package contracts.vibecoding.receipts

import contracts.vibecoding.registry.ToolCall
import contracts.vibecoding.registry.ToolEffect
import contracts.vibecoding.registry.ToolFailureKind
import contracts.vibecoding.registry.ToolOutcome
import contracts.vibecoding.registry.ToolRegistry
import java.time.Instant

public class ToolReceiptLedger(
    private val registry: ToolRegistry,
    private val store: ToolReceiptStore = InMemoryToolReceiptStore(),
    private val subject: String = "default",
    private val clock: () -> Instant = { Instant.now() },
) {
    private val stateLock: Any = Any()

    public fun execute(
        call: ToolCall,
        workspaceRoot: String,
        dryRun: Boolean = false,
    ): ToolOutcome {
        val spec = registry.specOrNull(call.name) ?: return registry.execute(call, workspaceRoot, dryRun)
        if (dryRun || spec.effect == ToolEffect.READ) {
            return registry.execute(call, workspaceRoot, dryRun)
        }
        val key = ToolOperationKey.of(subject, workspaceRoot, call.name, spec.version, spec.effect, call.arguments, operationId = call.id)
        val lookup = synchronized(stateLock) { prepare(key) }
        return when (lookup) {
            ToolReceiptLookup.Absent -> {
                val outcome =
                    try {
                        registry.execute(call, workspaceRoot, dryRun)
                    } catch (e: Exception) {
                        synchronized(stateLock) { store.markUnknown(key, e.message ?: e.javaClass.simpleName, clock()) }
                        return ToolOutcome.Failure(ToolFailureKind.FAILED, e.message ?: e.javaClass.simpleName)
                    }
                synchronized(stateLock) { store.recordResult(key, outcome, clock()) }
                outcome
            }
            is ToolReceiptLookup.Replay -> lookup.outcome
            is ToolReceiptLookup.Refused -> ToolOutcome.Failure(ToolFailureKind.BLOCKED, lookup.reason)
        }
    }

    public fun lookup(key: ToolOperationKey): ToolReceipt? = store.lookup(key)

    public fun lookupResult(key: ToolOperationKey): ToolReceiptLookup =
        synchronized(stateLock) {
            val existing = findNamespace(key) ?: return@synchronized ToolReceiptLookup.Absent
            classify(existing, key)
        }

    public fun reconcile(
        key: ToolOperationKey,
        outcome: ToolOutcome,
    ) {
        synchronized(stateLock) { store.recordResult(key, outcome, clock()) }
    }

    public fun markUnknown(
        key: ToolOperationKey,
        reason: String? = null,
    ) {
        synchronized(stateLock) { store.markUnknown(key, reason, clock()) }
    }

    public fun all(): List<ToolReceipt> = store.all()

    private fun prepare(key: ToolOperationKey): ToolReceiptLookup {
        val existing = findNamespace(key)
        if (existing != null) return classify(existing, key)
        if (store.recordIntent(key, clock())) return ToolReceiptLookup.Absent
        val conflicted = findNamespace(key)
        return if (conflicted != null) classify(conflicted, key) else ToolReceiptLookup.Absent
    }

    private fun findNamespace(key: ToolOperationKey): ToolReceipt? = store.lookup(key) ?: store.all().firstOrNull { it.key.sameNamespace(key) }

    private fun classify(
        existing: ToolReceipt,
        key: ToolOperationKey,
    ): ToolReceiptLookup {
        if (existing.key.signature != key.signature) {
            return ToolReceiptLookup.Refused(
                existing,
                "RECEIPT CONFLICT [${key.toolName}]: operation ${key.signature} conflicts with receipt ${existing.key.signature}",
            )
        }
        return when (existing.status) {
            ToolReceiptStatus.COMPLETED -> {
                val outcome = existing.outcome
                if (outcome != null) {
                    ToolReceiptLookup.Replay(outcome)
                } else {
                    ToolReceiptLookup.Refused(
                        existing,
                        "RECEIPT UNKNOWN [${key.toolName}]: completed receipt has no outcome, requires lookup/reconcile before retry",
                    )
                }
            }
            ToolReceiptStatus.IN_PROGRESS, ToolReceiptStatus.UNKNOWN ->
                ToolReceiptLookup.Refused(
                    existing,
                    "RECEIPT UNKNOWN [${key.toolName}]: status ${existing.status} requires lookup/reconcile before retry",
                )
        }
    }
}
