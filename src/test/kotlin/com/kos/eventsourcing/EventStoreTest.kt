package com.kos.eventsourcing

import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventError
import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.NewEventsListener
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.events.ViewCreatedEvent
import com.kos.eventsourcing.events.ViewEditedEvent
import com.kos.eventsourcing.events.ViewPatchedEvent
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.events.repository.EventStoreDatabase
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.views.Game
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.insert
import org.jetbrains.exposed.sql.transactions.experimental.newSuspendedTransaction
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

abstract class EventStoreTest {

    abstract val store: EventStore

    @Test
    fun `given an empty store i can save events`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            val event1 = Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1")
            val event2 = Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1")
            store.save(event1)
            store.save(event2)
            val expected = listOf(EventWithVersion(1, event1), EventWithVersion(2, event2))

            assertEquals(expected, store.state())
        }
    }

    @Test
    fun `given an store with events i can retrieve them`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            val event1 = EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val event2 = EventWithVersion(2, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val storeWithEvents = store.withState(listOf(event1, event2))
            val expected = listOf(event1, event2)

            assertEquals(expected, storeWithEvents.getEvents(null).toList())
        }
    }

    @Test
    fun `given an store with events i can retrieve them starting from a version`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            val event1 = EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val event2 = EventWithVersion(2, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val storeWithEvents = store.withState(listOf(event1, event2))
            val expected = listOf(event2)

            assertEquals(expected, storeWithEvents.getEvents(1).toList())
        }
    }

    @Test
    fun `given a store with events i can retrieve events by operation id`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            val targetOperationId = UUID.randomUUID().toString()
            val otherOperationId = UUID.randomUUID().toString()
            val event1 = EventWithVersion(1, Event("/credentials/client1", targetOperationId, payload, "client1"))
            val event2 = EventWithVersion(2, Event("/credentials/client1", otherOperationId, payload, "client1"))
            val event3 = EventWithVersion(3, Event("/credentials/client1", targetOperationId, payload, "client1"))
            val storeWithEvents = store.withState(listOf(event1, event2, event3))

            assertEquals(listOf(event1, event3), storeWithEvents.getEventsByOperationId(targetOperationId))
        }
    }

    @Test
    fun `given a store with events i get empty list for an unknown operation id`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            val event1 = EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val storeWithEvents = store.withState(listOf(event1))

            assertEquals(emptyList(), storeWithEvents.getEventsByOperationId("unknown-op"))
        }
    }

    @Test
    fun `given a store with events deleteEventsOlderThan does not delete events newer than the given timestamp`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            store.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))

            val deleted = store.deleteEventsOlderThan(OffsetDateTime.now().minusDays(1), Long.MAX_VALUE)

            assertEquals(0, deleted)
            assertEquals(1, store.getEvents(null).toList().size)
        }
    }

    @Test
    fun `given a store with events deleteEventsOlderThan deletes events older than the given timestamp up to the given version`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            store.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            store.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val cutoff = OffsetDateTime.now().plusDays(1)

            val deleted = store.deleteEventsOlderThan(cutoff, 1)

            assertEquals(1, deleted)
            val remaining = store.getEvents(null).toList()
            assertEquals(1, remaining.size)
            assertEquals(2, remaining.single().version)
        }
    }
    @Test
    fun `failed events keep the error of the event that failed`() {
        runBlocking {
            val payload = ViewToBeCreatedEvent(
                UUID.randomUUID().toString(),
                basicSimpleWowView.name,
                basicSimpleWowView.published,
                listOf(),
                basicSimpleWowView.game,
                basicSimpleWowView.owner,
                basicSimpleWowView.featured,
                null
            )
            val failed = EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))

            store.saveFailedEvent(failed, "boom")

            val expected = OperationFailedEvent(
                failed.event.operationId,
                EventError(EventType.VIEW_TO_BE_CREATED, 1, payload, "boom")
            )
            assertEquals(expected, store.getEventsByOperationId(failed.event.operationId).last().event.eventData)
        }
    }
}

class EventStoreInMemoryTest : EventStoreTest() {
    override val store = EventStoreInMemory()

