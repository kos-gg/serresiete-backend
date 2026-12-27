package com.kos.auth

import arrow.core.Either
import com.auth0.jwt.JWT
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.auth.AuthTestHelper.basicAuthorization
import com.kos.auth.AuthTestHelper.basicRefreshAuthorization
import com.kos.auth.AuthTestHelper.user
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.auth.repository.AuthRepository
import com.kos.common.JWTConfig
import com.kos.common.error.NotAuthorized
import com.kos.common.isDefined
import com.kos.roles.Role
import com.kos.roles.RolesService
import com.kos.roles.repository.RolesActivitiesInMemoryRepository
import com.kos.roles.repository.RolesInMemoryRepository
import com.kos.roles.repository.UserRolesInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Nested
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

class AuthServiceTest {

    private fun validateToken(
        token: String,
        expectedMode: TokenMode,
        expectedActivities: Set<Activity>,
        userRole: Role
    ) {
        val decodedToken = JWT.decode(token)

        assertEquals(expectedMode, TokenMode.fromString(decodedToken.getClaim("mode").asString()))
        assertEquals(user, decodedToken.getClaim("username").asString())
        assertTrue(decodedToken.issuer.isDefined())

        if (expectedMode == TokenMode.ACCESS) assertEquals(
            expectedActivities,
            decodedToken.getClaim("activities").asList(String::class.java).toSet()
        )

        when (userRole) {
            Role.SERVICE -> assertFalse(decodedToken.expiresAtAsInstant.isDefined())
            else -> assertTrue(decodedToken.expiresAtAsInstant.isDefined())
        }
    }

    @Nested
    inner class BehaviorOfLogin {
        @Test
        fun `i can generate an access and refresh token on login`() {
            runBlocking {
                val userRolesState = mapOf(user to listOf(Role.USER))
                val userRolesRepository = UserRolesInMemoryRepository().withState(userRolesState)
                val expectedActivities = setOf(Activities.login, Activities.getOwnView)
                val rolesActivitiesRepository = RolesActivitiesInMemoryRepository().withState(
                    mapOf(
                        Role.USER to expectedActivities,
                        Role.ADMIN to setOf(Activities.createViews)
                    )
                )
                val rolesRepository = RolesInMemoryRepository()
                val rolesService = RolesService(rolesRepository, rolesActivitiesRepository, userRolesRepository)
                val authInMemoryRepository = AuthInMemoryRepository()
                val authService =
                    AuthService(authInMemoryRepository, rolesService, JWTConfig("issuer", "secret"))
                val loginResponse = assertNotNull(authService.login(user).getOrNull())

                loginResponse.let {
                    val accessToken = it.accessToken
                    val refreshToken = it.refreshToken

                    assertTrue(accessToken != null)
                    assertTrue(refreshToken != null)
                    validateToken(accessToken, TokenMode.ACCESS, expectedActivities, Role.USER)
                    validateToken(refreshToken, TokenMode.REFRESH, setOf(), Role.USER)
                }
            }
        }

        @Test
        fun `login with the service role still generates an expiring access token and a refresh token`() {
            runBlocking {
                val userRolesRepository = UserRolesInMemoryRepository().withState(
                    mapOf(user to listOf(Role.SERVICE))
                )
                val rolesService = RolesService(
                    RolesInMemoryRepository(), RolesActivitiesInMemoryRepository(), userRolesRepository
                )
                val authService = AuthService(
                    AuthInMemoryRepository(),
                    rolesService,
                    JWTConfig("issuer", "secret")
                )

                val loginResponse = assertNotNull(authService.login(user).getOrNull())

                assertTrue(JWT.decode(loginResponse.accessToken).expiresAtAsInstant.isDefined())
                assertTrue(loginResponse.refreshToken.isDefined())
            }
        }

        @Test
        fun `login fails if the user stopped existing meanwhile`() {
            runBlocking {
                val authRepository = object : AuthRepository by AuthInMemoryRepository() {
                    override suspend fun insertToken(userName: String, token: String, isAccess: Boolean) = false
                }
                val rolesService = RolesService(
                    RolesInMemoryRepository(), RolesActivitiesInMemoryRepository(), UserRolesInMemoryRepository()
                )
                val authService = AuthService(authRepository, rolesService, JWTConfig("issuer", "secret"))

                assertEquals(Either.Left(NotAuthorized), authService.login(user))
            }
        }

        @Test
        fun `i can generate a non expiring access token for a service account`() {
            runBlocking {
                val userRolesState = mapOf(user to listOf(Role.SERVICE))
                val userRolesRepository = UserRolesInMemoryRepository().withState(userRolesState)
                val expectedActivities = setOf(Activities.login, Activities.getOwnView)
                val rolesActivitiesRepository = RolesActivitiesInMemoryRepository().withState(
                    mapOf(
                        Role.SERVICE to expectedActivities,
                        Role.ADMIN to setOf(Activities.createViews)
                    )
                )
                val rolesRepository = RolesInMemoryRepository()
                val rolesService = RolesService(rolesRepository, rolesActivitiesRepository, userRolesRepository)
                val previousToken = basicAuthorization.copy(validUntil = null)
                val authInMemoryRepository = AuthInMemoryRepository().withState(listOf(previousToken))
                val authService =
                    AuthService(authInMemoryRepository, rolesService, JWTConfig("issuer", "secret"))
                val token = authService.generateServiceToken(user)

                validateToken(token, TokenMode.ACCESS, expectedActivities, Role.SERVICE)
                assertTrue(authService.isActiveServiceToken(token))
                assertFalse(authService.isActiveServiceToken(previousToken.token))
                assertFalse(authService.isActiveRefreshToken(token))
            }
        }
    }

    @Test
    fun `i can get an access token with a refresh token without needing to login`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository()
            val rolesActivitiesRepository = RolesActivitiesInMemoryRepository()
            val rolesRepository = RolesInMemoryRepository()
            val rolesService = RolesService(rolesRepository, rolesActivitiesRepository, userRolesRepository)
            val authInMemoryRepository = AuthInMemoryRepository().withState(
                listOf(basicAuthorization, basicRefreshAuthorization)
            )
            val authService =
                AuthService(authInMemoryRepository, rolesService, JWTConfig("issuer", "secret"))
            val newToken = authService.refresh("refresh")

            assertTrue(newToken.isDefined())
        }
    }

    @Test
    fun `i can logout`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository()
            val rolesActivitiesRepository = RolesActivitiesInMemoryRepository()
            val rolesRepository = RolesInMemoryRepository()
            val rolesService = RolesService(rolesRepository, rolesActivitiesRepository, userRolesRepository)
            val authInMemoryRepository = AuthInMemoryRepository().withState(
                listOf(basicAuthorization, basicRefreshAuthorization)
            )
            val authService =
                AuthService(authInMemoryRepository, rolesService, JWTConfig("issuer", "secret"))

            authService.logout(basicAuthorization.userName)
            assertEquals(0, authInMemoryRepository.state().size)
        }
    }
}