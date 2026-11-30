package com.kos.eventsourcing.events

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.common.error.ControllerError
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.eventsourcing.events.repository.EventStore

class SkippedEventsController(private val eventStore: EventStore) {
    suspend fun getSkippedEvents(
        client: String?,
        activities: Set<Activity>
    ): Either<ControllerError, List<SkippedEvent>> {
        return when (client) {
            null -> Either.Left(NotAuthorized)
            else -> {
                if (activities.contains(Activities.getSkippedEvents)) Either.Right(eventStore.getSkippedEvents())
                else Either.Left(NotEnoughPermissions(client))
            }
        }
    }
}
