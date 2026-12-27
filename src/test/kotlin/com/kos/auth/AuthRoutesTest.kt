package com.kos.auth

import arrow.core.Either
import com.kos.credentials.Credentials
import com.kos.credentials.CredentialsService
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

class AuthRoutesTest {

    private val authController = mockk<AuthController>()
    private val credentialsService = mockk<CredentialsService>()
    private val authService = mockk<AuthService>()
    private val activities = setOf("an activity")
    private val loginResponse = LoginResponse("access", "refresh")

    private fun withAuthRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ authRouting(authController) }, credentialsService, authService, test)

    @Test
    fun `login with valid basic credentials returns the tokens`() = withAuthRoutes {
        coEvery { credentialsService.validateCredentials(any()) } returns true
        coEvery { authController.login("user") } returns Either.Right(loginResponse)

        val response = client.post("/api/auth") { basicAuth("user", "password") }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"accessToken":"access","refreshToken":"refresh"}""", response.bodyAsText())
    }

    @Test
    fun `login ignores the case of the user name but not of the password`() = withAuthRoutes {
        coEvery { credentialsService.validateCredentials(Credentials("sanxei", "PassWord")) } returns true
        coEvery { authController.login("sanxei") } returns Either.Right(loginResponse)

        val response = client.post("/api/auth") { basicAuth("SanXei", "PassWord") }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `login with invalid basic credentials is unauthorized and never reaches the controller`() = withAuthRoutes {
        coEvery { credentialsService.validateCredentials(any()) } returns false

        val response = client.post("/api/auth") { basicAuth("user", "wrong") }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { authController.login(any()) }
    }

    @Test
    fun `logout passes the token principal to the controller`() = withAuthRoutes {
        coEvery { authController.logout("user", activities) } returns Either.Right(true)

        val response = client.delete("/api/auth") { bearerAuth(accessToken("user", activities)) }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `logout without token is unauthorized`() = withAuthRoutes {
        val response = client.delete("/api/auth")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { authController.logout(any(), any()) }
    }

    @Test
    fun `refresh with an active refresh token returns new tokens`() = withAuthRoutes {
        val refreshToken = accessToken("user", activities, TokenMode.REFRESH)
        coEvery { authService.isActiveRefreshToken(refreshToken) } returns true
        coEvery { authController.refresh("user") } returns Either.Right(loginResponse)

        val response = client.post("/api/auth/refresh") { bearerAuth(refreshToken) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"accessToken":"access","refreshToken":"refresh"}""", response.bodyAsText())
    }

    @Test
    fun `refresh with a revoked refresh token is unauthorized`() = withAuthRoutes {
        coEvery { authService.isActiveRefreshToken(any()) } returns false

        val response = client.post("/api/auth/refresh") { bearerAuth(accessToken("user", activities, TokenMode.REFRESH)) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { authController.refresh(any()) }
    }

    @Test
    fun `refresh with an access token is unauthorized`() = withAuthRoutes {
        coEvery { authService.isActiveRefreshToken(any()) } returns true

        val response = client.post("/api/auth/refresh") { bearerAuth(accessToken("user", activities)) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { authController.refresh(any()) }
    }
}
