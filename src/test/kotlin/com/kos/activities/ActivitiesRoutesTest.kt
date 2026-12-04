package com.kos.activities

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

class ActivitiesRoutesTest {

    private val activitiesController = mockk<ActivitiesController>()
    private val activities = setOf("an activity")

    private fun withActivitiesRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ activitiesRouting(activitiesController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withActivitiesRoutes {
        val response = client.get("/api/activities")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { activitiesController.getActivities(any(), any()) }
    }

    @Test
    fun `get activities returns the activities from the controller`() = withActivitiesRoutes {
        coEvery { activitiesController.getActivities("user", activities) } returns Either.Right(setOf("a", "b"))

        val response = client.get("/api/activities") { bearerAuth(accessToken("user", activities)) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""["a","b"]""", response.bodyAsText())
    }
}
