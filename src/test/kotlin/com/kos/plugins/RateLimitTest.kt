package com.kos.plugins

import arrow.core.Either
import com.kos.common.error.NotFound
import com.kos.credentials.CredentialsService
import com.kos.operations.OperationsController
import com.kos.tasks.TasksController
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class RateLimitTest {

    private val requestsPerMinute = 20
    private val loginsPerMinute = 2
    private val externalLookupsPerMinute = 3
    private val syncTriggersPerMinute = 4
    private val viewDataPerMinute = 5
    private val registrationsPerMinute = 6
    private val passwordResetsPerMinute = 7
    private val entitySearchesPerMinute = 8
    private val credentialsService = mockk<CredentialsService>()
    private val tasksController = mockk<TasksController>()
    private val operationsController = mockk<OperationsController>()

    private fun withApp(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            configureCors()
            configureRateLimit(
                requestsPerMinute,
                loginsPerMinute,
                externalLookupsPerMinute,
                syncTriggersPerMinute,
                viewDataPerMinute,
                registrationsPerMinute,
                passwordResetsPerMinute,
                entitySearchesPerMinute
            )
            configureStatusPages()
            configureAuthentication(credentialsService, mockk(), mockk(), testJwtConfig)
            configureRouting(
                mockk(), mockk(), mockk(), mockk(), mockk(), tasksController, mockk(), mockk(), mockk(), mockk(),
                operationsController, mockk(), mockk()
            )
        }
        test()
    }

    private suspend fun ApplicationTestBuilder.getFrom(ip: String, path: String = "/api/views"): HttpResponse =
        client.get(path) {
            header("Fly-Client-IP", ip)
            header(HttpHeaders.Origin, "https://ladders.example")
        }

    // Without a token, so they also show that the requests that aren't authorized count.
    private suspend fun ApplicationTestBuilder.useUpLimitOf(ip: String) =
        repeat(requestsPerMinute) { assertEquals(HttpStatusCode.Unauthorized, getFrom(ip).status) }

    @Test
    fun `an ip over the limit gets a problem that says when to retry`() = withApp {
        useUpLimitOf("1.1.1.1")

        val response = getFrom("1.1.1.1")

        assertEquals(HttpStatusCode.TooManyRequests, response.status)
        assertEquals(ContentType("application", "problem+json"), response.contentType()?.withoutParameters())
        assertEquals(
            """{"status":429,"code":"TOO_MANY_REQUESTS","title":"Too Many Requests"}""",
            response.bodyAsText()
        )
        assertNotNull(response.headers[HttpHeaders.RetryAfter]?.toInt())
    }

    @Test
    fun `the limit is shared by every endpoint`() = withApp {
        useUpLimitOf("1.1.1.1")

        assertEquals(HttpStatusCode.TooManyRequests, getFrom("1.1.1.1", "/api/tasks").status)
    }

    @Test
    fun `an ip over the limit doesn't affect the others`() = withApp {
        useUpLimitOf("1.1.1.1")

        assertEquals(HttpStatusCode.Unauthorized, getFrom("2.2.2.2").status)
    }

    @Test
    fun `the addresses of an ipv6 network share the limit`() = withApp {
        useUpLimitOf("2001:db8:1:1::1")

        assertEquals(HttpStatusCode.TooManyRequests, getFrom("2001:db8:1:1::abcd").status)
        assertEquals(HttpStatusCode.Unauthorized, getFrom("2001:db8:1:2::1").status)
    }

    @Test
    fun `browsers can read the rejection and when to retry`() = withApp {
        useUpLimitOf("1.1.1.1")

        val response = getFrom("1.1.1.1")

        assertNotNull(response.headers[HttpHeaders.AccessControlAllowOrigin])
        assertEquals(HttpHeaders.RetryAfter, response.headers[HttpHeaders.AccessControlExposeHeaders])
    }

    @Test
    fun `the preflight requests of browsers don't count`() = withApp {
        repeat(requestsPerMinute) {
            val preflight = client.options("/api/views") {
                header("Fly-Client-IP", "1.1.1.1")
                header(HttpHeaders.Origin, "https://ladders.example")
                header(HttpHeaders.AccessControlRequestMethod, "GET")
            }
            assertEquals(HttpStatusCode.OK, preflight.status)
        }

        assertEquals(HttpStatusCode.Unauthorized, getFrom("1.1.1.1").status)
    }

    private val lookupEndpoints = listOf(
        HttpMethod.Get to "/api/entities",
        HttpMethod.Post to "/api/entities/exists",
        HttpMethod.Post to "/api/entities/exists/guild",
        HttpMethod.Post to "/api/entities/groups/exists"
    )
    private val syncEndpoints = listOf(
        HttpMethod.Post to "/api/tasks",
        HttpMethod.Post to "/api/entities/sync",
        HttpMethod.Post to "/api/views",
        HttpMethod.Put to "/api/views/1",
        HttpMethod.Patch to "/api/views/1"
    )
    private val viewDataEndpoints = listOf(
        HttpMethod.Get to "/api/views/1/data",
        HttpMethod.Get to "/api/views/1/cached-data"
    )

    private suspend fun ApplicationTestBuilder.requestWithToken(method: HttpMethod, path: String): HttpStatusCode =
        client.request(path) {
            this.method = method
            header("Fly-Client-IP", "1.1.1.1")
            bearerAuth(accessToken("service", emptySet()))
        }.status

    private suspend fun ApplicationTestBuilder.useUp(limit: Int, endpoints: List<Pair<HttpMethod, String>>) =
        repeat(limit) {
            val (method, path) = endpoints[it % endpoints.size]
            assertNotEquals(HttpStatusCode.TooManyRequests, requestWithToken(method, path), path)
        }

    private fun assertShareLimit(limit: Int, endpoints: List<Pair<HttpMethod, String>>) = withApp {
        useUp(limit, endpoints)

        endpoints.forEach { (method, path) ->
            assertEquals(HttpStatusCode.TooManyRequests, requestWithToken(method, path), path)
        }
    }

    @Test
    fun `the endpoints that call the games' APIs share a lower limit`() =
        assertShareLimit(externalLookupsPerMinute, lookupEndpoints)

    @Test
    fun `the endpoints that start syncs share a lower limit`() =
        assertShareLimit(syncTriggersPerMinute, syncEndpoints)

    @Test
    fun `searching entities by name has its own lower limit`() =
        assertShareLimit(entitySearchesPerMinute, listOf(HttpMethod.Get to "/api/entities/search"))

    @Test
    fun `the endpoints of the data of a view share a lower limit`() =
        assertShareLimit(viewDataPerMinute, viewDataEndpoints)

    @Test
    fun `requesting a registration has a lower limit`() =
        assertShareLimit(registrationsPerMinute, listOf(HttpMethod.Post to "/api/registrations"))

    @Test
    fun `requesting a password reset has a lower limit`() =
        assertShareLimit(passwordResetsPerMinute, listOf(HttpMethod.Post to "/api/credentials/password-reset"))

    @Test
    fun `failed logins count towards a lower limit of their ip`() = withApp {
        coEvery { credentialsService.validateCredentials(any()) } returns false
        suspend fun loginFrom(ip: String) = client.post("/api/auth") {
            header("Fly-Client-IP", ip)
            basicAuth("sanxei", "wrong")
        }.status

        repeat(loginsPerMinute) { assertEquals(HttpStatusCode.Unauthorized, loginFrom("1.1.1.1")) }

        assertEquals(HttpStatusCode.TooManyRequests, loginFrom("1.1.1.1"))
        assertEquals(HttpStatusCode.Unauthorized, loginFrom("2.2.2.2"))
    }

    @Test
    fun `changing the password shares the limit of the logins`() = withApp {
        coEvery { credentialsService.validateCredentials(any()) } returns false
        useUp(loginsPerMinute, listOf(HttpMethod.Post to "/api/credentials/password-change"))

        val login = client.post("/api/auth") {
            header("Fly-Client-IP", "1.1.1.1")
            basicAuth("sanxei", "wrong")
        }

        assertEquals(HttpStatusCode.TooManyRequests, login.status)
        assertEquals(
            HttpStatusCode.TooManyRequests,
            requestWithToken(HttpMethod.Post, "/api/credentials/password-change")
        )
    }

    @Test
    fun `operations and tasks can still be polled over the lower limits`() = withApp {
        coEvery { operationsController.getOperationStatus(any(), any(), any()) } returns Either.Left(NotFound("1"))
        coEvery { tasksController.getTask(any(), any(), any()) } returns Either.Left(NotFound("1"))
        useUp(externalLookupsPerMinute, lookupEndpoints)
        useUp(syncTriggersPerMinute, syncEndpoints)
        useUp(viewDataPerMinute, viewDataEndpoints)

        assertEquals(HttpStatusCode.NotFound, requestWithToken(HttpMethod.Get, "/api/operations/1"))
        assertEquals(HttpStatusCode.NotFound, requestWithToken(HttpMethod.Get, "/api/tasks/1"))
    }

    @Test
    fun `the requests with a lower limit count towards the general one too`() = withApp {
        useUp(externalLookupsPerMinute, lookupEndpoints)
        repeat(requestsPerMinute - externalLookupsPerMinute) {
            assertEquals(HttpStatusCode.Unauthorized, getFrom("1.1.1.1").status)
        }

        assertEquals(HttpStatusCode.TooManyRequests, getFrom("1.1.1.1").status)
    }
}
