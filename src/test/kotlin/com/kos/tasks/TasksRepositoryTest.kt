package com.kos.tasks

import com.kos.tasks.TasksTestHelper.allTasks
import com.kos.tasks.TasksTestHelper.task
import com.kos.tasks.TasksTestHelper.taskWithType
import com.kos.tasks.repository.TasksDatabaseRepository
import com.kos.tasks.repository.TasksInMemoryRepository
import com.kos.tasks.repository.TasksRepository
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.test.Test
import kotlin.test.assertEquals

abstract class TasksRepositoryTest {
    // Postgres keeps microseconds and returns timestamps in UTC.
    private fun now(): OffsetDateTime = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS)

    abstract val repository: TasksRepository

    @Test
    fun `given an empty repository I can insert a task`() {
        runBlocking {
            val now = now()
            val task = task(now)
            repository.insertTask(task)
            assertEquals(listOf(task), repository.state())
        }
    }

    @Test
    fun `a failed task keeps its internal error`() {
        runBlocking {
            val now = now()
            val task = task(now)
            repository.insertTask(task)

            val failed = task.copy(
                taskStatus = TaskStatus(Status.ERROR),
                error = TaskError(mapOf("viewId" to "1"), "java.lang.IllegalStateException: boom\n\tat ...")
            )
            repository.updateTask(failed)

            assertEquals(failed, repository.getTask(task.id))
        }
    }

    @Test
    fun `given a repository with tasks I can retrieve the latest inserted`() {
        runBlocking {
            val now = now()
            val plusMinutes = now.plusMinutes(30)
            val expected = task(plusMinutes)
            val repositoryWithState = repository.withState(listOf(task(now), expected))
            val task = repositoryWithState.getLastExecution(taskType = TaskType.CACHE_WOW_DATA_TASK)
            assertEquals(expected, task)
        }
    }

    @Test
    fun `given a repository with tasks I can delete the old ones`() {
        runBlocking {
            val now = now()
            val oldTask = task(now.minusDays(8))
            val recentlyInsertedTask = task(now)
            val repositoryWithState = repository.withState(listOf(recentlyInsertedTask, oldTask))
            val deletedTasks = repositoryWithState.deleteOldTasks(7)
            assertEquals(1, deletedTasks)
            assertEquals(repositoryWithState.state(), listOf(recentlyInsertedTask))
        }
    }

    @Test
    fun `given a repository with tasks I can retrieve them`() {
        runBlocking {
            val expectedTasks = listOf(task(now()))
            val repositoryWithState = repository.withState(expectedTasks)

            assertEquals(expectedTasks, repositoryWithState.getTasks(allTasks).second)
        }
    }

    @Test
    fun `given a repository with tasks I can retrieve them by task type`() {
        runBlocking {
            val now = now()
            val filteredTask = taskWithType(now, TaskType.TOKEN_CLEANUP_TASK)
            val expectedTasks = listOf(filteredTask)
            val actualTasks = listOf(task(now), filteredTask)

            val repositoryWithState = repository.withState(actualTasks)

            assertEquals(expectedTasks, repositoryWithState.getTasks(allTasks.copy(type = TaskType.TOKEN_CLEANUP_TASK)).second)
        }
    }

    private fun taskWithStatus(inserted: OffsetDateTime, status: Status, type: TaskType = TaskType.CACHE_WOW_DATA_TASK) =
        taskWithType(inserted, type).copy(taskStatus = TaskStatus(status))

    @Test
    fun `given a repository with tasks I can retrieve them by status`() {
        runBlocking {
            val now = now()
            val failed = taskWithStatus(now, Status.ERROR)
            val repositoryWithState =
                repository.withState(listOf(taskWithStatus(now, Status.SUCCESSFUL), failed, taskWithStatus(now, Status.PENDING)))

            assertEquals(listOf(failed), repositoryWithState.getTasks(allTasks.copy(statuses = setOf(Status.ERROR))).second)
        }
    }

    @Test
    fun `given a repository with tasks I can retrieve those matching any of several statuses`() {
        runBlocking {
            val now = now()
            val failed = taskWithStatus(now, Status.ERROR)
            val warned = taskWithType(now.minusMinutes(1), TaskType.CACHE_WOW_DATA_TASK)
                .copy(taskStatus = TaskStatus(Status.WARNING, now.plusHours(1)))
            val repositoryWithState =
                repository.withState(listOf(taskWithStatus(now, Status.SUCCESSFUL), warned, failed, taskWithStatus(now, Status.PENDING)))

            assertEquals(
                listOf(failed, warned),
                repositoryWithState.getTasks(allTasks.copy(statuses = setOf(Status.ERROR, Status.WARNING))).second
            )
        }
    }

    @Test
    fun `given a repository with tasks I can retrieve them by type and status`() {
        runBlocking {
            val now = now()
            val expected = taskWithStatus(now, Status.ERROR, TaskType.TOKEN_CLEANUP_TASK)
            val repositoryWithState = repository.withState(
                listOf(
                    expected,
                    taskWithStatus(now, Status.ERROR),
                    taskWithStatus(now, Status.SUCCESSFUL, TaskType.TOKEN_CLEANUP_TASK)
                )
            )

            assertEquals(
                listOf(expected),
                repositoryWithState.getTasks(
                    allTasks.copy(type = TaskType.TOKEN_CLEANUP_TASK, statuses = setOf(Status.ERROR))
                ).second
            )
        }
    }

    @Test
    fun `tasks are retrieved newest first and by id when inserted at the same time`() {
        runBlocking {
            val now = now()
            val oldest = task(now.minusMinutes(5)).copy(id = "a")
            val newestB = task(now).copy(id = "b")
            val newestA = task(now).copy(id = "a2")
            val repositoryWithState = repository.withState(listOf(oldest, newestB, newestA))

            assertEquals(listOf(newestA, newestB, oldest), repositoryWithState.getTasks(allTasks).second)
        }
    }

    @Test
    fun `tasks are paged with page and limit`() {
        runBlocking {
            val now = now()
            val tasks = (0 until 5).map { task(now.minusMinutes(it.toLong())) }
            val repositoryWithState = repository.withState(tasks.shuffled())

            assertEquals(tasks.take(2), repositoryWithState.getTasks(allTasks.copy(limit = 2)).second)
            assertEquals(tasks.subList(2, 4), repositoryWithState.getTasks(allTasks.copy(page = 2, limit = 2)).second)
            assertEquals(tasks.subList(4, 5), repositoryWithState.getTasks(allTasks.copy(page = 3, limit = 2)).second)
            assertEquals(emptyList(), repositoryWithState.getTasks(allTasks.copy(page = 4, limit = 2)).second)
        }
    }

    @Test
    fun `total count is the number of filtered tasks ignoring pagination and only with metadata`() {
        runBlocking {
            val now = now()
            val failed = (0 until 3).map { taskWithStatus(now.minusMinutes(it.toLong()), Status.ERROR) }
            val repositoryWithState = repository.withState(failed + taskWithStatus(now, Status.SUCCESSFUL))
            val failedQuery = allTasks.copy(statuses = setOf(Status.ERROR), limit = 1)

            assertEquals(
                Pair(3, failed.take(1)),
                repositoryWithState.getTasks(failedQuery.copy(includeMetadata = true))
            )
            assertEquals(null, repositoryWithState.getTasks(failedQuery).first)
        }
    }

    @Test
    fun `given a repository with tasks I can retrieve them by id`() {
        runBlocking {
            val now = now()
            val knownId = "1"
            val task = task(now).copy(id = knownId)
            val repositoryWithState = repository.withState(listOf(task))
            assertEquals(task, repositoryWithState.getTask(knownId))
        }
    }
}

class TasksInMemoryRepositoryTest : TasksRepositoryTest() {
    override val repository = TasksInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TasksDatabaseRepositoryTest : TasksRepositoryTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = TasksDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }
}
