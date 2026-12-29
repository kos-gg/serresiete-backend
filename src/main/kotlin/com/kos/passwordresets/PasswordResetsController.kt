package com.kos.passwordresets

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions

class PasswordResetsController(private val passwordResetService: PasswordResetService) {

    suspend fun request(
        client: String?,
        activities: Set<Activity>,
        request: PasswordResetRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.requestPasswordReset in activities) { NotEnoughPermissions(client) }
        passwordResetService.request(request, client)
    }

    suspend fun complete(
        client: String?,
        activities: Set<Activity>,
        request: PasswordResetCompletionRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.completePasswordReset in activities) { NotEnoughPermissions(client) }
        passwordResetService.complete(request).bind()
    }
}
