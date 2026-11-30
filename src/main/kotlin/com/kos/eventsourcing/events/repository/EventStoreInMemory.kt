package com.kos.eventsourcing.events.repository

import com.kos.common.InMemoryRepository
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.SkippedEvent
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

    // Events kept in memory are never serialized, so none can be unreadable.
    override suspend fun getSkippedEvents(): List<SkippedEvent> = emptyList()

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