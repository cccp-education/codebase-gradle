package codebase.koog.expert

public data class ExpertExposureEntry(
    val domain: ExpertDomain,
    val modelName: String,
    val baseUrl: String,
    val timeoutSeconds: Long,
) {
    public companion object {
        public fun from(registration: ExpertRegistration): ExpertExposureEntry =
            ExpertExposureEntry(
                domain = registration.domain,
                modelName = registration.modelName,
                baseUrl = registration.baseUrl,
                timeoutSeconds = registration.timeoutSeconds,
            )
    }

    public fun anonymize(): ExpertExposureEntry = copy(baseUrl = "***anonymized***")
}

public data class ExpertExposureManifest(
    val version: String,
    val generatedAt: String,
    val experts: List<ExpertExposureEntry>,
) {
    public fun anonymize(): ExpertExposureManifest = copy(experts = experts.map { it.anonymize() })
}

public data class ExpertExposureConfig(
    val domains: List<String> = emptyList(),
    val outputFormat: String = "json",
    val anonymizeEndpoints: Boolean = true,
    val outputFile: String = "build/experts/exposure-manifest.json",
)
