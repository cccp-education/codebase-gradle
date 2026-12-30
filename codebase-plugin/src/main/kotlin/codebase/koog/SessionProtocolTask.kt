package codebase.koog

import codebase.koog.agentic.GovernanceEnforcementWirer
import codebase.koog.governance.GovernanceContextLoader
import codebase.koog.llm.LlmProvider
import codebase.koog.llm.cache.CachingLlmProvider
import codebase.koog.llm.cache.InMemoryLlmResponseCache
import contracts.session.AgentContext
import contracts.session.SessionResponse
import contracts.session.SessionStatus
import contracts.vibecoding.permissions.GrantToolAuthorizer
import contracts.vibecoding.permissions.TaskToolPermissions
import contracts.vibecoding.registry.ToolRegistry
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import org.slf4j.LoggerFactory
import java.io.File
import java.util.UUID

@DisableCachingByDefault(because = "Session protocol — LLM calls non-deterministic, non-cacheable")
public abstract class SessionProtocolTask : DefaultTask() {
    private val log = LoggerFactory.getLogger(SessionProtocolTask::class.java)

    @get:Internal
    public var llmProvider: LlmProvider? = null

    @get:Internal
    public var toolRegistry: ToolRegistry = ToolRegistry()

    @get:Internal
    public var lifecycleManager: SessionProtocolLifecycleManager? = null

    @get:Internal
    public var eventStream: ToolEventStream? = null

    @get:Internal
    public var liveContextInjector: LiveContextInjector? = null

    @get:Internal
    public var lastAgentContext: AgentContext? = null

