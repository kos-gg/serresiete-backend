package com.kos.passwords

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions

class PasswordsController(private val passwordsService: PasswordsService) {

    suspend fun requestReset(
        client: String?,
        activities: Set<Activity>,
        request: PasswordResetRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.requestPasswordReset in activities) { NotEnoughPermissions(client) }
        passwordsService.requestReset(request, client)
    }

    suspend fun completeReset(
        client: String?,
        activities: Set<Activity>,
        request: PasswordResetCompletionRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.completePasswordReset in activities) { NotEnoughPermissions(client) }
        passwordsService.completeReset(request).bind()
    }

    suspend fun changePassword(
        client: String?,
        activities: Set<Activity>,
        request: PasswordChangeRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.changeOwnPassword in activities) { NotEnoughPermissions(client) }
        passwordsService.changePassword(client, request).bind()
    }
}
