package com.kos.eventsourcing.subscriptions

import arrow.core.Either
import com.kos.common.error.NotFound
import com.kos.common.error.SubscriptionEventMismatch
import com.kos.common.error.SubscriptionNotFailed
import com.kos.eventsourcing.events.Event
import com.kos.eventsourcing.events.EventSummary
import com.kos.eventsourcing.events.EventWithVersion
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.events.OperationFailedEvent
import com.kos.eventsourcing.events.ViewSyncCompletedEvent
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsInMemoryRepository
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsRepository
import io.mockk.coEvery
import io.mockk.spyk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

class EventSubscriptionServiceTest {

    private val time = OffsetDateTime.now()
    private val failed = SubscriptionState(SubscriptionStatus.FAILED, 1, time, "Read timed out")

    private fun events(count: Int) = (1L..count).map {
        EventWithVersion(it, Event("/views/view-$it", "op-$it", ViewSyncCompletedEvent("view-$it"), "owner"))
    }

    private val eventStore = runBlocking { EventStoreInMemory().withState(events(3)) }
    private val newEvents = NewEventsSignal()
    private val woken = newEvents.listen()

    private fun createService(
        state: Map<String, SubscriptionState>,
        repository: SubscriptionsRepository = runBlocking { SubscriptionsInMemoryRepository().withState(state) }
    ) = EventSubscriptionService(repository, eventStore, newEvents) to repository

    @Nested
    inner class BehaviourGetEventSubscriptions {
        @Test
        fun `i can get each subscription with its pending events and the next one`() {
            runBlocking {
                val (service, _) = createService(mapOf("views" to failed))

                val views = service.getEventSubscriptions().getValue("views")

                assertEquals(SubscriptionStatus.FAILED, views.status)
                assertEquals(1, views.version)
                assertEquals("Read timed out", views.lastError)
                assertEquals(2, views.pendingEvents)
                assertEquals(EventSummary(2, "op-2", "/views/view-2", "viewSyncCompleted", views.nextEvent!!.timestamp), views.nextEvent)
            }
        }

        @Test
        fun `a caught up subscription has no next event`() {
            runBlocking {
                val (service, _) = createService(mapOf("views" to SubscriptionState(SubscriptionStatus.WAITING, 3, time)))

                val views = service.getEventSubscriptions().getValue("views")

                assertEquals(0, views.pendingEvents)
                assertNull(views.nextEvent)
            }
        }

        @Test
        fun `the last error is only shown while the subscription is failed`() {
            runBlocking {
                val (service, _) = createService(mapOf("views" to failed.copy(status = SubscriptionStatus.WAITING)))

                assertNull(service.getEventSubscriptions().getValue("views").lastError)
            }
        }
    }

    @Nested
    inner class BehaviourRetry {
        @Test
        fun `retrying a failed subscription makes it wait at the same version and wakes it`() {
            runBlocking {
                val (service, repository) = createService(mapOf("views" to failed))

                assertEquals(Either.Right(Unit), service.retry("views"))

                val state = repository.getState("views")
                assertEquals(SubscriptionStatus.WAITING, state?.status)
                assertEquals(1, state?.version)
                assertEquals("Read timed out", state?.lastError)
                assertNotNull(woken.tryReceive().getOrNull())
            }
        }

        @Test
        fun `retrying an unknown subscription is not found`() {
            runBlocking {
                val (service, _) = createService(mapOf())

                assertEquals(Either.Left(NotFound("views")), service.retry("views"))
            }
        }

        @Test
        fun `retrying a subscription that is not failed is rejected`() {
            runBlocking {
                val (service, _) = createService(mapOf("views" to failed.copy(status = SubscriptionStatus.RUNNING)))

                assertEquals(Either.Left(SubscriptionNotFailed("views")), service.retry("views"))
            }
        }

        @Test
        fun `retrying is rejected when the subscription left the failed state in the meantime`() {
            runBlocking {
                val repository = spyk(SubscriptionsInMemoryRepository().withState(mapOf("views" to failed)))
                coEvery { repository.compareAndSetState(any(), any(), any()) } returns false
                val (service, _) = createService(mapOf(), repository)

                assertEquals(Either.Left(SubscriptionNotFailed("views")), service.retry("views"))
                assertNull(woken.tryReceive().getOrNull())
            }
        }
    }

    @Nested
    inner class BehaviourSkip {
        @Test
        fun `skipping the failed event fails its operation and moves the subscription past it`() {
            runBlocking {
                val (service, repository) = createService(mapOf("views" to failed))

                assertEquals(Either.Right(Unit), service.skip("views", 2, "eric"))

                assertEquals(SubscriptionState(SubscriptionStatus.WAITING, 2, repository.getState("views")!!.time), repository.getState("views"))
                val skipped = eventStore.getEventsByOperationId("op-2").last()
                assertEquals(2, skipped.event.causedBy)
                assertEquals(
                    "Skipped manually by eric: Read timed out",
                    (skipped.event.eventData as OperationFailedEvent).error?.message
                )
                assertNotNull(woken.tryReceive().getOrNull())
            }
        }

        @Test
        fun `skipping an event that is not the failed one is rejected`() {
            runBlocking {
                val (service, repository) = createService(mapOf("views" to failed))

                assertEquals(Either.Left(SubscriptionEventMismatch("views")), service.skip("views", 3, "eric"))
                assertEquals(failed, repository.getState("views"))
            }
        }

        @Test
        fun `skipping on an unknown subscription is not found`() {
            runBlocking {
                val (service, _) = createService(mapOf())

                assertEquals(Either.Left(NotFound("views")), service.skip("views", 2, "eric"))
            }
        }

        @Test
        fun `skipping on a subscription that is not failed is rejected`() {
            runBlocking {
                val (service, _) = createService(mapOf("views" to failed.copy(status = SubscriptionStatus.WAITING)))

                assertEquals(Either.Left(SubscriptionNotFailed("views")), service.skip("views", 2, "eric"))
            }
        }

        @Test
        fun `skipping is rejected without failing the operation when the subscription left the failed state in the meantime`() {
            runBlocking {
                val repository = spyk(SubscriptionsInMemoryRepository().withState(mapOf("views" to failed)))
                coEvery { repository.compareAndSetState(any(), any(), any()) } returns false
                val (service, _) = createService(mapOf(), repository)

                assertEquals(Either.Left(SubscriptionNotFailed("views")), service.skip("views", 2, "eric"))
                assertEquals(1, eventStore.getEventsByOperationId("op-2").size)
            }
        }
    }
}
