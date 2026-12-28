package com.kos.credentials

import com.kos.credentials.repository.CredentialsRepository
import com.kos.credentials.repository.PasswordResetsRepository
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.PasswordResetRequestedEvent
import com.kos.eventsourcing.events.repository.EventStore
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class PasswordResetService(
    private val passwordResetsRepository: PasswordResetsRepository,
    private val credentialsRepository: CredentialsRepository,
    private val eventStore: EventStore
) {

    suspend fun request(request: PasswordResetRequest, requestedBy: String) {
        val account = credentialsRepository.getCredentialsByEmail(request.email)?.takeIf { it.password != null }
        if (account != null) {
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

    private companion object {
        val TIME_BETWEEN_REQUESTS: Duration = Duration.ofMinutes(15)
    }
}
