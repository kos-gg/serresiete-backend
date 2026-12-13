package com.kos.operations

import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.GetOperationsQuery
import com.kos.eventsourcing.events.OperationEvent
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.ViewSyncTriggerEvent
import com.kos.eventsourcing.events.repository.EventStore

private val completionEventTypes = setOf(
    EventType.VIEW_SYNC_COMPLETED,
    EventType.VIEW_DELETED,
    EventType.VIEW_OWNER_JOINED,
    EventType.VIEW_OWNER_LEFT,
    EventType.ENTITY_SYNC_COMPLETED
)

private fun statusOf(eventTypes: Collection<EventType>): OperationStatusType = when {
    eventTypes.any { it in completionEventTypes } -> OperationStatusType.COMPLETED
    EventType.OPERATION_FAILED in eventTypes -> OperationStatusType.FAILED
    else -> OperationStatusType.PENDING
}

class OperationsService(private val eventStore: EventStore) {

    // owner = null returns the operation whoever started it.
    suspend fun getOperationStatus(operationId: String, owner: String?): OperationStatus? {
        val events = eventStore.getEventsByOperationId(operationId)
            .filter { owner == null || it.event.owner == owner }
        if (events.isEmpty()) return null

        return when (val status = statusOf(events.map { it.event.eventData.eventType })) {
            OperationStatusType.COMPLETED -> OperationStatus(
                id = operationId,
                status = status,
                uncheckedEntities = events
                    .mapNotNull { it.event.eventData as? ViewSyncTriggerEvent }
                    .flatMap { it.unchecked }
                    .map { it.toResponse() }
            )

            OperationStatusType.FAILED -> OperationStatus(
                id = operationId,
                status = status,
                error = events.firstNotNullOf { it.event.eventData as? OperationFailedEvent }.error?.message
            )

            OperationStatusType.PENDING -> OperationStatus(id = operationId, status = status)
        }
    }

    suspend fun getOperations(query: GetOperationsQuery): GetOperationsResponse {
        val (totalCount, operations) = eventStore.getOperations(query)
        return GetOperationsResponse(
            totalCount?.let { OperationsMetadata(it) },
            operations.map {
                OperationRecord(
                    it.id,
                    it.owner,
                    it.aggregateRoot,
                    it.type.toString(),
                    statusOf(it.eventTypes),
                    it.startedAt,
                    it.lastEventAt,
                    it.eventCount
                )
            }
        )
    }

    suspend fun getOperationEvents(operationId: String): List<OperationEvent> =
        eventStore.getOperationEvents(operationId)
}
