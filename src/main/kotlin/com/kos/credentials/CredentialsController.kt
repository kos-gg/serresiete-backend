package com.kos.credentials

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.auth.AuthService
import com.kos.common.error.*
import com.kos.passwordresets.PasswordResetCompletionRequest
import com.kos.passwordresets.PasswordResetRequest
import com.kos.passwordresets.PasswordResetService
import com.kos.roles.Role

class CredentialsController(
    val credentialsService: CredentialsService,
    val authService: AuthService,
    private val passwordResetService: PasswordResetService
) {
    suspend fun createCredential(
        client: String?,
        activities: Set<Activity>,
        request: CreateCredentialRequest,
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.createCredentials in activities) { NotEnoughPermissions(client) }
        credentialsService.createCredentials(request).bind()
    }

    suspend fun editCredential(
        client: String?,
        activities: Set<Activity>,
        userName: String,
        request: EditCredentialRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.editCredentials in activities) { NotEnoughPermissions(client) }
        credentialsService.editCredential(userName, request).bind()
    }

    suspend fun patchCredential(
        client: String?,
        activities: Set<Activity>,
        username: String,
        credentials: PatchCredentialRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.patchCredentials in activities) { NotEnoughPermissions(client) }
        credentialsService.patchCredential(username, credentials).bind()
    }

    suspend fun deleteCredential(
        client: String?,
        activities: Set<Activity>,
        userToDelete: String
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.deleteCredentials in activities) { NotEnoughPermissions(client) }
        ensure(client != userToDelete) { CantDeleteYourself(client, userToDelete) }
        credentialsService.deleteCredentials(userToDelete)
    }

    suspend fun getCredentials(
        client: String?,
        activities: Set<Activity>
    ): Either<ControllerError, List<CredentialsWithRoles>> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.getAnyCredentials in activities) { NotEnoughPermissions(client) }
        credentialsService.getCredentials()
    }

    suspend fun getCredential(
        client: String?,
        activities: Set<Activity>,
        user: String
    ): Either<ControllerError, CredentialsWithRoles> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(
            Activities.getAnyCredentialsRoles in activities ||
                    (client == user && Activities.getOwnCredentialsRoles in activities)
        ) { NotEnoughPermissions(client) }
        ensureNotNull(credentialsService.getCredential(user)) { NotFound(user) }
    }

    suspend fun createCredentialToken(
        client: String?,
        activities: Set<Activity>,
        user: String
    ): Either<ControllerError, CredentialToken> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.createCredentialTokens in activities) { NotEnoughPermissions(client) }
        val credential = ensureNotNull(credentialsService.getCredential(user)) { NotFound(user) }
        ensure(Role.SERVICE in credential.roles) { NotAServiceAccount(user) }
        CredentialToken(authService.generateServiceToken(user))
    }

    suspend fun requestPasswordReset(
        client: String?,
        activities: Set<Activity>,
        request: PasswordResetRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.requestPasswordReset in activities) { NotEnoughPermissions(client) }
        passwordResetService.request(request, client)
    }

    suspend fun completePasswordReset(
        client: String?,
        activities: Set<Activity>,
        request: PasswordResetCompletionRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.completePasswordReset in activities) { NotEnoughPermissions(client) }
        passwordResetService.complete(request).bind()
    }
}
