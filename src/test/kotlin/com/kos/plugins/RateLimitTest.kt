package com.kos.plugins

import com.kos.common.JWTConfig
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class RateLimitTest {

    private val requestsPerMinute = 3

    private fun withApp(test: suspend ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            configureCors()
            configureRateLimit(requestsPerMinute)
            configureStatusPages()
            configureAuthentication(mockk(), mockk(), JWTConfig("issuer", "secret"))
            configureRouting(
                mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk(), mockk()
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
}
