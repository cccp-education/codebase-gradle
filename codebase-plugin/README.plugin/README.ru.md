<!-- translated from README.md rev 0.0.20 -->
# codebase-gradle — Внутреннее устройство плагина

> Руководство для разработчиков и контрибьюторов плагина Gradle `codebase-plugin`.

[![Maven Central](https://img.shields.io/maven-central/v/education.cccp/codebase-plugin.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/education.cccp/codebase-plugin)
[![Gradle Plugin Portal](https://img.shields.io/gradle-plugin-portal/v/education.cccp.codebase.svg?label=Plugin%20Portal)](https://plugins.gradle.org/plugin/education.cccp.codebase)
[![CI](https://img.shields.io/github/actions/workflow/status/cccp-education/codebase-gradle/test.yml?branch=main&label=Тесты)](https://github.com/cccp-education/codebase-gradle/actions/workflows/test.yml)
[![Coverage](https://img.shields.io/static/v1?label=покрытие&message=%E2%89%A563%25&color=green)]()
[![License](https://img.shields.io/github/license/cccp-education/codebase-gradle?label=Лицензия)](../../LICENSE)

- **Версия**: `0.0.20` · **Группа**: `education.cccp` · **ID плагина**: `education.cccp.codebase`
- **Toolchain**: Java 25 · Kotlin 2.5.0 · Gradle 9.9.4
- **Сборка**: `./gradlew build -x test` · **Тесты**: CI (`workflow_dispatch`) · **Gate покрытия**: `./gradlew koverVerify` (≥63%)

🌐 Языки: [English](../README.md) | [中文](README.zh.md) | [हिन्दी](README.hi.md) | [Español](README.es.md) | [Français](README.fr.md) | [العربية](README.ar.md) | [বাংলা](README.bn.md) | [Português](README.pt.md) | **Русский** | [اردو](README.ur.md)

---

## Структура модулей

```
codebase-plugin/
└── src/main/kotlin/
    ├── codebase/
    │   ├── CodebasePlugin.kt          # Точка входа плагина — регистрирует все задачи
    │   ├── benchmark/                  # Бенчмарк восприятия LLM
    │   ├── blog/                       # Сессия ← разрежение статьи блога
    │   ├── koog/                       # Графы DSL koog (vibecoding, autofocus, agentic)
    │   ├── ocr/                        # OCR через Gemini Vision + Ollama
    │   ├── quality/                    # Шлюзы качества ONNX (тональность, PII, офтопик)
    │   ├── rag/                        # RAG pgvector (VectorStore, эмбеддинги)
    │   └── walker/                     # Обход файлов + анонимизация
    └── contracts/vibecoding/                     # Контракты Vibecoding (ToolRegistry, и т.д.)
```

## Контракты N0 (из workspace-bom MEMPHIS)

| Контракт | Артефакт | Предоставляет |
|----------|----------|----------|
| `codebase-contracts`   | `education.cccp:codebase-contracts:0.0.136`   | ContextChannel, ChannelBudget, CompositeContext |
| `agent-contracts`      | `education.cccp:agent-contracts:0.0.136`      | Epic, UserStory, GradleTask, AgentState |
| `llm-pool-contracts`   | `education.cccp:llm-pool-contracts:0.0.136`   | LlmInstancePool, LlmInstance, QuotaConfig |
| `opencode-session-contracts` | `education.cccp:opencode-session-contracts:0.0.136` | SessionPrompt, SessionResponse, AgentContext |
| `i18n-contracts`       | `education.cccp:i18n-contracts:0.0.136`       | SupportedLanguage, LanguageCatalog, I18nConfig |
| `ocr-contracts` | `education.cccp:ocr-contracts:0.0.136` | OcrEngine, OcrRequest, OcrResult |

## Зависимости N2

- Нет зависимости N1→N2: `codex-plugin` и `planner-plugin` удалены (planner через `PlannerPort`, OCR через N0 `ocr-contracts`).

## Ключевые библиотеки

- **koog-agents** 1.3.0 — DSL Kotlin StateGraph / ConditionalEdges / Checkpoints
- **langchain4j** 1.16.3 — провайдеры LLM, RAG, эмбеддинги
- **R2DBC** — реактивный PostgreSQL (pgvector)
- **Testcontainers** — `pgvector/pgvector:pg17`
- **Jackson** — конфиг YAML, сериализация JSON
- **Kover** — gate покрытия (≥63%)

## Инстансы Ollama (глобальное ограничение)

Порты `11434–11436` запрещены. Ротация по `11437–11465` (29 портов).
Авторизованные модели: `gpt-oss:120b-cloud`, `gemma4:31b-cloud`.

## Матрица тестов

| Задача | Область | Таймаут |
|------|-------|---------|
| `test` | Unit-тесты JUnit5 | по умолчанию |
| `testFast` | Быстрый Cucumber (≤ 8 мин) | 8 мин |
| `testAll` | JUnit5 + весь Cucumber | — |
| `testEpics` | Весь Cucumber BDD EPICs | — |
| `cucumberTest*` (67 задач) | По одной на EPIC | 8–15 мин |

Задачи верификации: `validateDependencies` (защита CVE-2015-7501 + тяжёлые транзитивные), `koverVerify` (встроено в `check`).

## Настройка JVM

- **CI**: G1GC + ParallelRefProc + MaxGCPauseMillis=200, heap 2g
- **Локально**: SerialGC + TieredStopAtLevel=4, адаптивный heap (хост < 8 ГБ → 512m, иначе 1g)
- **Metaspace**: 512m (оба профиля)

## Команды сборки

```bash
./gradlew compileKotlin compileTestKotlin ktlintCheck validatePlugins checkKotlinAbi
./gradlew verifyNoJdbc
./gradlew build -x test
./gradlew publishToMavenLocal
```

## CI-пайплайн

`.github/workflows/test.yml` определяет три job:
1. **fast-tests** — `./gradlew testFast -x build` на каждый PR (≤ 15 мин)
2. **full-tests** — CI (`workflow_dispatch`) на main/master (≤ 45 мин, загрузка отчётов)
3. **publish** — `./gradlew publishAggregationToCentralPortal` на тегах `v*` (требуется GPG)

## Публикация (NMCP)

Настроено через `com.gradleup.nmcp.settings` (1.5.0) в `settings.gradle.kts`.
Учётные данные читаются из `~/.gradle/gradle.properties` (`ossrhUsername`, `ossrhPassword`).
Подпись использует `useGpgCmd()`; CI импортирует GPG-ключ через `crazy-max/ghaction-import-gpg@v6`.
POM декларирует Apache 2.0, разработчик `cccp-education`, SCM указывает на
`github.com/cccp-education/codebase-gradle`.

## Статус EPICs

Текущая версия: `0.0.20` (см. `.agents/INDEX.adoc`):
V, V-9, K, L, W, X, Y, Z, OCR, PUB, V-LOCAL, CR, session-proTOCOL, 8, TRAD, V-6-POOL.

## Контрибьюшн

1. Сборка компилируется: `./gradlew build -x test`
2. Быстрые тесты зелёные: CI (`workflow_dispatch`)
3. Покрытие соблюдено: CI (`check`)
4. Нет регрессии CVE: `./gradlew validateDependencies`
5. Следовать конвенциям DDD (value objects, порты/адаптеры, без утечек)

## Документация по архитектуре

- [BUILDING.md](../BUILDING.md) — Конфиг сборки и настройка JVM
- [STRATEGIC_ROADMAP.adoc](../STRATEGIC_ROADMAP.adoc) — Обзор экосистемы
- [LOCAL_VIBECODING_LOOP.adoc](../LOCAL_VIBECODING_LOOP.adoc) — Локальный dev-сетап
- [VIBECODING_USAGE_GUIDE.adoc](../VIBECODING_USAGE_GUIDE.adoc) — Режимы использования
- [.agents/INDEX.adoc](../.agents/INDEX.adoc) — EPICs и управление

## Лицензия

Apache License 2.0 — см. [LICENSE](../../LICENSE).

---

_Часть экосистемы CCCP Education — `groupId: education.cccp`._