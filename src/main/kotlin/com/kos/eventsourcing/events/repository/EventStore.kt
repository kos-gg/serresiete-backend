package com.kos.eventsourcing.events.repository

import com.kos.common.WithState
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventError
import com.kos.eventsourcing.events.EventSummary
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.GetOperationsQuery
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.OperationEvent
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.OperationSummary
import com.kos.eventsourcing.events.SkippedEvent
import java.time.OffsetDateTime

interface EventStore : WithState<List<EventWithVersion>, EventStore> {
    suspend fun save(event: Event): Operation
    // Unreadable events are skipped, so it may return fewer than limit even when more follow.
    suspend fun getEvents(version: Long?, limit: Int = Int.MAX_VALUE): Sequence<EventWithVersion>
    suspend fun getEventsByOperationId(operationId: String): List<EventWithVersion>
    suspend fun countEventsAfter(version: Long): Int
    suspend fun firstEventAfter(version: Long): EventSummary?
    suspend fun deleteEventsOlderThan(timestamp: OffsetDateTime, upToVersion: Long): Int
    suspend fun getSkippedEvents(): List<SkippedEvent>
    suspend fun getOperations(query: GetOperationsQuery): Pair<Int?, List<OperationSummary>>
    suspend fun getOperationEvents(operationId: String): List<OperationEvent>

    suspend fun saveFailedEvent(failed: EventWithVersion, stackTrace: String, message: String? = null): Operation =
        save(
            Event(
                failed.event.aggregateRoot,
                failed.event.operationId,
                OperationFailedEvent(
                    failed.event.operationId,
                    EventError(failed.event.eventData.eventType, failed.version, failed.event.eventData, stackTrace, message)
                ),
                failed.event.owner,
                causedBy = failed.version
            )
        )
}
