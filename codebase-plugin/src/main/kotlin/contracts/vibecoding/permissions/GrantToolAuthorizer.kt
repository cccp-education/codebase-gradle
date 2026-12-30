package contracts.vibecoding.permissions

/**
 * Authorizer fondé sur un [ToolGrant] figé : autorise un appel si le grant
 * couvre le nom d'outil ET son effet.
 */
public class GrantToolAuthorizer(
    public val grant: ToolGrant,
) : ToolAuthorizer {
    override fun authorize(request: ToolAuthorizationRequest): ToolAuthorizationDecision {
        val call = request.call
        val effect = request.spec.effect
        return if (grant.allows(call.name, effect)) {
            ToolAuthorizationDecision.Allow
        } else {
            ToolAuthorizationDecision.Deny("tool '${call.name}' with effect $effect not granted")
        }
    }

    override fun allowsIntercept(toolName: String): Boolean = grant.allowsIntercept(toolName)
}
