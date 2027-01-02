# Changelog

All notable changes to `codebase-gradle` are documented in this file.

The format is based on [Keep a Changelog 1.1.0](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Changed

- Re-pinned workspace catalogue to 0.0.281 and conventions workspace plugin to 0.0.62; locks refreshed.
- CNV-20.7 guard deduplication: removed the local `CodebasePluginPublicationTest`
  copy in favour of the convention `verifyPublishedPin` guard configured in
  `publishingConventions`, removed `CodebaseCucumberShardCoverageTest` in
  favour of the convention `verifyShardCoverage` guard (multi-line features
  property, runner/task/CI wiring), and removed `PublishedPomCharacterizationTest`
  in favour of `verifyPublishedPom` with `publishedPomRequireBomImport = false`
  (issue #5: workspace BOM remains build-time only). `verifyNoGuardDuplication`
  is durably activated (`verifyNoGuardDuplication.enabled=true`).
- Source substitution `includeBuild` is declared inside `pluginManagement` so the
  settings plugin and convention plugins resolve from the source tree instead of
  the published `0.0.61` jar.
- Workspace catalogue pin aligned to `0.279` and hardcoded workspace-bom
  platform literals replaced by the channel-aware
  `WorkspaceCatalogCoordinates.workspaceBomNotation` helper;
  `verifyWorkspaceBomPin` / `verifyCentralPortalCentralized` durably enabled in
  `gradle.properties`.
- Adoption of the `education.cccp.build.components.plugin` convention facade
  (CNV-27 rollout): `gradle-plugin`, `publishing`, `quality`, `lint`, `kover`
  and `hygiene` are composed through a single plugin id; `jdbc` and `smoke`
  remain explicit opt-ins.
- Local conventions source substitution now also resolves the sibling
  `../../conventions-gradle/conventions-plugin` working tree.

### Added

- Typed tool contract in `contracts.vibecoding.schema`:
  `ToolSchema` / `ToolSchemaValidator`, `ToolEffect` (READ / WRITE / PROCESS),
  `ToolSpec` / `ToolCall` / `ToolOutcome`, pre/post hooks, and `ToolEffectPolicy`.
- `ToolBatchExecutor` for parallel and serial tool batches, with ordered
  results, progress events, and isolated observer failures.
- Idempotent tool operation receipts in `contracts.vibecoding.receipts`
  (`ToolOperationKey`, `ToolReceipt`, `InMemoryToolReceiptStore`,
  `ToolReceiptLedger`): intent before execution, result after, no blind replay.
- Tool permission grant and authorizer in `contracts.vibecoding.permissions`
  (`ToolGrant`, `ToolAuthorizer`, `GrantToolAuthorizer`), wired into agentic
  tasks read-only by default (`-Pcodebase.allowWrite`, `-Pcodebase.allowShell`).
- Session runtime semantics in `codebase.koog.session.runtime`: `AttemptId`,
  `SessionInteractionQueue`, `SessionJournal`, and `CompactionPlanner`.
- Virtual model routing in `codebase.koog.llm.routing`: `ThinkingLevel`,
  `VirtualModelRouter`, `OllamaModelRouting`, and
  `LlmProviderResolver.resolveRouted` / `resolveRoutedTarget`.
- LLM streaming domain and SSE transport in `codebase.koog.llm.stream` with
  `LlmStreamResolver` and injectable `SseTransport` (OpenAI Responses and
  Anthropic Messages decoders).
- Opt-in LLM response cache in `codebase.koog.llm.cache` (in-memory LRU + TTL,
  `-Pcodebase.llmCache`, off by default).
- Memory failure policies in `codebase.store.policy`
  (`FAIL_FAST` / `LOG_AND_CONTINUE`) with additive `*WithPolicy` APIs on the
  RAG store, code-index store, embedding pipeline, and session repository.
- `ToolBatchExecutor` ledger opt-in (`-Pcodebase.receipts` in
  `autonomousSession`), one shared ledger across chained sessions.
- Architecture guard `codebase.arch.LangChain4jBoundaryTest` with a frozen
  baseline, enforcing the Koog-primary / LangChain4j-complement doctrine;
  audit in `.agents/AUDIT_LANGCHAIN4J_COMPLEMENT.adoc`. Baseline realigned
  (11 files, 4 adapters) and guard extended to reject beta `ai.koog`
  dependencies without an explicit pilot decision (CB-DOCTRINE-2/4).
- GitHub Actions pinned by full commit SHA (pilot CNV-HYG-2) with local guard
  `codebase.ci.WorkflowActionsPinnedTest` and Dependabot configuration.
- Cross-repo hygiene groundwork in `conventions-gradle`: `verifyActionsPinned`
  and `verifyChangelogEntry` conventions.
- Pilot adoption of the `education.cccp.build.hygiene` convention (CNV-HYG-3):
  `verifyActionsPinned` scans the repository `.github/` tree (workflows and
  composite actions), `verifyChangelogEntry` validates the root `CHANGELOG.md`,
  and `verifyEvals` stays a zero-fixture no-op; all three are wired to `check`.
  The convention is consumed from the `conventions-gradle` source tree via a
  conditional `includeBuild` (`.deps/conventions-gradle/conventions-plugin` in
  CI, sibling `../conventions-gradle/conventions-plugin` locally) — no release
  or version bump; every Gradle CI job checks out the source tree into
  `.deps/conventions-gradle` first. The local `WorkflowActionsPinnedTest` guard
  is kept as defence in depth.
- Pilot decision dossier for the Gemini provider Koog migration
  (`.agents/DECISION_KOOG_GEMINI_BETA.adoc`): Koog's Google client is beta-only
  (`ai.koog:prompt-executor-google-client:1.3.0-beta`, latest `1.5.0-beta`);
  **Option A accepted** (statu quo LangChain4j documented, no beta `ai.koog` in
  the published POM, revisit at the next stable Koog bump);
  recommended option A keeps the documented stable LangChain4j complement until
  the Google client is stable on the pinned Koog line (or a pilot decision
  accepts the beta dependency in the published POM). No code, build, dependency,
  version, or publication change.

### Changed

- Agentic tasks (`vibecode`, `sessionProtocolDaemon`, `autonomousSession`) are
  now read-only by default; write and shell access require explicit opt-in
  (`-Pcodebase.allowWrite`, `-Pcodebase.allowShell`).
- New opt-in Gradle properties: `-Pcodebase.allowWrite`,
  `-Pcodebase.allowShell`, `-Pcodebase.receipts`, `-Pcodebase.llmCache`.
- `OllamaLlmProvider` migrated from LangChain4j `OllamaChatModel` to the Koog
  prompt executor (`OllamaClient`, stable `ai.koog:koog-agents:1.3.0`) with the
  same public `LlmProvider.call(prompt): String` contract, pool rotation,
  `baseUrl|model` cache, and 60 s timeout mapped to `ConnectionTimeoutConfig`.
- Gemini chat/vision providers remain documented LangChain4j complements
  (`LANGCHAIN4J-COMPLEMENT`): the Koog Google client is only available on the
  `1.3.0-beta` line and beta `ai.koog` dependencies require an explicit pilot
  decision (D5); re-evaluate on the next Koog bump.
- CB-DOCTRINE-3 decision: `codebase.koog.llm.stream` stays transitional/frozen
  (Koog Streaming API is primary for any new streaming capability) and
  `codebase.koog.llm.cache` stays a documented legacy adapter over
  `LlmProvider.call` (`CachedPromptExecutor` + `FilePromptCache` preferred on
  any new Koog path); no new custom streaming/cache code.
- Kotlin ABI updated by the additive public surface above (train candidate);
  no version bump, publication, or tag yet.

### Fixed

- Receipt namespace is scoped by call id, so distinct Gradle tasks are treated
  as distinct operations.
- Test expectation fixes revealed by CI (sessions 310/311, 313, 319).

### Validation

- CI runs: `52768079243` (CB-AK-1/2), `52773670859` (final CB-AGENT-KERNEL),
  `52781336008` with fix `52786515431` (wiring), `52782705986`,
  `52783510731`, and `52788970867` (doctrine guard).
- Commits: `550c824..a9dc33d`.
- Tests: Unit 2055 → 2096+ tests (latest known: 2096 tests completed,
  4 skipped, 0 failed on `55e83a5` + fix; the CB-DOCTRINE guard added
  4 tests afterwards); 7 BDD shards green.
- CB-DOCTRINE-2/3 (S-324): local build gates green (`compileKotlin`,
  `compileTestKotlin`, `ktlintCheck`, `validatePlugins`, `publishToMavenLocal`);
  tests not run locally (Local = Build, Tests = CI); no bump, no publication,
  no tag.

## [0.0.20] - 2026-12-28

### Added

- `codebase.i18n.TranslationSafetyVerdict` and `TranslationSafetyReason`
  (six reasons: `EMPTY_OUTPUT`, `REFUSAL`, `LANGUAGE_MISMATCH`,
  `PLACEHOLDER_MISSING`, `TRUNCATED`, `PRESERVE_RULE_VIOLATION`).
- Pure `TranslationSafetyWrapper` (no I/O): detects LLM refusals, residual
  source language, lost placeholders (`@@PRESERVE_n@@`, `__PLT_n__`),
  truncated output, and `PreserveRule` violations; maps a rejection to
  `TranslationResult.Failure`.
- `LlmTranslator.guardOutput` wiring so every translation response is checked
  by the safety wrapper.
- `TranslationRetryPolicy` (bounded 1..5, default 2) and
  `ResilientTranslationService` decorator (bounded retry on `Failure`,
  returns the last failure as-is, never a false success).
- BDD coverage `@translation_safety` (6 scenarios) with
  `TranslationSafetyCucumberRunner` and `cucumberTestTranslationSafety`,
  added to the `session-protocol` CI shard.

### Changed

- `LlmTranslator` now turns a rejected output into
  `TranslationResult.Failure` (`translation safety [code]: detail`) instead
  of a success.

### Validation

- Pre-release CI: run `52314134126` on commit `b9fa588` green (Fast Tests,
  Unit Tests, Unit Tests (Ollama), 7 BDD shards; targeted re-run of
  `BDD · epic9` for a transient Plugin Portal resolution flake
  `com.gradleup.nmcp.settings:1.5.0`).
- Release CI: run `52394267629` green (commit `657f1f3`, tag `v0.0.20`).
- Publication: Maven Central bundle
  `e9084a71-46d9-4f8f-ab40-12464c54447c`; Gradle Plugin Portal
  (`publishPlugins`); POM/JAR/module propagation HTTP 200.
- Train catalogue `0.0.265`: `workspace-bom` lock `03871ae`, tag
  `v0.0.265`, CI `52399142917` green.
- Downstream adoption proof: document S-342 `DOC-OUT-3` (commit `cb991ed` /
  `3c64d3b`, CI `52401747889` green; `TranslationSafetyTest` 8 UT);
  bakery S-359 aligned on document `0.1.0` (CI `52405423750` green).

Earlier releases (0.0.1 through 0.0.19) are recorded in the governance
session history:
[`codebase-plugin/.agents/SESSIONS_HISTORY.adoc`](codebase-plugin/.agents/SESSIONS_HISTORY.adoc).
