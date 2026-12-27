package com.kos.registrations

import arrow.core.Either
import com.kos.common.error.TooManyRegistrations
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import io.ktor.client.request.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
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
}
