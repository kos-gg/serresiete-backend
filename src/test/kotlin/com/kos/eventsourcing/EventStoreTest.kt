package com.kos.eventsourcing

import com.kos.entities.domain.WowEntityRequest
import com.kos.eventsourcing.events.*
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.events.repository.EventStoreDatabase
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.views.Game
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.*
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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
                basicSimpleWowView.owners.single(),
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
                basicSimpleWowView.owners.single(),
                basicSimpleWowView.featured,
                null
            )
            val event1 =
                EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val event2 =
                EventWithVersion(2, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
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
                basicSimpleWowView.owners.single(),
                basicSimpleWowView.featured,
                null
            )
            val event1 =
                EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val event2 =
                EventWithVersion(2, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
            val storeWithEvents = store.withState(listOf(event1, event2))
            val expected = listOf(event2)

            assertEquals(expected, storeWithEvents.getEvents(1).toList())
        }
    }

    @Test
    fun `the events of a registration are read as they were saved`() {
        runBlocking {
            val events = listOf(RegistrationApprovedEvent("1"), RegistrationLinkSentEvent("1"))
                .map { Event("/registrations/1", "op", it, "admin") }
            events.forEach { store.save(it) }

            assertEquals(events, store.getEvents(null).map { it.event }.toList())
        }
    }

    @Test
    fun `the events of a password reset are read as they were saved`() {
        runBlocking {
            val events = listOf(PasswordResetRequestedEvent("1"), PasswordResetLinkSentEvent("1"))
                .map { Event("/password-resets/1", "op", it, "service") }
            events.forEach { store.save(it) }

            assertEquals(events, store.getEvents(null).map { it.event }.toList())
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
                basicSimpleWowView.owners.single(),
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
                basicSimpleWowView.owners.single(),
                basicSimpleWowView.featured,
                null
            )
            val event1 =
                EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))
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
                basicSimpleWowView.owners.single(),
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
                basicSimpleWowView.owners.single(),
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
                basicSimpleWowView.owners.single(),
                basicSimpleWowView.featured,
                null
            )
            val failed =
                EventWithVersion(1, Event("/credentials/client1", UUID.randomUUID().toString(), payload, "client1"))

            store.saveFailedEvent(failed, "boom")

            val expected = OperationFailedEvent(
                failed.event.operationId,
                EventError(EventType.VIEW_TO_BE_CREATED, 1, payload, "boom")
            )
            assertEquals(expected, store.getEventsByOperationId(failed.event.operationId).last().event.eventData)
        }
    }

    @Test
    fun `failed events are caused by the event that failed`() {
        runBlocking {
            val failed = EventWithVersion(7, Event("/views/view-1", "op", ViewSyncCompletedEvent("view-1"), "client1"))

            store.saveFailedEvent(failed, "boom")

            assertEquals(7, store.getEventsByOperationId("op").single().event.causedBy)
        }
    }

    @Test
    fun `the cause of an event is stored with it`() {
        runBlocking {
            val event = Event("/views/view-1", "op", ViewSyncCompletedEvent("view-1"), "client1", causedBy = 7)
            store.save(event)

            assertEquals(listOf(event), store.getEventsByOperationId("op").map { it.event })
        }
    }

    @Test
    fun `the cause of an event is kept in the store state`() {
        runBlocking {
            val events = listOf(
                EventWithVersion(1, Event("/views/view-1", "op", ViewSyncCompletedEvent("view-1"), "client1")),
                EventWithVersion(
                    2,
                    Event("/views/view-1", "op", ViewSyncCompletedEvent("view-1"), "client1", causedBy = 1)
                )
            )

            assertEquals(events, store.withState(events).state())
        }
    }

    private val allOperations = GetOperationsQuery(null, null, null, null, null, includeMetadata = false)

    private suspend fun saveOperationEvent(
        operationId: String,
        data: EventData,
        aggregateRoot: String = "/views/view-1",
        owner: String = "client1",
        causedBy: Long? = null
    ) = store.save(Event(aggregateRoot, operationId, data, owner, causedBy))

    @Test
    fun `operations are summarized from their events, newest first`() {
        runBlocking {
            val request = WowEntityRequest("sanxei", "eu", "silvermoon")
            saveOperationEvent(
                "view-op",
                ViewToBeDeletedEvent("view-1", "name", listOf("client1"), listOf(), false, Game.WOW, false)
            )
            saveOperationEvent(
                "entity-op",
                RequestToBeSynced(request, Game.WOW),
                aggregateRoot = "/entity/3",
                owner = "client2"
            )
            saveOperationEvent(
                "view-op",
                ViewDeletedEvent("view-1", "name", listOf("client1"), listOf(), false, Game.WOW, false),
                causedBy = 1
            )
            saveOperationEvent("view-op", OperationFailedEvent("view-op"), causedBy = 1)

            val (totalCount, operations) = store.getOperations(allOperations)

            val viewOperationEvents = store.getOperationEvents("view-op")
            assertNull(totalCount)
            assertEquals(listOf("entity-op", "view-op"), operations.map { it.id })
            assertEquals(
                OperationSummary(
                    "view-op",
                    "client1",
                    "/views/view-1",
                    EventType.VIEW_TO_BE_DELETED,
                    setOf(EventType.VIEW_TO_BE_DELETED, EventType.VIEW_DELETED, EventType.OPERATION_FAILED),
                    viewOperationEvents.first().timestamp,
                    viewOperationEvents.last().timestamp,
                    3
                ),
                operations.last()
            )
            assertEquals(
                Triple("client2", "/entity/3", EventType.REQUEST_TO_BE_SYNCED),
                operations.first().let { Triple(it.owner, it.aggregateRoot, it.type) }
            )
        }
    }

    @Test
    fun `operations can be filtered by owner, aggregate root prefix and operation id`() {
        runBlocking {
            saveOperationEvent(
                "op-1",
                ViewSyncCompletedEvent("view-1"),
                aggregateRoot = "/views/view-1",
                owner = "client1"
            )
            saveOperationEvent(
                "op-2",
                ViewSyncCompletedEvent("view-2"),
                aggregateRoot = "/views/view-2",
                owner = "client2"
            )
            saveOperationEvent("op-3", ViewSyncCompletedEvent("view-3"), aggregateRoot = "/entity/3", owner = "client1")

            suspend fun ids(query: GetOperationsQuery) = store.getOperations(query).second.map { it.id }

            assertEquals(listOf("op-3", "op-1"), ids(allOperations.copy(owner = "client1")))
            assertEquals(listOf("op-2", "op-1"), ids(allOperations.copy(aggregateRootPrefix = "/views/")))
            assertEquals(listOf("op-2"), ids(allOperations.copy(operationId = "op-2")))
            assertEquals(listOf("op-1"), ids(allOperations.copy(owner = "client1", aggregateRootPrefix = "/views/")))
            assertEquals(emptyList(), ids(allOperations.copy(aggregateRootPrefix = "%")))
        }
    }

    @Test
    fun `operations are paged and counted ignoring the paging`() {
        runBlocking {
            (1..5).forEach {
                saveOperationEvent(
                    "op-$it",
                    ViewSyncCompletedEvent("view-$it"),
                    owner = if (it == 5) "client2" else "client1"
                )
            }

            val (totalCount, operations) = store.getOperations(
                GetOperationsQuery("client1", null, null, page = 2, limit = 3, includeMetadata = true)
            )

            assertEquals(4, totalCount)
            assertEquals(listOf("op-1"), operations.map { it.id })
            assertEquals(
                listOf("op-5", "op-4", "op-3"),
                store.getOperations(allOperations.copy(limit = 3)).second.map { it.id }
            )
        }
    }

    @Test
    fun `the events of an operation come in version order with their cause and data`() {
        runBlocking {
            saveOperationEvent(
                "op",
                ViewToBeDeletedEvent("view-1", "name", listOf("client1"), listOf(), false, Game.WOW, false)
            )
            saveOperationEvent("other-op", ViewSyncCompletedEvent("view-2"))
            saveOperationEvent("op", ViewSyncCompletedEvent("view-1"), causedBy = 1)

            val events = store.getOperationEvents("op")

            assertEquals(listOf(1L, 3L), events.map { it.version })
            assertEquals(listOf("viewToBeDeleted", "viewSyncCompleted"), events.map { it.eventType })
            assertEquals(listOf(null, 1L), events.map { it.causedBy })
            assertEquals("view-1", events.last().data.jsonObject["viewId"]?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `the events of a failed operation include the error`() {
        runBlocking {
            val failed = EventWithVersion(7, Event("/views/view-1", "op", ViewSyncCompletedEvent("view-1"), "client1"))
            store.saveFailedEvent(failed, "stack", "boom")

            val error = store.getOperationEvents("op").single().data.jsonObject["error"]?.jsonObject

            assertEquals("boom", error?.get("message")?.jsonPrimitive?.content)
            assertEquals("stack", error?.get("stackTrace")?.jsonPrimitive?.content)
            assertEquals("VIEW_SYNC_COMPLETED", error?.get("eventType")?.jsonPrimitive?.content)
            assertEquals("7", error?.get("version")?.jsonPrimitive?.content)
        }
    }

    @Test
    fun `the events after a version are counted and the first one is summarized`() {
        runBlocking {
            saveOperationEvent("op-1", ViewSyncCompletedEvent("view-1"))
            saveOperationEvent("op-2", ViewSyncCompletedEvent("view-2"), aggregateRoot = "/views/view-2")
            saveOperationEvent("op-3", ViewSyncCompletedEvent("view-3"))

            val next = store.firstEventAfter(1)

            assertEquals(2, store.countEventsAfter(1))
            assertEquals(2L, next?.version)
            assertEquals("op-2", next?.operationId)
            assertEquals("/views/view-2", next?.aggregateRoot)
            assertEquals("viewSyncCompleted", next?.eventType)
            assertEquals(0, store.countEventsAfter(3))
            assertNull(store.firstEventAfter(3))
        }
    }

    @Test
    fun `an unknown operation has no events`() {
        runBlocking {
            assertEquals(emptyList(), store.getOperationEvents("unknown-op"))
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
            suspendTransaction(db) {
                EventStoreDatabase.Events.insert {
                    it[version] = 1
                    it[aggregateRoot] = "/credentials/client1"
                    it[operationId] = "op"
                    it[owner] = "client1"
                    it[eventType] = EventType.OPERATION_FAILED.toString()
                    it[data] =
                        """{"type":"com.kos.eventsourcing.events.OperationFailedEvent","operationId":"op","reason":"old"}"""
                    it[timestamp] = OffsetDateTime.now()
                }
            }

            assertEquals(OperationFailedEvent("op"), store.getEventsByOperationId("op").single().event.eventData)
        }
    }

    @Test
    fun `view owner events are stored and read back`() {
        runBlocking {
            val ownerEvents = listOf(
                ViewOwnerToBeJoinedEvent("view-id", "sanxei"),
                ViewOwnerToBeJoinedEvent("view-id", "sanxei", invitedBy = "eric"),
                ViewOwnerJoinedEvent("view-id", "sanxei"),
                ViewOwnerJoinedEvent("view-id", "sanxei", invitedBy = "eric"),
                ViewOwnerToBeLeftEvent("view-id", "sanxei"),
                ViewOwnerLeftEvent("view-id", "sanxei")
            )
            ownerEvents.forEach { store.save(Event("/views/view-id", "op", it, "sanxei")) }

            assertEquals(ownerEvents, store.getEventsByOperationId("op").map { it.event.eventData })
        }
    }

    @Test
    fun `view deleted events stored with a single owner are read without owners`() {
        runBlocking {
            insertRawEvent(
                1, "op", EventType.VIEW_DELETED,
                """{"type":"com.kos.eventsourcing.events.ViewDeletedEvent","id":"view-id","name":"name","owner":"sanxei","entities":[1],"published":true,"game":"WOW","featured":false}"""
            )

            assertEquals(
                ViewDeletedEvent("view-id", "name", emptyList(), listOf(1), true, Game.WOW, false),
                store.getEventsByOperationId("op").single().event.eventData
            )
        }
    }

    private val unreadableData =
        """{"type":"com.kos.eventsourcing.events.RequestToBeSynced","request":{"type":"com.kos.entities.WowEntityRequest","name":"x"},"game":"WOW"}"""

    private suspend fun insertRawEvent(
        version: Long,
        operationId: String,
        type: EventType,
        json: String,
        owner: String = "client1"
    ) =
        suspendTransaction(db) {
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
            insertRawEvent(
                101,
                "other-op",
                EventType.OPERATION_FAILED,
                """{"type":"com.kos.eventsourcing.events.OperationFailedEvent","operationId":"other-op"}"""
            )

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
                listOf(
                    Event(
                        "/credentials/client1",
                        "op",
                        OperationFailedEvent("op"),
                        owner = "client1",
                        causedBy = 100
                    )
                ),
                store.getEventsByOperationId("op").map { it.event }
            )
        }
    }

    @Test
    fun `the events of an operation include the ones that cannot be read`() {
        runBlocking {
            insertRawEvent(100, "op", EventType.REQUEST_TO_BE_SYNCED, unreadableData)

            assertEquals(listOf(100L), store.getOperationEvents("op").map { it.version })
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
            suspendTransaction(db) {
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