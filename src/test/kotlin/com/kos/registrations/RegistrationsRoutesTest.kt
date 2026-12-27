package com.kos.registrations

import arrow.core.Either
import com.kos.common.error.TooManyRegistrations
import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.Operation
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class RegistrationsRoutesTest {
    private val registrationsController = mockk<RegistrationsController>()
    private val activities = setOf("an activity")

    private fun withRegistrationsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ registrationsRouting(registrationsController) }, test = test)

    private suspend fun ApplicationTestBuilder.request(email: String, token: String? = accessToken("service", activities)) =
        client.post("/api/registrations") {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody("""{"email":"$email"}""")
        }.status

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withRegistrationsRoutes {
        assertEquals(HttpStatusCode.Unauthorized, request("sanxei@kos.gg", token = null))
        coVerify(exactly = 0) { registrationsController.request(any(), any(), any()) }
    }

    @Test
    fun `the email reaches the controller trimmed and in lowercase`() = withRegistrationsRoutes {
        coEvery {
            registrationsController.request("service", activities, RegistrationRequest("sanxei@kos.gg"))
        } returns Either.Right(Unit)

        assertEquals(HttpStatusCode.Accepted, request(" SanXei@Kos.gg "))
    }

    @Test
    fun `reaching the limit of registrations is answered as unavailable`() = withRegistrationsRoutes {
        coEvery { registrationsController.request(any(), any(), any()) } returns Either.Left(TooManyRegistrations)

        assertEquals(HttpStatusCode.ServiceUnavailable, request("sanxei@kos.gg"))
    }

    private val requestedAt = OffsetDateTime.parse("2026-12-27T10:00:00Z")
    private val expiresAt = OffsetDateTime.parse("2027-01-03T10:00:00Z")

    private suspend fun ApplicationTestBuilder.review(action: String) = client.post("/api/registrations/$action") {
        bearerAuth(accessToken("admin", activities))
        contentType(ContentType.Application.Json)
        setBody("""{"ids":["1","2"]}""")
    }

    @Test
    fun `registrations are returned with when their link expires`() = withRegistrationsRoutes {
        coEvery { registrationsController.getRegistrations("admin", activities) } returns Either.Right(
            listOf(
                RegistrationResponse("1", "sanxei@kos.gg", requestedAt, null),
                RegistrationResponse("2", "eric@kos.gg", requestedAt, expiresAt)
            )
        )

        val response = client.get("/api/registrations") { bearerAuth(accessToken("admin", activities)) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """[{"id":"1","email":"sanxei@kos.gg","requestedAt":"2026-12-27T10:00Z","linkExpiresAt":null},""" +
                    """{"id":"2","email":"eric@kos.gg","requestedAt":"2026-12-27T10:00Z","linkExpiresAt":"2027-01-03T10:00Z"}]""",
            response.bodyAsText()
        )
    }

    @Test
    fun `several registrations can be approved at once`() = withRegistrationsRoutes {
        coEvery {
            registrationsController.approve("admin", activities, RegistrationsReviewRequest(setOf("1", "2")))
        } returns Either.Right(listOf(Operation("op", EventType.REGISTRATION_APPROVED)))

        val response = review("approvals")

        assertEquals(HttpStatusCode.Accepted, response.status)
        assertEquals("""[{"id":"op","type":"REGISTRATION_APPROVED"}]""", response.bodyAsText())
    }

    @Test
    fun `several registrations can be rejected at once`() = withRegistrationsRoutes {
        coEvery {
            registrationsController.reject("admin", activities, RegistrationsReviewRequest(setOf("1", "2")))
        } returns Either.Right(Unit)

        assertEquals(HttpStatusCode.NoContent, review("rejections").status)
    }

    @Test
    fun `reviewing registrations doesn't count towards the limit of requesting them`() = withRegistrationsRoutes {
        coEvery { registrationsController.reject(any(), any(), any()) } returns Either.Right(Unit)

        repeat(10) { assertEquals(HttpStatusCode.NoContent, review("rejections").status) }
    }

    @Test
    fun `completing a registration passes the user name in lowercase and the rest as it is`() = withRegistrationsRoutes {
        coEvery {
            registrationsController.complete(
                "service", activities, RegistrationCompletionRequest("ToKen", "sanxei", "PassWord1")
            )
        } returns Either.Right(Unit)

        val response = client.post("/api/registrations/completion") {
            bearerAuth(accessToken("service", activities))
            contentType(ContentType.Application.Json)
            setBody("""{"token":"ToKen","userName":"SanXei","password":"PassWord1"}""")
        }

        assertEquals(HttpStatusCode.Created, response.status)
    }
}
