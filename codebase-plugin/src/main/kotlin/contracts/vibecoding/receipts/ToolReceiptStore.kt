package contracts.vibecoding.receipts

import contracts.vibecoding.registry.ToolOutcome
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

public interface ToolReceiptStore {
    public fun lookup(key: ToolOperationKey): ToolReceipt?

    public fun recordIntent(
        key: ToolOperationKey,
        recordedAt: Instant = Instant.now(),
    ): Boolean

    public fun recordResult(
        key: ToolOperationKey,
        outcome: ToolOutcome,
        recordedAt: Instant = Instant.now(),
    )

    public fun markUnknown(
        key: ToolOperationKey,
        reason: String?,
        recordedAt: Instant = Instant.now(),
    )

    public fun all(): List<ToolReceipt>
}

public class InMemoryToolReceiptStore : ToolReceiptStore {
    private val receipts: ConcurrentHashMap<ToolOperationKey, ToolReceipt> = ConcurrentHashMap()
    private val lock: Any = Any()

    override fun lookup(key: ToolOperationKey): ToolReceipt? = receipts[key]

    override fun recordIntent(
        key: ToolOperationKey,
        recordedAt: Instant,
    ): Boolean =
        synchronized(lock) {
            if (receipts.values.any { it.key.sameNamespace(key) }) {
                false
            } else {
                receipts[key] = ToolReceipt(key, ToolReceiptStatus.IN_PROGRESS, null, null, recordedAt)
                true
            }
        }

    override fun recordResult(
        key: ToolOperationKey,
        outcome: ToolOutcome,
        recordedAt: Instant,
    ) {
        synchronized(lock) {
            val resolvedKey = receipts[key]?.key ?: key
            receipts[resolvedKey] = ToolReceipt(resolvedKey, ToolReceiptStatus.COMPLETED, outcome, null, recordedAt)
        }
    }

    override fun markUnknown(
        key: ToolOperationKey,
        reason: String?,
        recordedAt: Instant,
    ) {
        synchronized(lock) {
            val resolvedKey = receipts[key]?.key ?: key
            receipts[resolvedKey] = ToolReceipt(resolvedKey, ToolReceiptStatus.UNKNOWN, null, reason, recordedAt)
        }
    }

    override fun all(): List<ToolReceipt> = receipts.values.toList()
}
