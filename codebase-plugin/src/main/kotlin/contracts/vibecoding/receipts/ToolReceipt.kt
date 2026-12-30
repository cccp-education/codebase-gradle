package contracts.vibecoding.receipts

import contracts.vibecoding.registry.ToolOutcome
import java.time.Instant

public enum class ToolReceiptStatus {
    IN_PROGRESS,
    COMPLETED,
    UNKNOWN,
}

public data class ToolReceipt(
    val key: ToolOperationKey,
    val status: ToolReceiptStatus,
    val outcome: ToolOutcome? = null,
    val reason: String? = null,
    val recordedAt: Instant,
)

public sealed interface ToolReceiptLookup {
    public data object Absent : ToolReceiptLookup

    public data class Replay(
        val outcome: ToolOutcome,
    ) : ToolReceiptLookup

    public data class Refused(
        val existing: ToolReceipt,
        val reason: String,
    ) : ToolReceiptLookup
}
