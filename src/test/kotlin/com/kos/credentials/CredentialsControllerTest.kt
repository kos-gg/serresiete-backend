package com.kos.credentials

import arrow.core.Either
import com.auth0.jwt.JWT
import com.kos.activities.Activities
import com.kos.auth.AuthService
import com.kos.auth.TokenMode
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.JWTConfig
import com.kos.common.error.*
import com.kos.eventsourcing.events.ViewOwnerToBeLeftEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.views.ViewsService
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import com.kos.credentials.CredentialsTestHelper.basicCredentials
import com.kos.credentials.CredentialsTestHelper.basicCredentialsWithRoles
import com.kos.credentials.CredentialsTestHelper.basicCredentialsWithRolesInitialState
import com.kos.credentials.CredentialsTestHelper.emptyCredentialsState
import com.kos.credentials.CredentialsTestHelper.password
import com.kos.credentials.CredentialsTestHelper.user
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.roles.Role
import com.kos.roles.RolesService
import io.ktor.http.*
import com.kos.roles.repository.RolesActivitiesInMemoryRepository
import com.kos.roles.repository.RolesInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.mockito.kotlin.mock
import kotlin.test.*


class CredentialsControllerTest {
    private val credentialsRepository = CredentialsInMemoryRepository()
    private val authRepository = AuthInMemoryRepository()
    private val viewsRepository = ViewsInMemoryRepository()
    private val eventStore = EventStoreInMemory()
    private val serviceActivities = setOf(Activities.getViewData)
    private val serviceAccountState = CredentialsRepositoryState(
        listOf(Credentials("bot", null), basicCredentials),
        mapOf("bot" to listOf(Role.SERVICE), user to listOf(Role.USER))
    )

    private suspend fun createController(
        credentialsState: CredentialsRepositoryState,
    ): CredentialsController {
        val credentialsRepositoryWithState = credentialsRepository.withState(credentialsState)

        val credentialsService = CredentialsService(credentialsRepositoryWithState)
        val rolesService = RolesService(
            RolesInMemoryRepository(),
            RolesActivitiesInMemoryRepository().withState(mapOf(Role.SERVICE to serviceActivities))
        )
        val authService =
            AuthService(authRepository, credentialsService, rolesService, JWTConfig("issuer", "secret"))
        val viewsService = ViewsService(viewsRepository, mock(), mock(), mock(), credentialsService, eventStore)
        return CredentialsController(credentialsService, authService, viewsService)
    }


    @BeforeTest
    fun beforeEach() {
        credentialsRepository.clear()
        authRepository.clear()
        viewsRepository.clear()
    }

    @Test
    fun `i can get credentials`() {
        runBlocking {

            val controller = createController(basicCredentialsWithRolesInitialState)

            assertEquals(
                listOf(basicCredentialsWithRoles),
                controller.getCredentials("owner", setOf(Activities.getAnyCredentials)).getOrNull()
            )
        }
    }

    @Test
    fun `i can get a credential`() {
        runBlocking {

            val controller = createController(basicCredentialsWithRolesInitialState)
            val expected = CredentialsWithRoles(user, listOf(Role.USER))
            controller.getCredential("owner", setOf(Activities.getAnyCredentialsRoles), user)
                .onLeft { fail(it.toString()) }
                .onRight { assertEquals(expected, it) }
        }
    }

