package codebase.koog

import codebase.koog.governance.GovernanceContextLoader
import codebase.koog.llm.LlmProvider
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.fasterxml.jackson.module.kotlin.readValue
import contracts.session.SessionPrompt
import contracts.session.SessionResponse
import contracts.session.SessionStatus
import contracts.vibecoding.registry.ToolRegistry
import org.slf4j.LoggerFactory
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PrintWriter
import java.util.Scanner
import java.util.UUID

public class SessionProtocolServer(
    private val workspaceRoot: String,
    private val toolRegistry: ToolRegistry = ToolRegistry(),
    private val llmProvider: LlmProvider? = null,
    private val eventStream: ToolEventStream? = null,
    private val liveContextInjector: LiveContextInjector? = null,
    public var lastAgentContext: contracts.session.AgentContext? = null,
) {
    private val log = LoggerFactory.getLogger(SessionProtocolServer::class.java)
    private val mapper = jacksonObjectMapper()

    public fun run(
        stdin: InputStream,
        stdout: OutputStream,
    ) {
        val scanner = Scanner(stdin, Charsets.UTF_8)
        val writer = PrintWriter(stdout, true, Charsets.UTF_8)

        while (scanner.hasNextLine()) {
            val line = scanner.nextLine().trim()
            if (line.isBlank()) continue

            val sessionPrompt =
                try {
                    mapper.readValue<SessionPrompt>(line)
                } catch (e: Exception) {
                    log.warn("[SessionProtocolServer] Failed to parse prompt: {}", e.message)
                    val errorResponse =
                        SessionResponse(
                            sessionId = UUID.randomUUID(),
                            output = "Invalid JSON: ${e.message}",
                            status = SessionStatus.ERROR,
                        )
                    writer.println(mapper.writeValueAsString(errorResponse))
                    continue
                }

            if (sessionPrompt.prompt.isBlank()) {
                writer.flush()
                break
            }

            try {
                eventStream?.currentSessionId = sessionPrompt.sessionId.toString()
                val response = executePrompt(sessionPrompt)
                writer.println(mapper.writeValueAsString(response))
            } catch (e: Exception) {
                log.error("[SessionProtocolServer] Error executing prompt: {}", e.message)
                val errorResponse =
                    SessionResponse(
                        sessionId = sessionPrompt.sessionId,
                        output = "Error: ${e.message}",
                        status = SessionStatus.ERROR,
                    )
                writer.println(mapper.writeValueAsString(errorResponse))
            }
            writer.flush()
        }

        writer.flush()
    }

    private fun executePrompt(sessionPrompt: SessionPrompt): SessionResponse {
        val agentContext = resolveAgentContext(sessionPrompt)
        val engine =
            SessionProtocolEngine(
                toolRegistry = toolRegistry,
                llmProvider = llmProvider,
                eventStream = eventStream,
                liveContextInjector = liveContextInjector,
            )
        return engine.executeVibecoding(
            promptText = sessionPrompt.prompt,
            workspaceRootPath = workspaceRoot,
            maxActions = sessionPrompt.maxActions,
            sessionId = sessionPrompt.sessionId,
            agentContext = agentContext,
            model = sessionPrompt.model,
        )
    }

    private fun resolveAgentContext(sessionPrompt: SessionPrompt): contracts.session.AgentContext =
        sessionPrompt.context ?: try {
            log.info("[SessionProtocolServer] No context provided — auto-loading governance from {}", workspaceRoot)
            val root = File(workspaceRoot)
            val ctx = GovernanceContextLoader(graphFile = root.resolve("office/graph.json")).load(root)
            lastAgentContext = ctx
            ctx
        } catch (e: Exception) {
            log.warn("[SessionProtocolServer] Failed to auto-load governance context: {} — continuing without context", e.message)
            contracts.session.AgentContext()
        }
}
