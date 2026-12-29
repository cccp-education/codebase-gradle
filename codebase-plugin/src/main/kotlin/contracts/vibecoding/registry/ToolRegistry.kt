package contracts.vibecoding.registry

import contracts.vibecoding.tools.ExecGradleTool
import contracts.vibecoding.tools.ExecShellTool
import contracts.vibecoding.tools.ToolkitIsMissingException
import java.io.File
import java.nio.file.Paths
import java.time.Instant

public data class ToolInfo(
    val name: String,
    val description: String,
)

public data class AuditEntry(
    val timestamp: Instant,
    val tool: String,
    val arguments: Map<String, String>,
    val dryRun: Boolean,
    val result: String,
    val error: String? = null,
    val workspaceRoot: String = "",
)

/**
 * ToolRegistry — registre des 7 outils vibecoding.
 * Exécution pure, sans dépendance Gradle.
 * Extraite de codebase.koog dans N0 pour partage N1→N2 sans violation DAG.
 */
public typealias ToolHandler = (toolName: String, arguments: Map<String, String>, workspaceRoot: String) -> String

/**
 * Hook optionnel appele avant toute execution d'outil.
 * Retourne `null` si l'appel est autorise, sinon le motif du blocage.
 * Permet a un moteur N1 (ex: AgenticExecutor) d'interdire nativement
 * exec_shell / exec_gradle sans dependance N0 -> N1.
 */
public typealias EnforcementHook = (toolName: String, arguments: Map<String, String>) -> String?