    @BeforeEach
    fun beforeEach() {
        store.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EventStoreDatabaseTest : EventStoreTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    private val db = Database.connect(embeddedPostgres.postgresDatabase)
    private val newEvents = NewEventsSignal()
    override val store = EventStoreDatabase(db, newEvents)

    @Test
    fun `saving an event wakes up whoever listens for new events`() {
        runBlocking {
            val wakeUps = newEvents.listen()

            store.save(Event("/views/view-id", "op", OperationFailedEvent("op"), "client1"))

            assertTrue(wakeUps.tryReceive().isSuccess)
        }
    }

    @Test
    fun `a listener wakes its subscriptions up once it starts listening, for events saved while it couldn't`() {
        runBlocking {
            val thisInstance = NewEventsSignal()
            val wakeUps = thisInstance.listen()
            val listening = launch(Dispatchers.IO) {
                NewEventsListener({ embeddedPostgres.postgresDatabase.connection }, thisInstance).listen()
            }

            val woken = withTimeoutOrNull(10_000) { wakeUps.receive() }
            listening.cancelAndJoin()

            assertEquals(Unit, woken)
        }
    }

    @Test
    fun `an event saved by another instance wakes up this instance's listener`() {
        runBlocking {
            val thisInstance = NewEventsSignal()
            val wakeUps = thisInstance.listen()
            val listening = launch(Dispatchers.IO) {
                NewEventsListener({ embeddedPostgres.postgresDatabase.connection }, thisInstance).listen()
            }
            val otherInstance = EventStoreDatabase(db, NewEventsSignal())

            // Saves until the listener, which starts asynchronously, hears one.
            val heard = withTimeoutOrNull(10_000) {
                while (true) {
                    otherInstance.save(Event("/views/view-id", "op", OperationFailedEvent("op"), "client1"))
                    if (withTimeoutOrNull(200) { wakeUps.receive() } != null) break
                }
                true
            }
            listening.cancelAndJoin()

            assertEquals(true, heard)
        }
    }

    @Test
    fun `failed events stored before event error existed can still be read`() {
        runBlocking {
            newSuspendedTransaction(db = db) {
                EventStoreDatabase.Events.insert {
                    it[version] = 1
                    it[aggregateRoot] = "/credentials/client1"
                    it[operationId] = "op"
                    it[owner] = "client1"
                    it[eventType] = EventType.OPERATION_FAILED.toString()
                    it[data] = """{"type":"com.kos.eventsourcing.events.OperationFailedEvent","operationId":"op","reason":"old"}"""
                    it[timestamp] = OffsetDateTime.now()
                }
            }

            assertEquals(OperationFailedEvent("op"), store.getEventsByOperationId("op").single().event.eventData)
        }
    }

    private val unreadableData =
        """{"type":"com.kos.eventsourcing.events.RequestToBeSynced","request":{"type":"com.kos.entities.WowEntityRequest","name":"x"},"game":"WOW"}"""

    private suspend fun insertRawEvent(version: Long, operationId: String, type: EventType, json: String, owner: String = "client1") =
        newSuspendedTransaction(db = db) {
            EventStoreDatabase.Events.insert {
                it[EventStoreDatabase.Events.version] = version
                it[aggregateRoot] = "/credentials/client1"
                it[EventStoreDatabase.Events.operationId] = operationId
                it[EventStoreDatabase.Events.owner] = owner
                it[eventType] = type.toString()
                it[data] = json
                it[timestamp] = OffsetDateTime.now()
            }
        }

    @Test
    fun `an event that cannot be read is skipped instead of blocking the ones after it`() {
        runBlocking {
            insertRawEvent(100, "op", EventType.REQUEST_TO_BE_SYNCED, unreadableData)
            insertRawEvent(101, "other-op", EventType.OPERATION_FAILED, """{"type":"com.kos.eventsourcing.events.OperationFailedEvent","operationId":"other-op"}""")

            assertEquals(listOf(101L), store.getEvents(99).map { it.version }.toList())
        }
    }

    @Test
    fun `a skipped event is recorded once and fails its operation once, however many times it is read`() {
        runBlocking {
            insertRawEvent(100, "op", EventType.REQUEST_TO_BE_SYNCED, unreadableData, owner = "client1")

            store.getEvents(99).toList()
            store.getEvents(99).toList()
            store.getEventsByOperationId("op")

            val skipped = store.getSkippedEvents().single()
            assertEquals(100, skipped.version)
            assertEquals("op", skipped.operationId)
            assertEquals("/credentials/client1", skipped.aggregateRoot)
            assertEquals("client1", skipped.owner)
            assertEquals("requestToBeSynced", skipped.eventType)
            assertEquals(unreadableData, skipped.data)
            assertTrue(skipped.reason.contains("com.kos.entities.WowEntityRequest"))
            assertEquals(
                listOf(Event("/credentials/client1", "op", OperationFailedEvent("op"), owner = "client1")),
                store.getEventsByOperationId("op").map { it.event }
            )
        }
    }

    @Test
    fun `the owner of an event is stored with it`() {
        runBlocking {
            val event = Event("/views/view-id", "op", OperationFailedEvent("op"), owner = "client1")
            store.save(event)

            assertEquals(listOf(event), store.getEventsByOperationId("op").map { it.event })
        }
    }

    @Test
    fun `skipped events are listed newest first`() {
        runBlocking {
            insertRawEvent(100, "op-1", EventType.REQUEST_TO_BE_SYNCED, unreadableData)
            insertRawEvent(101, "op-2", EventType.REQUEST_TO_BE_SYNCED, unreadableData)
            store.getEvents(99).toList()

            assertEquals(listOf(101L, 100L), store.getSkippedEvents().map { it.version })
        }
    }

    @Test
    fun `view events stored with their former class names can still be read`() {
        runBlocking {
            val legacyRows = listOf(
                EventType.VIEW_CREATED to """{"type":"com.kos.eventsourcing.events.ViewCreatedEventEvent","id":"sanxei-view","name":"sanxei","owner":"sanxei","entities":[1],"published":true,"game":"WOW","featured":false,"extraArguments":null}""",
                EventType.VIEW_EDITED to """{"type":"com.kos.eventsourcing.events.ViewEditedEventEvent","id":"sanxei-view","name":"sanxei","entities":[1],"published":true,"game":"WOW","featured":false}""",
                EventType.VIEW_PATCHED to """{"type":"com.kos.eventsourcing.events.ViewPatchedEventEvent","id":"sanxei-view","name":"sanxei","entities":null,"published":null,"game":"WOW","featured":false}"""
            )
            newSuspendedTransaction(db = db) {
                legacyRows.forEachIndexed { index, (type, json) ->
                    EventStoreDatabase.Events.insert {
                        it[version] = index + 1L
                        it[aggregateRoot] = "/credentials/sanxei"
                        it[operationId] = "op"
                        it[owner] = "sanxei"
                        it[eventType] = type.toString()
                        it[data] = json
                        it[timestamp] = OffsetDateTime.now()
                    }
                }
            }

            assertEquals(
                listOf(
                    ViewCreatedEvent("sanxei-view", "sanxei", "sanxei", listOf(1), true, Game.WOW, false, null),
                    ViewEditedEvent("sanxei-view", "sanxei", listOf(1), true, Game.WOW, false),
                    ViewPatchedEvent("sanxei-view", "sanxei", null, null, Game.WOW, false)
                ),
                store.getEventsByOperationId("op").map { it.event.eventData }
            )
        }
    }

    @Test
    fun `a reader following versions never skips events saved concurrently`() {
        runBlocking {
            val writers = 8
            val eventsPerWriter = 50
            val payload = OperationFailedEvent("op")
            val writing = launch(Dispatchers.IO) {
                (1..writers).map {
                    launch {
                        repeat(eventsPerWriter) {
                            store.save(Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
                        }
                    }
                }.joinAll()
            }

            val seen = mutableSetOf<Long>()
            var checkpoint = 0L
            suspend fun readPending() = store.getEvents(checkpoint).forEach {
                seen += it.version
                checkpoint = it.version
            }
            while (writing.isActive) readPending()
            readPending()

            assertEquals(store.state().map { it.version }.toSet(), seen)
        }
    }

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }
}