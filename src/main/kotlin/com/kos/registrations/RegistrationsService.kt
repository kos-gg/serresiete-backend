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
import com.kos.emails.EmailSender
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.RegistrationApprovedEvent
import com.kos.eventsourcing.events.RegistrationLinkSentEvent
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import com.kos.registrations.repository.RegistrationsRepository
import com.kos.roles.Role
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class RegistrationsService(
    private val registrationsRepository: RegistrationsRepository,
    private val credentialsService: CredentialsService,
    private val eventStore: EventStore,
    private val emailSender: EmailSender,
    private val registrationUrl: String?
) {

    suspend fun request(request: RegistrationRequest): Either<ControllerError, Unit> = either {
        ensure(isValidEmail(request.email)) { InvalidEmail }
        ensure(registrationsRepository.count() < MAX_REGISTRATIONS) { TooManyRegistrations }
        credentialsService.getCredentialsByEmail(request.email)
            ?: registrationsRepository.insert(
                Registration(UUID.randomUUID().toString(), request.email, OffsetDateTime.now())
            )
    }

    suspend fun get(): List<RegistrationResponse> =
        registrationsRepository.getAll().map { it.toResponse() }

    suspend fun approve(ids: Set<String>, approvedBy: String): List<Operation> =
        registrationsRepository.getAll().filter { it.id in ids }.map {
            eventStore.save(
                Event(
                    "/registrations/${it.id}",
                    UUID.randomUUID().toString(),
                    RegistrationApprovedEvent(it.id),
                    approvedBy
                )
            )
        }

    suspend fun sendLink(event: RegistrationApprovedEvent): RegistrationLinkSentEvent {
        val registration = registrationsRepository.get(event.registrationId)
            ?: throw ExpectedFailure("Registration ${event.registrationId} no longer exists")
        checkNotNull(registrationUrl) { "REGISTRATION_URL is not set" }
        val token = newSingleUseToken()
        emailSender.send(registrationEmail(registration.email, "$registrationUrl#token=$token"))
            .onLeft { throw ExpectedFailure("The email address of the registration was refused") }
        registrationsRepository.setLink(
            registration.id,
            RegistrationLink(hashSingleUseToken(token), OffsetDateTime.now().plus(LINK_LIFETIME))
        )
        return RegistrationLinkSentEvent(registration.id)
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
