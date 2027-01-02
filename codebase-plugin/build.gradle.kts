import build.workspace.WorkspaceCatalogCoordinates
import java.time.Duration

fun isCI() = System.getenv("CI") == "true"

group = "education.cccp"
// MEM-CAT — version propre dérivée du catalog workspace publié (pin unique
// settings `ws`). Remplace le littéral dupliqué (0.0.18) — garde
// `CodebasePluginPublicationTest`.
version =
    ws.versions.codebase.plugin
        .get()

plugins {
    `java-library`
    id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
    id("org.jetbrains.kotlinx.kover")
    // CNV-27 — ergonomic components facade: gradle-plugin, publishing, quality,
    // lint, kover and hygiene composed from the conventions source tree.
    id("education.cccp.build.components.plugin")
    id("com.gradle.plugin-publish") version "2.2.1"
    // GBL-034 US-7 — PostgreSQL access is R2DBC-only (ADR_GBL_034).
    id("education.cccp.build.jdbc")
    // GBL-019 US-6 — deliverable smoke (usable retrieve, @Tag("smoke"), never in check).
    id("education.cccp.build.smoke")
    // CNV-20.7 — shard coverage guard (only the guard is used: custom cucumber tasks).
    id("education.cccp.build.cucumber")
    // Self-application (dogfooding) — pinned to the *real* published version.
    // Single source: `gradle/libs.versions.toml` `codebase-plugin` (guard
    // `CodebasePluginPublicationTest`).
    alias(libs.plugins.codebase)
}

publishingConventions {
    publicationType = "PLUGIN"
    // The `gradlePlugin` block is declared later in this script, so the values
    // are literals here (same strings the old per-publication `pom { }` used).
    pomName = "Codebase Plugin"
    pomDescription =
        "Codebase RAG — indexes project source files into pgvector, exposes composite context augmentation, anonymization, benchmark, and STIMULUS cascade tasks."
    // CNV-21-3 / CNV-20 — published-pin guard from conventions 0.0.56; the
    // expected version is injected from the published workspace catalogue.
    publishedPinArtifact = "codebase-plugin"
    publishedPinExpectedVersion =
        ws.versions.codebase.plugin
            .get()
    publishedPinPluginId = "education.cccp.codebase"
    // CNV-20 US-2 — published POM guard. Issue #5: the workspace BOM stays
    // build-time only (compileOnly) so the published POM does not force its
    // kotlin-stdlib constraint on the consumer buildscript classpath.
    publishedPomGroupId = "education.cccp"
    publishedPomArtifactId = "codebase-plugin"
    publishedPomVersion =
        ws.versions.codebase.plugin
            .get()
    publishedPomBomVersion =
        ws.versions.workspace.bom
            .get()
    publishedPomPluginId = "education.cccp.codebase"
    publishedPomRequireBomImport = false
}

// GBL-034 US-7 — the JDBC guard is enabled here first: codebase is the
// reference R2DBC-only borough (US-5 removed the JDBC facade). `verifyNoJdbc`
// is then wired to `check`, so the boundary is proven by the CI gate.
jdbcConventions {
    enabled = true
}

cucumberConventions {
    configureSourceSets = false
    configureTestDependencies = false
    registerBaseTask = false
    featuresDir = "src/test/features"
    shardCoverageEnabled = true
    shardRunnersDir = "src/test/kotlin/codebase/scenarios"
    shardRunnerPrefix = "CucumberShard"
    shardRunnerSuffix = "Runner.kt"
    shardRequiredExclusions = listOf("@integration")
    shardMinCount = 5
    shardBuildScript = "build.gradle.kts"
    shardCiWorkflow = "../.github/workflows/test.yml"
    shardUnitWorkflowCommand = "./gradlew test"
}

// CNV-HYG-3 — pilot adoption of `education.cccp.build.hygiene` on
// codebase-gradle. `codebase-plugin/` is the Gradle build directory while the
// git repository root (`codebase-gradle/`) holds `.github/` and `CHANGELOG.md`,
// so both guards point one level up. `evals` keeps its defaults (`.evals`
// relative to this build, zero fixtures -> wired to `check` as a successful
// no-op until fixtures are added).
hygieneConventions {
    actionsPinned {
        enabled = true
        rootDir = rootProject.projectDir.parentFile
    }
    changelog {
        enabled = true
        file = "../CHANGELOG.md"
    }
    evals {
        enabled = true
    }
}

