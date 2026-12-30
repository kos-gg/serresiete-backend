package com.kos.passwords

import arrow.core.Either
import com.kos.common.error.PasswordResetLinkNotValid
import com.kos.common.error.WrongPassword
import com.kos.credentials.CredentialsController
import com.kos.credentials.credentialsRouting
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PasswordsRoutesTest {
    private val passwordsController = mockk<PasswordsController>()
    private val credentialsController = mockk<CredentialsController>()
    private val activities = setOf("an activity")
    private val token = accessToken("service", activities)

    private fun withPasswordsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) = routeTest({
        credentialsRouting(credentialsController)
        passwordsRouting(passwordsController)
    }, test = test)

    private suspend fun ApplicationTestBuilder.complete() = client.post("/api/credentials/password-reset/completion") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody("""{"token":"ToKen","password":"PassWord1"}""")
    }

    @Test
    fun `the email reaches the controller trimmed and in lowercase, and the answer says nothing`() =
        withPasswordsRoutes {
            coEvery {
                passwordsController.requestReset("service", activities, PasswordResetRequest("sanxei@kos.gg"))
            } returns Either.Right(Unit)

            val response = client.post("/api/credentials/password-reset") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody("""{"email":" SanXei@Kos.gg "}""")
            }

            assertEquals(HttpStatusCode.Accepted, response.status)
            assertEquals("", response.bodyAsText())
        }

    @Test
    fun `a user can still be called password-reset`() = withPasswordsRoutes {
        coEvery {
            credentialsController.deleteCredential("service", activities, "password-reset")
        } returns Either.Right(Unit)

        val response = client.delete("/api/credentials/password-reset") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `completing a reset passes the token and the password as they are`() = withPasswordsRoutes {
        coEvery {
            passwordsController.completeReset(
                "service", activities, PasswordResetCompletionRequest("ToKen", "PassWord1")
            )
        } returns Either.Right(Unit)

        assertEquals(HttpStatusCode.NoContent, complete().status)
    }

    @Test
    fun `a link that isn't valid is answered as not found`() = withPasswordsRoutes {
        coEvery { passwordsController.completeReset(any(), any(), any()) } returns Either.Left(PasswordResetLinkNotValid)

        val response = complete()

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue("PASSWORD_RESET_LINK_NOT_VALID" in response.bodyAsText())
    }

    @Test
    fun `change password passes the user of the token and the body to the controller`() = withPasswordsRoutes {
        val request = PasswordChangeRequest("password1", "new-password1")
        coEvery { passwordsController.changePassword("service", activities, request) } returns Either.Right(Unit)

        val response = client.post("/api/credentials/password-change") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"currentPassword":"password1","newPassword":"new-password1"}""")
        }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `a wrong current password is a bad request, as the frontend renews the session on a 401`() =
        withPasswordsRoutes {
            coEvery { passwordsController.changePassword(any(), any(), any()) } returns Either.Left(WrongPassword)

            val response = client.post("/api/credentials/password-change") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody("""{"currentPassword":"wrong","newPassword":"new-password1"}""")
            }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            assertEquals(
                """{"status":400,"code":"WRONG_PASSWORD","title":"Wrong password"}""",
                response.bodyAsText()
            )
        }
}
