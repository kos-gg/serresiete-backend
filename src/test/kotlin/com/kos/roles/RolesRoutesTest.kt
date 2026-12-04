package com.kos.roles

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

class RolesRoutesTest {

    private val rolesController = mockk<RolesController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withRolesRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ rolesRouting(rolesController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withRolesRoutes {
        val response = client.get("/api/roles")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { rolesController.getRoles(any(), any()) }
    }

    @Test
    fun `get roles returns the roles from the controller`() = withRolesRoutes {
        coEvery { rolesController.getRoles("user", activities) } returns Either.Right(listOf(Role.ADMIN, Role.USER))

        val response = client.get("/api/roles") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""["ADMIN","USER"]""", response.bodyAsText())
    }

    @Test
    fun `get role parses the role from the path`() = withRolesRoutes {
        coEvery { rolesController.getRole("user", activities, Role.SERVICE) } returns
                Either.Right(Role.SERVICE to setOf("an activity"))

        val response = client.get("/api/roles/service") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `set activities passes the role and the body to the controller`() = withRolesRoutes {
        coEvery {
            rolesController.setActivities("user", activities, Role.USER, ActivitiesRequest(setOf("a", "b")))
        } returns Either.Right(Unit)

        val response = client.put("/api/roles/user") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"activities":["a","b"]}""")
        }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `get an unknown role is not found and never reaches the controller`() = withRolesRoutes {
        val response = client.get("/api/roles/wizard") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NotFound, response.status)
        coVerify(exactly = 0) { rolesController.getRole(any(), any(), any()) }
    }

    @Test
    fun `set activities of an unknown role is not found and never reaches the controller`() = withRolesRoutes {
        val response = client.put("/api/roles/wizard") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"activities":["a"]}""")
        }

        assertEquals(HttpStatusCode.NotFound, response.status)
        coVerify(exactly = 0) { rolesController.setActivities(any(), any(), any(), any()) }
    }
}
