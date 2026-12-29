package com.kos.credentials

import arrow.core.Either
import com.auth0.jwt.JWT
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.auth.AuthService
import com.kos.auth.TokenMode
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.JWTConfig
import com.kos.common.error.*
import com.kos.common.hashSingleUseToken
import com.kos.credentials.CredentialsTestHelper.basicCredentials
import com.kos.credentials.CredentialsTestHelper.basicCredentialsInitialState
import com.kos.credentials.CredentialsTestHelper.basicCredentialsWithRoles
import com.kos.credentials.CredentialsTestHelper.basicUserRoles
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.CredentialsTestHelper.emptyCredentialsState
import com.kos.credentials.CredentialsTestHelper.password
import com.kos.credentials.CredentialsTestHelper.user
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.passwordresets.repository.PasswordResetsInMemoryRepository
import com.kos.emails.InMemoryEmailSender
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.passwordresets.PasswordReset
import com.kos.passwordresets.PasswordResetCompletionRequest
import com.kos.passwordresets.PasswordResetLink
import com.kos.passwordresets.PasswordResetRequest
import com.kos.passwordresets.PasswordResetService
import com.kos.roles.Role
import com.kos.roles.RolesService
import io.ktor.http.*
import com.kos.roles.repository.RolesActivitiesInMemoryRepository
import com.kos.roles.repository.RolesInMemoryRepository
import com.kos.roles.repository.UserRolesInMemoryRepository
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import kotlin.test.*


class CredentialsControllerTest {
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val passwordResetsRepository = PasswordResetsInMemoryRepository()
    private val serviceActivities = setOf(Activities.getViewData)
    private val serviceAccountState = CredentialsRepositoryState(
        listOf(Credentials("bot", null), basicCredentials)
    )
    private val serviceAccountRoles = mapOf("bot" to listOf(Role.SERVICE), user to listOf(Role.USER))

    private suspend fun createController(
        credentialsState: CredentialsRepositoryState,
        userRolesState: Map<String, List<Role>> = mapOf()
    ): CredentialsController {
        val credentialsRepositoryWithState = credentialsRepository.withState(credentialsState)
        val userRolesRepository = UserRolesInMemoryRepository().withState(userRolesState)

        val credentialsService = createCredentialsService(credentialsRepositoryWithState, userRolesRepository)
        val rolesService = RolesService(
            RolesInMemoryRepository(),
            RolesActivitiesInMemoryRepository().withState(mapOf(Role.SERVICE to serviceActivities)),
            userRolesRepository
        )
        val authService =
            AuthService(AuthInMemoryRepository(), rolesService, JWTConfig("issuer", "secret"))
        return CredentialsController(
            credentialsService,
            authService,
            PasswordResetService(
                passwordResetsRepository,
                credentialsService,
                EventStoreInMemory(),
                InMemoryEmailSender(),
                "https://alcaland.test/reset"
            )
        )
    }


    @BeforeTest
    fun beforeEach() {
        credentialsRepository.clear()
    }

    @Test
    fun `i can get credentials`() {
        runBlocking {

            val controller = createController(basicCredentialsInitialState, basicUserRoles)

            assertEquals(
                listOf(basicCredentialsWithRoles),
                controller.getCredentials("owner", setOf(Activities.getAnyCredentials)).getOrNull()
            )
        }
    }

    @Test
    fun `i can get a credential`() {
        runBlocking {

            val controller = createController(basicCredentialsInitialState, basicUserRoles)
            val expected = CredentialsWithRoles(user, listOf(Role.USER))
            controller.getCredential("owner", setOf(Activities.getAnyCredentialsRoles), user)
                .onLeft { fail(it.toString()) }
                .onRight { assertEquals(expected, it) }
        }
    }

    @Test
    fun `i can patch a credential`() {
        runBlocking {
            val controller = createController(basicCredentialsInitialState, basicUserRoles)
            controller.patchCredential(
                "owner",
                setOf(Activities.patchCredentials),
                user,
                PatchCredentialRequest("new-password1", null)
            )
                .onLeft { fail(it.toString()) }
        }
    }

    @Test
    fun `i can create credentials`() {
        runBlocking {
            val controller = createController(emptyCredentialsState)

            assertTrue(
                controller.createCredential(
                    "owner",
                    setOf(Activities.createCredentials),
                    CreateCredentialRequest(user, password, setOf())
                ).isRight()
            )
        }
    }

    @Test
    fun `creating credentials for an existing user is rejected as already existing`() {
        runBlocking {
            val controller = createController(basicCredentialsInitialState, basicUserRoles)

            assertEquals(
                Either.Left(UserAlreadyExists(user)),
                controller.createCredential(
                    "owner",
                    setOf(Activities.createCredentials),
                    CreateCredentialRequest(user, password, setOf(Role.ADMIN))
                )
            )
        }
    }

