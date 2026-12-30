package contracts.vibecoding.registry

import contracts.vibecoding.permissions.GrantToolAuthorizer
import contracts.vibecoding.permissions.ToolAuthorizationDecision
import contracts.vibecoding.permissions.ToolAuthorizationRequest
import contracts.vibecoding.permissions.ToolAuthorizer
import contracts.vibecoding.permissions.ToolGrant
import contracts.vibecoding.schema.ToolArgumentsResult
import contracts.vibecoding.schema.ToolField
import contracts.vibecoding.schema.ToolFieldType
import contracts.vibecoding.schema.ToolSchema
import contracts.vibecoding.schema.ToolSchemaValidator
import contracts.vibecoding.tools.ExecGradleTool
import contracts.vibecoding.tools.ExecShellTool
import contracts.vibecoding.tools.ToolkitIsMissingException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
 *
 * CB-AK-1 : chemin typé (schéma + coercition + effet + hooks pré/post) ;
 * l'API historique `execute(toolName, Map<String,String>, ...)` reste un
 * adaptateur mince au-dessus du chemin typé.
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
    private val typedHandlers: MutableMap<String, TypedToolHandler> = mutableMapOf(),
    private val toolSpecs: MutableMap<String, ToolSpec> = mutableMapOf(),
    private val preHooks: MutableList<ToolPreHook> = mutableListOf(),
    private val postHooks: MutableList<ToolPostHook> = mutableListOf(),
    private val effectPolicy: ToolEffectPolicy = ToolEffectPolicy.ALLOW_ALL,
    private val authorizer: ToolAuthorizer? = null,
) {
    public companion object {
        public const val MAX_READ_FILE_SIZE: Long = 10 * 1024 * 1024 // 10 MB
        public const val MAX_OUTPUT_CHARS: Int = 8000
        public const val MAX_WRITE_CHARS: Int = 1_000_000 // ~1 MB
        private const val LEGACY_CALL_ID: String = "legacy"

        public fun readOnly(): ToolRegistry = ToolRegistry(authorizer = GrantToolAuthorizer(ToolGrant.readOnly()))

        public fun withGrant(grant: ToolGrant): ToolRegistry = ToolRegistry(authorizer = GrantToolAuthorizer(grant))
    }

    /**
     * Retourne un nouveau registre portant [authorizer] tout en partageant les
     * même état mutable que ce registre (outils, spécifications, handlers, hooks,
     * politique d'effet et audit trail) : les enregistrements restent visibles
     * des deux instances. L'éventuel `enforcementHook` existant est conservé.
     */
    public fun withAuthorizer(authorizer: ToolAuthorizer): ToolRegistry =
        ToolRegistry(
            tools = tools,
            auditTrail = auditTrail,
            handlers = handlers,
            enforcementHook = enforcementHook,
            typedHandlers = typedHandlers,
            toolSpecs = toolSpecs,
            preHooks = preHooks,
            postHooks = postHooks,
            effectPolicy = effectPolicy,
            authorizer = authorizer,
        )

    /**
     * Retourne un nouveau registre portant [hook] tout en partageant les même
     * état mutable que ce registre. L'éventuel `authorizer` existant et toute
     * autre configuration sont conservés.
     */
    public fun withEnforcementHook(hook: EnforcementHook): ToolRegistry =
        ToolRegistry(
            tools = tools,
            auditTrail = auditTrail,
            handlers = handlers,
            enforcementHook = hook,
            typedHandlers = typedHandlers,
            toolSpecs = toolSpecs,
            preHooks = preHooks,
            postHooks = postHooks,
            effectPolicy = effectPolicy,
            authorizer = authorizer,
        )

    init {
        register(
            ToolSpec(
                name = "read_file",
                description = "Read the contents of a file at the given path",
                effect = ToolEffect.READ,
                schema =
                    ToolSchema(
                        fields =
                            mapOf(
                                "path" to ToolField("Path of the file to read", ToolFieldType.Text(), required = true),
                            ),
                    ),
            ),
        )
        register(
            ToolSpec(
                name = "write_file",
                description = "Write content to a file at the given path",
                effect = ToolEffect.WRITE,
                requiresSerialExecution = true,
                schema =
                    ToolSchema(
                        fields =
                            mapOf(
                                "path" to ToolField("Path of the file to write", ToolFieldType.Text(), required = true),
                                "content" to ToolField("Full content to write", ToolFieldType.Text(), required = true),
                            ),
                    ),
            ),
        )
        register(
            ToolSpec(
                name = "edit_file",
                description = "Edit a file by replacing oldString with newString at the given path",
                effect = ToolEffect.WRITE,
                requiresSerialExecution = true,
                schema =
                    ToolSchema(
                        fields =
                            mapOf(
                                "path" to ToolField("Path of the file to edit", ToolFieldType.Text(), required = true),
                                "oldString" to ToolField("Exact text to replace", ToolFieldType.Text(), required = true),
                                "newString" to ToolField("Replacement text", ToolFieldType.Text(), required = true),
                            ),
                    ),
            ),
        )
        register(
            ToolSpec(
                name = "list_directory",
                description = "List the contents of a directory at the given path",
                effect = ToolEffect.READ,
                schema =
                    ToolSchema(
                        fields =
                            mapOf(
                                "path" to
                                    ToolField(
                                        "Directory path (defaults to workspace root)",
                                        ToolFieldType.Text(defaultValue = "."),
                                        required = false,
                                    ),
                            ),
                    ),
            ),
        )
        register(
            ToolSpec(
                name = "exit",
                description = "Exit the vibecoding loop",
                effect = ToolEffect.READ,
            ),
        )
        register(
            ToolSpec(
                name = "exec_shell",
                description = "Execute a shell command via bash -c. Returns EXIT code + stdout (max 8000 chars). DANGEROUS commands blocked.",
                effect = ToolEffect.PROCESS,
                requiresSerialExecution = true,
                schema =
                    ToolSchema(
                        fields =
                            mapOf(
                                "command" to ToolField("Shell command to execute", ToolFieldType.Text(), required = true),
                            ),
                    ),
            ),
        )
        register(
            ToolSpec(
                name = "exec_gradle",
                description = "Execute a Gradle task via ./gradlew. Returns EXIT code + stdout (max 8000 chars).",
                effect = ToolEffect.PROCESS,
                requiresSerialExecution = true,
                schema =
                    ToolSchema(
                        fields =
                            mapOf(
                                "task" to ToolField("Gradle task and its allowed arguments", ToolFieldType.Text(), required = true),
                            ),
                    ),
            ),
        )
    }

    public fun register(tool: ToolInfo) {
        tools[tool.name] = tool
    }

    public fun register(spec: ToolSpec) {
        toolSpecs[spec.name] = spec
        tools[spec.name] = ToolInfo(spec.name, spec.description)
    }

    public fun registerHandler(
        toolName: String,
        handler: ToolHandler,
    ) {
        handlers[toolName] = handler
    }

    public fun registerHandler(
        toolName: String,
        handler: TypedToolHandler,
    ) {
        typedHandlers[toolName] = handler
    }

    public fun addPreHook(hook: ToolPreHook) {
        preHooks.add(hook)
    }

    public fun addPostHook(hook: ToolPostHook) {
        postHooks.add(hook)
    }

    public fun get(name: String): ToolInfo = tools[name] ?: throw ToolkitIsMissingException(name)

    public fun spec(name: String): ToolSpec = specOrNull(name) ?: throw ToolkitIsMissingException(name)

    public fun specOrNull(name: String): ToolSpec? {
        toolSpecs[name]?.let { return it }
        tools[name]?.let { info ->
            return ToolSpec(name, info.description, ToolEffect.READ, ToolSchema.ANY)
        }
        return if (name in handlers || name in typedHandlers) {
            ToolSpec(name, "", ToolEffect.READ, ToolSchema.ANY)
        } else {
            null
        }
    }

    public fun specs(): List<ToolSpec> = toolNames().map { spec(it) }

    public fun toolCount(): Int = tools.size

    public fun toolNames(): List<String> = tools.keys.toList()

    public fun auditEntries(): List<AuditEntry> = synchronized(auditTrail) { auditTrail.toList() }

    public fun clearAudit() {
        synchronized(auditTrail) { auditTrail.clear() }
    }

    public fun execute(
        toolName: String,
        arguments: Map<String, String>,
        workspaceRoot: String,
        dryRun: Boolean = false,
    ): String {
        val jsonArguments = JsonObject(arguments.mapValues { (_, value) -> JsonPrimitive(value) })
        val call = ToolCall(id = LEGACY_CALL_ID, name = toolName, arguments = jsonArguments)
        return when (val outcome = execute(call, workspaceRoot, dryRun)) {
            is ToolOutcome.Success -> outcome.output
            is ToolOutcome.Failure -> throw toLegacyException(toolName, outcome)
        }
    }

    public fun execute(
        call: ToolCall,
        workspaceRoot: String,
        dryRun: Boolean = false,
    ): ToolOutcome {
        val start = Instant.now()
        val outcome = executeCall(call, workspaceRoot, dryRun)
        recordAudit(start, call.name, legacyArguments(call.arguments), workspaceRoot, dryRun, outcome)
        return outcome
    }

    private fun executeCall(
        call: ToolCall,
        workspaceRoot: String,
        dryRun: Boolean,
    ): ToolOutcome {
        val spec =
            specOrNull(call.name)
                ?: return ToolOutcome.Failure(
                    ToolFailureKind.UNKNOWN_TOOL,
                    ToolkitIsMissingException(call.name).message ?: "Missing tool",
                )

        var current =
            when (val validation = ToolSchemaValidator.validate(spec.schema, call.arguments)) {
                is ToolArgumentsResult.Valid -> call.copy(arguments = validation.arguments)
                is ToolArgumentsResult.Invalid -> return invalidArguments(spec, validation)
            }

        val interceptAllowed = authorizer?.allowsIntercept(call.name) ?: true
        if (interceptAllowed) {
            for (hook in preHooks) {
                when (val decision = hook.before(current, spec)) {
                    is ToolPreHookDecision.Block -> {
                        return ToolOutcome.Failure(
                            ToolFailureKind.BLOCKED,
                            "HOOK BLOCKED [${call.name}]: ${decision.reason}",
                        )
                    }
                    is ToolPreHookDecision.Proceed -> {
                        current =
                            when (val revalidated = ToolSchemaValidator.validate(spec.schema, decision.arguments)) {
                                is ToolArgumentsResult.Valid -> current.copy(arguments = revalidated.arguments)
                                is ToolArgumentsResult.Invalid -> return invalidArguments(spec, revalidated)
                            }
                    }
                }
            }
        }

        val arguments = legacyArguments(current.arguments)
        enforcementHook?.invoke(call.name, arguments)?.let { reason ->
            return ToolOutcome.Failure(ToolFailureKind.BLOCKED, "ENFORCEMENT BLOCKED [${call.name}]: $reason")
        }
        if (!effectPolicy.allows(spec.effect)) {
            return ToolOutcome.Failure(ToolFailureKind.BLOCKED, "EFFECT BLOCKED [${call.name}]: ${spec.effect} not allowed")
        }
        val decision = authorizer?.authorize(ToolAuthorizationRequest(current, spec, workspaceRoot))
        if (decision is ToolAuthorizationDecision.Deny) {
            return ToolOutcome.Failure(
                ToolFailureKind.BLOCKED,
                "AUTHORIZER DENIED [${call.name}]: ${decision.reason}",
            )
        }

        val raw =
            try {
                ToolOutcome.Success(executeInternal(call.name, current.arguments, arguments, workspaceRoot, dryRun))
            } catch (e: SecurityException) {
                ToolOutcome.Failure(ToolFailureKind.SECURITY, e.message ?: "Security violation")
            } catch (e: ToolkitIsMissingException) {
                ToolOutcome.Failure(ToolFailureKind.UNKNOWN_TOOL, e.message ?: "Unknown tool")
            } catch (e: IllegalArgumentException) {
                ToolOutcome.Failure(ToolFailureKind.INVALID_ARGUMENTS, e.message ?: "Invalid arguments")
            } catch (e: IllegalStateException) {
                ToolOutcome.Failure(ToolFailureKind.NOT_FOUND, e.message ?: "Not found")
            } catch (e: Exception) {
                ToolOutcome.Failure(ToolFailureKind.FAILED, e.message ?: e.javaClass.simpleName)
            }

        if (!interceptAllowed) {
            return raw
        }
        return applyPostHooks(current, raw)
    }

    private fun invalidArguments(
        spec: ToolSpec,
        invalid: ToolArgumentsResult.Invalid,
    ): ToolOutcome {
        val details = invalid.violations.joinToString("; ") { "${it.path}: ${it.message}" }
        return ToolOutcome.Failure(ToolFailureKind.INVALID_ARGUMENTS, "Invalid arguments for ${spec.name}: $details")
    }

    private fun applyPostHooks(
        call: ToolCall,
        outcome: ToolOutcome,
    ): ToolOutcome {
        var current = outcome
        for (hook in postHooks) {
            val hooked = hook.after(call, current)
            val merged = (current.diagnostics + hooked.diagnostics).distinct()
            current =
                when (current) {
                    is ToolOutcome.Success -> current.copy(diagnostics = merged)
                    is ToolOutcome.Failure -> current.copy(diagnostics = merged)
                }
        }
        return current
    }

    private fun recordAudit(
        start: Instant,
        toolName: String,
        arguments: Map<String, String>,
        workspaceRoot: String,
        dryRun: Boolean,
        outcome: ToolOutcome,
    ) {
        val entry =
            when (outcome) {
                is ToolOutcome.Success -> {
                    AuditEntry(start, toolName, arguments, dryRun, result = outcome.output.take(500), workspaceRoot = workspaceRoot)
                }
                is ToolOutcome.Failure -> {
                    AuditEntry(start, toolName, arguments, dryRun, result = "", error = outcome.message, workspaceRoot = workspaceRoot)
                }
            }
        synchronized(auditTrail) { auditTrail.add(entry) }
    }

    private fun toLegacyException(
        toolName: String,
        failure: ToolOutcome.Failure,
    ): Exception =
        when (failure.kind) {
            ToolFailureKind.UNKNOWN_TOOL -> ToolkitIsMissingException(toolName)
            ToolFailureKind.INVALID_ARGUMENTS -> IllegalArgumentException(failure.message)
            ToolFailureKind.BLOCKED, ToolFailureKind.SECURITY -> SecurityException(failure.message)
            ToolFailureKind.NOT_FOUND, ToolFailureKind.FAILED -> IllegalStateException(failure.message)
        }

    private fun legacyArguments(arguments: JsonObject): Map<String, String> =
        arguments.mapValues { (_, value) ->
            when (value) {
                is JsonPrimitive -> value.content
                else -> value.toString()
            }
        }

    private fun executeInternal(
        toolName: String,
        jsonArguments: JsonObject,
        arguments: Map<String, String>,
        workspaceRoot: String,
        dryRun: Boolean,
    ): String {
        typedHandlers[toolName]?.let { handler ->
            return if (dryRun) "DRY RUN: $toolName($arguments)" else handler(jsonArguments, workspaceRoot)
        }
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
