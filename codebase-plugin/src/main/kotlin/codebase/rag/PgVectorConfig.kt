package codebase.rag

import codebase.store.CodeIndexStore

public data class PgVectorConfig(
    val jdbcUrl: String,
    val user: String,
    val password: String,
) {
    public companion object {
        private fun jdbcUrlWithTimeout(baseUrl: String): String {
            // Ajoute connectTimeout + socketTimeout pour éviter blocage
            // quand pgvector est hors-ligne (sinon TCP timeout OS ≈ 2 min)
            if (baseUrl.contains("?")) return "$baseUrl&connectTimeout=5&socketTimeout=5"
            return "$baseUrl?connectTimeout=5&socketTimeout=5"
        }

        public fun fromEnv(): PgVectorConfig =
            PgVectorConfig(
                jdbcUrl =
                    jdbcUrlWithTimeout(
                        System.getenv("PGVECTOR_JDBC_URL") ?: "r2dbc:postgresql://localhost:5432/codebase_rag",
                    ),
                user = System.getenv("PGVECTOR_USER") ?: "codebase",
                password = System.getenv("PGVECTOR_PASSWORD") ?: "codebase",
            )
    }

    public fun toCodeIndexStore(): CodeIndexStore = CodeIndexStore.fromUrl(jdbcUrl, user, password)
}
