<!-- master source — other languages are translations of this file -->
# codebase-gradle — Plugin Internals

> Developer & contributor guide for the `codebase-plugin` Gradle plugin.

[![Maven Central](https://img.shields.io/maven-central/v/education.cccp/codebase-plugin.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/education.cccp/codebase-plugin)
[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/education.cccp.codebase.svg?label=Plugin%20Portal)](https://plugins.gradle.org/plugin/education.cccp.codebase)
[![CI](https://img.shields.io/github/actions/workflow/status/cccp-education/codebase-gradle/test.yml?branch=main&label=tests)](https://github.com/cccp-education/codebase-gradle/actions/workflows/test.yml)
[![Coverage](https://img.shields.io/static/v1?label=coverage&message=%E2%89%A563%25&color=green)]()
[![License](https://img.shields.io/github/license/cccp-education/codebase-gradle?label=License)](../LICENSE)

- **Version**: `0.0.20` · **Group**: `education.cccp` · **Plugin ID**: `education.cccp.codebase`
- **Toolchain**: Java 25 · Kotlin 2.5.0 · Gradle 9.9.4
- **Build**: `./gradlew build -x test` · **Local gates**: `./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi`
- **Tests**: CI only (`workflow_dispatch`) · **Coverage gate**: `./gradlew koverVerify` (`minBound 63`, wired into `check`)
- **Publication**: Maven Central + Gradle Plugin Portal (default channel `central`; JitPack legacy disabled)
- **Changelog**: [`../CHANGELOG.md`](../CHANGELOG.md) (Keep a Changelog 1.1.0 + SemVer)

🌐 Languages: **EN** | [中文](README.plugin/README.zh.md) | [हिन्दी](README.plugin/README.hi.md) | [Español](README.plugin/README.es.md) | [Français](README.plugin/README.fr.md) | [العربية](README.plugin/README.ar.md) | [বাংলা](README.plugin/README.bn.md) | [Português](README.plugin/README.pt.md) | [Русский](README.plugin/README.ru.md) | [اردو](README.plugin/README.ur.md)

---

## Repository layout (article 0124)

`codebase-gradle/` is the **consumer root container** (root settings, README,
CHANGELOG, consumer catalog pin, CI adapter). `codebase-plugin/` is the
**autonomous Gradle build** producing the published plugin, with its own wrapper,
settings, version catalog, sources and governance:

```
codebase-gradle/
├── README.md                         # consumer guide
├── CHANGELOG.md                      # Keep a Changelog 1.1.0 + SemVer
├── gradle/libs.versions.toml         # consumer catalog pin
└── codebase-plugin/                  # autonomous Gradle build (plugin)
    ├── build.gradle.kts
    ├── settings.gradle.kts           # conventions 0.0.61, workspace catalog 0.0.268
    ├── gradle/libs.versions.toml     # codebase-plugin 0.0.20, koog 1.3.0, kotlin 2.5.0
    ├── gradle.lockfile
    └── src/main/kotlin/
        ├── codebase/
        │   ├── CodebasePlugin.kt     # plugin entry point — registers all tasks/extensions
        │   ├── benchmark/            # LLM perception benchmark
        │   ├── blog/                 # session → blog article dilution
        │   ├── finetuning/           # FT-PIPELINE (dataset, graph, Ollama adapter)
        │   ├── graph/                # graphify subgraph integration
        │   ├── i18n/                 # TranslationService + translation safety
        │   ├── koog/                 # Koog DSL graphs, agentic kernel, autofocus,
        │   │   ├── llm/              #   providers, pool, adapter, cache, routing, stream
        │   │   ├── pipeline/         #   generic N1 pipeline skeleton
        │   │   ├── planning/         #   planning orchestration + PlannerPort
        │   │   ├── session/runtime/  #   AttemptId, queue, journal, compaction
        │   │   ├── svo/              #   autonomousSession orchestration
        │   │   ├── agentic/          #   governance ingestion
        │   │   └── expert/           #   expert discovery/exposure
        │   ├── ocr/                  # OCR orchestration (Gemini Vision / Ollama)
        │   ├── quality/              # ONNX quality gates (sentiment, PII, off-topic)
        │   ├── rag/                  # composite context, embeddings, R2DBC RAG
        │   ├── store/                # R2DBC pgvector stores + failure policies
        │   └── walker/               # file walker + anonymization
        └── contracts/vibecoding/     # typed tool contract, registry, batches,
                                      # receipts, permissions, tools
```

## LLM doctrine — Koog primary, LangChain4j complement

Pilot decision 2026-12-30 (`.agents/CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc`, rules D1→D6):

- **Koog is primary** (`ai.koog:koog-agents:1.3.0`) for agentic/LLM capabilities:
  graphs, prompts, providers, streaming, cache, memory, tools.
- **LangChain4j is a strict complement** only where the pinned Koog line does not
  cover the scope, with a written justification and a
  `// LANGCHAIN4J-COMPLEMENT: <reason>` marker (reviewed at every Koog bump).
- `OllamaLlmProvider` was **migrated to the Koog prompt executor** (stable `1.3.0`,
  same public `LlmProvider.call(prompt): String` contract, pool rotation, cache,
  60 s timeout).
- Gemini chat/vision remain **documented LangChain4j complements** (Option A,
  `.agents/DECISION_KOOG_GEMINI_BETA.adoc`): Koog's Google client is only available
  on the `1.3.0-beta` line, and beta `ai.koog` dependencies in the published POM
  require an explicit pilot decision (D5). Re-evaluated at the next Koog bump.
- `codebase.koog.llm.stream` is **transitional/frozen** (Koog Streaming API is
  primary for any new streaming capability); `codebase.koog.llm.cache` is a
  **documented legacy adapter** over `LlmProvider.call` (`CachedPromptExecutor` +
  `FilePromptCache` preferred on any new Koog path) — CB-DOCTRINE-3.
- The ONNX in-JVM embeddings (`AllMiniLmL6V2EmbeddingModel`) remain a documented
  LangChain4j complement; pgvector access is custom R2DBC (`RagVectorStore`,
  `CodeIndexStore`) because Koog has no pgvector backend (GBL-034).
- Architecture guard `codebase.arch.LangChain4jBoundaryTest` with frozen baseline
  `src/test/resources/arch/langchain4j-baseline.txt` (11 files, 4 adapters) enforces
  the boundary and rejects undeclared beta `ai.koog` dependencies
  (`.agents/AUDIT_LANGCHAIN4J_COMPLEMENT.adoc`).

## Agent kernel (CB-AGENT-KERNEL + wiring)

- **Typed tool contract** (`contracts.vibecoding.schema` / `registry`):
  `ToolSchema`/`ToolSchemaValidator` (coercion, defaults, unknown-field policy),
  `ToolEffect` (`READ`/`WRITE`/`PROCESS`), `ToolSpec`/`ToolCall`/`ToolOutcome`,
  pre/post hooks, `ToolEffectPolicy`.
- **Batches**: `ToolBatchExecutor` (parallel/serial batches, ordered results,
  progress events, isolated observer failures).
- **Idempotent receipts** (`contracts.vibecoding.receipts`): `ToolOperationKey`
  (canonical JSON + SHA-256 signature), `ToolReceipt`, `ToolReceiptStore` /
  `InMemoryToolReceiptStore`, `ToolReceiptLedger` (intent before execution, result
  after, `Unknown` lookup/reconcile, no blind replay). Receipt namespace is scoped
  by call id.
- **Permissions** (`contracts.vibecoding.permissions`): `ToolGrant` (immutable,
  tools/effects/prefixes), `ToolAuthorizer` / `GrantToolAuthorizer`,
  `TaskToolPermissions.grant(allowWrite, allowShell)`. Agentic tasks are
  **read-only by default**; write/shell require explicit opt-in.
- **Session runtime** (`codebase.koog.session.runtime`): `AttemptId`,
  `SessionInteractionQueue`, `SessionJournal`, `CompactionPlanner`.
- **Model routing** (`codebase.koog.llm.routing`): `ThinkingLevel`,
  `ModelTarget`, `VirtualModelRouter`, `OllamaModelRouting` (approved targets only,
  fail-closed budget, deterministic selection), `RoutedModelResolver`,
  `LlmProviderResolver.resolveRoutedTarget` / `resolveRouted`.
- **Wiring into Gradle tasks**: `vibecode` and `sessionProtocolDaemon` expose
  `allowWrite`/`allowShell` (wired from `-Pcodebase.allowWrite` /
  `-Pcodebase.allowShell`, default `false`); `autonomousSession` exposes
  `receipts` (wired from `-Pcodebase.receipts`, default `false`; one shared ledger
  across chained sessions); `vibecode`/`autonomousSession` expose `llmCache`
  (`-Pcodebase.llmCache`, default `false`, in-memory LRU/TTL via
  `CachingLlmProvider`).

## Streaming, cache and memory policies

- **LLM streaming domain** `codebase.koog.llm.stream`: `ModelStream`, `SseDecoder`
  (OpenAI Responses and Anthropic Messages decoders), `StreamRequestFactory`,
  injectable `SseTransport` / `SseHttpExchange`, `HttpSseTransport`,
  `JdkHttpExchange`, `LlmStreamResolver` — additive to `LlmProvider.call` (frozen
  transitional per CB-DOCTRINE-3).
- **Opt-in LLM response cache** `codebase.koog.llm.cache`:
  `LlmResponseCache`, `InMemoryLlmResponseCache` (LRU `maxSize = 256`, TTL 10 min),
  `CachingLlmProvider`; key = SHA-256 of canonical model/prompt/parameters; off by
  default (`-Pcodebase.llmCache`).
- **Memory failure policies** `codebase.store.policy`: `MemoryFailurePolicy`
  (`FAIL_FAST` default / `LOG_AND_CONTINUE`), bounded errors, report
  `MemoryOperationReport`, additive `*WithPolicy` APIs on `RagVectorStore`,
  `CodeIndexStore`, `EmbeddingPipeline`, `SessionRepository`.
- **R2DBC-only (GBL-034)**: PostgreSQL/pgvector over R2DBC only; `verifyNoJdbc` is
  enabled (`jdbcConventions { enabled = true }`) and wired to `check`; no
  `postgresql-jdbc` or `langchain4j-pgvector` in the POM.

## N0 contracts (workspace-bom MEMPHIS)

Workspace catalogue/BOM pinned `0.0.268` in this build (explicit transitive POM
versions `0.0.136` in `gradle/libs.versions.toml`; test/runtime BOM `0.0.278`
resolved via conventions `0.0.61` in the lockfile):

| Contract | Artifact | Provides |
|----------|----------|----------|
| `codebase-contracts`   | `education.cccp:codebase-contracts`   | ContextChannel, ChannelBudget, CompositeContext |
| `agent-contracts`      | `education.cccp:agent-contracts`      | Epic, UserStory, GradleTask, AgentState |
| `llm-pool-contracts`   | `education.cccp:llm-pool-contracts`   | LlmInstancePool, LlmInstance, QuotaConfig |
| `opencode-session-contracts` | `education.cccp:opencode-session-contracts` | SessionPrompt, SessionResponse, AgentContext |
| `i18n-contracts`       | `education.cccp:i18n-contracts`       | SupportedLanguage, LanguageCatalog, I18nConfig |
| `ocr-contracts`        | `education.cccp:ocr-contracts`        | OcrEngine, OcrRequest, OcrResult |

`contracts.vibecoding` (typed tools, registry, receipts, permissions) now lives in
this repository's source tree (`src/main/kotlin/contracts/vibecoding`).

## Inter-borough boundaries

- **No N1→N2 dependency**: `codex-plugin` (document indexing, N2) and
  `planner-plugin` (N2) are **not** dependencies of `codebase-plugin`. The planner
  wires an adapter through the N1 `PlannerPort`; OCR consumes the N0 `ocr-contracts`
  port; `codex` (N2) depends on `codebase` (N1), never the reverse.
- `graphify-plugin` (`0.0.5`) provides graph context (subgraph extraction); its
  Kotlin stdlib transitives are excluded so consumers keep the Gradle-embedded Kotlin.
- The published POM does not force a Kotlin line or the workspace BOM platform onto
  consumers (build-time `compileOnly(platform(...))`, explicit dependency versions).

## Key libraries

- **koog-agents** 1.3.0 — primary agentic/LLM runtime (graphs, prompt executors,
  Ollama client)
- **langchain4j** 1.16.3 (+ `1.16.3-beta26` ONNX embeddings) — documented complement
  (Gemini chat/vision, ONNX in-JVM embeddings, legacy experts/benchmarks, N2 bridge)
- **Arrow** 2.3.0 — functional core / coroutines at seams
- **R2DBC** — reactive PostgreSQL + pgvector (zero JDBC)
- **Testcontainers** 1.21.4 — `pgvector/pgvector:pg17`
- **Jackson** 2.21.2 — YAML config, JSON serialization
- **Cucumber** 7.34.3, **JUnit Platform** 1.14.3
- **Kover** (shared convention) — coverage gate `koverVerify` (`minBound 63`)

## Ollama instances (global constraint)

- Ports `11434–11436` are forbidden.
- Rotate over `11437–11465` (29 ports).
- Authorized models: `gpt-oss:120b-cloud`, `gemma4:31b-cloud`.
- CI exception: ports `11466–11467` + lightweight `qwen3:0.6b` for integration
  tests only (env `OLLAMA_TEST_PORT` / `OLLAMA_TEST_MODEL`).

## Test matrix

Tests run in CI only (Local = Build, Tests = CI).

| Task | Scope | Timeout |
|------|-------|---------|
| `test` | JUnit5 unit tests only (`includeEngines("junit-jupiter")`, excludes `ollama` tag) | default |
| `unitOllama` | JUnit5 `@Tag("ollama")` tests (live Ollama) | 15 min |
| `testFast` | Cucumber tasks with timeout ≤ 8 min | — |
| `testEpics` | All Cucumber EPIC BDD tasks | — |
| `testAll` | JUnit5 + `unitOllama` + all 67 Cucumber tasks | — |
| `testShards` | 7 exhaustive/disjoint CI BDD shards | — |
| `testHelp` | Lists all test tasks | — |
| `cucumberTest*` (67 tasks) | `cucumberTest` aggregate + dedicated EPIC runners | 8–15 min |
| `cucumberTestShard*` (7 tasks) | CI BDD shards | 30 min |

Verification tasks: `verifyNoJdbc` (R2DBC-only guard, wired into `check`),
`koverVerify` (coverage gate, wired into `check`), `validateDependencies`
(CVE-2015-7501 guard + heavy transitives), `smokeTest` (deliverable retrieve,
never in `check`), `verifySmokeCoverage`, `verifyChannel`,
`verifyCentralPortalCentralized`, `verifyWorkspaceBomPin`, `checkKotlinAbi`.

## JVM tuning

- **CI**: G1GC + ParallelRefProc + MaxGCPauseMillis=200, heap 2g
- **Local**: SerialGC + TieredStopAtLevel=4, heap adaptive (512m < 8 GB host, else 1g)
- **Metaspace**: 512m (both profiles)
- **Cucumber tasks**: adaptive heap (`CI=2g`, `<8GB=512m`, else `1g`)

## Local gates and commands

Local = Build, Tests = CI. Do not run test suites locally as a standard gate.

```bash
./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi
./gradlew verifyNoJdbc
./gradlew build -x test
./gradlew validateDependencies
./gradlew publishToMavenLocal
```

Update ABI only when the public API changed (`./gradlew updateKotlinAbi`), then verify
with `./gradlew checkKotlinAbi`. Tests and `smokeTest` are executed by CI:

```bash
gh workflow run test.yml --repo cccp-education/codebase-gradle -f note="manual validation"
```

## CI pipeline

`.github/workflows/test.yml` is triggered by **manual `workflow_dispatch` only** and
runs:

1. **fast-tests** — `./gradlew testFast -x build`.
2. **unit** — `ci/run.sh test` (`test ktlintCheck verifyChannel`).
3. **unit-ollama** — native Ollama on CI ports 11466–11467, `./gradlew unitOllama`.
4. **smoke** — `ci/run.sh smoke` (`smokeTest`, deliverable `retrieve`).
5. **bdd-shard** — 7 exhaustive/disjoint matrix jobs (epic9, governance,
   vibecoding, session-protocol, agentic, ocr-rag, core-misc).
6. **publish** — tags `v*` only, `./gradlew publishAggregationToCentralPortal`.

`ci/run.sh` supports `fast`, `test`, `smoke` and passes `-Pchannel="$CHANNEL"`
(default `central`). GitHub Actions are pinned by full commit SHA (pilot CNV-HYG-2,
guard `codebase.ci.WorkflowActionsPinnedTest`, Dependabot configured).

## Publication (dual channel)

Configured by the shared settings plugin `education.cccp.build.workspace` `0.0.61`
(Central Portal / nmcp settings centralized — no local `com.gradleup.nmcp.settings`
block). Channel is a build property `-Pchannel=central|jitpack`:

- **`central` (default)** — Maven Central via nmcp aggregation +
  Gradle Plugin Portal (`publishPlugins`). Credentials come from
  `~/.gradle/gradle.properties` (`ossrh*`); signing uses GPG (`useGpgCmd()`, CI
  imports the key via `crazy-max/ghaction-import-gpg`). POM declares Apache 2.0,
  developer `cccp-education`, SCM `github.com/cccp-education/codebase-gradle`.
- **`jitpack` (legacy, disabled by default)** — only with explicit
  `-Pchannel=jitpack`: JitPack catalogue `0.0.136`, conventions shim `0.0.19`.
  The JitPack BOM POM is not a valid `platform` (Central BOM remains the platform pin).

Workspace catalogue/BOM: `0.0.268` (catalogVersion + compile platform pin);
test/runtime resolve workspace BOM `0.0.278` via conventions `0.0.61` in
`gradle.lockfile`.

## EPIC status

Current release is `0.0.20` (see [`../CHANGELOG.md`](../CHANGELOG.md) and
`.agents/INDEX.adoc`). Recent completed EPICs include GBL-034 (R2DBC-only, 8/8 US,
`verifyNoJdbc` active), CB-AGENT-KERNEL (7/7 US), CB-AGENT-KERNEL-WIRING (4/4 US),
CB-LLM-CACHE, CB-STATE-POLICY, CB-DOCTRINE (4/4 US; Ollama migrated to Koog, Gemini
Option A documented, guard `LangChain4jBoundaryTest`), CB-I18N-SAFETY (`0.0.20`), and
CNV-HYG-5 (CHANGELOG pilot), and CNV-HYG-3 (adoption of
`education.cccp.build.hygiene` via conditional source substitution of the
`conventions-gradle` build; CI checks it out into `.deps/conventions-gradle`).
`[Unreleased]` in the CHANGELOG records the ABI-affecting agent-kernel work
(train candidate; no bump or publication yet).

## Contributing

1. Build compiles: `./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi`
2. R2DBC boundary respected: `./gradlew verifyNoJdbc`
3. ABI updated if public API changed: `./gradlew updateKotlinAbi` then `./gradlew checkKotlinAbi`
4. Local publish sanity check: `./gradlew publishToMavenLocal`
5. Tests and coverage run in CI (`workflow_dispatch`); never run `test`/`check` locally as a gate
6. Follow DDD conventions (value objects, ports/adapters, no leaks) and the Koog-primary /
   LangChain4j-complement doctrine; code, Gherkin and comments in English

## Architecture docs

- [BUILDING.md](BUILDING.md) — Build config & JVM tuning
- [STRATEGIC_ROADMAP.adoc](STRATEGIC_ROADMAP.adoc) — Ecosystem overview
- [LOCAL_VIBECODING_LOOP.adoc](LOCAL_VIBECODING_LOOP.adoc) — Local dev setup
- [VIBECODING_USAGE_GUIDE.adoc](VIBECODING_USAGE_GUIDE.adoc) — Usage modes
- [.agents/INDEX.adoc](.agents/INDEX.adoc) — EPICs & governance
- [.agents/CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc](.agents/CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc) — Koog primary / LangChain4j complement doctrine
- [.agents/AUDIT_LANGCHAIN4J_COMPLEMENT.adoc](.agents/AUDIT_LANGCHAIN4J_COMPLEMENT.adoc) — Frozen LangChain4j audit
- [.agents/DECISION_KOOG_GEMINI_BETA.adoc](.agents/DECISION_KOOG_GEMINI_BETA.adoc) — Gemini Koog beta decision (Option A)
- [../CHANGELOG.md](../CHANGELOG.md) — Release history (Keep a Changelog)

## License

Apache License 2.0 — see [LICENSE](../LICENSE).

---

_Part of the CCCP Education ecosystem — `groupId: education.cccp`._
