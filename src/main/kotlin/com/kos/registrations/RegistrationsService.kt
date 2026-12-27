package com.kos.registrations

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.kos.common.error.ControllerError
import com.kos.common.error.InvalidEmail
import com.kos.common.error.TooManyRegistrations
import com.kos.registrations.repository.RegistrationsRepository
import java.time.OffsetDateTime
import java.util.UUID

class RegistrationsService(private val registrationsRepository: RegistrationsRepository) {

    suspend fun request(request: RegistrationRequest): Either<ControllerError, Unit> = either {
        ensure(isValidEmail(request.email)) { InvalidEmail }
        ensure(registrationsRepository.count() < MAX_REGISTRATIONS) { TooManyRegistrations }
        registrationsRepository.insertIfNew(
            Registration(UUID.randomUUID().toString(), request.email, OffsetDateTime.now())
        )
    }

    companion object {
        const val MAX_REGISTRATIONS = 100
    }
}
