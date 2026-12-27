package com.kos.credentials

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.kos.auth.AuthService
import com.kos.common.error.ControllerError
import com.kos.common.error.PasswordRequired
import com.kos.common.error.ServiceAccountWithPassword
import com.kos.common.error.UserAlreadyExists
import com.kos.credentials.repository.CredentialsRepository
import com.kos.roles.Role
import com.kos.views.ViewsService
import org.mindrot.jbcrypt.BCrypt

class CredentialsService(
    private val credentialsRepository: CredentialsRepository,
    private val authService: AuthService,
    private val viewsService: ViewsService
) {
    suspend fun createCredentials(createCredentialRequest: CreateCredentialRequest): Either<ControllerError, Unit> =
        either {
            val inserted = credentialsRepository.insertCredentials(
                createCredentialRequest.userName,
                password = passwordToStore(createCredentialRequest.roles, createCredentialRequest.password)
            )
            ensure(inserted) { UserAlreadyExists(createCredentialRequest.userName) }
            credentialsRepository.insertRoles(createCredentialRequest.userName, createCredentialRequest.roles)
        }

    suspend fun validateCredentials(credentials: Credentials): Boolean =
        credentialsRepository.getCredentials(credentials.userName)?.password
            ?.let { BCrypt.checkpw(credentials.password, it) } == true

    suspend fun editCredential(userName: String, request: EditCredentialRequest): Either<ControllerError, Unit> =
        either {
            credentialsRepository.editCredentials(userName, passwordToStore(request.roles, request.password))
            credentialsRepository.updateRoles(userName, request.roles)
            if (request.password != null) authService.logout(userName)
        }

    suspend fun getUserRoles(userName: String): List<Role> = credentialsRepository.getUserRoles(userName)

    suspend fun getCredentials(): List<CredentialsWithRoles> =
        credentialsRepository.getCredentials().map {
            CredentialsWithRoles(it.userName, getUserRoles(it.userName))
        }

    suspend fun deleteCredentials(user: String) {
        credentialsRepository.deleteCredentials(user)
        authService.logout(user)
        viewsService.leaveOwnViews(user)
    }

    suspend fun getCredential(user: String): CredentialsWithRoles? =
        credentialsRepository.getCredentials(user)?.let {
            CredentialsWithRoles(it.userName, getUserRoles(it.userName))
        }

    suspend fun patchCredential(userName: String, request: PatchCredentialRequest): Either<ControllerError, Unit> =
        either {
            val roles = request.roles ?: getUserRoles(userName).toSet()
            if (Role.SERVICE in roles) {
                ensure(request.password == null) { ServiceAccountWithPassword }
                credentialsRepository.editCredentials(userName, null)
                credentialsRepository.patch(userName, request)
            } else {
                ensure(request.password != null || credentialsRepository.getCredentials(userName)?.password != null) {
                    PasswordRequired
                }
                credentialsRepository.patch(userName, request.copy(password = request.password?.let(::hash)))
                if (request.password != null) authService.logout(userName)
            }
        }

    private fun Raise<ControllerError>.passwordToStore(roles: Set<Role>, password: String?): String? =
        if (Role.SERVICE in roles) {
            ensure(password == null) { ServiceAccountWithPassword }
            null
        } else {
            ensure(password != null) { PasswordRequired }
            hash(password)
        }

    private fun hash(password: String): String = BCrypt.hashpw(password, BCrypt.gensalt(12))
}
