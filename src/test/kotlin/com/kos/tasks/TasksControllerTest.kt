package com.kos.tasks

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.NotEnoughPermissions
import com.kos.common.error.toProblem
import com.kos.tasks.TasksTestHelper.allTasks
import com.kos.tasks.TasksTestHelper.task
import com.kos.views.ViewsService
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.mockito.Mockito.mock
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoInteractions
import org.mockito.kotlin.whenever
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TasksControllerTest {

    private val taskService = mock(TasksService::class.java)

    private val viewsService = mock(ViewsService::class.java)

    private val tasksController = TasksController(taskService, viewsService)

    @Test
    fun `i can get tasks`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val task = task(now)

            val query = allTasks.copy(type = TaskType.CACHE_GAME_VIEW_DATA_TASK, includeMetadata = true)

            whenever(taskService.getTasks(query))
                .thenReturn(GetTasksResponse(TasksMetadata(1), listOf(task)))

            assertEquals(
                GetTasksResponse(TasksMetadata(1), listOf(task)),
                tasksController.getTasks("owner", setOf(Activities.getTasks), query).getOrNull()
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

    private val syncRequest = TaskRequest(TaskType.CACHE_GAME_VIEW_DATA_TASK, mapOf("viewId" to basicSimpleWowView.id))

    @Test
    fun `i can sync a view i own`() {
        runBlocking {
            whenever(viewsService.getSimple(basicSimpleWowView.id)).thenReturn(basicSimpleWowView)
            whenever(taskService.runTask(syncRequest.type, syncRequest.arguments)).thenReturn("task-id")

            assertEquals(
                Either.Right("task-id"),
                tasksController.runTask("owner", syncRequest, setOf(Activities.syncOwnView))
            )
        }
    }

    @Test
    fun `i can not sync a view i do not own`() {
        runBlocking {
            whenever(viewsService.getSimple(basicSimpleWowView.id)).thenReturn(basicSimpleWowView)

            assertCanNotRun("someone else", syncRequest, setOf(Activities.syncOwnView))
        }
    }

    @Test
    fun `i can not sync a view i own without permission`() {
        runBlocking {
            whenever(viewsService.getSimple(basicSimpleWowView.id)).thenReturn(basicSimpleWowView)

            assertCanNotRun("owner", syncRequest, emptySet())
        }
    }

    @Test
    fun `i can not sync a view that does not exist or is not given`() {
        runBlocking {
            assertCanNotRun("owner", syncRequest, setOf(Activities.syncOwnView))
            assertCanNotRun("owner", syncRequest.copy(arguments = null), setOf(Activities.syncOwnView))
        }
    }

    @Test
    fun `i can not run any other task when i can only sync my own views`() {
        runBlocking {
            whenever(viewsService.getSimple(basicSimpleWowView.id)).thenReturn(basicSimpleWowView)

            (TaskType.entries - TaskType.CACHE_GAME_VIEW_DATA_TASK).forEach {
                assertCanNotRun("owner", syncRequest.copy(type = it), setOf(Activities.syncOwnView))
            }
        }
    }

    private suspend fun assertCanNotRun(client: String, request: TaskRequest, activities: Set<Activity>) {
        assertEquals(
            Either.Left(NotEnoughPermissions(client)),
            tasksController.runTask(client, request, activities)
        )
        verifyNoInteractions(taskService)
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

            whenever(taskService.getTasks(allTasks))
                .thenReturn(GetTasksResponse(null, listOf(withArguments, withoutArguments, successful)))

            assertEquals(
                listOf(withArguments, withoutArguments, successful),
                tasksController.getTasks("owner", setOf(Activities.getTasks, Activities.getTaskErrors), allTasks)
                    .getOrNull()?.records
            )
        }
    }

    @Test
    fun `i get tasks without their errors when i can not get task errors`() {
        runBlocking {
            val now = OffsetDateTime.now()
            val failed = failedTask(now, error)
            val successful = task(now)

            whenever(taskService.getTasks(allTasks)).thenReturn(GetTasksResponse(null, listOf(failed, successful)))

            assertEquals(
                listOf(failed.copy(error = null), successful),
                tasksController.getTasks("owner", setOf(Activities.getTasks), allTasks).getOrNull()?.records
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
        val json = Json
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
            val json = Json
            val failed = failedTask(OffsetDateTime.now(), error).copy(id = "1")

            whenever(taskService.getTask("1")).thenReturn(failed)
            whenever(taskService.getTasks(allTasks)).thenReturn(GetTasksResponse(null, listOf(failed)))

            val task = tasksController.getTask("owner", "1", setOf(Activities.getTask)).getOrNull()!!
            val tasks = tasksController.getTasks("owner", setOf(Activities.getTasks), allTasks).getOrNull()!!

            assertFalse(json.encodeToString(task).contains("\"error\""))
            assertFalse(json.encodeToString(tasks).contains("\"error\""))
        }
    }

    @Test
    fun `tasks query params are parsed`() {
        val result = parametersToTasksQuery(
            parametersOf(
                "type" to listOf("cacheWowDataTask"),
                "status" to listOf("error,warning,error"),
                "page" to listOf("2"),
                "limit" to listOf("10"),
                "include" to listOf("metadata")
            )
        )

        assertEquals(
            Either.Right(GetTasksQuery(TaskType.CACHE_WOW_DATA_TASK, setOf(Status.ERROR, Status.WARNING), 2, 10, true)),
            result
        )
    }

    @Test
    fun `tasks without query params returns every task without metadata`() {
        assertEquals(Either.Right(allTasks), parametersToTasksQuery(parametersOf()))
    }

    @Test
    fun `tasks with an unknown status is an invalid query param`() {
        val problem = parametersToTasksQuery(parametersOf("status" to listOf("error,failed"))).leftOrNull()?.toProblem()

        assertEquals(HttpStatusCode.BadRequest.value, problem?.status)
        assertEquals("INVALID_QUERY_PARAMETER", problem?.code)
        assertEquals(
            "invalid query param[status]: error,failed\nallowed values: [pending, successful, error, warning]",
            problem?.detail
        )
    }

    @Test
    fun `tasks with an empty status is an invalid query param`() {
        assertEquals(
            "invalid query param[status]: error,\nallowed values: [pending, successful, error, warning]",
            parametersToTasksQuery(parametersOf("status" to listOf("error,"))).leftOrNull()?.message
        )
        assertEquals(
            "invalid query param[status]: \nallowed values: [pending, successful, error, warning]",
            parametersToTasksQuery(parametersOf("status" to listOf(""))).leftOrNull()?.message
        )
    }

    @Test
    fun `tasks with an unknown type is an invalid query param`() {
        assertTrue(
            parametersToTasksQuery(parametersOf("type" to listOf("unknown"))).leftOrNull()?.message
                ?.startsWith("invalid query param[type]: unknown\nallowed values: [cacheWowDataTask") == true
        )
    }

    @Test
    fun `tasks with a non positive page or limit is an invalid query param`() {
        assertEquals(
            "invalid query param[page]: 0\nallowed values: [a positive integer]",
            parametersToTasksQuery(parametersOf("page" to listOf("0"))).leftOrNull()?.message
        )
        assertEquals(
            "invalid query param[limit]: abc\nallowed values: [a positive integer]",
            parametersToTasksQuery(parametersOf("limit" to listOf("abc"))).leftOrNull()?.message
        )
    }

    @Test
    fun `listed tasks are serialized as the api expects`() {
        val successful = task(OffsetDateTime.parse("2026-11-29T10:00:00Z")).copy(id = "1")
        val taskJson =
            """{"id":"1","type":"CACHE_WOW_DATA_TASK","taskStatus":{"status":"SUCCESSFUL"},"inserted":"2026-11-29T10:00Z"}"""

        assertEquals("""{"records":[$taskJson]}""", Json.encodeToString(GetTasksResponse(records = listOf(successful))))
        assertEquals(
            """{"metadata":{"totalCount":3},"records":[$taskJson]}""",
            Json.encodeToString(GetTasksResponse(TasksMetadata(3), listOf(successful)))
        )
    }
}
