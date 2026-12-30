# Building codebase-gradle

## Prerequisites

- Java 25 (toolchain)
- Kotlin 2.5.0 · Gradle 9.9.4 (wrapper)
- PostgreSQL 15+ (pgvector, for testcontainers)
- 8 GB RAM (or adjust heap sizes)
- Docker (for testcontainers pgvector)

Local = Build, Tests = CI. Do not run test suites locally as a standard gate.

## Quick Start

### Local gates (compile only)

```bash
./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi
./gradlew verifyNoJdbc
./gradlew build -x test
```

### Publish to Local Maven Repository

```bash
./gradlew publishToMavenLocal
```

### Tests (CI only)

Test tasks are defined in the build but executed by CI through manual
`workflow_dispatch`:

```bash
gh workflow run test.yml --repo cccp-education/codebase-gradle -f note="manual validation"
```

CI runs `testFast`, unit `test` + `ktlintCheck` + `verifyChannel` (`ci/run.sh test`),
`unitOllama`, `smokeTest`, 7 exhaustive/disjoint BDD shards, and publication on `v*`
tags. Test tasks available for CI (`testFast`, `testEpics`, `testAll`, `testHelp`,
`testShards`, `cucumberTest*`, `unitOllama`, `smokeTest`) are listed in the README.

## Build Cache

Build cache is enabled by default (`org.gradle.caching=true`). First build takes ~45s, subsequent builds with no changes: ~1-2s.

```bash
# Disable cache (if debugging)
./gradlew build --no-build-cache
```

## Troubleshooting

### Out of Memory: "Java heap space"

Reduce heap size in local development:

```bash
export GRADLE_OPTS="-Xmx2g"
./gradlew build -x test
```

### PostgreSQL Container Won't Start

Container reuse is enabled. If it fails:

```bash
# Cleanup Docker resources
docker ps -a
docker rm -f postgres-*  # Remove stuck containers
```

Then re-run the CI workflow (or targeted tests in CI).

### Test Timeout: "Gradle task timeout after N seconds"

Tests are configured with buffer timeouts. If you see timeouts in CI:

1. Check PostgreSQL startup / Docker socket in the CI logs
2. Check network latency to LLM API
3. Increase heap size (see OOM above)

## Performance Profiling

To profile a build:

```bash
./gradlew build -x test --profile

# Open build/reports/profile/profile-TIMESTAMP.html
```

## Architecture

See `STRATEGIC_ROADMAP.adoc` for full ecosystem overview and
`.agents/ARCHITECTURE.adoc` / `.agents/CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc` for the
current N1 architecture and LLM doctrine.

Key concepts:
- **codebase-gradle** (this repo): consumer root container (article 0124)
- **codebase-plugin** (autonomous sub-build): Gradle plugin — indexes project source
  files into pgvector over R2DBC (zero JDBC), exposes composite context augmentation,
  anonymization, benchmark, STIMULUS cascade, vibecoding, OCR orchestration,
  agentic literature compiler, fine-tuning pipeline, and the CB-AGENT-KERNEL
- **Koog primary / LangChain4j complement**: `koog-agents` 1.3.0 is the primary
  agentic/LLM runtime; LangChain4j is a documented complement (Gemini chat/vision,
  ONNX in-JVM embeddings, legacy experts/benchmarks, N2 bridge), enforced by
  `codebase.arch.LangChain4jBoundaryTest`
- **Protocol v1.0.0**: immutable contract for I/O (opencode-session-contracts N0)
- **Reproducibility ID**: UUID for exact replay
- **Quality Gates**: Sentiment, PII, off-topic checks (ONNX)

### Source Packages

```
codebase-plugin/src/main/kotlin/
├── codebase/
│   ├── CodebasePlugin.kt          # Plugin entry point
│   ├── benchmark/                 # LLM perception benchmark
│   ├── blog/                      # Blog article dilution
│   ├── finetuning/                # FT-PIPELINE (dataset, graph, Ollama adapter)
│   ├── graph/                     # Graphify subgraph integration
│   ├── i18n/                      # TranslationService + translation safety
│   ├── koog/                      # Koog DSL graphs, agentic kernel, autofocus,
│   │   ├── llm/                   # providers, pool, adapter, cache, routing, stream
│   │   ├── pipeline/              # generic N1 pipeline skeleton
│   │   ├── planning/              # planning orchestration + PlannerPort
│   │   ├── session/runtime/       # AttemptId, queue, journal, compaction
│   │   ├── svo/                   # autonomousSession orchestration
│   │   ├── agentic/               # governance ingestion
│   │   └── expert/                # expert discovery/exposure
│   ├── ocr/                       # OCR orchestration (Gemini Vision / Ollama)
│   ├── quality/                   # ONNX quality gates
│   ├── rag/                       # RAG composite context, embeddings
│   ├── store/                     # R2DBC pgvector stores + failure policies
│   └── walker/                    # File walker + anonymization
└── contracts/vibecoding/          # typed tool contract, registry, batches,
                                   # receipts, permissions, tools
```

