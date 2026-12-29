package contracts.vibecoding.tools

public class ToolkitIsMissingException(
    toolName: String?,
) : Exception(buildMessage(toolName)) {
    public companion object {
        private fun buildMessage(toolName: String?): String =
            if (toolName == null) {
                "Missing tool in the registry"
            } else {
                "Toolkit is missing the tool '$toolName' in the vibecoding agent registry"
            }
    }
}
