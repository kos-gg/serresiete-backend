package com.kos.eventsourcing.events.repository

import com.kos.common.InMemoryRepository
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventSummary
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.GetOperationsQuery
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.OperationEvent
import com.kos.eventsourcing.events.OperationSummary
import com.kos.eventsourcing.events.SkippedEvent
import kotlinx.serialization.json.encodeToJsonElement
import java.time.OffsetDateTime

class EventStoreInMemory : EventStore, InMemoryRepository {
    private val events = mutableListOf<EventWithVersion>()
    private val timestamps = mutableMapOf<Long, OffsetDateTime>()
    private var currentVersion = 1L // Assuming versions start from 1 and increment

    override suspend fun save(event: Event): Operation {
        val eventWithVersion = EventWithVersion(currentVersion++, event)
        events.add(eventWithVersion)
        timestamps[eventWithVersion.version] = OffsetDateTime.now()
        return Operation(event.operationId, event.eventData.eventType)
    }

    override suspend fun getEvents(version: Long?, limit: Int): Sequence<EventWithVersion> =
        events.filter { version == null || it.version > version }.take(limit).asSequence()

    override suspend fun getEventsByOperationId(operationId: String): List<EventWithVersion> {
        return events.filter { it.event.operationId == operationId }
    }

    override suspend fun countEventsAfter(version: Long): Int = events.count { it.version > version }

    override suspend fun firstEventAfter(version: Long): EventSummary? =
        events.firstOrNull { it.version > version }?.let {
            EventSummary(
                it.version,
                it.event.operationId,
                it.event.aggregateRoot,
                it.event.eventData.eventType.toString(),
                timestamps.getValue(it.version)
            )
        }

    // Events in memory are never deserialized, so none can be unreadable.
    override suspend fun getSkippedEvents(): List<SkippedEvent> = emptyList()

    override suspend fun getOperations(query: GetOperationsQuery): Pair<Int?, List<OperationSummary>> {
        val filtered = events.groupBy { it.event.operationId }.values
            .sortedByDescending { it.first().version }
            .map { operationEvents ->
                val first = operationEvents.first()
                val last = operationEvents.last()
                OperationSummary(
                    first.event.operationId,
                    first.event.owner,
                    first.event.aggregateRoot,
                    first.event.eventData.eventType,
                    operationEvents.map { it.event.eventData.eventType }.toSet(),
                    timestamps.getValue(first.version),
                    timestamps.getValue(last.version),
                    operationEvents.size
                )
            }
            .filter { operation ->
                (query.owner == null || operation.owner == query.owner) &&
                    (query.aggregateRootPrefix == null || operation.aggregateRoot.startsWith(query.aggregateRootPrefix)) &&
                    (query.operationId == null || operation.id == query.operationId)
            }
        val paged = query.limit?.let { filtered.drop(((query.page ?: 1) - 1) * it).take(it) } ?: filtered
        return Pair(if (query.includeMetadata) filtered.size else null, paged)
    }

    override suspend fun getOperationEvents(operationId: String): List<OperationEvent> =
        getEventsByOperationId(operationId).map {
            OperationEvent(
                it.version,
                it.event.eventData.eventType.toString(),
                it.event.causedBy,
                timestamps.getValue(it.version),
                eventDataJson.encodeToJsonElement(it.event.eventData)
            )
        }

    override suspend fun deleteEventsOlderThan(timestamp: OffsetDateTime, upToVersion: Long): Int {
        fun isExpired(event: EventWithVersion) =
            event.version <= upToVersion && timestamps[event.version]?.isBefore(timestamp) == true

        val expiredVersions = events.filter(::isExpired).map { it.version }
        events.removeAll(::isExpired)
        expiredVersions.forEach(timestamps::remove)
        return expiredVersions.size
    }

    override suspend fun state(): List<EventWithVersion> {
        return events
    }

    override suspend fun withState(initialState: List<EventWithVersion>): EventStore {
        currentVersion = initialState.map { it.version }.maxByOrNull { it } ?: 1
        events.addAll(initialState)
        val now = OffsetDateTime.now()
        initialState.forEach { timestamps[it.version] = now }
        return this
    }

    override fun clear() {
        events.clear()
        timestamps.clear()
    }
}