publishing {
    repositories {
        maven {
            name = "GradlePluginPortal"
            url = uri("https://plugins.gradle.org/m2/")
        }
    }
}

// GBL-014 — channel-projected BOM platform (Central = real platform, JitPack = POM-only).
val centralChannel = providers.gradleProperty("channel").getOrElse("central") == "central"
// PINS-BOM-5 — channel-aware workspace-bom platform derived from the `ws` catalogue.
val workspaceBomPlatform: String =
    WorkspaceCatalogCoordinates.workspaceBomNotation(
        providers.gradleProperty("channel").getOrElse("central"),
        ws.versions.workspace.bom
            .get(),
    )

dependencies {
    // CNV-16 — the JitPack BOM POM is not a valid *platform* (rewritten as plain
    // dependencies, no module metadata), so JitPack keeps its POM-only notation.
    // Issue #5 (capsule) port — a Gradle plugin must not force a Kotlin line (nor
    // a platform that does) onto the consumer's buildscript classpath. Publishing
    // the workspace BOM put its `kotlin-stdlib 2.5.0` constraint on the consumer,
    // colliding with the Kotlin embedded in Gradle 9.9.4 (2.4.21). The BOM stays
    // build-time only; every dependency above is explicitly versioned, so the
    // published POM stays valid without importing the platform.
    compileOnly(platform(workspaceBomPlatform))
    testImplementation(platform(workspaceBomPlatform))
    // The stdlib is provided by the Gradle runtime (this is a Gradle plugin).
    // `compileOnly` keeps the plugin compilable against its Kotlin line without
    // forcing that version on any consumer (issue #5).
    compileOnly(libs.kotlin.stdlib.jdk8)
    implementation(gradleApi())
    implementation(gradleKotlinDsl())
    api(libs.langchain4j)
    implementation(libs.langchain4j.minilm)
    implementation(libs.langchain4j.ollama)
    implementation(libs.googleAiGemini)
    implementation(libs.bundles.r2dbc)
    // EPIC CDX-RAG-4 FINAL (S-104): `libs.codex.plugin` REMOVED — the N1->N2
    // inversion is fully dead. The OCR boundary port (VisionOcrEngineAdapter)
    // now consumes the N0 `ocr-contracts` artifact (EPIC CDX-OCR-CONTRACTS
    // US-3): both codex (N2) and codebase (N1) depend on N0, no cycle.
    implementation(ws.ocr.contracts)
    // EPIC SVO-1 (S-256): `libs.planner.plugin` REMOVED — the N1->N2
    // inversion is fully dead (same pattern as codex above). Intention
    // decomposition now flows through the N1 `PlannerPort` (fun interface,
    // codebase.koog.plannerport); the planner borough wires an adapter at
    // Gradle level (registerPlannerPort, mirror of registerLlmBuildService).
    // Single arrow: planner (N2) -> codebase (N1).
    // Issue #5 — graphify-plugin publishes kotlin-stdlib-jdk8:2.5.0; exclude it so
    // codebase consumers keep the Gradle-embedded Kotlin (2.4.21).
    implementation(ws.graphify.plugin) {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk7")
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib-jdk8")
    }

    // N0 codebase contracts — source unique de vérité (ContextChannel, ChannelBudget, CompositeContext, CompositeContextConfig)
    implementation(ws.codebase.contracts)
    // N0 agent contracts — Epic, UserStory, GradleTask, AgentState (partagés cross-borough)
    implementation(ws.agent.contracts)
    // N0 llm-pool contracts — LlmInstancePool, LlmInstance, QuotaConfig, RotationStrategy (shared N1→N2)
    implementation(ws.llm.pool.contracts)
    // N0 opencode-session contracts — AgentContext, SessionStatus (SessionProtocol, LiveContextInjector)
    implementation(ws.opencode.session.contracts)
    // N0 i18n contracts — SupportedLanguage, LanguageCatalog, I18nConfig (TranslationService)
    implementation(ws.i18n.contracts)
    implementation(libs.bundles.arrow)
    implementation(libs.koog.agents) {
        exclude(group = "org.jetbrains", module = "annotations")
    }

    // vibecoding-contracts now lives in codebase source tree: cccp.vibecoding.contracts
    implementation(libs.jackson.module.kotlin)
    implementation(libs.jackson.dataformat.yaml)
    implementation(libs.jackson.datatype.jsr310)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(kotlin("test-junit5"))
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.assertj.core)
    runtimeOnly(libs.logback.classic)
    testRuntimeOnly(libs.logback.classic)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit5)
    testImplementation(libs.bundles.cucumber)
}

