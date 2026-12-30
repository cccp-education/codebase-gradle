package codebase.koog

import codebase.koog.llm.LlmProvider
import contracts.vibecoding.permissions.GrantToolAuthorizer
import contracts.vibecoding.permissions.TaskToolPermissions
import contracts.vibecoding.registry.ToolRegistry
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.slf4j.LoggerFactory

@DisableCachingByDefault(because = "Session protocol daemon — stdin/stdout interactive, non-cacheable")
public abstract class SessionProtocolDaemonTask : DefaultTask() {
    private val log = LoggerFactory.getLogger(SessionProtocolDaemonTask::class.java)

    @get:Internal
    public var llmProvider: LlmProvider? = null

    @get:Internal
    public var toolRegistry: ToolRegistry = ToolRegistry()

    @get:Input
    @get:Optional
    public abstract val allowWrite: Property<Boolean>

    @get:Input
    @get:Optional
    public abstract val allowShell: Property<Boolean>

    init {
        group = "generate"
        description = "Session protocol daemon — stdin JSON-lines SessionPrompt → stdout SessionResponse, reuses Gradle daemon"
        allowWrite.convention(false)
        allowShell.convention(false)
    }

    @TaskAction
    public fun executeDaemon() {
        toolRegistry =
            toolRegistry.withAuthorizer(
                GrantToolAuthorizer(TaskToolPermissions.grant(allowWrite.get(), allowShell.get())),
            )
        log.info("[SessionProtocolDaemon] Starting server on stdin/stdout...")
        val server =
            SessionProtocolServer(
                workspaceRoot = project.rootDir.absolutePath,
                toolRegistry = toolRegistry,
                llmProvider = llmProvider,
            )
        server.run(System.`in`, System.out)
    }
}