public class ToolRegistry(
    private val tools: MutableMap<String, ToolInfo> = mutableMapOf(),
    private val auditTrail: MutableList<AuditEntry> = mutableListOf(),
    private val handlers: MutableMap<String, ToolHandler> = mutableMapOf(),
    private val enforcementHook: EnforcementHook? = null,
) {
    public companion object {
        public const val MAX_READ_FILE_SIZE: Long = 10 * 1024 * 1024 // 10 MB
        public const val MAX_OUTPUT_CHARS: Int = 8000
        public const val MAX_WRITE_CHARS: Int = 1_000_000 // ~1 MB
    }

    init {
        register(ToolInfo("read_file", "Read the contents of a file at the given path"))
        register(ToolInfo("write_file", "Write content to a file at the given path"))
        register(ToolInfo("edit_file", "Edit a file by replacing oldString with newString at the given path"))
        register(ToolInfo("list_directory", "List the contents of a directory at the given path"))
        register(ToolInfo("exit", "Exit the vibecoding loop"))
        register(ToolInfo("exec_shell", "Execute a shell command via bash -c. Returns EXIT code + stdout (max 8000 chars). DANGEROUS commands blocked."))
        register(ToolInfo("exec_gradle", "Execute a Gradle task via ./gradlew. Returns EXIT code + stdout (max 8000 chars)."))
    }

    public fun register(tool: ToolInfo) {
        tools[tool.name] = tool
    }

    public fun registerHandler(
        toolName: String,
        handler: ToolHandler,
    ) {
        handlers[toolName] = handler
    }

    public fun get(name: String): ToolInfo = tools[name] ?: throw ToolkitIsMissingException(name)

    public fun toolCount(): Int = tools.size

    public fun toolNames(): List<String> = tools.keys.toList()

    public fun auditEntries(): List<AuditEntry> = auditTrail.toList()

    public fun clearAudit() {
        auditTrail.clear()
    }

    public fun execute(
        toolName: String,
        arguments: Map<String, String>,
        workspaceRoot: String,
        dryRun: Boolean = false,
    ): String {
        val start = Instant.now()
        enforcementHook?.invoke(toolName, arguments)?.let { reason ->
            val message = "ENFORCEMENT BLOCKED [$toolName]: $reason"
            auditTrail.add(AuditEntry(start, toolName, arguments, dryRun, result = "", error = message, workspaceRoot = workspaceRoot))
            throw SecurityException(message)
        }
        val result =
            try {
                executeInternal(toolName, arguments, workspaceRoot, dryRun)
            } catch (e: SecurityException) {
                auditTrail.add(AuditEntry(start, toolName, arguments, dryRun, result = "", error = e.message, workspaceRoot = workspaceRoot))
                throw e
            } catch (e: Exception) {
                auditTrail.add(AuditEntry(start, toolName, arguments, dryRun, result = "", error = e.message, workspaceRoot = workspaceRoot))
                throw e
            }
        auditTrail.add(AuditEntry(start, toolName, arguments, dryRun, result = result.take(500), workspaceRoot = workspaceRoot))
        return result
    }

    private fun executeInternal(
        toolName: String,
        arguments: Map<String, String>,
        workspaceRoot: String,
        dryRun: Boolean,
    ): String {
        handlers[toolName]?.let { handler ->
            return if (dryRun) "DRY RUN: $toolName($arguments)" else handler(toolName, arguments, workspaceRoot)
        }
        return when (toolName) {
            "read_file" -> {
                val path = arguments["path"] ?: throw IllegalArgumentException("read_file requires 'path'")
                val file = resolvePath(path, workspaceRoot)
                if (!file.exists()) throw IllegalStateException("File not found: ${file.absolutePath}")
                val maxSize = MAX_READ_FILE_SIZE
                if (file.length() > maxSize) {
                    throw SecurityException(
                        "File too large: ${file.length()} bytes exceeds 10 MB limit (${file.absolutePath})",
                    )
                }
                file.readText().take(MAX_OUTPUT_CHARS)
            }
            "write_file" -> {
                val path = arguments["path"] ?: throw IllegalArgumentException("write_file requires 'path'")
                val content = arguments["content"] ?: throw IllegalArgumentException("write_file requires 'content'")
                if (content.length > MAX_WRITE_CHARS) {
                    throw IllegalArgumentException(
                        "write_file content exceeds $MAX_WRITE_CHARS chars (${content.length})",
                    )
                }
                val file = resolvePath(path, workspaceRoot)
                if (dryRun) return "DRY RUN: would write ${content.length} chars to ${file.absolutePath}"
                file.parentFile.mkdirs()
                file.writeText(content)
                "File written: ${file.absolutePath}"
            }
            "edit_file" -> {
                val path = arguments["path"] ?: throw IllegalArgumentException("edit_file requires 'path'")
                val oldString = arguments["oldString"] ?: throw IllegalArgumentException("edit_file requires 'oldString'")
                val newString = arguments["newString"] ?: throw IllegalArgumentException("edit_file requires 'newString'")
                if (newString.length > MAX_WRITE_CHARS) {
                    throw IllegalArgumentException(
                        "edit_file newString exceeds $MAX_WRITE_CHARS chars (${newString.length})",
                    )
                }
                val file = resolvePath(path, workspaceRoot)
                if (!file.exists()) throw IllegalStateException("File not found: ${file.absolutePath}")
                if (dryRun) return "DRY RUN: would replace in ${file.absolutePath} (${oldString.length}→${newString.length} chars)"
                val original = file.readText()
                if (!original.contains(oldString)) throw IllegalStateException("oldString not found in file: ${file.absolutePath}")
                val updated = original.replace(oldString, newString)
                if (updated.length > MAX_WRITE_CHARS) {
                    throw IllegalArgumentException(
                        "edit_file resulting content exceeds $MAX_WRITE_CHARS chars (${updated.length})",
                    )
                }
                file.writeText(updated)
                "File edited: ${file.absolutePath}"
            }
            "list_directory" -> {
                val path = arguments["path"] ?: "."
                val dir = resolvePath(path, workspaceRoot)
                if (!dir.isDirectory) throw IllegalStateException("Not a directory: ${dir.absolutePath}")
                dir.listFiles()?.joinToString("\n") { "${if (it.isDirectory) "d" else "f"} ${it.name}" } ?: ""
            }
            "exit" -> "Vibecoding loop terminated"
            "exec_shell" -> {
                val command = arguments["command"] ?: throw IllegalArgumentException("exec_shell requires 'command'")
                if (dryRun) return "DRY RUN: would execute shell command: $command"
                ExecShellTool.executeBlocking(command, workspaceRoot)
            }
            "exec_gradle" -> {
                val task = arguments["task"] ?: throw IllegalArgumentException("exec_gradle requires 'task'")
                if (dryRun) return "DRY RUN: would execute gradle task: $task"
                ExecGradleTool.executeBlocking(task, workspaceRoot)
            }
            else -> throw ToolkitIsMissingException(toolName)
        }
    }

    private fun resolvePath(
        path: String,
        workspaceRoot: String,
    ): File {
        val rootPath = Paths.get(workspaceRoot).normalize().toAbsolutePath()
        val resolvedPath = rootPath.resolve(path).normalize().toAbsolutePath()
        if (!resolvedPath.startsWith(rootPath)) {
            throw SecurityException("Path traversal blocked: '$path' resolved to '$resolvedPath' outside workspaceRoot '$rootPath'")
        }
        return resolvedPath.toFile()
    }
}