tasks.named("pluginUnderTestMetadata").configure { dependsOn("jar") }
tasks.named("validatePlugins").configure { dependsOn("jar") }

// GBL-019 US-6 — the deliverable smoke drives the production N1 domain in
// process (DoubtPolicy, RagVectorStore, CompositeContextEntries), so the
// functional test classpath needs the plugin's own classes (pilots' seam).
configurations.named("functionalTestImplementation") {
    dependencies.add(project.dependencies.create(project.files(sourceSets.main.get().output)))
}

// GBL-019 US-6 — the deliverable is a *usable* retrieve (results found,
// similarity above the floor, pages exposed, doubt transported), proven by the
// @Tag("smoke") CodebaseSmokeTest. Declaring the deliverable enables
// `verifySmokeCoverage` (wired to `check`).
smoke {
    deliverable = "retrieve"
}

// MEM-CAT — the publication hygiene guard must never read a neighbour
// repository's working tree (racy between sessions, absent from an isolated CI
// checkout — pattern bakery S-243 / graphify D5-RACE). The *published* catalog
// versions resolved by Gradle (`ws.*`) are injected into the test JVM.
tasks.named<Test>("test") {
    // The unit task is JUnit-only: the Cucumber suites are driven exclusively by
    // their dedicated `cucumberTest*` tasks (and, in CI, by the shards of
    // `.github/workflows/test.yml`). Without this engine restriction, Gradle's
    // `@Testable` detection also runs every `@Suite` runner from `test` — the
    // historical double-run (unit `test` + the aggregate/dedicated Cucumber tasks).
    //
    // The `ollama` tag isolates the handful of JUnit tests that probe a real
    // Ollama instance over HTTP (`@Tag("ollama")`); they run in the dedicated
    // `unitOllama` task / CI `unit-ollama` job, so the plain `unit` job no longer
    // pays the Docker image + model setup for the whole JUnit suite.
    useJUnitPlatform {
        includeEngines("junit-jupiter")
        excludeTags("ollama")
    }
    systemProperty(
        "codebase.publishedCatalog.codebaseVersion",
        ws.versions.codebase.plugin
            .get(),
    )
    systemProperty(
        "codebase.publishedCatalog.bomVersion",
        ws.versions.workspace.bom
            .get(),
    )
    systemProperty(
        "codebase.publishedCatalog.channel",
        if (centralChannel) "central" else "jitpack",
    )
    // CI only: the standard GitHub runner has 4 vCPU, and the ~1860 JUnit tests
    // are mostly CPU-bound. Two forks roughly halve the `:test` wall-clock. Kept
    // off local runs (heterogeneous workstations, shared mavenLocal — Local =
    // Build). Testcontainers state is per-JVM (`PostgresFixture` object), so each
    // fork owns its own pgvector container; the two provenance/exposition tests
    // purge by a closed UUID family, so cross-fork isolation is preserved.
    if (isCI()) {
        maxParallelForks = 2
    }
}

// ── Ollama-dependent JUnit tests (isolated CI job) ────────────────────────────
// Only a handful of unit tests need a live Ollama instance (`@Tag("ollama")`,
// gated by `assumeTrue(isOllamaReady)` / `@EnabledIf`). They are pulled out of the
// fast `test` task into `unitOllama`, which the CI runs on its own machine with
// the Docker Ollama setup — so the bulk of the JUnit suite no longer waits on
// that setup. Outside CI (no live Ollama) the tagged tests skip cleanly.
tasks.register<Test>("unitOllama") {
    description = "Runs the JUnit tests that probe a real Ollama instance (@Tag(\"ollama\"))"
    group = "verification"
    testClassesDirs =
        sourceSets.test
            .get()
            .output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    dependsOn(tasks.named("classes"), tasks.named("testClasses"))
    useJUnitPlatform {
        includeEngines("junit-jupiter")
        includeTags("ollama")
    }
    systemProperty(
        "codebase.publishedCatalog.codebaseVersion",
        ws.versions.codebase.plugin
            .get(),
    )
    systemProperty(
        "codebase.publishedCatalog.bomVersion",
        ws.versions.workspace.bom
            .get(),
    )
    maxHeapSize = "1g"
    timeout.set(Duration.ofMinutes(15))
    outputs.upToDateWhen { false }
}

