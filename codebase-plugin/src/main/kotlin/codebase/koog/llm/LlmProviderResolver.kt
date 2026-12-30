package codebase.koog.llm

import codebase.koog.llm.cache.CachingLlmProvider
import codebase.koog.llm.cache.LlmResponseCache
import codebase.koog.llm.pool.OllamaInstanceFactory
import codebase.koog.llm.pool.OllamaInstanceScanner
import codebase.koog.llm.pool.OllamaLlmProvider
import codebase.koog.llm.pool.OllamaPool
import codebase.koog.llm.pool.port.EnvironmentReader
import codebase.koog.llm.routing.ModelRoutingRequest
import codebase.koog.llm.routing.OllamaModelRouting
import codebase.koog.llm.routing.RoutedModelResolver
import codebase.koog.llm.routing.ThinkingLevel
import codebase.koog.llm.routing.VirtualModelRouter
import codebase.rag.GeminiConfig
import contracts.llmpool.LlmInstance
import contracts.llmpool.RotationStrategy
import kotlinx.coroutines.runBlocking

/**
 * Resolves an [LlmProvider] from a model name.
 *
 * Zero file-based configuration. Secrets live exclusively in environment
 * variables (GEMINI_API_KEY) — never in gradle.properties or any versioned file.
 *
 * Mapping:
 * - "gemini" → [GeminiLlmProvider]
 * - "ollama", "" → [OllamaLlmProvider] backed by Gemma4 Cloud pool
 *   (ROUND_ROBIN rotation across live ports discovered by [OllamaInstanceScanner]
 *   when `OLLAMA_POOL_PORTS` is absent, or from `OLLAMA_POOL_PORTS` when set)
 * - any other string → [OllamaLlmProvider] single-instance with that model name
 *
 * NOTE: blank model is handled by the caller (VibecodingTask) — no provider
 * is injected when model is empty, preserving deterministic/backward-compat mode.
 */
public object LlmProviderResolver {
    private const val DEFAULT_HOST = "http://localhost:%d"
    private const val DEFAULT_PORT = 11437

    /** Modèle par défaut pour le pool Gemma4 — aligné sur OllamaPoolTest */
    private const val DEFAULT_MODEL = "gpt-oss:120b-cloud"

    /** Factory injectable pour les tests — ne jamais utiliser en production. */
    internal var scannerFactory: () -> OllamaInstanceScanner = { OllamaInstanceScanner() }

    /** Environment reader injectable pour les tests. */
    internal var environmentReader: () -> EnvironmentReader = { EnvironmentReader { System.getenv(it) } }

    public fun resolve(model: String): LlmProvider =
        when (model.lowercase().trim()) {
            "gemini" -> GeminiLlmProvider(GeminiConfig())
            "ollama", "" ->
                OllamaLlmProvider(
                    OllamaPool(
                        resolveOllamaInstances(),
                        rotationStrategy = RotationStrategy.ROUND_ROBIN,
                    ),
                )
            else -> {
                val port =
                    parsePorts(
                        System
                            .getenv("OLLAMA_BASE_URL")
                            ?.removePrefix("http://localhost:")
                            ?: DEFAULT_PORT.toString(),
                    ).first()
                val instance =
                    LlmInstance(
                        id = "custom",
                        baseUrl = DEFAULT_HOST.format(port),
                        model = model,
                    )
                OllamaLlmProvider(OllamaPool(listOf(instance)))
            }
        }

    /**
     * Routes a virtual model request to an approved physical [LlmInstance].
     *
     * The default [router] is [OllamaModelRouting.defaultRouter] (29 Ollama ports 11437..11465,
     * virtual model `"auto"`, `gpt-oss:120b-cloud` HIGH/costRank 1, `gemma4:31b-cloud`
     * MEDIUM/costRank 0, unknown `maxContextTokens = null`). Routing never accepts a
     * model-specified target outside the router's approved set and never falls back to an
     * unapproved target.
     *
     * Failure is explicit: an unknown virtual model throws [ModelRoutingException] with
     * `NO_VIRTUAL_MODEL`, a thinking level no approved target supports throws
     * `NO_TARGET_SUPPORTS_THINKING_LEVEL`, and a positive [requiredTokens] fails closed
     * (`NO_TARGET_FITS_BUDGET`) when no target has a known capacity fitting the budget —
     * default router targets all have `maxContextTokens = null`, so `requiredTokens > 0`
     * always fails on the default router.
     *
     * @throws codebase.koog.llm.routing.ModelRoutingException when the request is unroutable
     */
    public fun resolveRoutedTarget(
        thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
        requiredTokens: Long = 0,
        virtualModel: String = OllamaModelRouting.DEFAULT_VIRTUAL_MODEL,
        router: VirtualModelRouter = OllamaModelRouting.defaultRouter(),
    ): LlmInstance {
        val request =
            ModelRoutingRequest(
                virtualModel = virtualModel,
                thinkingLevel = thinkingLevel,
                requiredTokens = requiredTokens,
            )
        val target = RoutedModelResolver.resolve(router, request)
        return RoutedModelResolver.toLlmInstance(target)
    }

