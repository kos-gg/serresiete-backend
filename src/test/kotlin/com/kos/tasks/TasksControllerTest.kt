package com.kos.tasks

import com.kos.activities.Activities
import com.kos.tasks.TasksTestHelper.task
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.mockito.Mockito.mock
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TasksControllerTest {

    private val taskService = mock(TasksService::class.java)

    private val tasksController = TasksController(taskService)

    @Test
    fun `i can get tasks`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val task = task(now)

            whenever(taskService.getTasks(TaskType.CACHE_GAME_VIEW_DATA_TASK))
                .thenReturn(listOf(task))

            assertEquals(
                listOf(task),
                tasksController.getTasks("owner", setOf(Activities.getTasks), TaskType.CACHE_GAME_VIEW_DATA_TASK)
                    .getOrNull()
            )
        }
    }

    @Test
    fun `i can get task by id`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val knownId = "1"
            val task = task(now).copy(id = knownId)

            whenever(taskService.getTask(knownId))
                .thenReturn(task)

            assertEquals(task, tasksController.getTask("owner", knownId, setOf(Activities.getTask)).getOrNull())
        }
    }

    @Test
    fun `i can run a task`() {
        runBlocking {
            whenever(taskService.runTask(eq(TaskType.CACHE_GAME_VIEW_DATA_TASK), eq(null)))
                .thenReturn("task-id")

            val result =
                tasksController.runTask("owner", TaskRequest(TaskType.CACHE_GAME_VIEW_DATA_TASK), setOf(Activities.runTask))

            assertEquals("task-id", result.getOrNull())
            verify(taskService).runTask(
                eq(TaskType.CACHE_GAME_VIEW_DATA_TASK),
                eq(null)
            )
        }
    }

    private val error = TaskError(mapOf("viewId" to "abc"), "view abc not found")

    private fun failedTask(now: OffsetDateTime, error: TaskError) =
        task(now).copy(taskStatus = TaskStatus(Status.ERROR), error = error)

    @Test
    fun `i can get tasks with their errors when i can get task errors`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val withArguments = failedTask(now, error)
            val withoutArguments = failedTask(now, TaskError(null, "viewId argument is required"))
            val successful = task(now)

            whenever(taskService.getTasks(null)).thenReturn(listOf(withArguments, withoutArguments, successful))

            assertEquals(
                listOf(withArguments, withoutArguments, successful),
                tasksController.getTasks("owner", setOf(Activities.getTasks, Activities.getTaskErrors), null)
                    .getOrNull()
            )
        }
    }

    @Test
    fun `i get tasks without their errors when i can not get task errors`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val failed = failedTask(now, error)
            val successful = task(now)

            whenever(taskService.getTasks(null)).thenReturn(listOf(failed, successful))

            assertEquals(
                listOf(failed.copy(error = null), successful),
                tasksController.getTasks("owner", setOf(Activities.getTasks), null).getOrNull()
            )
        }
    }

    @Test
    fun `i can get a task by id with its error when i can get task errors`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val withArguments = failedTask(now, error).copy(id = "1")
            val withoutArguments = failedTask(now, TaskError(null, "viewId argument is required")).copy(id = "2")

            whenever(taskService.getTask("1")).thenReturn(withArguments)
            whenever(taskService.getTask("2")).thenReturn(withoutArguments)

            val activities = setOf(Activities.getTask, Activities.getTaskErrors)
            assertEquals(withArguments, tasksController.getTask("owner", "1", activities).getOrNull())
            assertEquals(withoutArguments, tasksController.getTask("owner", "2", activities).getOrNull())
        }
    }

    @Test
    fun `i get a task by id without its error when i can not get task errors`() {
        runBlocking {
            val failed = failedTask(OffsetDateTime.now(), error).copy(id = "1")

            whenever(taskService.getTask("1")).thenReturn(failed)

            assertEquals(
                failed.copy(error = null),
                tasksController.getTask("owner", "1", setOf(Activities.getTask)).getOrNull()
            )
        }
    }

    @Test
    fun `task json includes the error only when the task has one`() {
        val json = Json { }
        val now = OffsetDateTime.parse("2026-11-29T10:00:00Z")
        val successful = task(now).copy(id = "1")

        assertEquals(
            """{"id":"1","type":"CACHE_WOW_DATA_TASK","taskStatus":{"status":"ERROR"},"inserted":"2026-11-29T10:00Z",""" +
                    """"error":{"arguments":{"viewId":"abc"},"detail":"view abc not found"}}""",
            json.encodeToString(failedTask(now, error).copy(id = "1"))
        )
        assertEquals(
            """{"id":"1","type":"CACHE_WOW_DATA_TASK","taskStatus":{"status":"ERROR"},"inserted":"2026-11-29T10:00Z",""" +
                    """"error":{"arguments":null,"detail":"viewId argument is required"}}""",
            json.encodeToString(failedTask(now, TaskError(null, "viewId argument is required")).copy(id = "1"))
        )
        assertEquals(
            """{"id":"1","type":"CACHE_WOW_DATA_TASK","taskStatus":{"status":"SUCCESSFUL"},"inserted":"2026-11-29T10:00Z"}""",
            json.encodeToString(successful)
        )
    }

    @Test
    fun `task json omits the error key when i can not get task errors`() {
        runBlocking {
            val json = Json { }
            val failed = failedTask(OffsetDateTime.now(), error).copy(id = "1")

            whenever(taskService.getTask("1")).thenReturn(failed)
            whenever(taskService.getTasks(null)).thenReturn(listOf(failed))

            val task = tasksController.getTask("owner", "1", setOf(Activities.getTask)).getOrNull()!!
            val tasks = tasksController.getTasks("owner", setOf(Activities.getTasks), null).getOrNull()!!

            assertFalse(json.encodeToString(task).contains("\"error\""))
            assertFalse(json.encodeToString(tasks).contains("\"error\""))
        }
    }
}
