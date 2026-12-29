package codebase.koog

public data class SessionLifecycleState(
    val sessionId: String,
    val prompt: String,
    val model: String?,
    val status: LifecycleStatus,
    val parentSessionId: String?,
    val lastResponseJson: String?,
    val createdAt: java.time.Instant,
    val updatedAt: java.time.Instant,
)

public enum class LifecycleStatus {
    CREATED,
    RUNNING,
    CLOSED,
}
