package com.kos.registrations

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions

class RegistrationsController(private val registrationsService: RegistrationsService) {

    suspend fun request(
        client: String?,
        activities: Set<Activity>,
        request: RegistrationRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.requestRegistration in activities) { NotEnoughPermissions(client) }
        registrationsService.request(request).bind()
    }
}
