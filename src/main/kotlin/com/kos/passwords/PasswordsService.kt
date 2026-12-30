package com.kos.passwords

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import arrow.core.raise.ensureNotNull
import com.kos.common.error.ControllerError
import com.kos.common.error.PasswordResetLinkNotValid
import com.kos.common.error.WrongPassword
import com.kos.common.hashSingleUseToken
import com.kos.common.newSingleUseToken
import com.kos.credentials.Credentials
import com.kos.credentials.CredentialsService
import com.kos.credentials.PatchCredentialRequest
import com.kos.passwords.repository.PasswordResetsRepository
import com.kos.emails.EmailSender
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.PasswordResetLinkSentEvent
import com.kos.eventsourcing.events.PasswordResetRequestedEvent
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.subscriptions.ExpectedFailure
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class PasswordsService(
    private val passwordResetsRepository: PasswordResetsRepository,
    private val credentialsService: CredentialsService,
    private val eventStore: EventStore,
    private val emailSender: EmailSender,
    private val passwordResetUrl: String?
) {

    suspend fun requestReset(request: PasswordResetRequest, requestedBy: String) {
        val account = credentialsService.getCredentialsByEmail(request.email)
        if (account?.password != null) {
            val now = OffsetDateTime.now()
            val reset = PasswordReset(UUID.randomUUID().toString(), account.userName, now)
            if (passwordResetsRepository.insertOrRenew(reset, ifRequestedBefore = now.minus(TIME_BETWEEN_REQUESTS))) {
                eventStore.save(
                    Event(
                        "/password-resets/${reset.id}",
                        UUID.randomUUID().toString(),
                        PasswordResetRequestedEvent(reset.id),
                        requestedBy
                    )
                )
            }
        }
    }

    suspend fun sendResetLink(event: PasswordResetRequestedEvent): PasswordResetLinkSentEvent {
        val now = OffsetDateTime.now()
        val reset = passwordResetsRepository.get(event.passwordResetId)?.takeIf { it.requestedAt > now.minus(LINK_LIFETIME) }
            ?: throw ExpectedFailure("Password reset ${event.passwordResetId} is too old or no longer exists")
        val email = credentialsService.getEmail(reset.userName)
            ?: throw ExpectedFailure("The user of password reset ${reset.id} no longer has an email")
        checkNotNull(passwordResetUrl) { "PASSWORD_RESET_URL is not set" }
        val token = newSingleUseToken()
        emailSender.send(passwordResetEmail(email, reset.userName, "$passwordResetUrl#token=$token"))
            .onLeft { throw ExpectedFailure("The email address of the user was refused") }
        passwordResetsRepository.setLink(
            reset.id,
            PasswordResetLink(hashSingleUseToken(token), OffsetDateTime.now().plus(LINK_LIFETIME))
        )
        return PasswordResetLinkSentEvent(reset.id)
    }

    suspend fun completeReset(request: PasswordResetCompletionRequest): Either<ControllerError, Unit> = either {
        val reset = passwordResetsRepository.getByLink(hashSingleUseToken(request.token), OffsetDateTime.now())
        ensureNotNull(reset) { PasswordResetLinkNotValid }
        credentialsService.patchCredential(reset.userName, PatchCredentialRequest(request.password)).bind()
        passwordResetsRepository.delete(reset.id)
    }

    suspend fun changePassword(userName: String, request: PasswordChangeRequest): Either<ControllerError, Unit> =
        either {
            ensure(credentialsService.validateCredentials(Credentials(userName, request.currentPassword))) { WrongPassword }
            credentialsService.patchCredential(userName, PatchCredentialRequest(request.newPassword)).bind()
        }

    private companion object {
        val LINK_LIFETIME: Duration = Duration.ofHours(1)
        val TIME_BETWEEN_REQUESTS: Duration = Duration.ofMinutes(15)
    }
}
