package com.kos.eventsourcing.events.repository

import com.kos.common.WithLogger
import com.kos.common._fold
import com.kos.eventsourcing.events.*
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.jdbc.transactions.experimental.newSuspendedTransaction
import java.time.OffsetDateTime
import kotlin.sequences.Sequence

class EventStoreDatabase(
    private val db: Database,
    private val newEvents: NewEventsSignal = NewEventsSignal()
) : EventStore, WithLogger("eventStore") {

    object Events : Table("events") {
        val version = long("version")
        val aggregateRoot = varchar("aggregate_root", 128)
        val operationId = varchar("operation_id", 128)
        val owner = varchar("owner", 128)
        val eventType = varchar("event_type", 48)
        val data = text("data")
        val timestamp = timestampWithTimeZone("timestamp")
        val causedBy = long("caused_by").nullable()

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
            Event(
                row[Events.aggregateRoot],
                row[Events.operationId],
                eventDataJson.decodeFromString(row[Events.data]),
                row[Events.owner],
                row[Events.causedBy]
            )
        )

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
                insertEvent(
                    Event(
                        row[Events.aggregateRoot],
                        operationId,
                        OperationFailedEvent(operationId),
                        row[Events.owner],
                        row[Events.version]
                    )
                )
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

    // nextval isn't transactional: without serializing writers, a subscription could see version N+1 committed,
    // checkpoint past it and never see N.
    private fun JdbcTransaction.lockEventWrites() {
        exec("select pg_advisory_xact_lock($EVENTS_WRITE_LOCK)")
    }

    private fun JdbcTransaction.insertEvent(event: Event): Operation {
        exec("notify ${NewEventsListener.CHANNEL}")
        val id = nextVersion()
        return Events.insert {
            it[aggregateRoot] = event.aggregateRoot
            it[operationId] = event.operationId
            it[owner] = event.owner
            it[version] = id
            it[eventType] = event.eventData.eventType.toString()
            it[data] = eventDataJson.encodeToString(event.eventData)
            it[timestamp] = OffsetDateTime.now()
            it[causedBy] = event.causedBy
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

    override suspend fun countEventsAfter(version: Long): Int =
        newSuspendedTransaction(Dispatchers.IO, db) {
            Events.selectAll().where { Events.version greater version }.count().toInt()
        }

    override suspend fun firstEventAfter(version: Long): EventSummary? =
        newSuspendedTransaction(Dispatchers.IO, db) {
            Events.selectAll().where { Events.version greater version }.orderBy(Events.version).limit(1).map {
                EventSummary(
                    it[Events.version],
                    it[Events.operationId],
                    it[Events.aggregateRoot],
                    it[Events.eventType],
                    it[Events.timestamp]
                )
            }.singleOrNull()
        }

    override suspend fun getSkippedEvents(): List<SkippedEvent> =
        newSuspendedTransaction(Dispatchers.IO, db) {
            SkippedEvents.selectAll().orderBy(SkippedEvents.version, SortOrder.DESC).map { resultRowToSkippedEvent(it) }
        }

    override suspend fun getOperations(query: GetOperationsQuery): Pair<Int?, List<OperationSummary>> =
        newSuspendedTransaction(Dispatchers.IO, db) {
            val firstVersion = Events.version.min().alias("first_version")
            val lastVersion = Events.version.max().alias("last_version")
            val eventCount = Events.version.count().alias("event_count")
            val eventTypes = Events.eventType.groupConcat(",", distinct = true).alias("event_types")
            val operations = Events
                .select(firstVersion, lastVersion, eventCount, eventTypes)
                .groupBy(Events.operationId)
                .alias("operations")
            val firstEvent = Events.alias("first_event")
            val lastEvent = Events.alias("last_event")

            val filtered = operations
                .join(firstEvent, JoinType.INNER, operations[firstVersion], firstEvent[Events.version])
                .join(lastEvent, JoinType.INNER, operations[lastVersion], lastEvent[Events.version])
                .select(
                    firstEvent[Events.operationId],
                    firstEvent[Events.owner],
                    firstEvent[Events.aggregateRoot],
                    firstEvent[Events.eventType],
                    firstEvent[Events.timestamp],
                    lastEvent[Events.timestamp],
                    operations[eventCount],
                    operations[eventTypes]
                )
                .where { query.owner?.let { firstEvent[Events.owner] eq it } ?: Op.TRUE }
                .andWhere {
                    query.aggregateRootPrefix?.let {
                        val literal = LikePattern.ofLiteral(it)
                        firstEvent[Events.aggregateRoot] like literal.copy(pattern = "${literal.pattern}%")
                    } ?: Op.TRUE
                }
                .andWhere { query.operationId?.let { firstEvent[Events.operationId] eq it } ?: Op.TRUE }

            val totalCount = if (query.includeMetadata) filtered.count().toInt() else null

            val ordered = filtered.orderBy(operations[firstVersion], SortOrder.DESC)
            val records = (query.limit?.let { ordered.limit(it).offset(((query.page ?: 1) - 1).toLong() * it) } ?: ordered)
                .map { row ->
                    OperationSummary(
                        row[firstEvent[Events.operationId]],
                        row[firstEvent[Events.owner]],
                        row[firstEvent[Events.aggregateRoot]],
                        EventType.fromString(row[firstEvent[Events.eventType]]),
                        row[operations[eventTypes]].split(",").map { EventType.fromString(it) }.toSet(),
                        row[firstEvent[Events.timestamp]],
                        row[lastEvent[Events.timestamp]],
                        row[operations[eventCount]].toInt()
                    )
                }

            Pair(totalCount, records)
        }

    override suspend fun getOperationEvents(operationId: String): List<OperationEvent> =
        newSuspendedTransaction(Dispatchers.IO, db) {
            Events.selectAll().where { Events.operationId eq operationId }.orderBy(Events.version).map {
                OperationEvent(
                    it[Events.version],
                    it[Events.eventType],
                    it[Events.causedBy],
                    it[Events.timestamp],
                    Json.parseToJsonElement(it[Events.data])
                )
            }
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
                this[Events.data] = eventDataJson.encodeToString(it.event.eventData)
                this[Events.timestamp] = now
                this[Events.causedBy] = it.event.causedBy
            }
        }
        return this
    }

    private fun JdbcTransaction.nextVersion(): Long =
        exec("""select nextval('event_versions') as id""") { rs ->
            if (rs.next()) rs.getLong("id")
            else -1
        } ?: -1

    private companion object {
        const val EVENTS_WRITE_LOCK = 1_726_001L
    }
}