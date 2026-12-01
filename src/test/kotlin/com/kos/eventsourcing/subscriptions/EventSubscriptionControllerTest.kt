package com.kos.eventsourcing.subscriptions

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.common.error.NotAuthorized
import com.kos.common.error.NotEnoughPermissions
import com.kos.eventsourcing.events.NewEventsSignal
import com.kos.eventsourcing.events.repository.EventStoreInMemory
import com.kos.eventsourcing.subscriptions.repository.SubscriptionsInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import java.time.OffsetDateTime
import kotlin.test.Test

class EventSubscriptionControllerTest {
    private val eventSubscriptionRepository = SubscriptionsInMemoryRepository()

    private val time = OffsetDateTime.now()

    private val defaultSubscriptionState =
        mapOf(
            "testSubscription" to SubscriptionState(
                SubscriptionStatus.FAILED,
                0,
                time,
                "Read timed out"
            )
        )

    private suspend fun createController(
        eventSubscriptionState: Map<String, SubscriptionState>
    ): EventSubscriptionController {
        val eventSubscriptionRepositoryWithState = eventSubscriptionRepository.withState(eventSubscriptionState)

        val eventSubscriptionService =
            EventSubscriptionService(eventSubscriptionRepositoryWithState, EventStoreInMemory(), NewEventsSignal())

        return EventSubscriptionController(eventSubscriptionService)
    }

    @Test
    fun `i can get queue status if perms are given`() {
        runBlocking {
            val eventSubscriptionController = createController(defaultSubscriptionState)
            assertEquals(
                mapOf(
                    "testSubscription" to
                        EventSubscriptionResponse(SubscriptionStatus.FAILED, 0, time, "Read timed out", 0, null)
                ),
                eventSubscriptionController.getEventSubscriptions("owner", setOf(Activities.getEventSubscriptions))
                    .getOrNull()
            )
        }
    }

    @Test
    fun `i can retry a failed subscription if perms are given`() {
        runBlocking {
            val eventSubscriptionController = createController(defaultSubscriptionState)
            assertEquals(
                Either.Right(Unit),
                eventSubscriptionController.retry("owner", setOf(Activities.manageEventSubscriptions), "testSubscription")
            )
        }
    }

    @Test
    fun `i can't retry a subscription without perms`() {
        runBlocking {
            val eventSubscriptionController = createController(defaultSubscriptionState)
            assertEquals(
                Either.Left(NotEnoughPermissions("owner")),
                eventSubscriptionController.retry("owner", setOf(Activities.getEventSubscriptions), "testSubscription")
            )
            assertEquals(Either.Left(NotAuthorized), eventSubscriptionController.retry(null, setOf(), "testSubscription"))
        }
    }

    @Test
    fun `i can't skip an event without perms`() {
        runBlocking {
            val eventSubscriptionController = createController(defaultSubscriptionState)
            assertEquals(
                Either.Left(NotEnoughPermissions("owner")),
                eventSubscriptionController.skip(
                    "owner",
                    setOf(Activities.getEventSubscriptions),
                    "testSubscription",
                    SkipEventRequest(1)
                )
            )
            assertEquals(
                Either.Left(NotAuthorized),
                eventSubscriptionController.skip(null, setOf(), "testSubscription", SkipEventRequest(1))
            )
        }
    }
}
