package codebase.koog.session.runtime

/**
 * Thread-safe session journal enforcing journal-before-visibility.
 *
 * An entry is assigned the next monotonic 1-based sequence number, written to the
 * [SessionLogWriter] first, and only added to committed history after the write
 * succeeds. If the writer throws, nothing is committed, the observer is not
 * notified, and the exception propagates to the caller.
 *
 * The [SessionLogObserver] is notified only after the entry is committed. Observer
 * exceptions are isolated: they never roll back the committed entry and never
 * prevent later appends.
 */
public class SessionJournal(
    private val writer: SessionLogWriter,
    private val observer: SessionLogObserver? = null,
) {
    private val lock: Any = Any()
    private val committed: MutableList<SessionLogEntry> = mutableListOf()

    public fun append(
        kind: SessionLogKind,
        content: String,
        attemptId: AttemptId? = null,
        estimatedTokens: Int = 0,
    ): SessionLogEntry =
        synchronized(lock) {
            val entry =
                SessionLogEntry(
                    seq = committed.size.toLong() + 1L,
                    kind = kind,
                    attemptId = attemptId,
                    content = content,
                    estimatedTokens = estimatedTokens,
                )
            writer.write(entry)
            committed.add(entry)
            if (observer != null) {
                try {
                    observer.onCommitted(entry)
                } catch (_: Exception) {
                }
            }
            entry
        }

    public fun entries(): List<SessionLogEntry> =
        synchronized(lock) {
            committed.toList()
        }

    public fun size(): Int =
        synchronized(lock) {
            committed.size
        }

    public fun lastSeq(): Long =
        synchronized(lock) {
            committed.lastOrNull()?.seq ?: 0L
        }
}
