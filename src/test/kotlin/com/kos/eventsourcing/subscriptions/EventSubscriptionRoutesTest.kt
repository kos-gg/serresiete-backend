package com.kos.eventsourcing.subscriptions

import arrow.core.Either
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

class EventSubscriptionRoutesTest {

    private val eventSubscriptionController = mockk<EventSubscriptionController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withSubscriptionsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ subscriptionsRouting(eventSubscriptionController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withSubscriptionsRoutes {
        val response = client.get("/api/subscriptions")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { eventSubscriptionController.getEventSubscriptions(any(), any()) }
    }

    @Test
    fun `get subscriptions returns the subscriptions from the controller`() = withSubscriptionsRoutes {
        coEvery { eventSubscriptionController.getEventSubscriptions("user", activities) } returns Either.Right(emptyMap())

        val response = client.get("/api/subscriptions") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("{}", response.bodyAsText())
    }

    @Test
    fun `retry passes the subscription name from the path`() = withSubscriptionsRoutes {
        coEvery { eventSubscriptionController.retry("user", activities, "views") } returns Either.Right(Unit)

        val response = client.post("/api/subscriptions/views/retry") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `skip passes the subscription name and the event version`() = withSubscriptionsRoutes {
        coEvery { eventSubscriptionController.skip("user", activities, "views", SkipEventRequest(5)) } returns
                Either.Right(Unit)

        val response = client.post("/api/subscriptions/views/skip") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"version":5}""")
        }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `skip without a version is a bad request and never reaches the controller`() = withSubscriptionsRoutes {
        val response = client.post("/api/subscriptions/views/skip") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("{}")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { eventSubscriptionController.skip(any(), any(), any(), any()) }
    }
}
