package codebase.koog.expert

public data class ExpertRegistration(
    val domain: ExpertDomain,
    val modelName: String,
    val baseUrl: String = "http://localhost:11437",
    val timeoutSeconds: Long = 120,
)

public class ExpertRegistry {
    private val experts = mutableMapOf<String, ExpertRegistration>()

    public fun register(registration: ExpertRegistration) {
        experts[registration.domain.name] = registration
    }

    public fun registerAll(registrations: List<ExpertRegistration>) {
        registrations.forEach { register(it) }
    }

    public fun resolve(domain: ExpertDomain): ExpertRegistration? = experts[domain.name]

    public fun resolveByName(domainName: String): ExpertRegistration? = experts[domainName]

    public fun listDomains(): List<ExpertDomain> = experts.values.map { it.domain }

    public fun size(): Int = experts.size

    public fun clear(): Unit = experts.clear()
}
