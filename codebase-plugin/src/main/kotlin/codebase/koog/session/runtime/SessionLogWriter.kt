package codebase.koog.session.runtime

/**
 * Durable session journal port. Implementations may throw; a failed write is
 * propagated to the caller and leaves nothing committed.
 */
public fun interface SessionLogWriter {
    public fun write(entry: SessionLogEntry)
}
