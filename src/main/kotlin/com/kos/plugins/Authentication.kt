package com.kos.plugins

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.auth0.jwt.exceptions.JWTVerificationException
import com.auth0.jwt.interfaces.DecodedJWT
import com.auth0.jwt.interfaces.JWTVerifier
import com.kos.activities.Activity
import com.kos.auth.AuthService
import com.kos.auth.TokenMode
import com.kos.common.JWTConfig
import com.kos.common.toCredentials
import com.kos.credentials.CredentialsService
import com.kos.roles.Role
import com.kos.roles.RolesService
import io.ktor.http.auth.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import org.slf4j.LoggerFactory

data class UserWithActivities(val name: String, val activities: Set<Activity>)

fun Application.configureAuthentication(
    credentialsService: CredentialsService,
    rolesService: RolesService,
    authService: AuthService,
    jwtConfig: JWTConfig
) {
    install(Authentication) {
        basic("auth-basic") {
            validate { basicCredentials ->
                val credentials = basicCredentials.toCredentials()
                if (credentialsService.validateCredentials(credentials)) UserIdPrincipal(credentials.userName)
                else {
                    logger.warn("Failed login of {} from {}", credentials.userName, clientIp())
                    null
                }
            }
        }

        jwt("auth-jwt") {
            verifier(
                JWT.require(Algorithm.HMAC256(jwtConfig.secret))
                    .withIssuer(jwtConfig.issuer)
                    .withClaimPresence("username")
                    .withClaimPresence("mode")
                    .withClaimPresence("activities")
                    .build()
                    .loggingFailures()
            )

            validate { token ->
                val username = token.payload.getClaim("username").asString()
                when {
                    TokenMode.fromString(token.payload.getClaim("mode").asString()) != TokenMode.ACCESS ->
                        rejected(username, "not an access token")

                    token.payload.expiresAtAsInstant == null &&
                            !rolesService.getUserRoles(username).contains(Role.SERVICE) ->
                        rejected(username, "non-expiring token for a user without the SERVICE role")

                    token.payload.expiresAtAsInstant == null && !authService.isActiveServiceToken(bearerToken()) ->
                        rejected(username, "service token replaced or never issued")

                    else -> UserWithActivities(
                        username,
                        token.payload.getClaim("activities").asList(String::class.java).toSet()
                    )
                }
            }
        }

        jwt("auth-jwt-refresh") {
            verifier(
                JWT.require(Algorithm.HMAC256(jwtConfig.secret))
                    .withIssuer(jwtConfig.issuer)
                    .withClaimPresence("username")
                    .withClaimPresence("mode")
                    .build()
                    .loggingFailures()
            )

            validate { token ->
                val username = token.payload.getClaim("username").asString()
                when {
                    TokenMode.fromString(token.payload.getClaim("mode").asString()) != TokenMode.REFRESH ->
                        rejected(username, "not a refresh token")

                    !authService.isActiveRefreshToken(bearerToken()) ->
                        rejected(username, "refresh token revoked or never issued")

                    else -> UserIdPrincipal(username)
                }
            }
        }
    }
}

private val logger = LoggerFactory.getLogger("authentication")

private fun rejected(username: String, reason: String): Nothing? {
    logger.debug("Rejected token of {}: {}", username, reason)
    return null
}

private fun JWTVerifier.loggingFailures(): JWTVerifier = object : JWTVerifier {
    override fun verify(token: String): DecodedJWT = logFailure { this@loggingFailures.verify(token) }
    override fun verify(jwt: DecodedJWT): DecodedJWT = logFailure { this@loggingFailures.verify(jwt) }
}

private fun logFailure(verify: () -> DecodedJWT): DecodedJWT =
    try {
        verify()
    } catch (e: JWTVerificationException) {
        logger.debug("Rejected token: {}", e.message)
        throw e
    }

private fun ApplicationCall.bearerToken(): String? =
    (request.parseAuthorizationHeader() as? HttpAuthHeader.Single)?.blob
