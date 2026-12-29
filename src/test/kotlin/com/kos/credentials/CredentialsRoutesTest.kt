package com.kos.credentials

import arrow.core.Either
import com.kos.common.error.PasswordResetLinkNotValid
import com.kos.passwordresets.PasswordResetCompletionRequest
import com.kos.passwordresets.PasswordResetRequest
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import com.kos.roles.Role
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CredentialsRoutesTest {

    private val credentialsController = mockk<CredentialsController>()
    private val activities = setOf("an activity")
    private val token = accessToken("user", activities)

    private fun withCredentialsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ credentialsRouting(credentialsController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withCredentialsRoutes {
        val response = client.get("/api/credentials")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { credentialsController.getCredentials(any(), any()) }
    }

    @Test
    fun `create credential passes the body to the controller`() = withCredentialsRoutes {
        val request = CreateCredentialRequest("new-user", "password", setOf(Role.USER))
        coEvery { credentialsController.createCredential("user", activities, request) } returns Either.Right(Unit)

        val response = client.post("/api/credentials") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"userName":"new-user","password":"password","roles":["USER"]}""")
        }

        assertEquals(HttpStatusCode.Created, response.status)
    }

    @Test
    fun `user names reach the controller in lowercase`() = withCredentialsRoutes {
        val request = CreateCredentialRequest("sanxei", "password", setOf(Role.USER))
        coEvery { credentialsController.createCredential("user", activities, request) } returns Either.Right(Unit)
        coEvery { credentialsController.getCredential("user", activities, "sanxei") } returns
                Either.Right(CredentialsWithRoles("sanxei", listOf(Role.USER)))

        val created = client.post("/api/credentials") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"userName":"SanXei","password":"password","roles":["USER"]}""")
        }
        val found = client.get("/api/credentials/SanXei") { bearerAuth(token) }

        assertEquals(HttpStatusCode.Created, created.status)
        assertEquals(HttpStatusCode.OK, found.status)
    }

    @Test
    fun `get credentials returns the credentials from the controller`() = withCredentialsRoutes {
        coEvery { credentialsController.getCredentials("user", activities) } returns
                Either.Right(listOf(CredentialsWithRoles("other", listOf(Role.ADMIN))))

        val response = client.get("/api/credentials") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""[{"userName":"other","roles":["ADMIN"]}]""", response.bodyAsText())
    }

    @Test
    fun `get credential passes the user from the path`() = withCredentialsRoutes {
        coEvery { credentialsController.getCredential("user", activities, "other") } returns
                Either.Right(CredentialsWithRoles("other", listOf(Role.USER)))

        val response = client.get("/api/credentials/other") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"userName":"other","roles":["USER"]}""", response.bodyAsText())
    }

    @Test
    fun `edit credential passes the user and the body to the controller`() = withCredentialsRoutes {
        val request = EditCredentialRequest("new-password", setOf(Role.ADMIN))
        coEvery { credentialsController.editCredential("user", activities, "other", request) } returns Either.Right(Unit)

        val response = client.put("/api/credentials/other") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"password":"new-password","roles":["ADMIN"]}""")
        }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `patch credential passes the user and the body to the controller`() = withCredentialsRoutes {
        val request = PatchCredentialRequest(roles = setOf(Role.USER))
        coEvery { credentialsController.patchCredential("user", activities, "other", request) } returns Either.Right(Unit)

        val response = client.patch("/api/credentials/other") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"roles":["USER"]}""")
        }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `delete credential passes the user from the path`() = withCredentialsRoutes {
        coEvery { credentialsController.deleteCredential("user", activities, "other") } returns Either.Right(Unit)

        val response = client.delete("/api/credentials/other") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `create credential token answers created with the token`() = withCredentialsRoutes {
        coEvery { credentialsController.createCredentialToken("user", activities, "service") } returns
                Either.Right(CredentialToken("a-token"))

        val response = client.post("/api/credentials/service/tokens") { bearerAuth(token) }

        assertEquals(HttpStatusCode.Created, response.status)
        assertEquals("""{"token":"a-token"}""", response.bodyAsText())
    }

    @Test
    fun `the email of a password reset reaches the controller trimmed and in lowercase, and the answer says nothing`() =
        withCredentialsRoutes {
            coEvery {
                credentialsController.requestPasswordReset("user", activities, PasswordResetRequest("sanxei@kos.gg"))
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
    fun `a user can still be called password-reset`() = withCredentialsRoutes {
        coEvery { credentialsController.deleteCredential("user", activities, "password-reset") } returns Either.Right(Unit)

        val response = client.delete("/api/credentials/password-reset") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    private suspend fun ApplicationTestBuilder.completePasswordReset() =
        client.post("/api/credentials/password-reset/completion") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"token":"ToKen","password":"PassWord1"}""")
        }

    @Test
    fun `completing a password reset passes the token and the password as they are`() = withCredentialsRoutes {
        coEvery {
            credentialsController.completePasswordReset(
                "user", activities, PasswordResetCompletionRequest("ToKen", "PassWord1")
            )
        } returns Either.Right(Unit)

        assertEquals(HttpStatusCode.NoContent, completePasswordReset().status)
    }

    @Test
    fun `a link that isn't valid is answered as not found`() = withCredentialsRoutes {
        coEvery {
            credentialsController.completePasswordReset(any(), any(), any())
        } returns Either.Left(PasswordResetLinkNotValid)

        val response = completePasswordReset()

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue("PASSWORD_RESET_LINK_NOT_VALID" in response.bodyAsText())
    }
}