    @Test
    fun `i can patch a credential`() {
        runBlocking {
            val controller = createController(basicCredentialsWithRolesInitialState)
            controller.patchCredential(
                "owner",
                setOf(Activities.patchCredentials),
                user,
                PatchCredentialRequest("new-password", null)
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
            val controller = createController(basicCredentialsWithRolesInitialState)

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
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials),
                mapOf()
            )

            val controller = createController(credentialsState)

            assertTrue(
                controller.editCredential(
                    "owner",
                    setOf(Activities.editCredentials),
                    "owner",
                    EditCredentialRequest("password", setOf())
                ).isRight()
            )
        }
    }

    @Test
    fun `i can delete credentials`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials),
                mapOf(Pair("owner", listOf(Role.USER)))
            )

            val controller = createController(credentialsState)

            assertTrue(controller.deleteCredential("owner", setOf(Activities.deleteCredentials), user).isRight())
        }
    }

    @Test
    fun `deleting credentials removes their roles and sessions`() {
        runBlocking {
            val controller = createController(basicCredentialsWithRolesInitialState)
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            authRepository.insertToken("owner", "other-refresh-token", isAccess = false)

            controller.deleteCredential("owner", setOf(Activities.deleteCredentials), user)

            assertEquals(CredentialsRepositoryState(listOf(), mapOf()), credentialsRepository.state())
            assertEquals(listOf("other-refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `deleting credentials makes the user leave only their own views`() {
        runBlocking {
            val controller = createController(basicCredentialsWithRolesInitialState)
            viewsRepository.withState(
                ViewsState(
                    listOf(
                        basicSimpleWowView.copy(id = "own", owners = listOf(user)),
                        basicSimpleWowView.copy(id = "shared", owners = listOf("owner", user)),
                        basicSimpleWowView.copy(id = "other", owners = listOf("owner"))
                    ),
                    listOf()
                )
            )

            controller.deleteCredential("owner", setOf(Activities.deleteCredentials), user)

            assertEquals(
                listOf(ViewOwnerToBeLeftEvent("own", user), ViewOwnerToBeLeftEvent("shared", user)),
                eventStore.getEvents(null).toList().map { it.event.eventData }
            )
        }
    }

    @Test
    fun `editing or patching the password closes the user's sessions`() {
        runBlocking {
            val controller = createController(basicCredentialsWithRolesInitialState)

            authRepository.insertToken(user, "refresh-token", isAccess = false)
            controller.editCredential(
                "owner", setOf(Activities.editCredentials), user, EditCredentialRequest("new", setOf(Role.USER))
            )
            assertEquals(listOf(), authRepository.state())

            authRepository.insertToken(user, "refresh-token", isAccess = false)
            controller.patchCredential(
                "owner", setOf(Activities.patchCredentials), user, PatchCredentialRequest("newer")
            )
            assertEquals(listOf(), authRepository.state())
        }
    }

    @Test
    fun `patching only the roles keeps the user's sessions`() {
        runBlocking {
            val controller = createController(basicCredentialsWithRolesInitialState)
            authRepository.insertToken(user, "refresh-token", isAccess = false)

            controller.patchCredential(
                "owner", setOf(Activities.patchCredentials), user, PatchCredentialRequest(roles = setOf(Role.ADMIN))
            )

            assertEquals(listOf("refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `editing a service account keeps its token`() {
        runBlocking {
            val controller = createController(serviceAccountState)
            authRepository.replaceServiceToken("bot", "service-token")

            controller.editCredential(
                "owner", setOf(Activities.editCredentials), "bot", EditCredentialRequest(roles = setOf(Role.SERVICE))
            )

            assertEquals(listOf("service-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `i cant remove my own credentials`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials),
                mapOf()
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
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials),
                mapOf("owner" to listOf(Role.ADMIN))
            )

            val expected = CredentialsWithRoles("owner", listOf(Role.ADMIN))

            val controller = createController(credentialsState)

            controller.getCredential("admin", setOf(Activities.getAnyCredentialsRoles), "owner")
                .onRight { assertEquals(expected, it) }
                .onLeft { fail(it.toString()) }
        }
    }

    @Test
    fun `i can get only my credential with get own credentials roles activity`() {
        runBlocking {
            val credentialsState = CredentialsRepositoryState(
                listOf(basicCredentials.copy(userName = "owner"), basicCredentials),
                mapOf("owner" to listOf(Role.ADMIN), user to listOf(Role.USER))
            )

            val expected = CredentialsWithRoles("user", listOf(Role.USER))

            val controller = createController(credentialsState)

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
            val controller = createController(basicCredentialsWithRolesInitialState)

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
            val controller = createController(serviceAccountState)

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
            val controller = createController(serviceAccountState)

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
            val controller = createController(serviceAccountState)

            assertEquals(
                Either.Left(NotAuthorized),
                controller.createCredentialToken(null, setOf(Activities.createCredentialTokens), "bot")
            )
        }
    }

    @Test
    fun `i cant create a credential token without create credential tokens activity`() {
        runBlocking {
            val controller = createController(serviceAccountState)

            assertEquals(
                Either.Left(NotEnoughPermissions("owner")),
                controller.createCredentialToken("owner", setOf(Activities.createCredentials), "bot")
            )
        }
    }

    @Test
    fun `i cant create a credential token for a user that does not exist`() {
        runBlocking {
            val controller = createController(serviceAccountState)

            assertEquals(
                Either.Left(NotFound("ghost")),
                controller.createCredentialToken("owner", setOf(Activities.createCredentialTokens), "ghost")
            )
        }
    }

    @Test
    fun `i cant create a credential token for a user that is not a service account`() {
        runBlocking {
            val controller = createController(serviceAccountState)

            val result = controller.createCredentialToken("owner", setOf(Activities.createCredentialTokens), user)

            assertEquals(Either.Left(NotAServiceAccount(user)), result)
            assertEquals(
                Problem(HttpStatusCode.BadRequest, "NOT_A_SERVICE_ACCOUNT", "Not a service account", user),
                result.leftOrNull()?.toProblem()
            )
        }
    }
}
