<!-- master source — other languages are translations of this file -->
# codebase-gradle — Consumer Guide

> RAG-powered Gradle plugin for LLM-augmented codebase indexing & vibecoding.

[![Maven Central](https://img.shields.io/maven-central/v/education.cccp/codebase-plugin.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/education.cccp/codebase-plugin)
[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/education.cccp.codebase.svg?label=Plugin%20Portal)](https://plugins.gradle.org/plugin/education.cccp.codebase)
[![CI](https://img.shields.io/github/actions/workflow/status/cccp-education/codebase-gradle/test.yml?branch=main&label=tests)](https://github.com/cccp-education/codebase-gradle/actions/workflows/test.yml)
[![License](https://img.shields.io/github/license/cccp-education/codebase-gradle?label=License)](LICENSE)

- **Version**: `0.0.20` · **Group**: `education.cccp` · **Plugin ID**: `education.cccp.codebase`
- **Toolchain**: Java 25 · Kotlin 2.5.0 · Gradle 9.9.4
- **Local gates (Local = Build)**: `./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi`
- **Tests (CI only)**: manual `workflow_dispatch` (`gh workflow run test.yml --repo cccp-education/codebase-gradle`) — JUnit5 + Cucumber BDD (`testAll` = 67 Cucumber tasks; 7 CI shards)
- **Coverage**: `koverVerify` wired into `check` (current `minBound`: 63)
- **Publication**: Maven Central + Gradle Plugin Portal (default channel `central`; JitPack legacy disabled)
- **Changelog**: [Keep a Changelog 1.1.0](CHANGELOG.md)

🌐 Languages: **EN** | [中文](README.consommateurs/README.zh.md) | [हिन्दी](README.consommateurs/README.hi.md) | [Español](README.consommateurs/README.es.md) | [Français](README.consommateurs/README.fr.md) | [العربية](README.consommateurs/README.ar.md) | [বাংলা](README.consommateurs/README.bn.md) | [Português](README.consommateurs/README.pt.md) | [Русский](README.consommateurs/README.ru.md) | [اردو](README.consommateurs/README.ur.md)

---

## What it does

`codebase-gradle` (N1, Queens) indexes project sources into **PostgreSQL + pgvector**
over **R2DBC only** (zero JDBC), exposes composite context augmentation, anonymization,
OCR orchestration (Gemini Vision / Ollama; software OCR belongs to `codex`),
quality gates (sentiment + PII + off-topic), fine-tuning dataset/pipeline tasks, and
**vibecoding** — an LLM-orchestrated multi-turn code generation loop powered by
**Koog** (`koog-agents:1.3.0`), with **LangChain4j** kept as a documented complement
(see `codebase-plugin/.agents/CADRAGE_DOCTRINE_KOOG_PRIMAIRE.adoc`).

Part of the CCCP Education multi-plugin ecosystem:

```
user intent → codebase-gradle (N1: RAG store, composite context, agent kernel) → quality-gates → output
```

### Repository layout (article 0124)

- `codebase-gradle/` — **consumer root container**: root `settings.gradle.kts`,
  README, CHANGELOG, consumer catalog pin, CI adapter.
- `codebase-plugin/` — **autonomous Gradle build** producing the published plugin
  (`education.cccp:codebase-plugin`, plugin id `education.cccp.codebase`), with its
  own wrapper, settings, version catalog, sources and governance (`.agents/`).

### Boundaries

- No N1→N2 dependency: `codex-plugin` and `planner-plugin` are not dependencies of
  `codebase-plugin`. The planner plugs in via the N1 `PlannerPort` (adapter wired at
  Gradle level); OCR consumes the N0 `ocr-contracts` artifact; document indexing
  (codex N2) writes into the N1 RAG store.
- `contracts.vibecoding` (typed tool schema, receipts, permissions, batches) lives in
  the codebase source tree, above Koog's tool execution layer.
- LLM doctrine **Koog primary / LangChain4j complement**: Ollama is migrated to the
  Koog prompt executor (stable `1.3.0`); Gemini remains a documented LangChain4j
  complement (Koog Google client is beta-only — Option A, `.agents/DECISION_KOOG_GEMINI_BETA.adoc`);
  `codebase.arch.LangChain4jBoundaryTest` enforces the boundary.

## Quick Start

### 1. Apply the plugin

```gradle
plugins {
    id("education.cccp.codebase") version "0.0.20"
}
```

### 2. Index your codebase

```bash
./gradlew collectFromCodebase          # per-borough context → build/context/
./gradlew collectCompositeContext       # workspace-level composite
```

### 3. Run vibecoding

```bash
./gradlew vibecode \
  -Pintention="Analyze the architecture" \
  -PdryRun=true \
  -PmaxActions=10
```

Agentic tasks (`vibecode`, `sessionProtocolDaemon`, `autonomousSession`) are
**read-only by default**. Write and shell tools require explicit opt-in:

```bash
./gradlew vibecode \
  -Pintention="Apply the fix" \
  -Pcodebase.allowWrite=true \
  -Pcodebase.allowShell=true
```

See [`codebase-plugin/VIBECODING_USAGE_GUIDE.adoc`](codebase-plugin/VIBECODING_USAGE_GUIDE.adoc) for details.

## Available tasks

| Task | Group | Description |
|------|-------|-------------|
| `collectFromCodebase`      | collect     | Per-borough augmented context (EAGER/RAG/Graphify) → `build/context/` |
| `collectCompositeContext`  | collect     | Workspace-level composite from all boroughs |
| `ocrDocument`              | collect     | OCR via Gemini Vision / Ollama → AsciiDoc |
| `ocrIngest`                | collect     | Ingest OCR output into pgvector |
| `generateAugmentedPlan`    | generate    | Augmented planning — classify intention then decompose into EPICs/US/Tasks using CompositeContext |
| `vibecode`                 | generate    | Koog autonomous loop (context → plan → execute → audit), read-only by default |
| `sessionProtocolDaemon`    | generate    | stdin JSON-lines SessionPrompt → stdout SessionResponse |
| `autonomousSession`        | generate    | Chained augmented-context sessions until borough backlog is complete (bounded by `maxChainedSessions`) |
| `generateCompositeContext` | generate    | Composite N1+N2 (`RagVectorStore` + referential corpus) → JSON |
| `ingestGovernance`         | generate    | Ingest EAGER files (AGENT.adoc, INDEX.adoc, BACKLOG.adoc) |
| `exposeExperts`            | generate    | Expert manifest JSON for slider/plantuml/bakery |
| `endSessionBlog`           | generate    | Extract sessions → AsciiDoc blog articles |
| `prepareFineTuningDataset` | finetuning  | Prepare fine-tuning dataset (Modelfile + corpus globs) |
| `fineTuneExpert`           | finetuning  | Execute the fine-tuning pipeline → GGUF model + report |
| `publishExpertToOllama`    | finetuning  | Register fine-tuned expert and generate exposure manifest |
| `vibecodingDashboard`      | tracking    | Session summary, token costs, privacy filters |
| `qualityGate`              | validate    | Sentiment + off-topic + PII residual checks |

Verification tasks: `verifyNoJdbc` (R2DBC-only guard, wired into `check`), `koverVerify`
(coverage gate, wired into `check`), `validateDependencies` (CVE-2015-7501 guard +
heavy transitives), `smokeTest` (deliverable retrieve, never in `check`), `test*` /
`cucumberTest*` (CI only).

## Extension DSL

```gradle
codebaseOcr {
    ocrProvider   = "gemini"
    geminiModel   = "gemini-2.5-flash"
    ocrLanguage   = "fr"
    outputFormat  = "asciidoc"
    ocrEnabled    = false
    maxTokens     = 8192
}

codebaseExpert {
    domains             = []
    anonymizeEndpoints  = true
    outputFile          = "build/experts/exposure-manifest.json"
}

codebaseGovernance {
    strictValidation   = false
    outputEnabled      = true
    reportFormat       = "json"
    incremental        = false
    chunkIncremental   = false
}

fineTuning {
    baseModel           = ""
    dataset             = listOf()
    outputModelName     = ""
    corpusRatio         = 0.10
    maxIterations       = 3
    epochs              = 3
    learningRate        = 2e-4
    batchSize           = 4
    corpusGlobs         = listOf()
    validationThreshold = 0.7
}
```

## Opt-in Gradle properties

| Property | Default | Effect |
|----------|---------|--------|
| `-Pcodebase.allowWrite=true` | `false` | Grants `WRITE` tools to `vibecode` / `sessionProtocolDaemon` |
| `-Pcodebase.allowShell=true` | `false` | Grants `PROCESS` (shell/Gradle) tools to `vibecode` / `sessionProtocolDaemon` |
| `-Pcodebase.receipts=true` | `false` | Enables the idempotent `ToolReceiptLedger` in `autonomousSession` (one shared ledger across chained sessions) |
| `-Pcodebase.llmCache=true` | `false` | Enables the in-memory LRU/TTL LLM response cache on `vibecode` and `autonomousSession` (transitional legacy adapter over `LlmProvider.call`) |

Agent task properties: `-Pintention=...`, `-PdryRun=true`, `-PmaxActions=N`,
`-Pprompt=...`, `-Pborough=...`, `-Pmodel=...`, `-PmaxChainedSessions=3`.
Governance ingestion: `-Pcodebase.governance.strictValidation=true`,
`-Pcodebase.governance.incremental=true`, `-Pcodebase.governance.chunkIncremental=true`.

## Recent capabilities

- **CB-AGENT-KERNEL**: typed tool contract (`ToolSchema`/`ToolSpec`/`ToolEffect`/
  `ToolCall`/`ToolOutcome`, hooks), `ToolBatchExecutor` (parallel/serial batches,
  ordered results), idempotent receipts (`contracts.vibecoding.receipts`),
  session runtime (`codebase.koog.session.runtime`: `AttemptId`,
  `SessionInteractionQueue`, `SessionJournal`, `CompactionPlanner`), tool permissions
  (`ToolGrant` / `ToolAuthorizer`), virtual model routing (`VirtualModelRouter`,
  `OllamaModelRouting`, `LlmProviderResolver.resolveRouted`).
- **CB-AGENT-KERNEL-WIRING**: permissions wired into `vibecode` /
  `sessionProtocolDaemon` (`allowWrite`/`allowShell`), receipts ledger in
  `autonomousSession` (`-Pcodebase.receipts`), routed targets in
  `LlmProviderResolver`, injectable SSE transport (`HttpSseTransport`,
  `StreamRequestFactory`, `JdkHttpExchange`, `LlmStreamResolver`).
- **LLM cache & memory failure policies**: opt-in LLM response cache
  (`-Pcodebase.llmCache`, off by default); `FAIL_FAST` / `LOG_AND_CONTINUE` memory
  policies (`codebase.store.policy`) with additive `*WithPolicy` APIs on the RAG
  store, code-index store, embedding pipeline and session repository.
- **R2DBC-only (GBL-034)**: PostgreSQL/pgvector accessed over R2DBC only; `verifyNoJdbc`
  is enabled (`jdbcConventions { enabled = true }`) and wired to `check`; no
  `postgresql-jdbc` / `langchain4j-pgvector` in the POM.
- **Translation safety (0.0.20)**: `TranslationSafetyWrapper` / verdicts, guarded
  `LlmTranslator`, bounded retry (`ResilientTranslationService`).
- **CHANGELOG**: root [`CHANGELOG.md`](CHANGELOG.md), Keep a Changelog 1.1.0 + SemVer.

## Prerequisites

- **Java** 25 (toolchain)
- **Gradle** 9.9.4 (wrapper)
- **PostgreSQL** 15+ with the `pgvector` extension
- **Docker** (for Testcontainers in CI / integration tests)

## Local gates & CI

Local = Build, Tests = CI. Do not run test suites locally as a standard gate.

```bash
./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi
./gradlew verifyNoJdbc
./gradlew build -x test
./gradlew publishToMavenLocal
```

Test and deliverable validation runs in GitHub Actions (`workflow_dispatch` only):

```bash
gh workflow run test.yml --repo cccp-education/codebase-gradle -f note="manual validation"
```

The CI pipeline runs `testFast`, unit `test` + `ktlintCheck` + `verifyChannel`
(`ci/run.sh test`), `unitOllama`, `smokeTest`, 7 exhaustive/disjoint BDD shards, and
publication.

## Publication

The publication channel is a build property (`-Pchannel=central|jitpack`), **default
`central`**:

- `central` — Maven Central (nmcp centralized via the shared
  `education.cccp.build.workspace` settings plugin `0.0.61`) + Gradle Plugin Portal
  (`publishPlugins`). Workspace catalogue/BOM pinned at `0.0.268`
  (test/runtime BOM `0.0.278` resolved via conventions in the lockfile).
- `jitpack` — legacy implementation retained but **disabled by default** (JitPack
  catalogue `0.0.136`, conventions shim `0.0.19`); only activated by explicit `-Pchannel=jitpack`.

## Troubleshooting

| Symptom | Fix |
|---------|-----|
| `Java heap space`        | `export GRADLE_OPTS="-Xmx2g"` |
| Postgres container stuck | `docker rm -f postgres-*` then retry |
| CI test timeout          | check the CI run logs (`gh run view <id> --log`), Ollama readiness, heap |

See [`codebase-plugin/BUILDING.md`](codebase-plugin/BUILDING.md) for build details.

## License

Apache License 2.0 — see [LICENSE](LICENSE).

---

_Part of the CCCP Education ecosystem — `groupId: education.cccp`._
