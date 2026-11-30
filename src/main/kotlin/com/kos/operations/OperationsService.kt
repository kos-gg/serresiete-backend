package com.kos.operations

import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.ViewSyncTriggerEvent
import com.kos.eventsourcing.events.repository.EventStore

private val completionEventTypes = setOf(
    EventType.VIEW_SYNC_COMPLETED,
    EventType.VIEW_DELETED,
    EventType.ENTITY_SYNC_COMPLETED
)

class OperationsService(private val eventStore: EventStore) {

    // owner = null returns the operation whoever started it.
    suspend fun getOperationStatus(operationId: String, owner: String?): OperationStatus? {
        val events = eventStore.getEventsByOperationId(operationId)
            .filter { owner == null || it.event.owner == owner }
        if (events.isEmpty()) return null

        val failedEvent = events.firstNotNullOfOrNull { it.event.eventData as? OperationFailedEvent }
        val completionEvent = events.find { it.event.eventData.eventType in completionEventTypes }

        return when {
            completionEvent != null -> OperationStatus(
                id = operationId,
                status = OperationStatusType.COMPLETED,
                uncheckedEntities = events
                    .mapNotNull { it.event.eventData as? ViewSyncTriggerEvent }
                    .flatMap { it.unchecked }
                    .map { it.toResponse() }
            )

            failedEvent != null -> OperationStatus(
                id = operationId,
                status = OperationStatusType.FAILED,
                error = failedEvent.error?.message
            )

            else -> OperationStatus(
                id = operationId,
                status = OperationStatusType.PENDING
            )
        }
    }
}