    @Test
    fun `i can edit credentials`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials)
            )

            val controller = createController(credentialsState)

            assertTrue(
                controller.editCredential(
                    "owner",
                    setOf(Activities.editCredentials),
                    "owner",
                    EditCredentialRequest("password1", setOf())
                ).isRight()
            )
        }
    }

    @Test
    fun `i can delete credentials`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials)
            )

            val controller = createController(credentialsState, mapOf(Pair("owner", listOf(Role.USER))))

            assertTrue(controller.deleteCredential("owner", setOf(Activities.deleteCredentials), user).isRight())
        }
    }

    @Test
    fun `i cant remove my own credentials`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials)
            )

            val controller = createController(credentialsState)

            controller.deleteCredential("owner", setOf(Activities.deleteCredentials), "owner")
                .onRight { fail("expected failure") }
                .onLeft { assertTrue(it is CantDeleteYourself) }
        }
    }

    @Test
    fun `i can get any credential with get any credentials roles activity`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials)
            )

            val expected = CredentialsWithRoles("owner", listOf(Role.ADMIN))

            val controller = createController(credentialsState, mapOf("owner" to listOf(Role.ADMIN)))

            controller.getCredential("admin", setOf(Activities.getAnyCredentialsRoles), "owner")
                .onRight { assertEquals(expected, it) }
                .onLeft { fail(it.toString()) }
        }
    }

    @Test
    fun `i can get only my credential with get own credentials roles activity`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials)
            )

            val expected = CredentialsWithRoles("user", listOf(Role.USER))

            val controller = createController(credentialsState, mapOf("owner" to listOf(Role.ADMIN), user to listOf(Role.USER)))

            controller.getCredential("user", setOf(Activities.getOwnCredentialsRoles), "owner")
                .onRight { fail() }
                .onLeft { assertTrue(it is NotEnoughPermissions) }

            controller.getCredential("user", setOf(Activities.getOwnCredentialsRoles), "user")
                .onRight { assertEquals(it, expected) }
                .onLeft { fail(it.toString()) }
        }
    }

    @Test
    fun `i can create a service account without password`() {
        runBlocking {
            val controller = createController(emptyCredentialsState)

            assertEquals(
                Either.Right(Unit),
                controller.createCredential(
                    "owner",
                    setOf(Activities.createCredentials),
                    CreateCredentialRequest("bot", null, setOf(Role.SERVICE))
                )
            )
            assertEquals(listOf(Credentials("bot", null)), credentialsRepository.state().users)
        }
    }

    @Test
    fun `i cant create a service account with password`() {
        runBlocking {
            val controller = createController(emptyCredentialsState)

            assertEquals(
                Either.Left(ServiceAccountWithPassword),
                controller.createCredential(
                    "owner",
                    setOf(Activities.createCredentials),
                    CreateCredentialRequest("bot", password, setOf(Role.SERVICE))
                )
            )
            assertEquals(listOf(), credentialsRepository.state().users)
        }
    }

    @Test
    fun `i cant create a non service account without password`() {
        runBlocking {
            val controller = createController(emptyCredentialsState)

            assertEquals(
                Either.Left(PasswordRequired),
                controller.createCredential(
                    "owner",
                    setOf(Activities.createCredentials),
                    CreateCredentialRequest(user, null, setOf(Role.USER))
                )
            )
            assertEquals(listOf(), credentialsRepository.state().users)
        }
    }

    @Test
    fun `i cant edit a credential into a service account with password`() {
        runBlocking {
            val controller = createController(basicCredentialsInitialState, basicUserRoles)

            assertEquals(
                Either.Left(ServiceAccountWithPassword),
                controller.editCredential(
                    "owner",
                    setOf(Activities.editCredentials),
                    user,
                    EditCredentialRequest(password, setOf(Role.SERVICE))
                )
            )
        }
    }

    @Test
    fun `i cant patch a service account with a password`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            assertEquals(
                Either.Left(ServiceAccountWithPassword),
                controller.patchCredential(
                    "owner",
                    setOf(Activities.patchCredentials),
                    "bot",
                    PatchCredentialRequest(password, null)
                )
            )
        }
    }

    @Test
    fun `i can create a token for a service account`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            val token = controller.createCredentialToken("owner", setOf(Activities.createCredentialTokens), "bot")
                .onLeft { fail(it.toString()) }
                .getOrNull()!!.token

            val decodedToken = JWT.decode(token)
            assertEquals("bot", decodedToken.getClaim("username").asString())
            assertEquals(TokenMode.ACCESS, TokenMode.fromString(decodedToken.getClaim("mode").asString()))
            assertEquals(serviceActivities, decodedToken.getClaim("activities").asList(String::class.java).toSet())
            assertEquals("issuer", decodedToken.issuer)
            assertNotNull(decodedToken.issuedAtAsInstant)
            assertNull(decodedToken.expiresAtAsInstant)
        }
    }

    @Test
    fun `i cant create a credential token without being authenticated`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            assertEquals(
                Either.Left(NotAuthorized),
                controller.createCredentialToken(null, setOf(Activities.createCredentialTokens), "bot")
            )
        }
    }

    @Test
    fun `i cant create a credential token without create credential tokens activity`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            assertEquals(
                Either.Left(NotEnoughPermissions("owner")),
                controller.createCredentialToken("owner", setOf(Activities.createCredentials), "bot")
            )
        }
    }

    @Test
    fun `i cant create a credential token for a user that does not exist`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            assertEquals(
                Either.Left(NotFound("ghost")),
                controller.createCredentialToken("owner", setOf(Activities.createCredentialTokens), "ghost")
            )
        }
    }

    @Test
    fun `i cant create a credential token for a user that is not a service account`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            val result = controller.createCredentialToken("owner", setOf(Activities.createCredentialTokens), user)

            assertEquals(Either.Left(NotAServiceAccount(user)), result)
            assertEquals(
                Problem(HttpStatusCode.BadRequest, "NOT_A_SERVICE_ACCOUNT", "Not a service account", user),
                result.leftOrNull()?.toProblem()
            )
        }
    }

    @Test
    fun `nothing can be done without being authenticated`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            everyRequest(controller, null, allActivities).forEach { assertEquals(Either.Left(NotAuthorized), it) }
        }
    }

    @Test
    fun `nothing can be done without the activity it requires`() {
        runBlocking {
            val controller = createController(serviceAccountState, serviceAccountRoles)

            everyRequest(controller, "owner", setOf()).forEach {
                assertEquals(Either.Left(NotEnoughPermissions("owner")), it)
            }
        }
    }

    private val allActivities = setOf(
        Activities.createCredentials,
        Activities.editCredentials,
        Activities.patchCredentials,
        Activities.deleteCredentials,
        Activities.getAnyCredentials,
        Activities.getAnyCredentialsRoles,
        Activities.createCredentialTokens
    )

    private suspend fun everyRequest(
        controller: CredentialsController,
        client: String?,
        activities: Set<Activity>
    ): List<Either<ControllerError, Any>> = listOf(
        controller.createCredential(client, activities, CreateCredentialRequest("new", password, setOf(Role.USER))),
        controller.editCredential(client, activities, user, EditCredentialRequest(password, setOf(Role.USER))),
        controller.patchCredential(client, activities, user, PatchCredentialRequest(password)),
        controller.deleteCredential(client, activities, user),
        controller.getCredentials(client, activities),
        controller.getCredential(client, activities, user),
        controller.createCredentialToken(client, activities, "bot")
    )

    @Test
    fun `a password reset can be requested only with the required activity`() {
        runBlocking {
            val controller = createController(CredentialsRepositoryState(listOf(Credentials("sanxei", "hash", "sanxei@kos.gg"))))
            val request = PasswordResetRequest("sanxei@kos.gg")
            val activities = setOf(Activities.requestPasswordReset)

            assertEquals(Either.Left(NotAuthorized), controller.requestPasswordReset(null, activities, request))
            assertEquals(
                Either.Left(NotEnoughPermissions("service")),
                controller.requestPasswordReset("service", setOf(), request)
            )
            assertEquals(listOf(), passwordResetsRepository.state())
            assertEquals(Either.Right(Unit), controller.requestPasswordReset("service", activities, request))
            assertEquals(1, passwordResetsRepository.state().size)
        }
    }

    @Test
    fun `a password reset can be completed only with the required activity`() {
        runBlocking {
            val controller = createController(CredentialsRepositoryState(listOf(Credentials("sanxei", "hash", "sanxei@kos.gg"))))
            val link = PasswordResetLink(hashSingleUseToken("token"), OffsetDateTime.now().plusHours(1))
            passwordResetsRepository.withState(listOf(PasswordReset("1", "sanxei", OffsetDateTime.now(), link)))
            val request = PasswordResetCompletionRequest("token", "password1")
            val activities = setOf(Activities.completePasswordReset)

            assertEquals(Either.Left(NotAuthorized), controller.completePasswordReset(null, activities, request))
            assertEquals(
                Either.Left(NotEnoughPermissions("service")),
                controller.completePasswordReset("service", setOf(Activities.requestPasswordReset), request)
            )
            assertEquals(1, passwordResetsRepository.state().size)
            assertEquals(Either.Right(Unit), controller.completePasswordReset("service", activities, request))
            assertEquals(listOf(), passwordResetsRepository.state())
        }
    }
}