data class CucumberTaskSpec(
    val taskName: String,
    val description: String,
    val runnerClass: String? = null,
    val timeoutMinutes: Long = 15,
)

fun registerCucumberTask(spec: CucumberTaskSpec): TaskProvider<Test> {
    val maxMemoryMB = Runtime.getRuntime().maxMemory() / (1024 * 1024)
    val adaptiveHeap =
        when {
            isCI() -> "2g"
            maxMemoryMB < 8192 -> "512m"
            else -> "1g"
        }

    return tasks.register<Test>(spec.taskName) {
        description = spec.description
        group = "verification"
        testClassesDirs =
            sourceSets.test
                .get()
                .output.classesDirs
        classpath = configurations.testRuntimeClasspath.get() +
            sourceSets.test.get().output +
            sourceSets.main.get().output +
            files(tasks.jar.get().archiveFile)

        dependsOn(tasks.classes)
        useJUnitPlatform { excludeEngines("junit-jupiter") }
        systemProperty("cucumber.junit-platform.naming-strategy", "long")
        maxHeapSize = adaptiveHeap
        maxParallelForks = 1
        forkEvery = 100
        timeout.set(Duration.ofMinutes(spec.timeoutMinutes))

        outputs.upToDateWhen { false }

        spec.runnerClass?.let { filter { includeTestsMatching(it) } }
    }
}

