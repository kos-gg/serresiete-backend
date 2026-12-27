package com.kos.credentials

import com.kos.auth.AuthService
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.JWTConfig
import com.kos.credentials.repository.CredentialsRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.roles.Role
import com.kos.views.ViewsService
import com.kos.views.repository.ViewsInMemoryRepository
import org.mockito.kotlin.mock
import org.mindrot.jbcrypt.BCrypt

object CredentialsTestHelper {
    val user = "user"
    val password = "password"
    val basicCredentials = Credentials(user, password)
    val basicCredentialsWithRoles = CredentialsWithRoles(user, listOf(Role.USER))
    val encryptedCredentials = Credentials(user, BCrypt.hashpw(password, BCrypt.gensalt(12)))
    val emptyCredentialsState = CredentialsRepositoryState(listOf(), mapOf())
    val basicCredentialsInitialState = CredentialsRepositoryState(listOf(encryptedCredentials), mapOf())
    val basicCredentialsWithRolesInitialState = CredentialsRepositoryState(
        listOf(encryptedCredentials), mapOf(Pair(user, listOf(Role.USER)))
    )
    val emptyCredentialsInitialState = CredentialsRepositoryState(listOf(), mapOf())

    fun createCredentialsService(
        credentialsRepository: CredentialsRepository,
        authRepository: AuthInMemoryRepository = AuthInMemoryRepository(),
        viewsRepository: ViewsInMemoryRepository = ViewsInMemoryRepository(),
        eventStore: EventStoreInMemory = EventStoreInMemory()
    ): CredentialsService = CredentialsService(
        credentialsRepository,
        AuthService(authRepository, credentialsRepository, mock(), JWTConfig("issuer", "secret")),
        ViewsService(viewsRepository, mock(), mock(), mock(), credentialsRepository, eventStore)
    )
}