    @get:Input
    @get:Optional
    @get:Option(option = "prompt", description = "Prompt utilisateur à exécuter")
    public abstract val prompt: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "sessionId", description = "ID de session (UUID). Généré automatiquement si absent.")
    public abstract val sessionId: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "maxActions", description = "Nombre maximum d'actions (défaut 10)")
    public abstract val maxActions: Property<Int>

    @get:Input
    @get:Optional
    @get:Option(option = "model", description = "Modèle LLM à utiliser")
    public abstract val model: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "action", description = "Action lifecycle: create, resume, close, list")
    public abstract val action: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "allowWrite", description = "Autorise les outils d'écriture (write_file, edit_file) — défaut false")
    public abstract val allowWrite: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "allowShell", description = "Autorise les outils shell/gradle (exec_shell, exec_gradle, gradle_*) — défaut false")
    public abstract val allowShell: Property<Boolean>

    @get:Input
    @get:Optional
    @get:Option(option = "llmCache", description = "Active le cache de réponses LLM en mémoire pour cette exécution (opt-in, défaut false)")
    public abstract val llmCache: Property<Boolean>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    @get:Optional
    @get:Option(option = "contextFile", description = "Fichier JSON AgentContext (optionnel)")
    public abstract val contextFile: RegularFileProperty

    @get:OutputFile
    @get:Optional
    @get:Option(option = "responseFile", description = "Fichier de sortie SessionResponse JSON")
    public abstract val responseFile: RegularFileProperty

    @get:Internal
    public abstract val workspaceRoot: RegularFileProperty

    init {
        group = "generate"
        description = "Session protocol — reçoit SessionPrompt, exécute VibecodingGraph, retourne SessionResponse"
        prompt.convention("")
        sessionId.convention("")
        maxActions.convention(10)
        model.convention("")
        action.convention("create")
        allowWrite.convention(false)
        allowShell.convention(false)
        llmCache.convention(false)
    }

    private fun resolveLifecycleManager(): SessionProtocolLifecycleManager =
        lifecycleManager ?: SessionProtocolLifecycleManager(
            project.layout.buildDirectory
                .dir("session-protocol")
                .get()
                .asFile,
        )

    @TaskAction
    public fun executeProtocol() {
        val actionValue = action.getOrElse("create")
        when (actionValue) {
            "create" -> executeCreate()
            "resume" -> executeResume()
            "close" -> executeClose()
            "list" -> executeList()
            else -> throw IllegalArgumentException("Unknown action: $actionValue. Valid: create, resume, close, list")
        }
    }

    private fun executeCreate() {
        val promptText = requirePrompt()
        val explicitSessionId = sessionId.getOrElse("").takeUnless { it.isBlank() }

        val lifecycleMgr = resolveLifecycleManager()
        val lifecycleState =
            lifecycleMgr.create(
                prompt = promptText,
                model = model.getOrElse("").takeIf { it.isNotBlank() },
                sessionId = explicitSessionId,
            )

        val response = executeVibecoding(promptText, UUID.fromString(lifecycleState.sessionId))

        val json = buildResponseJson(response)
        lifecycleMgr.updateResponse(lifecycleState.sessionId, json)

        val outputFile = resolveOutputFile()
        outputFile.writeText(json, Charsets.UTF_8)
        log.info("[SessionProtocol] Created session {} — response -> {}", lifecycleState.sessionId, outputFile.absolutePath)

        if (response.status == SessionStatus.ERROR) {
            throw RuntimeException("Session protocol failed: ${response.output}")
        }
    }

    private fun executeResume() {
        val promptText = requirePrompt()
        val parentId = requireSessionId()

        val lifecycleMgr = resolveLifecycleManager()
        val childState = lifecycleMgr.resume(parentId)

        val response = executeVibecoding(promptText, UUID.fromString(childState.sessionId))

        val json = buildResponseJson(response)
        lifecycleMgr.updateResponse(childState.sessionId, json)

        val outputFile = resolveOutputFile()
        outputFile.writeText(json, Charsets.UTF_8)
        log.info("[SessionProtocol] Resumed session {} -> child {} -> response -> {}", parentId, childState.sessionId, outputFile.absolutePath)

        if (response.status == SessionStatus.ERROR) {
            throw RuntimeException("Session protocol failed: ${response.output}")
        }
    }

    private fun executeClose() {
        val sid = requireSessionId()
        val lifecycleMgr = resolveLifecycleManager()
        lifecycleMgr.close(sid)
        log.info("[SessionProtocol] Closed session {}", sid)
    }

    private fun executeList() {
        val lifecycleMgr = resolveLifecycleManager()
        val sessions = lifecycleMgr.list()
        val outputFile = resolveOutputFile()
        val json = buildResponseJson(buildListResponse(sessions))
        outputFile.writeText(json, Charsets.UTF_8)
        log.info("[SessionProtocol] Listed {} sessions -> {}", sessions.size, outputFile.absolutePath)
    }

    private fun executeVibecoding(
        promptText: String,
        sid: UUID,
    ): SessionResponse {
        val agentContext =
            if (contextFile.isPresent) {
                parseContextFile(contextFile.get().asFile)
            } else {
                loadGovernanceContext()
            }
        lastAgentContext = agentContext

        log.info("[SessionProtocol] Executing session {} — prompt={}", sid, promptText)

        // CB-AKW-1 : lecture seule par défaut, write/shell en opt-in.
        toolRegistry =
            toolRegistry.withAuthorizer(
                GrantToolAuthorizer(TaskToolPermissions.grant(allowWrite.get(), allowShell.get())),
            )

        // V-9.14 Auto-activation du hook d'interdiction depuis la gouvernance locale
        val workspaceRootFile = workspaceRoot.asFile.get()
        val wiredToolRegistry = GovernanceEnforcementWirer.wire(toolRegistry, workspaceRootFile)
        if (wiredToolRegistry !== toolRegistry) {
            log.info("[SessionProtocol] Governance enforcement hook activated")
            toolRegistry = wiredToolRegistry
        }

        val baseProvider = llmProvider
        val effectiveProvider =
            if (llmCache.get() && baseProvider != null) {
                val modelKey = "sessionProtocol:${model.getOrElse("").ifBlank { "default" }}"
                CachingLlmProvider(baseProvider, InMemoryLlmResponseCache(), modelKey = modelKey)
            } else {
                baseProvider
            }
        val engine =
            SessionProtocolEngine(
                toolRegistry = toolRegistry,
                llmProvider = effectiveProvider,
                eventStream = eventStream,
                liveContextInjector = liveContextInjector,
            )
        return engine.executeVibecoding(
            promptText = promptText,
            workspaceRootPath = workspaceRoot.asFile.get().absolutePath,
            maxActions = maxActions.get(),
            sessionId = sid,
            agentContext = agentContext,
            model = model.getOrElse("").takeIf { it.isNotBlank() },
        )
    }

    private fun requirePrompt(): String {
        val text = prompt.getOrElse("")
        if (text.isBlank()) {
            throw IllegalArgumentException("prompt cannot be blank — use -Pprompt=\"...\" or --prompt=\"...\"")
        }
        return text
    }

    private fun requireSessionId(): String {
        val sid = sessionId.getOrElse("")
        if (sid.isBlank()) {
            throw IllegalArgumentException("sessionId is required for this action — use -PsessionId=\"...\" or --sessionId=\"...\"")
        }
        return sid
    }

    private fun resolveOutputFile(): File =
        if (responseFile.isPresent) {
            responseFile.get().asFile
        } else {
            val dir =
                project.layout.buildDirectory
                    .dir("session-protocol")
                    .get()
                    .asFile
            dir.mkdirs()
            File(dir, "session-response.json")
        }

    private fun buildListResponse(sessions: List<SessionLifecycleState>): SessionResponse {
        val lines =
            sessions.map { s ->
                "[${s.status.name}] ${s.sessionId.take(8)}... | ${s.prompt.take(60)} | model=${s.model ?: "default"} | created=${s.createdAt}"
            }
        return SessionResponse(
            sessionId = UUID.randomUUID(),
            output = if (lines.isEmpty()) "No sessions found." else lines.joinToString("\n"),
            status = SessionStatus.COMPLETED,
        )
    }

    private fun loadGovernanceContext(): AgentContext {
        val root = workspaceRoot.asFile.getOrNull() ?: return AgentContext()
        return try {
            log.info("[SessionProtocol] No contextFile provided — loading governance context from {}", root.absolutePath)
            GovernanceContextLoader(graphFile = root.resolve("office/graph.json")).load(root)
        } catch (e: Exception) {
            log.warn("[SessionProtocol] Failed to auto-load governance context: {} — continuing without context", e.message)
            AgentContext()
        }
    }

    private fun parseContextFile(file: File): AgentContext {
        val content = file.readText(Charsets.UTF_8)
        return try {
            val mapper =
                com.fasterxml.jackson.databind
                    .ObjectMapper()
            mapper.readValue(content, AgentContext::class.java)
        } catch (e: Exception) {
            log.warn("[SessionProtocol] Failed to parse context file: {}", e.message)
            AgentContext()
        }
    }

    private fun buildResponseJson(response: SessionResponse): String {
        val mapper =
            com.fasterxml.jackson.databind
                .ObjectMapper()
        return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(response)
    }
}