### Test Tasks

Tests are CI only (Local = Build, Tests = CI).

| Task | Description | Timeout |
|------|-------------|---------|
| `test` | JUnit5 unit tests only (excludes `ollama` tag) | default |
| `unitOllama` | JUnit5 `@Tag("ollama")` tests (live Ollama) | 15 min |
| `testAll` | JUnit5 + `unitOllama` + all 67 Cucumber tasks | — |
| `testEpics` | All EPIC Cucumber BDD | — |
| `testFast` | Fast Cucumber (≤8 min) | — |
| `testShards` | 7 exhaustive/disjoint CI BDD shards | — |
| `testHelp` | List all test tasks | — |
| `cucumberTest*` (67 tasks) | `cucumberTest` aggregate + dedicated EPIC runners | 8–15 min |
| `cucumberTestShard*` (7 tasks) | CI BDD shards | 30 min |

### Verification Tasks

| Task | Description |
|------|-------------|
| `verifyNoJdbc` | GBL-034 — fails on JDBC; PostgreSQL access is R2DBC-only (wired in `check`) |
| `validateDependencies` | Validates dependency resolution, CVE-2015-7501 audit, heavy transitive report |
| `koverVerify` | Coverage gate (`minBound 63`, wired in `check`) |
| `smokeTest` | Deliverable retrieve smoke (never in `check`) |
| `checkKotlinAbi` | Public ABI check (`updateKotlinAbi` when public API changes) |

### JVM Tuning

- **CI**: G1GC + ParallelRefProc + MaxGCPauseMillis=200
- **Local**: SerialGC + TieredStopAtLevel=4
- **Metaspace**: 512m (both CI and local)
- **Cucumber tasks**: Adaptive heap (CI=2g, <8GB RAM=512m, else=1g)

## Dependencies

### N0 Contracts (workspace-bom MEMPHIS)

Workspace catalogue/BOM pinned `0.0.268` in this build (explicit POM transitive
versions `0.0.136` in `gradle/libs.versions.toml`; test/runtime BOM `0.0.278`
resolved via conventions `0.0.61` in the lockfile):

- `codebase-contracts` — ContextChannel, ChannelBudget, CompositeContext
- `agent-contracts` — Epic, UserStory, GradleTask, AgentState
- `llm-pool-contracts` — LlmInstancePool, LlmInstance, QuotaConfig
- `opencode-session-contracts` — SessionPrompt, SessionResponse, AgentContext
- `i18n-contracts` — SupportedLanguage, LanguageCatalog, I18nConfig
- `ocr-contracts` — OcrEngine, OcrRequest, OcrResult

`contracts.vibecoding` (typed tools, registry, batches, receipts, permissions) lives
in this repository's source tree.

### Inter-borough boundaries

- No N1→N2 dependency: `codex-plugin` (N2 document indexing) and `planner-plugin`
  (N2) are not dependencies of `codebase-plugin`. The planner wires an adapter
  through the N1 `PlannerPort`; OCR consumes the N0 `ocr-contracts` port.
- `graphify-plugin` `0.0.5` provides graph context.

### Key Libraries

- **koog-agents** 1.3.0 — primary agentic/LLM runtime (graphs, prompt executors)
- **langchain4j** 1.16.3 (+ `1.16.3-beta26` ONNX embeddings) — documented complement
- **Arrow** 2.3.0 — functional core / coroutines at seams
- **R2DBC** — Reactive PostgreSQL (pgvector, zero JDBC)
- **Testcontainers** 1.21.4 — PostgreSQL pgvector/pgvector:pg17
- **Jackson** 2.21.2 — YAML config, JSON serialization
- **Kotlin 2.5.0** — JDK 25 toolchain
