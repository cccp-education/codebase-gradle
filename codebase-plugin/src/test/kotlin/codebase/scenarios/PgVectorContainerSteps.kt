package codebase.scenarios

import codebase.infrastructure.PostgresFixture
import codebase.infrastructure.R2dbcTestSupport
import codebase.infrastructure.exec
import codebase.infrastructure.query
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import org.slf4j.LoggerFactory

class PgVectorContainerSteps {
    companion object {
        private val log = LoggerFactory.getLogger(PgVectorContainerSteps::class.java)
    }

    @When("I start a pgvector container")
    fun startAPgvectorContainer() {
        log.info("pgvector container ready (PostgresFixture)")
    }

    @When("I stop the container")
    fun stopTheContainer() {
        log.info("pgvector container managed by PostgresFixture (no-op)")
    }

    @Then("the container is running")
    fun theContainerIsRunning() {
        assert(PostgresFixture.container.isRunning) { "Container should be running" }
        log.info("Container is running: ${PostgresFixture.container.containerId}")
    }

    @Then("the container is not running")
    fun theContainerIsNotRunning() {
        assert(!PostgresFixture.container.isRunning) { "Container should be stopped" }
        log.info("Container is stopped")
    }

    @Then("the vector extension is available")
    fun theVectorExtensionIsAvailable() {
        val count =
            R2dbcTestSupport.withConnection { conn ->
                conn
                    .query("SELECT count(*) AS n FROM pg_available_extensions WHERE name = 'vector'") { row, _ ->
                        (row.get("n") as Number).toInt()
                    }.first()
            }
        assert(count > 0) { "pgvector extension should be available, got count=$count" }
        log.info("pgvector extension is available")
    }

    @Then("I can create a table with a vector\\({int}) column")
    fun iCanCreateATableWithAVectorColumn(dimensions: Int) {
        R2dbcTestSupport.withConnection { conn ->
            conn.exec("CREATE EXTENSION IF NOT EXISTS vector")
            conn.exec("DROP TABLE IF EXISTS test_embeddings")
            conn.exec("CREATE TABLE test_embeddings (id SERIAL PRIMARY KEY, embedding vector($dimensions))")
        }
        log.info("Table test_embeddings created with vector($dimensions)")
    }
}
