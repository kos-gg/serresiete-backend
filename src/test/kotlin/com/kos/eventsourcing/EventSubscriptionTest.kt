package com.kos.eventsourcing

import com.kos.assertTrue
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.Operation
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.ViewSyncCompletedEvent
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.eventsourcing.events.repository.EventStore
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.eventsourcing.subscriptions.EventProcessOutcome
import com.kos.eventsourcing.subscriptions.EventSubscription
import com.kos.eventsourcing.subscriptions.SubscriptionState
import com.kos.eventsourcing.subscriptions.SubscriptionStatus
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsInMemoryRepository
import com.kos.leases.Lease
import com.kos.leases.LeasesInMemoryRepository
import com.kos.leases.LeasesRepository
import com.kos.views.Game
import io.mockk.coEvery
import io.mockk.spyk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.jupiter.api.assertThrows
import java.time.Duration
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class EventSubscriptionTest {

    private fun heldLease() = Lease(LeasesInMemoryRepository(), "subscription:testSubscription", "instance", Duration.ofMinutes(5))

    private fun events(count: Int) = (1L..count).map {
        EventWithVersion(it, Event("root", "op-$it", ViewSyncCompletedEvent("view-$it"), "owner"))
    }

    private fun waiting() = SubscriptionsInMemoryRepository().let {
        runBlocking { it.withState(mapOf("testSubscription" to SubscriptionState(SubscriptionStatus.WAITING, 0, OffsetDateTime.now()))) }
    }

    @Test
    fun `two instances of a subscription process each event once`() {
        runBlocking {
            val eventStore = EventStoreInMemory().withState(events(3))
            val subscriptionsRepository = waiting()
            val leases = LeasesInMemoryRepository()
            val processed = mutableListOf<Long>()
            fun instance(holder: String) = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = Lease(leases, "subscription:testSubscription", holder, Duration.ofMinutes(5)),
                process = { processed += it.version; EventProcessOutcome.Skipped }
            )

            instance("a").processPendingEvents()
            instance("b").processPendingEvents()

            assertEquals(listOf(1L, 2L, 3L), processed)
        }
    }

    @Test
    fun `a subscription that loses its lease stops without moving its checkpoint further`() {
        runBlocking {
            val eventStore = EventStoreInMemory().withState(events(3))
            val subscriptionsRepository = waiting()
            var grantsForTheRunAndTheFirstEvent = 2
            val losingLeases = object : LeasesRepository {
                override suspend fun tryAcquireOrRenew(name: String, holder: String, ttl: Duration) =
                    grantsForTheRunAndTheFirstEvent-- > 0
                override suspend fun release(name: String, holder: String) {}
            }
            val processed = mutableListOf<Long>()

            EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = Lease(losingLeases, "subscription:testSubscription", "a", Duration.ofMinutes(5)),
                process = { processed += it.version; EventProcessOutcome.Skipped }
            ).processPendingEvents()

            assertEquals(listOf(1L), processed)
            assertEquals(1, subscriptionsRepository.getState("testSubscription")?.version)
        }
    }

    @Test
    fun `a subscription processes every pending event even when there are more than a batch`() {
        runBlocking {
            val eventStore = EventStoreInMemory().withState(events(250))
            val subscriptionsRepository = waiting()
            var processed = 0

            EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { processed++; EventProcessOutcome.Skipped }
            ).processPendingEvents()

            assertEquals(250, processed)
            assertEquals(SubscriptionStatus.WAITING, subscriptionsRepository.getState("testSubscription")?.status)
            assertEquals(250, subscriptionsRepository.getState("testSubscription")?.version)
        }
    }

    @Test
    fun `processPendingEvents throws exception if subscription is not found`() {
        runBlocking {
            val eventStore = EventStoreInMemory()
            val subscriptionsRepository = SubscriptionsInMemoryRepository()

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { EventProcessOutcome.Processed() }
            )

            assertThrows<Exception> {
                subscription.processPendingEvents()
            }
        }
    }

    @Test
    fun `processPendingEvents updates state to WAITING on successful processing`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, "owner")
            val eventWithVersion = EventWithVersion(1, event)

            val eventStore = EventStoreInMemory().withState(listOf(eventWithVersion))

            val initialSubscriptionStateTime = OffsetDateTime.now()
            val subscriptionState = SubscriptionState(
                SubscriptionStatus.WAITING,
                version = 0,
                time = initialSubscriptionStateTime
            )

            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf(
                    "testSubscription" to subscriptionState
                )
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { EventProcessOutcome.Processed() }
            )

            subscription.processPendingEvents()

            val finalSubscriptionState = subscriptionsRepository.getState("testSubscription")

            assertEquals(SubscriptionStatus.WAITING, finalSubscriptionState?.status)
            assertEquals(1, finalSubscriptionState?.version)
            assertTrue(initialSubscriptionStateTime.isBefore(finalSubscriptionState?.time))
        }
    }

    @Test
    fun `processPendingEvents skips the failing event and records the error, but still advances`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, "owner")
            val eventWithVersion = EventWithVersion(1, event)

            val eventStore = EventStoreInMemory().withState(listOf(eventWithVersion))

            val initialSubscriptionStateTime = OffsetDateTime.now()
            val subscriptionState = SubscriptionState(
                SubscriptionStatus.WAITING,
                version = 0,
                time = initialSubscriptionStateTime
            )

            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf(
                    "testSubscription" to subscriptionState
                )
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { error("Simulated error") }
            )

            subscription.processPendingEvents()

            val finalSubscriptionState = subscriptionsRepository.getState("testSubscription")

            assertEquals(SubscriptionStatus.WAITING, finalSubscriptionState?.status)
            assertEquals(1, finalSubscriptionState?.version)
            assertTrue(finalSubscriptionState?.lastError?.contains("Simulated error") == true)
            assertTrue(initialSubscriptionStateTime.isBefore(finalSubscriptionState?.time))
        }
    }

    @Test
    fun `processPendingEvents keeps processing later events after a failing one`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, "owner")

            val events = (1L..10L).map { EventWithVersion(it, event) }

            val eventStore = EventStoreInMemory().withState(events)

            val initialSubscriptionStateTime = OffsetDateTime.now()
            val subscriptionState = SubscriptionState(
                SubscriptionStatus.WAITING,
                version = 0,
                time = initialSubscriptionStateTime
            )

            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf(
                    "testSubscription" to subscriptionState
                )
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { error("Simulated error") }
            )

            subscription.processPendingEvents()

            val finalSubscriptionState = subscriptionsRepository.getState("testSubscription")

            assertEquals(SubscriptionStatus.WAITING, finalSubscriptionState?.status)
            assertEquals(10, finalSubscriptionState?.version)
            assertTrue(finalSubscriptionState?.lastError?.contains("Simulated error") == true)
            assertTrue(initialSubscriptionStateTime.isBefore(finalSubscriptionState?.time))
        }
    }

    @Test
    fun `processPendingEvents skips a failing event in the middle and still processes the rest`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, "owner")

            val events = (1L..10L).map { EventWithVersion(it, event) }

            val eventStore = EventStoreInMemory().withState(events)

            val initialSubscriptionStateTime = OffsetDateTime.now()
            val subscriptionState = SubscriptionState(
                SubscriptionStatus.WAITING,
                version = 0,
                time = initialSubscriptionStateTime
            )

            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf(
                    "testSubscription" to subscriptionState
                )
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = {
                    if (it.version == 5L) error("Simulated error")
                    else EventProcessOutcome.Processed()
                }
            )

            subscription.processPendingEvents()

            val finalSubscriptionState = subscriptionsRepository.getState("testSubscription")

            assertEquals(SubscriptionStatus.WAITING, finalSubscriptionState?.status)
            assertEquals(10, finalSubscriptionState?.version)
            assertTrue(finalSubscriptionState?.lastError?.contains("Simulated error") == true)
            assertTrue(initialSubscriptionStateTime.isBefore(finalSubscriptionState?.time))
        }
    }

    @Test
    fun `processPendingEvents retries to process the events even when in FAILED state`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, "owner")

            val events = (1L..10L).map { EventWithVersion(it, event) }

            val eventStore = EventStoreInMemory().withState(events)

            val initialSubscriptionStateTime = OffsetDateTime.now()
            val subscriptionState = SubscriptionState(
                SubscriptionStatus.FAILED,
                version = 2,
                time = initialSubscriptionStateTime
            )

            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf(
                    "testSubscription" to subscriptionState
                )
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { EventProcessOutcome.Processed() }
            )

            subscription.processPendingEvents()

            val finalSubscriptionState = subscriptionsRepository.getState("testSubscription")

            assertEquals(SubscriptionStatus.WAITING, finalSubscriptionState?.status)
            assertEquals(10, finalSubscriptionState?.version)
            assertTrue(initialSubscriptionStateTime.isBefore(finalSubscriptionState?.time))
        }
    }

    @Test
    fun `processPendingEvents records an OperationFailedEvent in the event store when processing fails`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, owner = "owner")
            val eventWithVersion = EventWithVersion(1, event)

            val eventStore = EventStoreInMemory().withState(listOf(eventWithVersion))

            val subscriptionState =
                SubscriptionState(SubscriptionStatus.WAITING, version = 0, time = OffsetDateTime.now())
            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf("testSubscription" to subscriptionState)
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { error("Simulated error") }
            )

            subscription.processPendingEvents()

            val recordedFailures = eventStore.getEventsByOperationId("id")
                .filter { it.event.eventData is OperationFailedEvent }

            assertEquals(1, recordedFailures.size)
            val failure = recordedFailures.first()
            assertEquals("root", failure.event.aggregateRoot)
            assertEquals("owner", failure.event.owner)
            assertEquals(1, failure.event.causedBy)
            val failed = failure.event.eventData as OperationFailedEvent
            assertEquals(EventType.VIEW_TO_BE_CREATED, failed.error?.eventType)
            assertEquals(1, failed.error?.version)
            assertEquals(eventData, failed.error?.payload)
            assertTrue(failed.error?.stackTrace?.startsWith("java.lang.IllegalStateException: Simulated error") == true)
            assertTrue(failed.error?.stackTrace?.contains("\tat ") == true)
            assertEquals("Simulated error", failed.error?.message)
        }
    }

    @Test
    fun `processPendingEvents does not advance past a failing event whose failure could not be stored`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val eventWithVersion = EventWithVersion(1, Event("root", "id", eventData, "owner"))

            val eventStore = spyk(EventStoreInMemory().withState(listOf(eventWithVersion)))
            coEvery { eventStore.saveFailedEvent(any(), any(), any()) } throws IllegalStateException("database is down")

            val subscriptionState =
                SubscriptionState(SubscriptionStatus.WAITING, version = 0, time = OffsetDateTime.now())
            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf("testSubscription" to subscriptionState)
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { error("Simulated error") }
            )

            assertThrows<IllegalStateException> {
                subscription.processPendingEvents()
            }

            assertEquals(subscriptionState, subscriptionsRepository.getState("testSubscription"))
        }
    }

    @Test
    fun `processPendingEvents stores the emitted completion event under the processed event's aggregate root, operation and owner, caused by it`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("view-id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val eventWithVersion = EventWithVersion(1, Event("root", "operation-id", eventData, owner = "owner"))
            val eventStore = EventStoreInMemory().withState(listOf(eventWithVersion))
            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf("testSubscription" to SubscriptionState(SubscriptionStatus.WAITING, 0, OffsetDateTime.now()))
            )

            EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { EventProcessOutcome.Processed(ViewSyncCompletedEvent("view-id")) }
            ).processPendingEvents()

            assertEquals(
                listOf(Event("root", "operation-id", ViewSyncCompletedEvent("view-id"), owner = "owner", causedBy = 1)),
                eventStore.getEventsByOperationId("operation-id").drop(1).map { it.event }
            )
        }
    }

    @Test
    fun `processPendingEvents records a completion event that cannot be stored as a failure and moves on`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("view-id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val eventWithVersion = EventWithVersion(1, Event("root", "operation-id", eventData, "owner"))
            val eventStore = spyk(EventStoreInMemory().withState(listOf(eventWithVersion)))
            coEvery { eventStore.save(match { it.eventData is ViewSyncCompletedEvent }) } throws
                IllegalStateException("completion event could not be serialized")
            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf("testSubscription" to SubscriptionState(SubscriptionStatus.WAITING, 0, OffsetDateTime.now()))
            )

            EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { EventProcessOutcome.Processed(ViewSyncCompletedEvent("view-id")) }
            ).processPendingEvents()

            val stored = eventStore.getEventsByOperationId("operation-id").drop(1).map { it.event.eventData }
            assertEquals(1, stored.size)
            assertTrue(stored.single() is OperationFailedEvent)
            assertEquals(1, subscriptionsRepository.getState("testSubscription")?.version)
        }
    }

    @Test
    fun `a shutdown right after processing an event keeps its emitted event and checkpoint`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("view-id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val inMemoryStore = EventStoreInMemory().withState(listOf(EventWithVersion(1, Event("root", "operation-id", eventData, "owner"))))
            val eventStore = object : EventStore by inMemoryStore {
                override suspend fun save(event: Event): Operation {
                    yield()
                    return inMemoryStore.save(event)
                }
            }
            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf("testSubscription" to SubscriptionState(SubscriptionStatus.WAITING, 0, OffsetDateTime.now()))
            )
            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = {
                    currentCoroutineContext().job.cancel()
                    EventProcessOutcome.Processed(ViewSyncCompletedEvent("view-id"))
                }
            )

            launch { subscription.processPendingEvents() }.join()

            assertEquals(
                listOf(ViewSyncCompletedEvent("view-id")),
                eventStore.getEventsByOperationId("operation-id").drop(1).map { it.event.eventData }
            )
            assertEquals(1, subscriptionsRepository.getState("testSubscription")?.version)
        }
    }

    @Test
    fun `processPendingEvents does not swallow CancellationException`() {
        runBlocking {
            val eventData = ViewToBeCreatedEvent("id", "name", true, listOf(), Game.LOL, "owner", false, null)
            val event = Event("root", "id", eventData, "owner")
            val eventWithVersion = EventWithVersion(1, event)

            val eventStore = EventStoreInMemory().withState(listOf(eventWithVersion))

            val subscriptionState =
                SubscriptionState(SubscriptionStatus.WAITING, version = 0, time = OffsetDateTime.now())
            val subscriptionsRepository = SubscriptionsInMemoryRepository().withState(
                mapOf("testSubscription" to subscriptionState)
            )

            val subscription = EventSubscription(
                subscriptionName = "testSubscription",
                eventStore = eventStore,
                subscriptionsRepository = subscriptionsRepository,
                lease = heldLease(),
                process = { throw CancellationException("job was cancelled") }
            )

            assertThrows<CancellationException> {
                subscription.processPendingEvents()
            }

            val recordedFailures = eventStore.getEventsByOperationId("id")
                .filter { it.event.eventData is OperationFailedEvent }
            assertEquals(0, recordedFailures.size)

            val finalSubscriptionState = subscriptionsRepository.getState("testSubscription")
            assertEquals(0, finalSubscriptionState?.version)
        }
    }
}

