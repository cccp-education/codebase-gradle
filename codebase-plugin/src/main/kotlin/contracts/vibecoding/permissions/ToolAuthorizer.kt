package contracts.vibecoding.permissions

/**
 * Authorizer de permissions d'outils (CB-AK-6).
 *
 * `allowsIntercept` décide si les hooks pré/post peuvent intercepter un appel ;
 * le défaut autorise l'interception (comportement historique).
 */
public fun interface ToolAuthorizer {
    public fun authorize(request: ToolAuthorizationRequest): ToolAuthorizationDecision

    public fun allowsIntercept(toolName: String): Boolean = true
}
