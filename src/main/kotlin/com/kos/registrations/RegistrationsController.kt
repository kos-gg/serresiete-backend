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
import com.kos.eventsourcing.events.Operation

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

    suspend fun getRegistrations(
        client: String?,
        activities: Set<Activity>
    ): Either<ControllerError, List<RegistrationResponse>> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.getRegistrations in activities) { NotEnoughPermissions(client) }
        registrationsService.getRegistrations()
    }

    suspend fun approve(
        client: String?,
        activities: Set<Activity>,
        request: RegistrationsReviewRequest
    ): Either<ControllerError, List<Operation>> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.manageRegistrations in activities) { NotEnoughPermissions(client) }
        registrationsService.approve(request.ids, client)
    }

    suspend fun reject(
        client: String?,
        activities: Set<Activity>,
        request: RegistrationsReviewRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.manageRegistrations in activities) { NotEnoughPermissions(client) }
        registrationsService.reject(request.ids)
    }

    suspend fun complete(
        client: String?,
        activities: Set<Activity>,
        request: RegistrationCompletionRequest
    ): Either<ControllerError, Unit> = either {
        ensureNotNull(client) { NotAuthorized }
        ensure(Activities.completeRegistration in activities) { NotEnoughPermissions(client) }
        registrationsService.complete(request).bind()
    }
}
