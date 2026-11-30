package com.kos.eventsourcing.events.repository

import com.kos.common.WithLogger
import com.kos.common._fold
import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.eventsourcing.events.*
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.jetbrains.exposed.sql.*
import org.jetbrains.exposed.sql.javatime.timestampWithTimeZone
import org.jetbrains.exposed.sql.SqlExpressionBuilder.less
import org.jetbrains.exposed.sql.SqlExpressionBuilder.lessEq
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import java.time.OffsetDateTime
import kotlin.sequences.Sequence

class EventStoreDatabase(
    private val db: Database,
    private val newEvents: NewEventsSignal = NewEventsSignal()
) : EventStore, WithLogger("eventStore") {

    private val json = Json {
        serializersModule = SerializersModule {
            polymorphic(EventData::class) {
                subclass(ViewToBeCreatedEvent::class, ViewToBeCreatedEvent.serializer())
                subclass(ViewToBePatchedEvent::class, ViewToBePatchedEvent.serializer())
                subclass(ViewToBeEditedEvent::class, ViewToBeEditedEvent.serializer())
                subclass(ViewCreatedEvent::class, ViewCreatedEvent.serializer())
                subclass(ViewEditedEvent::class, ViewEditedEvent.serializer())
                subclass(ViewPatchedEvent::class, ViewPatchedEvent.serializer())
                subclass(ViewToBeDeletedEvent::class, ViewToBeDeletedEvent.serializer())
                subclass(ViewDeletedEvent::class, ViewDeletedEvent.serializer())
                subclass(RequestToBeSynced::class, RequestToBeSynced.serializer())
                subclass(OperationFailedEvent::class, OperationFailedEvent.serializer())
                subclass(ViewSyncCompletedEvent::class, ViewSyncCompletedEvent.serializer())
                subclass(EntitySyncCompletedEvent::class, EntitySyncCompletedEvent.serializer())
            }

            //TODO: This is repeated code. We could do it better
            polymorphic(EntityRequest::class) {
                subclass(WowEntityRequest::class, WowEntityRequest.serializer())
                subclass(WowForeverEntityRequest::class, WowForeverEntityRequest.serializer())
                subclass(LolEntityRequest::class, LolEntityRequest.serializer())
            }
        }
        ignoreUnknownKeys = true
    }

    object Events : Table("events") {
        val version = long("version")
        val aggregateRoot = varchar("aggregate_root", 128)
        val operationId = varchar("operation_id", 128)
        val owner = varchar("owner", 128)
        val eventType = varchar("event_type", 48)
        val data = text("data")
        val timestamp = timestampWithTimeZone("timestamp")

        override val primaryKey = PrimaryKey(version)
    }

    object SkippedEvents : Table("skipped_events") {
        val version = long("version")
        val aggregateRoot = varchar("aggregate_root", 128)
        val operationId = varchar("operation_id", 128)
        val owner = varchar("owner", 128)
        val eventType = varchar("event_type", 128)
        val data = text("data")
        val reason = text("reason")
        val skippedAt = timestampWithTimeZone("skipped_at")

        override val primaryKey = PrimaryKey(version)
    }

    private fun resultRowToEventWithVersion(row: ResultRow): EventWithVersion =
        EventWithVersion(
            row[Events.version],
            Event(row[Events.aggregateRoot], row[Events.operationId], json.decodeFromString(row[Events.data]), row[Events.owner])
        )

    // An unreadable event (e.g. a payload whose classes were renamed) is skipped, so it does not block
    // every subscription behind it. It is recorded in skipped_events and its operation is marked as failed.
    private suspend fun readableEventOrNull(row: ResultRow): EventWithVersion? =
        try {
            resultRowToEventWithVersion(row)
        } catch (e: SerializationException) {
            skip(row, e)
            null
        }

    private suspend fun skip(row: ResultRow, error: SerializationException) {
        newSuspendedTransaction(Dispatchers.IO, db) {
            lockEventWrites()
            val firstTime = SkippedEvents.insertIgnore {
                it[version] = row[Events.version]
                it[aggregateRoot] = row[Events.aggregateRoot]
                it[operationId] = row[Events.operationId]
                it[owner] = row[Events.owner]
                it[eventType] = row[Events.eventType]
                it[data] = row[Events.data]
                it[reason] = error.message ?: error.javaClass.simpleName
                it[skippedAt] = OffsetDateTime.now()
            }.insertedCount == 1
            if (firstTime) {
                logger.error("Skipping event v{} ({}): it cannot be read", row[Events.version], row[Events.eventType], error)
                val operationId = row[Events.operationId]
                insertEvent(Event(row[Events.aggregateRoot], operationId, OperationFailedEvent(operationId), row[Events.owner]))
            }
        }
    }

    private fun resultRowToSkippedEvent(row: ResultRow): SkippedEvent =
        SkippedEvent(
            row[SkippedEvents.version],
            row[SkippedEvents.operationId],
            row[SkippedEvents.aggregateRoot],
            row[SkippedEvents.owner],
            row[SkippedEvents.eventType],
            row[SkippedEvents.data],
            row[SkippedEvents.reason],
            row[SkippedEvents.skippedAt]
        )

    private fun resultRowToOperation(row: ResultRow): Operation =
        Operation(
            row[Events.operationId],
            EventType.fromString(row[Events.eventType])
        )


    override suspend fun save(event: Event): Operation {
        return newSuspendedTransaction(Dispatchers.IO, db) {
            lockEventWrites()
            insertEvent(event)
        }.also { newEvents.signal() }
    }

    // Writers take the version and commit one at a time, so a version only becomes visible
    // after every lower one. Otherwise a subscription could checkpoint past an uncommitted event.
    private fun Transaction.lockEventWrites() {
        exec("select pg_advisory_xact_lock($EVENTS_WRITE_LOCK)")
    }

    private fun Transaction.insertEvent(event: Event): Operation {
        // Sent on commit only, to every instance's NewEventsListener.
        exec("notify ${NewEventsListener.CHANNEL}")
        val id = nextVersion()
        return Events.insert {
            it[aggregateRoot] = event.aggregateRoot
            it[operationId] = event.operationId
            it[owner] = event.owner
            it[version] = id
            it[eventType] = event.eventData.eventType.toString()
            it[data] = json.encodeToString(event.eventData)
            it[timestamp] = OffsetDateTime.now()
        }.resultedValues?.map { resultRowToOperation(it) }?.singleOrNull() ?: throw Exception(":(")
    }

    override suspend fun getEvents(version: Long?, limit: Int): Sequence<EventWithVersion> {
        val rows = newSuspendedTransaction(Dispatchers.IO, db) {
            version._fold(
                left = { Events.selectAll() },
                right = { Events.selectAll().where { Events.version greater it } }
            ).orderBy(Events.version).limit(limit).toList()
        }
        return rows.mapNotNull { readableEventOrNull(it) }.asSequence()
    }

    override suspend fun getEventsByOperationId(operationId: String): List<EventWithVersion> {
        val rows = newSuspendedTransaction(Dispatchers.IO, db) {
            Events.selectAll().where { Events.operationId eq operationId }.orderBy(Events.version).toList()
        }
        return rows.mapNotNull { readableEventOrNull(it) }
    }

    override suspend fun getSkippedEvents(): List<SkippedEvent> =
        newSuspendedTransaction(Dispatchers.IO, db) {
            SkippedEvents.selectAll().orderBy(SkippedEvents.version, SortOrder.DESC).map { resultRowToSkippedEvent(it) }
        }

    override suspend fun deleteEventsOlderThan(timestamp: OffsetDateTime, upToVersion: Long): Int {
        return newSuspendedTransaction(Dispatchers.IO, db) {
            Events.deleteWhere {
                Events.timestamp.less(timestamp) and Events.version.lessEq(upToVersion)
            }
        }
    }

    override suspend fun state(): List<EventWithVersion> {
        return newSuspendedTransaction(Dispatchers.IO, db) {
            Events.selectAll().map { resultRowToEventWithVersion(it) }
        }
    }

    override suspend fun withState(initialState: List<EventWithVersion>): EventStore {
        val now = OffsetDateTime.now()
        newSuspendedTransaction(Dispatchers.IO, db) {
            Events.batchInsert(initialState) {
                this[Events.aggregateRoot] = it.event.aggregateRoot
                this[Events.operationId] = it.event.operationId
                this[Events.owner] = it.event.owner
                this[Events.version] = it.version
                this[Events.eventType] = it.event.eventData.eventType.toString()
                this[Events.data] = json.encodeToString(it.event.eventData)
                this[Events.timestamp] = now
            }
        }
        return this
    }

    private fun Transaction.nextVersion(): Long =
        exec("""select nextval('event_versions') as id""") { rs ->
            if (rs.next()) rs.getLong("id")
            else -1
        } ?: -1

    private companion object {
        const val EVENTS_WRITE_LOCK = 1_726_001L
    }
}