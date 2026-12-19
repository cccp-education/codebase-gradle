package codebase.infrastructure

import io.r2dbc.postgresql.PostgresqlConnectionConfiguration
import io.r2dbc.postgresql.PostgresqlConnectionFactory
import io.r2dbc.spi.Connection
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.Result
import io.r2dbc.spi.Row
import io.r2dbc.spi.RowMetadata
import io.r2dbc.spi.Statement
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.runBlocking
import reactor.core.publisher.Flux

/**
 * GBL-034 US-4 — R2DBC access for Cucumber steps and integration tests.
 *
 * PostgreSQL is R2DBC-only in this workspace (pilot decision 2026-12-19). This
 * helper replaces the legacy JDBC driver-manager usage of the test tree.
 * `runBlocking` is confined to the test boundary; the statements themselves are
 * executed through the same `io.r2dbc` driver as production code.
 */
object R2dbcTestSupport {
    private val connectionFactory: ConnectionFactory by lazy {
        val config =
            PostgresqlConnectionConfiguration
                .builder()
                .host(PostgresFixture.host)
                .port(PostgresFixture.port)
                .database(PostgresFixture.databaseName)
                .username(PostgresFixture.username)
                .password(PostgresFixture.password)
                .build()
        PostgresqlConnectionFactory(config)
    }

    fun <T> withConnection(block: suspend (Connection) -> T): T =
        runBlocking {
            val connection = connectionFactory.create().awaitFirst()
            try {
                block(connection)
            } finally {
                try {
                    connection.close().awaitFirst()
                } catch (_: Exception) {
                    // Best-effort close: a close failure must not hide the test result.
                }
            }
        }
}

/**
 * Executes [sql] with optional positional binds. A `null` bind is sent as a SQL
 * `NULL` of type `VARCHAR` (the only nullable columns of the fixtures).
 */
suspend fun Connection.exec(
    sql: String,
    vararg binds: Any?,
) {
    // Consume the updated-rows publisher: it marks the command complete before
    // the connection is closed (otherwise an INSERT may be rolled back on close).
    val result = statement(sql, binds).execute().awaitFirst()
    result.rowsUpdated.awaitFirstOrNull()
}

/** Executes [sql] and maps every row with [mapper]. */
suspend fun <T> Connection.query(
    sql: String,
    vararg binds: Any?,
    mapper: (Row, RowMetadata) -> T,
): List<T> {
    val result: Result = statement(sql, binds).execute().awaitFirst()
    return Flux.from(result.map { row, metadata -> mapper(row, metadata) }).collectList().awaitFirst()
}

private fun Connection.statement(
    sql: String,
    binds: Array<out Any?>,
): Statement {
    val statement = createStatement(sql)
    binds.forEachIndexed { index, value ->
        if (value == null) statement.bindNull(index, String::class.java) else statement.bind(index, value)
    }
    return statement
}
