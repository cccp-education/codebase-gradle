package codebase.quality

public class QualityGate(
    public val sentimentAnalyzer: QualityChecker = DeterministicSentimentAnalyzer(),
    public val offTopicDetector: DeterministicOffTopicDetector = DeterministicOffTopicDetector(),
    public val piiDetector: QualityChecker = DeterministicPiiResidualDetector(),
    public val config: QualityGateConfig = QualityGateConfig(),
) {
    public fun evaluate(
        output: String,
        domain: Domain,
    ): QualityAssessment {
        val results = mutableListOf<QualityCheckResult>()

        if (config.enableSentimentCheck) {
            results.add(sentimentAnalyzer.check(output, config))
        }
        if (config.enableOffTopicCheck) {
            results.add(offTopicDetector.check(output, domain, config))
        }
        if (config.enablePiiCheck) {
            results.add(piiDetector.check(output, config))
        }

        val verdicts = results.map { it.verdict }
        val overall = if (verdicts.isEmpty()) QualityVerdict.PASS else QualityVerdict.worst(verdicts)

        return QualityAssessment(
            overallVerdict = overall,
            results = results,
            domain = domain,
        )
    }

    public fun buildFeedback(assessment: QualityAssessment): String {
        if (assessment.passed) return ""

        val sb = StringBuilder()
        sb.appendLine("=== QUALITY_GATE_FEEDBACK ===")

        for (result in assessment.failingChecks) {
            sb.appendLine("- [${result.checkerName}] ${result.verdict}: ${result.details}")
            for (issue in result.issues) {
                sb.appendLine("  - ${issue.category}: ${issue.description}")
            }
        }

        val prefix = config.retryFeedbackPrefix
        if (prefix.isNotBlank()) {
            sb.insert(0, "$prefix\n")
        }

        return sb.toString().trimEnd()
    }
}
