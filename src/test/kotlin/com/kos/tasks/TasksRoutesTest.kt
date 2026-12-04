package com.kos.tasks

import arrow.core.Either
import com.kos.common.error.NotFound
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

class TasksRoutesTest {

    private val tasksController = mockk<TasksController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withTasksRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ tasksRouting(tasksController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withTasksRoutes {
        val response = client.get("/api/tasks")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { tasksController.getTasks(any(), any(), any()) }
    }

    @Test
    fun `run task answers created with the location of the new task`() = withTasksRoutes {
        val request = TaskRequest(TaskType.CACHE_WOW_DATA_TASK, mapOf("key" to "value"))
        coEvery { tasksController.runTask("user", request, activities) } returns Either.Right("task-1")

        val response = client.post("/api/tasks") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"type":"CACHE_WOW_DATA_TASK","arguments":{"key":"value"}}""")
        }

        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals("/tasks/task-1", response.headers[HttpHeaders.Location])
        assertEquals("""{"id":"task-1"}""", response.bodyAsText())
    }

    @Test
    fun `get tasks passes the query params to the controller`() = withTasksRoutes {
        val expectedQuery = GetTasksQuery(
            TaskType.CACHE_WOW_DATA_TASK,
            setOf(Status.PENDING, Status.ERROR),
            page = 2,
            limit = 10,
            includeMetadata = true
        )
        coEvery { tasksController.getTasks("user", activities, expectedQuery) } returns
                Either.Right(GetTasksResponse(records = emptyList()))

        val response = client.get("/api/tasks?type=cacheWowDataTask&status=pending,error&page=2&limit=10&include=metadata") {
            bearerAuth(token)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"records":[]}""", response.bodyAsText())
    }

    @Test
    fun `get tasks with an unknown status is a bad request and never reaches the controller`() = withTasksRoutes {
        val response = client.get("/api/tasks?status=pending,sleeping") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { tasksController.getTasks(any(), any(), any()) }
    }

    @Test
    fun `get tasks with an unknown type is a bad request`() = withTasksRoutes {
        val response = client.get("/api/tasks?type=nap") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { tasksController.getTasks(any(), any(), any()) }
    }

    @Test
    fun `get task answers the controller error as a problem`() = withTasksRoutes {
        coEvery { tasksController.getTask("user", "task-1", activities) } returns Either.Left(NotFound("task-1"))

        val response = client.get("/api/tasks/task-1") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NotFound, response.status)
    }
}