val cucumberTaskSpecs =
    listOf(
        CucumberTaskSpec("cucumberTest", "Runs Cucumber BDD tests (EPIC 9 — pgvector infra)"),
        CucumberTaskSpec(
            "cucumberTestEpicV6",
            "Runs Cucumber BDD tests — EPIC V-6 (Feedback Loop — error→replan→retry) only",
            "codebase.scenarios.EpicV6CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicV7", "Runs Cucumber BDD tests — EPIC V-7 (Resume Session) only", "codebase.scenarios.EpicV7CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicL3",
            "Runs Cucumber BDD tests — EPIC L-3 (KoogAugmentedContextGraph) only",
            "codebase.scenarios.EpicL3CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicV8", "Runs Cucumber BDD tests — EPIC V-8 (DashboardTask) only", "codebase.scenarios.EpicV8CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicVPool",
            "Runs Cucumber BDD tests — EPIC V-Pool (Ollama Pool GPT-OSS-120B rotation/quota/failover)",
            "codebase.scenarios.EpicVPoolCucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicOcr", "Runs Cucumber BDD tests — EPIC OCR (Gemini Vision) only", "codebase.scenarios.OcrCucumberRunner", 8),
        CucumberTaskSpec(
            "cucumberTestEpicOcrIngest",
            "Runs Cucumber BDD tests — EPIC OCR-4 Ingest (chunk→embed→pgvector) only",
            "codebase.scenarios.OcrIngestCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicOcr45",
            "Runs Cucumber BDD tests — EPIC OCR-4.5 (Métriques OCR) only",
            "codebase.scenarios.OcrMetricsCucumberRunner",
            8,
        ),
        CucumberTaskSpec("cucumberTestEpicY3", "Runs Cucumber BDD tests — EPIC Y-3 (AgenticSchema pgvector) only", "codebase.scenarios.EpicY3CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicY4", "Runs Cucumber BDD tests — EPIC Y-4 (AgenticCompiler) only", "codebase.scenarios.EpicY4CucumberRunner", 8),
        CucumberTaskSpec("cucumberTestEpicY5", "Runs Cucumber BDD tests — EPIC Y-5 (AgenticIngestor) only", "codebase.scenarios.EpicY5CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicY6", "Runs Cucumber BDD tests — EPIC Y-6 (AgenticExternalImporter) only", "codebase.scenarios.EpicY6CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicY7", "Runs Cucumber BDD tests — EPIC Y-7 (AgenticChunkEnforcement) only", "codebase.scenarios.EpicY7CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicW4", "Runs Cucumber BDD tests — EPIC W-4 (List Tasks) only", "codebase.scenarios.EpicW4CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicX1", "Runs Cucumber BDD tests — EPIC X-1 (VibecodingPlan) only", "codebase.scenarios.EpicX1CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicX2", "Runs Cucumber BDD tests — EPIC X-2 (TaskResultVerifier) only", "codebase.scenarios.EpicX2CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicX4", "Runs Cucumber BDD tests — EPIC X-4 (RollbackStrategy) only", "codebase.scenarios.EpicX4CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicX5", "Runs Cucumber BDD tests — EPIC X-5 (Replan Catalog) only", "codebase.scenarios.EpicX5CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicX6",
            "Runs Cucumber BDD tests — EPIC X-6 (E2E Plan→Fail→Adapt→Succeed) only",
            "codebase.scenarios.EpicX6CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicSp1", "Runs Cucumber BDD tests — EPIC SP-1 (SessionProtocol) only", "codebase.scenarios.EpicSp1CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicZ7", "Runs Cucumber BDD tests — EPIC Z-7 (Cross-Borough Autofocus) only", "codebase.scenarios.EpicZ7CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpic12", "Runs Cucumber BDD tests — EPIC 12 (Blog Narration Publique) only", "codebase.scenarios.Epic12CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicSp2",
            "Runs Cucumber BDD tests — EPIC SP-2 (Session Protocol Server Daemon) only",
            "codebase.scenarios.EpicSp2CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicSp3", "Runs Cucumber BDD tests — EPIC SP-3 (Session Lifecycle) only", "codebase.scenarios.EpicSp3CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicSp4",
            "Runs Cucumber BDD tests — EPIC SP-4 (E2E opencode→runner→codebase→session) only",
            "codebase.scenarios.EpicSp4CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicSp5", "Runs Cucumber BDD tests — EPIC SP-5 (ToolEventStream) only", "codebase.scenarios.EpicSp5CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicSp6", "Runs Cucumber BDD tests — EPIC SP-6 (LiveContextInjector) only", "codebase.scenarios.EpicSp6CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpic7", "Runs Cucumber BDD tests — EPIC 7 (Expert Dispatcher) only", "codebase.scenarios.Epic7CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpic8", "Runs Cucumber BDD tests — EPIC 8 (Expert Exposure via Ollama) only", "codebase.scenarios.Epic8CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicVLocal",
            "Runs Cucumber BDD tests — EPIC V-LOCAL (Governance fallback auto-loading) only",
            "codebase.scenarios.EpicVLocalCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicTranslation",
            "Runs Cucumber BDD tests — EPIC TRAD (TranslationService cross-borough) only",
            "codebase.scenarios.EpicTranslationCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestTranslationSafety",
            "Runs Cucumber BDD tests — CB-I18N-SAFETY (shared translation output validation) only",
            "codebase.scenarios.TranslationSafetyCucumberRunner",
            8,
        ),
        CucumberTaskSpec("cucumberTestEpicV93", "Runs Cucumber BDD tests — EPIC V-9.3 (ScanAgent) only", "codebase.scenarios.EpicV93CucumberRunner"),
        CucumberTaskSpec("cucumberTestEpicV95", "Runs Cucumber BDD tests — EPIC V-9.5 (ChunkValidator) only", "codebase.scenarios.EpicV95CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicV97",
            "Runs Cucumber BDD tests — EPIC V-9.7 (GovernanceOntologizer) only",
            "codebase.scenarios.EpicV97CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV98",
            "Runs Cucumber BDD tests — EPIC V-9.8 (Governance ingestion report) only",
            "codebase.scenarios.EpicV98CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicV99", "Runs Cucumber BDD tests — EPIC V-9.9 (ChunkValidationGate) only", "codebase.scenarios.EpicV99CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicV910",
            "Runs Cucumber BDD tests — EPIC V-9.10 (ChunkValidationReport) only",
            "codebase.scenarios.EpicV910CucumberRunner",
        ),
        CucumberTaskSpec("cucumberTestEpicV911", "Runs Cucumber BDD tests — EPIC V-9.11 (AgenticCompiler) only", "codebase.scenarios.EpicV911CucumberRunner"),
        CucumberTaskSpec(
            "cucumberTestEpicV913",
            "Runs Cucumber BDD tests — EPIC V-9.13 (ToolRegistry enforcement hook) only",
            "codebase.scenarios.EpicV913CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV914",
            "Runs Cucumber BDD tests — EPIC V-9.14 (Auto-activation governance enforcement hook) only",
            "codebase.scenarios.EpicV914CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV915",
            "Runs Cucumber BDD tests — EPIC V-9.15 (Invalid chunk quarantine) only",
            "codebase.scenarios.EpicV915CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV916",
            "Runs Cucumber BDD tests — EPIC V-9.16 (Strict validation mode) only",
            "codebase.scenarios.EpicV916CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV917",
            "Runs Cucumber BDD tests — EPIC V-9.17 (Ingestion Summary DSL) only",
            "codebase.scenarios.EpicV917CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV918",
            "Runs Cucumber BDD tests — EPIC V-9.18 (Compile governance chunks to Gradle tasks) only",
            "codebase.scenarios.EpicV918CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV919",
            "Runs Cucumber BDD tests — EPIC V-9.19 (Auto-detection of new governance files) only",
            "codebase.scenarios.EpicV919CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicV920",
            "Runs Cucumber BDD tests — EPIC V-9.20 (Chunk diff incremental between sessions) only",
            "codebase.scenarios.EpicV920CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestEpicSld8",
            "Runs Cucumber BDD tests — EPIC SLD-8 US-8.1 (LlmBuildService Gradle bridge) only",
            "codebase.scenarios.EpicSld8LlmServiceCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestSubgraph",
            "Runs Cucumber BDD tests — EPIC SUBGRAPH (real Graphify subgraph in augmented context) only",
            "codebase.scenarios.SubgraphCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestVibeHardening",
            "Runs Cucumber BDD tests — EPIC VIBE-HARDENING (allowlist deny-by-default, LLM timeout, single retry counter) only",
            "codebase.scenarios.VibeHardeningCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestVibeHardening2",
            "Runs Cucumber BDD tests — EPIC VIBE-HARDENING-2 (write_file size guard, expectedOutput, flag+value, remaining coerce) only",
            "codebase.scenarios.VibeHardening2CucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestFineTuning",
            "Runs Cucumber BDD tests — EPIC FT-PIPELINE US-5 (fine-tuning N1 pipeline — dataset→GGUF→manifest, iterative convergence, degraded fallback, validation threshold) only",
            "codebase.scenarios.FineTuningCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestRagSocle",
            "Runs Cucumber BDD tests — EPIC CDX-RAG-SOCLE US-5 (RagVectorStore socle + composite context Docs channel, fake in-memory) only",
            "codebase.scenarios.RagSocleCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestOcrContracts",
            "Runs Cucumber BDD tests — EPIC CDX-OCR-CONTRACTS US-4 (N0 ocr-contracts port boundary — fake AI engine, degraded Tesseract rejection) only",
            "codebase.scenarios.OcrContractsCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestDoubtQuality",
            "Runs Cucumber BDD tests — EPIC OCR-QUALITY US-4 (doubt metadata RAG ingestion + exposure — fake store, annotation/exclusion policy) only",
            "codebase.scenarios.DoubtQualityCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestCorpusIngest",
            "Runs Cucumber BDD tests — EPIC CB-FPA-RAG US-3 (corpus chunks loading + doubt policy + ingestion contract + Docs exposure — in-memory fake store) only",
            "codebase.scenarios.CorpusIngestCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestAutonomousSession",
            "Runs Cucumber BDD tests — EPIC SVO-4/5 (autonomous session orchestration — transferred prompt, borough default, D9 bound, brainstorming chain-up — fake loop) only",
            "codebase.scenarios.AutonomousSessionCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestPageRetrieval",
            "Runs Cucumber BDD tests — EPIC CB-PAGE-PROVENANCE US-4 (page provenance ingested with a chunk, retrieval + Docs channel exposure — in-memory fake store) only",
            "codebase.scenarios.PageRetrievalCucumberRunner",
        ),
        CucumberTaskSpec(
            "cucumberTestKoogPipeline",
            "Runs Cucumber BDD tests — EPIC KOOG-PIPELINE-DEDUP BS-1 (generic N1 koog pipeline skeleton — propose/validate/generate orchestration, fail-fast, mermaid topology — in-memory definition) only",
            "codebase.scenarios.KoogPipelineCucumberRunner",
        ),
    )

