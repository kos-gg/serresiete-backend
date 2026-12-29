package com.kos.credentials

import com.kos.auth.AuthService
import com.kos.auth.repository.AuthInMemoryRepository
import com.kos.common.JWTConfig
import com.kos.credentials.repository.CredentialsRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.passwordresets.repository.PasswordResetsInMemoryRepository
import com.kos.passwordresets.repository.PasswordResetsRepository
import com.kos.roles.Role
import com.kos.roles.RolesService
import com.kos.roles.repository.RolesActivitiesInMemoryRepository
import com.kos.roles.repository.RolesInMemoryRepository
import com.kos.roles.repository.UserRolesInMemoryRepository
import com.kos.roles.repository.UserRolesRepository
import com.kos.views.ViewsService
import com.kos.views.repository.ViewsInMemoryRepository
import org.mockito.kotlin.mock
import org.mindrot.jbcrypt.BCrypt

object CredentialsTestHelper {
    val user = "user"
    val password = "user-password1"
    val basicCredentials = Credentials(user, password)
    val basicCredentialsWithRoles = CredentialsWithRoles(user, listOf(Role.USER))
    val encryptedCredentials = Credentials(user, BCrypt.hashpw(password, BCrypt.gensalt(12)))
    val emptyCredentialsState = CredentialsRepositoryState(listOf())
    val basicCredentialsInitialState = CredentialsRepositoryState(listOf(encryptedCredentials))
    val basicUserRoles = mapOf(user to listOf(Role.USER))

    fun createCredentialsService(
        credentialsRepository: CredentialsRepository,
        userRolesRepository: UserRolesRepository = UserRolesInMemoryRepository(),
        authRepository: AuthInMemoryRepository = AuthInMemoryRepository(),
        viewsRepository: ViewsInMemoryRepository = ViewsInMemoryRepository(),
        eventStore: EventStoreInMemory = EventStoreInMemory(),
        passwordResetsRepository: PasswordResetsRepository = PasswordResetsInMemoryRepository()
    ): CredentialsService {
        val rolesService =
            RolesService(RolesInMemoryRepository(), RolesActivitiesInMemoryRepository(), userRolesRepository)
        return CredentialsService(
            credentialsRepository,
            passwordResetsRepository,
            rolesService,
            AuthService(authRepository, rolesService, JWTConfig("issuer", "secret")),
            ViewsService(viewsRepository, mock(), mock(), mock(), rolesService, eventStore)
        )
    }
}
