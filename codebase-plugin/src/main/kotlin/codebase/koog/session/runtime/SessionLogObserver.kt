package codebase.koog.session.runtime

/**
 * Observer notified after an entry is durably written and visible in the journal.
 */
public fun interface SessionLogObserver {
    public fun onCommitted(entry: SessionLogEntry)
}
