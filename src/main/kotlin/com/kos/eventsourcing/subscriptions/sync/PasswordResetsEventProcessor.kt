package com.kos.eventsourcing.subscriptions.sync

import com.kos.passwordresets.PasswordResetService
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.PasswordResetRequestedEvent
import com.kos.eventsourcing.subscriptions.EventProcessOutcome

class PasswordResetsEventProcessor(
    private val eventWithVersion: EventWithVersion,
    private val passwordResetService: PasswordResetService,
) : EventProcessor {

    override suspend fun process(): EventProcessOutcome =
        when (val eventData = eventWithVersion.event.eventData) {
            is PasswordResetRequestedEvent -> EventProcessOutcome.Processed(passwordResetService.sendLink(eventData))
            else -> EventProcessOutcome.Skipped
        }
}
