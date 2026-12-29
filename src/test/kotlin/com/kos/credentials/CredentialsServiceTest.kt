package com.kos.credentials

import arrow.core.Either
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.error.CommonPassword
import com.kos.common.error.ControllerError
import com.kos.common.error.InvalidPassword
import com.kos.common.error.InvalidUserName
import com.kos.common.error.PasswordRequired
import com.kos.common.error.ServiceAccountWithPassword
import com.kos.common.error.UserAlreadyExists
import com.kos.common.error.WrongPassword
import com.kos.credentials.CredentialsTestHelper.basicCredentials
import com.kos.credentials.CredentialsTestHelper.basicCredentialsInitialState
import com.kos.credentials.CredentialsTestHelper.basicCredentialsWithRoles
import com.kos.credentials.CredentialsTestHelper.basicUserRoles
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.CredentialsTestHelper.encryptedCredentials
import com.kos.credentials.CredentialsTestHelper.password
import com.kos.credentials.CredentialsTestHelper.user
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.eventsourcing.events.ViewOwnerToBeLeftEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.passwordresets.PasswordReset
import com.kos.passwordresets.repository.PasswordResetsInMemoryRepository
import com.kos.roles.Role
import com.kos.roles.repository.UserRolesInMemoryRepository
import com.kos.roles.repository.UserRolesRepository
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.assertThrows
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

