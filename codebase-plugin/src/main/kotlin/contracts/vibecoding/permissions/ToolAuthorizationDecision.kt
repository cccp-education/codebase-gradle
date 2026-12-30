package contracts.vibecoding.permissions

public sealed interface ToolAuthorizationDecision {
    public data object Allow : ToolAuthorizationDecision

    public data class Deny(
        val reason: String,
    ) : ToolAuthorizationDecision
}
