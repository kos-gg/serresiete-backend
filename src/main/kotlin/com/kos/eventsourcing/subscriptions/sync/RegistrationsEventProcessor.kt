package com.kos.eventsourcing.subscriptions.sync

import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.RegistrationApprovedEvent
import com.kos.eventsourcing.subscriptions.EventProcessOutcome
import com.kos.registrations.RegistrationsService

class RegistrationsEventProcessor(
    private val eventWithVersion: EventWithVersion,
    private val registrationsService: RegistrationsService,
) : EventProcessor {

    override suspend fun process(): EventProcessOutcome =
        when (val eventData = eventWithVersion.event.eventData) {
            is RegistrationApprovedEvent -> EventProcessOutcome.Processed(registrationsService.sendLink(eventData))
            else -> EventProcessOutcome.Skipped
        }
}
