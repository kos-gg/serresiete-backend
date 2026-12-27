package com.kos.auth

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions

class AuthController(
    private val authService: AuthService,
) {
    suspend fun login(client: String?): Either<ControllerError, LoginResponse> = either {
        ensureNotNull(client) { NotAuthorized }
        authService.login(client).bind()
    }

    suspend fun logout(client: String?, activities: Set<Activity>): Either<ControllerError, Boolean> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.logout in activities) { NotEnoughPermissions(client) }
        authService.logout(client)
    }

    suspend fun refresh(userName: String?): Either<ControllerError, LoginResponse> = either {
        ensureNotNull(userName) { NotAuthorized }
        authService.refresh(userName)
    }
}