    /**
     * Resolves an [LlmProvider] backed by a single routed Ollama instance.
     *
     * The instance is resolved through [resolveRoutedTarget] (same explicit failure
     * semantics, no silent fallback outside approved targets) and wrapped in an
     * [OllamaLlmProvider] with a single-instance [OllamaPool]. Construction performs no
     * network call; the HTTP exchange only happens on [LlmProvider.call].
     *
     * @throws codebase.koog.llm.routing.ModelRoutingException when the request is unroutable
     */
    public fun resolveRouted(
        thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
        requiredTokens: Long = 0,
        virtualModel: String = OllamaModelRouting.DEFAULT_VIRTUAL_MODEL,
    ): LlmProvider {
        val instance = resolveRoutedTarget(thinkingLevel, requiredTokens, virtualModel)
        return OllamaLlmProvider(OllamaPool(listOf(instance)))
    }

    /**
     * Wraps [resolve] in an opt-in [CachingLlmProvider] sharing [cache].
     *
     * Construction performs no network call; the delegate is only invoked on a
     * cache miss during [LlmProvider.call]. The model key embeds the resolved
     * model name (`resolve:<model>`) so different models never share entries.
     */
    public fun resolveCached(
        model: String,
        cache: LlmResponseCache,
    ): LlmProvider = CachingLlmProvider(resolve(model), cache, modelKey = "resolve:$model")

    /**
     * Wraps [resolveRouted] in an opt-in [CachingLlmProvider] sharing [cache].
     *
     * The routed target is resolved through [resolveRoutedTarget] (same explicit
     * failure semantics, no fallback outside approved targets). The cache key
     * carries the logical identity (`resolveRouted:<virtualModel>:<model>:<thinkingLevel>`),
     * never the physical port or instance id, so rotation stays outside the key.
     */
    public fun resolveRoutedCached(
        thinkingLevel: ThinkingLevel = ThinkingLevel.OFF,
        requiredTokens: Long = 0,
        virtualModel: String = OllamaModelRouting.DEFAULT_VIRTUAL_MODEL,
        cache: LlmResponseCache,
    ): LlmProvider {
        val instance = resolveRoutedTarget(thinkingLevel, requiredTokens, virtualModel)
        val delegate = OllamaLlmProvider(OllamaPool(listOf(instance)))
        val modelKey = "resolveRouted:$virtualModel:${instance.model}:${thinkingLevel.name}"
        return CachingLlmProvider(delegate, cache, modelKey = modelKey)
    }

    /**
     * Détermine la source des instances Ollama par ordre de priorité :
     * 1. `OLLAMA_SCAN_PORTS=true` ou `OLLAMA_POOL_PORTS` défini -> scan actif via [scannerFactory].
     * 2. Sinon -> factory déterministe [OllamaInstanceFactory] (zéro appel réseau).
     *
     * Le scan reste synchrone car [resolve] est appelé depuis du code synchrone.
     */
    private fun resolveOllamaInstances(): List<LlmInstance> {
        val explicitPorts = environmentReader().get("OLLAMA_POOL_PORTS")
        return if (!explicitPorts.isNullOrBlank()) {
            val ports = parsePorts(explicitPorts)
            val models = OllamaInstanceFactory.AUTHORIZED_MODELS
            ports.mapIndexed { index, port ->
                LlmInstance(
                    id = "ollama-$port",
                    baseUrl = DEFAULT_HOST.format(port),
                    model = models[index % models.size],
                    volumeTag = "ollama-$port",
                )
            }
        } else if (useScanner()) {
            runBlocking { scannerFactory().scan() }
        } else {
            OllamaInstanceFactory.create()
        }
    }

    private fun useScanner(): Boolean = environmentReader().get("OLLAMA_SCAN_PORTS")?.equals("true", ignoreCase = true) == true

    private fun parsePorts(raw: String): List<Int> = raw.split(",").map { it.trim().toInt() }
}
