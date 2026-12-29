package com.kos.credentials

import arrow.core.Either
import com.kos.common.error.WrongPassword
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
                Either.Right(CredentialDetails("sanxei", listOf(Role.USER), null))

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
                Either.Right(CredentialDetails("other", listOf(Role.USER), "other@kos.gg"))

        val response = client.get("/api/credentials/other") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"userName":"other","roles":["USER"],"email":"other@kos.gg"}""", response.bodyAsText())
    }

    @Test
    fun `get credential answers a null email for the accounts without one`() = withCredentialsRoutes {
        coEvery { credentialsController.getCredential("user", activities, "other") } returns
                Either.Right(CredentialDetails("other", listOf(Role.USER), null))

        val response = client.get("/api/credentials/other") { bearerAuth(token) }

        assertEquals("""{"userName":"other","roles":["USER"],"email":null}""", response.bodyAsText())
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
    fun `change password passes the user of the token and the body to the controller`() = withCredentialsRoutes {
        val request = PasswordChangeRequest("password1", "new-password1")
        coEvery { credentialsController.changePassword("user", activities, request) } returns Either.Right(Unit)

        val response = client.post("/api/credentials/password-change") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"currentPassword":"password1","newPassword":"new-password1"}""")
        }

        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `a wrong current password is a bad request, as the frontend renews the session on a 401`() =
        withCredentialsRoutes {
            coEvery { credentialsController.changePassword(any(), any(), any()) } returns Either.Left(WrongPassword)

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
}
