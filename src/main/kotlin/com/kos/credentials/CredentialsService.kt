package com.kos.credentials

import arrow.core.Either
import arrow.core.raise.Raise
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.kos.auth.AuthService
import com.kos.common.error.*
import com.kos.credentials.repository.CredentialsRepository
import com.kos.passwordresets.repository.PasswordResetsRepository
import com.kos.roles.Role
import com.kos.roles.RolesService
import com.kos.views.ViewsService
import org.mindrot.jbcrypt.BCrypt

class CredentialsService(
    private val credentialsRepository: CredentialsRepository,
    private val passwordResetsRepository: PasswordResetsRepository,
    private val rolesService: RolesService,
    private val authService: AuthService,
    private val viewsService: ViewsService
) {
    suspend fun createCredentials(
        createCredentialRequest: CreateCredentialRequest,
        email: String? = null
    ): Either<ControllerError, Unit> =
        either {
            ensure(isValidUserName(createCredentialRequest.userName)) { InvalidUserName }
            val inserted = credentialsRepository.insertCredentials(
                createCredentialRequest.userName,
                password = passwordToStore(createCredentialRequest.roles, createCredentialRequest.password),
                email = email
            )
            ensure(inserted) {
                if (email != null && getCredentialsByEmail(email) != null) EmailAlreadyRegistered
                else UserAlreadyExists(createCredentialRequest.userName)
            }
            rolesService.setUserRoles(createCredentialRequest.userName, createCredentialRequest.roles)
        }

    suspend fun getCredentialsByEmail(email: String): Credentials? = credentialsRepository.getCredentialsByEmail(email)

    suspend fun getEmail(userName: String): String? = credentialsRepository.getCredentials(userName)?.email

    suspend fun validateCredentials(credentials: Credentials): Boolean {
        val hash = credentialsRepository.getCredentials(credentials.userName)?.password
        val matches = BCrypt.checkpw(credentials.password, hash ?: HASH_FOR_ACCOUNTS_WITHOUT_PASSWORD)
        return hash != null && matches
    }

    suspend fun editCredential(userName: String, request: EditCredentialRequest): Either<ControllerError, Unit> =
        either {
            credentialsRepository.editCredentials(userName, passwordToStore(request.roles, request.password))
            if (request.password != null) revokeAccess(userName)
            rolesService.setUserRoles(userName, request.roles)
        }

    suspend fun getCredentials(): List<CredentialsWithRoles> =
        credentialsRepository.getCredentials().map {
            CredentialsWithRoles(it.userName, rolesService.getUserRoles(it.userName))
        }

    suspend fun deleteCredentials(user: String) {
        rolesService.deleteUserRoles(user)
        credentialsRepository.deleteCredentials(user)
        authService.logout(user)
        viewsService.leaveOwnViews(user)
    }

    suspend fun getCredential(user: String): CredentialDetails? =
        credentialsRepository.getCredentials(user)?.let {
            CredentialDetails(it.userName, rolesService.getUserRoles(it.userName), it.email)
        }

    suspend fun patchCredential(userName: String, request: PatchCredentialRequest): Either<ControllerError, Unit> =
        either {
            val roles = request.roles ?: rolesService.getUserRoles(userName).toSet()
            if (Role.SERVICE in roles) {
                ensure(request.password == null) { ServiceAccountWithPassword }
                credentialsRepository.editCredentials(userName, null)
            } else {
                ensure(request.password != null || credentialsRepository.getCredentials(userName)?.password != null) {
                    PasswordRequired
                }
                if (request.password != null) {
                    credentialsRepository.editCredentials(userName, validHash(request.password))
                    revokeAccess(userName)
                }
            }
            if (request.roles != null) rolesService.setUserRoles(userName, request.roles)
        }

    suspend fun changePassword(userName: String, request: PasswordChangeRequest): Either<ControllerError, Unit> =
        either {
            ensure(validateCredentials(Credentials(userName, request.currentPassword))) { WrongPassword }
            patchCredential(userName, PatchCredentialRequest(request.newPassword)).bind()
        }

    private suspend fun revokeAccess(userName: String) {
        passwordResetsRepository.deleteFromUser(userName)
        authService.logout(userName)
    }

    private fun Raise<ControllerError>.passwordToStore(roles: Set<Role>, password: String?): String? =
        if (Role.SERVICE in roles) {
            ensure(password == null) { ServiceAccountWithPassword }
            null
        } else {
            ensure(password != null) { PasswordRequired }
            validHash(password)
        }

    private fun Raise<ControllerError>.validHash(password: String): String {
        ensure(isValidPassword(password)) { InvalidPassword }
        ensure(!isCommonPassword(password)) { CommonPassword }
        return BCrypt.hashpw(password, BCrypt.gensalt(12))
    }

    private companion object {
        const val HASH_FOR_ACCOUNTS_WITHOUT_PASSWORD = "\$2a\$12\$cKfh2SHjdVje.DBZXj5o7OCyPT8c00AMGsyJOep3VC/zdCMStO2iu"
    }
}