val cucumberTasks = cucumberTaskSpecs.map { registerCucumberTask(it) }

// ── CI shards (parallel `.github/workflows/test.yml`) ─────────────────────────
// The monolithic `testAll` (unit `test` + aggregate `cucumberTest` + every
// dedicated EPIC runner, double-running shared features) is split in CI into an
// exhaustive, disjoint feature partition, each shard on its own runner.
// Exhaustiveness/disjointness are guarded by
// `codebase.ci.CodebaseCucumberShardCoverageTest`.
//
// Registered in a SEPARATE list (never `cucumberTaskSpecs`) so that `testAll`
// and the `testFast` PR gate keep their current shape. Each shard keeps the
// one-JVM/aggregate efficiency (no per-feature bootstrap).
val cucumberShardSpecs =
    listOf(
        CucumberTaskSpec(
            "cucumberTestShardEpic9",
            "CI shard — EPIC 9 (pgvector container, embeddings, walker, indexation, query, composite context)",
            "codebase.scenarios.CucumberShardEpic9Runner",
            30,
        ),
        CucumberTaskSpec(
            "cucumberTestShardGovernance",
            "CI shard — EPIC V-9 (agentic governance compilation)",
            "codebase.scenarios.CucumberShardGovernanceRunner",
            30,
        ),
        CucumberTaskSpec(
            "cucumberTestShardVibecoding",
            "CI shard — EPIC V/V-6/V-8/Z (vibecoding, Ollama pool, session repo, dashboard, autofocus)",
            "codebase.scenarios.CucumberShardVibecodingRunner",
            30,
        ),
        CucumberTaskSpec(
            "cucumberTestShardSessionProtocol",
            "CI shard — EPIC SP (+ SVO autonomous session, SLD-8 bridge, translation)",
            "codebase.scenarios.CucumberShardSessionProtocolRunner",
            30,
        ),
        CucumberTaskSpec(
            "cucumberTestShardAgentic",
            "CI shard — EPIC Y/W/X/K (agentic literature compiler, task discovery, multi-step, subgraph)",
            "codebase.scenarios.CucumberShardAgenticRunner",
            30,
        ),
        CucumberTaskSpec(
            "cucumberTestShardOcrRag",
            "CI shard — OCR / RAG socle / fine-tuning / anonymization / benchmark / quality / blog",
            "codebase.scenarios.CucumberShardOcrRagRunner",
            30,
        ),
        CucumberTaskSpec(
            "cucumberTestShardCoreMisc",
            "CI shard — vibecoding hardening, koog pipeline, context prep, expert dispatcher/exposure, L-3",
            "codebase.scenarios.CucumberShardCoreMiscRunner",
            30,
        ),
    )

