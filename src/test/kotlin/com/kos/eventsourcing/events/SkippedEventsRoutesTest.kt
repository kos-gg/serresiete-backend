package com.kos.eventsourcing.events

import arrow.core.Either
import com.kos.common.error.NotEnoughPermissions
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

class SkippedEventsRoutesTest {

    private val skippedEventsController = mockk<SkippedEventsController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withSkippedEventsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ skippedEventsRouting(skippedEventsController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withSkippedEventsRoutes {
        val response = client.get("/api/skipped-events")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { skippedEventsController.getSkippedEvents(any(), any()) }
    }

    @Test
    fun `get skipped events returns the events from the controller`() = withSkippedEventsRoutes {
        coEvery { skippedEventsController.getSkippedEvents("user", activities) } returns Either.Right(emptyList())

        val response = client.get("/api/skipped-events") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("[]", response.bodyAsText())
    }

    @Test
    fun `get skipped events without permissions is forbidden`() = withSkippedEventsRoutes {
        coEvery { skippedEventsController.getSkippedEvents("user", activities) } returns
                Either.Left(NotEnoughPermissions("user"))

        val response = client.get("/api/skipped-events") { bearerAuth(token) }

        assertEquals(HttpStatusCode.Forbidden, response.status)
    }
}
