package com.kos.credentials

import arrow.core.Either
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.error.PasswordRequired
import com.kos.common.error.ServiceAccountWithPassword
import com.kos.common.error.UserAlreadyExists
import com.kos.credentials.CredentialsTestHelper.basicCredentials
import com.kos.credentials.CredentialsTestHelper.basicCredentialsInitialState
import com.kos.credentials.CredentialsTestHelper.basicCredentialsWithRoles
import com.kos.credentials.CredentialsTestHelper.basicCredentialsWithRolesInitialState
import com.kos.credentials.CredentialsTestHelper.createCredentialsService
import com.kos.credentials.CredentialsTestHelper.encryptedCredentials
import com.kos.credentials.CredentialsTestHelper.password
import com.kos.credentials.CredentialsTestHelper.user
import com.kos.credentials.repository.CredentialsInMemoryRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.eventsourcing.events.ViewOwnerToBeLeftEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.roles.Role
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsState
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun `creating credentials for an existing user fails and does not touch its roles`() {
        runBlocking {
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("sanxei", "hash")), mapOf("sanxei" to listOf(Role.USER)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            val result = credentialsService.createCredentials(CreateCredentialRequest("sanxei", password, setOf(Role.ADMIN)))

            assertEquals(Either.Left(UserAlreadyExists("sanxei")), result)
            assertEquals(listOf(Role.USER), credentialsInMemoryRepository.getUserRoles("sanxei"))
        }
    }

    @Test
    fun `i can get a credential`() {
        runBlocking {
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(basicCredentialsInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            assertEquals(CredentialsWithRoles(user, listOf()), credentialsService.getCredential(user))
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
            credentialsService.editCredential(user, EditCredentialRequest("newPassword", setOf()))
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
            credentialsService.patchCredential(user, PatchCredentialRequest("newPassword", null))
            assertNotEquals(credentialsInMemoryRepository.getCredentials(user)?.password, encryptedCredentials.password)
        }
    }

    @Test
    fun `i can get user roles`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            assertEquals(credentialsService.getUserRoles(user), listOf(Role.USER))
        }
    }

    @Test
    fun `i can get all credentials`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            assertEquals(credentialsService.getCredentials(), listOf(basicCredentialsWithRoles))
        }
    }

    @Test
    fun `i can delete credentials`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService =
                createCredentialsService(credentialsInMemoryRepository)

            credentialsService.deleteCredentials(user)
            assertEquals(credentialsInMemoryRepository.state().users, listOf())
        }
    }

    @Test
    fun `an account without password never validates`() {
        runBlocking {
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)), mapOf("bot" to listOf(Role.SERVICE)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            assertFalse(credentialsService.validateCredentials(Credentials("bot", "")))
            assertFalse(credentialsService.validateCredentials(Credentials("bot", "anything")))
        }
    }

    @Test
    fun `editing credentials into a service account stores no password`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            assertEquals(
                Either.Right(Unit),
                credentialsService.editCredential(user, EditCredentialRequest(null, setOf(Role.SERVICE)))
            )
            assertNull(credentialsInMemoryRepository.getCredentials(user)?.password)
            assertEquals(listOf(Role.SERVICE), credentialsInMemoryRepository.getUserRoles(user))
        }
    }

    @Test
    fun `editing credentials without service role requires a password`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            assertEquals(
                Either.Left(PasswordRequired),
                credentialsService.editCredential(user, EditCredentialRequest(null, setOf(Role.ADMIN)))
            )
            assertEquals(encryptedCredentials, credentialsInMemoryRepository.getCredentials(user))
            assertEquals(listOf(Role.USER), credentialsInMemoryRepository.getUserRoles(user))
        }
    }

    @Test
    fun `editing a service account with a password is rejected`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            assertEquals(
                Either.Left(ServiceAccountWithPassword),
                credentialsService.editCredential(user, EditCredentialRequest(password, setOf(Role.SERVICE)))
            )
            assertEquals(listOf(Role.USER), credentialsInMemoryRepository.getUserRoles(user))
        }
    }

    @Test
    fun `patching the service role into a user clears its password`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            assertEquals(
                Either.Right(Unit),
                credentialsService.patchCredential(user, PatchCredentialRequest(null, setOf(Role.SERVICE)))
            )
            assertNull(credentialsInMemoryRepository.getCredentials(user)?.password)
            assertEquals(listOf(Role.SERVICE), credentialsInMemoryRepository.getUserRoles(user))
        }
    }

    @Test
    fun `patching a password into a service account is rejected`() {
        runBlocking {
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)), mapOf("bot" to listOf(Role.SERVICE)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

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
            val credentialsInMemoryRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)), mapOf("bot" to listOf(Role.SERVICE)))
            )
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

            assertEquals(
                Either.Left(PasswordRequired),
                credentialsService.patchCredential("bot", PatchCredentialRequest(null, setOf(Role.USER)))
            )
            assertEquals(listOf(Role.SERVICE), credentialsInMemoryRepository.getUserRoles("bot"))

            assertEquals(
                Either.Right(Unit),
                credentialsService.patchCredential("bot", PatchCredentialRequest(password, setOf(Role.USER)))
            )
            assertTrue(credentialsService.validateCredentials(Credentials("bot", password)))
            assertEquals(listOf(Role.USER), credentialsInMemoryRepository.getUserRoles("bot"))
        }
    }

    @Test
    fun `patching only the roles of a user keeps its password`() {
        runBlocking {
            val credentialsInMemoryRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val credentialsService = createCredentialsService(credentialsInMemoryRepository)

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
            val credentialsRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)
            authRepository.insertToken("sanxei", "other-refresh-token", isAccess = false)

            createCredentialsService(credentialsRepository, authRepository).deleteCredentials(user)

            assertEquals(CredentialsRepositoryState(listOf(), mapOf()), credentialsRepository.state())
            assertEquals(listOf("other-refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `deleting credentials makes the user leave only their own views`() {
        runBlocking {
            val credentialsRepository =
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState)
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

            createCredentialsService(credentialsRepository, viewsRepository = viewsRepository, eventStore = eventStore)
                .deleteCredentials(user)

            assertEquals(
                listOf(ViewOwnerToBeLeftEvent("own", user), ViewOwnerToBeLeftEvent("shared", user)),
                eventStore.getEvents(null).toList().map { it.event.eventData }
            )
        }
    }

    @Test
    fun `editing or patching the password closes the user's sessions`() {
        runBlocking {
            val authRepository = AuthInMemoryRepository()
            val credentialsService = createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState), authRepository
            )

            authRepository.insertToken(user, "refresh-token", isAccess = false)
            credentialsService.editCredential(user, EditCredentialRequest("new", setOf(Role.USER)))
            assertEquals(listOf(), authRepository.state())

            authRepository.insertToken(user, "refresh-token", isAccess = false)
            credentialsService.patchCredential(user, PatchCredentialRequest("newer"))
            assertEquals(listOf(), authRepository.state())
        }
    }

    @Test
    fun `patching only the roles keeps the user's sessions`() {
        runBlocking {
            val authRepository = AuthInMemoryRepository()
            authRepository.insertToken(user, "refresh-token", isAccess = false)

            createCredentialsService(
                CredentialsInMemoryRepository().withState(basicCredentialsWithRolesInitialState), authRepository
            ).patchCredential(user, PatchCredentialRequest(roles = setOf(Role.ADMIN)))

            assertEquals(listOf("refresh-token"), authRepository.state().map { it.token })
        }
    }

    @Test
    fun `editing a service account keeps its token`() {
        runBlocking {
            val credentialsRepository = CredentialsInMemoryRepository().withState(
                CredentialsRepositoryState(listOf(Credentials("bot", null)), mapOf("bot" to listOf(Role.SERVICE)))
            )
            val authRepository = AuthInMemoryRepository()
            authRepository.replaceServiceToken("bot", "service-token")

            createCredentialsService(credentialsRepository, authRepository)
                .editCredential("bot", EditCredentialRequest(roles = setOf(Role.SERVICE)))

            assertEquals(listOf("service-token"), authRepository.state().map { it.token })
        }
    }
}