val cucumberShardTasks = cucumberShardSpecs.map { registerCucumberTask(it) }

tasks.register("testShards") {
    description = "Runs every CI BDD shard (exhaustive, disjoint parallel partition)"
    group = "verification"
    dependsOn(cucumberShardTasks)
}

tasks.register("testAll") {
    description = "Runs all tests (JUnit5 + Ollama JUnit + Cucumber BDD)"
    group = "verification"
    dependsOn(tasks.test, tasks.named("unitOllama"), cucumberTasks)
}

tasks.register("testEpics") {
    description = "Runs all EPIC Cucumber BDD tests"
    group = "verification"
    dependsOn(cucumberTasks)
}

tasks.register("testFast") {
    description = "Runs fast Cucumber BDD tests (timeout <= 8 min)"
    group = "verification"
    val fastSpecs = cucumberTaskSpecs.filter { it.timeoutMinutes <= 8 }
    val fastTasks =
        fastSpecs.map { spec ->
            cucumberTasks.find { it.name == spec.taskName } ?: registerCucumberTask(spec)
        }
    dependsOn(fastTasks)
}

tasks.register("testHelp") {
    description = "Lists all available test tasks with descriptions"
    group = "help"
    doLast {
        logger.lifecycle("=== Test Tasks ===")
        logger.lifecycle("")
        logger.lifecycle("testAll   — Runs all tests (JUnit5 + Cucumber BDD)")
        logger.lifecycle("testEpics — Runs all EPIC Cucumber BDD tests")
        logger.lifecycle("testFast  — Runs fast Cucumber BDD tests (timeout <= 8 min)")
        logger.lifecycle("test      — Runs JUnit5 unit tests only")
        logger.lifecycle("")
        logger.lifecycle("=== Cucumber EPIC Tasks ===")
        cucumberTaskSpecs.forEach { spec ->
            logger.lifecycle("${spec.taskName.padEnd(30)} — ${spec.description} (${spec.timeoutMinutes} min)")
        }
    }
}

