package com.kos.registrations

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.common.error.ControllerError
import com.kos.common.error.InvalidEmail
import com.kos.common.error.RegistrationLinkNotValid
import com.kos.common.error.TooManyRegistrations
import com.kos.common.hashSingleUseToken
import com.kos.common.newSingleUseToken
import com.kos.credentials.CreateCredentialRequest
import com.kos.credentials.CredentialsService
import com.kos.registrations.repository.RegistrationsRepository
import com.kos.roles.Role
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class RegistrationsService(
    private val registrationsRepository: RegistrationsRepository,
    private val credentialsService: CredentialsService
) {

    suspend fun request(request: RegistrationRequest): Either<ControllerError, Unit> = either {
        ensure(isValidEmail(request.email)) { InvalidEmail }
        ensure(registrationsRepository.count() < MAX_REGISTRATIONS) { TooManyRegistrations }
        if (!credentialsService.hasEmail(request.email)) registrationsRepository.insertIfNew(
            Registration(UUID.randomUUID().toString(), request.email, OffsetDateTime.now())
        )
    }

    suspend fun getRegistrations(): List<RegistrationResponse> =
        registrationsRepository.getAll().map { it.toResponse() }

    suspend fun approve(ids: Set<String>): List<RegistrationApprovalResponse> {
        val expiresAt = OffsetDateTime.now().plus(LINK_LIFETIME)
        val tokens = ids.associateWith { newSingleUseToken() }
        return registrationsRepository
            .setLinks(tokens.mapValues { (_, token) -> RegistrationLink(hashSingleUseToken(token), expiresAt) })
            .map { RegistrationApprovalResponse(it.id, it.email, tokens.getValue(it.id), expiresAt) }
    }

    suspend fun reject(ids: Set<String>) = registrationsRepository.delete(ids)

    suspend fun complete(request: RegistrationCompletionRequest): Either<ControllerError, Unit> = either {
        val registration = registrationsRepository.getByLink(hashSingleUseToken(request.token), OffsetDateTime.now())
        ensureNotNull(registration) { RegistrationLinkNotValid }
        credentialsService.createCredentials(
            CreateCredentialRequest(request.userName, request.password, setOf(Role.USER)),
            registration.email
        ).bind()
        registrationsRepository.delete(setOf(registration.id))
    }

    companion object {
        const val MAX_REGISTRATIONS = 100
        val LINK_LIFETIME: Duration = Duration.ofDays(7)
    }
}
