package codebase.repository

import io.r2dbc.spi.Connection
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.Row
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitSingle

data class TaskEntity(
    val id: Long,
    val title: String,
    val description: String,
    val priority: TaskPriority,
    val completed: Boolean,
)

enum class TaskPriority { LOW, MEDIUM, HIGH, CRITICAL }

class TaskRepository(private val connectionFactory: ConnectionFactory) {

    suspend fun findAll(): List<TaskEntity> =
        withConnection { connection ->
            connection
                .createStatement("SELECT id, title, description, priority, completed FROM tasks ORDER BY priority DESC")
                .execute()
                .awaitFirst()
                .rows()
                .map { row -> mapRow(row) }
                .collectList()
                .awaitSingle()
        }

    suspend fun findById(id: Long): TaskEntity? =
        withConnection { connection ->
            connection
                .createStatement("SELECT id, title, description, priority, completed FROM tasks WHERE id = $1")
                .bind(0, id)
                .execute()
                .awaitFirst()
                .rows()
                .map { row -> mapRow(row) }
                .collectList()
                .awaitSingle()
                .firstOrNull()
        }

    suspend fun findByPriority(priority: TaskPriority): List<TaskEntity> =
        withConnection { connection ->
            connection
                .createStatement("SELECT id, title, description, priority, completed FROM tasks WHERE priority = $1")
                .bind(0, priority.name)
                .execute()
                .awaitFirst()
                .rows()
                .map { row -> mapRow(row) }
                .collectList()
                .awaitSingle()
        }

    suspend fun insert(task: TaskEntity): TaskEntity =
        withConnection { connection ->
            connection
                .createStatement("INSERT INTO tasks (title, description, priority, completed) VALUES ($1, $2, $3, $4) RETURNING id")
                .bind(0, task.title)
                .bind(1, task.description)
                .bind(2, task.priority.name)
                .bind(3, task.completed)
                .execute()
                .awaitFirst()
                .map { row, _ -> row.get("id", Long::class.java)!! }
                .awaitFirst()
                .let { id -> task.copy(id = id) }
        }

    suspend fun deleteById(id: Long): Boolean =
        withConnection { connection ->
            connection
                .createStatement("DELETE FROM tasks WHERE id = $1")
                .bind(0, id)
                .execute()
                .awaitFirst()
                .rowsUpdated
                .awaitSingle() > 0
        }

    private suspend fun <T> withConnection(block: suspend (Connection) -> T): T {
        val connection = connectionFactory.create().awaitFirst()
        return try {
            block(connection)
        } finally {
            connection.close().awaitFirst()
        }
    }

    private fun mapRow(row: Row) =
        TaskEntity(
            id = row.get("id", Long::class.java)!!,
            title = row.get("title", String::class.java)!!,
            description = row.get("description", String::class.java)!!,
            priority = TaskPriority.valueOf(row.get("priority", String::class.java)!!),
            completed = row.get("completed", Boolean::class.java)!!,
        )
}
