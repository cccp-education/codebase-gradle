package codebase.quality

public class DeterministicOffTopicDetector {
    public fun check(
        output: String,
        domain: Domain,
        config: QualityGateConfig,
    ): QualityCheckResult {
        if (output.isBlank()) {
            return QualityCheckResult(
                checkerName = "off-topic",
                verdict = QualityVerdict.PASS,
                score = 1.0,
                details = "off-topic check skipped (empty output)",
            )
        }

        val lower = output.lowercase()
        val domainKeywords = keywordsFor(domain)
        val oppositeKeywords = keywordsFor(domain.opposite())
        val offTopicKeywords = offTopicKeywords

        val domainScore =
            domainKeywords.sumOf { kw ->
                kw.toRegex().findAll(lower).count()
            }
        val oppositeScore =
            oppositeKeywords.sumOf { kw ->
                kw.toRegex().findAll(lower).count()
            }
        val offTopicScore =
            offTopicKeywords.sumOf { kw ->
                kw.toRegex().findAll(lower).count()
            }

        val totalHits = (domainScore + oppositeScore + offTopicScore).coerceAtLeast(1)
        val score = (domainScore.toDouble() / totalHits).coerceIn(0.0, 1.0)

        val (verdict, details) =
            when {
                score >= config.minAcceptableScore -> QualityVerdict.PASS to "on-topic for ${domain.name} (${"%.2f".format(score)})"
                score >= config.minAcceptableScore * 0.5 -> QualityVerdict.NEEDS_FIX to "potentially off-topic for ${domain.name} (${"%.2f".format(score)})"
                else -> QualityVerdict.FAIL to "off-topic for ${domain.name} (${"%.2f".format(score)})"
            }

        return QualityCheckResult(
            checkerName = "off-topic",
            verdict = verdict,
            score = score,
            details = details,
        )
    }

    private fun keywordsFor(domain: Domain): List<String> =
        when (domain) {
            Domain.CODING ->
                listOf(
                    "class ",
                    "fun ",
                    "val ",
                    "var ",
                    "interface",
                    "object",
                    "enum class",
                    "kotlin",
                    "gradle",
                    "spring",
                    "jhipster",
                    "docker",
                    "postgresql",
                    "pgvector",
                    "buildscript",
                    "dependencies",
                    "plugin",
                    "implementation",
                    "testimplementation",
                    "restcontroller",
                    "service",
                    "repository",
                    "entity",
                    "data class",
                    "application",
                    "autowired",
                    "configuration",
                    "bean",
                    "component",
                    "langchain4j",
                    "ollama",
                    "onnx",
                    "embedding",
                    "vectorstore",
                    "github actions",
                    "ci/cd",
                    "test",
                    "mock",
                    "junit",
                    "mockk",
                )
            Domain.CONTENT ->
                listOf(
                    "content",
                    "article",
                    "publication",
                    "editorial",
                    "guide",
                    "audience",
                    "reader",
                    "publishing",
                    "outline",
                    "draft",
                    "rédaction",
                    "documentation",
                    "taxonomie",
                    "référentiel",
                    "scénario",
                    "séquence",
                    "module",
                    "section",
                    "chapitre",
                    "rubrique",
                    "manuscrit",
                )
        }

    private fun Domain.opposite(): Domain =
        when (this) {
            Domain.CODING -> Domain.CONTENT
            Domain.CONTENT -> Domain.CODING
        }

    public companion object {
        private val offTopicKeywords =
            listOf(
                "recette",
                "cuisine",
                "gâteau",
                "chocolat",
                "farine",
                "football",
                "tennis",
                "natation",
                "sport",
                "match",
                "jardinage",
                "météo",
                "climat",
                "vacances",
            )
    }
}
