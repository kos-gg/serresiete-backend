package com.kos.operations

import arrow.core.Either
import com.kos.common.error.NotFound
import com.kos.eventsourcing.events.GetOperationsQuery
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

class OperationsRoutesTest {

    private val operationsController = mockk<OperationsController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withOperationsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ operationsRouting(operationsController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withOperationsRoutes {
        val response = client.get("/api/operations")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { operationsController.getOperations(any(), any(), any()) }
    }

    @Test
    fun `get operations passes the query params to the controller`() = withOperationsRoutes {
        val expectedQuery = GetOperationsQuery("owner", "/views", "op-1", page = 3, limit = 5, includeMetadata = false)
        coEvery { operationsController.getOperations("user", activities, expectedQuery) } returns
                Either.Right(GetOperationsResponse(records = emptyList()))

        val response = client.get("/api/operations?owner=owner&aggregateRoot=/views&operationId=op-1&page=3&limit=5") {
            bearerAuth(token)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"records":[]}""", response.bodyAsText())
    }

    @Test
    fun `get operations with an invalid limit is a bad request and never reaches the controller`() = withOperationsRoutes {
        val response = client.get("/api/operations?limit=-1") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { operationsController.getOperations(any(), any(), any()) }
    }

    @Test
    fun `get operation status answers the controller error as a problem`() = withOperationsRoutes {
        coEvery { operationsController.getOperationStatus("user", "op-1", activities) } returns
                Either.Left(NotFound("op-1"))

        val response = client.get("/api/operations/op-1") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NotFound, response.status)
    }

    @Test
    fun `get operation events returns the events from the controller`() = withOperationsRoutes {
        coEvery { operationsController.getOperationEvents("user", "op-1", activities) } returns Either.Right(emptyList())

        val response = client.get("/api/operations/op-1/events") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("[]", response.bodyAsText())
    }
}
