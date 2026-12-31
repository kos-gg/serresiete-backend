package com.kos.plugins

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.kos.activities.Activity
import com.kos.auth.AuthService
import com.kos.auth.TokenMode
import com.kos.common.JWTConfig
import com.kos.credentials.CredentialsService
import io.ktor.server.routing.*
import io.ktor.server.testing.*
import io.mockk.mockk
import java.time.Instant

val testJwtConfig = JWTConfig(issuer = "route-tests", secret = "route-tests-secret")

fun routeTest(
    routes: Route.() -> Unit,
    credentialsService: CredentialsService = mockk(relaxed = true),
    authService: AuthService = mockk(relaxed = true),
    test: suspend ApplicationTestBuilder.() -> Unit
) = testApplication {
    application {
        configureSerialization()
        configureRateLimit(
            requestsPerMinute = 300,
            loginsPerMinute = 10,
            externalLookupsPerMinute = 30,
            syncTriggersPerMinute = 20,
            viewDataPerMinute = 120,
            registrationsPerMinute = 5,
            passwordResetsPerMinute = 5,
            entitySearchesPerMinute = 120
        )
        configureStatusPages()
        configureAuthentication(credentialsService, mockk(relaxed = true), authService, testJwtConfig)
        routing { route("/api", routes) }
    }
    test()
}

fun accessToken(
    username: String,
    activities: Set<Activity>,
    mode: TokenMode = TokenMode.ACCESS,
    secret: String = testJwtConfig.secret
): String =
    JWT.create()
        .withIssuer(testJwtConfig.issuer)
        .withClaim("username", username)
        .withClaim("mode", mode.toString())
        .withClaim("activities", activities.toList())
        .withExpiresAt(Instant.now().plusSeconds(60))
        .sign(Algorithm.HMAC256(secret))