tasks.withType<Test>().configureEach {
    ignoreFailures = !isCI()
    useJUnitPlatform {
        excludeTags("integration")
    }
    if (name == "functionalTest") {
        // GBL-019 US-6 — codebase ships no non-smoke functional test: the smoke
        // convention excludes @Tag("smoke") from functionalTest, so an empty run
        // is the expected state (the smoke runs via `smokeTest`).
        failOnNoDiscoveredTests.set(false)
    }
    if (isCI()) {
        jvmArgs("-XX:+UseG1GC", "-XX:MaxGCPauseMillis=200", "-XX:+ParallelRefProcEnabled")
    } else {
        jvmArgs("-XX:+UseSerialGC", "-XX:TieredStopAtLevel=4")
    }
    jvmArgs("-XX:MaxMetaspaceSize=512m")
}

gradlePlugin {
    website.set("https://github.com/cccp-education/codebase-gradle/")
    vcsUrl.set("https://github.com/cccp-education/codebase-gradle.git")

    plugins {
        create("codebase") {
            id =
                libs.plugins.codebase
                    .get()
                    .pluginId
            implementationClass = "codebase.CodebasePlugin"
            displayName = "Codebase Plugin"
            description =
                """
                Codebase RAG — indexes project source files into pgvector,
                exposes composite context augmentation, anonymization,
                benchmark, and STIMULUS cascade tasks.
                """.trimIndent()
            tags.set(listOf("rag", "pgvector", "langchain4j", "anonymization", "benchmark"))
        }
    }
}

tasks.register("validateDependencies") {
    description = "Validates dependency conflict resolution + CVE audit + heavy transitive report"
    group = "verification"
    doLast {
        val resolved =
            configurations.runtimeClasspath
                .get()
                .resolvedConfiguration
                .resolvedArtifacts

        val annotationsVersion =
            resolved
                .find { it.moduleVersion.id.name == "annotations" }
                ?.moduleVersion
                ?.id
                ?.version
        logger.lifecycle("annotations resolved: $annotationsVersion")

        val cveVulnerable =
            resolved.filter {
                it.moduleVersion.id.group == "commons-collections" &&
                    it.moduleVersion.id.name == "commons-collections" &&
                    it.moduleVersion.id.version
                        .startsWith("3.")
            }
        require(cveVulnerable.isEmpty()) {
            "CVE-2015-7501: commons-collections 3.x (InvokerTransformer deserialization RCE) detected in classpath: " +
                cveVulnerable.joinToString { "${it.moduleVersion.id}" } +
                ". Replace with commons-collections4:4.4."
        }

        val heavyTransitives =
            resolved
                .filter { it.moduleVersion.id.group != "education.cccp" }
                .groupBy { it.moduleVersion.id.group }
                .mapValues { (_, artifacts) -> artifacts.distinctBy { it.moduleVersion.id.name }.size }
                .filter { it.value >= 5 }
        if (heavyTransitives.isNotEmpty()) {
            logger.lifecycle("Heavy transitive groups (>=5 modules):")
            heavyTransitives.forEach { (group, count) ->
                logger.lifecycle("  $group: $count modules")
            }
        }
    }
}

tasks.check { dependsOn("koverVerify", "validateDependencies") }

kover {
    currentProject {
        sources {
            excludedSourceSets.add("test")
        }
        instrumentation {
            // GBL-019 US-6 — kover aggregates every Test task into its total
            // report, which would drag `smokeTest` back into `check` (the smoke
            // convention forbids it).
            disabledForTestTasks.add("smokeTest")
        }
    }
    reports {
        total {
            html {
                onCheck.set(false)
                htmlDir.set(layout.buildDirectory.dir("reports/kover/html"))
            }
            xml {
                onCheck.set(false)
                xmlFile.set(layout.buildDirectory.file("reports/kover/xml/report.xml"))
            }
        }
        verify {
            rule {
                minBound(63)
            }
        }
    }
}