class CredentialsServiceTest {
    @Test
    fun `i can validate credentials`() {
        runBlocking {
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)
            assertTrue(credentialsService.validateCredentials(basicCredentials))
        }
    }

    @Test
    fun `rejecting an account that doesn't exist, or has no password, takes as long as checking one`() {
        runBlocking {
            val credentialsService = createCredentialsService(
                CredentialsInMemoryRepository().withState(CredentialsRepositoryState(listOf(Credentials("bot", null))))
            )

            listOf("unknown", "bot").forEach {
                val duration = measureTime {
                    assertFalse(credentialsService.validateCredentials(Credentials(it, password)))
                }
                assertTrue(duration > 50.milliseconds, "$it took $duration")
            }
        }
    }

    @Test
    fun `i can create credentials`() {
        runBlocking {
            val credentialsInMemoryRepository = CredentialsInMemoryRepository()
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            credentialsService.createCredentials(CreateCredentialRequest(user, password, setOf()))
            assertEquals(credentialsInMemoryRepository.state().users.map { it.userName }, listOf(user))
        }
    }

    @Test
    fun `creating credentials with an invalid user name fails without storing them`() {
        runBlocking {
            val credentialsRepository = CredentialsInMemoryRepository()

            val result = createCredentialsService(credentialsRepository)
                .createCredentials(CreateCredentialRequest("san:xei", password, setOf(Role.USER)))

            assertEquals(Either.Left(InvalidUserName), result)
            assertEquals(listOf(), credentialsRepository.state().users)
        }
    }

    @Test
    fun `creating credentials for an existing user fails and does not touch its roles`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(mapOf("sanxei" to listOf(Role.USER)))
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("sanxei", "hash")))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            val result = credentialsService.createCredentials(CreateCredentialRequest("sanxei", password, setOf(Role.ADMIN)))

            assertEquals(Either.Left(UserAlreadyExists("sanxei")), result)
            assertEquals(listOf(Role.USER), userRolesRepository.getUserRoles("sanxei"))
        }
    }

    @Test
    fun `new credentials keep no roles left under their name`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(mapOf("sanxei" to listOf(Role.ADMIN)))

            createCredentialsService(CredentialsInMemoryRepository(), userRolesRepository)
                .createCredentials(CreateCredentialRequest("sanxei", password, setOf(Role.USER)))

            assertEquals(listOf(Role.USER), userRolesRepository.getUserRoles("sanxei"))
        }
    }

    @Test
    fun `i can get a credential`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(encryptedCredentials.copy(email = "user@kos.gg")))
            )
            val credentialsService = createCredentialsService(credentialsRepository, userRolesRepository)

            assertEquals(
                CredentialDetails(user, listOf(Role.USER), "user@kos.gg"),
                credentialsService.getCredential(user)
            )
        }
    }

    @Test
    fun `i can edit credentials`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            assertEquals(credentialsInMemoryRepository.getCredentials(user), encryptedCredentials)
            credentialsService.editCredential(user, EditCredentialRequest("newPassword1", setOf()))
            assertNotEquals(credentialsInMemoryRepository.getCredentials(user)?.password, encryptedCredentials.password)
        }
    }

    @Test
    fun `i can patch credentials`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            assertEquals(credentialsInMemoryRepository.getCredentials(user), encryptedCredentials)
            credentialsService.patchCredential(user, PatchCredentialRequest("newPassword1", null))
            assertNotEquals(credentialsInMemoryRepository.getCredentials(user)?.password, encryptedCredentials.password)
        }
    }

    @Test
    fun `i can get all credentials`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(credentialsService.getCredentials(), listOf(basicCredentialsWithRoles))
        }
    }

    @Test
    fun `i can delete credentials`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            credentialsService.deleteCredentials(user)
            assertEquals(credentialsInMemoryRepository.state().users, listOf())
        }
    }

    @Test
    fun `an account without password never validates`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(mapOf("bot" to listOf(Role.SERVICE)))
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertFalse(credentialsService.validateCredentials(Credentials("bot", "")))
            assertFalse(credentialsService.validateCredentials(Credentials("bot", "anything")))
        }
    }

    @Test
    fun `editing credentials into a service account stores no password`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Right(Unit),
                credentialsService.editCredential(user, EditCredentialRequest(null, setOf(Role.SERVICE)))
            )
            assertNull(credentialsInMemoryRepository.getCredentials(user)?.password)
            assertEquals(listOf(Role.SERVICE), userRolesRepository.getUserRoles(user))
        }
    }

    @Test
    fun `editing credentials without service role requires a password`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Left(PasswordRequired),
                credentialsService.editCredential(user, EditCredentialRequest(null, setOf(Role.ADMIN)))
            )
            assertEquals(encryptedCredentials, credentialsInMemoryRepository.getCredentials(user))
            assertEquals(listOf(Role.USER), userRolesRepository.getUserRoles(user))
        }
    }

    @Test
    fun `editing a service account with a password is rejected`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Left(ServiceAccountWithPassword),
                credentialsService.editCredential(user, EditCredentialRequest(password, setOf(Role.SERVICE)))
            )
            assertEquals(listOf(Role.USER), userRolesRepository.getUserRoles(user))
        }
    }

    @Test
    fun `patching the service role into a user clears its password`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Right(Unit),
                credentialsService.patchCredential(user, PatchCredentialRequest(null, setOf(Role.SERVICE)))
            )
            assertNull(credentialsInMemoryRepository.getCredentials(user)?.password)
            assertEquals(listOf(Role.SERVICE), userRolesRepository.getUserRoles(user))
        }
    }

    @Test
    fun `patching a password into a service account is rejected`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(mapOf("bot" to listOf(Role.SERVICE)))
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Left(ServiceAccountWithPassword),
                credentialsService.patchCredential("bot", PatchCredentialRequest(password, null))
            )
            assertNull(credentialsInMemoryRepository.getCredentials("bot")?.password)
        }
    }

    @Test
    fun `patching the service role out of an account requires a password`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(mapOf("bot" to listOf(Role.SERVICE)))
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Left(PasswordRequired),
                credentialsService.patchCredential("bot", PatchCredentialRequest(null, setOf(Role.USER)))
            )
            assertEquals(listOf(Role.SERVICE), userRolesRepository.getUserRoles("bot"))

            assertEquals(
                Either.Right(Unit),
                credentialsService.patchCredential("bot", PatchCredentialRequest(password, setOf(Role.USER)))
            )
            assertTrue(credentialsService.validateCredentials(Credentials("bot", password)))
            assertEquals(listOf(Role.USER), userRolesRepository.getUserRoles("bot"))
        }
    }

    @Test
    fun `patching only the roles of a user keeps its password`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository, userRolesRepository)

            assertEquals(
                Either.Right(Unit),
                credentialsService.patchCredential(user, PatchCredentialRequest(null, setOf(Role.ADMIN)))
            )
            assertEquals(encryptedCredentials, credentialsInMemoryRepository.getCredentials(user))
        }
    }

    @Test
    fun `deleting credentials removes their roles and sessions`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            authRepository.insertToken("sanxei", "other-refresh-token", isAccess = false)

            createCredentialsService(credentialsRepository, userRolesRepository, authRepository).deleteCredentials(user)

            assertEquals(listOf(), credentialsRepository.state().users)
            assertEquals(mapOf(), userRolesRepository.state())
            assertEquals(listOf("other-refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `deleting credentials makes the user leave only their own views`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val credentialsRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val eventStore = EventStoreInMemory()
            val viewsRepository = ViewsInMemoryRepository().withState(
                ViewsState(
                    listOf(
                        basicSimpleWowView.copy(id = "own", owners = listOf(user)),
                        basicSimpleWowView.copy(id = "shared", owners = listOf("sanxei", user)),
                        basicSimpleWowView.copy(id = "other", owners = listOf("sanxei"))
                    ),
                    listOf()
                )
            )

            createCredentialsService(
                credentialsRepository, userRolesRepository, viewsRepository = viewsRepository, eventStore = eventStore
            ).deleteCredentials(user)

            assertEquals(
                listOf(ViewOwnerToBeLeftEvent("own", user), ViewOwnerToBeLeftEvent("shared", user)),
                eventStore.getEvents(null).toList().map { it.event.eventData }
            )
        }
    }

    @Test
    fun `an invalid password is rejected without storing it or closing the user's sessions`() {
        runBlocking {
            val credentialsRepository = CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            val credentialsService = createCredentialsService(
                credentialsRepository,
                UserRolesInMemoryRepository().withState(basicUserRoles),
                authRepository
            )
            val roles = setOf(Role.USER)

            assertEquals(
                listOf<Either<ControllerError, Unit>>(
                    Either.Left(InvalidPassword), Either.Left(InvalidPassword), Either.Left(InvalidPassword)
                ),
                listOf(
                    credentialsService.createCredentials(CreateCredentialRequest("sanxei", "short", roles)),
                    credentialsService.editCredential(user, EditCredentialRequest("short", roles)),
                    credentialsService.patchCredential(user, PatchCredentialRequest("short"))
                )
            )

            assertEquals(basicCredentialsInitialState, credentialsRepository.state())
            assertEquals(listOf("refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `a new password can't be one of the most common`() {
        runBlocking {
            val credentialsRepository = CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService = createCredentialsService(
                credentialsRepository,
                UserRolesInMemoryRepository().withState(basicUserRoles)
            )
            val roles = setOf(Role.USER)

            listOf(
                credentialsService.createCredentials(CreateCredentialRequest("sanxei", "password1", roles)),
                credentialsService.editCredential(user, EditCredentialRequest("password1", roles)),
                credentialsService.changePassword(user, PasswordChangeRequest(password, "password1"))
            ).forEach { assertEquals(Either.Left(CommonPassword), it) }

            assertEquals(basicCredentialsInitialState, credentialsRepository.state())
        }
    }

    @Test
    fun `editing or patching the password closes the user's sessions`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val authRepository = AuthInMemoryRepository()
            val credentialsService = createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState),
                userRolesRepository,
                authRepository
            )

            authRepository.insertToken(user, "refresh-token", isAccess = false)
            credentialsService.editCredential(user, EditCredentialRequest("new-password1", setOf(Role.USER)))
            assertEquals(listOf(), authRepository.state())

            authRepository.insertToken(user, "refresh-token", isAccess = false)
            credentialsService.patchCredential(user, PatchCredentialRequest("newer-password1"))
            assertEquals(listOf(), authRepository.state())
        }
    }

    @Test
    fun `only a new password deletes the user's password reset, so its link stops working`() {
        runBlocking {
            val passwordResetsRepository = PasswordResetsInMemoryRepository()
            val reset = PasswordReset("1", user, OffsetDateTime.now())
            val other = PasswordReset("2", "sanxei", OffsetDateTime.now())
            val credentialsService = createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState),
                UserRolesInMemoryRepository().withState(basicUserRoles),
                passwordResetsRepository = passwordResetsRepository
            )
            passwordResetsRepository.withState(listOf(other, reset))

            credentialsService.patchCredential(user, PatchCredentialRequest(roles = setOf(Role.USER)))
            credentialsService.changePassword(user, PasswordChangeRequest("wrong", "new-password1"))
            assertEquals(listOf(other, reset), passwordResetsRepository.state())

            credentialsService.changePassword(user, PasswordChangeRequest(password, "new-password1"))
            assertEquals(listOf(other), passwordResetsRepository.state())

            passwordResetsRepository.withState(listOf(reset))
            credentialsService.editCredential(user, EditCredentialRequest("newer-password1", setOf(Role.USER)))
            assertEquals(listOf(other), passwordResetsRepository.state())
        }
    }

    @Test
    fun `editing the password closes the user's sessions even if their roles can't be saved`() {
        runBlocking {
            val failingUserRolesRepository = object : UserRolesRepository by UserRolesInMemoryRepository() {
                override suspend fun setUserRoles(userName: String, roles: Set<Role>) = error("roles not saved")
            }
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            val credentialsService = createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState),
                failingUserRolesRepository,
                authRepository
            )

            assertThrows<IllegalStateException> {
                credentialsService.editCredential(user, EditCredentialRequest("new-password1", setOf(Role.USER)))
            }

            assertEquals(listOf(), authRepository.state())
        }
    }

    @Test
    fun `whoever knows their password can change it, which closes their sessions`() {
        runBlocking {
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            val credentialsService = createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState),
                UserRolesInMemoryRepository().withState(basicUserRoles),
                authRepository
            )

            assertEquals(
                Either.Right(Unit),
                credentialsService.changePassword(user, PasswordChangeRequest(password, "new-password1"))
            )

            assertTrue(credentialsService.validateCredentials(Credentials(user, "new-password1")))
            assertFalse(credentialsService.validateCredentials(basicCredentials))
            assertEquals(listOf(), authRepository.state())
        }
    }

    @Test
    fun `a password isn't changed with a wrong current one or an invalid new one`() {
        runBlocking {
            val credentialsRepository = CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            val credentialsService = createCredentialsService(
                credentialsRepository,
                UserRolesInMemoryRepository().withState(basicUserRoles),
                authRepository
            )

            assertEquals(
                Either.Left(WrongPassword),
                credentialsService.changePassword(user, PasswordChangeRequest("wrong", "new-password1"))
            )
            assertEquals(
                Either.Left(InvalidPassword),
                credentialsService.changePassword(user, PasswordChangeRequest(password, "short"))
            )

            assertEquals(basicCredentialsInitialState, credentialsRepository.state())
            assertEquals(listOf("refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `patching only the roles keeps the user's sessions`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(basicUserRoles)
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)

            createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsInitialState),
                userRolesRepository,
                authRepository
            ).patchCredential(user, PatchCredentialRequest(roles = setOf(Role.ADMIN)))

            assertEquals(listOf("refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `editing a service account keeps its token`() {
        runBlocking {
            val userRolesRepository = UserRolesInMemoryRepository().withState(mapOf("bot" to listOf(Role.SERVICE)))
            val credentialsRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)))
            )
            val authRepository = AuthInMemoryRepository()
            authRepository.replaceServiceToken("bot", "service-token")

            createCredentialsService(credentialsRepository, userRolesRepository, authRepository)
                .editCredential("bot", EditCredentialRequest(roles = setOf(Role.SERVICE)))

            assertEquals(listOf("service-token"), authRepository.state().map { it.token })
        }
    }
}
