package com.kos.credentials

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.auth.AuthService
import com.kos.common.error.*
import com.kos.roles.Role
import com.kos.views.ViewsService

class CredentialsController(
    val credentialsService: CredentialsService,
    val authService: AuthService,
    private val viewsService: ViewsService
) {
    suspend fun createCredential(
        client: String?,
        activities: Set<Activity>,
        request: CreateCredentialRequest,
    ): Either<ControllerError, Unit> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.createCredentials)) credentialsService.createCredentials(request)
                else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun editCredential(
        client: String?,
        activities: Set<Activity>,
        userName: String,
        request: EditCredentialRequest
    ): Either<ControllerError, Unit> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.editCredentials)) {
                    credentialsService.editCredential(userName, request)
                        .onRight { if (request.password != null) authService.logout(userName) }
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun patchCredential(
        client: String?,
        activities: Set<Activity>,
        username: String,
        credentials: PatchCredentialRequest
    ): Either<ControllerError, Unit> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.patchCredentials)) {
                    credentialsService.patchCredential(username, credentials)
                        .onRight { if (credentials.password != null) authService.logout(username) }
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun deleteCredential(
        client: String?,
        activities: Set<Activity>,
        userToDelete: String
    ): Either<ControllerError, Unit> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (!activities.contains(Activities.deleteCredentials)) Either.Left(NotEnoughPermissions(client))
                else if (client == userToDelete) Either.Left(CantDeleteYourself(client, userToDelete))
                else {
                    credentialsService.deleteCredentials(userToDelete)
                    authService.logout(userToDelete)
                    viewsService.leaveOwnViews(userToDelete)
                    Either.Right(Unit)
                }
            }
        }
    }

    suspend fun getCredentials(
        client: String?,
        activities: Set<Activity>
    ): Either<ControllerError, List<CredentialsWithRoles>> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.getAnyCredentials)) {
                    Either.Right(credentialsService.getCredentials())
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun getCredential(
        client: String?,
        activities: Set<Activity>,
        user: String
    ): Either<ControllerError, CredentialsWithRoles> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.getAnyCredentialsRoles) || (client == user && activities.contains(
                        Activities.getOwnCredentialsRoles
                    ))
                ) {
                    when (val credential = credentialsService.getCredential(user)) {
                        null -> Either.Left(NotFound(user))
                        else -> Either.Right(credential)
                    }
                } else Either.Left(NotEnoughPermissions(client))
            }
        }
    }

    suspend fun createCredentialToken(
        client: String?,
        activities: Set<Activity>,
        user: String
    ): Either<ControllerError, CredentialToken> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (!activities.contains(Activities.createCredentialTokens)) Either.Left(NotEnoughPermissions(client))
                else when (val credential = credentialsService.getCredential(user)) {
                    null -> Either.Left(NotFound(user))
                    else -> if (credential.roles.contains(Role.SERVICE)) {
                        Either.Right(CredentialToken(authService.generateServiceToken(user)))
                    } else Either.Left(NotAServiceAccount(user))
                }
            }
        }
    }
}
